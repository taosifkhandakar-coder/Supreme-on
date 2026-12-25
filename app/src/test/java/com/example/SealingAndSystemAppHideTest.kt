package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDailyRecordRow
import com.example.data.db.DailyAggregateEntity
import com.example.data.db.EstimatedDailyEntity
import com.example.data.db.EstimatedHourlyAppEntity
import com.example.data.db.EstimatedHourlyDeviceEntity
import com.example.data.db.HourlyAppAggregateEntity
import com.example.data.db.HourlyDeviceAggregateEntity
import com.example.data.db.MeasurementQuality
import com.example.data.db.RecoveredHourlyAppScreenEntity
import com.example.data.db.RecoveredHourlyDeviceScreenEntity
import com.example.data.db.SupremeOnDatabase
import com.example.data.prefs.SettingsBackupCodec
import com.example.data.prefs.SettingsStore
import com.example.data.prefs.SupremeSettings
import com.example.domain.AggregationAndCleanupEngine
import com.example.domain.EstimationCoordinator
import com.example.domain.EstimationRepository
import com.example.domain.ScreenTimeDisplayMode
import com.example.domain.SystemAppScreenTimeFilter
import com.example.domain.TimeAndFormatUtils
import com.example.domain.WeeklyAnalyticsEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SealingAndSystemAppHideTest {

    private val min = 60_000L
    private val hour = 3_600_000L
    private val day = 24L * hour

    private fun createInMemoryDb(context: Context): SupremeOnDatabase =
        Room.inMemoryDatabaseBuilder(context, SupremeOnDatabase::class.java)
            .allowMainThreadQueries()
            .build()

    private fun localHourEpoch(daysOffsetFromNow: Int, h: Int, nowMs: Long): Long {
        val cal = Calendar.getInstance(TimeZone.getDefault()).apply {
            timeInMillis = TimeAndFormatUtils.startOfLocalDay(nowMs)
            add(Calendar.DAY_OF_YEAR, daysOffsetFromNow)
            set(Calendar.HOUR_OF_DAY, h)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    @Test
    fun sealAggregatedDataOlderThanTenDays_sealsOnlyOverTenDays_andBlocksMutations() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = createInMemoryDb(context)
        val settings = SettingsStore(context)
        settings.resetForTesting()
        val engine = AggregationAndCleanupEngine(db, settings)
        val nowMs = System.currentTimeMillis()

        val oldHour = localHourEpoch(daysOffsetFromNow = -12, h = 10, nowMs = nowMs)
        val oldDate = TimeAndFormatUtils.formatLocalDate(oldHour)
        val recentHour = localHourEpoch(daysOffsetFromNow = -3, h = 10, nowMs = nowMs)
        val recentDate = TimeAndFormatUtils.formatLocalDate(recentHour)
        val calOld = Calendar.getInstance().apply { timeInMillis = oldHour }
        val calRec = Calendar.getInstance().apply { timeInMillis = recentHour }

        // Insert >10d M+H row and <=10d M+H row
        db.usageDao().upsertHourlyAppAggregate(
            HourlyAppAggregateEntity(
                packageName = "com.example.video",
                hourStartEpoch = oldHour,
                localDate = oldDate,
                year = calOld.get(Calendar.YEAR),
                month = calOld.get(Calendar.MONTH) + 1,
                dayOfMonth = calOld.get(Calendar.DAY_OF_MONTH),
                hourOfDay = 10,
                totalForegroundMs = 20 * min,
                onBatteryForegroundMs = 20 * min,
                chargingForegroundMs = 0L,
                sessionCount = 1,
                launchCount = 1,
                attributedMah = 100.0,
                attributedEnergyJ = 1400.0,
                wifiRxBytes = null,
                wifiTxBytes = null,
                mobileRxBytes = null,
                mobileTxBytes = null,
                recoveredForegroundMs = 15 * min,
                recoveredAttributedMah = 75.0,
                isSealed = false
            )
        )
        db.usageDao().upsertHourlyDeviceAggregate(
            HourlyDeviceAggregateEntity(
                hourStartEpoch = oldHour,
                localDate = oldDate,
                year = calOld.get(Calendar.YEAR),
                month = calOld.get(Calendar.MONTH) + 1,
                dayOfMonth = calOld.get(Calendar.DAY_OF_MONTH),
                hourOfDay = 10,
                screenOnMs = 20 * min,
                screenOffMs = 40 * min,
                wholeDeviceDischargeMah = 120.0,
                screenOnDischargeMah = 100.0,
                screenOffDischargeMah = 20.0,
                appAttributedMah = 100.0,
                unallocatedMah = 0.0,
                reconciliationAdjustmentMah = 0.0,
                totalEnergyJ = 1600.0,
                screenOffEnergyJ = 200.0,
                wifiRxBytes = null,
                wifiTxBytes = null,
                mobileRxBytes = null,
                mobileTxBytes = null,
                recoveredScreenOnMs = 15 * min,
                isSealed = false
            )
        )
        db.usageDao().upsertDailyAggregate(
            DailyAggregateEntity(
                localDate = oldDate,
                year = calOld.get(Calendar.YEAR),
                month = calOld.get(Calendar.MONTH) + 1,
                dayOfMonth = calOld.get(Calendar.DAY_OF_MONTH),
                screenOnMs = 35 * min,
                screenOffMs = 40 * min,
                combinedAppForegroundMs = 35 * min,
                appsUsedCount = 1,
                totalSessions = 1,
                wholeDeviceDischargeMah = 120.0,
                appAttributedMah = 100.0,
                screenOffDischargeMah = 20.0,
                unallocatedMah = 0.0,
                totalEnergyJ = 1600.0,
                chargingSessionsCount = 0,
                wifiRxBytes = null,
                wifiTxBytes = null,
                mobileRxBytes = null,
                mobileTxBytes = null,
                usbConnectionsCount = 0
            )
        )
        db.usageDao().upsertHourlyAppAggregate(
            HourlyAppAggregateEntity(
                packageName = "com.example.video",
                hourStartEpoch = recentHour,
                localDate = recentDate,
                year = calRec.get(Calendar.YEAR),
                month = calRec.get(Calendar.MONTH) + 1,
                dayOfMonth = calRec.get(Calendar.DAY_OF_MONTH),
                hourOfDay = 10,
                totalForegroundMs = 10 * min,
                onBatteryForegroundMs = 10 * min,
                chargingForegroundMs = 0L,
                sessionCount = 1,
                launchCount = 1,
                attributedMah = 50.0,
                attributedEnergyJ = 700.0,
                wifiRxBytes = null,
                wifiTxBytes = null,
                mobileRxBytes = null,
                mobileTxBytes = null,
                isSealed = false
            )
        )
        db.usageDao().upsertHourlyDeviceAggregate(
            HourlyDeviceAggregateEntity(
                hourStartEpoch = recentHour,
                localDate = recentDate,
                year = calRec.get(Calendar.YEAR),
                month = calRec.get(Calendar.MONTH) + 1,
                dayOfMonth = calRec.get(Calendar.DAY_OF_MONTH),
                hourOfDay = 10,
                screenOnMs = 10 * min,
                screenOffMs = 50 * min,
                wholeDeviceDischargeMah = 60.0,
                screenOnDischargeMah = 50.0,
                screenOffDischargeMah = 10.0,
                appAttributedMah = 50.0,
                unallocatedMah = 0.0,
                reconciliationAdjustmentMah = 0.0,
                totalEnergyJ = 800.0,
                screenOffEnergyJ = 100.0,
                wifiRxBytes = null,
                wifiTxBytes = null,
                mobileRxBytes = null,
                mobileTxBytes = null,
                isSealed = false
            )
        )

        val beforeStatus = engine.getSealStatus(nowMs)
        assertEquals(1, beforeStatus.unsealedOverTenDaysAppRows)
        assertEquals(1, beforeStatus.unsealedOverTenDaysDeviceRows)

        val sealRes = engine.sealAggregatedDataOlderThanTenDays(nowMs = nowMs)
        assertEquals(1, sealRes.newlySealedAppRows)
        assertEquals(1, sealRes.newlySealedDeviceRows)
        assertTrue(sealRes.watermarkAdvanced)

        val oldAppAfter = db.usageDao().getHourlyAppAggregate("com.example.video", oldHour)!!
        val oldDevAfter = db.usageDao().getHourlyDeviceAggregate(oldHour)!!
        val recAppAfter = db.usageDao().getHourlyAppAggregate("com.example.video", recentHour)!!
        assertTrue(oldAppAfter.isSealed)
        assertTrue(oldDevAfter.isSealed)
        assertFalse(recAppAfter.isSealed)

        // Attempt mutating sealed measured & recovered rows + rebuilding sealed daily aggregate
        db.usageDao().upsertMeasuredHourlyAppPreservingRecovered(
            oldAppAfter.copy(totalForegroundMs = 59 * min, attributedMah = 999.0)
        )
        db.usageDao().upsertMeasuredHourlyDevicePreservingRecovered(
            oldDevAfter.copy(screenOnMs = 59 * min, wholeDeviceDischargeMah = 999.0)
        )
        db.recoveredScreenDao().upsertRecoveredHourlyApp(
            RecoveredHourlyAppScreenEntity(
                packageName = "com.example.video",
                hourStartEpoch = oldHour,
                localDate = oldDate,
                year = calOld.get(Calendar.YEAR),
                month = calOld.get(Calendar.MONTH) + 1,
                dayOfMonth = calOld.get(Calendar.DAY_OF_MONTH),
                hourOfDay = 10,
                totalForegroundMs = 55 * min,
                sessionCount = 2,
                attributedMah = 888.0,
                isSealed = false,
                updatedAtMs = nowMs
            )
        )
        db.recoveredScreenDao().upsertRecoveredHourlyDevice(
            RecoveredHourlyDeviceScreenEntity(
                hourStartEpoch = oldHour,
                localDate = oldDate,
                year = calOld.get(Calendar.YEAR),
                month = calOld.get(Calendar.MONTH) + 1,
                dayOfMonth = calOld.get(Calendar.DAY_OF_MONTH),
                hourOfDay = 10,
                screenOnMs = 55 * min,
                screenOffMs = 5 * min,
                isSealed = false,
                updatedAtMs = nowMs
            )
        )
        engine.rebuildDailyAggregateForDate(oldDate)

        // Verify zero mutation occurred
        val oldAppFinal = db.usageDao().getHourlyAppAggregate("com.example.video", oldHour)!!
        val oldDevFinal = db.usageDao().getHourlyDeviceAggregate(oldHour)!!
        val oldDailyFinal = db.usageDao().getDailyAggregatesInRangeSync(oldDate, oldDate).firstOrNull()
        assertEquals(20 * min, oldAppFinal.totalForegroundMs)
        assertEquals(15 * min, oldAppFinal.recoveredForegroundMs)
        assertEquals(100.0, oldAppFinal.attributedMah!!, 0.001)
        assertEquals(75.0, oldAppFinal.recoveredAttributedMah!!, 0.001)
        assertEquals(20 * min, oldDevFinal.screenOnMs)
        assertEquals(15 * min, oldDevFinal.recoveredScreenOnMs)
        assertNotNull(oldDailyFinal)
        assertEquals(35 * min, oldDailyFinal!!.screenOnMs)

        db.close()
    }

    @Test
    fun recalculateNow_doesNotModifyOrDeleteSealedRecoveredOrEstimatedRows() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = createInMemoryDb(context)
        val settings = SettingsStore(context)
        settings.resetForTesting()
        settings.update { it.copy(designCapacityMah = 5000.0) }
        val nowMs = System.currentTimeMillis()

        val oldHour = localHourEpoch(daysOffsetFromNow = -14, h = 11, nowMs = nowMs)
        val oldDate = TimeAndFormatUtils.formatLocalDate(oldHour)
        val calOld = Calendar.getInstance().apply { timeInMillis = oldHour }

        // Seed >10d recovered row (initially unsealed flag to prove recalculateNow seals it first!)
        db.usageDao().upsertHourlyAppAggregate(
            HourlyAppAggregateEntity(
                packageName = "com.example.reader",
                hourStartEpoch = oldHour,
                localDate = oldDate,
                year = calOld.get(Calendar.YEAR),
                month = calOld.get(Calendar.MONTH) + 1,
                dayOfMonth = calOld.get(Calendar.DAY_OF_MONTH),
                hourOfDay = 11,
                totalForegroundMs = 0L,
                onBatteryForegroundMs = 0L,
                chargingForegroundMs = 0L,
                sessionCount = 0,
                launchCount = 0,
                attributedMah = null,
                attributedEnergyJ = null,
                wifiRxBytes = null,
                wifiTxBytes = null,
                mobileRxBytes = null,
                mobileTxBytes = null,
                measurementQuality = MeasurementQuality.RECOVERY_ONLY,
                recoveredForegroundMs = 30 * min,
                recoveredAttributedMah = 111.5,
                recoveredAttributedEnergyJ = 1545.0,
                recoveredQuality = MeasurementQuality.RECOVERY_ESTIMATED,
                isSealed = false
            )
        )
        db.usageDao().upsertHourlyDeviceAggregate(
            HourlyDeviceAggregateEntity(
                hourStartEpoch = oldHour,
                localDate = oldDate,
                year = calOld.get(Calendar.YEAR),
                month = calOld.get(Calendar.MONTH) + 1,
                dayOfMonth = calOld.get(Calendar.DAY_OF_MONTH),
                hourOfDay = 11,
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
                wifiRxBytes = null,
                wifiTxBytes = null,
                mobileRxBytes = null,
                mobileTxBytes = null,
                quality = MeasurementQuality.RECOVERY_ONLY,
                recoveredScreenOnMs = 30 * min,
                recoveredWholeDeviceDischargeMah = 111.5,
                recoveredQuality = MeasurementQuality.RECOVERY_ESTIMATED,
                isSealed = false
            )
        )
        // Seed sealed estimated rows for the same >10d date
        db.estimationDao().upsertEstimatedHourlyApp(
            EstimatedHourlyAppEntity(
                packageName = "com.example.reader",
                hourStartEpoch = oldHour,
                localDate = oldDate,
                year = calOld.get(Calendar.YEAR),
                month = calOld.get(Calendar.MONTH) + 1,
                dayOfMonth = calOld.get(Calendar.DAY_OF_MONTH),
                hourOfDay = 11,
                totalForegroundMs = 30 * min,
                onBatteryForegroundMs = 30 * min,
                chargingForegroundMs = 0L,
                sessionCount = 1,
                launchCount = 1,
                attributedMah = 111.5,
                attributedEnergyJ = 1545.0,
                wifiRxBytes = null,
                wifiTxBytes = null,
                mobileRxBytes = null,
                mobileTxBytes = null,
                measurementQuality = MeasurementQuality.RECOVERY_ESTIMATED,
                sourceTier = "TEST_SEALED",
                confidence = 0.85,
                modelVersion = 1,
                computedAtMs = oldHour + hour
            )
        )
        db.estimationDao().upsertEstimatedHourlyDevices(
            listOf(
                EstimatedHourlyDeviceEntity(
                    hourStartEpoch = oldHour,
                    localDate = oldDate,
                    year = calOld.get(Calendar.YEAR),
                    month = calOld.get(Calendar.MONTH) + 1,
                    dayOfMonth = calOld.get(Calendar.DAY_OF_MONTH),
                    hourOfDay = 11,
                    screenOnMs = 30 * min,
                    screenOffMs = 30 * min,
                    wholeDeviceDischargeMah = 111.5,
                    screenOnDischargeMah = 111.5,
                    screenOffDischargeMah = 0.0,
                    appAttributedMah = 111.5,
                    unallocatedMah = 0.0,
                    reconciliationAdjustmentMah = 0.0,
                    totalEnergyJ = 1545.0,
                    screenOffEnergyJ = 0.0,
                    wifiRxBytes = null,
                    wifiTxBytes = null,
                    mobileRxBytes = null,
                    mobileTxBytes = null,
                    quality = MeasurementQuality.RECOVERY_ESTIMATED,
                    confidence = 0.85,
                    modelVersion = 1,
                    computedAtMs = oldHour + hour
                )
            )
        )
        db.estimationDao().upsertEstimatedDaily(
            EstimatedDailyEntity(
                localDate = oldDate,
                year = calOld.get(Calendar.YEAR),
                month = calOld.get(Calendar.MONTH) + 1,
                dayOfMonth = calOld.get(Calendar.DAY_OF_MONTH),
                screenOnMs = 30 * min,
                screenOffMs = 30 * min,
                combinedAppForegroundMs = 30 * min,
                appsUsedCount = 1,
                totalSessions = 1,
                wholeDeviceDischargeMah = 111.5,
                appAttributedMah = 111.5,
                screenOffDischargeMah = 0.0,
                unallocatedMah = 0.0,
                totalEnergyJ = 1545.0,
                chargingSessionsCount = 0,
                wifiRxBytes = null,
                wifiTxBytes = null,
                mobileRxBytes = null,
                mobileTxBytes = null,
                usbConnectionsCount = 0
            )
        )

        val coordinator = EstimationCoordinator(db, settings, EstimationRepository(db))
        val outcome = coordinator.recalculateNow(reason = "manual", forceFull = true)
        assertTrue(outcome.message.contains("sealed", ignoreCase = true))

        // Unified row is now marked sealed and completely unchanged
        val appRow = db.usageDao().getHourlyAppAggregate("com.example.reader", oldHour)!!
        assertTrue(appRow.isSealed)
        assertEquals(30 * min, appRow.recoveredForegroundMs)
        assertEquals(111.5, appRow.recoveredAttributedMah!!, 0.001)
        assertEquals(1545.0, appRow.recoveredAttributedEnergyJ!!, 0.001)

        // Estimated rows for >10d date were NOT deleted or overwritten
        val estApps = db.estimationDao().getEstimatedHourlyAppsForDateSync(oldDate)
        val estDevs = db.estimationDao().getEstimatedHourlyDevicesForDateSync(oldDate)
        val estDaily = db.estimationDao().getAllEstimatedDailySync().firstOrNull { it.localDate == oldDate }
        assertEquals(1, estApps.size)
        assertEquals("TEST_SEALED", estApps.first().sourceTier)
        assertEquals(111.5, estApps.first().attributedMah!!, 0.001)
        assertEquals(1, estDevs.size)
        assertNotNull(estDaily)
        assertEquals(111.5, estDaily!!.wholeDeviceDischargeMah!!, 0.001)

        db.close()
    }

    @Test
    fun hideSystemAppsScreenTime_defaultsOn_andPersistsInBackupCodec() {
        val defaults = SupremeSettings()
        assertTrue(defaults.hideSystemAppsScreenTime)

        val encodedOff = SettingsBackupCodec.encodeToJson(defaults.copy(hideSystemAppsScreenTime = false))
        val decodedOff = SettingsBackupCodec.mergeIntoCurrent(defaults, encodedOff, mergedInstallEpochMs = 0L)
        assertFalse(decodedOff.merged.hideSystemAppsScreenTime)

        val encodedLegacy = SettingsBackupCodec.encodeToJson(defaults).apply {
            remove("hideSystemAppsScreenTime")
            remove("rankingMinOnBatteryMinutes")
        }
        val decodedLegacy = SettingsBackupCodec.mergeIntoCurrent(defaults, encodedLegacy, mergedInstallEpochMs = 0L)
        assertTrue(decodedLegacy.merged.hideSystemAppsScreenTime)
        assertEquals(10, decodedLegacy.merged.rankingMinOnBatteryMinutes)

        val encodedCustomMin = SettingsBackupCodec.encodeToJson(defaults.copy(rankingMinOnBatteryMinutes = 15))
        val decodedCustomMin = SettingsBackupCodec.mergeIntoCurrent(defaults, encodedCustomMin, mergedInstallEpochMs = 0L)
        assertEquals(15, decodedCustomMin.merged.rankingMinOnBatteryMinutes)
    }

    @Test
    fun systemAppFilter_hidesLegitimateSystemApps_preservesPreinstalledUserApps_andAdjustsWeeklyTotals() {
        // Hidden when ON
        assertTrue(SystemAppScreenTimeFilter.shouldHideFromScreenTime("com.android.settings", true, hideSystemApps = true))
        assertTrue(SystemAppScreenTimeFilter.shouldHideFromScreenTime("com.xiaomi.misettings", true, hideSystemApps = true))
        assertTrue(SystemAppScreenTimeFilter.shouldHideFromScreenTime("com.miui.home", true, hideSystemApps = true))
        assertTrue(SystemAppScreenTimeFilter.shouldHideFromScreenTime("com.google.android.packageinstaller", true, hideSystemApps = true))
        assertTrue(SystemAppScreenTimeFilter.shouldHideFromScreenTime("com.android.systemui", true, hideSystemApps = true))
        assertTrue(SystemAppScreenTimeFilter.shouldHideFromScreenTime("com.miui.securitycenter", true, hideSystemApps = true))

        // Visible when ON: regular user apps & preinstalled user-facing apps
        assertFalse(SystemAppScreenTimeFilter.shouldHideFromScreenTime("com.google.android.youtube", true, hideSystemApps = true))
        assertFalse(SystemAppScreenTimeFilter.shouldHideFromScreenTime("com.android.chrome", true, hideSystemApps = true))
        assertFalse(SystemAppScreenTimeFilter.shouldHideFromScreenTime("com.google.android.gm", true, hideSystemApps = true))
        assertFalse(SystemAppScreenTimeFilter.shouldHideFromScreenTime("com.whatsapp", false, hideSystemApps = true))

        // Visible when OFF
        assertFalse(SystemAppScreenTimeFilter.shouldHideFromScreenTime("com.android.settings", true, hideSystemApps = false))
        assertFalse(SystemAppScreenTimeFilter.shouldHideFromScreenTime("com.miui.home", true, hideSystemApps = false))

        // Weekly totals subtract hidden system apps without altering battery/network metrics
        val date = "2026-12-16"
        val daily = DailyAggregateEntity(
            localDate = date, year = 2026, month = 12, dayOfMonth = 16,
            screenOnMs = 120 * min, screenOffMs = 60 * min, combinedAppForegroundMs = 120 * min,
            appsUsedCount = 3, totalSessions = 5,
            wholeDeviceDischargeMah = 600.0, appAttributedMah = 500.0, screenOffDischargeMah = 100.0,
            unallocatedMah = 0.0, totalEnergyJ = 8000.0, chargingSessionsCount = 1,
            wifiRxBytes = 10_000L, wifiTxBytes = 2_000L, mobileRxBytes = 5_000L, mobileTxBytes = 1_000L,
            usbConnectionsCount = 0
        )
        val appRecords = listOf(
            AppDailyRecordRow("com.google.android.youtube", "YouTube", true, date, 90 * min, 90 * min, 0L, 2, 2, 400.0, 6000.0, 9_000L, 1_500L, null, null),
            AppDailyRecordRow("com.miui.home", "System Launcher", true, date, 20 * min, 20 * min, 0L, 2, 2, 60.0, 1200.0, null, null, null, null),
            AppDailyRecordRow("com.android.settings", "Settings", true, date, 10 * min, 10 * min, 0L, 1, 1, 40.0, 800.0, null, null, null, null)
        )
        val hiddenMap = SystemAppScreenTimeFilter.hiddenSystemMsByDate(appRecords, hideSystemApps = true)
        assertEquals(30 * min, hiddenMap[date])

        val filteredDay = WeeklyAnalyticsEngine.buildAuthoritativeDayRecord(
            localDate = date,
            todayDate = "2026-12-18",
            dailyMap = mapOf(date to daily),
            trackingEvidenceDates = setOf(date),
            liveToday = null,
            displayMode = ScreenTimeDisplayMode.COMPLETE,
            hiddenSystemMsByDate = hiddenMap
        )
        val fullDay = WeeklyAnalyticsEngine.buildAuthoritativeDayRecord(
            localDate = date,
            todayDate = "2026-12-18",
            dailyMap = mapOf(date to daily),
            trackingEvidenceDates = setOf(date),
            liveToday = null,
            displayMode = ScreenTimeDisplayMode.COMPLETE,
            hiddenSystemMsByDate = emptyMap()
        )
        assertEquals(90 * min, filteredDay.screenOnMs)
        assertEquals(120 * min, fullDay.screenOnMs)
        // Battery and network remain untouched
        assertEquals(600.0, filteredDay.wholeDeviceDischargeMah!!, 0.001)
        assertEquals(10_000L, filteredDay.wifiRxBytes)
        assertEquals(5_000L, filteredDay.mobileRxBytes)
    }
}
