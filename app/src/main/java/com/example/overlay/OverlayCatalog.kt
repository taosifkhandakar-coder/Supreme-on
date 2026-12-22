package com.example.overlay

import android.content.Context
import android.graphics.Color
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Runtime status of each independent floating overlay window.
 * Never reports ACTIVE unless the View is genuinely attached to WindowManager.
 */
enum class OverlayStatus(val label: String) {
    OFF("Off"),
    WAITING_FOR_PERMISSIONS("Waiting for permissions"),
    WAITING_FOR_SERVICE("Waiting for service"),
    STARTING("Starting"),
    ACTIVE("Active"),
    RECOVERING("Recovering"),
    FAILED("Failed")
}

enum class TimerTimeFormat(val key: String, val label: String) {
    HH_MM_SS("HH_MM_SS", "HH:MM:SS"),
    HYBRID("HYBRID", "Hybrid (+MM:SS / H:MM)");

    companion object {
        fun fromKey(key: String?): TimerTimeFormat =
            entries.firstOrNull { it.key == key } ?: HH_MM_SS
    }
}

/**
 * Shared 3-option display style for BOTH Floating Information Window and Floating Timer:
 * 1. Value only         (e.g. "85", "320", "2.14", "01:23:45")
 * 2. Value + Unit       (e.g. "85%", "320 mAh", "2.14 W", "01:23:45")
 * 3. Icon + Value + Unit (e.g. "🔋 85%", "📉 320 mAh", "⚡ 2.14 W", "⏱ 01:23:45")
 */
enum class InfoDisplayStyle(val key: String, val label: String) {
    VALUE_ONLY("VALUE_ONLY", "Value only"),
    VALUE_UNIT("VALUE_UNIT", "Value + Unit"),
    ICON_VALUE_UNIT("ICON_VALUE_UNIT", "Icon + Value + Unit");

    companion object {
        fun fromKey(key: String?): InfoDisplayStyle = when (key) {
            VALUE_ONLY.key -> VALUE_ONLY
            VALUE_UNIT.key, "WORDS_VALUE" -> VALUE_UNIT
            ICON_VALUE_UNIT.key, "SYMBOL_VALUE" -> ICON_VALUE_UNIT
            else -> VALUE_UNIT
        }
    }
}

data class FormattedMetricParts(
    val value: String,
    val unit: String = ""
)

object OverlayDisplayFormatter {
    fun format(
        icon: String,
        parts: FormattedMetricParts,
        style: InfoDisplayStyle
    ): String {
        val cleanVal = parts.value.ifBlank { "—" }
        if (cleanVal == "—") {
            return when (style) {
                InfoDisplayStyle.VALUE_ONLY,
                InfoDisplayStyle.VALUE_UNIT -> "—"
                InfoDisplayStyle.ICON_VALUE_UNIT -> if (icon.isNotBlank()) "$icon —" else "—"
            }
        }
        val valueWithUnit = if (parts.unit.isNotEmpty()) "$cleanVal${parts.unit}" else cleanVal
        return when (style) {
            InfoDisplayStyle.VALUE_ONLY -> cleanVal
            InfoDisplayStyle.VALUE_UNIT -> valueWithUnit
            InfoDisplayStyle.ICON_VALUE_UNIT -> if (icon.isNotBlank()) "$icon $valueWithUnit" else valueWithUnit
        }
    }

    fun modePrefix(mode: Int): String = when (mode) {
        1 -> "a"
        2 -> "b"
        3 -> "c"
        else -> "d"
    }

    fun formatTimerRow1(mode: Int, rowText: String): String {
        val prefix = modePrefix(mode)
        val trimmed = rowText.ifBlank { "—" }
        return "$prefix $trimmed"
    }
}

/**
 * All 13 selectable options for Mode 1 and Mode 2 Floating Timer rows (4 independent rows per mode).
 */
enum class TimerRowField(
    val key: String,
    val label: String,
    val icon: String,
    val requiresUsageAccess: Boolean
) {
    DO_NOT_DISPLAY("DO_NOT_DISPLAY", "Do Not Display", "", false),
    SCREEN_TIME_TODAY("SCREEN_TIME_TODAY", "Screen Time Today", "SOT", false),
    CURRENT_APP_USAGE_TODAY("CURRENT_APP_USAGE_TODAY", "Current App Usage Today", "FG", true),
    WHOLE_DEVICE_DISCHARGE_TODAY("WHOLE_DEVICE_DISCHARGE_TODAY", "Whole-Device Discharge Today", "DCG", false),
    CURRENT_APP_BATTERY_TODAY("CURRENT_APP_BATTERY_TODAY", "Current App Battery Today", "BAT", true),
    AVG_TOTAL_POWER_TODAY_SCREEN_ON("AVG_TOTAL_POWER_TODAY_SCREEN_ON", "Average Total Power Today · Screen-On", "W", false),
    CURRENT_APP_AVG_POWER_TODAY("CURRENT_APP_AVG_POWER_TODAY", "Current App Average Power Today", "W", true),
    CURRENT_APP_AVG_POWER_1M("CURRENT_APP_AVG_POWER_1M", "Current App Average Power · Last 1 Minute", "W", true),
    CURRENT_APP_AVG_POWER_5M("CURRENT_APP_AVG_POWER_5M", "Current App Average Power · Last 5 Minutes", "W", true),
    WHOLE_DEVICE_AVG_POWER_1M("WHOLE_DEVICE_AVG_POWER_1M", "Whole-Device Average Power · Last 1 Minute", "W", false),
    WHOLE_DEVICE_AVG_POWER_5M("WHOLE_DEVICE_AVG_POWER_5M", "Whole-Device Average Power · Last 5 Minutes", "W", false),
    EST_SCREEN_ON_REMAINING("EST_SCREEN_ON_REMAINING", "Estimated Screen-On Time Remaining", "TRN", false),
    EST_CURRENT_APP_REMAINING("EST_CURRENT_APP_REMAINING", "Estimated Current-App Time Remaining", "TRN", true);

    companion object {
        fun fromKey(key: String?): TimerRowField =
            entries.firstOrNull { it.key == key } ?: DO_NOT_DISPLAY
    }
}

enum class InfoFieldCategory(val title: String) {
    BATTERY_ELECTRICAL("Battery & Electrical"),
    BATTERY_CONSUMPTION("Battery Consumption"),
    BATTERY_SESSION("Battery Session"),
    SCREEN_TIME_APP("Screen-Time & Application"),
    APP_DEVICE_POWER("Application & Device Power"),
    MAH_METER_AND_PREDICTIONS("mAh Meter & Predictions")
}

/**
 * Complete 33-field catalog for the Floating Information Window.
 * Battery-only fields never require Usage Access.
 */
enum class InfoWindowField(
    val key: String,
    val label: String,
    val shortWord: String,
    val symbol: String,
    val category: InfoFieldCategory,
    val requiresUsageAccess: Boolean
) {
    // 1. Battery and electrical information (8)
    BATTERY_PCT("BATTERY_PCT", "Battery percentage", "Battery", "BAT", InfoFieldCategory.BATTERY_ELECTRICAL, false),
    REMAINING_CHARGE_MAH("REMAINING_CHARGE_MAH", "Remaining charge (mAh)", "Remaining", "BAT", InfoFieldCategory.BATTERY_ELECTRICAL, false),
    CURRENT_MA("CURRENT_MA", "Current (mAh)", "Current", "mA", InfoFieldCategory.BATTERY_ELECTRICAL, false),
    VOLTAGE_V("VOLTAGE_V", "Voltage (V)", "Voltage", "V", InfoFieldCategory.BATTERY_ELECTRICAL, false),
    CURRENT_POWER_W("CURRENT_POWER_W", "Current power (W)", "Power", "W", InfoFieldCategory.BATTERY_ELECTRICAL, false),
    BATTERY_TEMP_C("BATTERY_TEMP_C", "Battery temperature", "Temp", "°C", InfoFieldCategory.BATTERY_ELECTRICAL, false),
    CHARGING_STATUS("CHARGING_STATUS", "Charging status", "Status", "CHG", InfoFieldCategory.BATTERY_ELECTRICAL, false),
    SCREEN_STATE("SCREEN_STATE", "Screen state", "Screen", "SOT", InfoFieldCategory.BATTERY_ELECTRICAL, false),

    // 2. Battery consumption information (5)
    ON_BATTERY_TIME("ON_BATTERY_TIME", "On-battery time", "On-bat", "DCG", InfoFieldCategory.BATTERY_CONSUMPTION, true),
    ATTRIBUTED_BATTERY_TODAY_MAH("ATTRIBUTED_BATTERY_TODAY_MAH", "Attributed battery today (mAh)", "App mAh", "BAT", InfoFieldCategory.BATTERY_CONSUMPTION, true),
    DEVICE_DISCHARGE_TODAY_MAH("DEVICE_DISCHARGE_TODAY_MAH", "Device discharge today (mAh)", "Dev mAh", "DCG", InfoFieldCategory.BATTERY_CONSUMPTION, false),
    ENERGY_CONSUMPTION_TODAY_J("ENERGY_CONSUMPTION_TODAY_J", "Energy consumption today (J)", "Energy", "J", InfoFieldCategory.BATTERY_CONSUMPTION, false),
    AVG_CURRENT_TODAY_MA("AVG_CURRENT_TODAY_MA", "Average current today (mAh)", "Avg mAh", "mA", InfoFieldCategory.BATTERY_CONSUMPTION, true),

    // 3. Battery session information (4)
    SESSION_DELTA_MAH("SESSION_DELTA_MAH", "Session charge/discharge (mAh)", "Session", "BAT", InfoFieldCategory.BATTERY_SESSION, false),
    SESSION_AVG_RATE_MAH_H("SESSION_AVG_RATE_MAH_H", "Average session rate (mAh/h)", "Sess rate", "%/h", InfoFieldCategory.BATTERY_SESSION, false),
    SESSION_AVG_POWER_W("SESSION_AVG_POWER_W", "Average session power (W)", "Sess W", "W", InfoFieldCategory.BATTERY_SESSION, false),
    SESSION_AVG_SCREEN_ON_POWER_W("SESSION_AVG_SCREEN_ON_POWER_W", "Average session on-screen power (W)", "Sess on W", "W", InfoFieldCategory.BATTERY_SESSION, false),

    // 4. Screen-time and application information (5)
    SCREEN_TIME_TODAY("SCREEN_TIME_TODAY", "Screen time today", "SOT", "SOT", InfoFieldCategory.SCREEN_TIME_APP, false),
    CURRENT_APP_USAGE_TODAY("CURRENT_APP_USAGE_TODAY", "Current app usage today", "App today", "FG", InfoFieldCategory.SCREEN_TIME_APP, true),
    CURRENT_APP_SESSION("CURRENT_APP_SESSION", "Current app session", "App sess", "FG", InfoFieldCategory.SCREEN_TIME_APP, true),
    CURRENT_APP_NAME("CURRENT_APP_NAME", "Current app name", "App", "FG", InfoFieldCategory.SCREEN_TIME_APP, true),
    CURRENT_APP_BATTERY_TODAY_MAH("CURRENT_APP_BATTERY_TODAY_MAH", "Current app battery today (mAh)", "App bat", "BAT", InfoFieldCategory.SCREEN_TIME_APP, true),

    // 5. Application and device power information (7)
    CURRENT_APP_AVG_POWER_TODAY_W("CURRENT_APP_AVG_POWER_TODAY_W", "Current app average power today (W)", "App W", "W", InfoFieldCategory.APP_DEVICE_POWER, true),
    CURRENT_APP_AVG_POWER_ALL_TIME_W("CURRENT_APP_AVG_POWER_ALL_TIME_W", "Current app average power all time (W)", "App all W", "W", InfoFieldCategory.APP_DEVICE_POWER, true),
    AVG_TOTAL_POWER_TODAY_SCREEN_ON_W("AVG_TOTAL_POWER_TODAY_SCREEN_ON_W", "Average total power today · screen-on (W)", "On W", "W", InfoFieldCategory.APP_DEVICE_POWER, false),
    CURRENT_APP_AVG_POWER_1M_W("CURRENT_APP_AVG_POWER_1M_W", "Current app average power · last 1 minute (W)", "App 1m W", "W", InfoFieldCategory.APP_DEVICE_POWER, true),
    CURRENT_APP_AVG_POWER_5M_W("CURRENT_APP_AVG_POWER_5M_W", "Current app average power · last 5 minutes (W)", "App 5m W", "W", InfoFieldCategory.APP_DEVICE_POWER, true),
    WHOLE_DEVICE_AVG_POWER_1M_W("WHOLE_DEVICE_AVG_POWER_1M_W", "Whole-device average power · last 1 minute (W)", "Dev 1m W", "W", InfoFieldCategory.APP_DEVICE_POWER, false),
    WHOLE_DEVICE_AVG_POWER_5M_W("WHOLE_DEVICE_AVG_POWER_5M_W", "Whole-device average power · last 5 minutes (W)", "Dev 5m W", "W", InfoFieldCategory.APP_DEVICE_POWER, false),

    // 6. Normalized mAh Meter & Runtime Predictions (4)
    MAH_METER_SCREEN_ON_TIME("MAH_METER_SCREEN_ON_TIME", "mAh Meter normalized screen-on time", "M4 SOT", "SOT", InfoFieldCategory.MAH_METER_AND_PREDICTIONS, false),
    MAH_METER_ATTRIBUTED_MAH("MAH_METER_ATTRIBUTED_MAH", "mAh Meter normalized app-attributed battery", "M4 mAh", "BAT", InfoFieldCategory.MAH_METER_AND_PREDICTIONS, true),
    EST_SCREEN_ON_TIME_REMAINING("EST_SCREEN_ON_TIME_REMAINING", "Estimated screen-on time remaining", "Rem SOT", "TRN", InfoFieldCategory.MAH_METER_AND_PREDICTIONS, false),
    EST_CURRENT_APP_TIME_REMAINING("EST_CURRENT_APP_TIME_REMAINING", "Estimated current-app time remaining", "App rem", "TRN", InfoFieldCategory.MAH_METER_AND_PREDICTIONS, true);

    companion object {
        val DEFAULT_SELECTED_KEYS: List<String> = listOf(
            BATTERY_PCT.key,
            REMAINING_CHARGE_MAH.key,
            CURRENT_MA.key,
            VOLTAGE_V.key,
            CURRENT_POWER_W.key,
            BATTERY_TEMP_C.key,
            CHARGING_STATUS.key
        )

        fun fromKey(key: String): InfoWindowField? = entries.firstOrNull { it.key == key }

        fun parseSelectedCsv(csv: String): List<InfoWindowField> {
            val parsed = csv.split(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .mapNotNull { fromKey(it) }
                .distinct()
            return parsed
        }
    }
}

enum class NetInfoSizePreset(
    val key: String,
    val label: String,
    val widthDp: Int,
    val textSizeSp: Float
) {
    COMPACT("COMPACT", "Compact", widthDp = 166, textSizeSp = 10.5f),
    NORMAL("NORMAL", "Normal", widthDp = 216, textSizeSp = 11.5f),
    LARGE("LARGE", "Large", widthDp = 276, textSizeSp = 12.5f),
    CUSTOM("CUSTOM", "Custom", widthDp = 216, textSizeSp = 11.5f);

    companion object {
        val SELECTABLE: List<NetInfoSizePreset> = listOf(COMPACT, NORMAL, LARGE)
        fun fromKey(key: String?): NetInfoSizePreset =
            entries.firstOrNull { it.key == key } ?: NORMAL
    }
}

enum class NetInfoCornerMode(val key: String, val label: String, val shortLabel: String) {
    FREE("FREE", "Free Drag", "Free"),
    TOP_LEFT("TOP_LEFT", "Top-Left", "TL"),
    TOP_RIGHT("TOP_RIGHT", "Top-Right", "TR"),
    BOTTOM_LEFT("BOTTOM_LEFT", "Bottom-Left", "BL"),
    BOTTOM_RIGHT("BOTTOM_RIGHT", "Bottom-Right", "BR");

    companion object {
        fun fromKey(key: String?): NetInfoCornerMode =
            entries.firstOrNull { it.key == key } ?: FREE
    }
}

/**
 * Selectable elements for the glassmorphic Floating Live Network Info Window
 * configured from the Live Network tab.
 */
enum class LiveNetworkInfoField(
    val key: String,
    val label: String,
    val icon: String
) {
    CONNECTION_TYPE("CONNECTION_TYPE", "Connection", "NET"),
    INSTANT_SPEED("INSTANT_SPEED", "Live Speed (↓ & ↑)", "NET"),
    INSTANT_DOWNLOAD("INSTANT_DOWNLOAD", "Download Speed", "↓"),
    INSTANT_UPLOAD("INSTANT_UPLOAD", "Upload Speed", "↑"),
    SESSION_TOTAL_DATA("SESSION_TOTAL_DATA", "Session Total Data", "NET"),
    SESSION_TIMER("SESSION_TIMER", "Session Timer", "SOT"),
    SESSION_PEAK_SPEED("SESSION_PEAK_SPEED", "Session Peaks", "PK"),
    MINI_SPARKLINE("MINI_SPARKLINE", "Mini Sparkline", "NET"),
    AVG_SPEED("AVG_SPEED", "Window Avg Speed", "AVG"),
    WINDOW_TRANSFERRED("WINDOW_TRANSFERRED", "Window Data", "NET"),
    SIGNAL_STRENGTH("SIGNAL_STRENGTH", "Signal Strength", "SIG"),
    NETWORK_TECH("NETWORK_TECH", "Band / SSID / Tech", "RAD"),
    TODAY_DATA_USED("TODAY_DATA_USED", "Today's Total Data", "NET");

    companion object {
        val DEFAULT_SELECTED_KEYS: List<String> = listOf(
            CONNECTION_TYPE.key,
            INSTANT_SPEED.key,
            SIGNAL_STRENGTH.key,
            SESSION_TOTAL_DATA.key,
            SESSION_TIMER.key,
            MINI_SPARKLINE.key,
            SESSION_PEAK_SPEED.key
        )

        fun fromKey(key: String): LiveNetworkInfoField? =
            entries.firstOrNull { it.key == key }

        fun parseSelectedCsv(csv: String): List<LiveNetworkInfoField> {
            return csv.split(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .mapNotNull { fromKey(it) }
                .distinct()
        }
    }
}

object OverlayColorUtils {
    val PRESET_TEXT_COLORS: List<String> = listOf(
        "#EFF6FF", "#00E5FF", "#34D399", "#FBBF24", "#FB7185", "#C084FC", "#FFFFFF", "#0F172A"
    )
    val PRESET_BG_COLORS: List<String> = listOf(
        "#0C1A26", "#05070A", "#111827", "#1E1B4B", "#052E16", "#2D0A14", "#1F2937", "#F8FAFC"
    )

    private val hexRegex = Regex("^#([0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})$")

    fun isValidHexColor(hex: String): Boolean = hexRegex.matches(hex.trim())

    fun parseColorSafe(hex: String, fallback: Int): Int {
        val clean = hex.trim()
        if (!isValidHexColor(clean)) return fallback
        return try {
            Color.parseColor(clean)
        } catch (_: Exception) {
            fallback
        }
    }
}

object OverlayPositionCalculator {
    /**
     * Resolves (x, y) pixel coordinates for the Floating Information Window strictly inside
     * the safe display region `[safeMinX..safeMaxX] x [safeMinY..safeMaxY]`.
     * - Manual mode uses X%/Y% (0..100) across safe available space.
     * - Automatic 4-Corner Shift cycles 0=BR (100%,100%) -> 1=TR (100%,0%) -> 2=TL (0%,0%) -> 3=BL (0%,100%)
     *   aligned cleanly to the safe inner corners so it never covers the status bar, cutout, or navigation bar.
     */
    fun computeInfoWindowTargetPx(
        screenWidthPx: Int,
        screenHeightPx: Int,
        windowWidthPx: Int,
        windowHeightPx: Int,
        autoCornerShift: Boolean,
        currentCorner: Int,
        manualPosXPct: Int,
        manualPosYPct: Int,
        safeMinX: Int = 0,
        safeMinY: Int = 0,
        safeMaxX: Int = screenWidthPx,
        safeMaxY: Int = screenHeightPx
    ): Pair<Int, Int> {
        val minX = safeMinX.coerceAtLeast(0)
        val minY = safeMinY.coerceAtLeast(0)
        val maxStartX = (safeMaxX - windowWidthPx).coerceAtLeast(minX)
        val maxStartY = (safeMaxY - windowHeightPx).coerceAtLeast(minY)
        val availX = (maxStartX - minX).coerceAtLeast(0)
        val availY = (maxStartY - minY).coerceAtLeast(0)
        val (xPct, yPct) = if (autoCornerShift) {
            when (currentCorner.coerceIn(0, 3)) {
                0 -> 100 to 100 // Bottom-Right (safe)
                1 -> 100 to 0   // Top-Right (safe)
                2 -> 0 to 0     // Top-Left (safe)
                else -> 0 to 100 // Bottom-Left (safe)
            }
        } else {
            manualPosXPct.coerceIn(0, 100) to manualPosYPct.coerceIn(0, 100)
        }
        val x = (minX + (availX * xPct) / 100).coerceIn(minX, maxStartX)
        val y = (minY + (availY * yPct) / 100).coerceIn(minY, maxStartY)
        return x to y
    }

    fun computeNetInfoCornerTargetPx(
        screenWidthPx: Int,
        screenHeightPx: Int,
        windowWidthPx: Int,
        windowHeightPx: Int,
        cornerMode: NetInfoCornerMode,
        edgeMarginX: Int,
        topMarginY: Int,
        bottomMarginY: Int,
        safeMinX: Int = 0,
        safeMaxX: Int = screenWidthPx
    ): Pair<Int, Int>? {
        if (cornerMode == NetInfoCornerMode.FREE) return null
        val maxX = (safeMaxX - windowWidthPx - edgeMarginX).coerceAtLeast(safeMinX)
        val maxY = (screenHeightPx - windowHeightPx - bottomMarginY).coerceAtLeast(topMarginY)
        val minX = (safeMinX + edgeMarginX).coerceAtMost(maxX)
        val minY = topMarginY.coerceAtMost(maxY)
        return when (cornerMode) {
            NetInfoCornerMode.TOP_LEFT -> minX to minY
            NetInfoCornerMode.TOP_RIGHT -> maxX to minY
            NetInfoCornerMode.BOTTOM_LEFT -> minX to maxY
            NetInfoCornerMode.BOTTOM_RIGHT -> maxX to maxY
            NetInfoCornerMode.FREE -> null
        }
    }
}

/**
 * Persistent crash-isolation diagnostics logger stored in app-private storage (`overlay_diagnostics.log`).
 */
object OverlayDiagnosticsLogger {
    private const val FILE_NAME = "overlay_diagnostics.log"
    private const val MAX_BYTES = 64 * 1024L
    private val fileLock = Any()
    private val executor = java.util.concurrent.Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "overlay-diag-logger").apply { isDaemon = true }
    }

    fun recordFailure(context: Context, overlay: String, stage: String, throwable: Throwable) {
        val appCtx = context.applicationContext
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        val stack = sw.toString()
        val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
        val line = "[$ts] [$overlay] stage=$stage error=${throwable.javaClass.simpleName}: ${throwable.message}\n$stack\n"
        try {
            executor.execute { writeLineLocked(appCtx, line) }
        } catch (_: Throwable) {
        }
    }

    fun recordEvent(context: Context, overlay: String, stage: String, detail: String) {
        val appCtx = context.applicationContext
        val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
        val line = "[$ts] [$overlay] stage=$stage $detail\n"
        try {
            executor.execute { writeLineLocked(appCtx, line) }
        } catch (_: Throwable) {
        }
    }

    private fun writeLineLocked(context: Context, line: String) {
        synchronized(fileLock) {
            try {
                val file = File(context.filesDir, FILE_NAME)
                if (file.exists() && file.length() > MAX_BYTES) {
                    val tail = file.readText().takeLast((MAX_BYTES / 2).toInt())
                    file.writeText(tail)
                }
                file.appendText(line)
            } catch (_: Exception) {
            }
        }
    }
}
