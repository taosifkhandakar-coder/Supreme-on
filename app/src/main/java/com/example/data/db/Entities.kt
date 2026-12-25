package com.example.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

object MeasurementQuality {
    const val MEASURED = "MEASURED"
    const val ESTIMATED = "ESTIMATED"
    const val RECOVERED = "RECOVERED"
    const val RECOVERY_ESTIMATED = "RECOVERY_ESTIMATED"
    const val RECOVERY_ONLY = "RECOVERY_ONLY"
    const val PARTIAL = "PARTIAL"
    const val UNAVAILABLE = "UNAVAILABLE"
}

object SessionTypes {
    const val CHARGING = "CHARGING"
    const val DISCHARGING = "DISCHARGING"
    const val SCREEN_ON = "SCREEN_ON"
    const val SCREEN_OFF = "SCREEN_OFF"
}

object PowerSources {
    const val AC = "AC"
    const val USB = "USB"
    const val WIRELESS = "WIRELESS"
    const val BATTERY = "BATTERY"
    const val OTHER = "OTHER"
}

@Entity(tableName = "app_identities")
data class AppIdentityEntity(
    @PrimaryKey val packageName: String,
    val appName: String,
    val uid: Int,
    val isSystemApp: Boolean,
    val firstSeenAt: Long,
    val lastSeenAt: Long
)

@Entity(
    tableName = "raw_foreground_sessions",
    indices = [
        Index(value = ["packageName", "startTime"]),
        Index(value = ["localDate"]),
        Index(value = ["isAggregated", "endTime"])
    ]
)
data class RawForegroundSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packageName: String,
    val startTime: Long,
    val endTime: Long,
    val localDate: String,
    val hourStartEpoch: Long,
    val onBatteryDurationMs: Long,
    val chargingDurationMs: Long,
    val attributedMah: Double?,
    val attributedEnergyJ: Double?,
    val sampleCount: Int,
    val measurementQuality: String = MeasurementQuality.MEASURED,
    val isAggregated: Boolean = false
)

@Entity(
    tableName = "raw_screen_sessions",
    indices = [
        Index(value = ["localDate"]),
        Index(value = ["type", "startTime"]),
        Index(value = ["isAggregated", "endTime"])
    ]
)
data class RawScreenSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: String, // SCREEN_ON or SCREEN_OFF
    val startTime: Long,
    val endTime: Long,
    val localDate: String,
    val startChargeUah: Long?,
    val endChargeUah: Long?,
    val startLevelPct: Int?,
    val endLevelPct: Int?,
    val hadChargingInterruption: Boolean = false,
    val deviceDischargeMah: Double?,
    val deviceEnergyJ: Double?,
    val quality: String = MeasurementQuality.MEASURED,
    val isAggregated: Boolean = false
)

@Entity(
    tableName = "raw_battery_samples",
    indices = [
        Index(value = ["sessionId", "timestamp"]),
        Index(value = ["timestamp"])
    ]
)
data class RawBatterySampleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val timestamp: Long,
    val levelPct: Int,
    val chargeCounterUah: Long?,
    val currentMicroAmps: Long?,
    val voltageMv: Int?,
    val powerWatts: Double?,
    val tempTenthsC: Int?,
    val isCharging: Boolean,
    val powerSource: String,
    val isScreenOn: Boolean,
    val foregroundPackage: String?,
    val gapBeforeMs: Long = 0L
)

@Entity(
    tableName = "hourly_app_aggregates",
    indices = [
        Index(value = ["packageName", "hourStartEpoch"], unique = true),
        Index(value = ["localDate"]),
        Index(value = ["year", "month", "dayOfMonth"]),
        Index(value = ["hourStartEpoch"])
    ]
)
data class HourlyAppAggregateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packageName: String,
    val hourStartEpoch: Long,
    val localDate: String,
    val year: Int,
    val month: Int,
    val dayOfMonth: Int,
    val hourOfDay: Int,
    val totalForegroundMs: Long,
    val onBatteryForegroundMs: Long,
    val chargingForegroundMs: Long,
    val sessionCount: Int,
    val launchCount: Int,
    val attributedMah: Double?,
    val attributedEnergyJ: Double?,
    val wifiRxBytes: Long?,
    val wifiTxBytes: Long?,
    val mobileRxBytes: Long?,
    val mobileTxBytes: Long?,
    val measurementQuality: String = MeasurementQuality.ESTIMATED,
    val isSealed: Boolean = false,
    val confidence: Double = 1.0,
    val sourceTier: String = MeasurementQuality.MEASURED,
    val updatedAtMs: Long = 0L,
    // Unified Recovered (H) columns — stored in the same row, strictly isolated from Measured (M)
    val recoveredForegroundMs: Long = 0L,
    val recoveredOnBatteryForegroundMs: Long = 0L,
    val recoveredChargingForegroundMs: Long = 0L,
    val recoveredSessionCount: Int = 0,
    val recoveredLaunchCount: Int = 0,
    val recoveredAttributedMah: Double? = null,
    val recoveredAttributedEnergyJ: Double? = null,
    val recoveredWifiRxBytes: Long? = null,
    val recoveredWifiTxBytes: Long? = null,
    val recoveredMobileRxBytes: Long? = null,
    val recoveredMobileTxBytes: Long? = null,
    val recoveredQuality: String = "",
    val recoveredConfidence: Double = 0.0,
    val recoveredSourceTier: String = "",
    val recoveredUpdatedAtMs: Long = 0L
) {
    val hasMeasuredData: Boolean
        get() = measurementQuality != MeasurementQuality.RECOVERY_ONLY &&
            sourceTier != MeasurementQuality.RECOVERY_ONLY

    val hasRecoveredData: Boolean
        get() = recoveredQuality.isNotEmpty() ||
            recoveredForegroundMs > 0L ||
            recoveredSessionCount > 0 ||
            recoveredAttributedMah != null ||
            recoveredAttributedEnergyJ != null ||
            recoveredWifiRxBytes != null ||
            recoveredWifiTxBytes != null ||
            recoveredMobileRxBytes != null ||
            recoveredMobileTxBytes != null

    val fullForegroundMs: Long get() = totalForegroundMs + recoveredForegroundMs
    val fullOnBatteryForegroundMs: Long get() = onBatteryForegroundMs + recoveredOnBatteryForegroundMs
    val fullChargingForegroundMs: Long get() = chargingForegroundMs + recoveredChargingForegroundMs
    val fullSessionCount: Int get() = sessionCount + recoveredSessionCount
    val fullLaunchCount: Int get() = launchCount + recoveredLaunchCount
    val fullAttributedMah: Double?
        get() = when {
            attributedMah == null && recoveredAttributedMah == null -> null
            else -> (attributedMah ?: 0.0) + (recoveredAttributedMah ?: 0.0)
        }
    val fullAttributedEnergyJ: Double?
        get() = when {
            attributedEnergyJ == null && recoveredAttributedEnergyJ == null -> null
            else -> (attributedEnergyJ ?: 0.0) + (recoveredAttributedEnergyJ ?: 0.0)
        }
    val fullWifiRxBytes: Long? get() = wifiRxBytes ?: recoveredWifiRxBytes
    val fullWifiTxBytes: Long? get() = wifiTxBytes ?: recoveredWifiTxBytes
    val fullMobileRxBytes: Long? get() = mobileRxBytes ?: recoveredMobileRxBytes
    val fullMobileTxBytes: Long? get() = mobileTxBytes ?: recoveredMobileTxBytes
}

@Entity(
    tableName = "hourly_device_aggregates",
    indices = [
        Index(value = ["localDate"]),
        Index(value = ["year", "month", "dayOfMonth"]),
        Index(value = ["hourOfDay"])
    ]
)
data class HourlyDeviceAggregateEntity(
    @PrimaryKey val hourStartEpoch: Long,
    val localDate: String,
    val year: Int,
    val month: Int,
    val dayOfMonth: Int,
    val hourOfDay: Int,
    val screenOnMs: Long,
    val screenOffMs: Long,
    val wholeDeviceDischargeMah: Double?,
    val screenOnDischargeMah: Double?,
    val screenOffDischargeMah: Double?,
    val appAttributedMah: Double?,
    val unallocatedMah: Double?,
    val reconciliationAdjustmentMah: Double?,
    val totalEnergyJ: Double?,
    val screenOffEnergyJ: Double?,
    val wifiRxBytes: Long?,
    val wifiTxBytes: Long?,
    val mobileRxBytes: Long?,
    val mobileTxBytes: Long?,
    val quality: String = MeasurementQuality.MEASURED,
    val isSealed: Boolean = false,
    val osScreenOnMs: Long = 0L,
    val confidence: Double = 1.0,
    val updatedAtMs: Long = 0L,
    // Unified Recovered (H) columns — stored in the same row, strictly isolated from Measured (M)
    val recoveredScreenOnMs: Long = 0L,
    val recoveredScreenOffMs: Long = 0L,
    val recoveredWholeDeviceDischargeMah: Double? = null,
    val recoveredScreenOnDischargeMah: Double? = null,
    val recoveredScreenOffDischargeMah: Double? = null,
    val recoveredAppAttributedMah: Double? = null,
    val recoveredUnallocatedMah: Double? = null,
    val recoveredReconciliationAdjustmentMah: Double? = null,
    val recoveredTotalEnergyJ: Double? = null,
    val recoveredScreenOffEnergyJ: Double? = null,
    val recoveredWifiRxBytes: Long? = null,
    val recoveredWifiTxBytes: Long? = null,
    val recoveredMobileRxBytes: Long? = null,
    val recoveredMobileTxBytes: Long? = null,
    val recoveredQuality: String = "",
    val recoveredConfidence: Double = 0.0,
    val recoveredUpdatedAtMs: Long = 0L
) {
    val hasMeasuredData: Boolean
        get() = quality != MeasurementQuality.RECOVERY_ONLY

    val hasRecoveredData: Boolean
        get() = recoveredQuality.isNotEmpty() ||
            recoveredScreenOnMs > 0L ||
            recoveredScreenOffMs > 0L ||
            recoveredWholeDeviceDischargeMah != null ||
            recoveredScreenOnDischargeMah != null ||
            recoveredScreenOffDischargeMah != null ||
            recoveredTotalEnergyJ != null ||
            recoveredWifiRxBytes != null ||
            recoveredWifiTxBytes != null ||
            recoveredMobileRxBytes != null ||
            recoveredMobileTxBytes != null

    val fullScreenOnMs: Long get() = screenOnMs + recoveredScreenOnMs
    val fullScreenOffMs: Long get() = screenOffMs + recoveredScreenOffMs
    val fullWholeDeviceDischargeMah: Double?
        get() = when {
            wholeDeviceDischargeMah == null && recoveredWholeDeviceDischargeMah == null -> null
            else -> (wholeDeviceDischargeMah ?: 0.0) + (recoveredWholeDeviceDischargeMah ?: 0.0)
        }
    val fullScreenOnDischargeMah: Double?
        get() = when {
            screenOnDischargeMah == null && recoveredScreenOnDischargeMah == null -> null
            else -> (screenOnDischargeMah ?: 0.0) + (recoveredScreenOnDischargeMah ?: 0.0)
        }
    val fullScreenOffDischargeMah: Double?
        get() = when {
            screenOffDischargeMah == null && recoveredScreenOffDischargeMah == null -> null
            else -> (screenOffDischargeMah ?: 0.0) + (recoveredScreenOffDischargeMah ?: 0.0)
        }
    val fullTotalEnergyJ: Double?
        get() = when {
            totalEnergyJ == null && recoveredTotalEnergyJ == null -> null
            else -> (totalEnergyJ ?: 0.0) + (recoveredTotalEnergyJ ?: 0.0)
        }
    val fullWifiRxBytes: Long? get() = wifiRxBytes ?: recoveredWifiRxBytes
    val fullWifiTxBytes: Long? get() = wifiTxBytes ?: recoveredWifiTxBytes
    val fullMobileRxBytes: Long? get() = mobileRxBytes ?: recoveredMobileRxBytes
    val fullMobileTxBytes: Long? get() = mobileTxBytes ?: recoveredMobileTxBytes
}

@Entity(
    tableName = "daily_aggregates",
    indices = [
        Index(value = ["year", "month", "dayOfMonth"])
    ]
)
data class DailyAggregateEntity(
    @PrimaryKey val localDate: String, // YYYY-MM-DD
    val year: Int,
    val month: Int,
    val dayOfMonth: Int,
    val screenOnMs: Long,
    val screenOffMs: Long,
    val combinedAppForegroundMs: Long,
    val appsUsedCount: Int,
    val totalSessions: Int,
    val wholeDeviceDischargeMah: Double?,
    val appAttributedMah: Double?,
    val screenOffDischargeMah: Double?,
    val unallocatedMah: Double?,
    val totalEnergyJ: Double?,
    val chargingSessionsCount: Int,
    val wifiRxBytes: Long?,
    val wifiTxBytes: Long?,
    val mobileRxBytes: Long?,
    val mobileTxBytes: Long?,
    val usbConnectionsCount: Int
)

@Entity(
    tableName = "battery_sessions",
    indices = [
        Index(value = ["sessionType", "startTime"]),
        Index(value = ["localDate"]),
        Index(value = ["isFinalized"])
    ]
)
data class BatterySessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionType: String, // CHARGING or DISCHARGING
    val startTime: Long,
    val endTime: Long?,
    val localDate: String,
    val initialPct: Int,
    val finalPct: Int,
    val initialChargeMah: Double?,
    val finalChargeMah: Double?,
    val deltaMah: Double?,
    val durationMs: Long,
    val activeDurationMs: Long,
    val screenOnMs: Long,
    val screenOffMs: Long,
    val screenOnMah: Double?,
    val screenOffMah: Double?,
    val screenOnEnergyJ: Double?,
    val screenOffEnergyJ: Double?,
    val powerSource: String,
    val avgCurrentMa: Double?,
    val avgPowerW: Double?,
    val minPowerW: Double?,
    val maxPowerW: Double?,
    val screenOnMinPowerW: Double?,
    val screenOnAvgPowerW: Double?,
    val screenOnMaxPowerW: Double?,
    val screenOffMinPowerW: Double?,
    val screenOffAvgPowerW: Double?,
    val screenOffMaxPowerW: Double?,
    val plateauExcludedMs: Long = 0L,
    val plateauUncertain: Boolean = false,
    val totalEnergyJ: Double?,
    val avgTempC: Double?,
    val sampleCount: Int,
    val gapCount: Int = 0,
    val totalGapMs: Long = 0L,
    val capacityEligible: Boolean = false,
    val estimatedCapacityMah: Double? = null,
    val eligibilityReason: String = "",
    val compressedProfileJson: String = "",
    val isFinalized: Boolean = false,
    val boundaryScreenOffMah: Double? = null,
    val boundaryScreenOffEnergyJ: Double? = null,
    val screenOffMahUnavailable: Boolean = false,
    val screenOffIntervalCount: Int = 0
)

@Entity(
    tableName = "battery_health_records",
    indices = [
        Index(value = ["sessionType", "timestamp"]),
        Index(value = ["sessionId"], unique = true)
    ]
)
data class BatteryHealthRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val sessionType: String, // CHARGING or DISCHARGING
    val timestamp: Long,
    val deltaMah: Double,
    val deltaPct: Int,
    val estimatedCapacityMah: Double,
    val quality: String,
    val isOutlier: Boolean = false
)

@Entity(
    tableName = "usb_devices",
    indices = [Index(value = ["lastSeenAt"])]
)
data class UsbDeviceEntity(
    @PrimaryKey val deviceKey: String,
    val displayName: String,
    val vendorId: Int,
    val productId: Int,
    val serialFingerprint: String?,
    val usbPath: String,
    val identityCertainty: String, // SERIAL_VERIFIED or PATH_AND_VID_PID
    val category: String,
    val firstSeenAt: Long,
    val lastSeenAt: Long,
    val totalInsertions: Int
)

@Entity(
    tableName = "usb_connection_events",
    indices = [
        Index(value = ["deviceKey", "attachedAt"]),
        Index(value = ["localDate"]),
        Index(value = ["detachedAt"])
    ]
)
data class UsbConnectionEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val deviceKey: String,
    val attachedAt: Long,
    val detachedAt: Long?,
    val localDate: String,
    val durationMs: Long,
    val isEstimatedDisconnect: Boolean = false,
    val notes: String = ""
)

@Entity(
    tableName = "external_power_events",
    indices = [
        Index(value = ["startTime"]),
        Index(value = ["localDate"])
    ]
)
data class ExternalPowerEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val powerSource: String, // USB, AC, WIRELESS, OTHER
    val startTime: Long,
    val endTime: Long?,
    val localDate: String,
    val initialPct: Int,
    val finalPct: Int,
    val durationMs: Long,
    val avgPowerW: Double?,
    val energyJ: Double?
)

@Entity(
    tableName = "monitoring_events",
    indices = [Index(value = ["timestamp"])]
)
data class MonitoringEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val category: String, // RECOVERY, AGGREGATION, CLEANUP, BACKUP, PERMISSION, ALERT
    val status: String, // OK, WARNING, ERROR
    val message: String
)

object TrueBatterySourceTiers {
    const val SHIZUKU_CHECKIN = "SHIZUKU_CHECKIN"
    const val ADB_BATTERY_STATS = "ADB_BATTERY_STATS"
    const val RESOURCE_MODEL = "RESOURCE_MODEL"
    const val UNAVAILABLE = "UNAVAILABLE"
}

@Entity(
    tableName = "true_battery_hourly_app",
    indices = [
        Index(value = ["packageName", "hourStartEpoch"], unique = true),
        Index(value = ["localDate"]),
        Index(value = ["year", "month", "dayOfMonth"]),
        Index(value = ["hourStartEpoch"])
    ]
)
data class TrueBatteryHourlyAppEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packageName: String,
    val uid: Int,
    val hourStartEpoch: Long,
    val hourEndEpoch: Long,
    val localDate: String,
    val year: Int,
    val month: Int,
    val dayOfMonth: Int,
    val hourOfDay: Int,
    val totalMah: Double,
    val foregroundMah: Double,
    val backgroundMah: Double,
    val totalEnergyJ: Double,
    val foregroundEnergyJ: Double,
    val backgroundEnergyJ: Double,
    val foregroundMs: Long,
    val backgroundActiveMs: Long,
    val cpuMah: Double?,
    val gpuMah: Double?,
    val networkMah: Double?,
    val wakelockMah: Double?,
    val otherResourceMah: Double?,
    val cpuTimeMs: Long?,
    val wakelockMs: Long?,
    val wifiBytes: Long?,
    val mobileBytes: Long?,
    val measurementClassification: String = MeasurementQuality.ESTIMATED,
    val sourceTier: String = TrueBatterySourceTiers.RESOURCE_MODEL,
    val coverageRatio: Double = 1.0
)

@Entity(
    tableName = "true_battery_hourly_device",
    indices = [
        Index(value = ["localDate"]),
        Index(value = ["year", "month", "dayOfMonth"]),
        Index(value = ["hourOfDay"])
    ]
)
data class TrueBatteryHourlyDeviceEntity(
    @PrimaryKey val hourStartEpoch: Long,
    val hourEndEpoch: Long,
    val localDate: String,
    val year: Int,
    val month: Int,
    val dayOfMonth: Int,
    val hourOfDay: Int,
    val wholeDeviceDischargeMah: Double?,
    val displayExcludedMah: Double?,
    val systemServicesMah: Double?,
    val appAttributableMah: Double,
    val unattributableMah: Double?,
    val avgVoltageMv: Int?,
    val measurementClassification: String = MeasurementQuality.ESTIMATED,
    val coverageRatio: Double = 1.0
)

@Entity(tableName = "true_battery_uid_checkpoints")
data class TrueBatteryCheckpointEntity(
    @PrimaryKey val uid: Int,
    val packageName: String,
    val bootCount: Long,
    val resetToken: String,
    val capturedAtEpochMs: Long,
    val cumTotalMah: Double,
    val cumCpuMah: Double,
    val cumGpuMah: Double,
    val cumWifiMah: Double,
    val cumRadioMah: Double,
    val cumWakelockMah: Double,
    val cumOtherMah: Double,
    val cumCpuTimeMs: Long,
    val cumWakelockMs: Long,
    val cumWifiBytes: Long,
    val cumMobileBytes: Long,
    val cumFgMs: Long,
    val cumBgMs: Long,
    val sourceTier: String
)

@Entity(
    tableName = "monitoring_sessions",
    indices = [
        Index(value = ["status"]),
        Index(value = ["startTimeMs"]),
        Index(value = ["endTimeMs"])
    ]
)
data class MonitoringSessionEntity(
    @androidx.room.PrimaryKey val sessionId: String,
    val startTimeMs: Long,
    val endTimeMs: Long?,
    val status: String, // ACTIVE, WAITING_FOR_CONNECTION, INTERRUPTED, FINALIZED, STOPPED_BY_USER
    val monitoringMode: String, // KEEP_ON, MOBILE_ONLY
    val graceStartedAtMs: Long?,
    val graceDeadlineMs: Long?,
    val graceReason: String?,
    val lastVerifiedSampleAtMs: Long,
    val lastActiveTransport: String,
    val transportTransitionsJson: String = "[]",
    val discontinuityCount: Int = 0,
    val createdAtMs: Long,
    val updatedAtMs: Long
)

@Entity(
    tableName = "monitoring_samples",
    foreignKeys = [
        androidx.room.ForeignKey(
            entity = MonitoringSessionEntity::class,
            parentColumns = ["sessionId"],
            childColumns = ["sessionId"],
            onDelete = androidx.room.ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["sessionId", "intervalStartMs"]),
        Index(value = ["intervalEndMs"]),
        Index(value = ["timestampMs"]),
        Index(value = ["transportType"])
    ]
)
data class MonitoringSampleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: String,
    val timestampMs: Long,
    val intervalStartMs: Long,
    val intervalEndMs: Long,
    val actualDurationMs: Long,
    val configuredIntervalSec: Int,
    val downloadedBytes: Long,
    val uploadedBytes: Long,
    val wifiRxBytes: Long?,
    val wifiTxBytes: Long?,
    val mobileRxBytes: Long?,
    val mobileTxBytes: Long?,
    val transportType: String, // WIFI, MOBILE, BOTH, AMBIGUOUS, UNAVAILABLE
    val integrityStatus: String, // VALID, COUNTER_RESET, INTERFACE_CHANGE, DISCONTINUITY, AMBIGUOUS, UNAVAILABLE
    val networkKey: String,
    val wifiSsid: String?,
    val isPostRecovery: Boolean = false,
    val isInitialBucket: Boolean = false,
    val bucketLabel: String? = null
)

@Entity(
    tableName = "monitoring_session_app_usage",
    foreignKeys = [
        androidx.room.ForeignKey(
            entity = MonitoringSessionEntity::class,
            parentColumns = ["sessionId"],
            childColumns = ["sessionId"],
            onDelete = androidx.room.ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["sessionId", "uid"], unique = true),
        Index(value = ["sessionId"])
    ]
)
data class MonitoringSessionAppUsageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: String,
    val uid: Int,
    val packageName: String,
    val appName: String,
    val isSystemApp: Boolean,
    val wifiRxBytes: Long,
    val wifiTxBytes: Long,
    val mobileRxBytes: Long,
    val mobileTxBytes: Long,
    val updatedAtMs: Long
)

@Entity(
    tableName = "monitoring_interval_app_usage",
    foreignKeys = [
        androidx.room.ForeignKey(
            entity = MonitoringSessionEntity::class,
            parentColumns = ["sessionId"],
            childColumns = ["sessionId"],
            onDelete = androidx.room.ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["sessionId", "intervalStartMs", "intervalEndMs", "uid"], unique = true),
        Index(value = ["sessionId", "intervalStartMs", "intervalEndMs"]),
        Index(value = ["intervalEndMs"])
    ]
)
data class MonitoringIntervalAppUsageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: String,
    val intervalStartMs: Long,
    val intervalEndMs: Long,
    val uid: Int,
    val packageName: String,
    val appName: String,
    val isSystemApp: Boolean,
    val wifiRxBytes: Long,
    val wifiTxBytes: Long,
    val mobileRxBytes: Long,
    val mobileTxBytes: Long
)

@Entity(
    tableName = "measured_coverage_hours",
    indices = [Index(value = ["localDate"])]
)
data class MeasuredCoverageHourEntity(
    @PrimaryKey val hourStartEpoch: Long,
    val localDate: String,
    val measuredAppMs: Long = 0L,
    val measuredScreenOnMs: Long = 0L,
    val measuredAppIntervalsCompact: String = "",
    val measuredScreenIntervalsCompact: String = "",
    val hasMeasuredDeviceCoverage: Boolean = false,
    val hasMeasuredAppCoverage: Boolean = false,
    val updatedAtMs: Long = 0L,
    val durationOnly: Boolean = false
)

@Entity(
    tableName = "recovered_coverage_hours",
    indices = [Index(value = ["localDate"])]
)
data class RecoveredCoverageHourEntity(
    @PrimaryKey val hourStartEpoch: Long,
    val localDate: String,
    val recoveredScreenIntervalsCompact: String = "",
    val recoveredScreenOffIntervalsCompact: String = "",
    val updatedAtMs: Long = 0L
)

@Entity(
    tableName = "recovered_app_coverage_hours",
    primaryKeys = ["packageName", "hourStartEpoch"],
    indices = [
        Index(value = ["localDate"]),
        Index(value = ["hourStartEpoch"])
    ]
)
data class RecoveredAppCoverageHourEntity(
    val packageName: String,
    val hourStartEpoch: Long,
    val localDate: String,
    val recoveredIntervalsCompact: String = "",
    val updatedAtMs: Long = 0L
)

/**
 * Projection / DTO representing the Recovered (H) columns stored inside
 * the unified `hourly_app_aggregates` table. No separate Room table exists since schema v11.
 */
data class RecoveredHourlyAppScreenEntity(
    val id: Long = 0,
    val packageName: String,
    val hourStartEpoch: Long,
    val localDate: String,
    val year: Int,
    val month: Int,
    val dayOfMonth: Int,
    val hourOfDay: Int,
    val totalForegroundMs: Long,
    val onBatteryForegroundMs: Long = 0L,
    val chargingForegroundMs: Long = 0L,
    val sessionCount: Int,
    val launchCount: Int = 0,
    val attributedMah: Double? = null,
    val attributedEnergyJ: Double? = null,
    val wifiRxBytes: Long? = null,
    val wifiTxBytes: Long? = null,
    val mobileRxBytes: Long? = null,
    val mobileTxBytes: Long? = null,
    val measurementQuality: String = MeasurementQuality.RECOVERED,
    val isSealed: Boolean = false,
    val confidence: Double = 0.0,
    val sourceTier: String = EstimationSourceTiers.RECOVERY_MODEL,
    val updatedAtMs: Long = 0L
) {
    val source: String get() = measurementQuality
}

/**
 * Projection / DTO representing the Recovered (H) columns stored inside
 * the unified `hourly_device_aggregates` table. No separate Room table exists since schema v11.
 */
data class RecoveredHourlyDeviceScreenEntity(
    val hourStartEpoch: Long,
    val localDate: String,
    val year: Int,
    val month: Int,
    val dayOfMonth: Int,
    val hourOfDay: Int,
    val screenOnMs: Long,
    val screenOffMs: Long,
    val wholeDeviceDischargeMah: Double? = null,
    val screenOnDischargeMah: Double? = null,
    val screenOffDischargeMah: Double? = null,
    val appAttributedMah: Double? = null,
    val unallocatedMah: Double? = null,
    val reconciliationAdjustmentMah: Double? = null,
    val totalEnergyJ: Double? = null,
    val screenOffEnergyJ: Double? = null,
    val wifiRxBytes: Long? = null,
    val wifiTxBytes: Long? = null,
    val mobileRxBytes: Long? = null,
    val mobileTxBytes: Long? = null,
    val quality: String = MeasurementQuality.RECOVERED,
    val isSealed: Boolean = false,
    val osScreenOnMs: Long = 0L,
    val confidence: Double = 0.0,
    val updatedAtMs: Long = 0L
) {
    val source: String get() = quality
}

@Entity(
    tableName = "recovered_daily_screen",
    indices = [Index(value = ["year", "month", "dayOfMonth"])]
)
data class RecoveredDailyScreenEntity(
    @PrimaryKey val localDate: String,
    val year: Int,
    val month: Int,
    val dayOfMonth: Int,
    val screenOnMs: Long,
    val screenOffMs: Long,
    val combinedAppForegroundMs: Long,
    val appsUsedCount: Int,
    val totalSessions: Int,
    val hasConflictWithConfirmedZero: Boolean = false,
    val source: String = MeasurementQuality.RECOVERED,
    val updatedAtMs: Long = 0L
)

object EstimationSourceTiers {
    const val APP_PROFILE = "APP_PROFILE"
    const val CATEGORY_PRIOR = "CATEGORY_PRIOR"
    const val GLOBAL_PRIOR = "GLOBAL_PRIOR"
    const val OS_NETWORK_HISTORY = "OS_NETWORK_HISTORY"
    const val RECOVERY_MODEL = "RECOVERY_MODEL"
}

object EstimationStatuses {
    const val IDLE = "IDLE"
    const val RUNNING = "RUNNING"
    const val INSUFFICIENT_BASELINE = "INSUFFICIENT_BASELINE"
    const val ERROR = "ERROR"
}

object OperationReportTypes {
    const val BACKUP = "BACKUP"
    const val RESTORE = "RESTORE"
    const val EXPORT = "EXPORT"
    const val DELETE = "DELETE"
    const val RECOVERY = "RECOVERY"
    const val ESTIMATION = "ESTIMATION"
    const val REPAIR = "REPAIR"
}

object OperationReportStatuses {
    const val SUCCESS = "SUCCESS"
    const val WARNING = "WARNING"
    const val FAILED = "FAILED"
}

@Entity(
    tableName = "estimated_hourly_app",
    indices = [
        Index(value = ["packageName", "hourStartEpoch"], unique = true),
        Index(value = ["localDate"]),
        Index(value = ["year", "month", "dayOfMonth"]),
        Index(value = ["hourStartEpoch"])
    ]
)
data class EstimatedHourlyAppEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packageName: String,
    val hourStartEpoch: Long,
    val localDate: String,
    val year: Int,
    val month: Int,
    val dayOfMonth: Int,
    val hourOfDay: Int,
    val totalForegroundMs: Long,
    val onBatteryForegroundMs: Long,
    val chargingForegroundMs: Long,
    val sessionCount: Int,
    val launchCount: Int,
    val attributedMah: Double?,
    val attributedEnergyJ: Double?,
    val wifiRxBytes: Long?,
    val wifiTxBytes: Long?,
    val mobileRxBytes: Long?,
    val mobileTxBytes: Long?,
    val measurementQuality: String = MeasurementQuality.RECOVERY_ESTIMATED,
    val confidence: Double = 0.25,
    val sourceTier: String = EstimationSourceTiers.GLOBAL_PRIOR,
    val modelVersion: Int = 1,
    val computedAtMs: Long = 0L
)

@Entity(
    tableName = "estimated_hourly_device",
    indices = [
        Index(value = ["localDate"]),
        Index(value = ["year", "month", "dayOfMonth"]),
        Index(value = ["hourOfDay"])
    ]
)
data class EstimatedHourlyDeviceEntity(
    @PrimaryKey val hourStartEpoch: Long,
    val localDate: String,
    val year: Int,
    val month: Int,
    val dayOfMonth: Int,
    val hourOfDay: Int,
    val screenOnMs: Long,
    val screenOffMs: Long,
    val wholeDeviceDischargeMah: Double?,
    val screenOnDischargeMah: Double?,
    val screenOffDischargeMah: Double?,
    val appAttributedMah: Double?,
    val unallocatedMah: Double?,
    val reconciliationAdjustmentMah: Double?,
    val totalEnergyJ: Double?,
    val screenOffEnergyJ: Double?,
    val wifiRxBytes: Long?,
    val wifiTxBytes: Long?,
    val mobileRxBytes: Long?,
    val mobileTxBytes: Long?,
    val quality: String = MeasurementQuality.RECOVERY_ESTIMATED,
    val confidence: Double = 0.25,
    val modelVersion: Int = 1,
    val computedAtMs: Long = 0L
)

@Entity(
    tableName = "estimated_daily",
    indices = [
        Index(value = ["year", "month", "dayOfMonth"])
    ]
)
data class EstimatedDailyEntity(
    @PrimaryKey val localDate: String,
    val year: Int,
    val month: Int,
    val dayOfMonth: Int,
    val screenOnMs: Long,
    val screenOffMs: Long,
    val combinedAppForegroundMs: Long,
    val appsUsedCount: Int,
    val totalSessions: Int,
    val wholeDeviceDischargeMah: Double?,
    val appAttributedMah: Double?,
    val screenOffDischargeMah: Double?,
    val unallocatedMah: Double?,
    val totalEnergyJ: Double?,
    val chargingSessionsCount: Int,
    val wifiRxBytes: Long?,
    val wifiTxBytes: Long?,
    val mobileRxBytes: Long?,
    val mobileTxBytes: Long?,
    val usbConnectionsCount: Int
)

@Entity(
    tableName = "estimated_true_battery_hourly_app",
    indices = [
        Index(value = ["packageName", "hourStartEpoch"], unique = true),
        Index(value = ["localDate"]),
        Index(value = ["year", "month", "dayOfMonth"]),
        Index(value = ["hourStartEpoch"])
    ]
)
data class EstimatedTrueBatteryAppEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packageName: String,
    val uid: Int,
    val hourStartEpoch: Long,
    val hourEndEpoch: Long,
    val localDate: String,
    val year: Int,
    val month: Int,
    val dayOfMonth: Int,
    val hourOfDay: Int,
    val totalMah: Double,
    val foregroundMah: Double,
    val backgroundMah: Double,
    val totalEnergyJ: Double,
    val foregroundEnergyJ: Double,
    val backgroundEnergyJ: Double,
    val foregroundMs: Long,
    val backgroundActiveMs: Long,
    val cpuMah: Double?,
    val gpuMah: Double?,
    val networkMah: Double?,
    val wakelockMah: Double?,
    val otherResourceMah: Double?,
    val cpuTimeMs: Long?,
    val wakelockMs: Long?,
    val wifiBytes: Long?,
    val mobileBytes: Long?,
    val measurementClassification: String = MeasurementQuality.RECOVERY_ESTIMATED,
    val sourceTier: String = EstimationSourceTiers.RECOVERY_MODEL,
    val coverageRatio: Double = 0.25
)

@Entity(
    tableName = "estimated_true_battery_hourly_device",
    indices = [
        Index(value = ["localDate"]),
        Index(value = ["year", "month", "dayOfMonth"]),
        Index(value = ["hourOfDay"])
    ]
)
data class EstimatedTrueBatteryDeviceEntity(
    @PrimaryKey val hourStartEpoch: Long,
    val hourEndEpoch: Long,
    val localDate: String,
    val year: Int,
    val month: Int,
    val dayOfMonth: Int,
    val hourOfDay: Int,
    val wholeDeviceDischargeMah: Double?,
    val displayExcludedMah: Double?,
    val systemServicesMah: Double?,
    val appAttributableMah: Double,
    val unattributableMah: Double?,
    val avgVoltageMv: Int?,
    val measurementClassification: String = MeasurementQuality.RECOVERY_ESTIMATED,
    val coverageRatio: Double = 0.25
)

@Entity(tableName = "app_estimation_profile")
data class AppEstimationProfileEntity(
    @PrimaryKey val packageName: String,
    val baselineFgMs: Long,
    val baselineOnBatteryFgMs: Long,
    val baselineDistinctHours: Int,
    val baselineDistinctDays: Int,
    val mahPerFgHour: Double,
    val joulesPerMah: Double,
    val bgMahPerFgMah: Double,
    val cpuFrac: Double,
    val gpuFrac: Double,
    val networkFrac: Double,
    val wakelockFrac: Double,
    val otherFrac: Double,
    val cpuMsPerFgHour: Double,
    val wakelockMsPerFgHour: Double,
    val wifiRxPerFgHour: Double,
    val wifiTxPerFgHour: Double,
    val mobileRxPerFgHour: Double,
    val mobileTxPerFgHour: Double,
    val launchesPerSession: Double,
    val shareOfDeviceDischargePct: Double,
    val confidence: Double,
    val fingerprint: String,
    val modelVersion: Int,
    val updatedAtMs: Long
)

@Entity(tableName = "device_estimation_profile")
data class DeviceEstimationProfileEntity(
    @PrimaryKey val id: Int = 1,
    val screenOnMahPerHour: Double,
    val screenOffMahPerHour: Double,
    val avgVoltageMv: Double,
    val maxObservedHourlyMah: Double,
    val capacityMahUsed: Double,
    val baselineDays: Int,
    val fingerprint: String,
    val updatedAtMs: Long
)

@Entity(tableName = "estimation_state")
data class EstimationStateEntity(
    @PrimaryKey val id: Int = 1,
    val modelVersion: Int = 1,
    val lastRunAtMs: Long = 0L,
    val lastTrigger: String = "",
    val status: String = EstimationStatuses.IDLE,
    val rowsWritten: Int = 0,
    val appsProfiled: Int = 0,
    val dirtyReason: String? = null,
    val lastError: String? = null
)

@Entity(
    tableName = "operation_reports",
    indices = [
        Index(value = ["type", "createdAtMs"]),
        Index(value = ["createdAtMs"])
    ]
)
data class OperationReportEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: String,
    val createdAtMs: Long,
    val status: String,
    val durationMs: Long,
    val title: String,
    val summaryJson: String
)

data class BatterySampleWatermark(
    val sampleCount: Int,
    val maxTimestamp: Long?,
    val maxId: Long?
)

@Entity(tableName = "battery_session_checkpoints")
data class BatterySessionCheckpointEntity(
    @PrimaryKey val sessionId: Long,
    val checkpointVersion: Int = CURRENT_VERSION,
    val dirty: Boolean = false,
    val isCharging: Boolean = false,
    val lastSampleId: Long = 0L,
    val lastSampleTimestamp: Long = 0L,
    val sampleCount: Int = 0,
    val minSampleTimestamp: Long = 0L,
    val firstChargeUah: Long? = null,
    // Previous sample snapshot for exact trapezoidal integration
    val hasPrevSample: Boolean = false,
    val prevTimestamp: Long = 0L,
    val prevLevelPct: Int = 0,
    val prevChargeUah: Long? = null,
    val prevCurrentUa: Long? = null,
    val prevVoltageMv: Int? = null,
    val prevPowerW: Double? = null,
    val prevIsScreenOn: Boolean = false,
    val prevIsPlateau: Boolean = false,
    // Committed active accumulators (excludes committed plateau samples & intervals)
    val activeEnergyJ: Double = 0.0,
    val activeCoveredMs: Long = 0L,
    val screenOnEnergyJ: Double = 0.0,
    val screenOnCoveredMs: Long = 0L,
    val screenOffEnergyJ: Double = 0.0,
    val screenOffCoveredMs: Long = 0L,
    val currentMahIntegrated: Double = 0.0,
    val currentCoveredMs: Long = 0L,
    val screenOnCurrentMah: Double = 0.0,
    val screenOnCurrentMs: Long = 0L,
    val screenOffCurrentMah: Double = 0.0,
    val screenOffCurrentMs: Long = 0L,
    val overallMinW: Double? = null,
    val overallMaxW: Double? = null,
    val overallPowerSum: Double = 0.0,
    val overallPowerCount: Int = 0,
    val onMinW: Double? = null,
    val onMaxW: Double? = null,
    val onPowerSum: Double = 0.0,
    val onPowerCount: Int = 0,
    val offMinW: Double? = null,
    val offMaxW: Double? = null,
    val offPowerSum: Double = 0.0,
    val offPowerCount: Int = 0,
    val peakCurrentMa: Double? = null,
    // All-sample stats (matching BatteryMathEngine.computeSessionPowerBreakdown)
    val tempSumC: Double = 0.0,
    val tempCount: Int = 0,
    val minTempC: Double? = null,
    val maxTempC: Double? = null,
    val minVoltageV: Double? = null,
    val maxVoltageV: Double? = null,
    // Charging plateau state
    val peakPowerW: Double = 0.0,
    val evaluatedThresholdW: Double = 0.9,
    val hasHighPctCandidateSample: Boolean = false,
    val plateauExcludedMs: Long = 0L,
    val plateauUncertain: Boolean = false,
    // Compact pending low-power run summary (charging >= 75%)
    val pendingRunActive: Boolean = false,
    val pendingRunStartTs: Long = 0L,
    val pendingRunLastTs: Long = 0L,
    val pendingRunBasePct: Int = 0,
    val pendingRunStartUah: Long? = null,
    val pendingRunLastUah: Long? = null,
    val pendingRunStartPowerW: Double = 0.0,
    val pendingRunLastPowerW: Double = 0.0,
    val pendingRunCount: Int = 0,
    val pendingRunPrevWasPlateau: Boolean = false,
    val pendingRunEntryBridgeDtMs: Long = 0L,
    val pendingRunEntryBridgeEnergyJ: Double = 0.0,
    val pendingRunEntryBridgeEnergyOn: Boolean = false,
    val pendingRunEntryBridgeHasEnergy: Boolean = false,
    val pendingRunEntryBridgeMah: Double = 0.0,
    val pendingRunEntryBridgeHasMah: Boolean = false,
    val pendingRunEntryBridgeMahOn: Boolean = false,
    val pendingRunInternalPlateauMs: Long = 0L,
    val pendingRunActiveEnergyJ: Double = 0.0,
    val pendingRunActiveCoveredMs: Long = 0L,
    val pendingRunScreenOnEnergyJ: Double = 0.0,
    val pendingRunScreenOnCoveredMs: Long = 0L,
    val pendingRunScreenOffEnergyJ: Double = 0.0,
    val pendingRunScreenOffCoveredMs: Long = 0L,
    val pendingRunCurrentMahIntegrated: Double = 0.0,
    val pendingRunCurrentCoveredMs: Long = 0L,
    val pendingRunScreenOnCurrentMah: Double = 0.0,
    val pendingRunScreenOnCurrentMs: Long = 0L,
    val pendingRunScreenOffCurrentMah: Double = 0.0,
    val pendingRunScreenOffCurrentMs: Long = 0L,
    val pendingRunOverallMinW: Double? = null,
    val pendingRunOverallMaxW: Double? = null,
    val pendingRunOverallPowerSum: Double = 0.0,
    val pendingRunOverallPowerCount: Int = 0,
    val pendingRunOnMinW: Double? = null,
    val pendingRunOnMaxW: Double? = null,
    val pendingRunOnPowerSum: Double = 0.0,
    val pendingRunOnPowerCount: Int = 0,
    val pendingRunOffMinW: Double? = null,
    val pendingRunOffMaxW: Double? = null,
    val pendingRunOffPowerSum: Double = 0.0,
    val pendingRunOffPowerCount: Int = 0,
    val pendingRunPeakCurrentMa: Double? = null,
    val boundaryScreenOffMah: Double? = null,
    val boundaryScreenOffEnergyJ: Double? = null,
    val screenOffMahUnavailable: Boolean = false,
    val screenOffIntervalCount: Int = 0,
    val updatedAtMs: Long = 0L
) {
    companion object {
        const val CURRENT_VERSION = 1
    }
}
