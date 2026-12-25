package com.example.domain

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import com.example.data.db.AppIdentityEntity
import com.example.data.db.BatteryHealthRecordEntity
import com.example.data.db.BatterySessionEntity
import com.example.data.db.DailyAggregateEntity
import com.example.data.db.EstimatedDailyEntity
import com.example.data.db.EstimatedHourlyAppEntity
import com.example.data.db.EstimatedHourlyDeviceEntity
import com.example.data.db.EstimatedTrueBatteryAppEntity
import com.example.data.db.EstimatedTrueBatteryDeviceEntity
import com.example.data.db.EstimationSourceTiers
import com.example.data.db.ExternalPowerEventEntity
import com.example.data.db.HourlyAppAggregateEntity
import com.example.data.db.HourlyDeviceAggregateEntity
import com.example.data.db.MeasurementQuality
import com.example.data.db.MonitoringEventEntity
import com.example.data.db.MonitoringIntervalAppUsageEntity
import com.example.data.db.MonitoringSampleEntity
import com.example.data.db.MonitoringSessionAppUsageEntity
import com.example.data.db.MonitoringSessionEntity
import com.example.data.db.RawBatterySampleEntity
import com.example.data.db.RawForegroundSessionEntity
import com.example.data.db.RawScreenSessionEntity
import com.example.data.db.SupremeOnDatabase
import com.example.data.db.MeasuredCoverageHourEntity
import com.example.data.db.RecoveredAppCoverageHourEntity
import com.example.data.db.RecoveredCoverageHourEntity
import com.example.data.db.RecoveredDailyScreenEntity
import com.example.data.db.RecoveredHourlyAppScreenEntity
import com.example.data.db.RecoveredHourlyDeviceScreenEntity
import com.example.data.db.TrueBatteryCheckpointEntity
import com.example.data.db.TrueBatteryHourlyAppEntity
import com.example.data.db.TrueBatteryHourlyDeviceEntity
import com.example.data.db.TrueBatterySourceTiers
import com.example.data.db.UsbConnectionEventEntity
import com.example.data.db.UsbDeviceEntity
import com.example.data.prefs.SettingsBackupCodec
import com.example.data.prefs.SettingsStore
import com.example.data.prefs.SupremeSettings
import com.example.monitoring.AdvancedNetworkMonitor
import com.example.monitoring.LiveTelemetryBus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class BackupInspectionResult(
    val valid: Boolean,
    val schemaVersion: Int,
    val backupFormatVersion: Int = 1,
    val createdAtEpochMs: Long,
    val appVersion: String,
    val dbSizeBytes: Long,
    val installEpochMs: Long = 0L,
    val preview: RestoreMergePreview? = null,
    val summaryMessage: String,
    val hasSettings: Boolean = false,
    val settingsCount: Int = 0,
    val settingsFormatVersion: Int = 0
)

class BackupAndExportManager(
    private val context: Context,
    private val db: SupremeOnDatabase,
    private val settingsStore: SettingsStore,
    private val telemetryBus: LiveTelemetryBus? = null,
    private val advancedNetworkMonitor: AdvancedNetworkMonitor? = null,
    private val onRestoreCompleted: ((reason: String) -> Unit)? = null,
    private val onReconstructRecoveredAfterRestore: (suspend (reason: String, windowStartOverrideMs: Long) -> Boolean)? = null
) {
    companion object {
        const val CURRENT_BACKUP_FORMAT_VERSION = 3
        private const val MAX_MANIFEST_BYTES = 1L * 1024L * 1024L // 1 MB
        private const val MAX_SETTINGS_BYTES = 4L * 1024L * 1024L // 4 MB
        private const val MAX_DB_BYTES = 512L * 1024L * 1024L // 512 MB
        private const val COPY_BUFFER_BYTES = 64 * 1024
        private val SQLITE_MAGIC = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
        private val SHA256_HEX_REGEX = Regex("^[0-9a-fA-F]{64}$")
    }
    /**
     * Feature: "Export USB and Charging History as CSV" via SAF CreateDocument URI.
     */
    suspend fun exportUsbAndChargingCsv(uri: Uri): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val devices = db.usbAndPowerDao().getAllUsbDevicesSync().associateBy { it.deviceKey }
            val usbEvents = db.usbAndPowerDao().getAllUsbConnectionEventsSync()
            val powerEvents = db.usbAndPowerDao().getAllExternalPowerEventsSync()

            val sb = StringBuilder()
            sb.appendLine("RecordType,DeviceOrSource,VendorId,ProductId,Category,IdentityCertainty,StartTimeEpoch,StartTimeLocal,EndTimeEpoch,EndTimeLocal,DurationSec,EstimatedDisconnect,InitialPct,FinalPct,AvgPowerW,EnergyJ,Notes")

            for (ev in usbEvents) {
                val dev = devices[ev.deviceKey]
                val startStr = TimeAndFormatUtils.formatDateTime(ev.attachedAt)
                val endStr = ev.detachedAt?.let { TimeAndFormatUtils.formatDateTime(it) } ?: "ACTIVE"
                sb.appendLine(
                    listOf(
                        "USB_PERIPHERAL",
                        csvEsc(dev?.displayName ?: ev.deviceKey),
                        dev?.vendorId?.let { "0x${it.toString(16)}" } ?: "",
                        dev?.productId?.let { "0x${it.toString(16)}" } ?: "",
                        csvEsc(dev?.category ?: "Unknown"),
                        csvEsc(dev?.identityCertainty ?: "PATH_AND_VID_PID"),
                        ev.attachedAt.toString(),
                        csvEsc(startStr),
                        ev.detachedAt?.toString() ?: "",
                        csvEsc(endStr),
                        (ev.durationMs / 1000L).toString(),
                        ev.isEstimatedDisconnect.toString(),
                        "", "", "", "",
                        csvEsc(ev.notes)
                    ).joinToString(",")
                )
            }

            for (pw in powerEvents) {
                val startStr = TimeAndFormatUtils.formatDateTime(pw.startTime)
                val endStr = pw.endTime?.let { TimeAndFormatUtils.formatDateTime(it) } ?: "ACTIVE"
                sb.appendLine(
                    listOf(
                        "EXTERNAL_POWER",
                        csvEsc(pw.powerSource),
                        "", "", "PowerSource", "SYSTEM_REPORTED",
                        pw.startTime.toString(),
                        csvEsc(startStr),
                        pw.endTime?.toString() ?: "",
                        csvEsc(endStr),
                        (pw.durationMs / 1000L).toString(),
                        "false",
                        pw.initialPct.toString(),
                        pw.finalPct.toString(),
                        pw.avgPowerW?.let { "%.2f".format(it) } ?: "",
                        pw.energyJ?.let { "%.1f".format(it) } ?: "",
                        ""
                    ).joinToString(",")
                )
            }

            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(sb.toString().toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: error("Unable to open destination file stream")

            usbEvents.size + powerEvents.size
        }
    }

    /**
     * Exports permanent daily summaries (screen time, discharge mAh, energy, Wi-Fi/Mobile bytes, USB/charging counts) as CSV.
     */
    suspend fun exportDailySummaryCsv(uri: Uri): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val rows = db.usageDao().getAllDailyAggregatesSync()
            val recByDate = db.recoveredScreenDao().getAllRecoveredDailySync().associateBy { it.localDate }
            val measuredDevByDate = db.usageDao().getAllHourlyDeviceAggregatesSync().groupBy { it.localDate }
            val measuredAppByDate = db.usageDao().getAllHourlyAppAggregatesSync().groupBy { it.localDate }
            val recDevByDate = db.recoveredScreenDao().getAllRecoveredHourlyDeviceSync().groupBy { it.localDate }
            val recAppByDate = db.recoveredScreenDao().getAllRecoveredHourlyAppsSync().groupBy { it.localDate }
            val allDates = (rows.map { it.localDate } + recByDate.keys + measuredDevByDate.keys + recDevByDate.keys).distinct().sorted()
            val measuredByDate = rows.associateBy { it.localDate }

            val estDailyByDate = db.estimationDao().getAllEstimatedDailySync().associateBy { it.localDate }
            val estAppByDate = db.estimationDao().getAllEstimatedHourlyAppsSync().groupBy { it.localDate }
            val sb = StringBuilder()
            sb.appendLine("LocalDate,ScreenOnSec,RecoveredScreenOnSec,FullScreenOnSec,ScreenOffSec,CombinedAppFgSec,RecoveredAppFgSec,FullAppFgSec,Provenance,MeasuredMah,EstimatedMah,FullMah,EstimatedEnergyJ,EstimateConfidence,HasConflictWithConfirmedZero,AppsUsed,Sessions,WholeDeviceDischargeMah,AppAttributedMah,ScreenOffDischargeMah,UnallocatedMah,TotalEnergyJ,ChargingSessions,WifiRxBytes,WifiTxBytes,MobileRxBytes,MobileTxBytes,UsbConnections")
            for (date in allDates) {
                val r = measuredByDate[date]
                val rec = recByDate[date]
                val estDay = estDailyByDate[date]
                val estAppHours = estAppByDate[date].orEmpty()
                val mDevHours = measuredDevByDate[date].orEmpty()
                val mAppHours = measuredAppByDate[date].orEmpty()
                val rDevHours = recDevByDate[date].orEmpty()
                val rAppHours = recAppByDate[date].orEmpty()
                val screenResolved = ScreenTimeReconciler.resolveDayDisplayScreen(
                    localDate = date,
                    measuredHourlyByEpoch = mDevHours.associate { it.hourStartEpoch to it.screenOnMs },
                    recoveredHourlyByEpoch = rDevHours.associate { it.hourStartEpoch to (it.screenOnMs to it.osScreenOnMs) },
                    fallbackMeasuredDailyMs = r?.screenOnMs ?: 0L,
                    fallbackRecoveredDailyMs = rec?.screenOnMs ?: 0L
                )
                val fullScrMs = screenResolved.measuredMs + screenResolved.recoveredMs
                val mAppMsRaw = if (mAppHours.isNotEmpty()) {
                    mAppHours.groupBy { it.hourStartEpoch }.entries.sumOf { (h, list) ->
                        val hScreen = mDevHours.firstOrNull { it.hourStartEpoch == h }?.screenOnMs ?: 0L
                        list.sumOf { it.totalForegroundMs }.coerceAtMost(hScreen)
                    }
                } else {
                    (r?.combinedAppForegroundMs ?: 0L).coerceAtMost(screenResolved.measuredMs)
                }
                val rAppMsRaw = if (rAppHours.isNotEmpty()) {
                    rAppHours.groupBy { it.hourStartEpoch }.entries.sumOf { (h, list) ->
                        val mH = mDevHours.firstOrNull { it.hourStartEpoch == h }?.screenOnMs ?: 0L
                        val rDev = rDevHours.firstOrNull { it.hourStartEpoch == h }
                        val hRes = ScreenTimeReconciler.resolveHourDisplayScreen(
                            hourStartEpoch = h,
                            measuredOnMs = mH,
                            storedRecoveredScreenOnMs = rDev?.screenOnMs ?: 0L,
                            storedOsScreenOnMs = rDev?.osScreenOnMs ?: 0L
                        )
                        list.sumOf { it.totalForegroundMs }.coerceAtMost(hRes.recoveredMs)
                    }
                } else {
                    (rec?.combinedAppForegroundMs ?: 0L).coerceAtMost(screenResolved.recoveredMs)
                }
                val mScrSec = screenResolved.measuredMs / 1000L
                val recScrSec = screenResolved.recoveredMs / 1000L
                val fullScrSec = fullScrMs / 1000L
                val mAppSec = mAppMsRaw.coerceAtMost(screenResolved.measuredMs) / 1000L
                val recAppSec = rAppMsRaw.coerceAtMost((fullScrMs - mAppMsRaw).coerceAtLeast(0L)) / 1000L
                val fullAppSec = (mAppSec + recAppSec).coerceAtMost(fullScrSec)
                val provenance = when {
                    r != null && recScrSec > 0L -> "MEASURED+RECOVERED"
                    r == null && recScrSec > 0L -> "RECOVERED_ONLY"
                    else -> "MEASURED"
                }
                val measuredMahVal = r?.wholeDeviceDischargeMah
                val estimatedMahVal = estDay?.wholeDeviceDischargeMah
                val fullMahVal = when {
                    measuredMahVal != null && estimatedMahVal != null -> measuredMahVal + estimatedMahVal
                    measuredMahVal != null -> measuredMahVal
                    else -> estimatedMahVal
                }
                val estEnergyJ = estDay?.totalEnergyJ
                val estConf = if (estAppHours.isNotEmpty()) estAppHours.map { it.confidence }.average() else null
                sb.appendLine(
                    listOf(
                        date,
                        mScrSec.toString(),
                        recScrSec.toString(),
                        fullScrSec.toString(),
                        ((r?.screenOffMs ?: 0L) / 1000L).toString(),
                        mAppSec.toString(),
                        recAppSec.toString(),
                        fullAppSec.toString(),
                        provenance,
                        measuredMahVal?.let { "%.2f".format(it) } ?: "",
                        estimatedMahVal?.let { "%.2f".format(it) } ?: "",
                        fullMahVal?.let { "%.2f".format(it) } ?: "",
                        estEnergyJ?.let { "%.1f".format(it) } ?: "",
                        estConf?.let { "%.3f".format(it) } ?: "",
                        (rec?.hasConflictWithConfirmedZero == true).toString(),
                        (r?.appsUsedCount ?: 0).toString(),
                        (r?.totalSessions ?: 0).toString(),
                        r?.wholeDeviceDischargeMah?.let { "%.2f".format(it) } ?: "",
                        r?.appAttributedMah?.let { "%.2f".format(it) } ?: "",
                        r?.screenOffDischargeMah?.let { "%.2f".format(it) } ?: "",
                        r?.unallocatedMah?.let { "%.2f".format(it) } ?: "",
                        r?.totalEnergyJ?.let { "%.1f".format(it) } ?: "",
                        (r?.chargingSessionsCount ?: 0).toString(),
                        r?.wifiRxBytes?.toString() ?: "",
                        r?.wifiTxBytes?.toString() ?: "",
                        r?.mobileRxBytes?.toString() ?: "",
                        r?.mobileTxBytes?.toString() ?: "",
                        (r?.usbConnectionsCount ?: 0).toString()
                    ).joinToString(",")
                )
            }
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(sb.toString().toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: error("Unable to open destination file stream")
            allDates.size
        }
    }

    /**
     * Creates a complete ZIP backup of the SQLite database + ALL settings + SHA-256 manifest,
     * cleanly flushing active sessions & ongoing tracking up to the exact last second and
     * performing a verified WAL checkpoint before streaming the snapshot to the ZIP archive.
     */
    suspend fun createFullZipBackup(uri: Uri): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            val snapshotFile = File.createTempFile("supreme_backup_snap_", ".db", context.cacheDir)
            try {
                lateinit var dataset: BackupDataset
                lateinit var settingsSnapshot: SupremeSettings
                var cutoffMs = System.currentTimeMillis()
                var dbSizeBytes = 0L
                var dbSha256 = ""

                val quiesceHandler = telemetryBus?.backupQuiesceHandler
                if (quiesceHandler != null) {
                    quiesceHandler.invoke { handlerCutoffMs ->
                        cutoffMs = handlerCutoffMs
                        checkpointWalSafely()
                        val dbFile = context.getDatabasePath(SupremeOnDatabase.DB_NAME)
                        require(dbFile.exists()) { "Database file does not exist yet." }
                        val (size, sha) = copyFileAndSha256(dbFile, snapshotFile)
                        dbSizeBytes = size
                        dbSha256 = sha
                        dataset = IntelligentBackupMergeEngine.readExistingDataset(db)
                        settingsSnapshot = settingsStore.getCurrent()
                    }
                } else {
                    // Headless / test fallback when SupremeMonitoringService is not bound:
                    // cleanly flush every open checkpoint & session in DB and run final aggregation before snapshot.
                    cutoffMs = System.currentTimeMillis()
                    try {
                        finalizeOpenRecordsForHeadlessBackup(cutoffMs)
                        checkpointWalSafely()
                        val dbFile = context.getDatabasePath(SupremeOnDatabase.DB_NAME)
                        require(dbFile.exists()) { "Database file does not exist yet." }
                        val (size, sha) = copyFileAndSha256(dbFile, snapshotFile)
                        dbSizeBytes = size
                        dbSha256 = sha
                        dataset = IntelligentBackupMergeEngine.readExistingDataset(db)
                        settingsSnapshot = settingsStore.getCurrent()
                    } finally {
                        advancedNetworkMonitor?.resumeAfterBackupQuiesceIfEnabled()
                    }
                }

                val settingsJsonObj = SettingsBackupCodec.encodeToJson(settingsSnapshot)
                val settingsCount = SettingsBackupCodec.countRecognizedKeys(settingsJsonObj)
                val settingsJson = settingsJsonObj.toString(2)

                val countsJson = JSONObject().apply {
                    put("totalRecords", dataset.totalRecordCount())
                    put("appIdentities", dataset.appIdentities.size)
                    put("batterySessions", dataset.batterySessions.size)
                    put("rawBatterySamples", dataset.rawBatterySamples.size)
                    put("batteryHealthRecords", dataset.batteryHealthRecords.size)
                    put("rawScreenSessions", dataset.rawScreenSessions.size)
                    put("rawForegroundSessions", dataset.rawForegroundSessions.size)
                    put("hourlyAppAggregates", dataset.hourlyAppAggregates.size)
                    put("hourlyDeviceAggregates", dataset.hourlyDeviceAggregates.size)
                    put("dailyAggregates", dataset.dailyAggregates.size)
                    put("usbDevices", dataset.usbDevices.size)
                    put("usbConnectionEvents", dataset.usbConnectionEvents.size)
                    put("externalPowerEvents", dataset.externalPowerEvents.size)
                    put("monitoringEvents", dataset.monitoringEvents.size)
                    put("trueBatteryHourlyApps", dataset.trueBatteryHourlyApps.size)
                    put("trueBatteryHourlyDevices", dataset.trueBatteryHourlyDevices.size)
                    put("trueBatteryCheckpoints", dataset.trueBatteryCheckpoints.size)
                    put("monitoringSessions", dataset.monitoringSessions.size)
                    put("monitoringSamples", dataset.monitoringSamples.size)
                    put("monitoringSessionAppUsage", dataset.monitoringSessionAppUsage.size)
                    put("monitoringIntervalAppUsage", dataset.monitoringIntervalAppUsage.size)
                    put("measuredCoverageHours", dataset.measuredCoverageHours.size)
                    put("recoveredCoverageHours", dataset.recoveredCoverageHours.size)
                    put("recoveredAppCoverageHours", dataset.recoveredAppCoverageHours.size)
                    put("recoveredHourlyAppScreen", dataset.recoveredHourlyAppScreen.size)
                    put("recoveredHourlyDeviceScreen", dataset.recoveredHourlyDeviceScreen.size)
                    put("recoveredDailyScreen", dataset.recoveredDailyScreen.size)
                }

                val appVersionName = resolveAppVersionName()
                val manifestJson = JSONObject().apply {
                    put("format", "SUPREME_ON_BACKUP")
                    put("backupFormatVersion", CURRENT_BACKUP_FORMAT_VERSION)
                    put("schemaVersion", SupremeOnDatabase.SCHEMA_VERSION)
                    put("appVersion", appVersionName)
                    put("createdAtEpochMs", cutoffMs)
                    put("cutoffEpochMs", cutoffMs)
                    put("installEpochMs", settingsSnapshot.installEpochMs)
                    put("settingsBackupVersion", SettingsBackupCodec.CURRENT_SETTINGS_BACKUP_VERSION)
                    put("settingsCount", settingsCount)
                    put("dbFileName", SupremeOnDatabase.DB_NAME)
                    put("dbSizeBytes", dbSizeBytes)
                    put("dbSha256", dbSha256)
                    put("recordCounts", countsJson)
                }.toString(2)

                context.contentResolver.openOutputStream(uri)?.use { os ->
                    ZipOutputStream(BufferedOutputStream(os)).use { zos ->
                        zos.putNextEntry(ZipEntry("manifest.json"))
                        zos.write(manifestJson.toByteArray(Charsets.UTF_8))
                        zos.closeEntry()

                        zos.putNextEntry(ZipEntry("settings.json"))
                        zos.write(settingsJson.toByteArray(Charsets.UTF_8))
                        zos.closeEntry()

                        zos.putNextEntry(ZipEntry(SupremeOnDatabase.DB_NAME))
                        FileInputStream(snapshotFile).use { fis ->
                            val buf = ByteArray(COPY_BUFFER_BYTES)
                            while (true) {
                                val read = fis.read(buf)
                                if (read <= 0) break
                                zos.write(buf, 0, read)
                            }
                        }
                        zos.closeEntry()
                    }
                } ?: error("Unable to open backup destination stream")

                val now = System.currentTimeMillis()
                settingsStore.update { it.copy(lastBackupEpochMs = now) }
                db.monitoringEventDao().insert(
                    MonitoringEventEntity(
                        timestamp = now,
                        category = "BACKUP",
                        status = "OK",
                        message = "Full ZIP backup created (${dataset.totalRecordCount()} records, $settingsCount settings, ${dbSizeBytes / 1024} KB, SHA-256 verified)."
                    )
                )
                try {
                    val summaryJson = JSONObject().apply {
                        put("fileName", uri.lastPathSegment ?: "supreme_on_backup.zip")
                        put("fileLocation", uri.toString())
                        put("sizeBytes", dbSizeBytes)
                        put("checksum", dbSha256)
                        put("totalRecords", dataset.totalRecordCount())
                        put("settingsCount", settingsCount)
                        put("schemaVersion", SupremeOnDatabase.SCHEMA_VERSION)
                        put("note", "Full ZIP backup created (${dataset.totalRecordCount()} records, $settingsCount settings, SHA-256 verified).")
                    }.toString()
                    db.estimationDao().saveOperationReportAndPrune(
                        com.example.data.db.OperationReportEntity(
                            type = com.example.data.db.OperationReportTypes.BACKUP,
                            createdAtMs = now,
                            status = com.example.data.db.OperationReportStatuses.SUCCESS,
                            durationMs = 0L,
                            title = "ZIP Backup (${dataset.totalRecordCount()} records)",
                            summaryJson = summaryJson
                        ),
                        keep = 50
                    )
                } catch (_: Exception) {
                }
                dbSizeBytes
            } finally {
                snapshotFile.delete()
            }
        }
    }

    /**
     * Terminates open DB sessions/events and persisted open screen/foreground checkpoints
     * cleanly up to [cutoffMs] and runs final aggregation when running without an active service.
     */
    private suspend fun finalizeOpenRecordsForHeadlessBackup(cutoffMs: Long) {
        val usageDao = db.usageDao()
        val batteryDao = db.batteryDao()
        val usbDao = db.usbAndPowerDao()
        val netRepo = NetworkSessionRepository(db)

        // 1. Flush any open screen-on / foreground checkpoints up to cutoffMs
        val checkpoints = settingsStore.readOpenTrackingCheckpoints()
        var flushedCheckpoints = false
        if (checkpoints.fgPackage.isNotBlank() && checkpoints.fgStartMs > 0L) {
            val fgEnd = maxOf(cutoffMs, checkpoints.fgAliveMs, checkpoints.fgStartMs)
            if (fgEnd > checkpoints.fgStartMs) {
                val dur = fgEnd - checkpoints.fgStartMs
                val slices = TimeAndFormatUtils.splitAcrossLocalHours(checkpoints.fgStartMs, fgEnd)
                for (slice in slices) {
                    val isCharging = batteryDao.getAllActiveSessions()
                        .any { it.sessionType == com.example.data.db.SessionTypes.CHARGING && it.startTime <= slice.endMs }
                    usageDao.insertRawForegroundSession(
                        RawForegroundSessionEntity(
                            packageName = checkpoints.fgPackage,
                            startTime = slice.startMs,
                            endTime = slice.endMs,
                            localDate = slice.localDate,
                            hourStartEpoch = slice.hourStartEpoch,
                            onBatteryDurationMs = if (isCharging) 0L else slice.durationMs,
                            chargingDurationMs = if (isCharging) slice.durationMs else 0L,
                            attributedMah = null,
                            attributedEnergyJ = null,
                            sampleCount = 0,
                            measurementQuality = MeasurementQuality.MEASURED,
                            isAggregated = false
                        )
                    )
                }
                if (dur > 0L) flushedCheckpoints = true
            }
        }
        if (checkpoints.screenStartMs > 0L) {
            val scrEnd = maxOf(cutoffMs, checkpoints.screenAliveMs, checkpoints.screenStartMs)
            if (scrEnd > checkpoints.screenStartMs) {
                usageDao.insertRawScreenSession(
                    RawScreenSessionEntity(
                        type = com.example.data.db.SessionTypes.SCREEN_ON,
                        startTime = checkpoints.screenStartMs,
                        endTime = scrEnd,
                        localDate = TimeAndFormatUtils.formatLocalDate(checkpoints.screenStartMs),
                        startChargeUah = null,
                        endChargeUah = null,
                        startLevelPct = null,
                        endLevelPct = null,
                        hadChargingInterruption = false,
                        deviceDischargeMah = null,
                        deviceEnergyJ = null,
                        quality = MeasurementQuality.MEASURED,
                        isAggregated = false
                    )
                )
                flushedCheckpoints = true
            }
        }
        if (flushedCheckpoints || checkpoints.screenStartMs > 0L || checkpoints.fgStartMs > 0L) {
            settingsStore.updateOpenTrackingCheckpoints(0L, 0L, null, 0L, 0L)
        }

        // 2. Finalize open battery sessions up to exact cutoffMs (never freeze a stale partial durationMs!)
        for (openSession in batteryDao.getAllActiveSessions()) {
            val latestSampleTs = batteryDao.getSamplesForSession(openSession.id).maxOfOrNull { it.timestamp } ?: 0L
            val endAt = maxOf(cutoffMs, openSession.startTime, latestSampleTs)
            val dur = (endAt - openSession.startTime - openSession.totalGapMs).coerceAtLeast(0L)
            batteryDao.updateSession(
                openSession.copy(
                    endTime = endAt,
                    durationMs = dur,
                    isFinalized = true
                )
            )
            batteryDao.deleteCheckpointForSession(openSession.id)
        }

        usbDao.getActiveExternalPowerEvent()?.let { activePower ->
            val endAt = maxOf(cutoffMs, activePower.startTime)
            usbDao.updateExternalPowerEvent(
                activePower.copy(
                    endTime = endAt,
                    durationMs = (endAt - activePower.startTime).coerceAtLeast(0L)
                )
            )
        }

        for (openUsb in usbDao.getOpenUsbConnectionEvents()) {
            val endAt = maxOf(cutoffMs, openUsb.attachedAt)
            usbDao.updateUsbConnectionEvent(
                openUsb.copy(
                    detachedAt = endAt,
                    durationMs = (endAt - openUsb.attachedAt).coerceAtLeast(0L),
                    isEstimatedDisconnect = false,
                    notes = if (openUsb.notes.isBlank()) "Ended cleanly for backup" else "${openUsb.notes} • Ended cleanly for backup"
                )
            )
        }

        advancedNetworkMonitor?.finalizeForBackupQuiesce(cutoffMs)
        for (openNet in netRepo.getOpenSessions()) {
            val endAt = maxOf(cutoffMs, openNet.startTimeMs, openNet.lastVerifiedSampleAtMs)
            netRepo.compactSessionSamplesToMinuteMinimum(
                sessionId = openNet.sessionId,
                completedBeforeMs = Long.MAX_VALUE,
                sessionStartMs = openNet.startTimeMs
            )
            netRepo.finalizeSession(
                sessionId = openNet.sessionId,
                finalStatus = MonitoringSessionStatus.FINALIZED,
                endTimeMs = endAt,
                reason = "Ended cleanly for backup",
                nowMs = cutoffMs
            )
        }

        AggregationAndCleanupEngine(db, settingsStore).runAggregation()
    }

    /**
     * Inspects a ZIP backup before restoration: verifies format, schema compatibility, SHA-256 checksum,
     * validates incoming records, and computes an intelligent non-destructive merge preview against the live DB.
     */
    suspend fun inspectZipBackup(uri: Uri): BackupInspectionResult = withContext(Dispatchers.IO) {
        val tempFile = File.createTempFile("supreme_inspect_", ".db", context.cacheDir)
        try {
            val extracted = extractAndVerifyArchive(uri, tempFile)
                ?: return@withContext BackupInspectionResult(
                    valid = false,
                    schemaVersion = 0,
                    createdAtEpochMs = 0L,
                    appVersion = "",
                    dbSizeBytes = 0L,
                    summaryMessage = "Unable to open backup archive."
                )
            if (!extracted.valid) {
                return@withContext extracted.toInvalidResult()
            }

            val incoming = readBackupDatasetFromSqlite(tempFile)
            val existing = IntelligentBackupMergeEngine.readExistingDataset(db)
            val sealedUntil = settingsStore.getCurrent().sealedUntilEpochMs
            val plan = IntelligentBackupMergeEngine.planMerge(existing, incoming, sealedUntilEpochMs = sealedUntil)
            val preview = plan.preview

            BackupInspectionResult(
                valid = true,
                schemaVersion = extracted.schemaVersion,
                backupFormatVersion = extracted.backupFormatVersion,
                createdAtEpochMs = extracted.createdAtEpochMs,
                appVersion = extracted.appVersion,
                dbSizeBytes = extracted.dbSizeBytes,
                installEpochMs = extracted.installEpochMs,
                preview = preview,
                summaryMessage = buildString {
                    append("Verified Supreme ON backup (schema v${extracted.schemaVersion}, ${preview.totalRecordsFound} records, ${extracted.dbSizeBytes / 1024} KB")
                    if (extracted.hasSettings) append(", ${extracted.settingsCount} settings")
                    append(").")
                },
                hasSettings = extracted.hasSettings,
                settingsCount = extracted.settingsCount,
                settingsFormatVersion = extracted.settingsFormatVersion
            )
        } catch (e: Exception) {
            BackupInspectionResult(
                valid = false,
                schemaVersion = 0,
                createdAtEpochMs = 0L,
                appVersion = "",
                dbSizeBytes = 0L,
                summaryMessage = "Failed to inspect backup: ${e.message}"
            )
        } finally {
            tempFile.delete()
            File(tempFile.path + "-wal").delete()
            File(tempFile.path + "-shm").delete()
        }
    }

    /**
     * Intelligently merges verified ZIP backup into the existing database inside a single transaction.
     * Coordinates with [LiveTelemetryBus.restoreQuiesceHandler] when the monitoring service is active
     * so ongoing sessions flush cleanly before restore and never race with the merge transaction.
     * When [restoreSettings] is true and the archive contains `settings.json`, ALL compatible settings
     * are restored safely (even when the database already contains data), preserving device-local
     * runtime state and always merging `installEpochMs` backwards via `minOf`.
     */
    suspend fun restoreFromZipBackup(
        uri: Uri,
        restoreSettings: Boolean = true
    ): Result<RestoreMergeReport> = withContext(Dispatchers.IO) {
        runCatching {
            val tempFile = File.createTempFile("supreme_restore_", ".db", context.cacheDir)
            try {
                val extracted = extractAndVerifyArchive(uri, tempFile)
                    ?: error("Unable to open backup archive.")
                require(extracted.valid) { extracted.errorMessage ?: "Invalid backup archive." }

                val incoming = readBackupDatasetFromSqlite(tempFile)
                val settingsJson = extracted.settingsText?.let { runCatching { JSONObject(it) }.getOrNull() }
                val earliestRestoredEpoch = findEarliestTimestamp(incoming, extracted.installEpochMs)

                suspend fun performAtomicRestore(): RestoreMergeReport {
                    val existing = IntelligentBackupMergeEngine.readExistingDataset(db)
                    val restoreNowMs = System.currentTimeMillis()
                    val sealedUntil = settingsStore.getCurrent().sealedUntilEpochMs
                    val nineDayWindow = ScreenTimeReconciler.computeNineDayWindow(
                        nowMs = restoreNowMs,
                        sealedUntilEpochMs = sealedUntil
                    )
                    val canReconstructFromR = onReconstructRecoveredAfterRestore != null &&
                        com.example.monitoring.PermissionChecker.hasUsageAccess(context)
                    val plan = IntelligentBackupMergeEngine.planMerge(
                        existing = existing,
                        incoming = incoming,
                        sealedUntilEpochMs = sealedUntil,
                        includeUnsealedRecovered = !canReconstructFromR,
                        unsealedRecoveredCutoffMs = nineDayWindow.effectiveStartEpochMs
                    )

                    // Execute atomic non-destructive merge inside a single Room transaction
                    val baseReport = IntelligentBackupMergeEngine.executeMerge(db, plan)

                    if (plan.compactMonitoringSessionIds.isNotEmpty()) {
                        val netRepo = NetworkSessionRepository(db)
                        val sessionStartLookup = plan.monitoringSessionsToInsert.associate { it.sessionId to it.startTimeMs }
                        for (sid in plan.compactMonitoringSessionIds) {
                            val sStart = sessionStartLookup[sid] ?: (netRepo.getSessionById(sid)?.startTimeMs ?: 0L)
                            netRepo.compactSessionSamplesToMinuteMinimum(
                                sessionId = sid,
                                completedBeforeMs = Long.MAX_VALUE,
                                sessionStartMs = sStart
                            )
                        }
                    }

                    val aggregationEngine = AggregationAndCleanupEngine(db, settingsStore)
                    if (baseReport.hasUnaggregatedRaw) {
                        aggregationEngine.runAggregation()
                    }

                    // Reconcile affected daily summaries ONLY for dates that have hourly rows (never overwrite daily-only summaries!)
                    val datesToCheck = (baseReport.datesWithNewHourlyData + baseReport.datesWithNewBatteryOrUsb).sorted()
                    val usageDao = db.usageDao()
                    val batteryDao = db.batteryDao()
                    val usbDao = db.usbAndPowerDao()

                    for (date in datesToCheck) {
                        val hasHourly = usageDao.getHourlyAppAggregatesForDate(date).isNotEmpty() ||
                            usageDao.getHourlyDeviceAggregatesForDateSync(date).isNotEmpty()
                        if (hasHourly) {
                            aggregationEngine.rebuildDailyAggregateForDate(date, usageDao, batteryDao, usbDao)
                        } else {
                            // Daily-only historical date: update only charging/USB event counters if daily summary exists
                            val existingDaily = usageDao.getDailyAggregatesInRangeSync(date, date).firstOrNull()
                            if (existingDaily != null) {
                                val chgCount = batteryDao.countChargingSessionsForDate(date)
                                val usbCount = usbDao.countUsbConnectionsForDate(date)
                                if (chgCount != existingDaily.chargingSessionsCount || usbCount != existingDaily.usbConnectionsCount) {
                                    usageDao.upsertDailyAggregate(
                                        existingDaily.copy(
                                            chargingSessionsCount = chgCount,
                                            usbConnectionsCount = usbCount
                                        )
                                    )
                                }
                            }
                        }
                    }

                    // Apply settings / merged install timestamp BEFORE reconstructing H = R \ M
                    // so recovery scans the full restored history window.
                    var restoredSettingsCount = 0
                    var settingsApplied = false
                    settingsStore.update { cur ->
                        val mergedInstall = when {
                            cur.installEpochMs > 0L && earliestRestoredEpoch > 0L ->
                                minOf(cur.installEpochMs, earliestRestoredEpoch)
                            earliestRestoredEpoch > 0L -> earliestRestoredEpoch
                            else -> cur.installEpochMs
                        }
                        if (restoreSettings && settingsJson != null) {
                            val decoded = SettingsBackupCodec.mergeIntoCurrent(cur, settingsJson, mergedInstall)
                            restoredSettingsCount = decoded.keysApplied
                            settingsApplied = true
                            decoded.merged
                        } else {
                            cur.copy(installEpochMs = mergedInstall)
                        }
                    }

                    val wipeCutoffMs = nineDayWindow.effectiveStartEpochMs
                    val wipeCutoffDate = nineDayWindow.effectiveStartDate
                    val reconstructDates = buildSet {
                        addAll(baseReport.datesWithNewHourlyData)
                        existing.recoveredHourlyAppScreen.filter { !it.isSealed }.forEach { add(it.localDate) }
                        existing.recoveredHourlyDeviceScreen.filter { !it.isSealed }.forEach { add(it.localDate) }
                        incoming.recoveredHourlyAppScreen.filter { !it.isSealed }.forEach { add(it.localDate) }
                        incoming.recoveredHourlyDeviceScreen.filter { !it.isSealed }.forEach { add(it.localDate) }
                    }.filter { it >= nineDayWindow.startDate && it >= wipeCutoffDate }.toSet()

                    var reconstructedFromR = false
                    if (canReconstructFromR) {
                        // Wipe ONLY unsealed H and stale unsealed estimates within the shared 9-day rebuild window
                        // (10th day and older, plus all sealed records, remain completely untouched).
                        val recDao = db.recoveredScreenDao()
                        val estDao = db.estimationDao()
                        recDao.deleteAllUnsealedRecoveredData(wipeCutoffMs, wipeCutoffDate)
                        estDao.deleteUnsealedEstimatedData(wipeCutoffMs, wipeCutoffDate)
                        ScreenTimeRecoveryEngine.rebuildRecoveredDailyForDate(
                            date = wipeCutoffDate,
                            recDao = recDao,
                            usageDao = usageDao,
                            sawDeviceScreenEvents = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P,
                            nowMs = restoreNowMs
                        )
                        reconstructedFromR = runCatching {
                            onReconstructRecoveredAfterRestore.invoke("restore_reconstruct_h", wipeCutoffMs)
                        }.getOrDefault(false)
                    }
                    if (!reconstructedFromR && reconstructDates.isNotEmpty()) {
                        // Fallback when Usage Access is unavailable: shrink unsealed H against M
                        // conservatively within the 9-day window and wipe stale unsealed estimates.
                        aggregationEngine.reconcileUnsealedRecoveredForDates(reconstructDates, nowMs = restoreNowMs)
                    }

                    val finalSummary = if (settingsApplied && restoredSettingsCount > 0) {
                        baseReport.summaryMessage.removeSuffix(".") + " • $restoredSettingsCount settings restored."
                    } else {
                        baseReport.summaryMessage
                    }
                    val finalReport = baseReport.copy(
                        summaryMessage = finalSummary,
                        settingsRestored = settingsApplied,
                        restoredSettingsCount = restoredSettingsCount
                    )

                    db.monitoringEventDao().insert(
                        MonitoringEventEntity(
                            timestamp = System.currentTimeMillis(),
                            category = "BACKUP",
                            status = if (finalReport.failedRecords == 0) "OK" else "WARNING",
                            message = finalReport.summaryMessage
                        )
                    )
                    try {
                        val restoreNow = System.currentTimeMillis()
                        val restoreStatus = when {
                            finalReport.failedRecords > 0 && finalReport.successfullyImported == 0 -> com.example.data.db.OperationReportStatuses.FAILED
                            finalReport.failedRecords > 0 || finalReport.unresolvedConflicts > 0 -> com.example.data.db.OperationReportStatuses.WARNING
                            else -> com.example.data.db.OperationReportStatuses.SUCCESS
                        }
                        val summaryJson = JSONObject().apply {
                            put("importedNew", finalReport.successfullyImported)
                            put("splitSlices", finalReport.splitSlicesImported)
                            put("mergedOrPreserved", finalReport.preservedExisting)
                            put("skippedDuplicates", finalReport.skippedDuplicates)
                            put("conflicts", finalReport.unresolvedConflicts)
                            put("failed", finalReport.failedRecords)
                            put("invalid", finalReport.invalidOrUnsupported)
                            put("settingsRestored", finalReport.settingsRestored)
                            put("settingsCount", finalReport.restoredSettingsCount)
                            put("note", finalReport.summaryMessage)
                        }.toString()
                        db.estimationDao().saveOperationReportAndPrune(
                            com.example.data.db.OperationReportEntity(
                                type = com.example.data.db.OperationReportTypes.RESTORE,
                                createdAtMs = restoreNow,
                                status = restoreStatus,
                                durationMs = 0L,
                                title = "Restore (${finalReport.successfullyImported} new)",
                                summaryJson = summaryJson
                            ),
                            keep = 50
                        )
                    } catch (_: Exception) {
                    }
                    onRestoreCompleted?.invoke("restore")

                    return finalReport
                }

                val restoreHandler = telemetryBus?.restoreQuiesceHandler
                if (restoreHandler != null) {
                    lateinit var resultReport: RestoreMergeReport
                    restoreHandler.invoke {
                        resultReport = performAtomicRestore()
                    }
                    resultReport
                } else {
                    performAtomicRestore()
                }
            } finally {
                tempFile.delete()
                File(tempFile.path + "-wal").delete()
                File(tempFile.path + "-shm").delete()
            }
        }
    }

    private fun extractAndVerifyArchive(uri: Uri, targetDbFile: File): ExtractedBackupArchive? {
        var manifestText: String? = null
        var settingsText: String? = null
        var hasDbEntry = false
        var actualDbBytes = 0L
        var actualSha = ""
        var securityError: String? = null

        context.contentResolver.openInputStream(uri)?.use { ins ->
            ZipInputStream(BufferedInputStream(ins)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val name = entry.name
                    if (name.contains("..") || name.contains('\\') || name.startsWith("/")) {
                        securityError = "Invalid archive: unsafe entry path rejected."
                        break
                    }
                    if (!entry.isDirectory) {
                        when (name) {
                            "manifest.json" -> {
                                val bytes = readBoundedBytes(zis, MAX_MANIFEST_BYTES)
                                    ?: run {
                                        securityError = "Invalid archive: manifest.json exceeds size limit."
                                        null
                                    }
                                if (bytes != null) manifestText = bytes.toString(Charsets.UTF_8)
                            }
                            "settings.json" -> {
                                val bytes = readBoundedBytes(zis, MAX_SETTINGS_BYTES)
                                    ?: run {
                                        securityError = "Invalid archive: settings.json exceeds size limit."
                                        null
                                    }
                                if (bytes != null) settingsText = bytes.toString(Charsets.UTF_8)
                            }
                            SupremeOnDatabase.DB_NAME -> {
                                val copyResult = copyBoundedStreamAndSha256(zis, targetDbFile, MAX_DB_BYTES)
                                if (copyResult == null) {
                                    securityError = "Invalid archive: database payload exceeds maximum allowed size."
                                } else {
                                    actualDbBytes = copyResult.first
                                    actualSha = copyResult.second
                                    hasDbEntry = true
                                }
                            }
                        }
                    }
                    if (securityError != null) break
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        } ?: return null

        securityError?.let {
            return ExtractedBackupArchive(valid = false, errorMessage = it)
        }

        val mText = manifestText ?: return ExtractedBackupArchive(
            valid = false,
            errorMessage = "Invalid archive: missing manifest.json"
        )
        if (!hasDbEntry || !targetDbFile.exists() || actualDbBytes == 0L) {
            return ExtractedBackupArchive(
                valid = false,
                errorMessage = "Invalid archive: missing database payload"
            )
        }

        val json = runCatching { JSONObject(mText) }.getOrElse {
            return ExtractedBackupArchive(
                valid = false,
                errorMessage = "Invalid archive: corrupted manifest.json"
            )
        }
        if (json.optString("format") != "SUPREME_ON_BACKUP") {
            return ExtractedBackupArchive(
                valid = false,
                errorMessage = "Archive is not a Supreme ON backup."
            )
        }

        val dbFileName = json.optString("dbFileName", SupremeOnDatabase.DB_NAME)
        if (dbFileName.isNotBlank() && dbFileName != SupremeOnDatabase.DB_NAME) {
            return ExtractedBackupArchive(
                valid = false,
                errorMessage = "Invalid archive: unexpected database payload name."
            )
        }

        val schemaVersion = json.optInt("schemaVersion", -1)
        val formatVersion = json.optInt("backupFormatVersion", 1)
        val createdAt = json.optLong("createdAtEpochMs", 0L)
        val appVersion = json.optString("appVersion", "1.0.0")

        if (formatVersion <= 0 || formatVersion > CURRENT_BACKUP_FORMAT_VERSION) {
            return ExtractedBackupArchive(
                valid = false,
                schemaVersion = schemaVersion,
                backupFormatVersion = formatVersion,
                createdAtEpochMs = createdAt,
                appVersion = appVersion,
                dbSizeBytes = actualDbBytes,
                errorMessage = "Unsupported backup format version ($formatVersion > $CURRENT_BACKUP_FORMAT_VERSION)."
            )
        }

        if (schemaVersion <= 0 || schemaVersion > SupremeOnDatabase.SCHEMA_VERSION) {
            return ExtractedBackupArchive(
                valid = false,
                schemaVersion = schemaVersion,
                backupFormatVersion = formatVersion,
                createdAtEpochMs = createdAt,
                appVersion = appVersion,
                dbSizeBytes = actualDbBytes,
                errorMessage = "Incompatible schema version ($schemaVersion > ${SupremeOnDatabase.SCHEMA_VERSION})."
            )
        }

        val declaredSize = json.optLong("dbSizeBytes", -1L)
        if (declaredSize > 0L && declaredSize != actualDbBytes) {
            return ExtractedBackupArchive(
                valid = false,
                schemaVersion = schemaVersion,
                backupFormatVersion = formatVersion,
                createdAtEpochMs = createdAt,
                appVersion = appVersion,
                dbSizeBytes = actualDbBytes,
                errorMessage = "Integrity check failed: database size mismatch."
            )
        }

        val expectedSha = json.optString("dbSha256", "").trim()
        if (!SHA256_HEX_REGEX.matches(expectedSha) || !expectedSha.equals(actualSha, ignoreCase = true)) {
            return ExtractedBackupArchive(
                valid = false,
                schemaVersion = schemaVersion,
                backupFormatVersion = formatVersion,
                createdAtEpochMs = createdAt,
                appVersion = appVersion,
                dbSizeBytes = actualDbBytes,
                errorMessage = "Integrity check failed: SHA-256 checksum mismatch."
            )
        }

        if (!verifySqliteFileIntegrity(targetDbFile)) {
            return ExtractedBackupArchive(
                valid = false,
                schemaVersion = schemaVersion,
                backupFormatVersion = formatVersion,
                createdAtEpochMs = createdAt,
                appVersion = appVersion,
                dbSizeBytes = actualDbBytes,
                errorMessage = "Integrity check failed: database file is corrupted or unreadable."
            )
        }

        val parsedSettings = settingsText?.let { runCatching { JSONObject(it) }.getOrNull() }
        val hasSettings = parsedSettings != null
        val settingsCount = parsedSettings?.let { SettingsBackupCodec.countRecognizedKeys(it) } ?: 0
        val settingsVersion = parsedSettings?.optInt("settingsBackupVersion", 1) ?: 0
        val settingsInstall = parsedSettings?.optLong("installEpochMs", 0L) ?: 0L
        val manifestInstall = json.optLong("installEpochMs", 0L)
        val resolvedInstall = when {
            manifestInstall > 0L && settingsInstall > 0L -> minOf(manifestInstall, settingsInstall)
            manifestInstall > 0L -> manifestInstall
            else -> settingsInstall
        }

        return ExtractedBackupArchive(
            valid = true,
            schemaVersion = schemaVersion,
            backupFormatVersion = formatVersion,
            createdAtEpochMs = createdAt,
            appVersion = appVersion,
            dbSizeBytes = actualDbBytes,
            installEpochMs = resolvedInstall,
            settingsText = settingsText,
            hasSettings = hasSettings,
            settingsCount = settingsCount,
            settingsFormatVersion = settingsVersion
        )
    }

    private fun readBackupDatasetFromSqlite(dbFile: File): BackupDataset {
        val sqlite = SQLiteDatabase.openDatabase(
            dbFile.path,
            null,
            SQLiteDatabase.OPEN_READONLY
        )
        return sqlite.use { sdb ->
            val tables = mutableSetOf<String>()
            sdb.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { c ->
                while (c.moveToNext()) {
                    tables.add(c.getString(0))
                }
            }

            fun has(table: String) = table in tables

            val apps = if (has("app_identities")) queryList(sdb, "SELECT * FROM app_identities") { c ->
                AppIdentityEntity(
                    packageName = c.str("packageName"),
                    appName = c.str("appName"),
                    uid = c.integer("uid"),
                    isSystemApp = c.bool("isSystemApp"),
                    firstSeenAt = c.lng("firstSeenAt"),
                    lastSeenAt = c.lng("lastSeenAt")
                )
            } else emptyList()

            val rawFg = if (has("raw_foreground_sessions")) queryList(sdb, "SELECT * FROM raw_foreground_sessions") { c ->
                RawForegroundSessionEntity(
                    id = c.lng("id"),
                    packageName = c.str("packageName"),
                    startTime = c.lng("startTime"),
                    endTime = c.lng("endTime"),
                    localDate = c.str("localDate"),
                    hourStartEpoch = c.lng("hourStartEpoch"),
                    onBatteryDurationMs = c.lng("onBatteryDurationMs"),
                    chargingDurationMs = c.lng("chargingDurationMs"),
                    attributedMah = c.dblOrNull("attributedMah"),
                    attributedEnergyJ = c.dblOrNull("attributedEnergyJ"),
                    sampleCount = c.integer("sampleCount"),
                    measurementQuality = c.str("measurementQuality", MeasurementQuality.MEASURED),
                    isAggregated = c.bool("isAggregated")
                )
            } else emptyList()

            val rawScr = if (has("raw_screen_sessions")) queryList(sdb, "SELECT * FROM raw_screen_sessions") { c ->
                RawScreenSessionEntity(
                    id = c.lng("id"),
                    type = c.str("type"),
                    startTime = c.lng("startTime"),
                    endTime = c.lng("endTime"),
                    localDate = c.str("localDate"),
                    startChargeUah = c.lngOrNull("startChargeUah"),
                    endChargeUah = c.lngOrNull("endChargeUah"),
                    startLevelPct = c.intOrNull("startLevelPct"),
                    endLevelPct = c.intOrNull("endLevelPct"),
                    hadChargingInterruption = c.bool("hadChargingInterruption"),
                    deviceDischargeMah = c.dblOrNull("deviceDischargeMah"),
                    deviceEnergyJ = c.dblOrNull("deviceEnergyJ"),
                    quality = c.str("quality", MeasurementQuality.MEASURED),
                    isAggregated = c.bool("isAggregated")
                )
            } else emptyList()

            val rawBatSamples = if (has("raw_battery_samples")) queryList(sdb, "SELECT * FROM raw_battery_samples") { c ->
                RawBatterySampleEntity(
                    id = c.lng("id"),
                    sessionId = c.lng("sessionId"),
                    timestamp = c.lng("timestamp"),
                    levelPct = c.integer("levelPct"),
                    chargeCounterUah = c.lngOrNull("chargeCounterUah"),
                    currentMicroAmps = c.lngOrNull("currentMicroAmps"),
                    voltageMv = c.intOrNull("voltageMv"),
                    powerWatts = c.dblOrNull("powerWatts"),
                    tempTenthsC = c.intOrNull("tempTenthsC"),
                    isCharging = c.bool("isCharging"),
                    powerSource = c.str("powerSource"),
                    isScreenOn = c.bool("isScreenOn"),
                    foregroundPackage = c.strOrNull("foregroundPackage"),
                    gapBeforeMs = c.lng("gapBeforeMs")
                )
            } else emptyList()

            val unifiedHourlyApp = if (has("hourly_app_aggregates")) queryList(sdb, "SELECT * FROM hourly_app_aggregates") { c ->
                HourlyAppAggregateEntity(
                    id = c.lng("id"),
                    packageName = c.str("packageName"),
                    hourStartEpoch = c.lng("hourStartEpoch"),
                    localDate = c.str("localDate"),
                    year = c.integer("year"),
                    month = c.integer("month"),
                    dayOfMonth = c.integer("dayOfMonth"),
                    hourOfDay = c.integer("hourOfDay"),
                    totalForegroundMs = c.lng("totalForegroundMs"),
                    onBatteryForegroundMs = c.lng("onBatteryForegroundMs"),
                    chargingForegroundMs = c.lng("chargingForegroundMs"),
                    sessionCount = c.integer("sessionCount"),
                    launchCount = c.integer("launchCount"),
                    attributedMah = c.dblOrNull("attributedMah"),
                    attributedEnergyJ = c.dblOrNull("attributedEnergyJ"),
                    wifiRxBytes = c.lngOrNull("wifiRxBytes"),
                    wifiTxBytes = c.lngOrNull("wifiTxBytes"),
                    mobileRxBytes = c.lngOrNull("mobileRxBytes"),
                    mobileTxBytes = c.lngOrNull("mobileTxBytes"),
                    measurementQuality = c.str("measurementQuality", MeasurementQuality.ESTIMATED),
                    isSealed = c.bool("isSealed"),
                    confidence = c.dblOrNull("confidence") ?: 1.0,
                    sourceTier = c.str("sourceTier", MeasurementQuality.MEASURED),
                    updatedAtMs = c.lng("updatedAtMs"),
                    recoveredForegroundMs = c.lng("recoveredForegroundMs"),
                    recoveredOnBatteryForegroundMs = c.lng("recoveredOnBatteryForegroundMs"),
                    recoveredChargingForegroundMs = c.lng("recoveredChargingForegroundMs"),
                    recoveredSessionCount = c.integer("recoveredSessionCount"),
                    recoveredLaunchCount = c.integer("recoveredLaunchCount"),
                    recoveredAttributedMah = c.dblOrNull("recoveredAttributedMah"),
                    recoveredAttributedEnergyJ = c.dblOrNull("recoveredAttributedEnergyJ"),
                    recoveredWifiRxBytes = c.lngOrNull("recoveredWifiRxBytes"),
                    recoveredWifiTxBytes = c.lngOrNull("recoveredWifiTxBytes"),
                    recoveredMobileRxBytes = c.lngOrNull("recoveredMobileRxBytes"),
                    recoveredMobileTxBytes = c.lngOrNull("recoveredMobileTxBytes"),
                    recoveredQuality = c.str("recoveredQuality", ""),
                    recoveredConfidence = c.dblOrNull("recoveredConfidence") ?: 0.0,
                    recoveredSourceTier = c.str("recoveredSourceTier", ""),
                    recoveredUpdatedAtMs = c.lng("recoveredUpdatedAtMs")
                )
            } else emptyList()
            val hourlyApp = unifiedHourlyApp.filter { it.hasMeasuredData }

            val unifiedHourlyDev = if (has("hourly_device_aggregates")) queryList(sdb, "SELECT * FROM hourly_device_aggregates") { c ->
                HourlyDeviceAggregateEntity(
                    hourStartEpoch = c.lng("hourStartEpoch"),
                    localDate = c.str("localDate"),
                    year = c.integer("year"),
                    month = c.integer("month"),
                    dayOfMonth = c.integer("dayOfMonth"),
                    hourOfDay = c.integer("hourOfDay"),
                    screenOnMs = c.lng("screenOnMs"),
                    screenOffMs = c.lng("screenOffMs"),
                    wholeDeviceDischargeMah = c.dblOrNull("wholeDeviceDischargeMah"),
                    screenOnDischargeMah = c.dblOrNull("screenOnDischargeMah"),
                    screenOffDischargeMah = c.dblOrNull("screenOffDischargeMah"),
                    appAttributedMah = c.dblOrNull("appAttributedMah"),
                    unallocatedMah = c.dblOrNull("unallocatedMah"),
                    reconciliationAdjustmentMah = c.dblOrNull("reconciliationAdjustmentMah"),
                    totalEnergyJ = c.dblOrNull("totalEnergyJ"),
                    screenOffEnergyJ = c.dblOrNull("screenOffEnergyJ"),
                    wifiRxBytes = c.lngOrNull("wifiRxBytes"),
                    wifiTxBytes = c.lngOrNull("wifiTxBytes"),
                    mobileRxBytes = c.lngOrNull("mobileRxBytes"),
                    mobileTxBytes = c.lngOrNull("mobileTxBytes"),
                    quality = c.str("quality", MeasurementQuality.MEASURED),
                    isSealed = c.bool("isSealed"),
                    osScreenOnMs = c.lng("osScreenOnMs"),
                    confidence = c.dblOrNull("confidence") ?: 1.0,
                    updatedAtMs = c.lng("updatedAtMs"),
                    recoveredScreenOnMs = c.lng("recoveredScreenOnMs"),
                    recoveredScreenOffMs = c.lng("recoveredScreenOffMs"),
                    recoveredWholeDeviceDischargeMah = c.dblOrNull("recoveredWholeDeviceDischargeMah"),
                    recoveredScreenOnDischargeMah = c.dblOrNull("recoveredScreenOnDischargeMah"),
                    recoveredScreenOffDischargeMah = c.dblOrNull("recoveredScreenOffDischargeMah"),
                    recoveredAppAttributedMah = c.dblOrNull("recoveredAppAttributedMah"),
                    recoveredUnallocatedMah = c.dblOrNull("recoveredUnallocatedMah"),
                    recoveredReconciliationAdjustmentMah = c.dblOrNull("recoveredReconciliationAdjustmentMah"),
                    recoveredTotalEnergyJ = c.dblOrNull("recoveredTotalEnergyJ"),
                    recoveredScreenOffEnergyJ = c.dblOrNull("recoveredScreenOffEnergyJ"),
                    recoveredWifiRxBytes = c.lngOrNull("recoveredWifiRxBytes"),
                    recoveredWifiTxBytes = c.lngOrNull("recoveredWifiTxBytes"),
                    recoveredMobileRxBytes = c.lngOrNull("recoveredMobileRxBytes"),
                    recoveredMobileTxBytes = c.lngOrNull("recoveredMobileTxBytes"),
                    recoveredQuality = c.str("recoveredQuality", ""),
                    recoveredConfidence = c.dblOrNull("recoveredConfidence") ?: 0.0,
                    recoveredUpdatedAtMs = c.lng("recoveredUpdatedAtMs")
                )
            } else emptyList()
            val hourlyDev = unifiedHourlyDev.filter { it.hasMeasuredData }

            val daily = if (has("daily_aggregates")) queryList(sdb, "SELECT * FROM daily_aggregates") { c ->
                DailyAggregateEntity(
                    localDate = c.str("localDate"),
                    year = c.integer("year"),
                    month = c.integer("month"),
                    dayOfMonth = c.integer("dayOfMonth"),
                    screenOnMs = c.lng("screenOnMs"),
                    screenOffMs = c.lng("screenOffMs"),
                    combinedAppForegroundMs = c.lng("combinedAppForegroundMs"),
                    appsUsedCount = c.integer("appsUsedCount"),
                    totalSessions = c.integer("totalSessions"),
                    wholeDeviceDischargeMah = c.dblOrNull("wholeDeviceDischargeMah"),
                    appAttributedMah = c.dblOrNull("appAttributedMah"),
                    screenOffDischargeMah = c.dblOrNull("screenOffDischargeMah"),
                    unallocatedMah = c.dblOrNull("unallocatedMah"),
                    totalEnergyJ = c.dblOrNull("totalEnergyJ"),
                    chargingSessionsCount = c.integer("chargingSessionsCount"),
                    wifiRxBytes = c.lngOrNull("wifiRxBytes"),
                    wifiTxBytes = c.lngOrNull("wifiTxBytes"),
                    mobileRxBytes = c.lngOrNull("mobileRxBytes"),
                    mobileTxBytes = c.lngOrNull("mobileTxBytes"),
                    usbConnectionsCount = c.integer("usbConnectionsCount")
                )
            } else emptyList()

            val batSessions = if (has("battery_sessions")) queryList(sdb, "SELECT * FROM battery_sessions") { c ->
                BatterySessionEntity(
                    id = c.lng("id"),
                    sessionType = c.str("sessionType"),
                    startTime = c.lng("startTime"),
                    endTime = c.lngOrNull("endTime"),
                    localDate = c.str("localDate"),
                    initialPct = c.integer("initialPct"),
                    finalPct = c.integer("finalPct"),
                    initialChargeMah = c.dblOrNull("initialChargeMah"),
                    finalChargeMah = c.dblOrNull("finalChargeMah"),
                    deltaMah = c.dblOrNull("deltaMah"),
                    durationMs = c.lng("durationMs"),
                    activeDurationMs = c.lng("activeDurationMs"),
                    screenOnMs = c.lng("screenOnMs"),
                    screenOffMs = c.lng("screenOffMs"),
                    screenOnMah = c.dblOrNull("screenOnMah"),
                    screenOffMah = c.dblOrNull("screenOffMah"),
                    screenOnEnergyJ = c.dblOrNull("screenOnEnergyJ"),
                    screenOffEnergyJ = c.dblOrNull("screenOffEnergyJ"),
                    powerSource = c.str("powerSource"),
                    avgCurrentMa = c.dblOrNull("avgCurrentMa"),
                    avgPowerW = c.dblOrNull("avgPowerW"),
                    minPowerW = c.dblOrNull("minPowerW"),
                    maxPowerW = c.dblOrNull("maxPowerW"),
                    screenOnMinPowerW = c.dblOrNull("screenOnMinPowerW"),
                    screenOnAvgPowerW = c.dblOrNull("screenOnAvgPowerW"),
                    screenOnMaxPowerW = c.dblOrNull("screenOnMaxPowerW"),
                    screenOffMinPowerW = c.dblOrNull("screenOffMinPowerW"),
                    screenOffAvgPowerW = c.dblOrNull("screenOffAvgPowerW"),
                    screenOffMaxPowerW = c.dblOrNull("screenOffMaxPowerW"),
                    plateauExcludedMs = c.lng("plateauExcludedMs"),
                    plateauUncertain = c.bool("plateauUncertain"),
                    totalEnergyJ = c.dblOrNull("totalEnergyJ"),
                    avgTempC = c.dblOrNull("avgTempC"),
                    sampleCount = c.integer("sampleCount"),
                    gapCount = c.integer("gapCount"),
                    totalGapMs = c.lng("totalGapMs"),
                    capacityEligible = c.bool("capacityEligible"),
                    estimatedCapacityMah = c.dblOrNull("estimatedCapacityMah"),
                    eligibilityReason = c.str("eligibilityReason"),
                    compressedProfileJson = c.str("compressedProfileJson"),
                    isFinalized = c.bool("isFinalized"),
                    boundaryScreenOffMah = c.dblOrNull("boundaryScreenOffMah"),
                    boundaryScreenOffEnergyJ = c.dblOrNull("boundaryScreenOffEnergyJ"),
                    screenOffMahUnavailable = c.bool("screenOffMahUnavailable"),
                    screenOffIntervalCount = c.integer("screenOffIntervalCount")
                )
            } else emptyList()

            val health = if (has("battery_health_records")) queryList(sdb, "SELECT * FROM battery_health_records") { c ->
                BatteryHealthRecordEntity(
                    id = c.lng("id"),
                    sessionId = c.lng("sessionId"),
                    sessionType = c.str("sessionType"),
                    timestamp = c.lng("timestamp"),
                    deltaMah = c.dblOrNull("deltaMah") ?: 0.0,
                    deltaPct = c.integer("deltaPct"),
                    estimatedCapacityMah = c.dblOrNull("estimatedCapacityMah") ?: 0.0,
                    quality = c.str("quality", MeasurementQuality.MEASURED),
                    isOutlier = c.bool("isOutlier")
                )
            } else emptyList()

            val usbDevices = if (has("usb_devices")) queryList(sdb, "SELECT * FROM usb_devices") { c ->
                UsbDeviceEntity(
                    deviceKey = c.str("deviceKey"),
                    displayName = c.str("displayName"),
                    vendorId = c.integer("vendorId"),
                    productId = c.integer("productId"),
                    serialFingerprint = c.strOrNull("serialFingerprint"),
                    usbPath = c.str("usbPath"),
                    identityCertainty = c.str("identityCertainty"),
                    category = c.str("category"),
                    firstSeenAt = c.lng("firstSeenAt"),
                    lastSeenAt = c.lng("lastSeenAt"),
                    totalInsertions = c.integer("totalInsertions")
                )
            } else emptyList()

            val usbEvents = if (has("usb_connection_events")) queryList(sdb, "SELECT * FROM usb_connection_events") { c ->
                UsbConnectionEventEntity(
                    id = c.lng("id"),
                    deviceKey = c.str("deviceKey"),
                    attachedAt = c.lng("attachedAt"),
                    detachedAt = c.lngOrNull("detachedAt"),
                    localDate = c.str("localDate"),
                    durationMs = c.lng("durationMs"),
                    isEstimatedDisconnect = c.bool("isEstimatedDisconnect"),
                    notes = c.str("notes")
                )
            } else emptyList()

            val powerEvents = if (has("external_power_events")) queryList(sdb, "SELECT * FROM external_power_events") { c ->
                ExternalPowerEventEntity(
                    id = c.lng("id"),
                    powerSource = c.str("powerSource"),
                    startTime = c.lng("startTime"),
                    endTime = c.lngOrNull("endTime"),
                    localDate = c.str("localDate"),
                    initialPct = c.integer("initialPct"),
                    finalPct = c.integer("finalPct"),
                    durationMs = c.lng("durationMs"),
                    avgPowerW = c.dblOrNull("avgPowerW"),
                    energyJ = c.dblOrNull("energyJ")
                )
            } else emptyList()

            val monEvents = if (has("monitoring_events")) queryList(sdb, "SELECT * FROM monitoring_events") { c ->
                MonitoringEventEntity(
                    id = c.lng("id"),
                    timestamp = c.lng("timestamp"),
                    category = c.str("category"),
                    status = c.str("status"),
                    message = c.str("message")
                )
            } else emptyList()

            val trueBatteryApps = if (has("true_battery_hourly_app")) queryList(sdb, "SELECT * FROM true_battery_hourly_app") { c ->
                TrueBatteryHourlyAppEntity(
                    id = c.lng("id"),
                    packageName = c.str("packageName"),
                    uid = c.integer("uid"),
                    hourStartEpoch = c.lng("hourStartEpoch"),
                    hourEndEpoch = c.lng("hourEndEpoch"),
                    localDate = c.str("localDate"),
                    year = c.integer("year"),
                    month = c.integer("month"),
                    dayOfMonth = c.integer("dayOfMonth"),
                    hourOfDay = c.integer("hourOfDay"),
                    totalMah = c.dblOrNull("totalMah") ?: 0.0,
                    foregroundMah = c.dblOrNull("foregroundMah") ?: 0.0,
                    backgroundMah = c.dblOrNull("backgroundMah") ?: 0.0,
                    totalEnergyJ = c.dblOrNull("totalEnergyJ") ?: 0.0,
                    foregroundEnergyJ = c.dblOrNull("foregroundEnergyJ") ?: 0.0,
                    backgroundEnergyJ = c.dblOrNull("backgroundEnergyJ") ?: 0.0,
                    foregroundMs = c.lng("foregroundMs"),
                    backgroundActiveMs = c.lng("backgroundActiveMs"),
                    cpuMah = c.dblOrNull("cpuMah"),
                    gpuMah = c.dblOrNull("gpuMah"),
                    networkMah = c.dblOrNull("networkMah"),
                    wakelockMah = c.dblOrNull("wakelockMah"),
                    otherResourceMah = c.dblOrNull("otherResourceMah"),
                    cpuTimeMs = c.lngOrNull("cpuTimeMs"),
                    wakelockMs = c.lngOrNull("wakelockMs"),
                    wifiBytes = c.lngOrNull("wifiBytes"),
                    mobileBytes = c.lngOrNull("mobileBytes"),
                    measurementClassification = c.str("measurementClassification", MeasurementQuality.ESTIMATED),
                    sourceTier = c.str("sourceTier", TrueBatterySourceTiers.RESOURCE_MODEL),
                    coverageRatio = c.dblOrNull("coverageRatio") ?: 1.0
                )
            } else emptyList()

            val trueBatteryDevices = if (has("true_battery_hourly_device")) queryList(sdb, "SELECT * FROM true_battery_hourly_device") { c ->
                TrueBatteryHourlyDeviceEntity(
                    hourStartEpoch = c.lng("hourStartEpoch"),
                    hourEndEpoch = c.lng("hourEndEpoch"),
                    localDate = c.str("localDate"),
                    year = c.integer("year"),
                    month = c.integer("month"),
                    dayOfMonth = c.integer("dayOfMonth"),
                    hourOfDay = c.integer("hourOfDay"),
                    wholeDeviceDischargeMah = c.dblOrNull("wholeDeviceDischargeMah"),
                    displayExcludedMah = c.dblOrNull("displayExcludedMah"),
                    systemServicesMah = c.dblOrNull("systemServicesMah"),
                    appAttributableMah = c.dblOrNull("appAttributableMah") ?: 0.0,
                    unattributableMah = c.dblOrNull("unattributableMah"),
                    avgVoltageMv = c.intOrNull("avgVoltageMv"),
                    measurementClassification = c.str("measurementClassification", MeasurementQuality.ESTIMATED),
                    coverageRatio = c.dblOrNull("coverageRatio") ?: 1.0
                )
            } else emptyList()

            val monitoringSessions = if (has("monitoring_sessions")) queryList(sdb, "SELECT * FROM monitoring_sessions") { c ->
                MonitoringSessionEntity(
                    sessionId = c.str("sessionId"),
                    startTimeMs = c.lng("startTimeMs"),
                    endTimeMs = c.lngOrNull("endTimeMs"),
                    status = c.str("status"),
                    monitoringMode = c.str("monitoringMode"),
                    graceStartedAtMs = c.lngOrNull("graceStartedAtMs"),
                    graceDeadlineMs = c.lngOrNull("graceDeadlineMs"),
                    graceReason = c.strOrNull("graceReason"),
                    lastVerifiedSampleAtMs = c.lng("lastVerifiedSampleAtMs"),
                    lastActiveTransport = c.str("lastActiveTransport"),
                    transportTransitionsJson = c.str("transportTransitionsJson", "[]"),
                    discontinuityCount = c.integer("discontinuityCount"),
                    createdAtMs = c.lng("createdAtMs"),
                    updatedAtMs = c.lng("updatedAtMs")
                )
            } else emptyList()

            val monitoringSamples = if (has("monitoring_samples")) queryList(sdb, "SELECT * FROM monitoring_samples") { c ->
                MonitoringSampleEntity(
                    id = c.lng("id"),
                    sessionId = c.str("sessionId"),
                    timestampMs = c.lng("timestampMs"),
                    intervalStartMs = c.lng("intervalStartMs"),
                    intervalEndMs = c.lng("intervalEndMs"),
                    actualDurationMs = c.lng("actualDurationMs"),
                    configuredIntervalSec = c.integer("configuredIntervalSec"),
                    downloadedBytes = c.lng("downloadedBytes"),
                    uploadedBytes = c.lng("uploadedBytes"),
                    wifiRxBytes = c.lngOrNull("wifiRxBytes"),
                    wifiTxBytes = c.lngOrNull("wifiTxBytes"),
                    mobileRxBytes = c.lngOrNull("mobileRxBytes"),
                    mobileTxBytes = c.lngOrNull("mobileTxBytes"),
                    transportType = c.str("transportType"),
                    integrityStatus = c.str("integrityStatus"),
                    networkKey = c.str("networkKey"),
                    wifiSsid = c.strOrNull("wifiSsid"),
                    isPostRecovery = c.bool("isPostRecovery"),
                    isInitialBucket = c.bool("isInitialBucket"),
                    bucketLabel = c.strOrNull("bucketLabel")
                )
            } else emptyList()

            val monitoringSessionApps = if (has("monitoring_session_app_usage")) queryList(sdb, "SELECT * FROM monitoring_session_app_usage") { c ->
                MonitoringSessionAppUsageEntity(
                    sessionId = c.str("sessionId"),
                    uid = c.integer("uid"),
                    packageName = c.str("packageName"),
                    appName = c.str("appName"),
                    isSystemApp = c.bool("isSystemApp"),
                    wifiRxBytes = c.lng("wifiRxBytes"),
                    wifiTxBytes = c.lng("wifiTxBytes"),
                    mobileRxBytes = c.lng("mobileRxBytes"),
                    mobileTxBytes = c.lng("mobileTxBytes"),
                    updatedAtMs = c.lng("updatedAtMs")
                )
            } else emptyList()

            val monitoringIntervalApps = if (has("monitoring_interval_app_usage")) queryList(sdb, "SELECT * FROM monitoring_interval_app_usage") { c ->
                MonitoringIntervalAppUsageEntity(
                    id = c.lng("id"),
                    sessionId = c.str("sessionId"),
                    intervalStartMs = c.lng("intervalStartMs"),
                    intervalEndMs = c.lng("intervalEndMs"),
                    uid = c.integer("uid"),
                    packageName = c.str("packageName"),
                    appName = c.str("appName"),
                    isSystemApp = c.bool("isSystemApp"),
                    wifiRxBytes = c.lng("wifiRxBytes"),
                    wifiTxBytes = c.lng("wifiTxBytes"),
                    mobileRxBytes = c.lng("mobileRxBytes"),
                    mobileTxBytes = c.lng("mobileTxBytes")
                )
            } else emptyList()

            val measuredCoverage = if (has("measured_coverage_hours")) queryList(sdb, "SELECT * FROM measured_coverage_hours") { c ->
                MeasuredCoverageHourEntity(
                    hourStartEpoch = c.lng("hourStartEpoch"),
                    localDate = c.str("localDate"),
                    measuredAppMs = c.lng("measuredAppMs"),
                    measuredScreenOnMs = c.lng("measuredScreenOnMs"),
                    measuredAppIntervalsCompact = c.str("measuredAppIntervalsCompact"),
                    measuredScreenIntervalsCompact = c.str("measuredScreenIntervalsCompact"),
                    hasMeasuredDeviceCoverage = c.bool("hasMeasuredDeviceCoverage"),
                    hasMeasuredAppCoverage = c.bool("hasMeasuredAppCoverage"),
                    updatedAtMs = c.lng("updatedAtMs"),
                    durationOnly = c.bool("durationOnly")
                )
            } else emptyList()

            val recoveredCoverage = if (has("recovered_coverage_hours")) queryList(sdb, "SELECT * FROM recovered_coverage_hours") { c ->
                RecoveredCoverageHourEntity(
                    hourStartEpoch = c.lng("hourStartEpoch"),
                    localDate = c.str("localDate"),
                    recoveredScreenIntervalsCompact = c.str("recoveredScreenIntervalsCompact"),
                    recoveredScreenOffIntervalsCompact = c.str("recoveredScreenOffIntervalsCompact"),
                    updatedAtMs = c.lng("updatedAtMs")
                )
            } else emptyList()

            val recoveredAppCoverage = if (has("recovered_app_coverage_hours")) queryList(sdb, "SELECT * FROM recovered_app_coverage_hours") { c ->
                RecoveredAppCoverageHourEntity(
                    packageName = c.str("packageName"),
                    hourStartEpoch = c.lng("hourStartEpoch"),
                    localDate = c.str("localDate"),
                    recoveredIntervalsCompact = c.str("recoveredIntervalsCompact"),
                    updatedAtMs = c.lng("updatedAtMs")
                )
            } else emptyList()

            val recoveredApps = if (has("recovered_hourly_app_screen")) queryList(sdb, "SELECT * FROM recovered_hourly_app_screen") { c ->
                val legacySource = c.strOrNull("source")
                val qual = c.str("measurementQuality", legacySource ?: MeasurementQuality.RECOVERED)
                RecoveredHourlyAppScreenEntity(
                    id = c.lng("id"),
                    packageName = c.str("packageName"),
                    hourStartEpoch = c.lng("hourStartEpoch"),
                    localDate = c.str("localDate"),
                    year = c.integer("year"),
                    month = c.integer("month"),
                    dayOfMonth = c.integer("dayOfMonth"),
                    hourOfDay = c.integer("hourOfDay"),
                    totalForegroundMs = c.lng("totalForegroundMs"),
                    onBatteryForegroundMs = c.lng("onBatteryForegroundMs"),
                    chargingForegroundMs = c.lng("chargingForegroundMs"),
                    sessionCount = c.integer("sessionCount"),
                    launchCount = c.integer("launchCount"),
                    attributedMah = c.dblOrNull("attributedMah"),
                    attributedEnergyJ = c.dblOrNull("attributedEnergyJ"),
                    wifiRxBytes = c.lngOrNull("wifiRxBytes"),
                    wifiTxBytes = c.lngOrNull("wifiTxBytes"),
                    mobileRxBytes = c.lngOrNull("mobileRxBytes"),
                    mobileTxBytes = c.lngOrNull("mobileTxBytes"),
                    measurementQuality = qual,
                    isSealed = c.bool("isSealed"),
                    confidence = c.dblOrNull("confidence") ?: 0.0,
                    sourceTier = c.str("sourceTier", EstimationSourceTiers.RECOVERY_MODEL),
                    updatedAtMs = c.lng("updatedAtMs")
                )
            } else emptyList()

            val recoveredDevs = if (has("recovered_hourly_device_screen")) queryList(sdb, "SELECT * FROM recovered_hourly_device_screen") { c ->
                val legacySource = c.strOrNull("source")
                val qual = c.str("quality", legacySource ?: MeasurementQuality.RECOVERED)
                RecoveredHourlyDeviceScreenEntity(
                    hourStartEpoch = c.lng("hourStartEpoch"),
                    localDate = c.str("localDate"),
                    year = c.integer("year"),
                    month = c.integer("month"),
                    dayOfMonth = c.integer("dayOfMonth"),
                    hourOfDay = c.integer("hourOfDay"),
                    screenOnMs = c.lng("screenOnMs"),
                    screenOffMs = c.lng("screenOffMs"),
                    wholeDeviceDischargeMah = c.dblOrNull("wholeDeviceDischargeMah"),
                    screenOnDischargeMah = c.dblOrNull("screenOnDischargeMah"),
                    screenOffDischargeMah = c.dblOrNull("screenOffDischargeMah"),
                    appAttributedMah = c.dblOrNull("appAttributedMah"),
                    unallocatedMah = c.dblOrNull("unallocatedMah"),
                    reconciliationAdjustmentMah = c.dblOrNull("reconciliationAdjustmentMah"),
                    totalEnergyJ = c.dblOrNull("totalEnergyJ"),
                    screenOffEnergyJ = c.dblOrNull("screenOffEnergyJ"),
                    wifiRxBytes = c.lngOrNull("wifiRxBytes"),
                    wifiTxBytes = c.lngOrNull("wifiTxBytes"),
                    mobileRxBytes = c.lngOrNull("mobileRxBytes"),
                    mobileTxBytes = c.lngOrNull("mobileTxBytes"),
                    quality = qual,
                    isSealed = c.bool("isSealed"),
                    osScreenOnMs = c.lng("osScreenOnMs"),
                    confidence = c.dblOrNull("confidence") ?: 0.0,
                    updatedAtMs = c.lng("updatedAtMs")
                )
            } else emptyList()

            val recoveredDaily = if (has("recovered_daily_screen")) queryList(sdb, "SELECT * FROM recovered_daily_screen") { c ->
                RecoveredDailyScreenEntity(
                    localDate = c.str("localDate"),
                    year = c.integer("year"),
                    month = c.integer("month"),
                    dayOfMonth = c.integer("dayOfMonth"),
                    screenOnMs = c.lng("screenOnMs"),
                    screenOffMs = c.lng("screenOffMs"),
                    combinedAppForegroundMs = c.lng("combinedAppForegroundMs"),
                    appsUsedCount = c.integer("appsUsedCount"),
                    totalSessions = c.integer("totalSessions"),
                    hasConflictWithConfirmedZero = c.bool("hasConflictWithConfirmedZero"),
                    source = MeasurementQuality.RECOVERED,
                    updatedAtMs = c.lng("updatedAtMs")
                )
            } else emptyList()

            val trueBatteryCheckpoints = if (has("true_battery_uid_checkpoints")) queryList(sdb, "SELECT * FROM true_battery_uid_checkpoints") { c ->
                TrueBatteryCheckpointEntity(
                    uid = c.integer("uid"),
                    packageName = c.str("packageName"),
                    bootCount = c.lng("bootCount"),
                    resetToken = c.str("resetToken"),
                    capturedAtEpochMs = c.lng("capturedAtEpochMs"),
                    cumTotalMah = c.dblOrNull("cumTotalMah") ?: 0.0,
                    cumCpuMah = c.dblOrNull("cumCpuMah") ?: 0.0,
                    cumGpuMah = c.dblOrNull("cumGpuMah") ?: 0.0,
                    cumWifiMah = c.dblOrNull("cumWifiMah") ?: 0.0,
                    cumRadioMah = c.dblOrNull("cumRadioMah") ?: 0.0,
                    cumWakelockMah = c.dblOrNull("cumWakelockMah") ?: 0.0,
                    cumOtherMah = c.dblOrNull("cumOtherMah") ?: 0.0,
                    cumCpuTimeMs = c.lng("cumCpuTimeMs"),
                    cumWakelockMs = c.lng("cumWakelockMs"),
                    cumWifiBytes = c.lng("cumWifiBytes"),
                    cumMobileBytes = c.lng("cumMobileBytes"),
                    cumFgMs = c.lng("cumFgMs"),
                    cumBgMs = c.lng("cumBgMs"),
                    sourceTier = c.str("sourceTier", TrueBatterySourceTiers.RESOURCE_MODEL)
                )
            } else emptyList()

            val estimatedApps = if (has("estimated_hourly_app")) queryList(sdb, "SELECT * FROM estimated_hourly_app") { c ->
                EstimatedHourlyAppEntity(
                    id = c.lng("id"),
                    packageName = c.str("packageName"),
                    hourStartEpoch = c.lng("hourStartEpoch"),
                    localDate = c.str("localDate"),
                    year = c.integer("year"),
                    month = c.integer("month"),
                    dayOfMonth = c.integer("dayOfMonth"),
                    hourOfDay = c.integer("hourOfDay"),
                    totalForegroundMs = c.lng("totalForegroundMs"),
                    onBatteryForegroundMs = c.lng("onBatteryForegroundMs"),
                    chargingForegroundMs = c.lng("chargingForegroundMs"),
                    sessionCount = c.integer("sessionCount"),
                    launchCount = c.integer("launchCount"),
                    attributedMah = c.dblOrNull("attributedMah"),
                    attributedEnergyJ = c.dblOrNull("attributedEnergyJ"),
                    wifiRxBytes = c.lngOrNull("wifiRxBytes"),
                    wifiTxBytes = c.lngOrNull("wifiTxBytes"),
                    mobileRxBytes = c.lngOrNull("mobileRxBytes"),
                    mobileTxBytes = c.lngOrNull("mobileTxBytes"),
                    measurementQuality = MeasurementQuality.RECOVERY_ESTIMATED,
                    confidence = c.dblOrNull("confidence") ?: 0.25,
                    sourceTier = c.str("sourceTier", EstimationSourceTiers.GLOBAL_PRIOR),
                    modelVersion = c.integer("modelVersion", 1),
                    computedAtMs = c.lng("computedAtMs")
                )
            } else emptyList()

            val estimatedDevs = if (has("estimated_hourly_device")) queryList(sdb, "SELECT * FROM estimated_hourly_device") { c ->
                EstimatedHourlyDeviceEntity(
                    hourStartEpoch = c.lng("hourStartEpoch"),
                    localDate = c.str("localDate"),
                    year = c.integer("year"),
                    month = c.integer("month"),
                    dayOfMonth = c.integer("dayOfMonth"),
                    hourOfDay = c.integer("hourOfDay"),
                    screenOnMs = c.lng("screenOnMs"),
                    screenOffMs = c.lng("screenOffMs"),
                    wholeDeviceDischargeMah = c.dblOrNull("wholeDeviceDischargeMah"),
                    screenOnDischargeMah = c.dblOrNull("screenOnDischargeMah"),
                    screenOffDischargeMah = c.dblOrNull("screenOffDischargeMah"),
                    appAttributedMah = c.dblOrNull("appAttributedMah"),
                    unallocatedMah = c.dblOrNull("unallocatedMah"),
                    reconciliationAdjustmentMah = c.dblOrNull("reconciliationAdjustmentMah"),
                    totalEnergyJ = c.dblOrNull("totalEnergyJ"),
                    screenOffEnergyJ = c.dblOrNull("screenOffEnergyJ"),
                    wifiRxBytes = c.lngOrNull("wifiRxBytes"),
                    wifiTxBytes = c.lngOrNull("wifiTxBytes"),
                    mobileRxBytes = c.lngOrNull("mobileRxBytes"),
                    mobileTxBytes = c.lngOrNull("mobileTxBytes"),
                    quality = MeasurementQuality.RECOVERY_ESTIMATED,
                    confidence = c.dblOrNull("confidence") ?: 0.25,
                    modelVersion = c.integer("modelVersion", 1),
                    computedAtMs = c.lng("computedAtMs")
                )
            } else emptyList()

            val estimatedDaily = if (has("estimated_daily")) queryList(sdb, "SELECT * FROM estimated_daily") { c ->
                EstimatedDailyEntity(
                    localDate = c.str("localDate"),
                    year = c.integer("year"),
                    month = c.integer("month"),
                    dayOfMonth = c.integer("dayOfMonth"),
                    screenOnMs = c.lng("screenOnMs"),
                    screenOffMs = c.lng("screenOffMs"),
                    combinedAppForegroundMs = c.lng("combinedAppForegroundMs"),
                    appsUsedCount = c.integer("appsUsedCount"),
                    totalSessions = c.integer("totalSessions"),
                    wholeDeviceDischargeMah = c.dblOrNull("wholeDeviceDischargeMah"),
                    appAttributedMah = c.dblOrNull("appAttributedMah"),
                    screenOffDischargeMah = c.dblOrNull("screenOffDischargeMah"),
                    unallocatedMah = c.dblOrNull("unallocatedMah"),
                    totalEnergyJ = c.dblOrNull("totalEnergyJ"),
                    chargingSessionsCount = c.integer("chargingSessionsCount"),
                    wifiRxBytes = c.lngOrNull("wifiRxBytes"),
                    wifiTxBytes = c.lngOrNull("wifiTxBytes"),
                    mobileRxBytes = c.lngOrNull("mobileRxBytes"),
                    mobileTxBytes = c.lngOrNull("mobileTxBytes"),
                    usbConnectionsCount = c.integer("usbConnectionsCount")
                )
            } else emptyList()

            val estimatedTbApps = if (has("estimated_true_battery_hourly_app")) queryList(sdb, "SELECT * FROM estimated_true_battery_hourly_app") { c ->
                EstimatedTrueBatteryAppEntity(
                    id = c.lng("id"),
                    packageName = c.str("packageName"),
                    uid = c.integer("uid"),
                    hourStartEpoch = c.lng("hourStartEpoch"),
                    hourEndEpoch = c.lng("hourEndEpoch"),
                    localDate = c.str("localDate"),
                    year = c.integer("year"),
                    month = c.integer("month"),
                    dayOfMonth = c.integer("dayOfMonth"),
                    hourOfDay = c.integer("hourOfDay"),
                    totalMah = c.dblOrNull("totalMah") ?: 0.0,
                    foregroundMah = c.dblOrNull("foregroundMah") ?: 0.0,
                    backgroundMah = c.dblOrNull("backgroundMah") ?: 0.0,
                    totalEnergyJ = c.dblOrNull("totalEnergyJ") ?: 0.0,
                    foregroundEnergyJ = c.dblOrNull("foregroundEnergyJ") ?: 0.0,
                    backgroundEnergyJ = c.dblOrNull("backgroundEnergyJ") ?: 0.0,
                    foregroundMs = c.lng("foregroundMs"),
                    backgroundActiveMs = c.lng("backgroundActiveMs"),
                    cpuMah = c.dblOrNull("cpuMah"),
                    gpuMah = c.dblOrNull("gpuMah"),
                    networkMah = c.dblOrNull("networkMah"),
                    wakelockMah = c.dblOrNull("wakelockMah"),
                    otherResourceMah = c.dblOrNull("otherResourceMah"),
                    cpuTimeMs = c.lngOrNull("cpuTimeMs"),
                    wakelockMs = c.lngOrNull("wakelockMs"),
                    wifiBytes = c.lngOrNull("wifiBytes"),
                    mobileBytes = c.lngOrNull("mobileBytes"),
                    measurementClassification = MeasurementQuality.RECOVERY_ESTIMATED,
                    sourceTier = c.str("sourceTier", EstimationSourceTiers.RECOVERY_MODEL),
                    coverageRatio = c.dblOrNull("coverageRatio") ?: 0.25
                )
            } else emptyList()

            val estimatedTbDevs = if (has("estimated_true_battery_hourly_device")) queryList(sdb, "SELECT * FROM estimated_true_battery_hourly_device") { c ->
                EstimatedTrueBatteryDeviceEntity(
                    hourStartEpoch = c.lng("hourStartEpoch"),
                    hourEndEpoch = c.lng("hourEndEpoch"),
                    localDate = c.str("localDate"),
                    year = c.integer("year"),
                    month = c.integer("month"),
                    dayOfMonth = c.integer("dayOfMonth"),
                    hourOfDay = c.integer("hourOfDay"),
                    wholeDeviceDischargeMah = c.dblOrNull("wholeDeviceDischargeMah"),
                    displayExcludedMah = c.dblOrNull("displayExcludedMah"),
                    systemServicesMah = c.dblOrNull("systemServicesMah"),
                    appAttributableMah = c.dblOrNull("appAttributableMah") ?: 0.0,
                    unattributableMah = c.dblOrNull("unattributableMah"),
                    avgVoltageMv = c.intOrNull("avgVoltageMv"),
                    measurementClassification = MeasurementQuality.RECOVERY_ESTIMATED,
                    coverageRatio = c.dblOrNull("coverageRatio") ?: 0.25
                )
            } else emptyList()

            val unifiedRecApps = unifiedHourlyApp.filter { it.hasRecoveredData }.map { u ->
                RecoveredHourlyAppScreenEntity(
                    id = u.id,
                    packageName = u.packageName,
                    hourStartEpoch = u.hourStartEpoch,
                    localDate = u.localDate,
                    year = u.year,
                    month = u.month,
                    dayOfMonth = u.dayOfMonth,
                    hourOfDay = u.hourOfDay,
                    totalForegroundMs = u.recoveredForegroundMs,
                    onBatteryForegroundMs = u.recoveredOnBatteryForegroundMs,
                    chargingForegroundMs = u.recoveredChargingForegroundMs,
                    sessionCount = u.recoveredSessionCount,
                    launchCount = u.recoveredLaunchCount,
                    attributedMah = u.recoveredAttributedMah,
                    attributedEnergyJ = u.recoveredAttributedEnergyJ,
                    wifiRxBytes = u.recoveredWifiRxBytes,
                    wifiTxBytes = u.recoveredWifiTxBytes,
                    mobileRxBytes = u.recoveredMobileRxBytes,
                    mobileTxBytes = u.recoveredMobileTxBytes,
                    measurementQuality = u.recoveredQuality.ifEmpty { MeasurementQuality.RECOVERED },
                    isSealed = u.isSealed,
                    confidence = u.recoveredConfidence,
                    sourceTier = u.recoveredSourceTier.ifEmpty { EstimationSourceTiers.RECOVERY_MODEL },
                    updatedAtMs = u.recoveredUpdatedAtMs
                )
            }
            val unifiedRecDevs = unifiedHourlyDev.filter { it.hasRecoveredData }.map { u ->
                RecoveredHourlyDeviceScreenEntity(
                    hourStartEpoch = u.hourStartEpoch,
                    localDate = u.localDate,
                    year = u.year,
                    month = u.month,
                    dayOfMonth = u.dayOfMonth,
                    hourOfDay = u.hourOfDay,
                    screenOnMs = u.recoveredScreenOnMs,
                    screenOffMs = u.recoveredScreenOffMs,
                    wholeDeviceDischargeMah = u.recoveredWholeDeviceDischargeMah,
                    screenOnDischargeMah = u.recoveredScreenOnDischargeMah,
                    screenOffDischargeMah = u.recoveredScreenOffDischargeMah,
                    appAttributedMah = u.recoveredAppAttributedMah,
                    unallocatedMah = u.recoveredUnallocatedMah,
                    reconciliationAdjustmentMah = u.recoveredReconciliationAdjustmentMah,
                    totalEnergyJ = u.recoveredTotalEnergyJ,
                    screenOffEnergyJ = u.recoveredScreenOffEnergyJ,
                    wifiRxBytes = u.recoveredWifiRxBytes,
                    wifiTxBytes = u.recoveredWifiTxBytes,
                    mobileRxBytes = u.recoveredMobileRxBytes,
                    mobileTxBytes = u.recoveredMobileTxBytes,
                    quality = u.recoveredQuality.ifEmpty { MeasurementQuality.RECOVERED },
                    isSealed = u.isSealed,
                    osScreenOnMs = u.osScreenOnMs,
                    confidence = u.recoveredConfidence,
                    updatedAtMs = u.recoveredUpdatedAtMs
                )
            }
            val mergedRecApps = buildList {
                val seen = mutableSetOf<Pair<String, Long>>()
                for (r in unifiedRecApps) {
                    if (seen.add(r.packageName to r.hourStartEpoch)) add(r)
                }
                for (r in recoveredApps) {
                    if (seen.add(r.packageName to r.hourStartEpoch)) add(r)
                }
            }
            val mergedRecDevs = buildList {
                val seen = mutableSetOf<Long>()
                for (r in unifiedRecDevs) {
                    if (seen.add(r.hourStartEpoch)) add(r)
                }
                for (r in recoveredDevs) {
                    if (seen.add(r.hourStartEpoch)) add(r)
                }
            }

            return BackupDataset(
                appIdentities = apps,
                rawForegroundSessions = rawFg,
                rawScreenSessions = rawScr,
                rawBatterySamples = rawBatSamples,
                hourlyAppAggregates = hourlyApp,
                hourlyDeviceAggregates = hourlyDev,
                dailyAggregates = daily,
                batterySessions = batSessions,
                batteryHealthRecords = health,
                usbDevices = usbDevices,
                usbConnectionEvents = usbEvents,
                externalPowerEvents = powerEvents,
                monitoringEvents = monEvents,
                trueBatteryHourlyApps = trueBatteryApps,
                trueBatteryHourlyDevices = trueBatteryDevices,
                trueBatteryCheckpoints = trueBatteryCheckpoints,
                monitoringSessions = monitoringSessions,
                monitoringSamples = monitoringSamples,
                monitoringSessionAppUsage = monitoringSessionApps,
                monitoringIntervalAppUsage = monitoringIntervalApps,
                measuredCoverageHours = measuredCoverage,
                recoveredCoverageHours = recoveredCoverage,
                recoveredAppCoverageHours = recoveredAppCoverage,
                recoveredHourlyAppScreen = mergedRecApps,
                recoveredHourlyDeviceScreen = mergedRecDevs,
                recoveredDailyScreen = recoveredDaily,
                estimatedHourlyApps = estimatedApps,
                estimatedHourlyDevices = estimatedDevs,
                estimatedDaily = estimatedDaily,
                estimatedTrueBatteryApps = estimatedTbApps,
                estimatedTrueBatteryDevices = estimatedTbDevs
            )
        }
    }

    private fun findEarliestTimestamp(dataset: BackupDataset, backupInstallEpochMs: Long): Long {
        val candidates = mutableListOf<Long>()
        if (backupInstallEpochMs > 0L) candidates.add(backupInstallEpochMs)
        dataset.batterySessions.minOfOrNull { it.startTime }?.takeIf { it > 0L }?.let { candidates.add(it) }
        dataset.hourlyDeviceAggregates.minOfOrNull { it.hourStartEpoch }?.takeIf { it > 0L }?.let { candidates.add(it) }
        dataset.hourlyAppAggregates.minOfOrNull { it.hourStartEpoch }?.takeIf { it > 0L }?.let { candidates.add(it) }
        dataset.trueBatteryHourlyDevices.minOfOrNull { it.hourStartEpoch }?.takeIf { it > 0L }?.let { candidates.add(it) }
        dataset.trueBatteryHourlyApps.minOfOrNull { it.hourStartEpoch }?.takeIf { it > 0L }?.let { candidates.add(it) }
        dataset.rawScreenSessions.minOfOrNull { it.startTime }?.takeIf { it > 0L }?.let { candidates.add(it) }
        dataset.rawForegroundSessions.minOfOrNull { it.startTime }?.takeIf { it > 0L }?.let { candidates.add(it) }
        dataset.monitoringSessions.minOfOrNull { it.startTimeMs }?.takeIf { it > 0L }?.let { candidates.add(it) }
        dataset.dailyAggregates.minOfOrNull { TimeAndFormatUtils.parseLocalDateStartMs(it.localDate) }
            ?.takeIf { it > 0L }?.let { candidates.add(it) }
        dataset.usbConnectionEvents.minOfOrNull { it.attachedAt }?.takeIf { it > 0L }?.let { candidates.add(it) }
        return candidates.minOrNull() ?: 0L
    }

    private inline fun <T> queryList(
        db: SQLiteDatabase,
        sql: String,
        mapper: (Cursor) -> T
    ): List<T> {
        val out = mutableListOf<T>()
        db.rawQuery(sql, null).use { cursor ->
            while (cursor.moveToNext()) {
                out.add(mapper(cursor))
            }
        }
        return out
    }

    private fun Cursor.idx(name: String): Int = getColumnIndex(name)
    private fun Cursor.str(name: String, default: String = ""): String {
        val i = idx(name)
        return if (i >= 0 && !isNull(i)) getString(i) else default
    }

    private fun Cursor.strOrNull(name: String): String? {
        val i = idx(name)
        return if (i >= 0 && !isNull(i)) getString(i) else null
    }

    private fun Cursor.integer(name: String, default: Int = 0): Int {
        val i = idx(name)
        return if (i >= 0 && !isNull(i)) getInt(i) else default
    }

    private fun Cursor.intOrNull(name: String): Int? {
        val i = idx(name)
        return if (i >= 0 && !isNull(i)) getInt(i) else null
    }

    private fun Cursor.lng(name: String, default: Long = 0L): Long {
        val i = idx(name)
        return if (i >= 0 && !isNull(i)) getLong(i) else default
    }

    private fun Cursor.lngOrNull(name: String): Long? {
        val i = idx(name)
        return if (i >= 0 && !isNull(i)) getLong(i) else null
    }

    private fun Cursor.dblOrNull(name: String): Double? {
        val i = idx(name)
        return if (i >= 0 && !isNull(i)) getDouble(i) else null
    }

    private fun Cursor.bool(name: String): Boolean {
        val i = idx(name)
        return i >= 0 && !isNull(i) && getInt(i) != 0
    }

    private fun csvEsc(v: String): String {
        val clean = v.replace("\"", "\"\"")
        return "\"$clean\""
    }

    private fun checkpointWalSafely() {
        val wdb = db.openHelper.writableDatabase
        // Retry briefly if a background reader holds a transient snapshot lock.
        repeat(3) { attempt ->
            var busy = 0
            var logFrames = 0
            var checkpointedFrames = 0
            wdb.query("PRAGMA wal_checkpoint(TRUNCATE)").use { c ->
                if (c.moveToFirst()) {
                    busy = if (c.columnCount > 0) c.getInt(0) else 0
                    logFrames = if (c.columnCount > 1) c.getInt(1) else 0
                    checkpointedFrames = if (c.columnCount > 2) c.getInt(2) else 0
                }
            }
            if (busy == 0 && checkpointedFrames >= logFrames) return
            if (attempt < 2) {
                try {
                    Thread.sleep(60L)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return
                }
            }
        }
        // Final best-effort FULL checkpoint before copying
        wdb.query("PRAGMA wal_checkpoint(FULL)").use { it.moveToFirst() }
    }

    private fun resolveAppVersionName(): String = runCatching {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull().orEmpty().ifBlank { "1.0.0" }

    private fun copyFileAndSha256(src: File, dst: File): Pair<Long, String> {
        val md = MessageDigest.getInstance("SHA-256")
        var total = 0L
        val buf = ByteArray(COPY_BUFFER_BYTES)
        FileInputStream(src).use { fis ->
            FileOutputStream(dst).use { fos ->
                while (true) {
                    val read = fis.read(buf)
                    if (read <= 0) break
                    md.update(buf, 0, read)
                    fos.write(buf, 0, read)
                    total += read
                }
                fos.flush()
            }
        }
        return total to md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun readBoundedBytes(ins: InputStream, maxBytes: Long): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0L
        while (true) {
            val read = ins.read(buf)
            if (read <= 0) break
            total += read
            if (total > maxBytes) return null
            out.write(buf, 0, read)
        }
        return out.toByteArray()
    }

    private fun copyBoundedStreamAndSha256(
        ins: InputStream,
        dst: File,
        maxBytes: Long
    ): Pair<Long, String>? {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(COPY_BUFFER_BYTES)
        var total = 0L
        FileOutputStream(dst).use { fos ->
            while (true) {
                val read = ins.read(buf)
                if (read <= 0) break
                total += read
                if (total > maxBytes) return null
                md.update(buf, 0, read)
                fos.write(buf, 0, read)
            }
            fos.flush()
        }
        return total to md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun verifySqliteFileIntegrity(dbFile: File): Boolean {
        if (!dbFile.exists() || dbFile.length() < SQLITE_MAGIC.size) return false
        val header = ByteArray(SQLITE_MAGIC.size)
        val headerOk = runCatching {
            FileInputStream(dbFile).use { fis ->
                fis.read(header) == header.size && header.contentEquals(SQLITE_MAGIC)
            }
        }.getOrDefault(false)
        if (!headerOk) return false
        return runCatching {
            SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READONLY).use { sdb ->
                sdb.rawQuery("PRAGMA quick_check(1)", null).use { c ->
                    c.moveToFirst() && c.getString(0).equals("ok", ignoreCase = true)
                }
            }
        }.getOrDefault(false)
    }

    private data class ExtractedBackupArchive(
        val valid: Boolean,
        val schemaVersion: Int = 0,
        val backupFormatVersion: Int = 1,
        val createdAtEpochMs: Long = 0L,
        val appVersion: String = "",
        val dbSizeBytes: Long = 0L,
        val installEpochMs: Long = 0L,
        val settingsText: String? = null,
        val hasSettings: Boolean = false,
        val settingsCount: Int = 0,
        val settingsFormatVersion: Int = 0,
        val errorMessage: String? = null
    ) {
        fun toInvalidResult(): BackupInspectionResult = BackupInspectionResult(
            valid = false,
            schemaVersion = schemaVersion,
            backupFormatVersion = backupFormatVersion,
            createdAtEpochMs = createdAtEpochMs,
            appVersion = appVersion,
            dbSizeBytes = dbSizeBytes,
            summaryMessage = errorMessage ?: "Invalid backup archive."
        )
    }
}
