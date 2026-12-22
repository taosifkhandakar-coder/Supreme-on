package com.example

import com.example.data.db.AppUsageSummaryRow
import com.example.data.db.DailyAggregateEntity
import com.example.data.db.EstimatedDailyEntity
import com.example.data.db.EstimatedHourlyDeviceEntity
import com.example.data.db.HourlyDeviceAggregateEntity
import com.example.data.prefs.SettingsBackupCodec
import com.example.data.prefs.SupremeSettings
import com.example.domain.RawUidNetworkUsage
import com.example.domain.ScreenTimeDisplayMode
import com.example.domain.UsageSummaryMerger
import com.example.overlay.FloatingNetActivityMath
import com.example.overlay.FloatingNetActivityStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FloatingNetAndMergerFixTest {

    private fun rawUid(
        uid: Int,
        pkg: String,
        wifiRx: Long = 0L,
        wifiTx: Long = 0L,
        mobRx: Long = 0L,
        mobTx: Long = 0L
    ) = RawUidNetworkUsage(
        uid = uid,
        primaryPackageName = pkg,
        sharedPackages = listOf(pkg),
        appName = pkg,
        isSystemApp = false,
        wifiRxBytes = wifiRx,
        wifiTxBytes = wifiTx,
        mobileRxBytes = mobRx,
        mobileTxBytes = mobTx
    )

    @Test
    fun mergeDailyEntities_neverDoubleCountsMeasuredPlusEstimatedNetwork() {
        val mb = 1_048_576L
        val measured = listOf(
            DailyAggregateEntity(
                localDate = "2026-12-20",
                year = 2026,
                month = 12,
                dayOfMonth = 20,
                screenOnMs = 3_600_000L,
                screenOffMs = 1_800_000L,
                combinedAppForegroundMs = 3_600_000L,
                appsUsedCount = 5,
                totalSessions = 10,
                wholeDeviceDischargeMah = 200.0,
                appAttributedMah = 150.0,
                screenOffDischargeMah = 50.0,
                unallocatedMah = 0.0,
                totalEnergyJ = 700.0,
                chargingSessionsCount = 0,
                wifiRxBytes = 100L * mb,
                wifiTxBytes = 20L * mb,
                mobileRxBytes = 302L * mb,
                mobileTxBytes = 34L * mb,
                usbConnectionsCount = 0
            )
        )
        val estimated = listOf(
            EstimatedDailyEntity(
                localDate = "2026-12-20",
                year = 2026,
                month = 12,
                dayOfMonth = 20,
                screenOnMs = 600_000L,
                screenOffMs = 0L,
                combinedAppForegroundMs = 600_000L,
                appsUsedCount = 2,
                totalSessions = 2,
                wholeDeviceDischargeMah = 40.0,
                appAttributedMah = 30.0,
                screenOffDischargeMah = 0.0,
                unallocatedMah = 10.0,
                totalEnergyJ = 100.0,
                chargingSessionsCount = 0,
                wifiRxBytes = 95L * mb,
                wifiTxBytes = 18L * mb,
                mobileRxBytes = 281L * mb,
                mobileTxBytes = 33L * mb,
                usbConnectionsCount = 0
            )
        )

        val merged = UsageSummaryMerger.mergeDailyEntities(
            measured = measured,
            estimated = estimated,
            mode = ScreenTimeDisplayMode.FULL
        )
        assertEquals(1, merged.size)
        val row = merged.first()
        // Measured wins verbatim for network (never 302 + 281 = 583 MB!)
        assertEquals(302L * mb, row.mobileRxBytes)
        assertEquals(34L * mb, row.mobileTxBytes)
        assertEquals(100L * mb, row.wifiRxBytes)
        assertEquals(20L * mb, row.wifiTxBytes)
        // Battery/screen-time still add normally
        assertEquals(4_200_000L, row.screenOnMs)
        assertEquals(240.0, row.wholeDeviceDischargeMah ?: 0.0, 0.001)
    }

    @Test
    fun mergeHourlyDeviceEntities_prefersMeasuredAndFillsMissingNullHours() {
        val mb = 1_048_576L
        val measured = listOf(
            HourlyDeviceAggregateEntity(
                hourStartEpoch = 1_000L,
                localDate = "2026-12-20",
                year = 2026,
                month = 12,
                dayOfMonth = 20,
                hourOfDay = 10,
                screenOnMs = 600_000L,
                screenOffMs = 0L,
                wholeDeviceDischargeMah = 10.0,
                screenOnDischargeMah = 10.0,
                screenOffDischargeMah = 0.0,
                appAttributedMah = 8.0,
                unallocatedMah = 2.0,
                reconciliationAdjustmentMah = 0.0,
                totalEnergyJ = 30.0,
                screenOffEnergyJ = 0.0,
                wifiRxBytes = null,
                wifiTxBytes = null,
                mobileRxBytes = 50L * mb,
                mobileTxBytes = 10L * mb
            )
        )
        val estimated = listOf(
            EstimatedHourlyDeviceEntity(
                hourStartEpoch = 1_000L,
                localDate = "2026-12-20",
                year = 2026,
                month = 12,
                dayOfMonth = 20,
                hourOfDay = 10,
                screenOnMs = 0L,
                screenOffMs = 0L,
                wholeDeviceDischargeMah = null,
                screenOnDischargeMah = null,
                screenOffDischargeMah = null,
                appAttributedMah = null,
                unallocatedMah = null,
                reconciliationAdjustmentMah = null,
                totalEnergyJ = null,
                screenOffEnergyJ = null,
                wifiRxBytes = 25L * mb,
                wifiTxBytes = 5L * mb,
                mobileRxBytes = 48L * mb,
                mobileTxBytes = 9L * mb
            )
        )

        val merged = UsageSummaryMerger.mergeHourlyDeviceEntities(
            measured = measured,
            estimated = estimated,
            mode = ScreenTimeDisplayMode.FULL
        )
        assertEquals(1, merged.size)
        val h = merged.first()
        // Already-measured mobile stays 50 / 10 (not doubled)
        assertEquals(50L * mb, h.mobileRxBytes)
        assertEquals(10L * mb, h.mobileTxBytes)
        // Missing null wifi columns are filled from OS recovery
        assertEquals(25L * mb, h.wifiRxBytes)
        assertEquals(5L * mb, h.wifiTxBytes)
    }

    @Test
    fun mergeAppSummaries_keepsMeasuredNetworkAndZeroEstimatedFractionWhenMeasuredExists() {
        val mb = 1_048_576L
        val m = AppUsageSummaryRow(
            packageName = "com.example.video",
            appName = "Video",
            isSystemApp = false,
            totalForegroundMs = 600_000L,
            onBatteryForegroundMs = 600_000L,
            chargingForegroundMs = 0L,
            sessionCount = 2,
            launchCount = 2,
            attributedMah = 40.0,
            attributedEnergyJ = 100.0,
            wifiRxBytes = null,
            wifiTxBytes = null,
            mobileRxBytes = 80L * mb,
            mobileTxBytes = 5L * mb
        )
        val e = AppUsageSummaryRow(
            packageName = "com.example.video",
            appName = "Video",
            isSystemApp = false,
            totalForegroundMs = 120_000L,
            onBatteryForegroundMs = 120_000L,
            chargingForegroundMs = 0L,
            sessionCount = 1,
            launchCount = 1,
            attributedMah = 8.0,
            attributedEnergyJ = 20.0,
            wifiRxBytes = 12L * mb,
            wifiTxBytes = 2L * mb,
            mobileRxBytes = 79L * mb,
            mobileTxBytes = 5L * mb
        )

        val merged = UsageSummaryMerger.mergeAppSummaries(
            measured = listOf(m),
            estimated = listOf(e),
            mode = ScreenTimeDisplayMode.FULL
        )
        assertEquals(1, merged.size)
        val s = merged.first()
        assertEquals(80L * mb, s.row.mobileRxBytes)
        assertEquals(5L * mb, s.row.mobileTxBytes)
        assertEquals(12L * mb, s.row.wifiRxBytes)
        assertEquals(2L * mb, s.row.wifiTxBytes)
        assertEquals(85L * mb, s.measuredMobileBytes)
        assertNull(s.estimatedMobileBytes)
    }

    @Test
    fun selectTopIntervalApp_usesDeltaNotCumulativeAndHandlesResets() {
        val prev = mapOf(
            1001 to 500_000_000L, // huge cumulative history, small delta
            1002 to 10_000L,      // small history, huge interval delta
            1003 to 900_000L      // counter reset
        )
        val curr = listOf(
            rawUid(1001, "com.old.heavy", mobRx = 500_050_000L), // +50 KB
            rawUid(1002, "com.live.active", wifiRx = 2_000_000L, wifiTx = 500_000L), // +2.49 MB
            rawUid(1003, "com.reset.app", mobRx = 10_000L) // reset -> 0
        )

        val top = FloatingNetActivityMath.selectTopIntervalApp(prev, curr)
        assertNotNull(top)
        assertEquals("com.live.active", top?.packageName)
        assertEquals(2_490_000L, top?.totalBytes)

        // Quiet interval returns null
        val quiet = FloatingNetActivityMath.selectTopIntervalApp(
            mapOf(1001 to 1_000L),
            listOf(rawUid(1001, "com.idle", wifiRx = 1_000L))
        )
        assertNull(quiet)
        // Missing baseline returns null
        assertNull(FloatingNetActivityMath.selectTopIntervalApp(emptyMap(), curr))
    }

    @Test
    fun formatIntervalBytes_neverContainsSpeedUnits() {
        assertEquals("512 B", FloatingNetActivityMath.formatIntervalBytes(512L))
        assertEquals("4.5 KB", FloatingNetActivityMath.formatIntervalBytes(4_608L))
        assertEquals("2.50 MB", FloatingNetActivityMath.formatIntervalBytes(2_621_440L))
        assertEquals("1.50 GB", FloatingNetActivityMath.formatIntervalBytes(1_610_612_736L))
        listOf(512L, 4_608L, 2_621_440L, 1_610_612_736L).forEach { bytes ->
            assertTrue(!FloatingNetActivityMath.formatIntervalBytes(bytes).contains("/s"))
        }
    }

    @Test
    fun evaluateFloatingFrame_staysWithinOneThirdWidthInPortraitAndLandscapeAndNeverShrinksOnFadeOut() {
        val configs = listOf(
            1080f to 2400f, // portrait
            2400f to 1080f  // landscape
        )
        val pillW = 180f
        val safeRight = 24f

        for ((w, h) in configs) {
            val maxAllowed = (w / 3f) - pillW - safeRight
            var prevScale = 0f
            var peakHoldScale = 0f
            for (step in 0..100) {
                val p = step / 100f
                val frame = FloatingNetActivityMath.evaluateFloatingFrame(
                    rawProgress = p,
                    usableWidthPx = w,
                    usableHeightPx = h,
                    pillWidthPx = pillW,
                    safeRightMarginPx = safeRight
                )
                assertTrue("inward exceeded 1/3 width for ${w}x$h at p=$p", frame.inwardOffsetPx <= maxAllowed + 0.01f)
                assertTrue("scale shrank before disappearing at p=$p", frame.scale >= prevScale - 0.0001f)
                if (p in 0.62f..0.74f) peakHoldScale = frame.scale
                if (p > 0.74f) assertEquals(peakHoldScale, frame.scale, 0.001f)
                prevScale = frame.scale
            }
            val end = FloatingNetActivityMath.evaluateFloatingFrame(1f, w, h, pillW, safeRight)
            assertEquals(0f, end.alpha, 0.001f)
            assertEquals(1f, end.scale, 0.001f)
        }
    }

    @Test
    fun edgeGlide_hugsRightEdgeAndDisappearsBefore40PctPortraitAnd50PctLandscape() {
        assertEquals(5_000L, FloatingNetActivityMath.ANIMATION_DURATION_MS)
        val cases = listOf(
            Triple(1080f, 2400f, 0.33f), // portrait -> < 33%
            Triple(2400f, 1080f, 0.50f)  // landscape -> < 50%
        )
        val pillW = 180f
        val pillH = 72f
        val safeRight = 24f
        val bottomAnchor = 24f

        for ((w, h, maxFraction) in cases) {
            val maxTopEdgeY = h * maxFraction
            var prevScale = 0f
            var peakHoldScale = 0f
            for (step in 0..100) {
                val p = step / 100f
                val frame = FloatingNetActivityMath.evaluateFloatingFrame(
                    rawProgress = p,
                    usableWidthPx = w,
                    usableHeightPx = h,
                    pillWidthPx = pillW,
                    safeRightMarginPx = safeRight,
                    style = FloatingNetActivityStyle.EDGE_GLIDE,
                    pillHeightPx = pillH,
                    bottomAnchorOffsetPx = bottomAnchor
                )
                assertEquals("edge glide must stay flush with right edge", 0f, frame.inwardOffsetPx, 0.001f)
                val pillTopFromBottom = bottomAnchor + frame.upwardOffsetPx + pillH
                assertTrue(
                    "edge glide top ($pillTopFromBottom) exceeded ${maxFraction * 100}% of $h at p=$p",
                    pillTopFromBottom < maxTopEdgeY
                )
                assertTrue("scale shrank before disappearing at p=$p", frame.scale >= prevScale - 0.0001f)
                if (p in 0.16f..0.78f) peakHoldScale = frame.scale
                if (p > 0.78f) assertEquals(peakHoldScale, frame.scale, 0.001f)
                prevScale = frame.scale
            }
            val end = FloatingNetActivityMath.evaluateFloatingFrame(
                rawProgress = 1f,
                usableWidthPx = w,
                usableHeightPx = h,
                pillWidthPx = pillW,
                safeRightMarginPx = safeRight,
                style = FloatingNetActivityStyle.EDGE_GLIDE,
                pillHeightPx = pillH,
                bottomAnchorOffsetPx = bottomAnchor
            )
            assertEquals(0f, end.alpha, 0.001f)
            assertEquals(1f, end.scale, 0.001f)
        }
    }

    @Test
    fun settingsBackupCodec_roundTripsFloatingNetActivityFields() {
        val original = SupremeSettings(
            floatingNetActivityEnabled = true,
            floatingNetActivityIntervalSec = 12,
            floatingNetActivityStyle = FloatingNetActivityStyle.EDGE_GLIDE.key
        )
        val json = SettingsBackupCodec.encodeToJson(original)
        val restored = SettingsBackupCodec.mergeIntoCurrent(
            current = SupremeSettings(),
            json = json,
            mergedInstallEpochMs = 0L
        ).merged
        assertTrue(restored.floatingNetActivityEnabled)
        assertEquals(12, restored.floatingNetActivityIntervalSec)
        assertEquals(FloatingNetActivityStyle.EDGE_GLIDE.key, restored.floatingNetActivityStyle)
        // Invalid value falls back safely to CURVED_DRIFT
        assertEquals(FloatingNetActivityStyle.CURVED_DRIFT, FloatingNetActivityStyle.fromKey("UNKNOWN"))
    }
}
