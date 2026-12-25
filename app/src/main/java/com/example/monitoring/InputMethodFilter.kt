package com.example.monitoring

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import java.util.Locale

/**
 * Authoritative IME / Soft Keyboard detector.
 * Dynamically discovers every installed & enabled Android InputMethodService package
 * (Gboard, Samsung Honeyboard, SwiftKey, Xiaomi/MIUI/HyperOS IMEs, Sogou, Baidu, FlorisBoard,
 * HeliBoard, OpenBoard, AnySoftKeyboard, etc.) so keyboard interaction is NEVER attributed
 * as foreground screen-on time, sessions, or battery consumption.
 */
object InputMethodFilter {

    private const val CACHE_TTL_MS = 60_000L

    @Volatile
    private var cachedImePackages: Set<String> = emptySet()

    @Volatile
    private var lastRefreshEpochMs: Long = 0L

    @Volatile
    private var observedImePackages: Set<String> = emptySet()

    private val knownKeyboardPackages: Set<String> = setOf(
        "com.google.android.inputmethod.latin",
        "com.google.android.inputmethod.japanese",
        "com.google.android.inputmethod.korean",
        "com.google.android.inputmethod.pinyin",
        "com.google.android.apps.inputmethod.hindi",
        "com.android.inputmethod.latin",
        "com.android.inputmethod.pinyin",
        "com.samsung.android.honeyboard",
        "com.sec.android.inputmethod",
        "com.touchtype.swiftkey",
        "com.touchtype.swiftkey.beta",
        "com.miui.inputmethod",
        "com.sohu.inputmethod.sogou",
        "com.sohu.inputmethod.sogou.xiaomi",
        "com.sohu.inputmethod.sogouoem",
        "com.baidu.input",
        "com.baidu.input_mi",
        "com.baidu.input_huawei",
        "com.iflytek.inputmethod",
        "com.iflytek.inputmethod.miui",
        "com.tencent.qqpinyin",
        "com.huawei.ohos.inputmethod",
        "com.celldroid.ime",
        "dev.patrickgold.florisboard",
        "dev.patrickgold.florisboard.beta",
        "helium314.keyboard",
        "org.dslul.openboard.inputmethod.latin",
        "com.menny.android.anysoftkeyboard",
        "org.pocketworkstation.pckeyboard",
        "com.syntellia.fleksy.keyboard",
        "com.jb.emoji.gokeyboard",
        "com.emoji.keyboard.touchpal",
        "com.qisiemoji.inputmethod",
        "com.kikaoem.qisiemoji.inputmethod",
        "com.facemoji.lite.xiaomi",
        "com.yandex.android.keyboard",
        "com.grammarly.android.keyboard",
        "com.gamelounge.chroomakeyboard",
        "com.nuance.swype.dtc",
        "rkr.simplekeyboard.inputmethod",
        "juloo.keyboard2",
        "io.github.visnkmr.bapl"
    )

    private val keyboardPackageTokens: List<String> = listOf(
        ".inputmethod",
        "inputmethod.",
        ".honeyboard",
        ".swiftkey",
        ".florisboard",
        ".openboard",
        ".heliboard",
        ".anysoftkeyboard",
        ".gboard",
        ".sogou",
        ".touchpal",
        ".facemoji",
        ".simplekeyboard",
        ".softkeyboard"
    )

    fun registerObservedImePackage(packageName: String?) {
        val pkg = packageName?.trim()?.takeIf { it.isNotEmpty() } ?: return
        if (pkg in observedImePackages) return
        if (pkg in ignoredSystemOverlayPackages || matchesLauncherHeuristic(pkg)) return
        observedImePackages = observedImePackages + pkg
    }

    fun isKeyboardPackage(context: Context, packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return false
        val pkg = packageName.trim()
        if (pkg in knownKeyboardPackages || pkg in observedImePackages) return true

        val imeSet = getInstalledImePackages(context)
        if (pkg in imeSet) return true

        return matchesKeyboardHeuristic(pkg)
    }

    /** Pure package-name check usable in unit tests without Android Context. */
    fun matchesKeyboardHeuristic(packageName: String): Boolean {
        val trimmed = packageName.trim()
        if (trimmed in observedImePackages) return true
        val lower = trimmed.lowercase(Locale.US)
        if (lower in knownKeyboardPackages) return true
        if (keyboardPackageTokens.any { lower.contains(it) }) return true
        // Match segments like ".ime", ".ime.foo", ".keyboard", ".keyboard.foo"
        val segments = lower.split('.')
        if (segments.any { it == "ime" || it == "inputmethod" || it == "keyboard" || it == "softkeyboard" }) {
            return true
        }
        return false
    }

    fun getInstalledImePackages(context: Context): Set<String> {
        val now = System.currentTimeMillis()
        if (cachedImePackages.isNotEmpty() && (now - lastRefreshEpochMs) < CACHE_TTL_MS) {
            return cachedImePackages
        }
        val discovered = mutableSetOf<String>()

        // 1. InputMethodManager enabled & installed lists
        runCatching {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.inputMethodList?.forEach { info ->
                info.packageName?.takeIf { it.isNotBlank() }?.let(discovered::add)
            }
            imm?.enabledInputMethodList?.forEach { info ->
                info.packageName?.takeIf { it.isNotBlank() }?.let(discovered::add)
            }
        }

        // 2. Current default IME from Settings.Secure (works even when package visibility is strict)
        runCatching {
            val defaultIme = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.DEFAULT_INPUT_METHOD
            )
            if (!defaultIme.isNullOrBlank()) {
                val pkg = defaultIme.substringBefore('/')
                if (pkg.isNotBlank()) discovered.add(pkg)
            }
        }

        // 3. Query services declaring android.view.InputMethod intent filter
        runCatching {
            val pm = context.packageManager
            val intent = Intent("android.view.InputMethod")
            val resolves = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentServices(intent, PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentServices(intent, 0)
            }
            resolves.forEach { ri ->
                ri.serviceInfo?.packageName?.takeIf { it.isNotBlank() }?.let(discovered::add)
            }
        }

        cachedImePackages = discovered
        lastRefreshEpochMs = now
        return discovered
    }

    @Volatile
    private var cachedLauncherPackages: Set<String> = emptySet()

    @Volatile
    private var lastLauncherRefreshEpochMs: Long = 0L

    private val ignoredSystemOverlayPackages: Set<String> = setOf(
        "com.android.systemui",
        "android",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.samsung.android.app.cocktailbarservice",
        "com.miui.freeform",
        "com.miui.securitycenter.overlay",
        "com.qti.phone",
        "com.qualcomm.qti.telephonyservice",
        "com.miui.daemon",
        "com.xiaomi.joyose"
    )

    private val transientOverlayClassTokens: List<String> = listOf(
        "inputmethod",
        "softinputwindow",
        "toast",
        "popupwindow",
        "volumedialog",
        "statusbar",
        "navigationbar",
        "notificationshade",
        "pipmenuactivity",
        "freeformmenu",
        "screenshot"
    )

    private val knownLauncherTokens: List<String> = listOf(
        "launcher",
        "trebuchet",
        "miui.home",
        "sec.android.app.launcher",
        "nexuslauncher",
        "quickstep",
        "oneplus.launcher",
        "oppo.launcher",
        "realme.launcher",
        "huawei.android.launcher",
        "hihonor.android.launcher",
        "vivo.launcher",
        "bbk.launcher",
        "transsion.hilauncher",
        "transsion.xoslauncher"
    )

    const val UNATTRIBUTED_SCREEN_ON_PACKAGE = "system.unknown"
    const val UNATTRIBUTED_SCREEN_ON_LABEL = "System / Unknown"

    /**
     * Packages that represent transient Android system chrome (status bar, nav bar,
     * notification shade, volume overlay, permission popups) or headless system daemons
     * rather than a foreground app.
     */
    fun isIgnoredSystemUiPackage(packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return true
        return packageName.trim() in ignoredSystemOverlayPackages
    }

    /**
     * True when a package must NEVER be credited with recovered or aggregated foreground
     * screen time or sessions (transient System UI overlays and headless daemons).
     * Legitimate launchers (e.g. `com.miui.home`) and the explicit [UNATTRIBUTED_SCREEN_ON_PACKAGE]
     * category return false. Network bytes for these packages are NOT discarded.
     */
    fun isInvalidRecoveredForegroundPackage(packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return true
        val pkg = packageName.trim()
        if (pkg == UNATTRIBUTED_SCREEN_ON_PACKAGE) return false
        if (matchesLauncherHeuristic(pkg)) return false
        return pkg in ignoredSystemOverlayPackages
    }

    fun ignoredSystemOverlayPackagesSet(): Set<String> = ignoredSystemOverlayPackages

    fun isTransientOverlayClassName(className: String?): Boolean {
        if (className.isNullOrBlank()) return false
        val lower = className.lowercase(Locale.US)
        return transientOverlayClassTokens.any { lower.contains(it) }
    }

    fun isLauncherPackage(context: Context, packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return false
        val pkg = packageName.trim()
        if (pkg in getInstalledLauncherPackages(context)) return true
        return matchesLauncherHeuristic(pkg)
    }

    /** Pure package-name check usable in unit tests without Android Context. */
    fun matchesLauncherHeuristic(packageName: String): Boolean {
        val lower = packageName.lowercase(Locale.US)
        return knownLauncherTokens.any { lower.contains(it) }
    }

    fun getInstalledLauncherPackages(context: Context): Set<String> {
        val now = System.currentTimeMillis()
        if (cachedLauncherPackages.isNotEmpty() && (now - lastLauncherRefreshEpochMs) < CACHE_TTL_MS) {
            return cachedLauncherPackages
        }
        val discovered = mutableSetOf<String>()
        runCatching {
            val pm = context.packageManager
            val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val resolves = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(homeIntent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
            }
            resolves.forEach { ri ->
                ri.activityInfo?.packageName?.takeIf { it.isNotBlank() }?.let(discovered::add)
            }
            val allResolves = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(homeIntent, PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(homeIntent, 0)
            }
            allResolves.forEach { ri ->
                ri.activityInfo?.packageName?.takeIf { it.isNotBlank() }?.let(discovered::add)
            }
        }
        cachedLauncherPackages = discovered
        lastLauncherRefreshEpochMs = now
        return discovered
    }
}
