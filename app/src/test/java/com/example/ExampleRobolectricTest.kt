package com.example

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.monitoring.LiveBatterySnapshot
import com.example.ui.viewmodel.SupremeViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  private suspend fun pumpMainLooper(rounds: Int = 5, stepMs: Long = 40L) {
    repeat(rounds) {
      delay(stepMs)
      shadowOf(Looper.getMainLooper()).idleFor(stepMs, TimeUnit.MILLISECONDS)
    }
  }

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("Supreme ON", appName)
  }

  @Test
  fun `auto ui refresh propagates live telemetry and manual refresh pulls frozen updates read-only`() = runBlocking {
    val app = ApplicationProvider.getApplicationContext<SupremeOnApplication>()
    val bus = app.container.telemetryBus
    val db = app.container.database

    // Ensure Auto UI Refresh starts enabled
    app.container.settingsStore.update { it.copy(autoUiRefreshEnabled = true) }

    val vm = SupremeViewModel(app)
    pumpMainLooper()

    val refreshCalls = AtomicInteger(0)
    bus.readOnlyRefreshHandler = {
      refreshCalls.incrementAndGet()
      bus.updateBattery(
        bus.battery.value.copy(
          levelPct = 77,
          powerWatts = 2.45,
          lastMeasurementEpochMs = System.currentTimeMillis()
        )
      )
    }

    // 1. With Auto UI Refresh ON, background bus updates immediately update UI flows
    bus.updateBattery(
      LiveBatterySnapshot(
        levelPct = 84,
        isCharging = false,
        statusLabel = "Discharging",
        powerWatts = 1.9,
        lastMeasurementEpochMs = System.currentTimeMillis()
      )
    )
    bus.updateTodaySummaryCounters(42_000L, 12.5, 1.9)
    pumpMainLooper()
    assertEquals(84, vm.liveBattery.value.levelPct)
    assertEquals(42_000L, vm.todayScreenOnLiveMs.value)

    // 2. With Auto UI Refresh OFF, background bus updates do NOT mutate visible UI flows
    app.container.settingsStore.update { it.copy(autoUiRefreshEnabled = false) }
    pumpMainLooper()
    bus.updateBattery(
      bus.battery.value.copy(
        levelPct = 80,
        lastMeasurementEpochMs = System.currentTimeMillis()
      )
    )
    bus.updateTodaySummaryCounters(99_000L, 25.0, 2.1)
    pumpMainLooper()
    assertEquals(84, vm.liveBattery.value.levelPct)
    assertEquals(42_000L, vm.todayScreenOnLiveMs.value)

    // 3. Manual refresh invokes readOnlyRefreshHandler, updates UI immediately, and writes 0 samples
    val rawBatteryBefore = db.batteryDao().countAllRawSamples()
    val rawFgBefore = db.usageDao().countRawForegroundSessions()
    val tickBefore = vm.refreshTick.value

    vm.manualRefreshVisibleUi(showFeedback = true)
    repeat(30) {
      shadowOf(Looper.getMainLooper()).idleFor(100, TimeUnit.MILLISECONDS)
      if (vm.statusBanner.value?.startsWith("Refreshed") == true) return@repeat
      delay(30L)
    }
    shadowOf(Looper.getMainLooper()).idle()

    assertTrue(refreshCalls.get() >= 1)
    assertEquals(77, vm.liveBattery.value.levelPct)
    assertEquals(99_000L, vm.todayScreenOnLiveMs.value)
    assertNotEquals(tickBefore, vm.refreshTick.value)
    assertTrue(vm.statusBanner.value?.startsWith("Refreshed") == true)
    assertEquals(rawBatteryBefore, db.batteryDao().countAllRawSamples())
    assertEquals(rawFgBefore, db.usageDao().countRawForegroundSessions())
  }
}

