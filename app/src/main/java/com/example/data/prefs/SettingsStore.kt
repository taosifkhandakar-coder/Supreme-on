package com.example.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.overlay.InfoDisplayStyle
import com.example.overlay.InfoWindowField
import com.example.overlay.LiveNetworkInfoField
import com.example.overlay.TimerRowField
import com.example.overlay.TimerTimeFormat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val Context.supremeSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "supreme_on_settings"
)

data class SupremeSettings(
    val installEpochMs: Long = 0L,
    val wizardCompleted: Boolean = false,
    val themeMode: String = "OLED_DARK", // OLED_DARK, DARK, LIGHT
    // Independent subsystem toggles
    val foregroundTrackingEnabled: Boolean = true,
    val screenTimeTrackingEnabled: Boolean = true,
    val batteryMonitoringEnabled: Boolean = true,
    val networkMonitoringEnabled: Boolean = true,
    val usbMonitoringEnabled: Boolean = true,
    val floatingTimerEnabled: Boolean = false,
    val floatingInfoEnabled: Boolean = false,
    val autoRecoveryEnabled: Boolean = true,
    // Refresh & Sampling
    val autoUiRefreshEnabled: Boolean = true,
    val batterySamplingIntervalSec: Int = 5, // 1, 2, 5, 10, 15, 30, 60
    val adaptiveLowPowerSampling: Boolean = true,
    // Battery Health
    val designCapacityMah: Double = 5000.0,

    // Floating Timer customization (Part A, B, C)
    val timerMode: Int = 1, // 1..4
    val timerPreviousStandardMode: Int = 1, // 1..3
    val timerDischargeMeterEnabled: Boolean = true, // Optional Mode 3
    val timerMahMeterEnabled: Boolean = false, // Optional Mode 4 availability via 3s hold
    val timerMode4Active: Boolean = false,
    val timerMode4StartEpochMs: Long = 0L,
    val timerMode4BaselineDate: String = "",
    val timerMode4BaselineSotMs: Long = 0L,
    val timerMode4BaselineAppMah: Double = 0.0,
    val timerMode4BaselineAppEnergyJ: Double = 0.0,
    val timerMode4BaselineAppDurationMs: Long = 0L,
    // Mode 1 & Mode 2 independent 4-row selectors
    val timerMode1Row1: String = TimerRowField.WHOLE_DEVICE_DISCHARGE_TODAY.key,
    val timerMode1Row2: String = TimerRowField.SCREEN_TIME_TODAY.key,
    val timerMode1Row3: String = TimerRowField.AVG_TOTAL_POWER_TODAY_SCREEN_ON.key,
    val timerMode1Row4: String = TimerRowField.EST_SCREEN_ON_REMAINING.key,
    val timerMode2Row1: String = TimerRowField.CURRENT_APP_BATTERY_TODAY.key,
    val timerMode2Row2: String = TimerRowField.CURRENT_APP_USAGE_TODAY.key,
    val timerMode2Row3: String = TimerRowField.CURRENT_APP_AVG_POWER_TODAY.key,
    val timerMode2Row4: String = TimerRowField.EST_CURRENT_APP_REMAINING.key,
    val timerTimeFormat: String = TimerTimeFormat.HYBRID.key,
    val timerDisplayStyle: String = InfoDisplayStyle.VALUE_ONLY.key,
    val timerTextColorHex: String = "#EFF6FF",
    val timerBgColorHex: String = "#0C1A26",
    val timerTextSizeSp: Float = 10f, // 5..22 sp
    val timerFontWeight: Int = 700,
    val timerBgEnabled: Boolean = true,
    val timerOpacity: Float = 1.0f, // 0.15..1.0
    val timerPosX: Int = -1, // -1 means default 12dp
    val timerPosY: Int = -1, // -1 means default 140dp
    val timerTouchThrough: Boolean = false,
    val timerCompactFormat: Boolean = true, // kept synced with timerTimeFormat == HYBRID

    // Floating Information Window customization (Part D, E)
    val infoRowsCsv: String = InfoWindowField.DEFAULT_SELECTED_KEYS.joinToString(","),
    val infoPosX: Int = 24,
    val infoPosY: Int = 240,
    val infoPosXPct: Int = 48, // legacy fallback only
    val infoPosYPct: Int = 34, // legacy fallback only
    val infoWidthDp: Int = 190, // 35..360 dp
    val infoHeightDp: Int = 120, // 35..360 dp
    val infoTextSizeSp: Float = 12f, // 5..22 sp
    val infoTextColorHex: String = "#EFF6FF",
    val infoBgColorHex: String = "#0C1A26",
    val infoOpacity: Float = 0.55f, // 0.15..1.0
    val infoBgEnabled: Boolean = true,
    val infoDisplayStyle: String = InfoDisplayStyle.ICON_VALUE_UNIT.key,
    val infoValueOnly: Boolean = false,
    val infoIconMode: Boolean = true,
    val infoAutoCornerShift: Boolean = false,
    val infoCornerIntervalMin: Int = 10, // 1..60 min
    val infoCornerShiftSec: Int = 600, // legacy synced
    val infoCurrentCorner: Int = 0, // 0=BR, 1=TR, 2=TL, 3=BL
    val infoBootId: Long = 0L,
    val infoNextCornerMoveElapsedMs: Long = 0L,
    val infoTouchThrough: Boolean = false,
    val infoNonTouchable: Boolean = false, // kept synced with infoTouchThrough

    // Network data allowance
    val monthlyDataAllowanceGb: Double = 20.0,
    val billingCycleStartDay: Int = 1,
    val mobileDataWarningPct: Int = 80,
    val dailyDataAlertMb: Int = 1024,
    // Relative mobile data warning overlay (compact side popup every N MB used in current billing cycle)
    val mobileRelativeWarningEnabled: Boolean = false,
    val mobileRelativeWarningStepMb: Int = 100, // 1..102400 MB
    val mobileRelativeWarningSide: String = "RIGHT", // LEFT or RIGHT
    val mobileRelativeWarningCycleStart: String = "",
    val mobileRelativeWarningLastAlertedBytes: Long = -1L,
    // History session minimum data threshold filter (0 = show all sessions)
    val historySessionMinThresholdBytes: Long = 0L,
    // Minimal GlassWire-inspired floating network activity indicator (icon + interval bytes + optional live metrics)
    val floatingNetActivityEnabled: Boolean = false,
    val floatingNetActivityIntervalSec: Int = 5, // 1..60s
    val floatingNetActivityStyle: String = "CURVED_DRIFT", // CURVED_DRIFT or EDGE_GLIDE
    val floatingNetActivityMetricsCsv: String = com.example.overlay.FloatingNetActivityMetric.DEFAULT_SELECTED_KEYS.joinToString(","),
    // Per-metric individual polling/floating intervals (CSV of KEY=SECONDS, fallback to floatingNetActivityIntervalSec)
    val floatingNetActivityMetricIntervalsCsv: String = "",
    // True Battery master switch & fresh-start calibration timestamp (0 = never calibrated)
    val trueBatteryEnabled: Boolean = true,
    val trueBatteryCalibrationEpochMs: Long = 0L,
    // Advanced Network Monitoring (independent Wi-Fi & Mobile Data toggles)
    val networkMonitorWifiEnabled: Boolean = false,
    val networkMonitorMobileEnabled: Boolean = false,
    val advancedNetworkMonitoringEnabled: Boolean = false, // synced = wifi || mobile for legacy callers
    val keepAdvancedMonitoringOn: Boolean = false, // synced = wifi && mobile for legacy callers
    val advancedNetworkSpeedIntervalSec: Int = 10, // 1..3600
    val advancedNetworkSpeedUnit: String = "MBPS", // "MBPS" or "MB_PER_SEC"
    val networkGroupingThresholdBps: Long = 1_000_000L, // default 1 Mbps
    val networkIntervalDisplayMode: String = "SMART_GROUPING", // SHOW_ALL, SMART_GROUPING, ACTIVE_ONLY
    val networkViewFilter: String = "COMBINED", // COMBINED, WIFI, MOBILE
    val networkListSortOrder: String = "DESCENDING", // DESCENDING, ASCENDING
    val liveNetworkRetentionDays: Int = 7, // 1..3650 (1 day to 10 years)
    // Floating Live Network Info Window (configured inside Live Network tab; touchable & draggable)
    val floatingNetInfoEnabled: Boolean = false,
    val netInfoRowsCsv: String = LiveNetworkInfoField.DEFAULT_SELECTED_KEYS.joinToString(","),
    val netInfoWidthDp: Int = 216, // 90..380 dp
    val netInfoHeightDp: Int = 148, // 48..380 dp
    val netInfoTextSizeSp: Float = 11.5f, // 7..22 sp
    val netInfoOpacity: Float = 0.84f, // 0.15..1.0
    val netInfoPosX: Int = 24,
    val netInfoPosY: Int = 300,
    val netInfoTouchThrough: Boolean = false,
    val netInfoSizePreset: String = com.example.overlay.NetInfoSizePreset.NORMAL.key,
    val netInfoExpanded: Boolean = false,
    val netInfoPinned: Boolean = false,
    val netInfoCornerMode: String = com.example.overlay.NetInfoCornerMode.FREE.key,
    // Custom Resource-Based App Ranking System (optional)
    val resourceRankingEnabled: Boolean = false,
    val rankingWeightScreenTimeA: Double = 1.0,
    val rankingWeightEnergyB: Double = 1.0,
    val rankingWeightMobileDataC: Double = 1.0,
    val rankingWeightWifiDataD: Double = 1.0,
    val rankingMultiplierE: Double = 1.0,
    val rankingActiveProfileId: String = "",
    val rankingProfilesJson: String = "",
    val rankingMinOnBatteryMinutes: Int = 10,
    // Optional Alerts
    val alertExcessiveScreenTimeMin: Int = 360,
    val alertHighAppUsageMin: Int = 120,
    val alertHighBatteryTempC: Float = 42f,
    val alertUnusualDischargeEnabled: Boolean = true,
    val alertMonitoringInterruptionEnabled: Boolean = true,
    val alertPermissionRevocationEnabled: Boolean = true,
    val alertHighDataEnabled: Boolean = false,
    val alertScreenTimeEnabled: Boolean = false,
    val alertTempEnabled: Boolean = true,
    // Metadata timestamps & screen-time provenance/recovery settings
    val lastAggregationEpochMs: Long = 0L,
    val lastBackupEpochMs: Long = 0L,
    val lastCleanupEpochMs: Long = 0L,
    val lastCleanupDeletedRows: Int = 0,
    val screenTimeDisplayMode: String = "COMPLETE", // COMPLETE (measured-only) or FULL (measured + recovered)
    val includePreInstallHistory: Boolean = true,
    val hideSystemAppsScreenTime: Boolean = true,
    val lastRecoveryEpochMs: Long = 0L,
    val lastRecoverySummary: String = "",
    val lastRecoveryEarliestEventMs: Long = 0L,
    val screenTimeRepairV6Done: Boolean = false,
    val sealedUntilEpochMs: Long = 0L,
    val sealInitialSanitizeDone: Boolean = false
) {
    fun mode1Rows(): List<TimerRowField> = listOf(
        TimerRowField.fromKey(timerMode1Row1),
        TimerRowField.fromKey(timerMode1Row2),
        TimerRowField.fromKey(timerMode1Row3),
        TimerRowField.fromKey(timerMode1Row4)
    )

    fun mode2Rows(): List<TimerRowField> = listOf(
        TimerRowField.fromKey(timerMode2Row1),
        TimerRowField.fromKey(timerMode2Row2),
        TimerRowField.fromKey(timerMode2Row3),
        TimerRowField.fromKey(timerMode2Row4)
    )

    fun resolvedTimerTimeFormat(): TimerTimeFormat =
        TimerTimeFormat.fromKey(timerTimeFormat)

    fun resolvedTimerDisplayStyle(): InfoDisplayStyle =
        InfoDisplayStyle.fromKey(timerDisplayStyle)

    fun resolvedInfoDisplayStyle(): InfoDisplayStyle =
        InfoDisplayStyle.fromKey(infoDisplayStyle)

    fun selectedInfoFields(): List<InfoWindowField> =
        InfoWindowField.parseSelectedCsv(infoRowsCsv)

    fun selectedNetInfoFields(): List<LiveNetworkInfoField> =
        LiveNetworkInfoField.parseSelectedCsv(netInfoRowsCsv)

    fun resolvedNetInfoSizePreset(): com.example.overlay.NetInfoSizePreset =
        com.example.overlay.NetInfoSizePreset.fromKey(netInfoSizePreset)

    fun resolvedNetInfoCornerMode(): com.example.overlay.NetInfoCornerMode =
        com.example.overlay.NetInfoCornerMode.fromKey(netInfoCornerMode)

    fun selectedFloatingNetActivityMetrics(): List<com.example.overlay.FloatingNetActivityMetric> =
        com.example.overlay.FloatingNetActivityMetric.parseSelectedCsv(floatingNetActivityMetricsCsv)
}

class SettingsStore(private val context: Context) {
    private val updateMutex = Mutex()
    private object Keys {
        val INSTALL_EPOCH_MS = longPreferencesKey("install_epoch_ms")
        val WIZARD_COMPLETED = booleanPreferencesKey("wizard_completed")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val FOREGROUND_TRACKING = booleanPreferencesKey("foreground_tracking")
        val SCREEN_TIME_TRACKING = booleanPreferencesKey("screen_time_tracking")
        val BATTERY_MONITORING = booleanPreferencesKey("battery_monitoring")
        val NETWORK_MONITORING = booleanPreferencesKey("network_monitoring")
        val USB_MONITORING = booleanPreferencesKey("usb_monitoring")
        val FLOATING_TIMER = booleanPreferencesKey("floating_timer")
        val FLOATING_INFO = booleanPreferencesKey("floating_info")
        val AUTO_RECOVERY = booleanPreferencesKey("auto_recovery")
        val AUTO_UI_REFRESH = booleanPreferencesKey("auto_ui_refresh")
        val BATTERY_SAMPLING_SEC = intPreferencesKey("battery_sampling_sec")
        val ADAPTIVE_SAMPLING = booleanPreferencesKey("adaptive_sampling")
        val DESIGN_CAPACITY_MAH = doublePreferencesKey("design_capacity_mah")

        // Floating Timer
        val TIMER_MODE = intPreferencesKey("timer_mode")
        val TIMER_PREV_MODE = intPreferencesKey("timer_prev_mode")
        val TIMER_DISCHARGE_METER = booleanPreferencesKey("timer_discharge_meter")
        val TIMER_MAH_METER = booleanPreferencesKey("timer_mah_meter")
        val TIMER_MODE4_ACTIVE = booleanPreferencesKey("timer_mode4_active")
        val TIMER_MODE4_START = longPreferencesKey("timer_mode4_start")
        val TIMER_MODE4_BASE_DATE = stringPreferencesKey("timer_mode4_base_date")
        val TIMER_MODE4_BASE_SOT = longPreferencesKey("timer_mode4_base_sot")
        val TIMER_MODE4_BASE_MAH = doublePreferencesKey("timer_mode4_base_mah")
        val TIMER_MODE4_BASE_ENERGY = doublePreferencesKey("timer_mode4_base_energy")
        val TIMER_MODE4_BASE_DUR = longPreferencesKey("timer_mode4_base_dur")
        val TIMER_M1_R1 = stringPreferencesKey("timer_m1_r1")
        val TIMER_M1_R2 = stringPreferencesKey("timer_m1_r2")
        val TIMER_M1_R3 = stringPreferencesKey("timer_m1_r3")
        val TIMER_M1_R4 = stringPreferencesKey("timer_m1_r4")
        val TIMER_M2_R1 = stringPreferencesKey("timer_m2_r1")
        val TIMER_M2_R2 = stringPreferencesKey("timer_m2_r2")
        val TIMER_M2_R3 = stringPreferencesKey("timer_m2_r3")
        val TIMER_M2_R4 = stringPreferencesKey("timer_m2_r4")
        val TIMER_TIME_FORMAT = stringPreferencesKey("timer_time_format")
        val TIMER_DISPLAY_STYLE = stringPreferencesKey("timer_display_style")
        val TIMER_TEXT_HEX = stringPreferencesKey("timer_text_hex_v2")
        val TIMER_BG_HEX = stringPreferencesKey("timer_bg_hex_v2")
        val TIMER_TEXT_SIZE = floatPreferencesKey("timer_text_size_v2")
        val TIMER_FONT_WEIGHT = intPreferencesKey("timer_font_weight")
        val TIMER_BG_ENABLED = booleanPreferencesKey("timer_bg_enabled")
        val TIMER_OPACITY = floatPreferencesKey("timer_opacity_v2")
        val TIMER_POS_X = intPreferencesKey("timer_pos_x_v2")
        val TIMER_POS_Y = intPreferencesKey("timer_pos_y_v2")
        val TIMER_COMPACT = booleanPreferencesKey("timer_compact")

        // Floating Info Window
        val INFO_ROWS = stringPreferencesKey("info_rows_v2")
        val INFO_POS_X = intPreferencesKey("info_pos_x")
        val INFO_POS_Y = intPreferencesKey("info_pos_y")
        val INFO_POS_X_PCT = intPreferencesKey("info_pos_x_pct")
        val INFO_POS_Y_PCT = intPreferencesKey("info_pos_y_pct")
        val INFO_WIDTH = intPreferencesKey("info_width_v2")
        val INFO_HEIGHT = intPreferencesKey("info_height_v2")
        val INFO_TEXT_SIZE = floatPreferencesKey("info_text_size_v2")
        val INFO_TEXT_HEX = stringPreferencesKey("info_text_hex_v2")
        val INFO_BG_HEX = stringPreferencesKey("info_bg_hex_v2")
        val INFO_OPACITY = floatPreferencesKey("info_opacity_v2")
        val INFO_BG_ENABLED = booleanPreferencesKey("info_bg_enabled")
        val INFO_DISPLAY_STYLE = stringPreferencesKey("info_display_style")
        val INFO_VALUE_ONLY = booleanPreferencesKey("info_value_only")
        val INFO_ICON_MODE = booleanPreferencesKey("info_icon_mode")
        val INFO_CORNER_SHIFT = booleanPreferencesKey("info_corner_shift")
        val INFO_CORNER_MIN = intPreferencesKey("info_corner_min")
        val INFO_CORNER_SEC = intPreferencesKey("info_corner_sec")
        val INFO_CURRENT_CORNER = intPreferencesKey("info_current_corner")
        val INFO_BOOT_ID = longPreferencesKey("info_boot_id")
        val INFO_NEXT_MOVE_ELAPSED = longPreferencesKey("info_next_move_elapsed")
        val TIMER_TOUCH_THROUGH = booleanPreferencesKey("timer_touch_through")
        val INFO_NON_TOUCHABLE = booleanPreferencesKey("info_non_touchable")
        val INFO_TOUCH_THROUGH = booleanPreferencesKey("info_touch_through")

        // Network & Alerts
        val MONTHLY_ALLOWANCE_GB = doublePreferencesKey("monthly_allowance_gb")
        val BILLING_START_DAY = intPreferencesKey("billing_start_day")
        val MOBILE_WARN_PCT = intPreferencesKey("mobile_warn_pct")
        val DAILY_DATA_ALERT_MB = intPreferencesKey("daily_data_alert_mb")
        val MOBILE_REL_WARN_ENABLED = booleanPreferencesKey("mobile_rel_warn_enabled")
        val FLOATING_NET_ACTIVITY_ENABLED = booleanPreferencesKey("floating_net_activity_enabled")
        val FLOATING_NET_ACTIVITY_INTERVAL_SEC = intPreferencesKey("floating_net_activity_interval_sec")
        val FLOATING_NET_ACTIVITY_STYLE = stringPreferencesKey("floating_net_activity_style")
        val FLOATING_NET_ACTIVITY_METRICS_CSV = stringPreferencesKey("floating_net_activity_metrics_csv")
        val FLOATING_NET_ACTIVITY_METRIC_INTERVALS_CSV = stringPreferencesKey("floating_net_activity_metric_intervals_csv")
        val TRUE_BATTERY_ENABLED = booleanPreferencesKey("true_battery_enabled")
        val TRUE_BATTERY_CALIBRATION_EPOCH_MS = longPreferencesKey("true_battery_calibration_epoch_ms")
        val MOBILE_REL_WARN_STEP_MB = intPreferencesKey("mobile_rel_warn_step_mb")
        val MOBILE_REL_WARN_SIDE = stringPreferencesKey("mobile_rel_warn_side")
        val MOBILE_REL_WARN_CYCLE_START = stringPreferencesKey("mobile_rel_warn_cycle_start")
        val MOBILE_REL_WARN_LAST_BYTES = longPreferencesKey("mobile_rel_warn_last_bytes")
        val HISTORY_SESSION_MIN_BYTES = longPreferencesKey("history_session_min_bytes")
        val ADV_NET_ENABLED = booleanPreferencesKey("adv_net_enabled")
        val KEEP_ADV_NET_ON = booleanPreferencesKey("keep_adv_net_on")
        val NET_MONITOR_WIFI_ENABLED = booleanPreferencesKey("net_monitor_wifi_enabled")
        val NET_MONITOR_MOBILE_ENABLED = booleanPreferencesKey("net_monitor_mobile_enabled")
        val ADV_NET_SPEED_INTERVAL_SEC = intPreferencesKey("adv_net_speed_interval_sec")
        val ADV_NET_SPEED_UNIT = stringPreferencesKey("adv_net_speed_unit")
        val NET_GROUPING_THRESHOLD_BPS = longPreferencesKey("net_grouping_threshold_bps")
        val NET_INTERVAL_DISPLAY_MODE = stringPreferencesKey("net_interval_display_mode")
        val NET_VIEW_FILTER = stringPreferencesKey("net_view_filter")
        val NET_LIST_SORT_ORDER = stringPreferencesKey("net_list_sort_order")
        val LIVE_NET_RETENTION_DAYS = intPreferencesKey("live_network_retention_days")
        val FLOATING_NET_INFO = booleanPreferencesKey("floating_net_info")
        val NET_INFO_ROWS = stringPreferencesKey("net_info_rows")
        val NET_INFO_WIDTH = intPreferencesKey("net_info_width")
        val NET_INFO_HEIGHT = intPreferencesKey("net_info_height")
        val NET_INFO_TEXT_SIZE = floatPreferencesKey("net_info_text_size")
        val NET_INFO_OPACITY = floatPreferencesKey("net_info_opacity")
        val NET_INFO_POS_X = intPreferencesKey("net_info_pos_x")
        val NET_INFO_POS_Y = intPreferencesKey("net_info_pos_y")
        val NET_INFO_TOUCH_THROUGH = booleanPreferencesKey("net_info_touch_through")
        val NET_INFO_SIZE_PRESET = stringPreferencesKey("net_info_size_preset")
        val NET_INFO_EXPANDED = booleanPreferencesKey("net_info_expanded")
        val NET_INFO_PINNED = booleanPreferencesKey("net_info_pinned")
        val NET_INFO_CORNER_MODE = stringPreferencesKey("net_info_corner_mode")
        val RESOURCE_RANKING_ENABLED = booleanPreferencesKey("resource_ranking_enabled")
        val RANKING_WEIGHT_A = doublePreferencesKey("ranking_weight_a")
        val RANKING_WEIGHT_B = doublePreferencesKey("ranking_weight_b")
        val RANKING_WEIGHT_C = doublePreferencesKey("ranking_weight_c")
        val RANKING_WEIGHT_D = doublePreferencesKey("ranking_weight_d")
        val RANKING_MULTIPLIER_E = doublePreferencesKey("ranking_multiplier_e")
        val RANKING_ACTIVE_PROFILE_ID = stringPreferencesKey("ranking_active_profile_id")
        val RANKING_PROFILES_JSON = stringPreferencesKey("ranking_profiles_json")
        val RANKING_MIN_ON_BATTERY_MIN = intPreferencesKey("ranking_min_on_battery_min")
        val ALERT_SCREEN_TIME_MIN = intPreferencesKey("alert_screen_time_min")
        val ALERT_HIGH_APP_MIN = intPreferencesKey("alert_high_app_min")
        val ALERT_HIGH_TEMP_C = floatPreferencesKey("alert_high_temp_c")
        val ALERT_UNUSUAL_DISCHARGE = booleanPreferencesKey("alert_unusual_discharge")
        val ALERT_INTERRUPTION = booleanPreferencesKey("alert_interruption")
        val ALERT_PERM_REVOCATION = booleanPreferencesKey("alert_perm_revocation")
        val ALERT_HIGH_DATA = booleanPreferencesKey("alert_high_data")
        val ALERT_SCREEN_TIME_ENABLED = booleanPreferencesKey("alert_screen_time_enabled")
        val ALERT_TEMP_ENABLED = booleanPreferencesKey("alert_temp_enabled")
        val LAST_AGG_MS = longPreferencesKey("last_agg_ms")
        val LAST_BACKUP_MS = longPreferencesKey("last_backup_ms")
        val LAST_CLEANUP_MS = longPreferencesKey("last_cleanup_ms")
        val LAST_CLEANUP_ROWS = intPreferencesKey("last_cleanup_rows")
        val OPEN_SCREEN_ON_START_MS = longPreferencesKey("open_screen_on_start_ms")
        val OPEN_SCREEN_ON_ALIVE_MS = longPreferencesKey("open_screen_on_alive_ms")
        val OPEN_FG_PACKAGE = stringPreferencesKey("open_fg_package")
        val OPEN_FG_START_MS = longPreferencesKey("open_fg_start_ms")
        val OPEN_FG_ALIVE_MS = longPreferencesKey("open_fg_alive_ms")
        val LAST_USAGE_RECONCILE_MS = longPreferencesKey("last_usage_reconcile_ms")
        val SCREEN_TIME_DISPLAY_MODE = stringPreferencesKey("screen_time_display_mode")
        val INCLUDE_PRE_INSTALL_HISTORY = booleanPreferencesKey("include_pre_install_history")
        val HIDE_SYSTEM_APPS_SCREEN_TIME = booleanPreferencesKey("hide_system_apps_screen_time")
        val LAST_RECOVERY_EPOCH_MS = longPreferencesKey("last_recovery_epoch_ms")
        val LAST_RECOVERY_SUMMARY = stringPreferencesKey("last_recovery_summary")
        val LAST_RECOVERY_EARLIEST_EVENT_MS = longPreferencesKey("last_recovery_earliest_event_ms")
        val SCREEN_TIME_REPAIR_V6_DONE = booleanPreferencesKey("screen_time_repair_v6_done")
        val SEALED_UNTIL_EPOCH_MS = longPreferencesKey("sealed_until_epoch_ms")
        val SEAL_INITIAL_SANITIZE_DONE = booleanPreferencesKey("seal_initial_sanitize_done")
    }

    val settingsFlow: Flow<SupremeSettings> = context.supremeSettingsDataStore.data.map { p ->
        val fmtKey = p[Keys.TIMER_TIME_FORMAT] ?: when (p[Keys.TIMER_COMPACT]) {
            true -> TimerTimeFormat.HYBRID.key
            false -> TimerTimeFormat.HH_MM_SS.key
            null -> TimerTimeFormat.HYBRID.key
        }
        val timerStyleKey = p[Keys.TIMER_DISPLAY_STYLE]?.let { InfoDisplayStyle.fromKey(it).key }
            ?: InfoDisplayStyle.VALUE_ONLY.key
        val styleKey = InfoDisplayStyle.fromKey(
            p[Keys.INFO_DISPLAY_STYLE]
                ?: when {
                    p[Keys.INFO_VALUE_ONLY] == true -> InfoDisplayStyle.VALUE_UNIT.key
                    p[Keys.INFO_ICON_MODE] == true -> InfoDisplayStyle.ICON_VALUE_UNIT.key
                    else -> InfoDisplayStyle.ICON_VALUE_UNIT.key
                }
        ).key
        SupremeSettings(
            installEpochMs = p[Keys.INSTALL_EPOCH_MS] ?: 0L,
            wizardCompleted = p[Keys.WIZARD_COMPLETED] ?: false,
            themeMode = p[Keys.THEME_MODE] ?: "OLED_DARK",
            foregroundTrackingEnabled = p[Keys.FOREGROUND_TRACKING] ?: true,
            screenTimeTrackingEnabled = p[Keys.SCREEN_TIME_TRACKING] ?: true,
            batteryMonitoringEnabled = p[Keys.BATTERY_MONITORING] ?: true,
            networkMonitoringEnabled = p[Keys.NETWORK_MONITORING] ?: true,
            usbMonitoringEnabled = p[Keys.USB_MONITORING] ?: true,
            floatingTimerEnabled = p[Keys.FLOATING_TIMER] ?: false,
            floatingInfoEnabled = p[Keys.FLOATING_INFO] ?: false,
            autoRecoveryEnabled = p[Keys.AUTO_RECOVERY] ?: true,
            autoUiRefreshEnabled = p[Keys.AUTO_UI_REFRESH] ?: true,
            batterySamplingIntervalSec = p[Keys.BATTERY_SAMPLING_SEC] ?: 5,
            adaptiveLowPowerSampling = p[Keys.ADAPTIVE_SAMPLING] ?: true,
            designCapacityMah = p[Keys.DESIGN_CAPACITY_MAH] ?: 5000.0,

            timerMode = p[Keys.TIMER_MODE] ?: 1,
            timerPreviousStandardMode = p[Keys.TIMER_PREV_MODE] ?: 1,
            timerDischargeMeterEnabled = p[Keys.TIMER_DISCHARGE_METER] ?: true,
            timerMahMeterEnabled = p[Keys.TIMER_MAH_METER] ?: false,
            timerMode4Active = p[Keys.TIMER_MODE4_ACTIVE] ?: false,
            timerMode4StartEpochMs = p[Keys.TIMER_MODE4_START] ?: 0L,
            timerMode4BaselineDate = p[Keys.TIMER_MODE4_BASE_DATE] ?: "",
            timerMode4BaselineSotMs = p[Keys.TIMER_MODE4_BASE_SOT] ?: 0L,
            timerMode4BaselineAppMah = p[Keys.TIMER_MODE4_BASE_MAH] ?: 0.0,
            timerMode4BaselineAppEnergyJ = p[Keys.TIMER_MODE4_BASE_ENERGY] ?: 0.0,
            timerMode4BaselineAppDurationMs = p[Keys.TIMER_MODE4_BASE_DUR] ?: 0L,
            timerMode1Row1 = p[Keys.TIMER_M1_R1] ?: TimerRowField.WHOLE_DEVICE_DISCHARGE_TODAY.key,
            timerMode1Row2 = p[Keys.TIMER_M1_R2] ?: TimerRowField.SCREEN_TIME_TODAY.key,
            timerMode1Row3 = p[Keys.TIMER_M1_R3] ?: TimerRowField.AVG_TOTAL_POWER_TODAY_SCREEN_ON.key,
            timerMode1Row4 = p[Keys.TIMER_M1_R4] ?: TimerRowField.EST_SCREEN_ON_REMAINING.key,
            timerMode2Row1 = p[Keys.TIMER_M2_R1] ?: TimerRowField.CURRENT_APP_BATTERY_TODAY.key,
            timerMode2Row2 = p[Keys.TIMER_M2_R2] ?: TimerRowField.CURRENT_APP_USAGE_TODAY.key,
            timerMode2Row3 = p[Keys.TIMER_M2_R3] ?: TimerRowField.CURRENT_APP_AVG_POWER_TODAY.key,
            timerMode2Row4 = p[Keys.TIMER_M2_R4] ?: TimerRowField.EST_CURRENT_APP_REMAINING.key,
            timerTimeFormat = fmtKey,
            timerDisplayStyle = timerStyleKey,
            timerTextColorHex = p[Keys.TIMER_TEXT_HEX] ?: "#EFF6FF",
            timerBgColorHex = p[Keys.TIMER_BG_HEX] ?: "#0C1A26",
            timerTextSizeSp = (p[Keys.TIMER_TEXT_SIZE] ?: 10f).coerceIn(5f, 22f),
            timerFontWeight = p[Keys.TIMER_FONT_WEIGHT] ?: 700,
            timerBgEnabled = p[Keys.TIMER_BG_ENABLED] ?: true,
            timerOpacity = (p[Keys.TIMER_OPACITY] ?: 1.0f).coerceIn(0.15f, 1.0f),
            timerPosX = p[Keys.TIMER_POS_X] ?: -1,
            timerPosY = p[Keys.TIMER_POS_Y] ?: -1,
            timerTouchThrough = p[Keys.TIMER_TOUCH_THROUGH] ?: false,
            timerCompactFormat = fmtKey == TimerTimeFormat.HYBRID.key,

            infoRowsCsv = p[Keys.INFO_ROWS] ?: InfoWindowField.DEFAULT_SELECTED_KEYS.joinToString(","),
            infoPosX = p[Keys.INFO_POS_X] ?: 24,
            infoPosY = p[Keys.INFO_POS_Y] ?: 240,
            infoPosXPct = (p[Keys.INFO_POS_X_PCT] ?: 48).coerceIn(0, 100),
            infoPosYPct = (p[Keys.INFO_POS_Y_PCT] ?: 34).coerceIn(0, 100),
            infoWidthDp = (p[Keys.INFO_WIDTH] ?: 190).coerceIn(35, 360),
            infoHeightDp = (p[Keys.INFO_HEIGHT] ?: 120).coerceIn(35, 360),
            infoTextSizeSp = (p[Keys.INFO_TEXT_SIZE] ?: 12f).coerceIn(5f, 22f),
            infoTextColorHex = p[Keys.INFO_TEXT_HEX] ?: "#EFF6FF",
            infoBgColorHex = p[Keys.INFO_BG_HEX] ?: "#0C1A26",
            infoOpacity = (p[Keys.INFO_OPACITY] ?: 0.55f).coerceIn(0.15f, 1.0f),
            infoBgEnabled = p[Keys.INFO_BG_ENABLED] ?: true,
            infoDisplayStyle = styleKey,
            infoValueOnly = styleKey == InfoDisplayStyle.VALUE_ONLY.key,
            infoIconMode = styleKey == InfoDisplayStyle.ICON_VALUE_UNIT.key,
            infoAutoCornerShift = p[Keys.INFO_CORNER_SHIFT] ?: false,
            infoCornerIntervalMin = (p[Keys.INFO_CORNER_MIN] ?: 10).coerceIn(1, 60),
            infoCornerShiftSec = ((p[Keys.INFO_CORNER_MIN] ?: 10).coerceIn(1, 60)) * 60,
            infoCurrentCorner = (p[Keys.INFO_CURRENT_CORNER] ?: 0).coerceIn(0, 3),
            infoBootId = p[Keys.INFO_BOOT_ID] ?: 0L,
            infoNextCornerMoveElapsedMs = (p[Keys.INFO_NEXT_MOVE_ELAPSED] ?: 0L).coerceAtLeast(0L),
            infoTouchThrough = p[Keys.INFO_TOUCH_THROUGH] ?: false,
            infoNonTouchable = p[Keys.INFO_TOUCH_THROUGH] ?: false,

            monthlyDataAllowanceGb = p[Keys.MONTHLY_ALLOWANCE_GB] ?: 20.0,
            billingCycleStartDay = p[Keys.BILLING_START_DAY] ?: 1,
            mobileDataWarningPct = p[Keys.MOBILE_WARN_PCT] ?: 80,
            dailyDataAlertMb = p[Keys.DAILY_DATA_ALERT_MB] ?: 1024,
            mobileRelativeWarningEnabled = p[Keys.MOBILE_REL_WARN_ENABLED] ?: false,
            floatingNetActivityEnabled = p[Keys.FLOATING_NET_ACTIVITY_ENABLED] ?: false,
            floatingNetActivityIntervalSec = (p[Keys.FLOATING_NET_ACTIVITY_INTERVAL_SEC] ?: 5).coerceIn(1, 60),
            floatingNetActivityStyle = if (p[Keys.FLOATING_NET_ACTIVITY_STYLE] == "EDGE_GLIDE") "EDGE_GLIDE" else "CURVED_DRIFT",
            floatingNetActivityMetricsCsv = com.example.overlay.FloatingNetActivityMetric.serializeCsv(
                com.example.overlay.FloatingNetActivityMetric.parseSelectedCsv(p[Keys.FLOATING_NET_ACTIVITY_METRICS_CSV])
            ),
            floatingNetActivityMetricIntervalsCsv = p[Keys.FLOATING_NET_ACTIVITY_METRIC_INTERVALS_CSV].orEmpty(),
            trueBatteryEnabled = p[Keys.TRUE_BATTERY_ENABLED] ?: true,
            trueBatteryCalibrationEpochMs = (p[Keys.TRUE_BATTERY_CALIBRATION_EPOCH_MS] ?: 0L).coerceAtLeast(0L),
            mobileRelativeWarningStepMb = (p[Keys.MOBILE_REL_WARN_STEP_MB] ?: 100).coerceIn(1, 102_400),
            mobileRelativeWarningSide = if (p[Keys.MOBILE_REL_WARN_SIDE] == "LEFT") "LEFT" else "RIGHT",
            mobileRelativeWarningCycleStart = p[Keys.MOBILE_REL_WARN_CYCLE_START].orEmpty(),
            mobileRelativeWarningLastAlertedBytes = p[Keys.MOBILE_REL_WARN_LAST_BYTES] ?: -1L,
            historySessionMinThresholdBytes = (p[Keys.HISTORY_SESSION_MIN_BYTES] ?: 0L).coerceAtLeast(0L),
            networkMonitorWifiEnabled = p[Keys.NET_MONITOR_WIFI_ENABLED]
                ?: ((p[Keys.ADV_NET_ENABLED] ?: false) && (p[Keys.KEEP_ADV_NET_ON] ?: false)),
            networkMonitorMobileEnabled = p[Keys.NET_MONITOR_MOBILE_ENABLED]
                ?: (p[Keys.ADV_NET_ENABLED] ?: false),
            advancedNetworkMonitoringEnabled = (p[Keys.NET_MONITOR_WIFI_ENABLED]
                ?: ((p[Keys.ADV_NET_ENABLED] ?: false) && (p[Keys.KEEP_ADV_NET_ON] ?: false))) ||
                (p[Keys.NET_MONITOR_MOBILE_ENABLED] ?: (p[Keys.ADV_NET_ENABLED] ?: false)),
            keepAdvancedMonitoringOn = (p[Keys.NET_MONITOR_WIFI_ENABLED]
                ?: ((p[Keys.ADV_NET_ENABLED] ?: false) && (p[Keys.KEEP_ADV_NET_ON] ?: false))) &&
                (p[Keys.NET_MONITOR_MOBILE_ENABLED] ?: (p[Keys.ADV_NET_ENABLED] ?: false)),
            advancedNetworkSpeedIntervalSec = (p[Keys.ADV_NET_SPEED_INTERVAL_SEC] ?: 10).coerceIn(1, 3600),
            advancedNetworkSpeedUnit = if (p[Keys.ADV_NET_SPEED_UNIT] == "MB_PER_SEC") "MB_PER_SEC" else "MBPS",
            networkGroupingThresholdBps = (p[Keys.NET_GROUPING_THRESHOLD_BPS] ?: 1_000_000L).coerceIn(10_000L, 10_000_000_000L),
            networkIntervalDisplayMode = p[Keys.NET_INTERVAL_DISPLAY_MODE] ?: "SMART_GROUPING",
            networkViewFilter = p[Keys.NET_VIEW_FILTER] ?: "COMBINED",
            networkListSortOrder = if (p[Keys.NET_LIST_SORT_ORDER] == "ASCENDING") "ASCENDING" else "DESCENDING",
            liveNetworkRetentionDays = (p[Keys.LIVE_NET_RETENTION_DAYS] ?: 7).coerceIn(1, 3650),
            floatingNetInfoEnabled = p[Keys.FLOATING_NET_INFO] ?: false,
            netInfoRowsCsv = p[Keys.NET_INFO_ROWS] ?: LiveNetworkInfoField.DEFAULT_SELECTED_KEYS.joinToString(","),
            netInfoWidthDp = (p[Keys.NET_INFO_WIDTH] ?: 216).coerceIn(90, 380),
            netInfoHeightDp = (p[Keys.NET_INFO_HEIGHT] ?: 148).coerceIn(48, 380),
            netInfoTextSizeSp = (p[Keys.NET_INFO_TEXT_SIZE] ?: 11.5f).coerceIn(7f, 22f),
            netInfoOpacity = (p[Keys.NET_INFO_OPACITY] ?: 0.84f).coerceIn(0.15f, 1.0f),
            netInfoPosX = (p[Keys.NET_INFO_POS_X] ?: 24).coerceAtLeast(0),
            netInfoPosY = (p[Keys.NET_INFO_POS_Y] ?: 300).coerceAtLeast(0),
            netInfoTouchThrough = p[Keys.NET_INFO_TOUCH_THROUGH] ?: false,
            netInfoSizePreset = com.example.overlay.NetInfoSizePreset.fromKey(p[Keys.NET_INFO_SIZE_PRESET]).key,
            netInfoExpanded = p[Keys.NET_INFO_EXPANDED] ?: false,
            netInfoPinned = p[Keys.NET_INFO_PINNED] ?: false,
            netInfoCornerMode = com.example.overlay.NetInfoCornerMode.fromKey(p[Keys.NET_INFO_CORNER_MODE]).key,
            resourceRankingEnabled = p[Keys.RESOURCE_RANKING_ENABLED] ?: false,
            rankingWeightScreenTimeA = (p[Keys.RANKING_WEIGHT_A] ?: 1.0).let { if (it.isFinite() && it >= 0.0) it else 1.0 },
            rankingWeightEnergyB = (p[Keys.RANKING_WEIGHT_B] ?: 1.0).let { if (it.isFinite() && it >= 0.0) it else 1.0 },
            rankingWeightMobileDataC = (p[Keys.RANKING_WEIGHT_C] ?: 1.0).let { if (it.isFinite() && it >= 0.0) it else 1.0 },
            rankingWeightWifiDataD = (p[Keys.RANKING_WEIGHT_D] ?: 1.0).let { if (it.isFinite() && it >= 0.0) it else 1.0 },
            rankingMultiplierE = (p[Keys.RANKING_MULTIPLIER_E] ?: 1.0).let { if (it.isFinite() && it >= 0.0) it else 1.0 },
            rankingActiveProfileId = p[Keys.RANKING_ACTIVE_PROFILE_ID]?.trim().orEmpty(),
            rankingProfilesJson = p[Keys.RANKING_PROFILES_JSON] ?: "",
            rankingMinOnBatteryMinutes = (p[Keys.RANKING_MIN_ON_BATTERY_MIN] ?: 10).coerceIn(0, 120),
            alertExcessiveScreenTimeMin = p[Keys.ALERT_SCREEN_TIME_MIN] ?: 360,
            alertHighAppUsageMin = p[Keys.ALERT_HIGH_APP_MIN] ?: 120,
            alertHighBatteryTempC = p[Keys.ALERT_HIGH_TEMP_C] ?: 42f,
            alertUnusualDischargeEnabled = p[Keys.ALERT_UNUSUAL_DISCHARGE] ?: true,
            alertMonitoringInterruptionEnabled = p[Keys.ALERT_INTERRUPTION] ?: true,
            alertPermissionRevocationEnabled = p[Keys.ALERT_PERM_REVOCATION] ?: true,
            alertHighDataEnabled = p[Keys.ALERT_HIGH_DATA] ?: false,
            alertScreenTimeEnabled = p[Keys.ALERT_SCREEN_TIME_ENABLED] ?: false,
            alertTempEnabled = p[Keys.ALERT_TEMP_ENABLED] ?: true,
            lastAggregationEpochMs = p[Keys.LAST_AGG_MS] ?: 0L,
            lastBackupEpochMs = p[Keys.LAST_BACKUP_MS] ?: 0L,
            lastCleanupEpochMs = p[Keys.LAST_CLEANUP_MS] ?: 0L,
            lastCleanupDeletedRows = p[Keys.LAST_CLEANUP_ROWS] ?: 0,
            screenTimeDisplayMode = if (p[Keys.SCREEN_TIME_DISPLAY_MODE] == "FULL") "FULL" else "COMPLETE",
            includePreInstallHistory = p[Keys.INCLUDE_PRE_INSTALL_HISTORY] ?: true,
            hideSystemAppsScreenTime = p[Keys.HIDE_SYSTEM_APPS_SCREEN_TIME] ?: true,
            lastRecoveryEpochMs = p[Keys.LAST_RECOVERY_EPOCH_MS] ?: 0L,
            lastRecoverySummary = p[Keys.LAST_RECOVERY_SUMMARY].orEmpty(),
            lastRecoveryEarliestEventMs = p[Keys.LAST_RECOVERY_EARLIEST_EVENT_MS] ?: 0L,
            screenTimeRepairV6Done = p[Keys.SCREEN_TIME_REPAIR_V6_DONE] ?: false,
            sealedUntilEpochMs = (p[Keys.SEALED_UNTIL_EPOCH_MS] ?: 0L).coerceAtLeast(0L),
            sealInitialSanitizeDone = p[Keys.SEAL_INITIAL_SANITIZE_DONE] ?: false
        )
    }

    suspend fun getCurrent(): SupremeSettings = settingsFlow.first()

    /** Ensures first-install boundary timestamp is recorded once and never overwritten. */
    suspend fun ensureInstallTimestamp(): Long {
        val current = getCurrent()
        if (current.installEpochMs > 0L) return current.installEpochMs
        val now = System.currentTimeMillis()
        context.supremeSettingsDataStore.edit { prefs ->
            if ((prefs[Keys.INSTALL_EPOCH_MS] ?: 0L) == 0L) {
                prefs[Keys.INSTALL_EPOCH_MS] = now
            }
        }
        return now
    }

    data class OpenTrackingCheckpoints(
        val screenStartMs: Long = 0L,
        val screenAliveMs: Long = 0L,
        val fgPackage: String = "",
        val fgStartMs: Long = 0L,
        val fgAliveMs: Long = 0L
    )

    suspend fun readOpenTrackingCheckpoints(): OpenTrackingCheckpoints {
        val prefs = context.supremeSettingsDataStore.data.first()
        return OpenTrackingCheckpoints(
            screenStartMs = prefs[Keys.OPEN_SCREEN_ON_START_MS] ?: 0L,
            screenAliveMs = prefs[Keys.OPEN_SCREEN_ON_ALIVE_MS] ?: 0L,
            fgPackage = prefs[Keys.OPEN_FG_PACKAGE].orEmpty(),
            fgStartMs = prefs[Keys.OPEN_FG_START_MS] ?: 0L,
            fgAliveMs = prefs[Keys.OPEN_FG_ALIVE_MS] ?: 0L
        )
    }

    suspend fun updateOpenTrackingCheckpoints(
        screenStartMs: Long,
        screenAliveMs: Long,
        fgPackage: String?,
        fgStartMs: Long,
        fgAliveMs: Long
    ) {
        context.supremeSettingsDataStore.edit { prefs ->
            prefs[Keys.OPEN_SCREEN_ON_START_MS] = screenStartMs.coerceAtLeast(0L)
            prefs[Keys.OPEN_SCREEN_ON_ALIVE_MS] = screenAliveMs.coerceAtLeast(0L)
            prefs[Keys.OPEN_FG_PACKAGE] = fgPackage.orEmpty()
            prefs[Keys.OPEN_FG_START_MS] = fgStartMs.coerceAtLeast(0L)
            prefs[Keys.OPEN_FG_ALIVE_MS] = fgAliveMs.coerceAtLeast(0L)
        }
    }

    suspend fun readOpenScreenOnCheckpoint(): Pair<Long, Long> {
        val cp = readOpenTrackingCheckpoints()
        return cp.screenStartMs to cp.screenAliveMs
    }

    suspend fun updateOpenScreenOnCheckpoint(startMs: Long, lastAliveMs: Long) {
        context.supremeSettingsDataStore.edit { prefs ->
            prefs[Keys.OPEN_SCREEN_ON_START_MS] = startMs.coerceAtLeast(0L)
            prefs[Keys.OPEN_SCREEN_ON_ALIVE_MS] = lastAliveMs.coerceAtLeast(0L)
        }
    }

    suspend fun readLastUsageEventsReconcileMs(): Long {
        val prefs = context.supremeSettingsDataStore.data.first()
        return prefs[Keys.LAST_USAGE_RECONCILE_MS] ?: 0L
    }

    suspend fun updateLastUsageEventsReconcileMs(tsMs: Long) {
        context.supremeSettingsDataStore.edit { prefs ->
            prefs[Keys.LAST_USAGE_RECONCILE_MS] = tsMs.coerceAtLeast(0L)
        }
    }

    suspend fun updateRecoveryMetadata(
        epochMs: Long,
        summary: String,
        earliestEventMs: Long
    ) {
        context.supremeSettingsDataStore.edit { prefs ->
            prefs[Keys.LAST_RECOVERY_EPOCH_MS] = epochMs.coerceAtLeast(0L)
            prefs[Keys.LAST_RECOVERY_SUMMARY] = summary
            if (earliestEventMs > 0L) {
                prefs[Keys.LAST_RECOVERY_EARLIEST_EVENT_MS] = earliestEventMs
            }
        }
    }

    suspend fun update(transform: (SupremeSettings) -> SupremeSettings) = updateMutex.withLock {
        val updated = transform(getCurrent())
        saveAll(updated)
    }

    suspend fun saveAll(s: SupremeSettings) {
        context.supremeSettingsDataStore.edit { p ->
            if (s.installEpochMs > 0L) p[Keys.INSTALL_EPOCH_MS] = s.installEpochMs
            p[Keys.WIZARD_COMPLETED] = s.wizardCompleted
            p[Keys.THEME_MODE] = s.themeMode
            p[Keys.FOREGROUND_TRACKING] = s.foregroundTrackingEnabled
            p[Keys.SCREEN_TIME_TRACKING] = s.screenTimeTrackingEnabled
            p[Keys.BATTERY_MONITORING] = s.batteryMonitoringEnabled
            p[Keys.NETWORK_MONITORING] = s.networkMonitoringEnabled
            p[Keys.USB_MONITORING] = s.usbMonitoringEnabled
            p[Keys.FLOATING_TIMER] = s.floatingTimerEnabled
            p[Keys.FLOATING_INFO] = s.floatingInfoEnabled
            p[Keys.AUTO_RECOVERY] = s.autoRecoveryEnabled
            p[Keys.AUTO_UI_REFRESH] = s.autoUiRefreshEnabled
            p[Keys.BATTERY_SAMPLING_SEC] = s.batterySamplingIntervalSec.coerceIn(1, 60)
            p[Keys.ADAPTIVE_SAMPLING] = s.adaptiveLowPowerSampling
            p[Keys.DESIGN_CAPACITY_MAH] = s.designCapacityMah.coerceIn(500.0, 30000.0)

            p[Keys.TIMER_MODE] = s.timerMode.coerceIn(1, 4)
            p[Keys.TIMER_PREV_MODE] = s.timerPreviousStandardMode.coerceIn(1, 3)
            p[Keys.TIMER_DISCHARGE_METER] = s.timerDischargeMeterEnabled
            p[Keys.TIMER_MAH_METER] = s.timerMahMeterEnabled
            p[Keys.TIMER_MODE4_ACTIVE] = s.timerMode4Active
            p[Keys.TIMER_MODE4_START] = s.timerMode4StartEpochMs
            p[Keys.TIMER_MODE4_BASE_DATE] = s.timerMode4BaselineDate
            p[Keys.TIMER_MODE4_BASE_SOT] = s.timerMode4BaselineSotMs
            p[Keys.TIMER_MODE4_BASE_MAH] = s.timerMode4BaselineAppMah
            p[Keys.TIMER_MODE4_BASE_ENERGY] = s.timerMode4BaselineAppEnergyJ
            p[Keys.TIMER_MODE4_BASE_DUR] = s.timerMode4BaselineAppDurationMs
            p[Keys.TIMER_M1_R1] = s.timerMode1Row1
            p[Keys.TIMER_M1_R2] = s.timerMode1Row2
            p[Keys.TIMER_M1_R3] = s.timerMode1Row3
            p[Keys.TIMER_M1_R4] = s.timerMode1Row4
            p[Keys.TIMER_M2_R1] = s.timerMode2Row1
            p[Keys.TIMER_M2_R2] = s.timerMode2Row2
            p[Keys.TIMER_M2_R3] = s.timerMode2Row3
            p[Keys.TIMER_M2_R4] = s.timerMode2Row4
            p[Keys.TIMER_TIME_FORMAT] = s.timerTimeFormat
            p[Keys.TIMER_DISPLAY_STYLE] = InfoDisplayStyle.fromKey(s.timerDisplayStyle).key
            p[Keys.TIMER_TEXT_HEX] = s.timerTextColorHex
            p[Keys.TIMER_BG_HEX] = s.timerBgColorHex
            p[Keys.TIMER_TEXT_SIZE] = s.timerTextSizeSp.coerceIn(5f, 22f)
            p[Keys.TIMER_FONT_WEIGHT] = s.timerFontWeight
            p[Keys.TIMER_BG_ENABLED] = s.timerBgEnabled
            p[Keys.TIMER_OPACITY] = s.timerOpacity.coerceIn(0.15f, 1.0f)
            p[Keys.TIMER_POS_X] = s.timerPosX
            p[Keys.TIMER_POS_Y] = s.timerPosY
            p[Keys.TIMER_TOUCH_THROUGH] = s.timerTouchThrough
            p[Keys.TIMER_COMPACT] = s.timerTimeFormat == TimerTimeFormat.HYBRID.key

            p[Keys.INFO_ROWS] = s.infoRowsCsv
            p[Keys.INFO_POS_X] = s.infoPosX
            p[Keys.INFO_POS_Y] = s.infoPosY
            p[Keys.INFO_POS_X_PCT] = s.infoPosXPct.coerceIn(0, 100)
            p[Keys.INFO_POS_Y_PCT] = s.infoPosYPct.coerceIn(0, 100)
            p[Keys.INFO_WIDTH] = s.infoWidthDp.coerceIn(35, 360)
            p[Keys.INFO_HEIGHT] = s.infoHeightDp.coerceIn(35, 360)
            p[Keys.INFO_TEXT_SIZE] = s.infoTextSizeSp.coerceIn(5f, 22f)
            p[Keys.INFO_TEXT_HEX] = s.infoTextColorHex
            p[Keys.INFO_BG_HEX] = s.infoBgColorHex
            p[Keys.INFO_OPACITY] = s.infoOpacity.coerceIn(0.15f, 1.0f)
            p[Keys.INFO_BG_ENABLED] = s.infoBgEnabled
            val normalizedInfoStyle = InfoDisplayStyle.fromKey(s.infoDisplayStyle)
            p[Keys.INFO_DISPLAY_STYLE] = normalizedInfoStyle.key
            p[Keys.INFO_VALUE_ONLY] = normalizedInfoStyle == InfoDisplayStyle.VALUE_ONLY
            p[Keys.INFO_ICON_MODE] = normalizedInfoStyle == InfoDisplayStyle.ICON_VALUE_UNIT
            p[Keys.INFO_CORNER_SHIFT] = s.infoAutoCornerShift
            val mins = s.infoCornerIntervalMin.coerceIn(1, 60)
            p[Keys.INFO_CORNER_MIN] = mins
            p[Keys.INFO_CORNER_SEC] = mins * 60
            p[Keys.INFO_CURRENT_CORNER] = s.infoCurrentCorner.coerceIn(0, 3)
            p[Keys.INFO_BOOT_ID] = s.infoBootId
            p[Keys.INFO_NEXT_MOVE_ELAPSED] = s.infoNextCornerMoveElapsedMs.coerceAtLeast(0L)
            p[Keys.INFO_TOUCH_THROUGH] = s.infoTouchThrough
            p[Keys.INFO_NON_TOUCHABLE] = s.infoTouchThrough

            p[Keys.MONTHLY_ALLOWANCE_GB] = s.monthlyDataAllowanceGb.coerceIn(0.5, 2000.0)
            p[Keys.BILLING_START_DAY] = s.billingCycleStartDay.coerceIn(1, 28)
            p[Keys.MOBILE_WARN_PCT] = s.mobileDataWarningPct.coerceIn(10, 100)
            p[Keys.DAILY_DATA_ALERT_MB] = s.dailyDataAlertMb.coerceIn(50, 100000)
            p[Keys.MOBILE_REL_WARN_ENABLED] = s.mobileRelativeWarningEnabled
            p[Keys.FLOATING_NET_ACTIVITY_ENABLED] = s.floatingNetActivityEnabled
            p[Keys.FLOATING_NET_ACTIVITY_INTERVAL_SEC] = s.floatingNetActivityIntervalSec.coerceIn(1, 60)
            p[Keys.FLOATING_NET_ACTIVITY_STYLE] = if (s.floatingNetActivityStyle == "EDGE_GLIDE") "EDGE_GLIDE" else "CURVED_DRIFT"
            p[Keys.FLOATING_NET_ACTIVITY_METRICS_CSV] = com.example.overlay.FloatingNetActivityMetric.serializeCsv(
                com.example.overlay.FloatingNetActivityMetric.parseSelectedCsv(s.floatingNetActivityMetricsCsv)
            )
            p[Keys.FLOATING_NET_ACTIVITY_METRIC_INTERVALS_CSV] = s.floatingNetActivityMetricIntervalsCsv
            p[Keys.TRUE_BATTERY_ENABLED] = s.trueBatteryEnabled
            p[Keys.TRUE_BATTERY_CALIBRATION_EPOCH_MS] = s.trueBatteryCalibrationEpochMs.coerceAtLeast(0L)
            p[Keys.MOBILE_REL_WARN_STEP_MB] = s.mobileRelativeWarningStepMb.coerceIn(1, 102_400)
            p[Keys.MOBILE_REL_WARN_SIDE] = if (s.mobileRelativeWarningSide == "LEFT") "LEFT" else "RIGHT"
            p[Keys.MOBILE_REL_WARN_CYCLE_START] = s.mobileRelativeWarningCycleStart
            p[Keys.MOBILE_REL_WARN_LAST_BYTES] = s.mobileRelativeWarningLastAlertedBytes
            p[Keys.HISTORY_SESSION_MIN_BYTES] = s.historySessionMinThresholdBytes.coerceAtLeast(0L)
            p[Keys.NET_MONITOR_WIFI_ENABLED] = s.networkMonitorWifiEnabled
            p[Keys.NET_MONITOR_MOBILE_ENABLED] = s.networkMonitorMobileEnabled
            p[Keys.ADV_NET_ENABLED] = s.networkMonitorWifiEnabled || s.networkMonitorMobileEnabled
            p[Keys.KEEP_ADV_NET_ON] = s.networkMonitorWifiEnabled && s.networkMonitorMobileEnabled
            p[Keys.ADV_NET_SPEED_INTERVAL_SEC] = s.advancedNetworkSpeedIntervalSec.coerceIn(1, 3600)
            p[Keys.ADV_NET_SPEED_UNIT] = if (s.advancedNetworkSpeedUnit == "MB_PER_SEC") "MB_PER_SEC" else "MBPS"
            p[Keys.NET_GROUPING_THRESHOLD_BPS] = s.networkGroupingThresholdBps.coerceIn(10_000L, 10_000_000_000L)
            p[Keys.NET_INTERVAL_DISPLAY_MODE] = s.networkIntervalDisplayMode
            p[Keys.NET_VIEW_FILTER] = s.networkViewFilter
            p[Keys.NET_LIST_SORT_ORDER] = if (s.networkListSortOrder == "ASCENDING") "ASCENDING" else "DESCENDING"
            p[Keys.LIVE_NET_RETENTION_DAYS] = s.liveNetworkRetentionDays.coerceIn(1, 3650)
            p[Keys.FLOATING_NET_INFO] = s.floatingNetInfoEnabled
            p[Keys.NET_INFO_ROWS] = s.netInfoRowsCsv
            p[Keys.NET_INFO_WIDTH] = s.netInfoWidthDp.coerceIn(90, 380)
            p[Keys.NET_INFO_HEIGHT] = s.netInfoHeightDp.coerceIn(48, 380)
            p[Keys.NET_INFO_TEXT_SIZE] = s.netInfoTextSizeSp.coerceIn(7f, 22f)
            p[Keys.NET_INFO_OPACITY] = s.netInfoOpacity.coerceIn(0.15f, 1.0f)
            p[Keys.NET_INFO_POS_X] = s.netInfoPosX.coerceAtLeast(0)
            p[Keys.NET_INFO_POS_Y] = s.netInfoPosY.coerceAtLeast(0)
            p[Keys.NET_INFO_TOUCH_THROUGH] = s.netInfoTouchThrough
            p[Keys.NET_INFO_SIZE_PRESET] = com.example.overlay.NetInfoSizePreset.fromKey(s.netInfoSizePreset).key
            p[Keys.NET_INFO_EXPANDED] = s.netInfoExpanded
            p[Keys.NET_INFO_PINNED] = s.netInfoPinned
            p[Keys.NET_INFO_CORNER_MODE] = com.example.overlay.NetInfoCornerMode.fromKey(s.netInfoCornerMode).key
            p[Keys.RESOURCE_RANKING_ENABLED] = s.resourceRankingEnabled
            p[Keys.RANKING_WEIGHT_A] = s.rankingWeightScreenTimeA.let { if (it.isFinite() && it >= 0.0) it else 1.0 }
            p[Keys.RANKING_WEIGHT_B] = s.rankingWeightEnergyB.let { if (it.isFinite() && it >= 0.0) it else 1.0 }
            p[Keys.RANKING_WEIGHT_C] = s.rankingWeightMobileDataC.let { if (it.isFinite() && it >= 0.0) it else 1.0 }
            p[Keys.RANKING_WEIGHT_D] = s.rankingWeightWifiDataD.let { if (it.isFinite() && it >= 0.0) it else 1.0 }
            p[Keys.RANKING_MULTIPLIER_E] = s.rankingMultiplierE.let { if (it.isFinite() && it >= 0.0) it else 1.0 }
            p[Keys.RANKING_ACTIVE_PROFILE_ID] = s.rankingActiveProfileId.trim()
            p[Keys.RANKING_PROFILES_JSON] = s.rankingProfilesJson
            p[Keys.RANKING_MIN_ON_BATTERY_MIN] = s.rankingMinOnBatteryMinutes.coerceIn(0, 120)
            p[Keys.ALERT_SCREEN_TIME_MIN] = s.alertExcessiveScreenTimeMin
            p[Keys.ALERT_HIGH_APP_MIN] = s.alertHighAppUsageMin
            p[Keys.ALERT_HIGH_TEMP_C] = s.alertHighBatteryTempC
            p[Keys.ALERT_UNUSUAL_DISCHARGE] = s.alertUnusualDischargeEnabled
            p[Keys.ALERT_INTERRUPTION] = s.alertMonitoringInterruptionEnabled
            p[Keys.ALERT_PERM_REVOCATION] = s.alertPermissionRevocationEnabled
            p[Keys.ALERT_HIGH_DATA] = s.alertHighDataEnabled
            p[Keys.ALERT_SCREEN_TIME_ENABLED] = s.alertScreenTimeEnabled
            p[Keys.ALERT_TEMP_ENABLED] = s.alertTempEnabled
            p[Keys.LAST_AGG_MS] = s.lastAggregationEpochMs
            p[Keys.LAST_BACKUP_MS] = s.lastBackupEpochMs
            p[Keys.LAST_CLEANUP_MS] = s.lastCleanupEpochMs
            p[Keys.LAST_CLEANUP_ROWS] = s.lastCleanupDeletedRows
            p[Keys.SCREEN_TIME_DISPLAY_MODE] = if (s.screenTimeDisplayMode == "FULL") "FULL" else "COMPLETE"
            p[Keys.INCLUDE_PRE_INSTALL_HISTORY] = s.includePreInstallHistory
            p[Keys.HIDE_SYSTEM_APPS_SCREEN_TIME] = s.hideSystemAppsScreenTime
            p[Keys.LAST_RECOVERY_EPOCH_MS] = s.lastRecoveryEpochMs
            p[Keys.LAST_RECOVERY_SUMMARY] = s.lastRecoverySummary
            p[Keys.LAST_RECOVERY_EARLIEST_EVENT_MS] = s.lastRecoveryEarliestEventMs
            p[Keys.SCREEN_TIME_REPAIR_V6_DONE] = s.screenTimeRepairV6Done
            val existingSealed = p[Keys.SEALED_UNTIL_EPOCH_MS] ?: 0L
            p[Keys.SEALED_UNTIL_EPOCH_MS] = maxOf(existingSealed, s.sealedUntilEpochMs.coerceAtLeast(0L))
            val existingSanitizeDone = p[Keys.SEAL_INITIAL_SANITIZE_DONE] ?: false
            p[Keys.SEAL_INITIAL_SANITIZE_DONE] = existingSanitizeDone || s.sealInitialSanitizeDone
        }
    }

    /** Monotonically advances [SupremeSettings.sealedUntilEpochMs]; never moves backward. */
    suspend fun advanceSealedUntil(
        newEpochMs: Long,
        markInitialSanitizeDone: Boolean = false
    ): Boolean {
        if (newEpochMs <= 0L) return false
        var advanced = false
        context.supremeSettingsDataStore.edit { prefs ->
            if (markInitialSanitizeDone) {
                prefs[Keys.SEAL_INITIAL_SANITIZE_DONE] = true
            }
            val current = prefs[Keys.SEALED_UNTIL_EPOCH_MS] ?: 0L
            if (newEpochMs > current) {
                prefs[Keys.SEALED_UNTIL_EPOCH_MS] = newEpochMs
                advanced = true
            }
        }
        return advanced
    }

    suspend fun markSealInitialSanitizeDone() {
        context.supremeSettingsDataStore.edit { prefs ->
            prefs[Keys.SEAL_INITIAL_SANITIZE_DONE] = true
        }
    }

    @androidx.annotation.VisibleForTesting
    internal suspend fun resetForTesting() {
        context.supremeSettingsDataStore.edit { prefs ->
            prefs.clear()
        }
    }
}
