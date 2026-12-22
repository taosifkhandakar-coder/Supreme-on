package com.example

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppIdentityEntity
import com.example.data.db.HourlyAppAggregateEntity
import com.example.data.db.MeasurementQuality
import com.example.domain.AppResourceMeasurement
import com.example.domain.RankingPeriod
import com.example.domain.RankingProfile
import com.example.domain.ResourceRankingEngine
import com.example.domain.ResourceRankingUiState
import com.example.domain.ResourceScoringCoefficients
import com.example.domain.TimeAndFormatUtils
import com.example.ui.viewmodel.SupremeViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ResourceRankingEngineTest {

    @Test
    fun `exact scoring formula uses raw seconds, joules, mobile MB, wifi MB without normalization`() {
        val m = AppResourceMeasurement(
            packageName = "com.test.video",
            appName = "VideoPlayer",
            isSystemApp = false,
            screenOnMs = 120_500L, // T = 120.5 s
            energyJoules = 450.25, // E = 450.25 J
            mobileBytes = (2.5 * ResourceRankingEngine.BYTES_PER_MB).toLong(), // M = 2.5 MB
            wifiBytes = (100.0 * ResourceRankingEngine.BYTES_PER_MB).toLong()   // W = 100.0 MB
        )
        val coeff = ResourceScoringCoefficients(
            a = 0.5,
            b = 1.25,
            c = 10.0,
            d = 0.2,
            e = 1.5
        )
        // Expected:
        // T*a = 120.5 * 0.5 = 60.25
        // E*b = 450.25 * 1.25 = 562.8125
        // M*c = 2.5 * 10.0 = 25.0
        // W*d = 100.0 * 0.2 = 20.0
        // Subtotal = 668.0625
        // Final = 668.0625 * 1.5 = 1002.09375
        val entry = ResourceRankingEngine.computeEntry(m, coeff, rank = 1)
        assertEquals(120.5, entry.screenTimeSeconds, 1e-6)
        assertEquals(450.25, entry.energyJoules, 1e-6)
        assertEquals(2.5, entry.mobileDataMb, 1e-5)
        assertEquals(100.0, entry.wifiDataMb, 1e-6)
        assertEquals(60.25, entry.screenTimeContribution, 1e-5)
        assertEquals(562.8125, entry.energyContribution, 1e-5)
        assertEquals(25.0, entry.mobileContribution, 1e-4)
        assertEquals(20.0, entry.wifiContribution, 1e-5)
        assertEquals(668.0625, entry.weightedSubtotal, 1e-3)
        assertEquals(1002.09375, entry.finalScore, 1e-3)
    }

    @Test
    fun `zero weights completely exclude corresponding resources and unavailable stays flagged`() {
        val m = AppResourceMeasurement(
            packageName = "com.test.browser",
            appName = "Browser",
            isSystemApp = false,
            screenOnMs = 60_000L, // 60s
            energyJoules = null,  // unavailable
            mobileBytes = (4.0 * ResourceRankingEngine.BYTES_PER_MB).toLong(),
            wifiBytes = null      // unavailable
        )
        val coeff = ResourceScoringCoefficients(a = 0.0, b = 2.0, c = 3.0, d = 0.0, e = 2.0)
        val entry = ResourceRankingEngine.computeEntry(m, coeff, rank = 1)

        assertFalse(entry.energyAvailable)
        assertTrue(entry.mobileDataAvailable)
        assertFalse(entry.wifiDataAvailable)
        assertEquals(0.0, entry.screenTimeContribution, 1e-9)
        assertEquals(0.0, entry.energyContribution, 1e-9)
        assertEquals(12.0, entry.mobileContribution, 1e-5)
        assertEquals(0.0, entry.wifiContribution, 1e-9)
        assertEquals(24.0, entry.finalScore, 1e-5)
    }

    @Test
    fun `champions reflect raw resource winners independently while achievements find daily, weekly, climber, hall of fame`() {
        val heavyScreen = AppResourceMeasurement(
            packageName = "com.screen",
            appName = "Reader",
            isSystemApp = false,
            screenOnMs = 600_000L, // 600s
            energyJoules = 10.0,
            mobileBytes = 0L,
            wifiBytes = (1.0 * ResourceRankingEngine.BYTES_PER_MB).toLong()
        )
        val heavyEnergy = AppResourceMeasurement(
            packageName = "com.game",
            appName = "HeavyGame",
            isSystemApp = false,
            screenOnMs = 120_000L, // 120s
            energyJoules = 5000.0,
            mobileBytes = (1.0 * ResourceRankingEngine.BYTES_PER_MB).toLong(),
            wifiBytes = (10.0 * ResourceRankingEngine.BYTES_PER_MB).toLong()
        )
        val heavyMobile = AppResourceMeasurement(
            packageName = "com.stream",
            appName = "StreamMob",
            isSystemApp = false,
            screenOnMs = 30_000L,
            energyJoules = 50.0,
            mobileBytes = (800.0 * ResourceRankingEngine.BYTES_PER_MB).toLong(),
            wifiBytes = 0L
        )
        val heavyWifi = AppResourceMeasurement(
            packageName = "com.cloud",
            appName = "CloudSync",
            isSystemApp = false,
            screenOnMs = 10_000L,
            energyJoules = 5.0,
            mobileBytes = 0L,
            wifiBytes = (2000.0 * ResourceRankingEngine.BYTES_PER_MB).toLong()
        )

        // Prioritize screen time heavily; raw Energy/Mobile/Wi-Fi champions must still be independent of weights!
        val coeff = ResourceScoringCoefficients(a = 100.0, b = 0.0, c = 0.0, d = 0.0, e = 1.0)
        val todayRanked = ResourceRankingEngine.rankMeasurements(
            listOf(heavyEnergy, heavyMobile, heavyScreen, heavyWifi),
            coeff
        )
        assertEquals("com.screen", todayRanked[0].packageName)

        val champions = ResourceRankingEngine.computeChampions(todayRanked)
        assertEquals("com.screen", champions.overallChampion?.packageName)
        assertEquals("com.screen", champions.screenTimeChampion?.packageName)
        assertEquals("com.game", champions.energyChampion?.packageName)
        assertEquals("com.stream", champions.mobileDataChampion?.packageName)
        assertEquals("com.cloud", champions.wifiChampion?.packageName)

        // Yesterday: HeavyGame was #1, Reader was #3 -> Today Reader is #1 (+2 climb)
        val yesterdayRanked = ResourceRankingEngine.rankMeasurements(
            listOf(
                heavyEnergy.copy(screenOnMs = 900_000L),
                heavyMobile.copy(screenOnMs = 500_000L),
                heavyScreen.copy(screenOnMs = 50_000L)
            ),
            coeff
        )
        assertEquals("com.screen", yesterdayRanked[2].packageName)

        val allTimeRanked = ResourceRankingEngine.rankMeasurements(
            listOf(heavyEnergy.copy(screenOnMs = 10_000_000L), heavyScreen),
            coeff
        )
        val achievements = ResourceRankingEngine.computeAchievements(
            todayEntries = todayRanked,
            yesterdayEntries = yesterdayRanked,
            weeklyEntries = todayRanked,
            allTimeEntries = allTimeRanked
        )
        assertEquals("com.screen", achievements.dailyChampion?.packageName)
        assertEquals("com.screen", achievements.weeklyChampion?.packageName)
        assertEquals("com.screen", achievements.biggestClimber?.packageName)
        assertTrue(achievements.biggestClimber!!.highlightValue.contains("+2"))
        assertEquals("com.game", achievements.hallOfFame?.packageName)
    }

    @Test
    fun `profiles round-trip custom serialization cleanly`() {
        assertTrue(ResourceRankingEngine.builtInProfiles.isEmpty())
        val customUser = RankingProfile(
            id = "user_gaming",
            name = "Gaming Focus",
            isBuiltIn = false,
            coefficients = ResourceScoringCoefficients(1.5, 3.0, 2.0, 0.25, 1.2)
        )
        val customSecond = RankingProfile(
            id = "user_commute",
            name = "Commute Data",
            isBuiltIn = false,
            coefficients = ResourceScoringCoefficients(0.1, 0.2, 0.3, 0.4, 2.0)
        )

        val json = ResourceRankingEngine.serializeCustomProfiles(listOf(customUser, customSecond))
        val parsed = ResourceRankingEngine.parseAllProfiles(json)

        assertEquals(2, parsed.size)
        val restoredUser = parsed.firstOrNull { it.id == "user_gaming" }
        val restoredSecond = parsed.firstOrNull { it.id == "user_commute" }
        assertEquals("Gaming Focus", restoredUser?.name)
        assertEquals(3.0, restoredUser!!.coefficients.b, 1e-6)
        assertEquals(1.2, restoredUser.coefficients.e, 1e-6)
        assertEquals(0.4, restoredSecond!!.coefficients.d, 1e-6)
        assertEquals(2.0, restoredSecond.coefficients.e, 1e-6)
    }

    @Test
    fun `viewmodel ranking gate suspends when disabled and recalculates from historical data when re-enabled`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<SupremeOnApplication>()
        val db = app.container.database
        val now = System.currentTimeMillis()
        val today = TimeAndFormatUtils.todayLocalDate(now)
        val hourStart = TimeAndFormatUtils.startOfLocalHour(now)

        db.usageDao().upsertAppIdentity(
            AppIdentityEntity(
                packageName = "com.example.demoapp",
                appName = "Demo App",
                uid = 10200,
                isSystemApp = false,
                firstSeenAt = now - 60_000L,
                lastSeenAt = now
            )
        )
        db.usageDao().upsertHourlyAppAggregate(
            HourlyAppAggregateEntity(
                packageName = "com.example.demoapp",
                hourStartEpoch = hourStart,
                localDate = today,
                year = 2026,
                month = 12,
                dayOfMonth = 15,
                hourOfDay = 12,
                totalForegroundMs = 100_000L, // 100s
                onBatteryForegroundMs = 100_000L,
                chargingForegroundMs = 0L,
                sessionCount = 1,
                launchCount = 1,
                attributedMah = 50.0,
                attributedEnergyJ = 200.0,
                wifiRxBytes = 2L * 1_048_576L,
                wifiTxBytes = 0L,
                mobileRxBytes = 1_048_576L,
                mobileTxBytes = 0L,
                measurementQuality = MeasurementQuality.MEASURED
            )
        )

        // Ensure disabled initially
        app.container.settingsStore.update {
            it.copy(
                resourceRankingEnabled = false,
                rankingWeightScreenTimeA = 1.0,
                rankingWeightEnergyB = 1.0,
                rankingWeightMobileDataC = 1.0,
                rankingWeightWifiDataD = 1.0,
                rankingMultiplierE = 1.0
            )
        }
        suspend fun pumpLooperUntil(maxRounds: Int = 30, condition: () -> Boolean = { false }) {
            repeat(maxRounds) {
                shadowOf(Looper.getMainLooper()).idle()
                if (condition()) return
                delay(40)
            }
            shadowOf(Looper.getMainLooper()).idle()
        }

        val vm = SupremeViewModel(app)
        val collectJob = launch { vm.resourceRankingState.collect { } }
        pumpLooperUntil(6)

        assertTrue(vm.resourceRankingState.value is ResourceRankingUiState.Disabled)

        // Enable ranking and verify historical calculation without duplicating rows
        vm.setResourceRankingEnabled(true)
        pumpLooperUntil(30) {
            val st = vm.resourceRankingState.value as? ResourceRankingUiState.Enabled
            st?.rankedApps?.any { it.packageName == "com.example.demoapp" } == true
        }

        val enabledState = vm.resourceRankingState.value
        assertTrue(enabledState is ResourceRankingUiState.Enabled)
        val state = enabledState as ResourceRankingUiState.Enabled
        assertEquals(RankingPeriod.TODAY, state.period)
        val demoEntry = state.rankedApps.firstOrNull { it.packageName == "com.example.demoapp" }
        assertTrue(demoEntry != null)
        // Score = (100*1 + 200*1 + 1*1 + 2*1) * 1 = 303.0
        assertEquals(303.0, demoEntry!!.finalScore, 1e-4)

        // Update coefficients dynamically and confirm instant score change
        vm.updateRankingCoefficients(ResourceScoringCoefficients(a = 2.0, b = 0.0, c = 10.0, d = 1.0, e = 2.0))
        pumpLooperUntil(30) {
            val st = vm.resourceRankingState.value as? ResourceRankingUiState.Enabled
            st?.coefficients?.a == 2.0 && st.coefficients.e == 2.0
        }
        val updatedState = vm.resourceRankingState.value as ResourceRankingUiState.Enabled
        val updatedEntry = updatedState.rankedApps.first { it.packageName == "com.example.demoapp" }
        // Score = (100*2 + 200*0 + 1*10 + 2*1) * 2 = (200 + 0 + 10 + 2) * 2 = 424.0
        assertEquals(424.0, updatedEntry.finalScore, 1e-4)

        // Disable again: suspends cleanly while preserving historical records
        vm.setResourceRankingEnabled(false)
        pumpLooperUntil(30) { vm.resourceRankingState.value is ResourceRankingUiState.Disabled }
        assertTrue(vm.resourceRankingState.value is ResourceRankingUiState.Disabled)
        assertTrue(db.usageDao().countHourlyAppAggregates() >= 1)

        // Restore default off/defaults cleanup
        vm.restoreDefaultRankingCoefficients()
        pumpLooperUntil(5)
        collectJob.cancel()
        pumpLooperUntil(3)
    }
}
