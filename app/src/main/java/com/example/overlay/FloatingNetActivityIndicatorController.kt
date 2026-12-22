package com.example.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Choreographer
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.example.R
import com.example.domain.MonitoringSessionStatus
import com.example.monitoring.AdvancedNetworkMonitor
import com.example.monitoring.LiveTelemetryBus
import com.example.monitoring.NetworkAndUsageStatsReader
import com.example.monitoring.PermissionChecker
import java.util.ArrayDeque
import java.util.Calendar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Low-overhead, hardware-accelerated Floating Network Activity Indicator controller.
 *
 * Key guarantees:
 * - Single shared Choreographer frame loop throttled cleanly to a consistent 30 FPS (~33.3 ms step)
 *   driving all active floating pills simultaneously (smooth, jitter-free, ~75% fewer GPU wakeups
 *   on 120Hz OLED panels compared to per-pill 120Hz ValueAnimators).
 * - Single transparent touch-through WindowManager host container — detached completely when idle.
 * - ALL selected metrics (`INTERVAL_TOP_APP`, `CURRENT_APP_TODAY`, `TODAY_TOTAL`, `TODAY_MOBILE`,
 *   `SESSION_MOBILE`) float independently using the exact same pill animation on their own
 *   per-metric user-selected intervals (1..60s).
 * - NO text words inside pills — strictly icon + symbol + number/unit only.
 * - Interval byte pills strictly drop noise below [FloatingNetActivityMath.MIN_INTERVAL_PILL_BYTES] (10 KB).
 * - KB values render in green (`#4ADE80`); MB / GB values stay white (`#FFFFFF`).
 * - Tethering (`PKG_TETHERING` / `UID_TETHERING`) renders a dedicated hotspot/tethering icon.
 * - Strictly gated by live network monitor transport toggles (if Wi-Fi monitoring is OFF, Wi-Fi
 *   traffic never activates or wakes the overlay; mobile-only mode runs strictly on mobile data).
 */
class FloatingNetActivityIndicatorController(
    context: Context,
    private val statsReader: NetworkAndUsageStatsReader,
    private val advancedNetworkMonitor: AdvancedNetworkMonitor? = null,
    private val telemetryBus: LiveTelemetryBus? = null
) {
    private val appContext: Context = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val choreographer: Choreographer by lazy { Choreographer.getInstance() }
    private val windowManager: WindowManager? =
        appContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
    private val scope = CoroutineScope(SupervisorJob() + com.example.core.AppDispatchers.io)

    private val metricJobs = mutableMapOf<FloatingNetActivityMetric, Job>()
    @Volatile private var enabled: Boolean = false
    @Volatile private var defaultIntervalSec: Int = FloatingNetActivityMath.DEFAULT_INTERVAL_SEC
    @Volatile private var style: FloatingNetActivityStyle = FloatingNetActivityStyle.CURVED_DRIFT
    @Volatile private var screenOn: Boolean = true
    @Volatile private var wifiMonitorEnabled: Boolean = false
    @Volatile private var mobileMonitorEnabled: Boolean = false
    @Volatile private var selectedMetrics: List<FloatingNetActivityMetric> = listOf(FloatingNetActivityMetric.INTERVAL_TOP_APP)
    @Volatile private var metricsCsv: String = FloatingNetActivityMetric.DEFAULT_SELECTED_KEYS.joinToString(",")
    @Volatile private var metricIntervalsCsv: String = ""

    // Single baseline map for exact per-interval byte deltas (never cumulative daily usage)
    @Volatile private var prevBytesByUid: Map<Int, Long> = emptyMap()

    // Cached current-app today bytes (refreshed on package change or >= 8s TTL, never per frame)
    @Volatile private var cachedAppPkg: String? = null
    @Volatile private var cachedAppDayKey: Int = -1
    @Volatile private var cachedAppTodayBytes: Long = 0L
    @Volatile private var cachedAppRefreshedAtMs: Long = 0L

    // Single shared transparent touch-through host window + pooled floating pills
    private var hostContainer: FrameLayout? = null
    private var hostParams: WindowManager.LayoutParams? = null
    private val pillPool = ArrayDeque<PillHolder>(FloatingNetActivityMath.MAX_CONCURRENT_PILLS)
    private val activePills = ArrayList<PillHolder>(FloatingNetActivityMath.MAX_CONCURRENT_PILLS)
    private var cachedHostWidthPx: Int = 0
    private var cachedHostHeightPx: Int = 0
    private var cachedHostStyle: FloatingNetActivityStyle? = null

    // Single shared 30 FPS Choreographer loop
    private var frameLoopScheduled: Boolean = false
    private var lastDispatchedFrameNanos: Long = 0L
    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            frameLoopScheduled = false
            if (activePills.isEmpty()) {
                lastDispatchedFrameNanos = 0L
                return
            }
            val elapsedSinceLast = frameTimeNanos - lastDispatchedFrameNanos
            if (lastDispatchedFrameNanos == 0L || elapsedSinceLast >= FRAME_THRESHOLD_NS) {
                lastDispatchedFrameNanos = frameTimeNanos
                stepActivePillsOnMainThread(frameTimeNanos)
            }
            if (activePills.isNotEmpty()) {
                frameLoopScheduled = true
                choreographer.postFrameCallback(this)
            } else {
                lastDispatchedFrameNanos = 0L
            }
        }
    }

    // Cached drawable constant state so spawning pills never reallocates GradientDrawables
    private val pillBgConstantState: Drawable.ConstantState? by lazy {
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(18).toFloat()
            setColor(Color.parseColor("#B80D131D"))
            setStroke(dp(1), Color.argb(48, 255, 255, 255))
        }.constantState
    }

    private class PillHolder(
        val root: LinearLayout,
        val icon: ImageView,
        val amount: TextView,
        var startNanos: Long = 0L,
        var usableWidthPx: Float = 1f,
        var usableHeightPx: Float = 1f,
        var pillWidthPx: Float = 1f,
        var pillHeightPx: Float = 1f,
        var safeRightMarginPx: Float = 0f,
        var bottomAnchorOffsetPx: Float = 0f,
        var pillStyle: FloatingNetActivityStyle = FloatingNetActivityStyle.CURVED_DRIFT,
        var lastMeasuredTextLen: Int = -1,
        var lastMeasuredWidthPx: Float = 0f,
        var lastMeasuredHeightPx: Float = 0f
    )

    fun configure(
        enabled: Boolean,
        intervalSec: Int,
        isScreenOn: Boolean,
        styleKey: String = FloatingNetActivityStyle.CURVED_DRIFT.key,
        metricsCsv: String = FloatingNetActivityMetric.DEFAULT_SELECTED_KEYS.joinToString(","),
        metricIntervalsCsv: String = "",
        wifiMonitorEnabled: Boolean = true,
        mobileMonitorEnabled: Boolean = true
    ) {
        val safeSec = intervalSec.coerceIn(
            FloatingNetActivityMath.MIN_INTERVAL_SEC,
            FloatingNetActivityMath.MAX_INTERVAL_SEC
        )
        val nextStyle = FloatingNetActivityStyle.fromKey(styleKey)
        val nextMetrics = FloatingNetActivityMetric.parseSelectedCsv(metricsCsv)
        val nextCsv = FloatingNetActivityMetric.serializeCsv(nextMetrics)
        val changed = this.enabled != enabled ||
            this.defaultIntervalSec != safeSec ||
            this.screenOn != isScreenOn ||
            this.style != nextStyle ||
            this.metricsCsv != nextCsv ||
            this.metricIntervalsCsv != metricIntervalsCsv ||
            this.wifiMonitorEnabled != wifiMonitorEnabled ||
            this.mobileMonitorEnabled != mobileMonitorEnabled

        this.enabled = enabled
        this.defaultIntervalSec = safeSec
        this.screenOn = isScreenOn
        this.style = nextStyle
        this.selectedMetrics = nextMetrics
        this.metricsCsv = nextCsv
        this.metricIntervalsCsv = metricIntervalsCsv
        this.wifiMonitorEnabled = wifiMonitorEnabled
        this.mobileMonitorEnabled = mobileMonitorEnabled
        if (!changed) return

        val anyMonitorEnabled = wifiMonitorEnabled || mobileMonitorEnabled
        if (!enabled || !isScreenOn || !anyMonitorEnabled) {
            stopAllMetricJobs()
            clearAllOnMainThread(removeHost = true)
            if (!enabled || !anyMonitorEnabled) {
                prevBytesByUid = emptyMap()
                cachedAppPkg = null
                cachedAppRefreshedAtMs = 0L
            }
            return
        }

        restartMetricJobs()
    }

    fun onScreenOff() {
        screenOn = false
        stopAllMetricJobs()
        clearAllOnMainThread(removeHost = true)
    }

    fun onScreenOn() {
        screenOn = true
        if (enabled && (wifiMonitorEnabled || mobileMonitorEnabled)) {
            // Re-seed baseline silently on wake so sleep traffic isn't shown as a fake single-interval burst
            prevBytesByUid = emptyMap()
            cachedAppRefreshedAtMs = 0L
            restartMetricJobs()
        }
    }

    fun onConfigurationChanged() {
        clearAllOnMainThread(removeHost = true)
    }

    fun dispose() {
        stopAllMetricJobs()
        clearAllOnMainThread(removeHost = true)
        scope.cancel()
    }

    private fun isActiveTransportAllowed(): Boolean {
        val monitor = advancedNetworkMonitor
        if (monitor != null) {
            val live = monitor.liveStateSnapshot.value
            return FloatingNetActivityMath.shouldAllowSamplingForActiveTransport(
                wifiMonitorEnabled = wifiMonitorEnabled,
                mobileMonitorEnabled = mobileMonitorEnabled,
                hasWifiInternet = live.hasWifiInternet,
                hasMobileInternet = live.hasMobileInternet
            )
        }
        val net = telemetryBus?.network?.value
        val conn = net?.connectionType.orEmpty()
        val hasWifi = conn.contains("Wi-Fi", ignoreCase = true) || conn.contains("Wifi", ignoreCase = true)
        val hasMob = conn.contains("Mobile", ignoreCase = true)
        return FloatingNetActivityMath.shouldAllowSamplingForActiveTransport(
            wifiMonitorEnabled = wifiMonitorEnabled,
            mobileMonitorEnabled = mobileMonitorEnabled,
            hasWifiInternet = hasWifi,
            hasMobileInternet = hasMob
        )
    }

    private fun stopAllMetricJobs() {
        metricJobs.values.forEach { it.cancel() }
        metricJobs.clear()
    }

    private fun restartMetricJobs() {
        stopAllMetricJobs()
        if (!enabled || !screenOn || (!wifiMonitorEnabled && !mobileMonitorEnabled)) return

        val intervals = FloatingNetActivityMetric.parseIntervalsCsv(metricIntervalsCsv, defaultIntervalSec)
        for (metric in selectedMetrics) {
            val sec = (intervals[metric] ?: defaultIntervalSec).coerceIn(
                FloatingNetActivityMath.MIN_INTERVAL_SEC,
                FloatingNetActivityMath.MAX_INTERVAL_SEC
            )
            metricJobs[metric] = scope.launch {
                while (isActive && enabled && screenOn && metric in selectedMetrics) {
                    if (Settings.canDrawOverlays(appContext) && isActiveTransportAllowed()) {
                        runCatching { sampleAndEmitMetric(metric) }
                    } else if (metric == FloatingNetActivityMetric.INTERVAL_TOP_APP) {
                        // Reset baseline when leaving monitored transport so switching back doesn't spike
                        prevBytesByUid = emptyMap()
                    }
                    delay(sec * 1_000L)
                }
            }
        }
    }

    private suspend fun sampleAndEmitMetric(metric: FloatingNetActivityMetric) {
        when (metric) {
            FloatingNetActivityMetric.INTERVAL_TOP_APP -> sampleIntervalTopApp()
            FloatingNetActivityMetric.CURRENT_APP_TODAY -> {
                val fgPkg = telemetryBus?.foreground?.value?.packageName ?: return
                val bytes = resolveCurrentAppTodayBytes(fgPkg)
                if (bytes <= 0L) return
                val icon = resolveIconForPackage(fgPkg)
                emitMetricPill(metric, icon, bytes)
            }
            FloatingNetActivityMetric.TODAY_TOTAL -> {
                val net = telemetryBus?.network?.value ?: return
                val wifiTotal = if (wifiMonitorEnabled) {
                    (net.todayWifiRxBytes ?: 0L).coerceAtLeast(0L) +
                        (net.todayWifiTxBytes ?: 0L).coerceAtLeast(0L)
                } else 0L
                val mobTotal = if (mobileMonitorEnabled) {
                    (net.todayMobileRxBytes ?: 0L).coerceAtLeast(0L) +
                        (net.todayMobileTxBytes ?: 0L).coerceAtLeast(0L)
                } else 0L
                val total = wifiTotal + mobTotal
                if (total <= 0L) return
                val icon = appContext.getDrawable(R.drawable.ic_net_data)
                emitMetricPill(metric, icon, total)
            }
            FloatingNetActivityMetric.TODAY_MOBILE -> {
                if (!mobileMonitorEnabled) return
                val live = advancedNetworkMonitor?.liveStateSnapshot?.value
                val net = telemetryBus?.network?.value
                val mobActive = live?.hasMobileInternet == true ||
                    net?.connectionType?.contains("Mobile", ignoreCase = true) == true
                if (!mobActive) return
                val mobBytes = (net?.todayMobileRxBytes ?: 0L).coerceAtLeast(0L) +
                    (net?.todayMobileTxBytes ?: 0L).coerceAtLeast(0L)
                if (mobBytes <= 0L) return
                val icon = appContext.getDrawable(android.R.drawable.stat_sys_data_bluetooth)
                    ?.let { appContext.getDrawable(R.drawable.ic_net_data) }
                    ?: appContext.getDrawable(R.drawable.ic_net_data)
                emitMetricPill(metric, icon, mobBytes)
            }
            FloatingNetActivityMetric.SESSION_MOBILE -> {
                if (!mobileMonitorEnabled) return
                val monitor = advancedNetworkMonitor ?: return
                val live = monitor.liveStateSnapshot.value
                if (!live.hasMobileInternet || live.status != MonitoringSessionStatus.ACTIVE) return
                val sessionMob = maxOf(live.sessionMobileBytes, monitor.speedSnapshot.value.sessionMobileBytes)
                if (sessionMob <= 0L) return
                val icon = appContext.getDrawable(R.drawable.ic_net_data)
                emitMetricPill(metric, icon, sessionMob)
            }
        }
    }

    private fun emitMetricPill(metric: FloatingNetActivityMetric, icon: Drawable?, bytes: Long) {
        val text = FloatingNetActivityMath.formatSymbolOnlyMetricText(metric, bytes)
        val textColor = FloatingNetActivityMath.resolvePillTextColor(bytes)
        val activeStyle = style
        mainHandler.post {
            spawnIndicatorOnMainThread(
                icon = icon,
                amountText = text,
                textColor = textColor,
                activeStyle = activeStyle
            )
        }
    }

    private suspend fun sampleIntervalTopApp() {
        if (!PermissionChecker.hasUsageAccess(appContext)) return
        val now = System.currentTimeMillis()
        val interval = FloatingNetActivityMetric.intervalSecFor(
            FloatingNetActivityMetric.INTERVAL_TOP_APP,
            metricIntervalsCsv,
            defaultIntervalSec
        )
        // Query a tight window spanning recent hours (safe across midnight) so cumulative UID deltas remain exact
        val lookbackStart = (now - maxOf(interval * 1_000L * 6L, 3_600_000L)).coerceAtLeast(0L)
        val (ok, rows) = statsReader.readDetailedAppNetworkUsageInWindow(
            startMs = lookbackStart,
            endMs = now,
            installEpochMs = 0L
        )
        if (!ok || rows.isEmpty()) return

        // Strictly respect Wi-Fi / Mobile monitor toggles when computing interval byte totals
        val nextMap = HashMap<Int, Long>(rows.size)
        val filteredRows = rows.map { row ->
            val wRx = if (wifiMonitorEnabled) row.wifiRxBytes.coerceAtLeast(0L) else 0L
            val wTx = if (wifiMonitorEnabled) row.wifiTxBytes.coerceAtLeast(0L) else 0L
            val mRx = if (mobileMonitorEnabled) row.mobileRxBytes.coerceAtLeast(0L) else 0L
            val mTx = if (mobileMonitorEnabled) row.mobileTxBytes.coerceAtLeast(0L) else 0L
            nextMap[row.uid] = wRx + wTx + mRx + mTx
            row.copy(wifiRxBytes = wRx, wifiTxBytes = wTx, mobileRxBytes = mRx, mobileTxBytes = mTx)
        }

        val prev = prevBytesByUid
        prevBytesByUid = nextMap
        if (prev.isEmpty()) return // First sample seeds baseline silently

        // Drops any interval pill < 10 KB (10,240 bytes)
        val winner = FloatingNetActivityMath.selectTopIntervalApp(
            previousByUid = prev,
            currentRows = filteredRows,
            minBytesThreshold = FloatingNetActivityMath.MIN_INTERVAL_PILL_BYTES
        ) ?: return

        val icon = resolveIconForPackage(winner.packageName)
        val label = FloatingNetActivityMath.formatIntervalBytes(winner.totalBytes)
        val textColor = FloatingNetActivityMath.resolvePillTextColor(winner.totalBytes)
        val activeStyle = style

        mainHandler.post {
            spawnIndicatorOnMainThread(
                icon = icon,
                amountText = label,
                textColor = textColor,
                activeStyle = activeStyle
            )
        }
    }

    private suspend fun resolveCurrentAppTodayBytes(packageName: String): Long {
        if (!PermissionChecker.hasUsageAccess(appContext)) return 0L
        val now = System.currentTimeMillis()
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        val dayKey = cal.get(Calendar.YEAR) * 1000 + cal.get(Calendar.DAY_OF_YEAR)
        val samePkgAndDay = packageName == cachedAppPkg && dayKey == cachedAppDayKey
        if (samePkgAndDay && (now - cachedAppRefreshedAtMs) < APP_TODAY_CACHE_TTL_MS) {
            return cachedAppTodayBytes
        }

        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val startOfTodayMs = cal.timeInMillis

        val (ok, rows) = statsReader.readDetailedAppNetworkUsageInWindow(
            startMs = startOfTodayMs,
            endMs = now,
            installEpochMs = 0L
        )
        if (!ok) return if (samePkgAndDay) cachedAppTodayBytes else 0L

        var bytes = 0L
        for (row in rows) {
            if (row.primaryPackageName == packageName || packageName in row.sharedPackages) {
                if (wifiMonitorEnabled) {
                    bytes += row.wifiRxBytes.coerceAtLeast(0L) + row.wifiTxBytes.coerceAtLeast(0L)
                }
                if (mobileMonitorEnabled) {
                    bytes += row.mobileRxBytes.coerceAtLeast(0L) + row.mobileTxBytes.coerceAtLeast(0L)
                }
            }
        }
        cachedAppPkg = packageName
        cachedAppDayKey = dayKey
        cachedAppTodayBytes = bytes
        cachedAppRefreshedAtMs = now
        return bytes
    }

    private fun resolveIconForPackage(packageName: String): Drawable? {
        if (packageName == NetworkAndUsageStatsReader.PKG_TETHERING ||
            packageName.contains("tether", ignoreCase = true)
        ) {
            return appContext.getDrawable(R.drawable.ic_tethering_hotspot)
                ?: appContext.getDrawable(android.R.drawable.ic_menu_share)
        }
        if (NetworkAndUsageStatsReader.isVirtualSystemPackage(packageName)) {
            return appContext.getDrawable(android.R.drawable.stat_sys_data_bluetooth)
                ?.takeIf { packageName.contains("bt") }
                ?: appContext.getDrawable(android.R.drawable.ic_dialog_info)
        }
        return statsReader.getAppIcon(packageName)
            ?: appContext.getDrawable(android.R.drawable.sym_def_app_icon)
    }

    private fun computeHostRect(
        metrics: UsableMetrics,
        activeStyle: FloatingNetActivityStyle
    ): Rect {
        val w = when (activeStyle) {
            FloatingNetActivityStyle.EDGE_GLIDE -> dp(136).coerceAtMost((metrics.widthPx * 0.34f).toInt().coerceAtLeast(dp(96)))
            FloatingNetActivityStyle.CURVED_DRIFT -> (metrics.widthPx / 3f).toInt().coerceAtLeast(dp(120))
        }
        val h = when (activeStyle) {
            FloatingNetActivityStyle.EDGE_GLIDE -> {
                val frac = if (metrics.widthPx > metrics.heightPx) {
                    FloatingNetActivityMath.LANDSCAPE_EDGE_GLIDE_LIMIT
                } else {
                    FloatingNetActivityMath.PORTRAIT_EDGE_GLIDE_LIMIT
                }
                (metrics.heightPx * frac).toInt().coerceAtLeast(dp(96))
            }
            FloatingNetActivityStyle.CURVED_DRIFT -> {
                val bottomAnchor = metrics.safeBottomInsetPx + (metrics.heightPx * 0.14f).toInt()
                val upward = (metrics.heightPx * 0.18f).toInt().coerceIn(80, 260)
                (bottomAnchor + upward + dp(52)).coerceAtMost(metrics.heightPx)
            }
        }
        val right = (metrics.screenWidthPx - metrics.safeRightInsetPx).coerceAtLeast(w)
        val bottom = metrics.screenHeightPx
        val left = (right - w).coerceAtLeast(0)
        val top = (bottom - h).coerceAtLeast(0)
        return Rect(left, top, right, bottom)
    }

    private fun ensureHostWindow(metrics: UsableMetrics, activeStyle: FloatingNetActivityStyle): FrameLayout? {
        val wm = windowManager ?: return null
        if (!Settings.canDrawOverlays(appContext)) {
            removeHostWindow()
            return null
        }

        val hostRect = computeHostRect(metrics, activeStyle)
        val hostWidth = hostRect.width().coerceAtLeast(1)
        val hostHeight = hostRect.height().coerceAtLeast(1)

        val existing = hostContainer
        if (existing != null) {
            val resized = cachedHostWidthPx != hostWidth || cachedHostHeightPx != hostHeight || cachedHostStyle != activeStyle
            if (resized) {
                cachedHostWidthPx = hostWidth
                cachedHostHeightPx = hostHeight
                cachedHostStyle = activeStyle
                hostParams?.let { lp ->
                    lp.width = hostWidth
                    lp.height = hostHeight
                    lp.alpha = OverlayOpacityCoordinator.registerOrUpdate(
                        context = appContext,
                        id = OverlayOpacityCoordinator.ID_NET_ACTIVITY,
                        rectPx = hostRect,
                        requestedAlpha = 1.0f,
                        touchThrough = true
                    ) { nextAlpha ->
                        applyHostAlphaOnMainThread(nextAlpha)
                    }
                    runCatching { wm.updateViewLayout(existing, lp) }
                }
            }
            return existing
        }

        val container = FrameLayout(appContext).apply {
            clipChildren = false
            clipToPadding = false
            isClickable = false
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        val windowType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val coordinatedAlpha = OverlayOpacityCoordinator.registerOrUpdate(
            context = appContext,
            id = OverlayOpacityCoordinator.ID_NET_ACTIVITY,
            rectPx = hostRect,
            requestedAlpha = 1.0f,
            touchThrough = true
        ) { nextAlpha ->
            applyHostAlphaOnMainThread(nextAlpha)
        }

        val lp = WindowManager.LayoutParams(
            hostWidth,
            hostHeight,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.END
            x = metrics.safeRightInsetPx
            y = 0
            alpha = coordinatedAlpha
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER
            }
        }

        return try {
            wm.addView(container, lp)
            hostContainer = container
            hostParams = lp
            cachedHostWidthPx = hostWidth
            cachedHostHeightPx = hostHeight
            cachedHostStyle = activeStyle
            container
        } catch (_: Exception) {
            OverlayOpacityCoordinator.unregister(appContext, OverlayOpacityCoordinator.ID_NET_ACTIVITY)
            hostContainer = null
            hostParams = null
            cachedHostStyle = null
            null
        }
    }

    private fun applyHostAlphaOnMainThread(nextAlpha: Float) {
        val runUpdate = Runnable {
            val view = hostContainer ?: return@Runnable
            val lp = hostParams ?: return@Runnable
            val wm = windowManager ?: return@Runnable
            if (kotlin.math.abs(lp.alpha - nextAlpha) > 0.005f) {
                lp.alpha = nextAlpha
                runCatching { wm.updateViewLayout(view, lp) }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runUpdate.run()
        } else {
            mainHandler.post(runUpdate)
        }
    }

    private fun acquirePillHolder(): PillHolder {
        pillPool.pollFirst()?.let { return it }

        val pill = LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(7), dp(5), dp(9), dp(5))
            background = pillBgConstantState?.newDrawable(appContext.resources)?.mutate()
                ?: GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(18).toFloat()
                    setColor(Color.parseColor("#B80D131D"))
                    setStroke(dp(1), Color.argb(48, 255, 255, 255))
                }
            elevation = dp(2).toFloat()
            visibility = View.INVISIBLE
            alpha = 0f
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        val iv = ImageView(appContext).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = null
        }
        pill.addView(iv, LinearLayout.LayoutParams(dp(19), dp(19)).apply { marginEnd = dp(5) })

        val tv = TextView(appContext).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            fontFeatureSettings = "tnum"
            maxLines = 1
            includeFontPadding = false
        }
        pill.addView(
            tv,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        return PillHolder(root = pill, icon = iv, amount = tv)
    }

    private fun recyclePillHolder(holder: PillHolder) {
        holder.root.setLayerType(View.LAYER_TYPE_NONE, null)
        holder.root.alpha = 0f
        holder.root.visibility = View.INVISIBLE
        holder.icon.setImageDrawable(null)
        hostContainer?.removeView(holder.root)
        if (pillPool.size < FloatingNetActivityMath.MAX_CONCURRENT_PILLS) {
            pillPool.addLast(holder)
        }
    }

    private fun spawnIndicatorOnMainThread(
        icon: Drawable?,
        amountText: String,
        textColor: Int,
        activeStyle: FloatingNetActivityStyle
    ) {
        if (!enabled || !screenOn || !Settings.canDrawOverlays(appContext)) {
            clearAllOnMainThread(removeHost = true)
            return
        }
        val wm = windowManager ?: return
        val metrics = computeUsableMetrics(wm)
        val container = ensureHostWindow(metrics, activeStyle) ?: return

        if (activePills.size >= FloatingNetActivityMath.MAX_CONCURRENT_PILLS) {
            val oldest = activePills.removeAt(0)
            recyclePillHolder(oldest)
        }

        val holder = acquirePillHolder()
        val pill = holder.root
        holder.icon.setImageDrawable(icon)
        holder.amount.text = amountText
        holder.amount.setTextColor(textColor)

        val pillW: Float
        val pillH: Float
        if (holder.lastMeasuredTextLen == amountText.length && holder.lastMeasuredWidthPx > 0f) {
            pillW = holder.lastMeasuredWidthPx
            pillH = holder.lastMeasuredHeightPx
        } else {
            pill.measure(
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            pillW = pill.measuredWidth.coerceAtLeast(dp(60)).toFloat()
            pillH = pill.measuredHeight.coerceAtLeast(dp(26)).toFloat()
            holder.lastMeasuredTextLen = amountText.length
            holder.lastMeasuredWidthPx = pillW
            holder.lastMeasuredHeightPx = pillH
        }

        val isLandscape = metrics.widthPx > metrics.heightPx
        val safeRight = metrics.safeRightInsetPx + dp(6)
        val bottomAnchor = when (activeStyle) {
            FloatingNetActivityStyle.CURVED_DRIFT ->
                metrics.safeBottomInsetPx +
                    if (isLandscape) (metrics.heightPx * 0.14f).toInt() else (metrics.heightPx * 0.14f).toInt()
            FloatingNetActivityStyle.EDGE_GLIDE ->
                metrics.safeBottomInsetPx + dp(6)
        }

        val frameLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.END
        ).apply {
            rightMargin = safeRight
            bottomMargin = bottomAnchor
        }

        holder.startNanos = System.nanoTime()
        holder.usableWidthPx = metrics.widthPx.toFloat()
        holder.usableHeightPx = metrics.heightPx.toFloat()
        holder.pillWidthPx = pillW
        holder.pillHeightPx = pillH
        holder.safeRightMarginPx = safeRight.toFloat()
        holder.bottomAnchorOffsetPx = bottomAnchor.toFloat()
        holder.pillStyle = activeStyle

        val f0 = FloatingNetActivityMath.evaluateFloatingFrame(
            rawProgress = 0f,
            usableWidthPx = holder.usableWidthPx,
            usableHeightPx = holder.usableHeightPx,
            pillWidthPx = pillW,
            safeRightMarginPx = holder.safeRightMarginPx,
            style = activeStyle,
            pillHeightPx = pillH,
            bottomAnchorOffsetPx = holder.bottomAnchorOffsetPx
        )
        pill.pivotX = pillW
        pill.pivotY = pillH * 0.5f
        pill.translationX = -f0.inwardOffsetPx
        pill.translationY = -f0.upwardOffsetPx
        pill.scaleX = f0.scale
        pill.scaleY = f0.scale
        pill.alpha = f0.alpha
        pill.visibility = View.VISIBLE
        pill.setLayerType(View.LAYER_TYPE_HARDWARE, null)

        container.addView(pill, frameLp)
        activePills.add(holder)

        ensureFrameLoopRunning()
    }

    private fun ensureFrameLoopRunning() {
        if (!frameLoopScheduled && activePills.isNotEmpty()) {
            frameLoopScheduled = true
            choreographer.postFrameCallback(frameCallback)
        }
    }

    private fun stepActivePillsOnMainThread(nowNanos: Long) {
        val durNanos = FloatingNetActivityMath.ANIMATION_DURATION_MS * 1_000_000f
        var i = activePills.size - 1
        while (i >= 0) {
            val h = activePills[i]
            val progress = ((nowNanos - h.startNanos).coerceAtLeast(0L) / durNanos).coerceIn(0f, 1f)
            if (progress >= 1f) {
                activePills.removeAt(i)
                recyclePillHolder(h)
            } else {
                val frame = FloatingNetActivityMath.evaluateFloatingFrame(
                    rawProgress = progress,
                    usableWidthPx = h.usableWidthPx,
                    usableHeightPx = h.usableHeightPx,
                    pillWidthPx = h.pillWidthPx,
                    safeRightMarginPx = h.safeRightMarginPx,
                    style = h.pillStyle,
                    pillHeightPx = h.pillHeightPx,
                    bottomAnchorOffsetPx = h.bottomAnchorOffsetPx
                )
                val pill = h.root
                pill.translationX = -frame.inwardOffsetPx
                pill.translationY = -frame.upwardOffsetPx
                pill.scaleX = frame.scale
                pill.scaleY = frame.scale
                pill.alpha = frame.alpha
            }
            i--
        }
        if (activePills.isEmpty()) {
            removeHostWindow()
        }
    }

    private fun clearAllOnMainThread(removeHost: Boolean) {
        val runClear = Runnable {
            if (frameLoopScheduled) {
                choreographer.removeFrameCallback(frameCallback)
                frameLoopScheduled = false
            }
            lastDispatchedFrameNanos = 0L
            val copy = ArrayList(activePills)
            activePills.clear()
            for (h in copy) {
                recyclePillHolder(h)
            }
            if (removeHost) {
                removeHostWindow()
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runClear.run()
        } else {
            mainHandler.post(runClear)
        }
    }

    private fun removeHostWindow() {
        OverlayOpacityCoordinator.unregister(appContext, OverlayOpacityCoordinator.ID_NET_ACTIVITY)
        val v = hostContainer
        hostContainer = null
        hostParams = null
        cachedHostWidthPx = 0
        cachedHostHeightPx = 0
        cachedHostStyle = null
        if (v != null && windowManager != null) {
            try {
                windowManager.removeViewImmediate(v)
            } catch (_: IllegalArgumentException) {
                // Already detached
            } catch (_: Exception) {
                try {
                    windowManager.removeView(v)
                } catch (_: Exception) {
                }
            }
        }
    }

    private data class UsableMetrics(
        val widthPx: Int,
        val heightPx: Int,
        val screenWidthPx: Int,
        val screenHeightPx: Int,
        val safeRightInsetPx: Int,
        val safeBottomInsetPx: Int
    )

    private fun computeUsableMetrics(wm: WindowManager): UsableMetrics {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = wm.currentWindowMetrics
            val bounds = metrics.bounds
            val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
            )
            UsableMetrics(
                widthPx = (bounds.width() - insets.left - insets.right).coerceAtLeast(1),
                heightPx = (bounds.height() - insets.top - insets.bottom).coerceAtLeast(1),
                screenWidthPx = bounds.width().coerceAtLeast(1),
                screenHeightPx = bounds.height().coerceAtLeast(1),
                safeRightInsetPx = insets.right.coerceAtLeast(0),
                safeBottomInsetPx = insets.bottom.coerceAtLeast(0)
            )
        } else {
            val dm = appContext.resources.displayMetrics
            UsableMetrics(
                widthPx = dm.widthPixels.coerceAtLeast(1),
                heightPx = dm.heightPixels.coerceAtLeast(1),
                screenWidthPx = dm.widthPixels.coerceAtLeast(1),
                screenHeightPx = dm.heightPixels.coerceAtLeast(1),
                safeRightInsetPx = 0,
                safeBottomInsetPx = dp(24)
            )
        }
    }

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        appContext.resources.displayMetrics
    ).toInt()

    companion object {
        private const val APP_TODAY_CACHE_TTL_MS = 8_000L
        // Subtract ~3ms tolerance so 60Hz/90Hz/120Hz vsync beats never skip a 30 FPS slot
        private const val FRAME_THRESHOLD_NS = FloatingNetActivityMath.FRAME_INTERVAL_NS - 3_000_000L
    }
}
