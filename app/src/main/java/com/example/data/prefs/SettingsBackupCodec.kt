package com.example.data.prefs

import com.example.overlay.InfoDisplayStyle
import com.example.overlay.NetInfoCornerMode
import com.example.overlay.NetInfoSizePreset
import com.example.overlay.TimerTimeFormat
import org.json.JSONObject

/**
 * Pure, schema-versioned encoder/decoder for ALL user-facing [SupremeSettings] preferences.
 *
 * Guarantees:
 * - Every configurable setting (tracking toggles, sampling, battery health, floating timer,
 *   floating info window incl. auto corner shift, live network info window, advanced network
 *   monitoring, resource ranking weights/profiles, alerts, provenance mode) round-trips cleanly.
 * - Backward compatible with legacy v1/v2 `settings.json` files containing only a subset of keys:
 *   missing keys fall back to [current] (not destructive defaults).
 * - Device-bound and boot-bound runtime state (`infoBootId`, `infoNextCornerMoveElapsedMs`,
 *   `lastAggregationEpochMs`, `lastCleanupEpochMs`, `lastCleanupDeletedRows`,
 *   `screenTimeRepairV6Done`) is NEVER blindly overwritten on restore.
 * - `installEpochMs` always merges backwards via `minOf` so restored history is never hidden.
 */
object SettingsBackupCodec {
    const val CURRENT_SETTINGS_BACKUP_VERSION = 3

    private val VALID_THEMES = setOf("OLED_DARK", "DARK", "LIGHT")
    private val VALID_DISPLAY_MODES = setOf("COMPLETE", "FULL")
    private val VALID_NET_INTERVAL_MODES = setOf("SHOW_ALL", "SMART_GROUPING", "ACTIVE_ONLY")
    private val VALID_NET_VIEW_FILTERS = setOf("COMBINED", "WIFI", "MOBILE")
    private val HEX_COLOR_REGEX = Regex("^#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?$")

    data class DecodedSettingsResult(
        val merged: SupremeSettings,
        val keysApplied: Int,
        val settingsVersion: Int
    )

    fun encodeToJson(settings: SupremeSettings): JSONObject = JSONObject().apply {
        put("settingsBackupVersion", CURRENT_SETTINGS_BACKUP_VERSION)

        // Core & metadata
        put("installEpochMs", settings.installEpochMs)
        put("wizardCompleted", settings.wizardCompleted)
        put("themeMode", settings.themeMode)

        // Independent subsystem toggles
        put("foregroundTrackingEnabled", settings.foregroundTrackingEnabled)
        put("screenTimeTrackingEnabled", settings.screenTimeTrackingEnabled)
        put("batteryMonitoringEnabled", settings.batteryMonitoringEnabled)
        put("networkMonitoringEnabled", settings.networkMonitoringEnabled)
        put("usbMonitoringEnabled", settings.usbMonitoringEnabled)
        put("floatingTimerEnabled", settings.floatingTimerEnabled)
        put("floatingInfoEnabled", settings.floatingInfoEnabled)
        put("autoRecoveryEnabled", settings.autoRecoveryEnabled)

        // Refresh & sampling
        put("autoUiRefreshEnabled", settings.autoUiRefreshEnabled)
        put("batterySamplingIntervalSec", settings.batterySamplingIntervalSec)
        put("adaptiveLowPowerSampling", settings.adaptiveLowPowerSampling)

        // Battery health
        put("designCapacityMah", settings.designCapacityMah)

        // Floating Timer
        put("timerMode", settings.timerMode)
        put("timerPreviousStandardMode", settings.timerPreviousStandardMode)
        put("timerDischargeMeterEnabled", settings.timerDischargeMeterEnabled)
        put("timerMahMeterEnabled", settings.timerMahMeterEnabled)
        put("timerMode4Active", settings.timerMode4Active)
        put("timerMode4StartEpochMs", settings.timerMode4StartEpochMs)
        put("timerMode4BaselineDate", settings.timerMode4BaselineDate)
        put("timerMode4BaselineSotMs", settings.timerMode4BaselineSotMs)
        put("timerMode4BaselineAppMah", settings.timerMode4BaselineAppMah)
        put("timerMode4BaselineAppEnergyJ", settings.timerMode4BaselineAppEnergyJ)
        put("timerMode4BaselineAppDurationMs", settings.timerMode4BaselineAppDurationMs)
        put("timerMode1Row1", settings.timerMode1Row1)
        put("timerMode1Row2", settings.timerMode1Row2)
        put("timerMode1Row3", settings.timerMode1Row3)
        put("timerMode1Row4", settings.timerMode1Row4)
        put("timerMode2Row1", settings.timerMode2Row1)
        put("timerMode2Row2", settings.timerMode2Row2)
        put("timerMode2Row3", settings.timerMode2Row3)
        put("timerMode2Row4", settings.timerMode2Row4)
        put("timerTimeFormat", settings.timerTimeFormat)
        put("timerDisplayStyle", settings.timerDisplayStyle)
        put("timerTextColorHex", settings.timerTextColorHex)
        put("timerBgColorHex", settings.timerBgColorHex)
        put("timerTextSizeSp", settings.timerTextSizeSp.toDouble())
        put("timerFontWeight", settings.timerFontWeight)
        put("timerBgEnabled", settings.timerBgEnabled)
        put("timerOpacity", settings.timerOpacity.toDouble())
        put("timerPosX", settings.timerPosX)
        put("timerPosY", settings.timerPosY)
        put("timerTouchThrough", settings.timerTouchThrough)
        put("timerCompactFormat", settings.timerCompactFormat)

        // Floating Information Window (incl. auto corner shift config; runtime bootId/deadline excluded)
        put("infoRowsCsv", settings.infoRowsCsv)
        put("infoPosX", settings.infoPosX)
        put("infoPosY", settings.infoPosY)
        put("infoPosXPct", settings.infoPosXPct)
        put("infoPosYPct", settings.infoPosYPct)
        put("infoWidthDp", settings.infoWidthDp)
        put("infoHeightDp", settings.infoHeightDp)
        put("infoTextSizeSp", settings.infoTextSizeSp.toDouble())
        put("infoTextColorHex", settings.infoTextColorHex)
        put("infoBgColorHex", settings.infoBgColorHex)
        put("infoOpacity", settings.infoOpacity.toDouble())
        put("infoBgEnabled", settings.infoBgEnabled)
        put("infoDisplayStyle", settings.infoDisplayStyle)
        put("infoValueOnly", settings.infoValueOnly)
        put("infoIconMode", settings.infoIconMode)
        put("infoAutoCornerShift", settings.infoAutoCornerShift)
        put("infoCornerIntervalMin", settings.infoCornerIntervalMin)
        put("infoCornerShiftSec", settings.infoCornerShiftSec)
        put("infoCurrentCorner", settings.infoCurrentCorner)
        put("infoTouchThrough", settings.infoTouchThrough)
        put("infoNonTouchable", settings.infoNonTouchable)

        // Network allowance & Advanced Network Monitoring
        put("monthlyDataAllowanceGb", settings.monthlyDataAllowanceGb)
        put("billingCycleStartDay", settings.billingCycleStartDay)
        put("mobileDataWarningPct", settings.mobileDataWarningPct)
        put("dailyDataAlertMb", settings.dailyDataAlertMb)
        put("mobileRelativeWarningEnabled", settings.mobileRelativeWarningEnabled)
        put("floatingNetActivityEnabled", settings.floatingNetActivityEnabled)
        put("floatingNetActivityIntervalSec", settings.floatingNetActivityIntervalSec.coerceIn(1, 60))
        put("floatingNetActivityStyle", if (settings.floatingNetActivityStyle == "EDGE_GLIDE") "EDGE_GLIDE" else "CURVED_DRIFT")
        put("floatingNetActivityMetricsCsv", com.example.overlay.FloatingNetActivityMetric.serializeCsv(
            com.example.overlay.FloatingNetActivityMetric.parseSelectedCsv(settings.floatingNetActivityMetricsCsv)
        ))
        put("floatingNetActivityMetricIntervalsCsv", settings.floatingNetActivityMetricIntervalsCsv)
        put("trueBatteryEnabled", settings.trueBatteryEnabled)
        put("mobileRelativeWarningStepMb", settings.mobileRelativeWarningStepMb.coerceIn(1, 102_400))
        put("mobileRelativeWarningSide", if (settings.mobileRelativeWarningSide == "LEFT") "LEFT" else "RIGHT")
        put("historySessionMinThresholdBytes", settings.historySessionMinThresholdBytes.coerceAtLeast(0L))
        put("networkMonitorWifiEnabled", settings.networkMonitorWifiEnabled)
        put("networkMonitorMobileEnabled", settings.networkMonitorMobileEnabled)
        put("advancedNetworkMonitoringEnabled", settings.advancedNetworkMonitoringEnabled)
        put("keepAdvancedMonitoringOn", settings.keepAdvancedMonitoringOn)
        put("advancedNetworkSpeedIntervalSec", settings.advancedNetworkSpeedIntervalSec)
        put("advancedNetworkSpeedUnit", settings.advancedNetworkSpeedUnit)
        put("networkGroupingThresholdBps", settings.networkGroupingThresholdBps)
        put("networkIntervalDisplayMode", settings.networkIntervalDisplayMode)
        put("networkViewFilter", settings.networkViewFilter)
        put("networkListSortOrder", settings.networkListSortOrder)
        put("liveNetworkRetentionDays", settings.liveNetworkRetentionDays.coerceIn(1, 3650))

        // Floating Live Network Info Window
        put("floatingNetInfoEnabled", settings.floatingNetInfoEnabled)
        put("netInfoRowsCsv", settings.netInfoRowsCsv)
        put("netInfoWidthDp", settings.netInfoWidthDp)
        put("netInfoHeightDp", settings.netInfoHeightDp)
        put("netInfoTextSizeSp", settings.netInfoTextSizeSp.toDouble())
        put("netInfoOpacity", settings.netInfoOpacity.toDouble())
        put("netInfoPosX", settings.netInfoPosX)
        put("netInfoPosY", settings.netInfoPosY)
        put("netInfoTouchThrough", settings.netInfoTouchThrough)
        put("netInfoSizePreset", settings.netInfoSizePreset)
        put("netInfoExpanded", settings.netInfoExpanded)
        put("netInfoPinned", settings.netInfoPinned)
        put("netInfoCornerMode", settings.netInfoCornerMode)

        // Resource Ranking System
        put("resourceRankingEnabled", settings.resourceRankingEnabled)
        put("rankingWeightScreenTimeA", settings.rankingWeightScreenTimeA)
        put("rankingWeightEnergyB", settings.rankingWeightEnergyB)
        put("rankingWeightMobileDataC", settings.rankingWeightMobileDataC)
        put("rankingWeightWifiDataD", settings.rankingWeightWifiDataD)
        put("rankingMultiplierE", settings.rankingMultiplierE)
        put("rankingActiveProfileId", settings.rankingActiveProfileId)
        put("rankingProfilesJson", settings.rankingProfilesJson)
        put("rankingMinOnBatteryMinutes", settings.rankingMinOnBatteryMinutes.coerceIn(0, 120))

        // Alerts
        put("alertExcessiveScreenTimeMin", settings.alertExcessiveScreenTimeMin)
        put("alertHighAppUsageMin", settings.alertHighAppUsageMin)
        put("alertHighBatteryTempC", settings.alertHighBatteryTempC.toDouble())
        put("alertUnusualDischargeEnabled", settings.alertUnusualDischargeEnabled)
        put("alertMonitoringInterruptionEnabled", settings.alertMonitoringInterruptionEnabled)
        put("alertPermissionRevocationEnabled", settings.alertPermissionRevocationEnabled)
        put("alertHighDataEnabled", settings.alertHighDataEnabled)
        put("alertScreenTimeEnabled", settings.alertScreenTimeEnabled)
        put("alertTempEnabled", settings.alertTempEnabled)

        // Screen-time display & recovery preferences
        put("screenTimeDisplayMode", settings.screenTimeDisplayMode)
        put("includePreInstallHistory", settings.includePreInstallHistory)
        put("hideSystemAppsScreenTime", settings.hideSystemAppsScreenTime)
        put("lastRecoveryEpochMs", settings.lastRecoveryEpochMs)
        put("lastRecoverySummary", settings.lastRecoverySummary)
        put("lastRecoveryEarliestEventMs", settings.lastRecoveryEarliestEventMs)
    }

    /** Counts how many recognized setting entries are present in [json]. */
    fun countRecognizedKeys(json: JSONObject): Int {
        var count = 0
        val iter = json.keys()
        while (iter.hasNext()) {
            val k = iter.next()
            if (k != "settingsBackupVersion") count++
        }
        return count
    }

    /**
     * Merges [json] onto [current] with full validation and safe clamping.
     * Supports v1, v2, and v3 settings payloads seamlessly.
     */
    fun mergeIntoCurrent(
        current: SupremeSettings,
        json: JSONObject,
        mergedInstallEpochMs: Long
    ): DecodedSettingsResult {
        var applied = 0
        val version = json.optInt("settingsBackupVersion", 1)

        fun has(key: String): Boolean = json.has(key) && !json.isNull(key)
        fun boolOr(key: String, fallback: Boolean): Boolean {
            if (!has(key)) return fallback
            applied++
            return json.optBoolean(key, fallback)
        }
        fun intOr(key: String, fallback: Int, min: Int? = null, max: Int? = null): Int {
            if (!has(key)) return fallback
            applied++
            val raw = json.optInt(key, fallback)
            return if (min != null && max != null) raw.coerceIn(min, max)
            else if (min != null) raw.coerceAtLeast(min)
            else raw
        }
        fun longOr(key: String, fallback: Long, min: Long? = null, max: Long? = null): Long {
            if (!has(key)) return fallback
            applied++
            val raw = json.optLong(key, fallback)
            return if (min != null && max != null) raw.coerceIn(min, max)
            else if (min != null) raw.coerceAtLeast(min)
            else raw
        }
        fun doubleOr(key: String, fallback: Double, min: Double? = null, max: Double? = null): Double {
            if (!has(key)) return fallback
            val raw = json.optDouble(key, fallback)
            if (!raw.isFinite()) return fallback
            applied++
            return if (min != null && max != null) raw.coerceIn(min, max)
            else if (min != null) raw.coerceAtLeast(min)
            else raw
        }
        fun floatOr(key: String, fallback: Float, min: Float, max: Float): Float {
            if (!has(key)) return fallback
            val raw = json.optDouble(key, fallback.toDouble())
            if (!raw.isFinite()) return fallback
            applied++
            return raw.toFloat().coerceIn(min, max)
        }
        fun strOr(key: String, fallback: String): String {
            if (!has(key)) return fallback
            applied++
            return json.optString(key, fallback)
        }
        fun colorOr(key: String, fallback: String): String {
            if (!has(key)) return fallback
            val raw = json.optString(key, fallback).trim()
            if (!HEX_COLOR_REGEX.matches(raw)) return fallback
            applied++
            return raw
        }

        val theme = strOr("themeMode", current.themeMode).let {
            if (it in VALID_THEMES) it else current.themeMode
        }

        val timerFormat = if (has("timerTimeFormat")) {
            TimerTimeFormat.fromKey(strOr("timerTimeFormat", current.timerTimeFormat)).key
        } else if (has("timerCompactFormat")) {
            if (boolOr("timerCompactFormat", current.timerCompactFormat)) {
                TimerTimeFormat.HYBRID.key
            } else {
                TimerTimeFormat.HH_MM_SS.key
            }
        } else {
            current.timerTimeFormat
        }

        val infoStyle = if (has("infoDisplayStyle")) {
            InfoDisplayStyle.fromKey(strOr("infoDisplayStyle", current.infoDisplayStyle)).key
        } else if (has("infoValueOnly") && json.optBoolean("infoValueOnly", false)) {
            applied++
            InfoDisplayStyle.VALUE_ONLY.key
        } else if (has("infoIconMode") && json.optBoolean("infoIconMode", false)) {
            applied++
            InfoDisplayStyle.ICON_VALUE_UNIT.key
        } else {
            current.infoDisplayStyle
        }

        val infoCornerMin = when {
            has("infoCornerIntervalMin") -> intOr("infoCornerIntervalMin", current.infoCornerIntervalMin, 1, 60)
            has("infoCornerShiftSec") -> (intOr("infoCornerShiftSec", current.infoCornerShiftSec, 60, 3600) / 60).coerceIn(1, 60)
            else -> current.infoCornerIntervalMin
        }

        val infoTouchThrough = when {
            has("infoTouchThrough") -> boolOr("infoTouchThrough", current.infoTouchThrough)
            has("infoNonTouchable") -> boolOr("infoNonTouchable", current.infoNonTouchable)
            else -> current.infoTouchThrough
        }

        val netWifi = when {
            has("networkMonitorWifiEnabled") -> boolOr("networkMonitorWifiEnabled", current.networkMonitorWifiEnabled)
            has("advancedNetworkMonitoringEnabled") && has("keepAdvancedMonitoringOn") ->
                boolOr("advancedNetworkMonitoringEnabled", false) && boolOr("keepAdvancedMonitoringOn", false)
            else -> current.networkMonitorWifiEnabled
        }
        val netMobile = when {
            has("networkMonitorMobileEnabled") -> boolOr("networkMonitorMobileEnabled", current.networkMonitorMobileEnabled)
            has("advancedNetworkMonitoringEnabled") -> boolOr("advancedNetworkMonitoringEnabled", current.networkMonitorMobileEnabled)
            else -> current.networkMonitorMobileEnabled
        }

        val netSpeedUnit = strOr("advancedNetworkSpeedUnit", current.advancedNetworkSpeedUnit).let {
            if (it == "MB_PER_SEC") "MB_PER_SEC" else "MBPS"
        }
        val netIntervalMode = strOr("networkIntervalDisplayMode", current.networkIntervalDisplayMode).let {
            if (it in VALID_NET_INTERVAL_MODES) it else current.networkIntervalDisplayMode
        }
        val netViewFilter = strOr("networkViewFilter", current.networkViewFilter).let {
            if (it in VALID_NET_VIEW_FILTERS) it else current.networkViewFilter
        }
        val netSortOrder = strOr("networkListSortOrder", current.networkListSortOrder).let {
            if (it == "ASCENDING") "ASCENDING" else "DESCENDING"
        }
        val displayMode = strOr("screenTimeDisplayMode", current.screenTimeDisplayMode).let {
            if (it in VALID_DISPLAY_MODES) it else current.screenTimeDisplayMode
        }

        val nextMode4Active = boolOr("timerMode4Active", current.timerMode4Active)
        val merged = current.copy(
            installEpochMs = mergedInstallEpochMs,
            wizardCompleted = boolOr("wizardCompleted", current.wizardCompleted),
            themeMode = theme,

            foregroundTrackingEnabled = boolOr("foregroundTrackingEnabled", current.foregroundTrackingEnabled),
            screenTimeTrackingEnabled = boolOr("screenTimeTrackingEnabled", current.screenTimeTrackingEnabled),
            batteryMonitoringEnabled = boolOr("batteryMonitoringEnabled", current.batteryMonitoringEnabled),
            networkMonitoringEnabled = boolOr("networkMonitoringEnabled", current.networkMonitoringEnabled),
            usbMonitoringEnabled = boolOr("usbMonitoringEnabled", current.usbMonitoringEnabled),
            floatingTimerEnabled = boolOr("floatingTimerEnabled", current.floatingTimerEnabled),
            floatingInfoEnabled = boolOr("floatingInfoEnabled", current.floatingInfoEnabled),
            autoRecoveryEnabled = boolOr("autoRecoveryEnabled", current.autoRecoveryEnabled),

            autoUiRefreshEnabled = boolOr("autoUiRefreshEnabled", current.autoUiRefreshEnabled),
            batterySamplingIntervalSec = intOr("batterySamplingIntervalSec", current.batterySamplingIntervalSec, 1, 60),
            adaptiveLowPowerSampling = boolOr("adaptiveLowPowerSampling", current.adaptiveLowPowerSampling),
            designCapacityMah = doubleOr("designCapacityMah", current.designCapacityMah, 500.0, 30000.0),

            timerMode = intOr("timerMode", current.timerMode, 1, 4),
            timerPreviousStandardMode = intOr("timerPreviousStandardMode", current.timerPreviousStandardMode, 1, 3),
            timerDischargeMeterEnabled = boolOr("timerDischargeMeterEnabled", current.timerDischargeMeterEnabled),
            timerMahMeterEnabled = boolOr("timerMahMeterEnabled", current.timerMahMeterEnabled),
            timerMode4Active = nextMode4Active,
            timerMode4StartEpochMs = longOr("timerMode4StartEpochMs", current.timerMode4StartEpochMs, 0L),
            timerMode4BaselineDate = strOr("timerMode4BaselineDate", current.timerMode4BaselineDate),
            timerMode4BaselineSotMs = longOr("timerMode4BaselineSotMs", current.timerMode4BaselineSotMs, 0L),
            timerMode4BaselineAppMah = doubleOr("timerMode4BaselineAppMah", current.timerMode4BaselineAppMah, 0.0),
            timerMode4BaselineAppEnergyJ = doubleOr("timerMode4BaselineAppEnergyJ", current.timerMode4BaselineAppEnergyJ, 0.0),
            timerMode4BaselineAppDurationMs = longOr("timerMode4BaselineAppDurationMs", current.timerMode4BaselineAppDurationMs, 0L),
            timerMode1Row1 = strOr("timerMode1Row1", current.timerMode1Row1),
            timerMode1Row2 = strOr("timerMode1Row2", current.timerMode1Row2),
            timerMode1Row3 = strOr("timerMode1Row3", current.timerMode1Row3),
            timerMode1Row4 = strOr("timerMode1Row4", current.timerMode1Row4),
            timerMode2Row1 = strOr("timerMode2Row1", current.timerMode2Row1),
            timerMode2Row2 = strOr("timerMode2Row2", current.timerMode2Row2),
            timerMode2Row3 = strOr("timerMode2Row3", current.timerMode2Row3),
            timerMode2Row4 = strOr("timerMode2Row4", current.timerMode2Row4),
            timerTimeFormat = timerFormat,
            timerDisplayStyle = InfoDisplayStyle.fromKey(strOr("timerDisplayStyle", current.timerDisplayStyle)).key,
            timerTextColorHex = colorOr("timerTextColorHex", current.timerTextColorHex),
            timerBgColorHex = colorOr("timerBgColorHex", current.timerBgColorHex),
            timerTextSizeSp = floatOr("timerTextSizeSp", current.timerTextSizeSp, 5f, 22f),
            timerFontWeight = intOr("timerFontWeight", current.timerFontWeight, 100, 900),
            timerBgEnabled = boolOr("timerBgEnabled", current.timerBgEnabled),
            timerOpacity = floatOr("timerOpacity", current.timerOpacity, 0.15f, 1.0f),
            timerPosX = intOr("timerPosX", current.timerPosX),
            timerPosY = intOr("timerPosY", current.timerPosY),
            timerTouchThrough = boolOr("timerTouchThrough", current.timerTouchThrough),
            timerCompactFormat = timerFormat == TimerTimeFormat.HYBRID.key,

            infoRowsCsv = strOr("infoRowsCsv", current.infoRowsCsv),
            infoPosX = intOr("infoPosX", current.infoPosX),
            infoPosY = intOr("infoPosY", current.infoPosY),
            infoPosXPct = intOr("infoPosXPct", current.infoPosXPct, 0, 100),
            infoPosYPct = intOr("infoPosYPct", current.infoPosYPct, 0, 100),
            infoWidthDp = intOr("infoWidthDp", current.infoWidthDp, 35, 360),
            infoHeightDp = intOr("infoHeightDp", current.infoHeightDp, 35, 360),
            infoTextSizeSp = floatOr("infoTextSizeSp", current.infoTextSizeSp, 5f, 22f),
            infoTextColorHex = colorOr("infoTextColorHex", current.infoTextColorHex),
            infoBgColorHex = colorOr("infoBgColorHex", current.infoBgColorHex),
            infoOpacity = floatOr("infoOpacity", current.infoOpacity, 0.15f, 1.0f),
            infoBgEnabled = boolOr("infoBgEnabled", current.infoBgEnabled),
            infoDisplayStyle = infoStyle,
            infoValueOnly = infoStyle == InfoDisplayStyle.VALUE_ONLY.key,
            infoIconMode = infoStyle == InfoDisplayStyle.ICON_VALUE_UNIT.key,
            infoAutoCornerShift = boolOr("infoAutoCornerShift", current.infoAutoCornerShift),
            infoCornerIntervalMin = infoCornerMin,
            infoCornerShiftSec = infoCornerMin * 60,
            infoCurrentCorner = intOr("infoCurrentCorner", current.infoCurrentCorner, 0, 3),
            // Reset boot-bound scheduling fields so auto-shift starts a clean interval post-restore
            infoBootId = 0L,
            infoNextCornerMoveElapsedMs = 0L,
            infoTouchThrough = infoTouchThrough,
            infoNonTouchable = infoTouchThrough,

            monthlyDataAllowanceGb = doubleOr("monthlyDataAllowanceGb", current.monthlyDataAllowanceGb, 0.5, 2000.0),
            billingCycleStartDay = intOr("billingCycleStartDay", current.billingCycleStartDay, 1, 28),
            mobileDataWarningPct = intOr("mobileDataWarningPct", current.mobileDataWarningPct, 10, 100),
            dailyDataAlertMb = intOr("dailyDataAlertMb", current.dailyDataAlertMb, 50, 100000),
            mobileRelativeWarningEnabled = boolOr("mobileRelativeWarningEnabled", current.mobileRelativeWarningEnabled),
            floatingNetActivityEnabled = boolOr("floatingNetActivityEnabled", current.floatingNetActivityEnabled),
            floatingNetActivityIntervalSec = intOr("floatingNetActivityIntervalSec", current.floatingNetActivityIntervalSec, 1, 60),
            floatingNetActivityStyle = if (strOr("floatingNetActivityStyle", current.floatingNetActivityStyle).equals("EDGE_GLIDE", ignoreCase = true)) "EDGE_GLIDE" else "CURVED_DRIFT",
            floatingNetActivityMetricsCsv = com.example.overlay.FloatingNetActivityMetric.serializeCsv(
                com.example.overlay.FloatingNetActivityMetric.parseSelectedCsv(
                    strOr("floatingNetActivityMetricsCsv", current.floatingNetActivityMetricsCsv)
                )
            ),
            floatingNetActivityMetricIntervalsCsv = strOr("floatingNetActivityMetricIntervalsCsv", current.floatingNetActivityMetricIntervalsCsv),
            trueBatteryEnabled = boolOr("trueBatteryEnabled", current.trueBatteryEnabled),
            mobileRelativeWarningStepMb = intOr("mobileRelativeWarningStepMb", current.mobileRelativeWarningStepMb, 1, 102_400),
            mobileRelativeWarningSide = if (strOr("mobileRelativeWarningSide", current.mobileRelativeWarningSide).equals("LEFT", ignoreCase = true)) "LEFT" else "RIGHT",
            historySessionMinThresholdBytes = longOr("historySessionMinThresholdBytes", current.historySessionMinThresholdBytes, 0L),
            networkMonitorWifiEnabled = netWifi,
            networkMonitorMobileEnabled = netMobile,
            advancedNetworkMonitoringEnabled = netWifi || netMobile,
            keepAdvancedMonitoringOn = netWifi && netMobile,
            advancedNetworkSpeedIntervalSec = intOr("advancedNetworkSpeedIntervalSec", current.advancedNetworkSpeedIntervalSec, 1, 3600),
            advancedNetworkSpeedUnit = netSpeedUnit,
            networkGroupingThresholdBps = longOr("networkGroupingThresholdBps", current.networkGroupingThresholdBps, 10_000L, 10_000_000_000L),
            networkIntervalDisplayMode = netIntervalMode,
            networkViewFilter = netViewFilter,
            networkListSortOrder = netSortOrder,
            liveNetworkRetentionDays = intOr("liveNetworkRetentionDays", current.liveNetworkRetentionDays, 1, 3650),

            floatingNetInfoEnabled = boolOr("floatingNetInfoEnabled", current.floatingNetInfoEnabled),
            netInfoRowsCsv = strOr("netInfoRowsCsv", current.netInfoRowsCsv),
            netInfoWidthDp = intOr("netInfoWidthDp", current.netInfoWidthDp, 90, 380),
            netInfoHeightDp = intOr("netInfoHeightDp", current.netInfoHeightDp, 48, 380),
            netInfoTextSizeSp = floatOr("netInfoTextSizeSp", current.netInfoTextSizeSp, 7f, 22f),
            netInfoOpacity = floatOr("netInfoOpacity", current.netInfoOpacity, 0.15f, 1.0f),
            netInfoPosX = intOr("netInfoPosX", current.netInfoPosX, 0),
            netInfoPosY = intOr("netInfoPosY", current.netInfoPosY, 0),
            netInfoTouchThrough = boolOr("netInfoTouchThrough", current.netInfoTouchThrough),
            netInfoSizePreset = NetInfoSizePreset.fromKey(strOr("netInfoSizePreset", current.netInfoSizePreset)).key,
            netInfoExpanded = boolOr("netInfoExpanded", current.netInfoExpanded),
            netInfoPinned = boolOr("netInfoPinned", current.netInfoPinned),
            netInfoCornerMode = NetInfoCornerMode.fromKey(strOr("netInfoCornerMode", current.netInfoCornerMode)).key,

            resourceRankingEnabled = boolOr("resourceRankingEnabled", current.resourceRankingEnabled),
            rankingWeightScreenTimeA = doubleOr("rankingWeightScreenTimeA", current.rankingWeightScreenTimeA, 0.0),
            rankingWeightEnergyB = doubleOr("rankingWeightEnergyB", current.rankingWeightEnergyB, 0.0),
            rankingWeightMobileDataC = doubleOr("rankingWeightMobileDataC", current.rankingWeightMobileDataC, 0.0),
            rankingWeightWifiDataD = doubleOr("rankingWeightWifiDataD", current.rankingWeightWifiDataD, 0.0),
            rankingMultiplierE = doubleOr("rankingMultiplierE", current.rankingMultiplierE, 0.0),
            rankingActiveProfileId = strOr("rankingActiveProfileId", current.rankingActiveProfileId).trim(),
            rankingProfilesJson = strOr("rankingProfilesJson", current.rankingProfilesJson),
            rankingMinOnBatteryMinutes = intOr("rankingMinOnBatteryMinutes", current.rankingMinOnBatteryMinutes, 0, 120),

            alertExcessiveScreenTimeMin = intOr("alertExcessiveScreenTimeMin", current.alertExcessiveScreenTimeMin, 1, 1440),
            alertHighAppUsageMin = intOr("alertHighAppUsageMin", current.alertHighAppUsageMin, 1, 1440),
            alertHighBatteryTempC = floatOr("alertHighBatteryTempC", current.alertHighBatteryTempC, 25f, 80f),
            alertUnusualDischargeEnabled = boolOr("alertUnusualDischargeEnabled", current.alertUnusualDischargeEnabled),
            alertMonitoringInterruptionEnabled = boolOr("alertMonitoringInterruptionEnabled", current.alertMonitoringInterruptionEnabled),
            alertPermissionRevocationEnabled = boolOr("alertPermissionRevocationEnabled", current.alertPermissionRevocationEnabled),
            alertHighDataEnabled = boolOr("alertHighDataEnabled", current.alertHighDataEnabled),
            alertScreenTimeEnabled = boolOr("alertScreenTimeEnabled", current.alertScreenTimeEnabled),
            alertTempEnabled = boolOr("alertTempEnabled", current.alertTempEnabled),

            screenTimeDisplayMode = displayMode,
            includePreInstallHistory = boolOr("includePreInstallHistory", current.includePreInstallHistory),
            hideSystemAppsScreenTime = boolOr("hideSystemAppsScreenTime", current.hideSystemAppsScreenTime),
            lastRecoveryEpochMs = maxOf(current.lastRecoveryEpochMs, longOr("lastRecoveryEpochMs", current.lastRecoveryEpochMs, 0L)),
            lastRecoverySummary = strOr("lastRecoverySummary", current.lastRecoverySummary).ifBlank { current.lastRecoverySummary },
            lastRecoveryEarliestEventMs = listOf(
                current.lastRecoveryEarliestEventMs,
                longOr("lastRecoveryEarliestEventMs", 0L, 0L)
            ).filter { it > 0L }.minOrNull() ?: 0L,

            // Preserve device-local maintenance metadata
            lastAggregationEpochMs = current.lastAggregationEpochMs,
            lastBackupEpochMs = maxOf(current.lastBackupEpochMs, json.optLong("lastBackupEpochMs", 0L)),
            lastCleanupEpochMs = current.lastCleanupEpochMs,
            lastCleanupDeletedRows = current.lastCleanupDeletedRows,
            screenTimeRepairV6Done = current.screenTimeRepairV6Done,
            sealedUntilEpochMs = current.sealedUntilEpochMs,
            sealInitialSanitizeDone = current.sealInitialSanitizeDone
        )

        return DecodedSettingsResult(
            merged = merged,
            keysApplied = applied,
            settingsVersion = version
        )
    }
}
