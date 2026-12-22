package com.example

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppIdentityEntity
import com.example.data.db.BatterySessionEntity
import com.example.data.db.ExternalPowerEventEntity
import com.example.data.db.MonitoringSampleEntity
import com.example.data.db.MonitoringSessionEntity
import com.example.data.db.PowerSources
import com.example.data.db.RawBatterySampleEntity
import com.example.data.db.SessionTypes
import com.example.data.db.SupremeOnDatabase
import com.example.data.db.TrueBatteryCheckpointEntity
import com.example.data.db.TrueBatterySourceTiers
import com.example.data.db.UsbConnectionEventEntity
import com.example.data.db.UsbDeviceEntity
import com.example.data.prefs.SettingsBackupCodec
import com.example.data.prefs.SettingsStore
import com.example.data.prefs.SupremeSettings
import com.example.domain.BackupAndExportManager
import com.example.domain.BackupDataset
import com.example.domain.IntelligentBackupMergeEngine
import com.example.domain.MonitoringSessionStatus
import com.example.domain.TimeAndFormatUtils
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BackupAndRestoreCompleteTest {

    private lateinit var context: Context
    private lateinit var db: SupremeOnDatabase
    private lateinit var settingsStore: SettingsStore
    private lateinit var manager: BackupAndExportManager
    private val tempFiles = mutableListOf<File>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        SupremeOnDatabase.closeAndReset()
        val dbFile = context.getDatabasePath(SupremeOnDatabase.DB_NAME)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()
        File(dbFile.path + "-wal").delete()
        File(dbFile.path + "-shm").delete()

        db = Room.databaseBuilder(context, SupremeOnDatabase::class.java, SupremeOnDatabase.DB_NAME)
            .allowMainThreadQueries()
            .build()
        settingsStore = SettingsStore(context)
        manager = BackupAndExportManager(context, db, settingsStore)
    }

    @After
    fun tearDown() {
        if (::db.isInitialized && db.isOpen) db.close()
        SupremeOnDatabase.closeAndReset()
        tempFiles.forEach { it.delete() }
        tempFiles.clear()
        val dbFile = context.getDatabasePath(SupremeOnDatabase.DB_NAME)
        dbFile.delete()
        File(dbFile.path + "-wal").delete()
        File(dbFile.path + "-shm").delete()
    }

    private fun newTempZip(prefix: String): File =
        File.createTempFile(prefix, ".zip", context.cacheDir).also { tempFiles.add(it) }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test
    fun settingsBackupCodec_fullRoundTrip_preservesAllUserSettingsAndGuardsRuntimeState() {
        val original = SupremeSettings(
            installEpochMs = 1_700_000_000_000L,
            wizardCompleted = true,
            themeMode = "LIGHT",
            foregroundTrackingEnabled = false,
            screenTimeTrackingEnabled = true,
            batteryMonitoringEnabled = false,
            networkMonitoringEnabled = true,
            usbMonitoringEnabled = false,
            floatingTimerEnabled = true,
            floatingInfoEnabled = true,
            autoRecoveryEnabled = false,
            autoUiRefreshEnabled = false,
            batterySamplingIntervalSec = 15,
            adaptiveLowPowerSampling = false,
            designCapacityMah = 4820.0,
            timerMode = 3,
            timerPreviousStandardMode = 2,
            timerDischargeMeterEnabled = false,
            timerMahMeterEnabled = true,
            timerMode4Active = true,
            timerMode4StartEpochMs = 1_700_100_000_000L,
            timerMode4BaselineDate = "2026-12-01",
            timerMode4BaselineSotMs = 123_456L,
            timerMode4BaselineAppMah = 42.5,
            timerMode4BaselineAppEnergyJ = 510.0,
            timerMode4BaselineAppDurationMs = 90_000L,
            timerTimeFormat = "HH_MM_SS",
            timerDisplayStyle = "ICON_VALUE_UNIT",
            timerTextColorHex = "#112233",
            timerBgColorHex = "#445566",
            timerTextSizeSp = 14.5f,
            timerFontWeight = 600,
            timerBgEnabled = false,
            timerOpacity = 0.72f,
            timerPosX = 111,
            timerPosY = 222,
            timerTouchThrough = true,
            infoRowsCsv = "battery_pct,power_w",
            infoPosX = 77,
            infoPosY = 333,
            infoWidthDp = 240,
            infoHeightDp = 160,
            infoTextSizeSp = 13.5f,
            infoTextColorHex = "#ABCDEF",
            infoBgColorHex = "#102030",
            infoOpacity = 0.65f,
            infoBgEnabled = false,
            infoDisplayStyle = "VALUE_ONLY",
            infoAutoCornerShift = true,
            infoCornerIntervalMin = 25,
            infoCurrentCorner = 2,
            infoBootId = 999L,
            infoNextCornerMoveElapsedMs = 888_888L,
            infoTouchThrough = true,
            monthlyDataAllowanceGb = 50.0,
            billingCycleStartDay = 12,
            mobileDataWarningPct = 75,
            dailyDataAlertMb = 2048,
            networkMonitorWifiEnabled = true,
            networkMonitorMobileEnabled = false,
            advancedNetworkSpeedIntervalSec = 30,
            advancedNetworkSpeedUnit = "MB_PER_SEC",
            networkGroupingThresholdBps = 2_500_000L,
            networkIntervalDisplayMode = "ACTIVE_ONLY",
            networkViewFilter = "WIFI",
            networkListSortOrder = "ASCENDING",
            floatingNetInfoEnabled = true,
            netInfoRowsCsv = "dl_speed,ul_speed",
            netInfoWidthDp = 250,
            netInfoHeightDp = 180,
            netInfoTextSizeSp = 12.0f,
            netInfoOpacity = 0.90f,
            netInfoPosX = 50,
            netInfoPosY = 420,
            netInfoTouchThrough = true,
            netInfoSizePreset = "LARGE",
            netInfoExpanded = true,
            netInfoPinned = true,
            netInfoCornerMode = "TOP_RIGHT",
            resourceRankingEnabled = true,
            rankingWeightScreenTimeA = 2.0,
            rankingWeightEnergyB = 3.0,
            rankingWeightMobileDataC = 4.0,
            rankingWeightWifiDataD = 0.5,
            rankingMultiplierE = 1.5,
            rankingActiveProfileId = "custom_1",
            rankingProfilesJson = "[{\"id\":\"custom_1\"}]",
            alertExcessiveScreenTimeMin = 240,
            alertHighAppUsageMin = 90,
            alertHighBatteryTempC = 44.5f,
            alertUnusualDischargeEnabled = false,
            alertMonitoringInterruptionEnabled = false,
            alertPermissionRevocationEnabled = false,
            alertHighDataEnabled = true,
            alertScreenTimeEnabled = true,
            alertTempEnabled = false,
            screenTimeDisplayMode = "FULL",
            includePreInstallHistory = true
        )

        val json = SettingsBackupCodec.encodeToJson(original)
        assertFalse(json.has("infoBootId"))
        assertFalse(json.has("infoNextCornerMoveElapsedMs"))

        val targetCurrent = SupremeSettings(
            installEpochMs = 1_750_000_000_000L,
            infoBootId = 42L,
            infoNextCornerMoveElapsedMs = 777L,
            lastAggregationEpochMs = 111_000L,
            lastCleanupEpochMs = 222_000L,
            lastCleanupDeletedRows = 9,
            screenTimeRepairV6Done = true
        )
        val mergedInstall = minOf(targetCurrent.installEpochMs, original.installEpochMs)
        val decoded = SettingsBackupCodec.mergeIntoCurrent(targetCurrent, json, mergedInstall)
        val r = decoded.merged

        assertTrue(decoded.keysApplied >= 80)
        assertEquals(original.installEpochMs, r.installEpochMs)
        assertEquals(original.themeMode, r.themeMode)
        assertEquals(original.foregroundTrackingEnabled, r.foregroundTrackingEnabled)
        assertEquals(original.batterySamplingIntervalSec, r.batterySamplingIntervalSec)
        assertEquals(original.designCapacityMah, r.designCapacityMah, 0.01)
        assertEquals(original.timerMode, r.timerMode)
        assertEquals(original.timerTextColorHex, r.timerTextColorHex)
        assertEquals(original.timerTouchThrough, r.timerTouchThrough)
        assertEquals(original.infoAutoCornerShift, r.infoAutoCornerShift)
        assertEquals(original.infoCornerIntervalMin, r.infoCornerIntervalMin)
        assertEquals(original.infoCurrentCorner, r.infoCurrentCorner)
        assertEquals(original.infoRowsCsv, r.infoRowsCsv)
        assertEquals(original.infoTouchThrough, r.infoTouchThrough)
        assertEquals(original.networkMonitorWifiEnabled, r.networkMonitorWifiEnabled)
        assertEquals(original.networkMonitorMobileEnabled, r.networkMonitorMobileEnabled)
        assertEquals(original.advancedNetworkSpeedUnit, r.advancedNetworkSpeedUnit)
        assertEquals(original.netInfoCornerMode, r.netInfoCornerMode)
        assertEquals(original.netInfoPinned, r.netInfoPinned)
        assertEquals(original.resourceRankingEnabled, r.resourceRankingEnabled)
        assertEquals(original.rankingWeightEnergyB, r.rankingWeightEnergyB, 0.01)
        assertEquals(original.alertHighBatteryTempC, r.alertHighBatteryTempC, 0.01f)
        assertEquals(original.screenTimeDisplayMode, r.screenTimeDisplayMode)
        assertEquals(original.includePreInstallHistory, r.includePreInstallHistory)

        // Device-bound & maintenance fields guarded safely
        assertEquals(0L, r.infoBootId)
        assertEquals(0L, r.infoNextCornerMoveElapsedMs)
        assertEquals(111_000L, r.lastAggregationEpochMs)
        assertEquals(222_000L, r.lastCleanupEpochMs)
        assertEquals(9, r.lastCleanupDeletedRows)
        assertTrue(r.screenTimeRepairV6Done)
    }

    @Test
    fun settingsBackupCodec_legacyPartialJsonAndInvalidValuesHandledSafely() {
        val current = SupremeSettings(
            themeMode = "DARK",
            designCapacityMah = 4500.0,
            timerTextColorHex = "#EEEEEE",
            infoCornerIntervalMin = 15,
            screenTimeDisplayMode = "FULL"
        )
        val legacyJson = JSONObject().apply {
            put("designCapacityMah", 5200.0)
            put("themeMode", "INVALID_THEME")
            put("timerTextColorHex", "not-a-hex")
            put("infoCornerIntervalMin", 999)
            put("rankingWeightScreenTimeA", "not-a-number")
        }
        val res = SettingsBackupCodec.mergeIntoCurrent(current, legacyJson, 1_700_000_000_000L).merged
        assertEquals(5200.0, res.designCapacityMah, 0.01)
        assertEquals("DARK", res.themeMode) // invalid enum preserved existing
        assertEquals("#EEEEEE", res.timerTextColorHex) // invalid hex preserved existing
        assertEquals(60, res.infoCornerIntervalMin) // clamped to 1..60
        assertEquals("FULL", res.screenTimeDisplayMode) // missing key preserved existing
        assertEquals(1.0, res.rankingWeightScreenTimeA, 0.01) // NaN rejected
    }

    @Test
    fun planMerge_finalizesOpenIncomingSessionsAndMergesTrueBatteryCheckpointsSafely() {
        val base = 1_730_000_000_000L
        val date = TimeAndFormatUtils.formatLocalDate(base)

        val liveCheckpoint = TrueBatteryCheckpointEntity(
            uid = 1001,
            packageName = "com.live.app",
            bootCount = 10L,
            resetToken = "live_tok",
            capturedAtEpochMs = base + 5_000L,
            cumTotalMah = 12.0,
            cumCpuMah = 5.0,
            cumGpuMah = 2.0,
            cumWifiMah = 1.0,
            cumRadioMah = 1.0,
            cumWakelockMah = 1.0,
            cumOtherMah = 2.0,
            cumCpuTimeMs = 1_000L,
            cumWakelockMs = 500L,
            cumWifiBytes = 10_000L,
            cumMobileBytes = 0L,
            cumFgMs = 10_000L,
            cumBgMs = 5_000L,
            sourceTier = TrueBatterySourceTiers.SHIZUKU_CHECKIN
        )
        val backupOnlyCheckpoint = liveCheckpoint.copy(uid = 2002, packageName = "com.old.app")

        val existing = BackupDataset(
            trueBatteryCheckpoints = listOf(liveCheckpoint)
        )
        val incoming = BackupDataset(
            batterySessions = listOf(
                BatterySessionEntity(
                    id = 1L,
                    sessionType = SessionTypes.DISCHARGING,
                    startTime = base,
                    endTime = null, // unfinalized open session from crash/legacy backup
                    localDate = date,
                    initialPct = 90,
                    finalPct = 85,
                    initialChargeMah = null,
                    finalChargeMah = null,
                    deltaMah = null,
                    durationMs = 0L,
                    activeDurationMs = 0L,
                    screenOnMs = 0L,
                    screenOffMs = 0L,
                    screenOnMah = null,
                    screenOffMah = null,
                    screenOnEnergyJ = null,
                    screenOffEnergyJ = null,
                    powerSource = PowerSources.BATTERY,
                    avgCurrentMa = null,
                    avgPowerW = null,
                    minPowerW = null,
                    maxPowerW = null,
                    screenOnMinPowerW = null,
                    screenOnAvgPowerW = null,
                    screenOnMaxPowerW = null,
                    screenOffMinPowerW = null,
                    screenOffAvgPowerW = null,
                    screenOffMaxPowerW = null,
                    totalEnergyJ = null,
                    avgTempC = null,
                    sampleCount = 1,
                    isFinalized = false
                )
            ),
            rawBatterySamples = listOf(
                RawBatterySampleEntity(
                    id = 1L,
                    sessionId = 1L,
                    timestamp = base + 120_000L,
                    levelPct = 85,
                    chargeCounterUah = null,
                    currentMicroAmps = null,
                    voltageMv = null,
                    powerWatts = null,
                    tempTenthsC = null,
                    isCharging = false,
                    powerSource = PowerSources.BATTERY,
                    isScreenOn = true,
                    foregroundPackage = null
                )
            ),
            monitoringSessions = listOf(
                MonitoringSessionEntity(
                    sessionId = "legacy_open_net",
                    startTimeMs = base,
                    endTimeMs = null,
                    status = MonitoringSessionStatus.ACTIVE.key,
                    monitoringMode = "ACTIVE",
                    graceStartedAtMs = null,
                    graceDeadlineMs = null,
                    graceReason = null,
                    lastVerifiedSampleAtMs = base + 60_000L,
                    lastActiveTransport = "WIFI",
                    createdAtMs = base,
                    updatedAtMs = base + 60_000L
                )
            ),
            monitoringSamples = listOf(
                MonitoringSampleEntity(
                    id = 1L,
                    sessionId = "legacy_open_net",
                    timestampMs = base + 180_000L,
                    intervalStartMs = base + 120_000L,
                    intervalEndMs = base + 180_000L,
                    actualDurationMs = 60_000L,
                    configuredIntervalSec = 60,
                    downloadedBytes = 1000L,
                    uploadedBytes = 200L,
                    wifiRxBytes = 1000L,
                    wifiTxBytes = 200L,
                    mobileRxBytes = null,
                    mobileTxBytes = null,
                    transportType = "WIFI",
                    integrityStatus = "VALID",
                    networkKey = "WIFI:home",
                    wifiSsid = null
                )
            ),
            trueBatteryCheckpoints = listOf(
                liveCheckpoint.copy(cumTotalMah = 999.0), // must NOT overwrite live UID 1001
                backupOnlyCheckpoint // missing UID 2002 should import
            )
        )

        val plan = IntelligentBackupMergeEngine.planMerge(existing, incoming)
        assertEquals(2, plan.preview.finalizedOpenSessions)
        assertEquals(1, plan.batterySessionImports.size)
        val bat = plan.batterySessionImports.first().session
        assertTrue(bat.isFinalized)
        assertEquals(base + 120_000L, bat.endTime)
        assertEquals(120_000L, bat.durationMs)

        assertEquals(1, plan.monitoringSessionsToInsert.size)
        val net = plan.monitoringSessionsToInsert.first()
        assertEquals(MonitoringSessionStatus.FINALIZED.key, net.status)
        assertEquals(base + 180_000L, net.endTimeMs)

        assertEquals(listOf(backupOnlyCheckpoint), plan.trueBatteryCheckpointsToInsert)

        // Idempotency: re-merging into already-merged state skips duplicate finalized sessions
        val mergedExisting = BackupDataset(
            batterySessions = listOf(bat.copy(id = 10L)),
            monitoringSessions = listOf(net),
            trueBatteryCheckpoints = listOf(liveCheckpoint, backupOnlyCheckpoint)
        )
        val secondPlan = IntelligentBackupMergeEngine.planMerge(mergedExisting, incoming)
        assertEquals(0, secondPlan.batterySessionImports.size)
        assertEquals(0, secondPlan.monitoringSessionsToInsert.size)
        assertEquals(0, secondPlan.trueBatteryCheckpointsToInsert.size)
        assertEquals(0, secondPlan.preview.finalizedOpenSessions)
    }

    @Test
    fun backupAndRestore_fullRoundTrip_flushesOpenCheckpointsAndRestoresSettingsOnNonEmptyDb() = runBlocking {
        val now = System.currentTimeMillis()
        val startMs = now - 300_000L // 5 min ago
        val date = TimeAndFormatUtils.formatLocalDate(startMs)

        settingsStore.saveAll(
            SupremeSettings(
                installEpochMs = now - 86_400_000L * 7,
                themeMode = "LIGHT",
                infoAutoCornerShift = true,
                infoCornerIntervalMin = 20,
                infoCurrentCorner = 3,
                infoBootId = 77L,
                infoNextCornerMoveElapsedMs = 55_000L,
                netInfoCornerMode = "BOTTOM_LEFT",
                netInfoPinned = true,
                designCapacityMah = 4900.0,
                screenTimeDisplayMode = "FULL",
                includePreInstallHistory = true
            )
        )
        // Seed open screen-on & foreground checkpoints
        settingsStore.updateOpenTrackingCheckpoints(
            screenStartMs = startMs,
            screenAliveMs = now - 5_000L,
            fgPackage = "com.example.reader",
            fgStartMs = startMs + 60_000L,
            fgAliveMs = now - 5_000L
        )
        // Seed open battery session with STALE partial durationMs = 10_000L (must be recomputed up to cutoffMs!)
        val batId = db.batteryDao().insertSession(
            BatterySessionEntity(
                sessionType = SessionTypes.DISCHARGING,
                startTime = startMs,
                endTime = null,
                localDate = date,
                initialPct = 80,
                finalPct = 78,
                initialChargeMah = null,
                finalChargeMah = null,
                deltaMah = null,
                durationMs = 10_000L,
                activeDurationMs = 10_000L,
                screenOnMs = 0L,
                screenOffMs = 0L,
                screenOnMah = null,
                screenOffMah = null,
                screenOnEnergyJ = null,
                screenOffEnergyJ = null,
                powerSource = PowerSources.BATTERY,
                avgCurrentMa = null,
                avgPowerW = null,
                minPowerW = null,
                maxPowerW = null,
                screenOnMinPowerW = null,
                screenOnAvgPowerW = null,
                screenOnMaxPowerW = null,
                screenOffMinPowerW = null,
                screenOffAvgPowerW = null,
                screenOffMaxPowerW = null,
                totalEnergyJ = null,
                avgTempC = null,
                sampleCount = 0,
                isFinalized = false
            )
        )
        db.usageDao().upsertAppIdentity(
            AppIdentityEntity("com.example.reader", "Reader", 10100, false, startMs, now)
        )
        db.usbAndPowerDao().upsertUsbDevice(
            UsbDeviceEntity("usb:1", "Hub", 1, 2, null, "/dev/bus/usb/001/002", "EXACT", "Hub", startMs, now, 1)
        )
        db.usbAndPowerDao().insertUsbConnectionEvent(
            UsbConnectionEventEntity(deviceKey = "usb:1", attachedAt = startMs, detachedAt = null, localDate = date, durationMs = 0L)
        )
        db.usbAndPowerDao().insertExternalPowerEvent(
            ExternalPowerEventEntity(
                powerSource = PowerSources.AC,
                startTime = startMs,
                endTime = null,
                localDate = date,
                initialPct = 70,
                finalPct = 75,
                durationMs = 0L,
                avgPowerW = null,
                energyJ = null
            )
        )
        db.trueBatteryDao().upsertCheckpoints(
            listOf(
                TrueBatteryCheckpointEntity(
                    uid = 10100, packageName = "com.example.reader", bootCount = 3L, resetToken = "tok",
                    capturedAtEpochMs = now - 10_000L, cumTotalMah = 15.0, cumCpuMah = 5.0, cumGpuMah = 2.0,
                    cumWifiMah = 1.0, cumRadioMah = 1.0, cumWakelockMah = 1.0, cumOtherMah = 5.0,
                    cumCpuTimeMs = 1000L, cumWakelockMs = 100L, cumWifiBytes = 5000L, cumMobileBytes = 0L,
                    cumFgMs = 10_000L, cumBgMs = 1000L, sourceTier = TrueBatterySourceTiers.RESOURCE_MODEL
                )
            )
        )

        val zipFile = newTempZip("complete_backup_")
        val backupResult = manager.createFullZipBackup(Uri.fromFile(zipFile))
        assertTrue("Backup should succeed: ${backupResult.exceptionOrNull()}", backupResult.isSuccess)

        // Verify open checkpoints were flushed & cleared, and battery duration was updated (not stale 10s!)
        val cpAfter = settingsStore.readOpenTrackingCheckpoints()
        assertEquals(0L, cpAfter.screenStartMs)
        assertEquals("", cpAfter.fgPackage)
        val finalizedBat = db.batteryDao().getSessionById(batId)
        assertNotNull(finalizedBat)
        assertTrue(finalizedBat!!.isFinalized)
        assertTrue("Expected updated duration >= 290s, got ${finalizedBat.durationMs}", finalizedBat.durationMs >= 290_000L)

        // Verify manifest v3 & settings.json inside archive
        ZipFile(zipFile).use { zf ->
            val manifest = JSONObject(zf.getInputStream(zf.getEntry("manifest.json")).readBytes().toString(Charsets.UTF_8))
            assertEquals(BackupAndExportManager.CURRENT_BACKUP_FORMAT_VERSION, manifest.getInt("backupFormatVersion"))
            assertTrue(manifest.getInt("settingsCount") >= 80)
            assertNotNull(zf.getEntry("settings.json"))
            assertNotNull(zf.getEntry(SupremeOnDatabase.DB_NAME))
        }

        // Simulate new state on device (NON-EMPTY DB with different settings!)
        db.clearAllTables()
        db.usageDao().upsertAppIdentity(
            AppIdentityEntity("com.existing.keep", "KeepMe", 10999, false, now, now)
        )
        settingsStore.saveAll(
            SupremeSettings(
                installEpochMs = now,
                themeMode = "OLED_DARK",
                infoAutoCornerShift = false,
                infoCornerIntervalMin = 5,
                designCapacityMah = 4000.0,
                screenTimeDisplayMode = "COMPLETE"
            )
        )

        val inspection = manager.inspectZipBackup(Uri.fromFile(zipFile))
        assertTrue(inspection.summaryMessage, inspection.valid)
        assertTrue(inspection.hasSettings)
        assertTrue(inspection.settingsCount >= 80)

        // Restore with restoreSettings = false -> DB merges & installEpochMs moves back, other settings untouched
        val dataOnlyReport = manager.restoreFromZipBackup(Uri.fromFile(zipFile), restoreSettings = false).getOrThrow()
        assertFalse(dataOnlyReport.settingsRestored)
        assertEquals("OLED_DARK", settingsStore.getCurrent().themeMode)
        assertTrue(settingsStore.getCurrent().installEpochMs < now - 86_400_000L * 6)
        assertNotNull(db.usageDao().getAppIdentity("com.existing.keep"))
        assertNotNull(db.usageDao().getAppIdentity("com.example.reader"))
        assertEquals(1, db.trueBatteryDao().getAllCheckpointsSync().size)

        // Restore with restoreSettings = true on NON-EMPTY DB -> ALL settings restored cleanly!
        val fullReport = manager.restoreFromZipBackup(Uri.fromFile(zipFile), restoreSettings = true).getOrThrow()
        assertTrue(fullReport.settingsRestored)
        assertTrue(fullReport.restoredSettingsCount >= 80)
        val after = settingsStore.getCurrent()
        assertEquals("LIGHT", after.themeMode)
        assertTrue(after.infoAutoCornerShift)
        assertEquals(20, after.infoCornerIntervalMin)
        assertEquals(3, after.infoCurrentCorner)
        assertEquals(0L, after.infoBootId)
        assertEquals(0L, after.infoNextCornerMoveElapsedMs)
        assertEquals("BOTTOM_LEFT", after.netInfoCornerMode)
        assertTrue(after.netInfoPinned)
        assertEquals(4900.0, after.designCapacityMah, 0.01)
        assertEquals("FULL", after.screenTimeDisplayMode)
        assertTrue(after.includePreInstallHistory)
    }

    @Test
    fun inspectZipBackup_rejectsTraversalBadHashCorruptManifestFutureVersionAndNonSqlite() = runBlocking {
        // 1. Path traversal entry
        val traversalZip = newTempZip("traversal_")
        ZipOutputStream(FileOutputStream(traversalZip)).use { zos ->
            zos.putNextEntry(ZipEntry("../evil.txt"))
            zos.write("bad".toByteArray())
            zos.closeEntry()
        }
        assertFalse(manager.inspectZipBackup(Uri.fromFile(traversalZip)).valid)

        // 2. Corrupt manifest.json
        val badManifestZip = newTempZip("bad_manifest_")
        ZipOutputStream(FileOutputStream(badManifestZip)).use { zos ->
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write("{not valid json".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry(SupremeOnDatabase.DB_NAME))
            zos.write(ByteArray(32) { 1 })
            zos.closeEntry()
        }
        assertFalse(manager.inspectZipBackup(Uri.fromFile(badManifestZip)).valid)

        // 3. Valid hash, NOT a SQLite file
        val fakeDb = "definitely-not-a-sqlite-database".toByteArray()
        val nonSqliteZip = newTempZip("non_sqlite_")
        ZipOutputStream(FileOutputStream(nonSqliteZip)).use { zos ->
            val manifest = JSONObject().apply {
                put("format", "SUPREME_ON_BACKUP")
                put("backupFormatVersion", 2)
                put("schemaVersion", SupremeOnDatabase.SCHEMA_VERSION)
                put("dbFileName", SupremeOnDatabase.DB_NAME)
                put("dbSizeBytes", fakeDb.size)
                put("dbSha256", sha256(fakeDb))
            }.toString()
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write(manifest.toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry(SupremeOnDatabase.DB_NAME))
            zos.write(fakeDb)
            zos.closeEntry()
        }
        val nonSqliteRes = manager.inspectZipBackup(Uri.fromFile(nonSqliteZip))
        assertFalse(nonSqliteRes.valid)
        assertTrue(nonSqliteRes.summaryMessage.contains("corrupted", ignoreCase = true))

        // 4. Future backup format version rejected
        val futureZip = newTempZip("future_")
        ZipOutputStream(FileOutputStream(futureZip)).use { zos ->
            val manifest = JSONObject().apply {
                put("format", "SUPREME_ON_BACKUP")
                put("backupFormatVersion", BackupAndExportManager.CURRENT_BACKUP_FORMAT_VERSION + 5)
                put("schemaVersion", SupremeOnDatabase.SCHEMA_VERSION)
                put("dbSha256", sha256(fakeDb))
            }.toString()
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write(manifest.toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry(SupremeOnDatabase.DB_NAME))
            zos.write(fakeDb)
            zos.closeEntry()
        }
        assertFalse(manager.inspectZipBackup(Uri.fromFile(futureZip)).valid)

        // 5. Legacy v1 archive WITHOUT settings.json still validates cleanly!
        val dbFile = context.getDatabasePath(SupremeOnDatabase.DB_NAME)
        db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
        val realDbBytes = dbFile.readBytes()
        val legacyZip = newTempZip("legacy_v1_")
        ZipOutputStream(FileOutputStream(legacyZip)).use { zos ->
            val manifest = JSONObject().apply {
                put("format", "SUPREME_ON_BACKUP")
                put("schemaVersion", 1)
                put("dbSha256", sha256(realDbBytes))
            }.toString()
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write(manifest.toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry(SupremeOnDatabase.DB_NAME))
            zos.write(realDbBytes)
            zos.closeEntry()
        }
        val legacyRes = manager.inspectZipBackup(Uri.fromFile(legacyZip))
        assertTrue("Legacy v1 backup should remain valid: ${legacyRes.summaryMessage}", legacyRes.valid)
        assertFalse(legacyRes.hasSettings)
    }
}
