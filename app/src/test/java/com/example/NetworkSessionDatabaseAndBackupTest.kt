package com.example

import android.net.Uri
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.BatterySessionEntity
import com.example.data.db.ExternalPowerEventEntity
import com.example.data.db.MonitoringSampleEntity
import com.example.data.db.MonitoringSessionEntity
import com.example.data.db.PowerSources
import com.example.data.db.RawForegroundSessionEntity
import com.example.data.db.RawScreenSessionEntity
import com.example.data.db.SessionTypes
import com.example.data.db.SupremeOnDatabase
import com.example.data.db.UsbConnectionEventEntity
import com.example.data.db.UsbDeviceEntity
import com.example.domain.BackupAndExportManager
import com.example.domain.IntervalDisplayMode
import com.example.domain.MonitoringMode
import com.example.domain.MonitoringSessionStatus
import com.example.domain.NetworkSamplePoint
import com.example.domain.NetworkSessionLifecycleEngine
import com.example.domain.NetworkSessionRepository
import com.example.domain.NetworkViewFilter
import com.example.domain.SampleIntegrityStatus
import com.example.domain.TimeAndFormatUtils
import com.example.domain.TransportAttribution
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipFile

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NetworkSessionDatabaseAndBackupTest {

    private val createdTempFiles = mutableListOf<File>()

    @After
    fun tearDown() {
        createdTempFiles.forEach { it.delete() }
        SupremeOnDatabase.closeAndReset()
    }

    @Test
    fun repository_persistsUnifiedSession_prunesStrictlyRolling7DaysWithoutSessionCap_andPreservesOpenSessions() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<SupremeOnApplication>()
        val db = Room.inMemoryDatabaseBuilder(ctx, SupremeOnDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val repo = NetworkSessionRepository(db)
        val dao = db.networkMonitoringDao()

        val now = 1_766_000_000_000L
        val eightDaysAgo = now - (8L * 86_400_000L)
        val twoDaysAgo = now - (2L * 86_400_000L)

        // 1. Expired closed session (8 days old -> should be pruned with all samples via FK cascade/delete)
        dao.upsertSession(
            MonitoringSessionEntity(
                sessionId = "old_expired",
                startTimeMs = eightDaysAgo - 60_000L,
                endTimeMs = eightDaysAgo,
                status = MonitoringSessionStatus.FINALIZED.key,
                monitoringMode = MonitoringMode.KEEP_ON.key,
                graceStartedAtMs = null,
                graceDeadlineMs = null,
                graceReason = null,
                lastVerifiedSampleAtMs = eightDaysAgo,
                lastActiveTransport = TransportAttribution.WIFI.key,
                createdAtMs = eightDaysAgo - 60_000L,
                updatedAtMs = eightDaysAgo
            )
        )
        dao.insertSamples(
            listOf(
                MonitoringSampleEntity(
                    sessionId = "old_expired",
                    timestampMs = eightDaysAgo,
                    intervalStartMs = eightDaysAgo - 10_000L,
                    intervalEndMs = eightDaysAgo,
                    actualDurationMs = 10_000L,
                    configuredIntervalSec = 10,
                    downloadedBytes = 12_000L,
                    uploadedBytes = 3_000L,
                    wifiRxBytes = 12_000L,
                    wifiTxBytes = 3_000L,
                    mobileRxBytes = null,
                    mobileTxBytes = null,
                    transportType = TransportAttribution.WIFI.key,
                    integrityStatus = SampleIntegrityStatus.VALID.key,
                    networkKey = "wifi_test",
                    wifiSsid = "HomeWifi"
                )
            )
        )

        // 2. Old ACTIVE open session (> 7 days old -> MUST NEVER be deleted by retention cleanup!)
        dao.upsertSession(
            MonitoringSessionEntity(
                sessionId = "old_still_open",
                startTimeMs = eightDaysAgo,
                endTimeMs = null,
                status = MonitoringSessionStatus.ACTIVE.key,
                monitoringMode = MonitoringMode.KEEP_ON.key,
                graceStartedAtMs = null,
                graceDeadlineMs = null,
                graceReason = null,
                lastVerifiedSampleAtMs = now - 5_000L,
                lastActiveTransport = TransportAttribution.MOBILE.key,
                createdAtMs = eightDaysAgo,
                updatedAtMs = now - 5_000L
            )
        )

        // 3. 115 recent sessions inside 7 days -> verifies NO artificial 100-session cap!
        for (i in 1..115) {
            val sStart = twoDaysAgo + (i * 60_000L)
            val sEnd = sStart + 10_000L
            val sid = "recent_$i"
            repo.persistBatchAndTouchSession(
                session = MonitoringSessionEntity(
                    sessionId = sid,
                    startTimeMs = sStart,
                    endTimeMs = sEnd,
                    status = MonitoringSessionStatus.FINALIZED.key,
                    monitoringMode = MonitoringMode.MOBILE_ONLY.key,
                    graceStartedAtMs = null,
                    graceDeadlineMs = null,
                    graceReason = null,
                    lastVerifiedSampleAtMs = sEnd,
                    lastActiveTransport = TransportAttribution.MOBILE.key,
                    createdAtMs = sStart,
                    updatedAtMs = sEnd
                ),
                samples = listOf(
                    NetworkSamplePoint(
                        sessionId = sid,
                        timestampMs = sEnd,
                        intervalStartMs = sStart,
                        intervalEndMs = sEnd,
                        actualDurationMs = 10_000L,
                        configuredIntervalSec = 10,
                        downloadedBytes = 20_000L,
                        uploadedBytes = 5_000L,
                        mobileRxBytes = 20_000L,
                        mobileTxBytes = 5_000L,
                        transportType = TransportAttribution.MOBILE,
                        integrityStatus = SampleIntegrityStatus.VALID
                    )
                )
            )
        }

        val (deletedSamples, deletedSessions) = repo.pruneRollingSevenDayHistory(nowMs = now)
        assertEquals(1, deletedSessions)
        assertEquals(1, deletedSamples)
        assertEquals(0, dao.countOrphanSamples())
        assertNull(repo.getSessionById("old_expired"))
        assertNotNull(repo.getSessionById("old_still_open"))

        val overviews = repo.observeHistorySessionOverviews(
            viewFilter = NetworkViewFilter.COMBINED,
            windowStartMs = NetworkSessionLifecycleEngine.retentionCutoffMs(now),
            windowEndMs = now
        ).first()
        // 115 recent closed + 1 still open = 116 (> 100 cap)
        assertEquals(116, overviews.size)
        db.close()
    }

    @Test
    fun backupAndRestore_includesMonitoringSessionsSamplesAndAppUsageInZipAndMergesSafely() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<SupremeOnApplication>()
        val db = app.container.database
        val settingsStore = app.container.settingsStore
        val backupMgr = BackupAndExportManager(app, db, settingsStore)

        // Seed normal usage/config + a persistent network monitoring session, minute sample, and app usage
        val now = System.currentTimeMillis()
        settingsStore.update {
            it.copy(
                networkMonitorWifiEnabled = true,
                networkMonitorMobileEnabled = true,
                networkGroupingThresholdBps = 2_000_000L,
                networkIntervalDisplayMode = IntervalDisplayMode.SHOW_ALL.key,
                networkViewFilter = NetworkViewFilter.MOBILE.key
            )
        }
        val persistedPrefs = settingsStore.getCurrent()
        assertTrue(persistedPrefs.networkMonitorWifiEnabled)
        assertTrue(persistedPrefs.networkMonitorMobileEnabled)
        assertTrue(persistedPrefs.keepAdvancedMonitoringOn)
        assertEquals(2_000_000L, persistedPrefs.networkGroupingThresholdBps)
        assertEquals(IntervalDisplayMode.SHOW_ALL.key, persistedPrefs.networkIntervalDisplayMode)
        assertEquals(NetworkViewFilter.MOBILE.key, persistedPrefs.networkViewFilter)

        val repo = app.container.networkSessionRepository
        repo.persistBatchAndTouchSession(
            session = MonitoringSessionEntity(
                sessionId = "local_7d_session",
                startTimeMs = now - 60_000L,
                endTimeMs = now - 10_000L,
                status = MonitoringSessionStatus.FINALIZED.key,
                monitoringMode = MonitoringMode.KEEP_ON.key,
                graceStartedAtMs = null,
                graceDeadlineMs = null,
                graceReason = null,
                lastVerifiedSampleAtMs = now - 10_000L,
                lastActiveTransport = TransportAttribution.WIFI.key,
                createdAtMs = now - 60_000L,
                updatedAtMs = now - 10_000L
            ),
            samples = listOf(
                NetworkSamplePoint(
                    sessionId = "local_7d_session",
                    timestampMs = now - 10_000L,
                    intervalStartMs = now - 60_000L,
                    intervalEndMs = now - 10_000L,
                    actualDurationMs = 50_000L,
                    configuredIntervalSec = 60,
                    downloadedBytes = 500_000L,
                    uploadedBytes = 100_000L,
                    wifiRxBytes = 500_000L,
                    wifiTxBytes = 100_000L,
                    transportType = TransportAttribution.WIFI,
                    integrityStatus = SampleIntegrityStatus.VALID,
                    isInitialBucket = true,
                    bucketLabel = NetworkSessionLifecycleEngine.INITIAL_BUCKET_LABEL
                )
            )
        )
        repo.saveSessionAndIntervalAppUsage(
            sessionUsage = listOf(
                com.example.data.db.MonitoringSessionAppUsageEntity(
                    sessionId = "local_7d_session",
                    uid = 10200,
                    packageName = "com.example.browser",
                    appName = "Browser",
                    isSystemApp = false,
                    wifiRxBytes = 500_000L,
                    wifiTxBytes = 100_000L,
                    mobileRxBytes = 0L,
                    mobileTxBytes = 0L,
                    updatedAtMs = now - 10_000L
                )
            ),
            intervalUsage = listOf(
                com.example.data.db.MonitoringIntervalAppUsageEntity(
                    sessionId = "local_7d_session",
                    intervalStartMs = now - 60_000L,
                    intervalEndMs = now - 10_000L,
                    uid = 10200,
                    packageName = "com.example.browser",
                    appName = "Browser",
                    isSystemApp = false,
                    wifiRxBytes = 500_000L,
                    wifiTxBytes = 100_000L,
                    mobileRxBytes = 0L,
                    mobileTxBytes = 0L
                )
            )
        )

        val backupFile = File.createTempFile("test_net_incl_", ".zip", app.cacheDir).also { createdTempFiles.add(it) }
        val backupRes = backupMgr.createFullZipBackup(Uri.fromFile(backupFile))
        assertTrue(backupRes.isSuccess)

        // Inspect SQLite inside the generated ZIP archive directly -> monitoring tables MUST be included!
        val extractedDb = File.createTempFile("extracted_", ".db", app.cacheDir).also { createdTempFiles.add(it) }
        ZipFile(backupFile).use { zip ->
            val entry = zip.getEntry(SupremeOnDatabase.DB_NAME)
            assertNotNull(entry)
            zip.getInputStream(entry).use { input ->
                extractedDb.outputStream().use { out -> input.copyTo(out) }
            }
        }
        android.database.sqlite.SQLiteDatabase.openDatabase(
            extractedDb.path,
            null,
            android.database.sqlite.SQLiteDatabase.OPEN_READONLY
        ).use { sqlite ->
            sqlite.rawQuery("SELECT COUNT(*) FROM monitoring_sessions", null).use { c ->
                c.moveToFirst()
                assertEquals(1, c.getInt(0))
            }
            sqlite.rawQuery("SELECT COUNT(*) FROM monitoring_samples", null).use { c ->
                c.moveToFirst()
                assertEquals(1, c.getInt(0))
            }
            sqlite.rawQuery("SELECT COUNT(*) FROM monitoring_session_app_usage", null).use { c ->
                c.moveToFirst()
                assertEquals(1, c.getInt(0))
            }
            sqlite.rawQuery("SELECT COUNT(*) FROM monitoring_interval_app_usage", null).use { c ->
                c.moveToFirst()
                assertEquals(1, c.getInt(0))
            }
        }

        // Now add a second local session after backup, clear local_7d_session to verify restore brings it back while preserving local_post_backup_session
        db.openHelper.writableDatabase.execSQL("DELETE FROM monitoring_sessions WHERE sessionId = 'local_7d_session'")
        assertNull(repo.getSessionById("local_7d_session"))

        repo.persistBatchAndTouchSession(
            session = MonitoringSessionEntity(
                sessionId = "local_post_backup_session",
                startTimeMs = now - 60_000L,
                endTimeMs = now,
                status = MonitoringSessionStatus.FINALIZED.key,
                monitoringMode = MonitoringMode.MOBILE_ONLY.key,
                graceStartedAtMs = null,
                graceDeadlineMs = null,
                graceReason = null,
                lastVerifiedSampleAtMs = now,
                lastActiveTransport = TransportAttribution.MOBILE.key,
                createdAtMs = now - 60_000L,
                updatedAtMs = now
            ),
            samples = listOf(
                NetworkSamplePoint(
                    sessionId = "local_post_backup_session",
                    timestampMs = now,
                    intervalStartMs = now - 60_000L,
                    intervalEndMs = now,
                    actualDurationMs = 60_000L,
                    configuredIntervalSec = 60,
                    downloadedBytes = 250_000L,
                    uploadedBytes = 50_000L,
                    mobileRxBytes = 250_000L,
                    mobileTxBytes = 50_000L,
                    transportType = TransportAttribution.MOBILE,
                    integrityStatus = SampleIntegrityStatus.VALID
                )
            )
        )

        val restoreRes = backupMgr.restoreFromZipBackup(Uri.fromFile(backupFile))
        assertTrue(restoreRes.isSuccess)
        assertNotNull(repo.getSessionById("local_7d_session"))
        assertNotNull(repo.getSessionById("local_post_backup_session"))
        assertEquals(1, repo.getSamplesForSession("local_7d_session").size)
        assertEquals(1, repo.getSamplesForSession("local_post_backup_session").size)
        assertEquals(1, db.networkMonitoringDao().getSessionAppUsageSync("local_7d_session").size)
    }

    @Test
    fun migration2To3And3To4_createsMonitoringAndAppUsageTablesWithCascade() {
        val ctx = ApplicationProvider.getApplicationContext<SupremeOnApplication>()
        val dbFile = File.createTempFile("mig_2_4_", ".db", ctx.cacheDir).also { createdTempFiles.add(it) }
        val supportHelper = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(ctx)
                .name(dbFile.absolutePath)
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(2) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS dummy_v2 (id INTEGER PRIMARY KEY)")
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        val db = supportHelper.writableDatabase
        SupremeOnDatabase.MIGRATION_2_3.migrate(db)
        SupremeOnDatabase.MIGRATION_3_4.migrate(db)
        db.query("SELECT name FROM sqlite_master WHERE type='table' AND name IN ('monitoring_sessions', 'monitoring_samples', 'monitoring_session_app_usage', 'monitoring_interval_app_usage')").use { c ->
            assertEquals(4, c.count)
        }
        db.execSQL("PRAGMA foreign_keys = ON")
        db.execSQL(
            """
            INSERT INTO monitoring_sessions (
                sessionId, startTimeMs, endTimeMs, status, monitoringMode,
                graceStartedAtMs, graceDeadlineMs, graceReason, lastVerifiedSampleAtMs,
                lastActiveTransport, transportTransitionsJson, discontinuityCount, createdAtMs, updatedAtMs
            ) VALUES (
                'mig_s1', 1000, 2000, 'FINALIZED', 'KEEP_ON',
                NULL, NULL, NULL, 2000, 'WIFI', '[]', 0, 1000, 2000
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO monitoring_samples (
                sessionId, timestampMs, intervalStartMs, intervalEndMs, actualDurationMs,
                configuredIntervalSec, downloadedBytes, uploadedBytes, wifiRxBytes, wifiTxBytes,
                mobileRxBytes, mobileTxBytes, transportType, integrityStatus, networkKey, wifiSsid, isPostRecovery,
                isInitialBucket, bucketLabel
            ) VALUES (
                'mig_s1', 60000, 1000, 60000, 59000,
                60, 500, 100, 500, 100,
                NULL, NULL, 'WIFI', 'VALID', 'wifi_test', 'TestSSID', 0, 1, 'Initial Bucket'
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO monitoring_session_app_usage (
                sessionId, uid, packageName, appName, isSystemApp,
                wifiRxBytes, wifiTxBytes, mobileRxBytes, mobileTxBytes, updatedAtMs
            ) VALUES ('mig_s1', 10100, 'com.example.app', 'Example', 0, 500, 100, 0, 0, 60000)
            """.trimIndent()
        )
        db.execSQL("DELETE FROM monitoring_sessions WHERE sessionId = 'mig_s1'")
        db.query("SELECT COUNT(*) FROM monitoring_samples WHERE sessionId = 'mig_s1'").use { c ->
            c.moveToFirst()
            assertEquals(0, c.getInt(0))
        }
        db.query("SELECT COUNT(*) FROM monitoring_session_app_usage WHERE sessionId = 'mig_s1'").use { c ->
            c.moveToFirst()
            assertEquals(0, c.getInt(0))
        }
        db.close()
        supportHelper.close()
    }

    @Test
    fun upsertSession_onExistingSessionPreservesSamplesAndAppUsageWithoutCascadeWipe() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<SupremeOnApplication>()
        val db = Room.inMemoryDatabaseBuilder(ctx, SupremeOnDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val repo = NetworkSessionRepository(db)
        val dao = db.networkMonitoringDao()
        val now = 1_766_000_000_000L

        repo.persistBatchAndTouchSession(
            session = MonitoringSessionEntity(
                sessionId = "sess_keep_children",
                startTimeMs = now,
                endTimeMs = null,
                status = MonitoringSessionStatus.ACTIVE.key,
                monitoringMode = MonitoringMode.MOBILE_ONLY.key,
                graceStartedAtMs = null,
                graceDeadlineMs = null,
                graceReason = null,
                lastVerifiedSampleAtMs = now + 60_000L,
                lastActiveTransport = TransportAttribution.MOBILE.key,
                createdAtMs = now,
                updatedAtMs = now + 60_000L
            ),
            samples = listOf(
                NetworkSamplePoint(
                    sessionId = "sess_keep_children",
                    timestampMs = now + 60_000L,
                    intervalStartMs = now,
                    intervalEndMs = now + 60_000L,
                    actualDurationMs = 60_000L,
                    configuredIntervalSec = 60,
                    downloadedBytes = 1_200_000L,
                    uploadedBytes = 300_000L,
                    mobileRxBytes = 1_200_000L,
                    mobileTxBytes = 300_000L,
                    transportType = TransportAttribution.MOBILE,
                    integrityStatus = SampleIntegrityStatus.VALID
                )
            )
        )
        repo.saveSessionAndIntervalAppUsage(
            sessionUsage = listOf(
                com.example.data.db.MonitoringSessionAppUsageEntity(
                    sessionId = "sess_keep_children",
                    uid = 10400,
                    packageName = "com.example.video",
                    appName = "Video",
                    isSystemApp = false,
                    wifiRxBytes = 0L,
                    wifiTxBytes = 0L,
                    mobileRxBytes = 1_200_000L,
                    mobileTxBytes = 300_000L,
                    updatedAtMs = now + 60_000L
                )
            ),
            intervalUsage = emptyList()
        )

        // Update existing session via upsertSession and finalizeSession — children MUST NOT be wiped!
        dao.upsertSession(
            dao.getSessionById("sess_keep_children")!!.copy(
                lastVerifiedSampleAtMs = now + 120_000L,
                updatedAtMs = now + 120_000L
            )
        )
        repo.finalizeSession(
            sessionId = "sess_keep_children",
            finalStatus = MonitoringSessionStatus.FINALIZED,
            endTimeMs = now + 120_000L,
            reason = "Completed cleanly",
            nowMs = now + 120_000L
        )

        assertEquals(1, repo.getSamplesForSession("sess_keep_children").size)
        assertEquals(1_200_000L, repo.getSamplesForSession("sess_keep_children").first().downloadedBytes)
        assertEquals(1, dao.getSessionAppUsageSync("sess_keep_children").size)
        db.close()
    }

    @Test
    fun createFullZipBackup_terminatesOpenSessionsAndRunsFinalAggregationBeforeSnapshot() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<SupremeOnApplication>()
        val db = app.container.database
        val settingsStore = app.container.settingsStore
        val backupMgr = BackupAndExportManager(app, db, settingsStore)

        val now = System.currentTimeMillis()
        val hourStart = TimeAndFormatUtils.startOfLocalHour(now - 1_200_000L)
        val localDate = TimeAndFormatUtils.formatLocalDate(hourStart)

        // Seed open sessions across battery, external power, USB, network, plus unaggregated raw sessions
        db.batteryDao().insertSession(
            BatterySessionEntity(
                sessionType = SessionTypes.DISCHARGING,
                startTime = now - 600_000L,
                endTime = null,
                localDate = localDate,
                initialPct = 80,
                finalPct = 78,
                initialChargeMah = 4000.0,
                finalChargeMah = 3900.0,
                deltaMah = 100.0,
                durationMs = 0L,
                activeDurationMs = 600_000L,
                screenOnMs = 600_000L,
                screenOffMs = 0L,
                screenOnMah = 100.0,
                screenOffMah = 0.0,
                screenOnEnergyJ = 1400.0,
                screenOffEnergyJ = null,
                powerSource = PowerSources.BATTERY,
                avgCurrentMa = 600.0,
                avgPowerW = 2.3,
                minPowerW = 2.0,
                maxPowerW = 2.6,
                screenOnMinPowerW = 2.0,
                screenOnAvgPowerW = 2.3,
                screenOnMaxPowerW = 2.6,
                screenOffMinPowerW = null,
                screenOffAvgPowerW = null,
                screenOffMaxPowerW = null,
                totalEnergyJ = 1400.0,
                avgTempC = 31.0,
                sampleCount = 10,
                isFinalized = false
            )
        )
        db.usbAndPowerDao().insertExternalPowerEvent(
            ExternalPowerEventEntity(
                powerSource = PowerSources.USB,
                startTime = now - 300_000L,
                endTime = null,
                localDate = localDate,
                initialPct = 78,
                finalPct = 79,
                durationMs = 0L,
                avgPowerW = 5.0,
                energyJ = 1500.0
            )
        )
        db.usbAndPowerDao().upsertUsbDevice(
            UsbDeviceEntity(
                deviceKey = "usb_test_dev",
                displayName = "Test Drive",
                vendorId = 1234,
                productId = 5678,
                serialFingerprint = "SN123456",
                usbPath = "/dev/bus/usb/001/002",
                identityCertainty = "SERIAL_VERIFIED",
                category = "Storage",
                firstSeenAt = now - 300_000L,
                lastSeenAt = now - 300_000L,
                totalInsertions = 1
            )
        )
        db.usbAndPowerDao().insertUsbConnectionEvent(
            UsbConnectionEventEntity(
                deviceKey = "usb_test_dev",
                attachedAt = now - 300_000L,
                detachedAt = null,
                localDate = localDate,
                durationMs = 0L
            )
        )
        db.networkMonitoringDao().upsertSession(
            MonitoringSessionEntity(
                sessionId = "open_net_before_backup",
                startTimeMs = now - 300_000L,
                endTimeMs = null,
                status = MonitoringSessionStatus.ACTIVE.key,
                monitoringMode = MonitoringMode.MOBILE_ONLY.key,
                graceStartedAtMs = null,
                graceDeadlineMs = null,
                graceReason = null,
                lastVerifiedSampleAtMs = now - 10_000L,
                lastActiveTransport = TransportAttribution.MOBILE.key,
                createdAtMs = now - 300_000L,
                updatedAtMs = now - 10_000L
            )
        )
        db.usageDao().insertRawScreenSession(
            RawScreenSessionEntity(
                type = SessionTypes.SCREEN_ON,
                startTime = hourStart + 60_000L,
                endTime = hourStart + 660_000L,
                localDate = localDate,
                startChargeUah = null,
                endChargeUah = null,
                startLevelPct = 80,
                endLevelPct = 79,
                deviceDischargeMah = 50.0,
                deviceEnergyJ = 700.0,
                isAggregated = false
            )
        )
        db.usageDao().insertRawForegroundSession(
            RawForegroundSessionEntity(
                packageName = "com.example.docs",
                startTime = hourStart + 60_000L,
                endTime = hourStart + 660_000L,
                localDate = localDate,
                hourStartEpoch = hourStart,
                onBatteryDurationMs = 600_000L,
                chargingDurationMs = 0L,
                attributedMah = 50.0,
                attributedEnergyJ = 700.0,
                sampleCount = 20,
                isAggregated = false
            )
        )

        val backupFile = File.createTempFile("quiesce_test_", ".zip", app.cacheDir).also { createdTempFiles.add(it) }
        val res = backupMgr.createFullZipBackup(Uri.fromFile(backupFile))
        assertTrue(res.isSuccess)

        val extractedDb = File.createTempFile("quiesce_extracted_", ".db", app.cacheDir).also { createdTempFiles.add(it) }
        ZipFile(backupFile).use { zip ->
            val entry = zip.getEntry(SupremeOnDatabase.DB_NAME)
            assertNotNull(entry)
            zip.getInputStream(entry).use { input ->
                extractedDb.outputStream().use { out -> input.copyTo(out) }
            }
        }
        android.database.sqlite.SQLiteDatabase.openDatabase(
            extractedDb.path,
            null,
            android.database.sqlite.SQLiteDatabase.OPEN_READONLY
        ).use { sqlite ->
            sqlite.rawQuery("SELECT COUNT(*) FROM battery_sessions WHERE isFinalized = 0 OR endTime IS NULL", null).use { c ->
                c.moveToFirst()
                assertEquals(0, c.getInt(0))
            }
            sqlite.rawQuery("SELECT COUNT(*) FROM external_power_events WHERE endTime IS NULL", null).use { c ->
                c.moveToFirst()
                assertEquals(0, c.getInt(0))
            }
            sqlite.rawQuery("SELECT COUNT(*) FROM usb_connection_events WHERE detachedAt IS NULL", null).use { c ->
                c.moveToFirst()
                assertEquals(0, c.getInt(0))
            }
            sqlite.rawQuery("SELECT COUNT(*) FROM monitoring_sessions WHERE status IN ('ACTIVE', 'WAITING_FOR_CONNECTION')", null).use { c ->
                c.moveToFirst()
                assertEquals(0, c.getInt(0))
            }
            sqlite.rawQuery("SELECT COUNT(*) FROM raw_foreground_sessions WHERE isAggregated = 0", null).use { c ->
                c.moveToFirst()
                assertEquals(0, c.getInt(0))
            }
            sqlite.rawQuery("SELECT COUNT(*) FROM hourly_app_aggregates WHERE packageName = 'com.example.docs'", null).use { c ->
                c.moveToFirst()
                assertEquals(1, c.getInt(0))
            }
        }
    }
}
