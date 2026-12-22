package com.example.ui.theme

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.DeveloperBoard
import androidx.compose.material.icons.filled.DeviceThermostat
import androidx.compose.material.icons.filled.ElectricBolt
import androidx.compose.material.icons.filled.ElectricMeter
import androidx.compose.material.icons.filled.ElectricalServices
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Leaderboard
import androidx.compose.material.icons.filled.LockClock
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Power
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.SettingsInputAntenna
import androidx.compose.material.icons.filled.SettingsSuggest
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Canonical telemetry & analytics categories across Supreme ON.
 * Every category owns exactly one permanent Symbol, Vector Icon, and Theme-Resolved Color.
 */
enum class CategoryId {
    SCREEN_ON,
    SCREEN_OFF,
    APP_FOREGROUND,
    BATTERY_CHARGING,
    DISCHARGING,
    BATTERY_USED,
    TRUE_BATTERY,
    BATTERY_HEALTH,
    VOLTAGE,
    CURRENT,
    POWER,
    ENERGY,
    DRAIN_RATE,
    TEMPERATURE,
    WIFI,
    MOBILE,
    NETWORK_TOTAL,
    DOWNLOAD,
    UPLOAD,
    SIGNAL,
    USB,
    WIRED_POWER,
    WIRELESS,
    BLUETOOTH,
    CPU,
    GPU,
    WAKELOCK,
    RADIO,
    DISPLAY,
    SYSTEM_OS,
    RANKING_SCORE,
    AVERAGE,
    PEAK,
    LOW_ZERO,
    TREND,
    WARNING,
    CRITICAL,
    UNALLOCATED
}

@Immutable
data class CategoryVisual(
    val id: CategoryId,
    val displayName: String,
    val symbol: String,
    val icon: ImageVector,
    val description: String,
    val unit: String? = null,
    val colorSelector: (TelemetryColors) -> Color
) {
    fun color(tc: TelemetryColors): Color = colorSelector(tc)
}

enum class LegendContext(val routeKey: String) {
    HOME("tab_home"),
    USAGE_BY_APP("tab_usage"),
    USAGE_BY_DATE("tab_usage"),
    USAGE_24H_PATTERN("tab_usage"),
    USAGE_INSIGHTS("tab_usage"),
    USAGE_RANKING("tab_usage"),
    WEEKLY_OVERVIEW("tab_weekly"),
    WEEKLY_WEEKDAYS("tab_weekly"),
    WEEKLY_DISTRIBUTION("tab_weekly"),
    WEEKLY_COMPARE("tab_weekly"),
    BATTERY_LIVE("tab_battery"),
    BATTERY_CYCLES("tab_battery"),
    BATTERY_HISTORY("tab_battery"),
    BATTERY_HEALTH("tab_battery"),
    BATTERY_BY_APP("tab_battery"),
    BATTERY_TRUE_BATTERY("tab_battery"),
    NETWORK_OVERVIEW("tab_network"),
    NETWORK_LIVE_SPEED("tab_network"),
    NETWORK_LIVE_APPS("tab_network"),
    NETWORK_HISTORY("tab_network"),
    NETWORK_SIGNAL("tab_network"),
    DEVICES("tab_devices"),
    SETTINGS("tab_settings"),
    APP_DETAIL_OVERVIEW("sub_app_detail"),
    APP_DETAIL_INSIGHTS("sub_app_detail"),
    APP_DETAIL_HISTORY("sub_app_detail"),
    BATTERY_SESSION_DETAIL("sub_battery_session"),
    NETWORK_SESSION_DETAIL("sub_network_session"),
    CATEGORY_LEADERBOARD("sub_category_leaderboard"),
    PERMISSION_WIZARD("wizard")
}

@Immutable
data class LegendNote(
    val title: String,
    val detail: String
)

@Immutable
data class LegendScreenSpec(
    val context: LegendContext,
    val screenTitle: String,
    val summary: String,
    val categories: List<CategoryId>,
    val notes: List<LegendNote> = emptyList()
)

object CategoryRegistry {

    val allVisuals: List<CategoryVisual> = listOf(
        CategoryVisual(
            id = CategoryId.SCREEN_ON,
            displayName = "Screen-On Time",
            symbol = "SOT",
            icon = Icons.Filled.Schedule,
            description = "Active display-on time tracked continuously by foreground sessions.",
            unit = "hh:mm:ss",
            colorSelector = { it.cyan }
        ),
        CategoryVisual(
            id = CategoryId.SCREEN_OFF,
            displayName = "Screen-Off Time",
            symbol = "OFF",
            icon = Icons.Filled.DarkMode,
            description = "Standby and screen-off duration while the device sleeps or runs background tasks.",
            unit = "hh:mm:ss",
            colorSelector = { it.screenOff }
        ),
        CategoryVisual(
            id = CategoryId.APP_FOREGROUND,
            displayName = "Foreground & Sessions",
            symbol = "FG",
            icon = Icons.Filled.Apps,
            description = "Focus-attributed foreground app duration, launches, and visible sessions.",
            unit = "count / time",
            colorSelector = { it.appForeground }
        ),
        CategoryVisual(
            id = CategoryId.BATTERY_CHARGING,
            displayName = "Charging",
            symbol = "CHG",
            icon = Icons.Filled.BatteryChargingFull,
            description = "Energy flowing into the battery during plugged-in or wireless charging.",
            unit = "mAh / %",
            colorSelector = { it.emerald }
        ),
        CategoryVisual(
            id = CategoryId.DISCHARGING,
            displayName = "Discharging / Drain",
            symbol = "DCG",
            icon = Icons.Filled.BatteryAlert,
            description = "Battery depletion on battery power across whole device or active sessions.",
            unit = "mAh / %",
            colorSelector = { it.coral }
        ),
        CategoryVisual(
            id = CategoryId.BATTERY_USED,
            displayName = "Battery Used",
            symbol = "BAT",
            icon = Icons.Filled.BatteryStd,
            description = "Focus-attributed battery charge consumed by apps and system workloads.",
            unit = "mAh",
            colorSelector = { it.amber }
        ),
        CategoryVisual(
            id = CategoryId.TRUE_BATTERY,
            displayName = "True Hardware Battery",
            symbol = "TRU",
            icon = Icons.Filled.Verified,
            description = "Hardware battery attribution from Shizuku / dumpsys batterystats isolating UIDs.",
            unit = "mAh",
            colorSelector = { it.trueBattery }
        ),
        CategoryVisual(
            id = CategoryId.BATTERY_HEALTH,
            displayName = "Battery Health & Capacity",
            symbol = "HLT",
            icon = Icons.Filled.Favorite,
            description = "Estimated full-charge capacity compared against factory design capacity.",
            unit = "% / mAh",
            colorSelector = { it.emerald }
        ),
        CategoryVisual(
            id = CategoryId.VOLTAGE,
            displayName = "Voltage",
            symbol = "V",
            icon = Icons.Filled.ElectricalServices,
            description = "Instant or session-average battery cell terminal voltage.",
            unit = "V",
            colorSelector = { it.voltage }
        ),
        CategoryVisual(
            id = CategoryId.CURRENT,
            displayName = "Current",
            symbol = "mA",
            icon = Icons.Filled.ElectricMeter,
            description = "Instantaneous or averaged electric current entering or leaving the cell.",
            unit = "mA",
            colorSelector = { it.current }
        ),
        CategoryVisual(
            id = CategoryId.POWER,
            displayName = "Power",
            symbol = "W",
            icon = Icons.Filled.Bolt,
            description = "Electrical power draw or charging throughput calculated from current × voltage.",
            unit = "W",
            colorSelector = { it.power }
        ),
        CategoryVisual(
            id = CategoryId.ENERGY,
            displayName = "Energy",
            symbol = "J",
            icon = Icons.Filled.ElectricBolt,
            description = "Cumulative electrical work consumed or delivered over time.",
            unit = "J / kJ / Wh",
            colorSelector = { it.amber }
        ),
        CategoryVisual(
            id = CategoryId.DRAIN_RATE,
            displayName = "Drain / Charge Rate",
            symbol = "%/h",
            icon = Icons.Filled.Speed,
            description = "Hourly battery percentage velocity or mAh-per-hour consumption speed.",
            unit = "%/h · mAh/h",
            colorSelector = { it.coral }
        ),
        CategoryVisual(
            id = CategoryId.TEMPERATURE,
            displayName = "Temperature",
            symbol = "°C",
            icon = Icons.Filled.DeviceThermostat,
            description = "Battery thermistor temperature reading.",
            unit = "°C",
            colorSelector = { it.temperature }
        ),
        CategoryVisual(
            id = CategoryId.WIFI,
            displayName = "Wi-Fi",
            symbol = "WiFi",
            icon = Icons.Filled.Wifi,
            description = "Wireless LAN data transfer, link metrics, and radio utilization.",
            unit = "MB / GB",
            colorSelector = { it.wifi }
        ),
        CategoryVisual(
            id = CategoryId.MOBILE,
            displayName = "Mobile Data",
            symbol = "MOB",
            icon = Icons.Filled.CellTower,
            description = "Cellular (4G / 5G / LTE) network data consumption and carrier metrics.",
            unit = "MB / GB",
            colorSelector = { it.mobile }
        ),
        CategoryVisual(
            id = CategoryId.NETWORK_TOTAL,
            displayName = "Combined Network",
            symbol = "NET",
            icon = Icons.Filled.DataUsage,
            description = "Combined Wi-Fi plus Mobile data volume across apps or sessions.",
            unit = "MB / GB",
            colorSelector = { it.networkTotal }
        ),
        CategoryVisual(
            id = CategoryId.DOWNLOAD,
            displayName = "Download",
            symbol = "↓",
            icon = Icons.Filled.ArrowDownward,
            description = "Incoming network traffic rate and total received (RX) volume.",
            unit = "KB/s · MB",
            colorSelector = { it.download }
        ),
        CategoryVisual(
            id = CategoryId.UPLOAD,
            displayName = "Upload",
            symbol = "↑",
            icon = Icons.Filled.ArrowUpward,
            description = "Outgoing network traffic rate and total transmitted (TX) volume.",
            unit = "KB/s · MB",
            colorSelector = { it.upload }
        ),
        CategoryVisual(
            id = CategoryId.SIGNAL,
            displayName = "Signal Strength",
            symbol = "SIG",
            icon = Icons.Filled.SignalCellularAlt,
            description = "Live Wi-Fi RSSI or cellular dBm reception strength and band quality.",
            unit = "dBm / %",
            colorSelector = { it.networkTotal }
        ),
        CategoryVisual(
            id = CategoryId.USB,
            displayName = "USB & OTG",
            symbol = "USB",
            icon = Icons.Filled.Usb,
            description = "Connected USB host peripherals, DACs, storage, and port attachment sessions.",
            unit = "devices / time",
            colorSelector = { it.usb }
        ),
        CategoryVisual(
            id = CategoryId.WIRED_POWER,
            displayName = "Wired AC / USB Power",
            symbol = "PWR",
            icon = Icons.Filled.Power,
            description = "Wall adapter or USB-C PD wired charging power source.",
            unit = "W / mA",
            colorSelector = { it.emerald }
        ),
        CategoryVisual(
            id = CategoryId.WIRELESS,
            displayName = "Wireless Power",
            symbol = "WLS",
            icon = Icons.Filled.Sensors,
            description = "Inductive / wireless charging pad delivery and session telemetry.",
            unit = "W / mA",
            colorSelector = { it.amber }
        ),
        CategoryVisual(
            id = CategoryId.BLUETOOTH,
            displayName = "Bluetooth",
            symbol = "BT",
            icon = Icons.Filled.Bluetooth,
            description = "Bluetooth peripheral radio and audio power contribution.",
            unit = "mAh",
            colorSelector = { it.bluetooth }
        ),
        CategoryVisual(
            id = CategoryId.CPU,
            displayName = "CPU",
            symbol = "CPU",
            icon = Icons.Filled.Memory,
            description = "Processor execution cycles attributed to an app or system UID.",
            unit = "mAh",
            colorSelector = { it.appForeground }
        ),
        CategoryVisual(
            id = CategoryId.GPU,
            displayName = "GPU",
            symbol = "GPU",
            icon = Icons.Filled.DeveloperBoard,
            description = "Graphics rendering and compositor power attribution.",
            unit = "mAh",
            colorSelector = { it.emerald }
        ),
        CategoryVisual(
            id = CategoryId.WAKELOCK,
            displayName = "Wakelock",
            symbol = "WLK",
            icon = Icons.Filled.LockClock,
            description = "Background partial wakelock and job scheduling energy.",
            unit = "mAh / time",
            colorSelector = { it.amber }
        ),
        CategoryVisual(
            id = CategoryId.RADIO,
            displayName = "Radio",
            symbol = "RAD",
            icon = Icons.Filled.SettingsInputAntenna,
            description = "Modem and Wi-Fi transceiver power used by an application.",
            unit = "mAh",
            colorSelector = { it.networkTotal }
        ),
        CategoryVisual(
            id = CategoryId.DISPLAY,
            displayName = "Display Hardware",
            symbol = "DSP",
            icon = Icons.Filled.BrightnessHigh,
            description = "Screen panel backlight / OLED emission power isolated from per-app totals.",
            unit = "mAh",
            colorSelector = { it.cyan }
        ),
        CategoryVisual(
            id = CategoryId.SYSTEM_OS,
            displayName = "OS & System",
            symbol = "SYS",
            icon = Icons.Filled.SettingsSuggest,
            description = "Kernel and Android system UID (< 10000) services isolated from user apps.",
            unit = "mAh",
            colorSelector = { it.emerald }
        ),
        CategoryVisual(
            id = CategoryId.RANKING_SCORE,
            displayName = "Impact Score",
            symbol = "PTS",
            icon = Icons.Filled.Leaderboard,
            description = "Weighted composite score across screen time, battery drain, network, and launches.",
            unit = "pts",
            colorSelector = { it.appForeground }
        ),
        CategoryVisual(
            id = CategoryId.AVERAGE,
            displayName = "Average",
            symbol = "AVG",
            icon = Icons.AutoMirrored.Filled.ShowChart,
            description = "Rolling daily, active-day, or multi-week mean baseline.",
            unit = "avg",
            colorSelector = { it.cyan }
        ),
        CategoryVisual(
            id = CategoryId.PEAK,
            displayName = "Peak",
            symbol = "PK",
            icon = Icons.AutoMirrored.Filled.TrendingUp,
            description = "Highest observed value or heaviest usage interval in the selected range.",
            unit = "max",
            colorSelector = { it.amber }
        ),
        CategoryVisual(
            id = CategoryId.LOW_ZERO,
            displayName = "Zero / Minimal",
            symbol = "ZERO",
            icon = Icons.Filled.CheckCircle,
            description = "Days or intervals with zero or minimal recorded drain/usage.",
            unit = "min",
            colorSelector = { it.emerald }
        ),
        CategoryVisual(
            id = CategoryId.TREND,
            displayName = "Trend & Forecast",
            symbol = "TRN",
            icon = Icons.Filled.Timeline,
            description = "Time-series trajectory, moving average, or predictive health curve.",
            unit = "curve",
            colorSelector = { it.cyan }
        ),
        CategoryVisual(
            id = CategoryId.WARNING,
            displayName = "Warning / Restricted",
            symbol = "WRN",
            icon = Icons.Filled.WarningAmber,
            description = "Partial attribution, thermal/wear advisory, or missing optional permission.",
            unit = "notice",
            colorSelector = { it.amber }
        ),
        CategoryVisual(
            id = CategoryId.CRITICAL,
            displayName = "Critical / Missed",
            symbol = "CRT",
            icon = Icons.Filled.ErrorOutline,
            description = "Missing/unrecorded day, required permission missing, or heavy drain alert.",
            unit = "alert",
            colorSelector = { it.coral }
        ),
        CategoryVisual(
            id = CategoryId.UNALLOCATED,
            displayName = "Unallocated / Unknown",
            symbol = "UNK",
            icon = Icons.Filled.HelpOutline,
            description = "Residual unattributable battery delta, future dates, or unavailable sensor metrics.",
            unit = "mAh / —",
            colorSelector = { it.textMuted }
        )
    )

    private val byId: Map<CategoryId, CategoryVisual> = allVisuals.associateBy { it.id }

    fun get(id: CategoryId): CategoryVisual = byId.getValue(id)

    fun legendSpecFor(context: LegendContext): LegendScreenSpec = when (context) {
        LegendContext.HOME -> LegendScreenSpec(
            context = context,
            screenTitle = "Home Overview",
            summary = "Live device state, daily activity totals, focus-attributed top apps, and runtime predictions.",
            categories = listOf(
                CategoryId.SCREEN_ON,
                CategoryId.SCREEN_OFF,
                CategoryId.BATTERY_CHARGING,
                CategoryId.DISCHARGING,
                CategoryId.BATTERY_USED,
                CategoryId.POWER,
                CategoryId.CURRENT,
                CategoryId.VOLTAGE,
                CategoryId.TEMPERATURE,
                CategoryId.WIFI,
                CategoryId.MOBILE,
                CategoryId.NETWORK_TOTAL,
                CategoryId.APP_FOREGROUND,
                CategoryId.USB
            ),
            notes = listOf(
                LegendNote(
                    "Floating Overlays",
                    "Timer and Info overlays mirror these compact symbols (SOT, FG, DCG, CHG, BAT, °C, V, mA, W, WiFi, MOB, ↓, ↑)."
                )
            )
        )

        LegendContext.USAGE_BY_APP -> LegendScreenSpec(
            context = context,
            screenTitle = "Usage · By App",
            summary = "Focus-attributed per-app breakdown across screen time, mAh, True Battery, energy, power, and network.",
            categories = listOf(
                CategoryId.SCREEN_ON,
                CategoryId.APP_FOREGROUND,
                CategoryId.BATTERY_USED,
                CategoryId.TRUE_BATTERY,
                CategoryId.DRAIN_RATE,
                CategoryId.ENERGY,
                CategoryId.POWER,
                CategoryId.WIFI,
                CategoryId.MOBILE,
                CategoryId.NETWORK_TOTAL,
                CategoryId.RANKING_SCORE
            ),
            notes = listOf(
                LegendNote(
                    "Top-5 Stacked Bar",
                    "Uses rank colors (#1 SOT cyan, #2 BAT amber, #3 CHG emerald, #4 MOB violet, #5 DCG coral) in the distribution strip."
                )
            )
        )

        LegendContext.USAGE_BY_DATE -> LegendScreenSpec(
            context = context,
            screenTitle = "Usage · By Date",
            summary = "Calendar-day usage breakdown showing daily screen time, app battery drain, and network traffic.",
            categories = listOf(
                CategoryId.SCREEN_ON,
                CategoryId.APP_FOREGROUND,
                CategoryId.BATTERY_USED,
                CategoryId.TRUE_BATTERY,
                CategoryId.ENERGY,
                CategoryId.WIFI,
                CategoryId.MOBILE,
                CategoryId.NETWORK_TOTAL
            )
        )

        LegendContext.USAGE_24H_PATTERN -> LegendScreenSpec(
            context = context,
            screenTitle = "Usage · 24h Pattern",
            summary = "24-hour slot heatmap & cumulative threshold analytics across foreground time, battery, and network.",
            categories = listOf(
                CategoryId.SCREEN_ON,
                CategoryId.BATTERY_USED,
                CategoryId.NETWORK_TOTAL,
                CategoryId.APP_FOREGROUND,
                CategoryId.PEAK,
                CategoryId.AVERAGE,
                CategoryId.LOW_ZERO
            )
        )

        LegendContext.USAGE_INSIGHTS -> LegendScreenSpec(
            context = context,
            screenTitle = "Usage · Insights",
            summary = "Behavioral highlights, peak hours, top resource consumers, and comparative efficiency metrics.",
            categories = listOf(
                CategoryId.SCREEN_ON,
                CategoryId.BATTERY_USED,
                CategoryId.POWER,
                CategoryId.DRAIN_RATE,
                CategoryId.NETWORK_TOTAL,
                CategoryId.WIFI,
                CategoryId.MOBILE,
                CategoryId.PEAK,
                CategoryId.AVERAGE,
                CategoryId.TREND
            )
        )

        LegendContext.USAGE_RANKING -> LegendScreenSpec(
            context = context,
            screenTitle = "Usage · Ranking",
            summary = "Weighted resource impact scores (PTS) ranking applications across all telemetry dimensions.",
            categories = listOf(
                CategoryId.RANKING_SCORE,
                CategoryId.SCREEN_ON,
                CategoryId.BATTERY_USED,
                CategoryId.NETWORK_TOTAL,
                CategoryId.POWER,
                CategoryId.APP_FOREGROUND
            )
        )

        LegendContext.WEEKLY_OVERVIEW -> LegendScreenSpec(
            context = context,
            screenTitle = "Weekly · Overview",
            summary = "Longitudinal weekly screen-on trends, 4w/8w/12w moving averages, and compliance targets.",
            categories = listOf(
                CategoryId.SCREEN_ON,
                CategoryId.AVERAGE,
                CategoryId.PEAK,
                CategoryId.TREND,
                CategoryId.LOW_ZERO,
                CategoryId.CRITICAL,
                CategoryId.UNALLOCATED
            ),
            notes = listOf(
                LegendNote(
                    "Chart Markers",
                    "Peak days appear in Amber (PK), Recorded days in Cyan (SOT), Zero-usage days in Emerald (ZERO), Missed days in Coral (CRT), and Future days muted (UNK)."
                )
            )
        )

        LegendContext.WEEKLY_WEEKDAYS -> LegendScreenSpec(
            context = context,
            screenTitle = "Weekly · Weekdays",
            summary = "Monday–Sunday comparative averages, variance bands, and heaviest weekday identification.",
            categories = listOf(
                CategoryId.SCREEN_ON,
                CategoryId.AVERAGE,
                CategoryId.PEAK,
                CategoryId.LOW_ZERO
            )
        )

        LegendContext.WEEKLY_DISTRIBUTION -> LegendScreenSpec(
            context = context,
            screenTitle = "Weekly · Distribution",
            summary = "Daily usage duration buckets (0–1h through 12h+) and cumulative threshold counts.",
            categories = listOf(
                CategoryId.SCREEN_ON,
                CategoryId.LOW_ZERO,
                CategoryId.PEAK,
                CategoryId.CRITICAL
            )
        )

        LegendContext.WEEKLY_COMPARE -> LegendScreenSpec(
            context = context,
            screenTitle = "Weekly · Compare",
            summary = "Week-over-week delta comparison, streak tracking, and pace projections.",
            categories = listOf(
                CategoryId.SCREEN_ON,
                CategoryId.TREND,
                CategoryId.AVERAGE,
                CategoryId.PEAK,
                CategoryId.BATTERY_CHARGING,
                CategoryId.CRITICAL
            )
        )

        LegendContext.BATTERY_LIVE -> LegendScreenSpec(
            context = context,
            screenTitle = "Battery · Live",
            summary = "Real-time battery current, voltage, power, thermal state, charge/discharge split, and attribution.",
            categories = listOf(
                CategoryId.BATTERY_CHARGING,
                CategoryId.DISCHARGING,
                CategoryId.SCREEN_ON,
                CategoryId.SCREEN_OFF,
                CategoryId.CURRENT,
                CategoryId.VOLTAGE,
                CategoryId.POWER,
                CategoryId.ENERGY,
                CategoryId.TEMPERATURE,
                CategoryId.DRAIN_RATE,
                CategoryId.BATTERY_USED,
                CategoryId.UNALLOCATED
            )
        )

        LegendContext.BATTERY_CYCLES -> LegendScreenSpec(
            context = context,
            screenTitle = "Battery · Cycles",
            summary = "Charge/discharge session history cards and equivalent full-cycle accumulation.",
            categories = listOf(
                CategoryId.BATTERY_CHARGING,
                CategoryId.DISCHARGING,
                CategoryId.SCREEN_ON,
                CategoryId.SCREEN_OFF,
                CategoryId.POWER,
                CategoryId.ENERGY,
                CategoryId.TEMPERATURE,
                CategoryId.DRAIN_RATE
            )
        )

        LegendContext.BATTERY_HISTORY -> LegendScreenSpec(
            context = context,
            screenTitle = "Battery · History",
            summary = "Recorded battery level, current, power, and temperature time-series traces.",
            categories = listOf(
                CategoryId.TREND,
                CategoryId.BATTERY_CHARGING,
                CategoryId.DISCHARGING,
                CategoryId.CURRENT,
                CategoryId.POWER,
                CategoryId.TEMPERATURE
            )
        )

        LegendContext.BATTERY_HEALTH -> LegendScreenSpec(
            context = context,
            screenTitle = "Battery · Health",
            summary = "Estimated cell capacity, long-term degradation trajectory, and 80% health ETA.",
            categories = listOf(
                CategoryId.BATTERY_HEALTH,
                CategoryId.TREND,
                CategoryId.BATTERY_CHARGING,
                CategoryId.WARNING,
                CategoryId.CRITICAL
            )
        )

        LegendContext.BATTERY_BY_APP -> LegendScreenSpec(
            context = context,
            screenTitle = "Battery · By App",
            summary = "Per-application battery drain, normalized mAh meter metrics, and hardware drain velocity.",
            categories = listOf(
                CategoryId.BATTERY_USED,
                CategoryId.SCREEN_ON,
                CategoryId.DRAIN_RATE,
                CategoryId.POWER,
                CategoryId.ENERGY,
                CategoryId.WIFI,
                CategoryId.MOBILE
            )
        )

        LegendContext.BATTERY_TRUE_BATTERY -> LegendScreenSpec(
            context = context,
            screenTitle = "Battery · True Use",
            summary = "Shizuku / ADB hardware battery attribution splitting CPU, GPU, radio, wakelocks, display, and OS.",
            categories = listOf(
                CategoryId.TRUE_BATTERY,
                CategoryId.BATTERY_USED,
                CategoryId.APP_FOREGROUND,
                CategoryId.CPU,
                CategoryId.GPU,
                CategoryId.RADIO,
                CategoryId.WAKELOCK,
                CategoryId.DISPLAY,
                CategoryId.SYSTEM_OS,
                CategoryId.UNALLOCATED,
                CategoryId.TREND
            )
        )

        LegendContext.NETWORK_OVERVIEW -> LegendScreenSpec(
            context = context,
            screenTitle = "Network · Overview",
            summary = "Combined and transport-split data volume across Wi-Fi, Mobile, Download, Upload, and Signal.",
            categories = listOf(
                CategoryId.NETWORK_TOTAL,
                CategoryId.WIFI,
                CategoryId.MOBILE,
                CategoryId.DOWNLOAD,
                CategoryId.UPLOAD,
                CategoryId.SIGNAL,
                CategoryId.APP_FOREGROUND
            )
        )

        LegendContext.NETWORK_LIVE_SPEED -> LegendScreenSpec(
            context = context,
            screenTitle = "Network · Live Monitor",
            summary = "Real-time download/upload throughput, interval samples, smart grouping, and floating net info.",
            categories = listOf(
                CategoryId.DOWNLOAD,
                CategoryId.UPLOAD,
                CategoryId.WIFI,
                CategoryId.MOBILE,
                CategoryId.NETWORK_TOTAL,
                CategoryId.SIGNAL,
                CategoryId.AVERAGE,
                CategoryId.PEAK
            )
        )

        LegendContext.NETWORK_LIVE_APPS -> LegendScreenSpec(
            context = context,
            screenTitle = "Network · Live Apps",
            summary = "Per-application Wi-Fi, Mobile, download, upload, and foreground vs background data usage.",
            categories = listOf(
                CategoryId.NETWORK_TOTAL,
                CategoryId.WIFI,
                CategoryId.MOBILE,
                CategoryId.DOWNLOAD,
                CategoryId.UPLOAD,
                CategoryId.APP_FOREGROUND
            )
        )

        LegendContext.NETWORK_HISTORY -> LegendScreenSpec(
            context = context,
            screenTitle = "Network · History",
            summary = "Saved 24h-capped network monitoring sessions with minute buckets and top consumer breakdowns.",
            categories = listOf(
                CategoryId.NETWORK_TOTAL,
                CategoryId.WIFI,
                CategoryId.MOBILE,
                CategoryId.DOWNLOAD,
                CategoryId.UPLOAD,
                CategoryId.PEAK
            )
        )

        LegendContext.NETWORK_SIGNAL -> LegendScreenSpec(
            context = context,
            screenTitle = "Network · Signal",
            summary = "Wireless link strength (dBm), carrier technology, channel frequency, and link speed diagnostics.",
            categories = listOf(
                CategoryId.SIGNAL,
                CategoryId.WIFI,
                CategoryId.MOBILE,
                CategoryId.DOWNLOAD,
                CategoryId.UPLOAD,
                CategoryId.WARNING,
                CategoryId.CRITICAL
            )
        )

        LegendContext.DEVICES -> LegendScreenSpec(
            context = context,
            screenTitle = "Devices & Peripherals",
            summary = "USB host attachments, wired AC/USB power sources, wireless pads, and peripheral sessions.",
            categories = listOf(
                CategoryId.USB,
                CategoryId.WIRED_POWER,
                CategoryId.WIRELESS,
                CategoryId.BATTERY_CHARGING,
                CategoryId.BLUETOOTH,
                CategoryId.CURRENT,
                CategoryId.POWER
            )
        )

        LegendContext.SETTINGS -> LegendScreenSpec(
            context = context,
            screenTitle = "Settings & Monitoring",
            summary = "Theme palette, permission/Shizuku status, floating overlay styling, and backup engine controls.",
            categories = listOf(
                CategoryId.BATTERY_CHARGING,
                CategoryId.WARNING,
                CategoryId.CRITICAL,
                CategoryId.TRUE_BATTERY,
                CategoryId.WIFI,
                CategoryId.USB
            )
        )

        LegendContext.APP_DETAIL_OVERVIEW -> LegendScreenSpec(
            context = context,
            screenTitle = "App Detail · Overview",
            summary = "Focus-attributed usage, mAh drain, True Hardware Battery, network splits, and hourly pattern.",
            categories = listOf(
                CategoryId.SCREEN_ON,
                CategoryId.APP_FOREGROUND,
                CategoryId.BATTERY_USED,
                CategoryId.TRUE_BATTERY,
                CategoryId.ENERGY,
                CategoryId.POWER,
                CategoryId.DRAIN_RATE,
                CategoryId.WIFI,
                CategoryId.MOBILE,
                CategoryId.NETWORK_TOTAL,
                CategoryId.DOWNLOAD,
                CategoryId.UPLOAD
            )
        )

        LegendContext.APP_DETAIL_INSIGHTS -> LegendScreenSpec(
            context = context,
            screenTitle = "App Detail · Insights",
            summary = "App duration bands, cumulative usage thresholds, efficiency metrics, and rank positions.",
            categories = listOf(
                CategoryId.SCREEN_ON,
                CategoryId.BATTERY_USED,
                CategoryId.NETWORK_TOTAL,
                CategoryId.POWER,
                CategoryId.DRAIN_RATE,
                CategoryId.RANKING_SCORE,
                CategoryId.PEAK,
                CategoryId.WARNING
            )
        )

        LegendContext.APP_DETAIL_HISTORY -> LegendScreenSpec(
            context = context,
            screenTitle = "App Detail · History",
            summary = "Daily chronological log of focus screen time, battery consumption, launches, and data volume.",
            categories = listOf(
                CategoryId.SCREEN_ON,
                CategoryId.APP_FOREGROUND,
                CategoryId.BATTERY_USED,
                CategoryId.WIFI,
                CategoryId.MOBILE,
                CategoryId.NETWORK_TOTAL
            )
        )

        LegendContext.BATTERY_SESSION_DETAIL -> LegendScreenSpec(
            context = context,
            screenTitle = "Battery Session Detail",
            summary = "Session electrical curve, screen-on vs screen-off split, and per-app drain during this cycle.",
            categories = listOf(
                CategoryId.BATTERY_CHARGING,
                CategoryId.DISCHARGING,
                CategoryId.SCREEN_ON,
                CategoryId.SCREEN_OFF,
                CategoryId.CURRENT,
                CategoryId.VOLTAGE,
                CategoryId.POWER,
                CategoryId.ENERGY,
                CategoryId.TEMPERATURE,
                CategoryId.DRAIN_RATE,
                CategoryId.BATTERY_USED
            )
        )

        LegendContext.NETWORK_SESSION_DETAIL -> LegendScreenSpec(
            context = context,
            screenTitle = "Network Session Detail",
            summary = "Recorded session throughput profile, bucket intervals, and top data-consuming applications.",
            categories = listOf(
                CategoryId.NETWORK_TOTAL,
                CategoryId.WIFI,
                CategoryId.MOBILE,
                CategoryId.DOWNLOAD,
                CategoryId.UPLOAD,
                CategoryId.AVERAGE,
                CategoryId.PEAK,
                CategoryId.APP_FOREGROUND
            )
        )

        LegendContext.CATEGORY_LEADERBOARD -> LegendScreenSpec(
            context = context,
            screenTitle = "Category Leaderboard",
            summary = "Ranked application leaderboard filtered by a single standardized telemetry metric.",
            categories = listOf(
                CategoryId.RANKING_SCORE,
                CategoryId.SCREEN_ON,
                CategoryId.BATTERY_USED,
                CategoryId.TRUE_BATTERY,
                CategoryId.POWER,
                CategoryId.ENERGY,
                CategoryId.DRAIN_RATE,
                CategoryId.NETWORK_TOTAL,
                CategoryId.WIFI,
                CategoryId.MOBILE,
                CategoryId.APP_FOREGROUND
            )
        )

        LegendContext.PERMISSION_WIZARD -> LegendScreenSpec(
            context = context,
            screenTitle = "Setup & Permissions",
            summary = "Grant status indicators for Usage Access, Accessibility Focus, Battery Stats / Shizuku, and Overlays.",
            categories = listOf(
                CategoryId.BATTERY_CHARGING,
                CategoryId.WARNING,
                CategoryId.CRITICAL,
                CategoryId.TRUE_BATTERY,
                CategoryId.APP_FOREGROUND
            )
        )
    }
}
