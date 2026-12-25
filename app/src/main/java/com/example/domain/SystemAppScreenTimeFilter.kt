package com.example.domain

import com.example.data.db.AppDailyRecordRow
import com.example.data.db.AppUsageSummaryRow
import com.example.monitoring.InputMethodFilter

/**
 * Shared filter for hiding legitimate system apps (Settings, System Launcher, Package Installer,
 * SystemUI, Permission Controller, OEM system services, etc.) from screen-time totals, rankings,
 * and charts when [hideSystemApps] is enabled (default ON).
 *
 * Preinstalled user-facing apps that Android OEMs often ship with `FLAG_SYSTEM` (e.g. YouTube,
 * Chrome, Gmail, Maps, Photos, Play Store, Camera, Phone, Messages, Clock, Calculator, Gallery,
 * Notes, Files) remain visible so Supreme ON's screen time matches Android/Xiaomi Digital Wellbeing.
 *
 * Underlying Room database rows, battery mAh, energy, and network attribution are never altered.
 */
object SystemAppScreenTimeFilter {

    private val EXPLICIT_SYSTEM_PACKAGES = setOf(
        "android",
        "system.os",
        "system.tethering",
        "system.removed",
        "com.android.systemui",
        "com.android.settings",
        "com.android.settings.intelligence",
        "com.xiaomi.misettings",
        "com.miui.settings",
        "com.samsung.android.settings",
        "com.oplus.settings",
        "com.oneplus.settings",
        "com.coloros.safecenter",
        "com.miui.home",
        "com.mi.android.globallauncher",
        "com.google.android.apps.nexuslauncher",
        "com.android.launcher",
        "com.android.launcher2",
        "com.android.launcher3",
        "com.sec.android.app.launcher",
        "com.huawei.android.launcher",
        "com.oppo.launcher",
        "com.oneplus.launcher",
        "com.realme.launcher",
        "com.vivo.launcher",
        "com.motorola.launcher3",
        "com.transsion.hilauncher",
        "com.transsion.XOSLauncher",
        "com.lge.launcher3",
        "com.sonymobile.home",
        "com.nothing.launcher",
        "com.asus.launcher",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.miui.packageinstaller",
        "com.miui.global.packageinstaller",
        "com.samsung.android.packageinstaller",
        "com.oplus.packageinstaller",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.miui.permissioncontroller",
        "com.android.intentresolver",
        "com.android.keychain",
        "com.android.certinstaller",
        "com.android.vpndialogs",
        "com.android.captiveportallogin",
        "com.google.android.captiveportallogin",
        "com.android.companiondevicemanager",
        "com.android.credentialmanager",
        "com.android.shell",
        "com.android.wallpapercropper",
        "com.android.documentsui",
        "com.google.android.documentsui",
        "com.android.printspooler",
        "com.android.bips",
        "com.android.storagemanager",
        "com.android.managedprovisioning",
        "com.android.emergency",
        "com.android.simappdialog",
        "com.android.stk",
        "com.android.nfc",
        "com.android.bluetooth",
        "com.android.server.telecom",
        "com.google.android.gms",
        "com.google.android.gsf",
        "com.google.android.setupwizard",
        "com.google.android.ext.services",
        "com.google.android.ext.shared",
        "com.google.android.modulemetadata",
        "com.google.android.tts",
        "com.miui.securitycenter",
        "com.miui.securityadd",
        "com.miui.powerkeeper",
        "com.miui.aod",
        "com.miui.notification",
        "com.miui.daemon",
        "com.miui.analytics",
        "com.miui.freeform",
        "com.miui.touchassistant",
        "com.miui.screenshot",
        "com.miui.miwallpaper",
        "com.miui.backup",
        "com.miui.cloudservice",
        "com.xiaomi.joyose",
        "com.xiaomi.finddevice",
        "com.xiaomi.account",
        "com.xiaomi.xmsf",
        "com.xiaomi.powerchecker",
        "com.xiaomi.barrage"
    )

    private val EXPLICIT_SYSTEM_PREFIXES = listOf(
        "system.uid.",
        "com.android.systemui.",
        "com.android.launcher",
        "com.android.internal.",
        "com.android.providers.",
        "com.android.server.",
        "com.android.wallpaper",
        "com.android.networkstack",
        "com.google.android.networkstack",
        "com.google.android.overlay.",
        "com.miui.systemui"
    )

    /**
     * Preinstalled user-facing apps that Android/OEM ROMs frequently flag with `FLAG_SYSTEM` or
     * `FLAG_UPDATED_SYSTEM_APP`, yet Digital Wellbeing & system screen-time charts still count.
     */
    private val USER_FACING_PREINSTALLED_ALLOWLIST = setOf(
        "com.google.android.youtube",
        "com.google.android.apps.youtube.music",
        "com.android.chrome",
        "com.google.android.gm",
        "com.google.android.apps.maps",
        "com.google.android.apps.photos",
        "com.google.android.apps.docs",
        "com.google.android.apps.tachyon",
        "com.google.android.apps.meetings",
        "com.google.android.apps.messaging",
        "com.google.android.googlequicksearchbox",
        "com.android.vending",
        "com.google.android.calendar",
        "com.google.android.contacts",
        "com.google.android.dialer",
        "com.android.dialer",
        "com.android.contacts",
        "com.android.mms",
        "com.android.camera",
        "com.android.camera2",
        "com.google.android.GoogleCamera",
        "com.miui.gallery",
        "com.miui.calculator",
        "com.miui.notes",
        "com.miui.weather2",
        "com.miui.player",
        "com.miui.videoplayer",
        "com.miui.compass",
        "com.mi.globalbrowser",
        "com.android.browser",
        "com.android.deskclock",
        "com.google.android.deskclock",
        "com.android.calculator2",
        "com.google.android.calculator",
        "com.android.calendar",
        "com.android.soundrecorder",
        "com.android.fileexplorer",
        "com.mi.android.globalFileexplorer",
        "com.google.android.apps.nbu.files",
        "com.sec.android.app.sbrowser",
        "com.sec.android.gallery3d",
        "com.sec.android.app.camera",
        "com.sec.android.app.myfiles",
        "com.sec.android.app.clockpackage",
        "com.sec.android.app.popupcalculator",
        "com.samsung.android.messaging",
        "com.samsung.android.dialer",
        "com.samsung.android.calendar"
    )

    /**
     * Returns true if [packageName] represents a legitimate system app whose screen time should
     * be excluded from displayed screen-time totals, lists, charts, and analyses when
     * [hideSystemApps] is enabled.
     */
    fun shouldHideFromScreenTime(
        packageName: String,
        isSystemApp: Boolean?,
        hideSystemApps: Boolean = true
    ): Boolean {
        if (!hideSystemApps) return false
        if (packageName.isBlank()) return false
        // Keep unattributed screen-on gap bucket visible so missing-event time is not silently dropped.
        if (packageName == InputMethodFilter.UNATTRIBUTED_SCREEN_ON_PACKAGE) return false

        val pkg = packageName.lowercase()
        if (pkg in EXPLICIT_SYSTEM_PACKAGES || EXPLICIT_SYSTEM_PREFIXES.any { pkg.startsWith(it) }) {
            return true
        }
        if (pkg in USER_FACING_PREINSTALLED_ALLOWLIST) {
            return false
        }
        return isSystemApp == true
    }

    /**
     * Safely subtracts hidden system-app foreground screen time from a device/day/hour total,
     * clamping to `[0, totalScreenOnMs]`.
     */
    fun subtractHiddenDuration(totalScreenOnMs: Long, hiddenSystemMs: Long): Long =
        (totalScreenOnMs.coerceAtLeast(0L) - hiddenSystemMs.coerceAtLeast(0L)).coerceAtLeast(0L)

    /**
     * Computes hidden system-app foreground milliseconds grouped by `localDate`.
     */
    fun hiddenSystemMsByDate(
        records: List<AppDailyRecordRow>,
        hideSystemApps: Boolean
    ): Map<String, Long> {
        if (!hideSystemApps || records.isEmpty()) return emptyMap()
        val result = HashMap<String, Long>()
        for (r in records) {
            if (shouldHideFromScreenTime(r.packageName, r.isSystemApp, hideSystemApps = true)) {
                val fg = r.totalForegroundMs.coerceAtLeast(0L)
                if (fg > 0L) {
                    result[r.localDate] = (result[r.localDate] ?: 0L) + fg
                }
            }
        }
        return result
    }

    /**
     * Sums hidden system-app foreground milliseconds across app usage summary rows.
     */
    fun sumHiddenSystemMs(
        rows: List<AppUsageSummaryRow>,
        hideSystemApps: Boolean
    ): Long {
        if (!hideSystemApps || rows.isEmpty()) return 0L
        var sum = 0L
        for (r in rows) {
            if (shouldHideFromScreenTime(r.packageName, r.isSystemApp, hideSystemApps = true)) {
                sum += r.totalForegroundMs.coerceAtLeast(0L)
            }
        }
        return sum
    }

    /**
     * Filters app daily records to exclude hidden system apps for screen-time analytics.
     */
    fun filterAppDailyRecords(
        records: List<AppDailyRecordRow>,
        hideSystemApps: Boolean
    ): List<AppDailyRecordRow> {
        if (!hideSystemApps) return records
        return records.filter { !shouldHideFromScreenTime(it.packageName, it.isSystemApp, hideSystemApps = true) }
    }
}
