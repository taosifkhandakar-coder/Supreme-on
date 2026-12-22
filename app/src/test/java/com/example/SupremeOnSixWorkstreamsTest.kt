package com.example

import com.example.domain.BatteryStatsCheckinParser
import com.example.domain.MobileDataCycleEngine
import com.example.domain.OsNetworkHourSnapshot
import com.example.domain.RawUidNetworkUsage
import com.example.monitoring.NetworkAndUsageStatsReader
import com.example.monitoring.RawUsageEventRecord
import com.example.monitoring.UsageEventTimelineParser
import com.example.overlay.FloatingNetActivityMath
import com.example.overlay.FloatingNetActivityMetric
import com.example.overlay.FloatingNetActivityStyle
import com.example.overlay.NetInfoCornerMode
import com.example.overlay.OverlayPositionCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class SupremeOnSixWorkstreamsTest {

    private val min = 60_000L
    private val hr = 3_600_000L
    private val utc = TimeZone.getTimeZone("UTC")

    private fun epochAt(year: Int, month0: Int, day: Int, hour: Int, minute: Int = 0): Long =
        Calendar.getInstance(utc).apply {
            set(year, month0, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    private fun rawUid(uid: Int, pkg: String, wifiRx: Long = 0L, mobRx: Long = 0L) =
        RawUidNetworkUsage(
            uid = uid,
            primaryPackageName = pkg,
            sharedPackages = listOf(pkg),
            appName = pkg,
            isSystemApp = false,
            wifiRxBytes = wifiRx,
            wifiTxBytes = 0L,
            mobileRxBytes = mobRx,
            mobileTxBytes = 0L
        )

    // ==================== 1. Screen-Time Recovery ====================

    @Test
    fun recovery_sameTimestampOrdersStopAndScreenOffBeforeStartAndResume() {
        val t0 = epochAt(2026, Calendar.DECEMBER, 20, 10)
        val parsed = UsageEventTimelineParser.parse(
            events = listOf(
                // Reverse order deliberately at identical timestamps
                RawUsageEventRecord(t0 + 10 * min, UsageEventTimelineParser.EVENT_MOVE_TO_FOREGROUND, "com.app.b", "B"),
                RawUsageEventRecord(t0 + 10 * min, UsageEventTimelineParser.EVENT_MOVE_TO_BACKGROUND, "com.app.a", "A"),
                RawUsageEventRecord(t0, UsageEventTimelineParser.EVENT_MOVE_TO_FOREGROUND, "com.app.a", "A"),
                RawUsageEventRecord(t0, UsageEventTimelineParser.EVENT_SCREEN_INTERACTIVE, "android"),
                RawUsageEventRecord(t0 + 20 * min, UsageEventTimelineParser.EVENT_SCREEN_NON_INTERACTIVE, "android"),
                RawUsageEventRecord(t0 + 20 * min, UsageEventTimelineParser.EVENT_MOVE_TO_BACKGROUND, "com.app.b", "B")
            ),
            windowStartMs = t0,
            windowEndMs = t0 + hr,
            sdkInt = 35
        )
        val aMs = parsed.appIntervals.filter { it.packageName == "com.app.a" }.sumOf { it.endTime - it.startTime }
        val bMs = parsed.appIntervals.filter { it.packageName == "com.app.b" }.sumOf { it.endTime - it.startTime }
        assertEquals(10 * min, aMs)
        assertEquals(10 * min, bMs)
        assertEquals(20 * min, aMs + bMs)
    }

    @Test
    fun recovery_multiResumeSplitPipFloatingAndKeyboardExclusion_zeroOverlap() {
        val t0 = epochAt(2026, Calendar.DECEMBER, 20, 12)
        val events = listOf(
            RawUsageEventRecord(t0, UsageEventTimelineParser.EVENT_SCREEN_INTERACTIVE, "android"),
            RawUsageEventRecord(t0, UsageEventTimelineParser.EVENT_MOVE_TO_FOREGROUND, "com.app.video", "Pip"),
            RawUsageEventRecord(t0 + 2 * min, UsageEventTimelineParser.EVENT_MOVE_TO_FOREGROUND, "com.input.ime", "Keyboard"),
            RawUsageEventRecord(t0 + 4 * min, UsageEventTimelineParser.EVENT_MOVE_TO_FOREGROUND, "com.app.chat", "Chat"),
            RawUsageEventRecord(t0 + 8 * min, UsageEventTimelineParser.EVENT_ACTIVITY_STOPPED, "com.app.chat", "Chat"),
            // Screen turns off while video is still in resumed stack
            RawUsageEventRecord(t0 + 12 * min, UsageEventTimelineParser.EVENT_SCREEN_NON_INTERACTIVE, "android"),
            // Reboot boundary
            RawUsageEventRecord(t0 + 15 * min, UsageEventTimelineParser.EVENT_DEVICE_SHUTDOWN, "android"),
            RawUsageEventRecord(t0 + 16 * min, UsageEventTimelineParser.EVENT_DEVICE_STARTUP, "android")
        )
        val parsed = UsageEventTimelineParser.parse(
            events = events,
            windowStartMs = t0,
            windowEndMs = t0 + hr,
            sdkInt = 35,
            shouldIgnoreAppEvent = { pkg, _ -> pkg == "com.input.ime" }
        )
        assertTrue(parsed.appIntervals.none { it.packageName == "com.input.ime" })
        // Check strictly exclusive non-overlapping intervals
        val sorted = parsed.appIntervals.sortedBy { it.startTime }
        for (i in 1 until sorted.size) {
            assertTrue(
                "Overlap between ${sorted[i - 1]} and ${sorted[i]}",
                sorted[i].startTime >= sorted[i - 1].endTime
            )
        }
        val totalApp = sorted.sumOf { it.endTime - it.startTime }
        assertEquals(12 * min, totalApp)
        assertTrue(parsed.hasInferredMultiResume)
        assertTrue(parsed.inferredIntervalCount > 0)

        // Idempotency: parsing same events twice yields identical intervals
        val reparsed = UsageEventTimelineParser.parse(
            events = events,
            windowStartMs = t0,
            windowEndMs = t0 + hr,
            sdkInt = 35,
            shouldIgnoreAppEvent = { pkg, _ -> pkg == "com.input.ime" }
        )
        assertEquals(parsed.appIntervals, reparsed.appIntervals)
    }

    // ==================== 2. True Battery Parser ====================

    @Test
    fun batteryStatsParser_wlUsesMaxOfNotSum_andStExcludesTopFromBg() {
        val raw = """
            9,0,l,bt,4,1200000,900000,1500000,1100000,1765800000000
            9,10234,l,wl,*alarm*,12000,f,2,45000,p,5,0,w,0
            9,10234,l,st,300000,60000,800000,200000,0,0,0
        """.trimIndent()
        val parsed = BatteryStatsCheckinParser.parse(raw)
        val u = parsed.uidStats[10234]!!
        assertEquals(45_000L, u.wakelockTimeMs) // maxOf(45_000, 12_000), NOT 57_000
        assertEquals(300_000L, u.fgTimeMs)
        // bgMs(200_000) + fgsMs(60_000) + (fgMs(800_000) - topMs(300_000)) = 760_000
        assertEquals(760_000L, u.bgTimeMs)
    }

    // ==================== 3. Overlay Safe Bounds ====================

    @Test
    fun overlayPositionCalculator_clampsStrictlyInsideStatusNavAndCutoutBounds() {
        val safeMinX = 24
        val safeMinY = 112 // status bar + display cutout
        val safeMaxX = 1056
        val safeMaxY = 2280 // above gesture/navigation bar

        for (corner in 0..3) {
            val (x, y) = OverlayPositionCalculator.computeInfoWindowTargetPx(
                screenWidthPx = 1080,
                screenHeightPx = 2400,
                windowWidthPx = 300,
                windowHeightPx = 200,
                autoCornerShift = true,
                currentCorner = corner,
                manualPosXPct = 0,
                manualPosYPct = 0,
                safeMinX = safeMinX,
                safeMinY = safeMinY,
                safeMaxX = safeMaxX,
                safeMaxY = safeMaxY
            )
            assertTrue("x=$x < safeMinX for corner=$corner", x >= safeMinX)
            assertTrue("x+w=${x + 300} > safeMaxX for corner=$corner", x + 300 <= safeMaxX)
            assertTrue("y=$y < safeMinY for corner=$corner", y >= safeMinY)
            assertTrue("y+h=${y + 200} > safeMaxY for corner=$corner", y + 200 <= safeMaxY)
        }

        for (corner in listOf(
            NetInfoCornerMode.TOP_LEFT,
            NetInfoCornerMode.TOP_RIGHT,
            NetInfoCornerMode.BOTTOM_LEFT,
            NetInfoCornerMode.BOTTOM_RIGHT
        )) {
            val pos = OverlayPositionCalculator.computeNetInfoCornerTargetPx(
                screenWidthPx = 1080,
                screenHeightPx = 2400,
                windowWidthPx = 360,
                windowHeightPx = 220,
                cornerMode = corner,
                edgeMarginX = 12,
                topMarginY = safeMinY,
                bottomMarginY = 2400 - safeMaxY,
                safeMinX = safeMinX,
                safeMaxX = safeMaxX
            )
            assertNotNull(pos)
            val (x, y) = pos!!
            assertTrue("net x=$x < safeMinX for $corner", x >= safeMinX)
            assertTrue("net x+w=${x + 360} > safeMaxX for $corner", x + 360 <= safeMaxX)
            assertTrue("net y=$y < safeMinY for $corner", y >= safeMinY)
            assertTrue("net y+h=${y + 220} > safeMaxY for $corner", y + 220 <= safeMaxY)
        }
    }

    // ==================== 4. App Activity Indicator ====================

    @Test
    fun floatingNetActivity_enforces10KbThresholdColorsSymbolsIntervalsAndTransportGating() {
        assertEquals(5, FloatingNetActivityMath.MAX_SELECTED_METRICS)
        assertEquals(0.33f, FloatingNetActivityMath.PORTRAIT_EDGE_GLIDE_LIMIT, 0.0001f)
        assertEquals(10_240L, FloatingNetActivityMath.MIN_INTERVAL_PILL_BYTES)

        // Drops < 10 KB interval pills; accepts >= 10 KB
        val prev = mapOf(1001 to 0L, 1002 to 0L)
        assertNull(
            FloatingNetActivityMath.selectTopIntervalApp(
                previousByUid = prev,
                currentRows = listOf(rawUid(1001, "com.tiny", wifiRx = 10_239L))
            )
        )
        val exact = FloatingNetActivityMath.selectTopIntervalApp(
            previousByUid = prev,
            currentRows = listOf(rawUid(1002, "com.ok", wifiRx = 10_240L))
        )
        assertNotNull(exact)
        assertEquals("com.ok", exact?.packageName)
        assertEquals(10_240L, exact?.totalBytes)

        // KB = green, MB/GB = white
        assertEquals(FloatingNetActivityMath.COLOR_KB_GREEN_HEX, FloatingNetActivityMath.resolvePillTextColor(12_000L))
        assertEquals(FloatingNetActivityMath.COLOR_MB_WHITE_HEX, FloatingNetActivityMath.resolvePillTextColor(1_048_576L))
        assertEquals(FloatingNetActivityMath.COLOR_MB_WHITE_HEX, FloatingNetActivityMath.resolvePillTextColor(2_500_000_000L))

        // Symbol-only text — zero English words allowed
        FloatingNetActivityMetric.entries.forEach { metric ->
            val formatted = FloatingNetActivityMath.formatSymbolOnlyMetricText(metric, 25_600L)
            assertFalse("Unexpected word in '$formatted'", Regex("[a-zA-Z]{3,}").containsMatchIn(formatted))
        }

        // Per-metric interval CSV round-trip
        val map = mapOf(
            FloatingNetActivityMetric.INTERVAL_TOP_APP to 3,
            FloatingNetActivityMetric.CURRENT_APP_TODAY to 10,
            FloatingNetActivityMetric.TODAY_TOTAL to 30,
            FloatingNetActivityMetric.TODAY_MOBILE to 15,
            FloatingNetActivityMetric.SESSION_MOBILE to 7
        )
        val csv = FloatingNetActivityMetric.serializeIntervalsCsv(map)
        val parsed = FloatingNetActivityMetric.parseIntervalsCsv(csv, defaultSec = 5)
        assertEquals(map, parsed)

        // Strict live-monitor transport gating
        assertFalse(FloatingNetActivityMath.shouldAllowSamplingForActiveTransport(false, true, true, false))
        assertTrue(FloatingNetActivityMath.shouldAllowSamplingForActiveTransport(false, true, false, true))
        assertFalse(FloatingNetActivityMath.shouldAllowSamplingForActiveTransport(true, false, false, true))
        assertTrue(FloatingNetActivityMath.shouldAllowSamplingForActiveTransport(true, false, true, false))
        assertFalse(FloatingNetActivityMath.shouldAllowSamplingForActiveTransport(false, false, true, true))

        // Portrait edge glide stays strictly below 33% height
        val frameAtEnd = FloatingNetActivityMath.evaluateFloatingFrame(
            rawProgress = 0.99f,
            usableWidthPx = 1080f,
            usableHeightPx = 2400f,
            pillWidthPx = 180f,
            safeRightMarginPx = 24f,
            style = FloatingNetActivityStyle.EDGE_GLIDE,
            pillHeightPx = 72f,
            bottomAnchorOffsetPx = 24f
        )
        assertTrue(24f + frameAtEnd.upwardOffsetPx + 72f < 2400f * 0.33f)
    }

    // ==================== 5. Relative Mobile Data Warning ====================

    @Test
    fun relativeWarning_15MbOver10MbThresholdReportsActual15MbAndAdvancesBaseline() {
        val mb = MobileDataCycleEngine.BYTES_PER_MB
        val eval = MobileDataCycleEngine.evaluateRelativeWarning(
            enabled = true,
            stepMb = 10,
            allowanceGb = 20.0,
            cycleStartDate = "2026-12-20",
            savedCycleStartDate = "2026-12-20",
            lastAlertedBytes = 100L * mb,
            currentCycleMobileBytes = 115L * mb
        )
        assertTrue(eval.shouldTrigger)
        assertTrue(eval.shouldPersistBaseline)
        assertEquals(15L * mb, eval.triggeredDeltaBytes)
        assertEquals(115L * mb, eval.nextBaselineBytes)
    }

    // ==================== Network total reconciliation safety ====================

    @Test
    fun deviceWideTotalsCannotBeRaisedByUidOrTetherAttributionSums() {
        // A successful device summary wins even when the sum of UID rows is larger.
        assertEquals(
            483_400_000L,
            NetworkAndUsageStatsReader.resolveAuthoritativeDeviceBytes(614_500_000L, 483_400_000L)
        )
        // A successful zero-byte summary is still authoritative.
        assertEquals(
            0L,
            NetworkAndUsageStatsReader.resolveAuthoritativeDeviceBytes(128_200_000L, 0L)
        )
        // Only when Android's device-wide query is unavailable may UID sums be used as fallback.
        assertEquals(
            614_500_000L,
            NetworkAndUsageStatsReader.resolveAuthoritativeDeviceBytes(614_500_000L, null)
        )
    }

    @Test
    fun partialUidQueryMustNotBeCommittedBeforeFallback() {
        assertFalse(NetworkAndUsageStatsReader.shouldCommitUidSnapshot(false, true))
        assertFalse(NetworkAndUsageStatsReader.shouldCommitUidSnapshot(false, false))
        assertFalse(NetworkAndUsageStatsReader.shouldCommitUidSnapshot(true, false))
        assertTrue(NetworkAndUsageStatsReader.shouldCommitUidSnapshot(true, true))
    }

    @Test
    fun hourlySyncRequiresBothTransportCountersForEveryTargetHour() {
        val hourA = 1_000L
        val hourB = 2_000L
        val complete = OsNetworkHourSnapshot(
            deviceWifiRxBytes = 10L,
            deviceWifiTxBytes = 20L,
            deviceMobileRxBytes = 30L,
            deviceMobileTxBytes = 40L,
            hasAuthoritativeDeviceWifiTotals = true,
            hasAuthoritativeDeviceMobileTotals = true
        )
        val zeroUsage = OsNetworkHourSnapshot(
            deviceWifiRxBytes = 0L,
            deviceWifiTxBytes = 0L,
            deviceMobileRxBytes = 0L,
            deviceMobileTxBytes = 0L,
            hasAuthoritativeDeviceWifiTotals = true,
            hasAuthoritativeDeviceMobileTotals = true
        )
        val uidOnlyFallback = OsNetworkHourSnapshot(10L, 20L, 30L, 40L)
        val wifiOnly = OsNetworkHourSnapshot(
            deviceWifiRxBytes = 10L,
            deviceWifiTxBytes = 20L,
            deviceMobileRxBytes = null,
            deviceMobileTxBytes = null,
            hasAuthoritativeDeviceWifiTotals = true
        )
        assertTrue(
            NetworkAndUsageStatsReader.hasCompleteDeviceHourlySnapshots(
                setOf(hourA, hourB), mapOf(hourA to complete, hourB to complete)
            )
        )
        // A successful zero-traffic result is complete, not a missing measurement.
        assertTrue(
            NetworkAndUsageStatsReader.hasCompleteDeviceHourlySnapshots(
                setOf(hourA), mapOf(hourA to zeroUsage)
            )
        )
        assertFalse(
            NetworkAndUsageStatsReader.hasCompleteDeviceHourlySnapshots(
                setOf(hourA, hourB), mapOf(hourA to complete, hourB to wifiOnly)
            )
        )
        assertFalse(
            NetworkAndUsageStatsReader.hasCompleteDeviceHourlySnapshots(
                setOf(hourA), mapOf(hourA to uidOnlyFallback)
            )
        )
        assertFalse(
            NetworkAndUsageStatsReader.hasCompleteDeviceHourlySnapshots(
                setOf(hourA, hourB), mapOf(hourA to complete)
            )
        )
    }

    // ==================== 6. HyperOS Network Bucket Clipping ====================

    @Test
    fun clipBucketBytes_handlesMidnightOverlapAdjacentHoursAndOpenLiveBucket() {
        val y23 = epochAt(2026, Calendar.DECEMBER, 20, 23)
        val d00 = epochAt(2026, Calendar.DECEMBER, 21, 0)
        val d01 = epochAt(2026, Calendar.DECEMBER, 21, 1)
        val d02 = epochAt(2026, Calendar.DECEMBER, 21, 2)
        val d12 = epochAt(2026, Calendar.DECEMBER, 21, 12)
        val d1252 = epochAt(2026, Calendar.DECEMBER, 21, 12, 52)
        val d14 = epochAt(2026, Calendar.DECEMBER, 21, 14)

        // 1. Midnight-spanning 2h HyperOS bucket [23:00, 01:00] queried for today [00:00, 12:52]
        //    -> ONLY 50% (00:00..01:00) belongs to today, NOT 100%!
        val (todayRx, todayTx) = NetworkAndUsageStatsReader.clipBucketBytes(
            bucketStart = y23,
            bucketEnd = d01,
            rxBytes = 1_000_000L,
            txBytes = 200_000L,
            windowStart = d00,
            windowEnd = d1252,
            nowMs = d1252
        )
        assertEquals(500_000L, todayRx)
        assertEquals(100_000L, todayTx)

        // 2. Adjacent-hour non-double-counting: 2h bucket [00:00, 02:00] queried for H0 and H1
        val (h0Rx, h0Tx) = NetworkAndUsageStatsReader.clipBucketBytes(
            bucketStart = d00,
            bucketEnd = d02,
            rxBytes = 800_000L,
            txBytes = 400_000L,
            windowStart = d00,
            windowEnd = d01,
            nowMs = d1252
        )
        val (h1Rx, h1Tx) = NetworkAndUsageStatsReader.clipBucketBytes(
            bucketStart = d00,
            bucketEnd = d02,
            rxBytes = 800_000L,
            txBytes = 400_000L,
            windowStart = d01,
            windowEnd = d02,
            nowMs = d1252
        )
        assertEquals(800_000L, h0Rx + h1Rx)
        assertEquals(400_000L, h0Tx + h1Tx)

        // 3. Open live 2h bucket [12:00, 14:00] at nowMs = 12:52 -> 100% kept (never undercounted!)
        val (liveRx, liveTx) = NetworkAndUsageStatsReader.clipBucketBytes(
            bucketStart = d12,
            bucketEnd = d14,
            rxBytes = 650_000L,
            txBytes = 125_000L,
            windowStart = d00,
            windowEnd = d1252,
            nowMs = d1252
        )
        assertEquals(650_000L, liveRx)
        assertEquals(125_000L, liveTx)
    }
}
