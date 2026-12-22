package com.example.overlay

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.input.InputManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.SupremeOnApplication
import com.example.data.db.SessionTypes
import com.example.data.prefs.SupremeSettings
import com.example.domain.AdvancedNetworkEngine
import com.example.domain.BatteryMathEngine
import com.example.domain.ForegroundSessionPowerSlice
import com.example.domain.SignalQualityRating
import com.example.domain.SpeedDisplayUnit
import com.example.domain.TimeAndFormatUtils
import com.example.monitoring.Mode4SessionMetrics
import com.example.monitoring.PermissionChecker
import com.example.monitoring.SupremeMonitoringService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Reworked native WindowManager overlay controller managing TWO fully independent overlays:
 *
 * 1. Floating Timer (Parts A, B, C):
 *    - Compact dynamically-sized capsule (auto-width to longest visible line + padding)
 *    - Bold centered sans-serif text, NO labels/icons/prefixes on screen (full labels in contentDescription)
 *    - Mode 1 & Mode 2: 4 independently configurable rows each (13 choices, unused rows View.GONE)
 *    - Optional Mode 3: Discharge Session Meter (strict DischargePowerLedger + 8-condition remaining prediction)
 *    - Optional Mode 4: Normalized mAh Meter (3-second continuous hold activation/deactivation with persisted baselines)
 *    - Single tap cycles enabled modes; draggable within screen bounds; pass-through when Supreme ON is visible
 *
 * 2. Floating Information Window (Parts D, E, F):
 *    - Supports Touchable (draggable) and Untouchable (pass-through: FLAG_NOT_TOUCHABLE) modes
 *    - All 33 fields selectable independently; 3 display styles (Value only, Value+Unit, Icon+Value+Unit)
 *    - Manual placement (infoPosX/infoPosY) OR monotonic 4-corner auto-shift (BR -> TR -> TL -> BL) persisted across restarts and reboots
 *    - Auto-shift never overwrites manual coordinates; turning auto-shift off restores the saved manual position
 *    - Respects Android 12+ maximum obscuring opacity for touch pass-through
 *    - Independent permission gate: battery-only fields work with overlay permission alone (no Usage Access needed)
 *
 * 3. Crash Isolation, Live Status & Recovery (Parts G, H, I):
 *    - Each overlay wrapped in independent try/catch writing stack traces to filesDir/overlay_diagnostics.log
 *    - Real View.isAttachedToWindow + 10s heartbeats + 5s detached auto-retry + JobScheduler recovery
 */
class OverlayService : Service() {

    companion object {
        const val NOTIF_ID_OVERLAY = 1010
        private const val MODE4_HOLD_MS = 3_000L
        const val ACTION_TOGGLE_NET_INFO_TOUCH_THROUGH = "com.example.overlay.ACTION_TOGGLE_NET_INFO_TOUCH_THROUGH"
        const val ACTION_HIDE_TIMER_AND_INFO = "com.example.overlay.ACTION_HIDE_TIMER_AND_INFO"

        fun openNetworkTabIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_TARGET_TAB, MainActivity.TARGET_TAB_NETWORK)
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                )
            }

        fun syncOverlayState(
            context: Context,
            timerEnabled: Boolean,
            infoEnabled: Boolean,
            netInfoEnabled: Boolean = false
        ) {
            val app = context.applicationContext as? SupremeOnApplication
            if (!timerEnabled && !infoEnabled && !netInfoEnabled) {
                OverlayRecoveryJobService.cancelPeriodicRecovery(context)
                app?.container?.telemetryBus?.updateOverlayRuntime {
                    it.copy(
                        serviceRunning = false,
                        timerStatus = OverlayStatus.OFF,
                        infoStatus = OverlayStatus.OFF,
                        netInfoStatus = OverlayStatus.OFF,
                        timerAttached = false,
                        infoAttached = false,
                        netInfoAttached = false
                    )
                }
                context.stopService(Intent(context, OverlayService::class.java))
                return
            }

            if (!Settings.canDrawOverlays(context)) {
                app?.container?.telemetryBus?.updateOverlayRuntime {
                    it.copy(
                        serviceRunning = false,
                        timerStatus = if (timerEnabled) OverlayStatus.WAITING_FOR_PERMISSIONS else OverlayStatus.OFF,
                        infoStatus = if (infoEnabled) OverlayStatus.WAITING_FOR_PERMISSIONS else OverlayStatus.OFF,
                        netInfoStatus = if (netInfoEnabled) OverlayStatus.WAITING_FOR_PERMISSIONS else OverlayStatus.OFF,
                        timerAttached = false,
                        infoAttached = false,
                        netInfoAttached = false
                    )
                }
                context.stopService(Intent(context, OverlayService::class.java))
                return
            }

            OverlayRecoveryJobService.schedulePeriodicRecovery(context)
            app?.container?.telemetryBus?.updateOverlayRuntime {
                it.copy(
                    timerStatus = if (timerEnabled && !it.timerAttached) OverlayStatus.STARTING else if (!timerEnabled) OverlayStatus.OFF else it.timerStatus,
                    infoStatus = if (infoEnabled && !it.infoAttached) OverlayStatus.STARTING else if (!infoEnabled) OverlayStatus.OFF else it.infoStatus,
                    netInfoStatus = if (netInfoEnabled && !it.netInfoAttached) OverlayStatus.STARTING else if (!netInfoEnabled) OverlayStatus.OFF else it.netInfoStatus
                )
            }

            val intent = Intent(context, OverlayService::class.java)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (t: Throwable) {
                OverlayDiagnosticsLogger.recordFailure(context, "OVERLAY_SERVICE", "startForegroundService", t)
                try {
                    context.startService(intent)
                } catch (_: Exception) {
                }
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + com.example.core.AppDispatchers.main)
    private val ioScope = CoroutineScope(SupervisorJob() + com.example.core.AppDispatchers.io)
    private lateinit var wm: WindowManager
    private lateinit var container: com.example.AppContainer
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var cachedHasUsageAccess: Boolean = false
    @Volatile private var cachedUsageAccessCheckedAtMs: Long = 0L
    private var lastRenderedInfoText: String? = null
    private var lastRenderedInfoDesc: String? = null
    private var lastRenderedTimerDesc: String? = null
    private var lastRenderedNetInfoDesc: String? = null

    private var timerView: LinearLayout? = null
    private var timerParams: WindowManager.LayoutParams? = null
    private var timerViewAddedToWm: Boolean = false
    private var timerAddedAtElapsedMs: Long = 0L
    private val timerRows = mutableListOf<TextView>()
    private var lastAppliedTimerPosX: Int = Int.MIN_VALUE
    private var lastAppliedTimerPosY: Int = Int.MIN_VALUE
    private var lastAppliedTimerTouchThrough: Boolean? = null
    private var lastTimerStyleKey: String = ""

    private var infoView: LinearLayout? = null
    private var infoParams: WindowManager.LayoutParams? = null
    private var infoViewAddedToWm: Boolean = false
    private var infoAddedAtElapsedMs: Long = 0L
    private var infoTextView: TextView? = null
    private var lastAppliedInfoPosX: Int = Int.MIN_VALUE
    private var lastAppliedInfoPosY: Int = Int.MIN_VALUE
    private var lastAppliedInfoAutoShift: Boolean = false
    private var lastAppliedInfoCorner: Int = -1
    private var lastAppliedInfoTouchThrough: Boolean? = null
    private var lastInfoStyleKey: String = ""
    private var lastCornerShiftConfigKey: String = ""
    private var lastNotifTimerOrInfoEnabled: Boolean? = null

    private class NetInfoHudRefs(
        val root: LinearLayout,
        val speedRow: LinearLayout,
        val dlCol: LinearLayout,
        val dlLabelTv: TextView,
        val dlSpeedTv: TextView,
        val ulCol: LinearLayout,
        val ulLabelTv: TextView,
        val ulSpeedTv: TextView,
        val sparklineView: NetInfoSparklineView,
        val sessionRow: LinearLayout,
        val sessionDataGroup: LinearLayout,
        val sessionDataIcon: ImageView,
        val sessionDataTv: TextView,
        val sessionTimerGroup: LinearLayout,
        val sessionTimerIcon: ImageView,
        val sessionTimerTv: TextView,
        val detailsGroup: LinearLayout,
        val sessionSplitTv: TextView,
        val peakRow: LinearLayout,
        val peakIcon: ImageView,
        val peakTv: TextView,
        val extraLine1Tv: TextView
    )

    private var netInfoView: LinearLayout? = null
    private var netInfoParams: WindowManager.LayoutParams? = null
    private var netInfoViewAddedToWm: Boolean = false
    private var netInfoAddedAtElapsedMs: Long = 0L
    private var netInfoRefs: NetInfoHudRefs? = null
    private var lastAppliedNetInfoPosX: Int = Int.MIN_VALUE
    private var lastAppliedNetInfoPosY: Int = Int.MIN_VALUE
    private var lastAppliedNetInfoTouchThrough: Boolean? = null
    private var lastNetInfoBorderAccent: Int = Color.parseColor("#38BDF8")
    private var lastNetInfoStyledOpacity: Float = -1f
    private var lastNotifTouchThrough: Boolean? = null
    private var lastNotifNetEnabled: Boolean? = null

    private var settings: SupremeSettings = SupremeSettings()
    private var cornerShiftJob: Job? = null
    private var renderJob: Job? = null
    private var watchdogJob: Job? = null
    @Volatile
    private var isScreenInteractive: Boolean = true
    private var screenReceiverRegistered: Boolean = false

    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenInteractive = false
                    pauseOverlayLoopsForScreenOff()
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    isScreenInteractive = true
                    resumeOverlayLoopsForScreenOn()
                }
            }
        }
    }

    // Cached 5s all-time foreground power-streak query (only executed when field is selected!)
    private var cachedStreakPkg: String? = null
    private var cachedStreakFetchedMs: Long = 0L
    private var cachedStreakPowerW: Double? = null
    private var streakFetchInFlight: Boolean = false

    // Cached 30s today recovered screen-time values (Info Window ONLY; Floating Timer stays mode-independent)
    private var cachedRecFetchedMs: Long = 0L
    private var cachedRecDate: String = ""
    private var cachedRecScreenOnMs: Long = 0L
    private var cachedRecAppByPkg: Map<String, Long> = emptyMap()
    private var recFetchInFlight: Boolean = false

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        container = (application as SupremeOnApplication).container

        startForegroundCompat()
        container.telemetryBus.updateOverlayRuntime { it.copy(serviceRunning = true) }
        refreshUsageAccessCacheAsync()

        // Ensure core monitoring service is active so overlays never duplicate telemetry polling
        if (!container.telemetryBus.health.value.serviceRunning) {
            runCatching { SupremeMonitoringService.start(applicationContext) }
        }

        // Observe settings live so Settings changes apply immediately
        scope.launch {
            container.settingsStore.settingsFlow.collectLatest { updated ->
                settings = updated
                container.advancedNetworkMonitor.configureTransports(
                    wifiEnabled = updated.networkMonitorWifiEnabled,
                    mobileEnabled = updated.networkMonitorMobileEnabled,
                    intervalSec = updated.advancedNetworkSpeedIntervalSec,
                    floatingOverlayPreview = updated.floatingNetInfoEnabled
                )
                if (!Settings.canDrawOverlays(this@OverlayService) ||
                    (!updated.floatingTimerEnabled && !updated.floatingInfoEnabled && !updated.floatingNetInfoEnabled)
                ) {
                    updatePermissionOffStates(updated)
                    stopSelf()
                    return@collectLatest
                }
                syncTimerOverlayIsolated(updated)
                syncInfoOverlayIsolated(updated)
                syncNetInfoOverlayIsolated(updated)
                maybeRefreshForegroundNotification(updated)
                renderBothIsolated()
            }
        }

        val pm = getSystemService(POWER_SERVICE) as? PowerManager
        isScreenInteractive = pm?.isInteractive ?: true
        runCatching {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(screenStateReceiver, filter, RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(screenStateReceiver, filter)
            }
            screenReceiverRegistered = true
        }

        if (isScreenInteractive) {
            resumeOverlayLoopsForScreenOn()
        }
    }

    private fun pauseOverlayLoopsForScreenOff() {
        renderJob?.cancel()
        renderJob = null
        cornerShiftJob?.cancel()
        cornerShiftJob = null
        watchdogJob?.cancel()
        watchdogJob = null
    }

    private fun resumeOverlayLoopsForScreenOn() {
        if (!isScreenInteractive) return
        if (renderJob?.isActive != true) {
            renderJob = scope.launch {
                var ticks = 0
                while (isActive && isScreenInteractive) {
                    if (ticks % 5 == 0) {
                        refreshUsageAccessCacheAsync()
                    }
                    renderBothIsolated()
                    ticks++
                    if (ticks % 10 == 0) {
                        emitHeartbeats()
                    }
                    delay(1000L)
                }
            }
        }
        if (watchdogJob?.isActive != true) {
            watchdogJob = scope.launch {
                while (isActive && isScreenInteractive) {
                    delay(5_000L)
                    verifyAttachmentsAndRecover()
                }
            }
        }
        syncCornerShiftScheduler(settings)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE_NET_INFO_TOUCH_THROUGH -> {
                ioScope.launch {
                    container.settingsStore.update { cur ->
                        cur.copy(
                            netInfoTouchThrough = false,
                            timerTouchThrough = false,
                            infoTouchThrough = false,
                            infoNonTouchable = false
                        )
                    }
                }
            }
            ACTION_HIDE_TIMER_AND_INFO -> {
                ioScope.launch {
                    container.settingsStore.update { cur ->
                        cur.copy(
                            floatingTimerEnabled = false,
                            floatingInfoEnabled = false
                        )
                    }
                }
            }
        }
        container.telemetryBus.updateOverlayRuntime { it.copy(serviceRunning = true) }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        if (settings.floatingTimerEnabled || settings.floatingInfoEnabled || settings.floatingNetInfoEnabled) {
            OverlayRecoveryJobService.scheduleImmediateRecovery(applicationContext)
        }
    }

    override fun onDestroy() {
        removeTimerViewSafe()
        removeInfoViewSafe()
        removeNetInfoViewSafe()
        container.advancedNetworkMonitor.configureTransports(
            wifiEnabled = settings.networkMonitorWifiEnabled,
            mobileEnabled = settings.networkMonitorMobileEnabled,
            intervalSec = settings.advancedNetworkSpeedIntervalSec,
            floatingOverlayPreview = false
        )
        if (screenReceiverRegistered) {
            runCatching { unregisterReceiver(screenStateReceiver) }
            screenReceiverRegistered = false
        }
        cornerShiftJob?.cancel()
        renderJob?.cancel()
        watchdogJob?.cancel()
        container.telemetryBus.updateOverlayRuntime {
            it.copy(
                serviceRunning = false,
                timerAttached = false,
                infoAttached = false,
                netInfoAttached = false,
                timerStatus = if (settings.floatingTimerEnabled) OverlayStatus.WAITING_FOR_SERVICE else OverlayStatus.OFF,
                infoStatus = if (settings.floatingInfoEnabled) OverlayStatus.WAITING_FOR_SERVICE else OverlayStatus.OFF,
                netInfoStatus = if (settings.floatingNetInfoEnabled) OverlayStatus.WAITING_FOR_SERVICE else OverlayStatus.OFF
            )
        }
        OverlayOpacityCoordinator.clearAll()
        ioScope.cancel()
        scope.cancel()
        super.onDestroy()
    }

    private fun updatePermissionOffStates(s: SupremeSettings) {
        val hasOverlay = Settings.canDrawOverlays(this)
        val hasUsage = getCachedUsageAccess()
        container.telemetryBus.updateOverlayRuntime {
            it.copy(
                timerStatus = when {
                    !s.floatingTimerEnabled -> OverlayStatus.OFF
                    !hasOverlay || !hasUsage -> OverlayStatus.WAITING_FOR_PERMISSIONS
                    else -> OverlayStatus.WAITING_FOR_SERVICE
                },
                infoStatus = when {
                    !s.floatingInfoEnabled -> OverlayStatus.OFF
                    !hasOverlay -> OverlayStatus.WAITING_FOR_PERMISSIONS
                    else -> OverlayStatus.WAITING_FOR_SERVICE
                },
                netInfoStatus = when {
                    !s.floatingNetInfoEnabled -> OverlayStatus.OFF
                    !hasOverlay -> OverlayStatus.WAITING_FOR_PERMISSIONS
                    else -> OverlayStatus.WAITING_FOR_SERVICE
                },
                timerAttached = false,
                infoAttached = false,
                netInfoAttached = false
            )
        }
    }

    private fun anyOverlayTouchThrough(s: SupremeSettings): Boolean =
        (s.floatingNetInfoEnabled && s.netInfoTouchThrough) ||
            (s.floatingTimerEnabled && s.timerTouchThrough) ||
            (s.floatingInfoEnabled && s.infoTouchThrough)

    private fun buildOverlayNotification(s: SupremeSettings = settings): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            1,
            if (s.floatingNetInfoEnabled) openNetworkTabIntent(this) else Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val touchThroughActive = anyOverlayTouchThrough(s)
        val builder = NotificationCompat.Builder(this, SupremeMonitoringService.CHANNEL_MONITOR)
            .setSmallIcon(R.drawable.ic_stat_supreme_on)
            .setContentTitle("Supreme ON Overlay Active")
            .setContentText(
                if (touchThroughActive) "Overlay locked in untouchable mode — tap below to unlock"
                else "Live floating telemetry overlays running"
            )
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setSilent(true)
        if (touchThroughActive) {
            val unlockIntent = PendingIntent.getService(
                this,
                2,
                Intent(this, OverlayService::class.java).apply {
                    action = ACTION_TOGGLE_NET_INFO_TOUCH_THROUGH
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(
                R.drawable.ic_net_touch_on,
                "Unlock Overlays",
                unlockIntent
            )
        }
        if (s.floatingTimerEnabled || s.floatingInfoEnabled) {
            val hideIntent = PendingIntent.getService(
                this,
                3,
                Intent(this, OverlayService::class.java).apply {
                    action = ACTION_HIDE_TIMER_AND_INFO
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(
                R.drawable.ic_stat_supreme_on,
                "Hide Timer/Info",
                hideIntent
            )
        }
        return builder.build()
    }

    private fun startForegroundCompat() {
        val notif = buildOverlayNotification(settings)
        lastNotifTouchThrough = anyOverlayTouchThrough(settings)
        lastNotifNetEnabled = settings.floatingNetInfoEnabled
        lastNotifTimerOrInfoEnabled = settings.floatingTimerEnabled || settings.floatingInfoEnabled
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID_OVERLAY, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID_OVERLAY, notif)
        }
    }

    private fun maybeRefreshForegroundNotification(s: SupremeSettings) {
        val anyLocked = anyOverlayTouchThrough(s)
        val timerOrInfo = s.floatingTimerEnabled || s.floatingInfoEnabled
        if (lastNotifTouchThrough == anyLocked &&
            lastNotifNetEnabled == s.floatingNetInfoEnabled &&
            lastNotifTimerOrInfoEnabled == timerOrInfo
        ) {
            return
        }
        lastNotifTouchThrough = anyLocked
        lastNotifNetEnabled = s.floatingNetInfoEnabled
        lastNotifTimerOrInfoEnabled = timerOrInfo
        val nm = getSystemService(android.app.NotificationManager::class.java) ?: return
        runCatching { nm.notify(NOTIF_ID_OVERLAY, buildOverlayNotification(s)) }
    }

    private fun overlayWindowType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    // ---------------------------------------------------------------------------------------------
    // PART A, B, C: FLOATING TIMER (ISOLATED)
    // ---------------------------------------------------------------------------------------------

    private data class SafeOverlayBounds(
        val screenW: Int,
        val screenH: Int,
        val minX: Int,
        val minY: Int,
        val maxX: Int,
        val maxY: Int
    )

    private fun screenBoundsPx(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = runCatching { wm.currentWindowMetrics.bounds }.getOrNull()
            if (b != null && b.width() > 0 && b.height() > 0) b.width() to b.height()
            else resources.displayMetrics.widthPixels to resources.displayMetrics.heightPixels
        } else {
            resources.displayMetrics.widthPixels to resources.displayMetrics.heightPixels
        }
    }

    /**
     * Computes exact safe screen coordinates that exclude the top status/notification bar,
     * display cutout (notch/punch-hole), and bottom navigation/gesture bar.
     */
    private fun safeOverlayBoundsPx(): SafeOverlayBounds {
        val (screenW, screenH) = screenBoundsPx()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val insets = runCatching {
                wm.currentWindowMetrics.windowInsets.getInsetsIgnoringVisibility(
                    WindowInsets.Type.statusBars() or
                        WindowInsets.Type.navigationBars() or
                        WindowInsets.Type.displayCutout()
                )
            }.getOrNull()
            val left = (insets?.left ?: 0).coerceAtLeast(0)
            val top = (insets?.top ?: fallbackStatusBarHeightPx()).coerceAtLeast(0)
            val right = (insets?.right ?: 0).coerceAtLeast(0)
            val bottom = (insets?.bottom ?: fallbackNavBarHeightPx()).coerceAtLeast(0)
            SafeOverlayBounds(
                screenW = screenW,
                screenH = screenH,
                minX = left,
                minY = top,
                maxX = (screenW - right).coerceAtLeast(left + 1),
                maxY = (screenH - bottom).coerceAtLeast(top + 1)
            )
        } else {
            val top = fallbackStatusBarHeightPx()
            val bottom = fallbackNavBarHeightPx()
            SafeOverlayBounds(
                screenW = screenW,
                screenH = screenH,
                minX = 0,
                minY = top,
                maxX = screenW.coerceAtLeast(1),
                maxY = (screenH - bottom).coerceAtLeast(top + 1)
            )
        }
    }

    private fun fallbackStatusBarHeightPx(): Int {
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else dp(28)
    }

    private fun fallbackNavBarHeightPx(): Int {
        val id = resources.getIdentifier("navigation_bar_height", "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else dp(24)
    }

    private fun applyCutoutMode(lp: WindowManager.LayoutParams) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER
        }
    }

    private fun syncTimerOverlayIsolated(s: SupremeSettings) {
        try {
            if (!s.floatingTimerEnabled) {
                removeTimerViewSafe()
                lastTimerStyleKey = ""
                container.telemetryBus.updateOverlayRuntime {
                    it.copy(timerStatus = OverlayStatus.OFF, timerAttached = false, timerLastError = null)
                }
                return
            }

            val hasOverlay = Settings.canDrawOverlays(this)
            val hasUsage = getCachedUsageAccess(forceRefreshIfStale = true)
            if (!hasOverlay || !hasUsage) {
                removeTimerViewSafe()
                lastTimerStyleKey = ""
                container.telemetryBus.updateOverlayRuntime {
                    it.copy(
                        timerStatus = OverlayStatus.WAITING_FOR_PERMISSIONS,
                        timerAttached = false,
                        timerLastError = if (!hasOverlay) "Draw over apps required" else "Usage Access required"
                    )
                }
                return
            }

            val desiredFlags = buildNetInfoWindowFlags(s.timerTouchThrough)
            val safe = safeOverlayBoundsPx()
            val estW = (timerView?.width ?: 0).takeIf { it > 0 } ?: dp(96)
            val estH = (timerView?.height ?: 0).takeIf { it > 0 } ?: dp(56)
            val maxStartX = (safe.maxX - estW).coerceAtLeast(safe.minX)
            val maxStartY = (safe.maxY - estH).coerceAtLeast(safe.minY)
            val desiredX = (if (s.timerPosX >= 0) s.timerPosX else safe.minX + dp(12)).coerceIn(safe.minX, maxStartX)
            val desiredY = (if (s.timerPosY >= 0) s.timerPosY else safe.minY + dp(12)).coerceIn(safe.minY, maxStartY)
            val desiredAlpha = registerOpacityForOverlay(
                id = OverlayOpacityCoordinator.ID_TIMER,
                left = desiredX,
                top = desiredY,
                widthPx = estW,
                heightPx = estH,
                touchThrough = s.timerTouchThrough
            )

            val timerTouchChanged = lastAppliedTimerTouchThrough != null && lastAppliedTimerTouchThrough != s.timerTouchThrough
            if (timerView == null || !timerViewAddedToWm || timerTouchChanged) {
                removeTimerViewSafe()
                lastTimerStyleKey = ""
                val layout = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    clipChildren = true
                    clipToPadding = true
                    clipToOutline = true
                    isClickable = !s.timerTouchThrough
                    isLongClickable = !s.timerTouchThrough
                    isFocusable = false
                    importantForAccessibility = if (s.timerTouchThrough) {
                        View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                    } else {
                        View.IMPORTANT_FOR_ACCESSIBILITY_YES
                    }
                }
                timerRows.clear()
                repeat(4) {
                    val tv = TextView(this).apply {
                        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                        gravity = Gravity.CENTER_HORIZONTAL
                        maxLines = 1
                        includeFontPadding = false
                        isClickable = false
                        isFocusable = false
                    }
                    timerRows.add(tv)
                    layout.addView(
                        tv,
                        LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        )
                    )
                }
                val lp = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    overlayWindowType(),
                    desiredFlags,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    title = "SupremeOnTimer"
                    gravity = Gravity.TOP or Gravity.START
                    x = desiredX
                    y = desiredY
                    alpha = desiredAlpha
                    applyCutoutMode(this)
                }
                if (s.timerTouchThrough) {
                    layout.setOnTouchListener(null)
                } else {
                    attachTimerTouchGesture(layout, lp)
                }
                layout.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                    if (v === timerView && timerViewAddedToWm && v.width > 0 && v.height > 0) {
                        val sBounds = safeOverlayBoundsPx()
                        val maxX = (sBounds.maxX - v.width).coerceAtLeast(sBounds.minX)
                        val maxY = (sBounds.maxY - v.height).coerceAtLeast(sBounds.minY)
                        val cx = lp.x.coerceIn(sBounds.minX, maxX)
                        val cy = lp.y.coerceIn(sBounds.minY, maxY)
                        val nextAlpha = registerOpacityForOverlay(
                            id = OverlayOpacityCoordinator.ID_TIMER,
                            left = cx,
                            top = cy,
                            widthPx = v.width,
                            heightPx = v.height,
                            touchThrough = settings.timerTouchThrough
                        )
                        if (cx != lp.x || cy != lp.y || abs(lp.alpha - nextAlpha) > 0.005f) {
                            mainHandler.post {
                                if (v === timerView && timerViewAddedToWm) {
                                    lp.x = cx
                                    lp.y = cy
                                    lp.alpha = nextAlpha
                                    applyCutoutMode(lp)
                                    runCatching { wm.updateViewLayout(v, lp) }
                                }
                            }
                        }
                    }
                }
                wm.addView(layout, lp)
                timerView = layout
                timerParams = lp
                timerViewAddedToWm = true
                timerAddedAtElapsedMs = SystemClock.elapsedRealtime()
                lastAppliedTimerPosX = s.timerPosX
                lastAppliedTimerPosY = s.timerPosY
                lastAppliedTimerTouchThrough = s.timerTouchThrough
            } else {
                val lp = timerParams
                if (lp != null) {
                    var changed = false
                    if (lp.flags != desiredFlags) {
                        lp.flags = desiredFlags
                        changed = true
                    }
                    if (abs(lp.alpha - desiredAlpha) > 0.01f) {
                        lp.alpha = desiredAlpha
                        changed = true
                    }
                    val posChangedExternally = s.timerPosX != lastAppliedTimerPosX || s.timerPosY != lastAppliedTimerPosY
                    if (posChangedExternally) {
                        lp.x = desiredX
                        lp.y = desiredY
                        lastAppliedTimerPosX = s.timerPosX
                        lastAppliedTimerPosY = s.timerPosY
                        changed = true
                    } else {
                        val cx = lp.x.coerceIn(safe.minX, maxStartX)
                        val cy = lp.y.coerceIn(safe.minY, maxStartY)
                        if (cx != lp.x || cy != lp.y) {
                            lp.x = cx
                            lp.y = cy
                            changed = true
                        }
                    }
                    if (changed) {
                        applyCutoutMode(lp)
                        wm.updateViewLayout(timerView, lp)
                    }
                }
            }
            applyTimerStyle(s)
            val attached = timerView?.isAttachedToWindow == true
            container.telemetryBus.updateOverlayRuntime {
                it.copy(
                    timerStatus = if (attached) OverlayStatus.ACTIVE else OverlayStatus.STARTING,
                    timerAttached = attached,
                    timerHeartbeatElapsedMs = if (attached) SystemClock.elapsedRealtime() else it.timerHeartbeatElapsedMs,
                    timerLastError = null
                )
            }
        } catch (t: Throwable) {
            OverlayDiagnosticsLogger.recordFailure(this, "FLOATING_TIMER", "sync", t)
            removeTimerViewSafe()
            lastTimerStyleKey = ""
            container.telemetryBus.updateOverlayRuntime {
                it.copy(
                    timerStatus = OverlayStatus.FAILED,
                    timerAttached = false,
                    timerLastError = t.message ?: t.javaClass.simpleName
                )
            }
        }
    }

    private fun applyTimerStyle(s: SupremeSettings) {
        val view = timerView ?: return
        val styleKey = "${s.timerTextColorHex}|${s.timerBgColorHex}|${s.timerOpacity}|${s.timerTextSizeSp}|${s.timerBgEnabled}"
        if (styleKey == lastTimerStyleKey && view.background != null == s.timerBgEnabled) return
        lastTimerStyleKey = styleKey

        val textColor = OverlayColorUtils.parseColorSafe(s.timerTextColorHex, Color.parseColor("#EFF6FF"))
        val bgColor = OverlayColorUtils.parseColorSafe(s.timerBgColorHex, Color.parseColor("#0C1A26"))
        val opacity = s.timerOpacity.coerceIn(0.15f, 1.0f)
        val alphaInt = (opacity * 255f).roundToInt().coerceIn(38, 255)
        val fontSp = s.timerTextSizeSp.coerceIn(5f, 22f)
        val fontPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, fontSp, resources.displayMetrics)

        val hPad = (fontPx * 0.72f).roundToInt().coerceAtLeast(dp(6))
        val vPad = (fontPx * 0.40f).roundToInt().coerceAtLeast(dp(3))
        if (view.paddingLeft != hPad || view.paddingTop != vPad) {
            view.setPadding(hPad, vPad, hPad, vPad)
        }

        if (s.timerBgEnabled) {
            val gd = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(Color.argb(alphaInt, Color.red(bgColor), Color.green(bgColor), Color.blue(bgColor)))
                cornerRadius = fontPx * 1.15f
            }
            view.background = gd
            view.clipToOutline = true
            view.invalidateOutline()
        } else {
            view.background = null
            view.clipToOutline = false
        }

        val boldSans = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        timerRows.forEach { tv ->
            tv.setTextColor(textColor)
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSp)
            tv.typeface = boldSans
            tv.alpha = if (s.timerBgEnabled) 1f else opacity
            tv.invalidate()
        }
        view.invalidate()
    }

    private fun attachTimerTouchGesture(view: View, lp: WindowManager.LayoutParams) {
        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false
        var longHoldTriggered = false
        val touchSlop = maxOf(ViewConfiguration.get(this).scaledTouchSlop, dp(8))

        val holdRunnable = Runnable {
            longHoldTriggered = true
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            toggleMode4()
        }

        view.setOnTouchListener { _, event ->
            if (settings.timerTouchThrough) {
                mainHandler.removeCallbacks(holdRunnable)
                return@setOnTouchListener false
            }
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = lp.x
                    initialY = lp.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    longHoldTriggered = false
                    if (settings.timerMahMeterEnabled || settings.timerMode4Active) {
                        mainHandler.postDelayed(holdRunnable, MODE4_HOLD_MS)
                    }
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (!moved && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        moved = true
                        mainHandler.removeCallbacks(holdRunnable)
                    }
                    if (moved) {
                        val safe = safeOverlayBoundsPx()
                        val maxStartX = (safe.maxX - view.width.coerceAtLeast(dp(40))).coerceAtLeast(safe.minX)
                        val maxStartY = (safe.maxY - view.height.coerceAtLeast(dp(24))).coerceAtLeast(safe.minY)
                        lp.x = (initialX + dx).coerceIn(safe.minX, maxStartX)
                        lp.y = (initialY + dy).coerceIn(safe.minY, maxStartY)
                        runCatching { wm.updateViewLayout(view, lp) }
                        registerOpacityForOverlay(
                            id = OverlayOpacityCoordinator.ID_TIMER,
                            left = lp.x,
                            top = lp.y,
                            widthPx = view.width.coerceAtLeast(dp(40)),
                            heightPx = view.height.coerceAtLeast(dp(24)),
                            touchThrough = false
                        )
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    mainHandler.removeCallbacks(holdRunnable)
                    if (moved) {
                        val finalX = lp.x
                        val finalY = lp.y
                        lastAppliedTimerPosX = finalX
                        lastAppliedTimerPosY = finalY
                        ioScope.launch {
                            container.settingsStore.update {
                                it.copy(timerPosX = finalX, timerPosY = finalY)
                            }
                        }
                    } else if (!longHoldTriggered && event.actionMasked == MotionEvent.ACTION_UP) {
                        cycleTimerMode()
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun cycleTimerMode() {
        ioScope.launch {
            val cur = container.settingsStore.getCurrent()
            val availableModes = buildList {
                add(1)
                add(2)
                if (cur.timerDischargeMeterEnabled) add(3)
                if (cur.timerMahMeterEnabled && cur.timerMode4Active) add(4)
            }
            val curIdx = availableModes.indexOf(cur.timerMode)
            val nextMode = if (curIdx < 0 || curIdx >= availableModes.lastIndex) {
                availableModes.first()
            } else {
                availableModes[curIdx + 1]
            }
            container.settingsStore.update {
                it.copy(
                    timerMode = nextMode,
                    timerPreviousStandardMode = if (nextMode in 1..3) nextMode else it.timerPreviousStandardMode
                )
            }
        }
    }

    private fun toggleMode4() {
        ioScope.launch {
            val cur = container.settingsStore.getCurrent()
            if (!cur.timerMode4Active) {
                if (!cur.timerMahMeterEnabled) return@launch
                val now = System.currentTimeMillis()
                val todayStr = TimeAndFormatUtils.todayLocalDate(now)
                val today = container.telemetryBus.todayCounters.value

                // Part B: capture fresh baselines on activation & persist to DataStore
                container.telemetryBus.updateMode4(
                    Mode4SessionMetrics(
                        active = true,
                        startedAtEpochMs = now,
                        baselineDate = todayStr,
                        baselineSotMs = today.screenOnMs,
                        baselineAppMah = today.totalAppAttributedMah,
                        baselineAppEnergyJ = today.totalAppAttributedEnergyJ,
                        baselineAppDurationMs = today.totalAppOnBatteryMs,
                        deviceScreenOnEnergyJ = 0.0,
                        deviceScreenOnCoveredMs = 0L,
                        deviceScreenOnValidIntervals = 0,
                        consumedMah = 0.0,
                        screenOnMs = 0L,
                        totalEnergyJ = 0.0
                    )
                )
                container.settingsStore.update {
                    it.copy(
                        timerPreviousStandardMode = if (it.timerMode in 1..3) it.timerMode else it.timerPreviousStandardMode,
                        timerMode = 4,
                        timerMode4Active = true,
                        timerMode4StartEpochMs = now,
                        timerMode4BaselineDate = todayStr,
                        timerMode4BaselineSotMs = today.screenOnMs,
                        timerMode4BaselineAppMah = today.totalAppAttributedMah,
                        timerMode4BaselineAppEnergyJ = today.totalAppAttributedEnergyJ,
                        timerMode4BaselineAppDurationMs = today.totalAppOnBatteryMs
                    )
                }
            } else {
                val returnMode = when {
                    cur.timerPreviousStandardMode == 3 && !cur.timerDischargeMeterEnabled -> 1
                    cur.timerPreviousStandardMode in 1..3 -> cur.timerPreviousStandardMode
                    else -> 1
                }
                container.telemetryBus.updateMode4(Mode4SessionMetrics(active = false))
                container.settingsStore.update {
                    it.copy(
                        timerMode = returnMode,
                        timerMode4Active = false
                    )
                }
            }
        }
    }

    private fun renderTimerIsolated() {
        val view = timerView ?: return
        if (!view.isAttachedToWindow || timerRows.size != 4) return
        try {
            val s = settings
            val compact = s.resolvedTimerTimeFormat() == TimerTimeFormat.HYBRID
            val style = s.resolvedTimerDisplayStyle()
            val now = System.currentTimeMillis()
            val bus = container.telemetryBus
            val bat = bus.battery.value
            val fg = bus.foreground.value
            val today = bus.todayCounters.value
            val ledger = bus.dischargeLedger.value
            val m4 = bus.mode4.value

            // Resolve effective mode (fall back safely if optional mode was toggled off in Settings)
            val effectiveMode = when (s.timerMode) {
                4 -> if (s.timerMahMeterEnabled && s.timerMode4Active) 4 else 1
                3 -> if (s.timerDischargeMeterEnabled) 3 else 1
                2 -> 2
                else -> 1
            }

            val rowSpecs: List<Pair<String, String>?> = when (effectiveMode) {
                1 -> s.mode1Rows().map { field ->
                    if (field == TimerRowField.DO_NOT_DISPLAY) null
                    else field.label to OverlayDisplayFormatter.format(
                        icon = field.icon,
                        parts = evaluateTimerRowParts(field, compact, now),
                        style = style
                    )
                }
                2 -> s.mode2Rows().map { field ->
                    if (field == TimerRowField.DO_NOT_DISPLAY) null
                    else field.label to OverlayDisplayFormatter.format(
                        icon = field.icon,
                        parts = evaluateTimerRowParts(field, compact, now),
                        style = style
                    )
                }
                3 -> {
                    // Mode 3: Discharge Session Meter (Part C)
                    val isDischargingSession = !bat.isCharging && bat.activeSessionType == SessionTypes.DISCHARGING && bat.activeSessionId != null
                    val usedMah = if (isDischargingSession) {
                        val startUah = bat.activeSessionStartChargeUah
                        val curUah = bat.currentChargeUah
                        if (startUah != null && curUah != null && startUah >= curUah) {
                            (startUah - curUah) / 1000.0
                        } else {
                            bat.activeSessionDeltaMah
                        }
                    } else null
                    val row1Parts = usedMah?.let {
                        FormattedMetricParts(String.format(Locale.US, "%.0f", it), " mAh")
                    } ?: FormattedMetricParts("—")
                    val row2Parts = if (isDischargingSession) {
                        FormattedMetricParts(TimeAndFormatUtils.formatFloatingTimerDuration(bat.activeSessionScreenOnMs, compact))
                    } else FormattedMetricParts("—")
                    val row3Parts = ledger.avgPowerW?.let {
                        FormattedMetricParts(String.format(Locale.US, "%.2f", it), " W")
                    } ?: FormattedMetricParts("—")
                    val remEval = BatteryMathEngine.evaluateDischargeSessionRemaining(
                        isCharging = bat.isCharging,
                        hasActiveDischargeSession = isDischargingSession,
                        remainingMah = bat.remainingChargeMah,
                        voltageV = bat.voltageV,
                        lastTelemetryEpochMs = bat.lastMeasurementEpochMs,
                        nowMs = now,
                        ledger = ledger
                    )
                    val row4Parts = FormattedMetricParts(
                        remEval.remainingMs?.let { TimeAndFormatUtils.formatFloatingTimerDuration(it, compact) }
                            ?: (remEval.statusText ?: "—")
                    )
                    listOf(
                        "Discharge session used mAh" to OverlayDisplayFormatter.format("DCG", row1Parts, style),
                        "Discharge session screen-on time" to OverlayDisplayFormatter.format("SOT", row2Parts, style),
                        "Discharge session average power" to OverlayDisplayFormatter.format("W", row3Parts, style),
                        "Discharge session remaining time" to OverlayDisplayFormatter.format("TRN", row4Parts, style)
                    )
                }
                else -> {
                    // Mode 4: Normalized mAh Meter (Part B)
                    val normSotMs = (today.screenOnMs - m4.baselineSotMs).coerceAtLeast(0L)
                    val normAppMah = (today.totalAppAttributedMah - m4.baselineAppMah).coerceAtLeast(0.0)
                    val normAppEnergyJ = (today.totalAppAttributedEnergyJ - m4.baselineAppEnergyJ).coerceAtLeast(0.0)
                    val normAppDurMs = (today.totalAppOnBatteryMs - m4.baselineAppDurationMs).coerceAtLeast(0L)
                    val normPowerW = when {
                        normAppDurMs >= 5_000L && normAppEnergyJ > 0.0 -> normAppEnergyJ / (normAppDurMs / 1000.0)
                        m4.deviceScreenOnCoveredMs >= 5_000L && m4.deviceScreenOnEnergyJ > 0.0 ->
                            m4.deviceScreenOnEnergyJ / (m4.deviceScreenOnCoveredMs / 1000.0)
                        else -> null
                    }
                    val remEval = BatteryMathEngine.evaluateMode4NormalizedRemaining(
                        isCharging = bat.isCharging,
                        remainingMah = bat.remainingChargeMah,
                        voltageV = bat.voltageV,
                        lastTelemetryEpochMs = bat.lastMeasurementEpochMs,
                        nowMs = now,
                        mode4ScreenOnEnergyJ = m4.deviceScreenOnEnergyJ,
                        mode4ScreenOnCoveredMs = m4.deviceScreenOnCoveredMs,
                        mode4ValidIntervals = m4.deviceScreenOnValidIntervals
                    )
                    val row1Parts = FormattedMetricParts(TimeAndFormatUtils.formatFloatingTimerDuration(normSotMs, compact))
                    val row2Parts = FormattedMetricParts(String.format(Locale.US, "%.0f", normAppMah), " mAh")
                    val row3Parts = normPowerW?.let {
                        FormattedMetricParts(String.format(Locale.US, "%.2f", it), " W")
                    } ?: FormattedMetricParts("—")
                    val row4Parts = FormattedMetricParts(
                        remEval.remainingMs?.let { TimeAndFormatUtils.formatFloatingTimerDuration(it, compact) }
                            ?: (remEval.statusText ?: "—")
                    )
                    listOf(
                        "Normalized screen-on time" to OverlayDisplayFormatter.format("SOT", row1Parts, style),
                        "Normalized app battery" to OverlayDisplayFormatter.format("BAT", row2Parts, style),
                        "Normalized average power" to OverlayDisplayFormatter.format("W", row3Parts, style),
                        "Normalized remaining time" to OverlayDisplayFormatter.format("TRN", row4Parts, style)
                    )
                }
            }

            var anyVisible = false
            var firstVisiblePrefixed = false
            val descParts = mutableListOf("Floating timer mode $effectiveMode")
            for (i in 0 until 4) {
                val spec = rowSpecs.getOrNull(i)
                val tv = timerRows[i]
                if (spec == null) {
                    tv.visibility = View.GONE
                    tv.text = ""
                } else {
                    anyVisible = true
                    tv.visibility = View.VISIBLE
                    val displayText = if (!firstVisiblePrefixed) {
                        firstVisiblePrefixed = true
                        OverlayDisplayFormatter.formatTimerRow1(effectiveMode, spec.second)
                    } else {
                        spec.second
                    }
                    if (tv.text?.toString() != displayText) {
                        tv.text = displayText
                        tv.contentDescription = "${spec.first}: $displayText"
                    }
                    descParts.add("${spec.first} $displayText")
                }
            }
            if (!anyVisible) {
                timerRows[0].visibility = View.VISIBLE
                val fallbackText = OverlayDisplayFormatter.formatTimerRow1(effectiveMode, "—")
                if (timerRows[0].text?.toString() != fallbackText) {
                    timerRows[0].text = fallbackText
                }
            }
            val nextDesc = descParts.joinToString(", ")
            if (nextDesc != lastRenderedTimerDesc) {
                lastRenderedTimerDesc = nextDesc
                view.contentDescription = nextDesc
            }
        } catch (t: Throwable) {
            OverlayDiagnosticsLogger.recordFailure(this, "FLOATING_TIMER", "render", t)
        }
    }

    private fun evaluateTimerRowParts(field: TimerRowField, compact: Boolean, nowMs: Long): FormattedMetricParts {
        val bus = container.telemetryBus
        val bat = bus.battery.value
        val fg = bus.foreground.value
        val today = bus.todayCounters.value

        return when (field) {
            TimerRowField.DO_NOT_DISPLAY -> FormattedMetricParts("")
            TimerRowField.SCREEN_TIME_TODAY -> FormattedMetricParts(
                TimeAndFormatUtils.formatFloatingTimerDuration(today.screenOnMs, compact)
            )
            TimerRowField.CURRENT_APP_USAGE_TODAY -> if (fg.packageName != null) {
                FormattedMetricParts(TimeAndFormatUtils.formatFloatingTimerDuration(fg.currentAppTodayFgMs, compact))
            } else FormattedMetricParts("—")
            TimerRowField.WHOLE_DEVICE_DISCHARGE_TODAY -> today.totalDischargeMah?.let {
                FormattedMetricParts(String.format(Locale.US, "%.0f", it), " mAh")
            } ?: FormattedMetricParts("—")
            TimerRowField.CURRENT_APP_BATTERY_TODAY -> fg.currentAppTodayMah?.let {
                FormattedMetricParts(String.format(Locale.US, "%.0f", it), " mAh")
            } ?: FormattedMetricParts("—")
            TimerRowField.AVG_TOTAL_POWER_TODAY_SCREEN_ON -> today.avgTotalPowerTodayScreenOnW?.let {
                FormattedMetricParts(String.format(Locale.US, "%.2f", it), " W")
            } ?: FormattedMetricParts("—")
            TimerRowField.CURRENT_APP_AVG_POWER_TODAY -> fg.currentAppTodayAvgPowerW?.let {
                FormattedMetricParts(String.format(Locale.US, "%.2f", it), " W")
            } ?: FormattedMetricParts("—")
            TimerRowField.CURRENT_APP_AVG_POWER_1M -> fg.currentAppAvgPower1mW?.let {
                FormattedMetricParts(String.format(Locale.US, "%.2f", it), " W")
            } ?: FormattedMetricParts("—")
            TimerRowField.CURRENT_APP_AVG_POWER_5M -> fg.currentAppAvgPower5mW?.let {
                FormattedMetricParts(String.format(Locale.US, "%.2f", it), " W")
            } ?: FormattedMetricParts("—")
            TimerRowField.WHOLE_DEVICE_AVG_POWER_1M -> bat.wholeDeviceAvgPower1mW?.let {
                FormattedMetricParts(String.format(Locale.US, "%.2f", it), " W")
            } ?: FormattedMetricParts("—")
            TimerRowField.WHOLE_DEVICE_AVG_POWER_5M -> bat.wholeDeviceAvgPower5mW?.let {
                FormattedMetricParts(String.format(Locale.US, "%.2f", it), " W")
            } ?: FormattedMetricParts("—")
            TimerRowField.EST_SCREEN_ON_REMAINING -> {
                val res = BatteryMathEngine.evaluateScreenOnRemaining(
                    isCharging = bat.isCharging,
                    remainingMah = bat.remainingChargeMah,
                    voltageV = bat.voltageV,
                    lastTelemetryEpochMs = bat.lastMeasurementEpochMs,
                    nowMs = nowMs,
                    screenOnEnergyJ = today.screenOnEnergyJ,
                    screenOnCoveredMs = today.screenOnCoveredMs,
                    screenOnValidIntervals = today.screenOnValidIntervals
                )
                FormattedMetricParts(
                    res.remainingMs?.let { TimeAndFormatUtils.formatFloatingTimerDuration(it, compact) }
                        ?: (res.statusText ?: "—")
                )
            }
            TimerRowField.EST_CURRENT_APP_REMAINING -> {
                val res = BatteryMathEngine.evaluateCurrentAppRemaining(
                    isCharging = bat.isCharging,
                    hasCurrentApp = fg.packageName != null,
                    remainingMah = bat.remainingChargeMah,
                    voltageV = bat.voltageV,
                    lastTelemetryEpochMs = bat.lastMeasurementEpochMs,
                    nowMs = nowMs,
                    appTodayEnergyJ = fg.currentAppTodayEnergyJ,
                    appTodayAttributedMs = fg.currentAppTodayOnBatteryMs,
                    appValidSamples = fg.currentAppTodaySampleCount
                )
                FormattedMetricParts(
                    res.remainingMs?.let { TimeAndFormatUtils.formatFloatingTimerDuration(it, compact) }
                        ?: (res.statusText ?: "—")
                )
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // PART D, E, F: FLOATING INFORMATION WINDOW (TOUCHABLE/DRAGGABLE OR UNTOUCHABLE PASS-THROUGH)
    // ---------------------------------------------------------------------------------------------

    private fun currentBootId(): Long {
        val bootCount = runCatching {
            Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, 0).toLong()
        }.getOrDefault(0L)
        return if (bootCount > 0L) {
            bootCount
        } else {
            (System.currentTimeMillis() - SystemClock.elapsedRealtime()) / 60_000L
        }
    }

    private fun computeInfoTargetPx(
        s: SupremeSettings,
        widthPx: Int,
        heightPx: Int
    ): Pair<Int, Int> {
        val safe = safeOverlayBoundsPx()
        val maxStartX = (safe.maxX - widthPx).coerceAtLeast(safe.minX)
        val maxStartY = (safe.maxY - heightPx).coerceAtLeast(safe.minY)
        return if (s.infoAutoCornerShift) {
            OverlayPositionCalculator.computeInfoWindowTargetPx(
                screenWidthPx = safe.screenW,
                screenHeightPx = safe.screenH,
                windowWidthPx = widthPx,
                windowHeightPx = heightPx,
                autoCornerShift = true,
                currentCorner = s.infoCurrentCorner.coerceIn(0, 3),
                manualPosXPct = s.infoPosXPct,
                manualPosYPct = s.infoPosYPct,
                safeMinX = safe.minX,
                safeMinY = safe.minY,
                safeMaxX = safe.maxX,
                safeMaxY = safe.maxY
            )
        } else {
            s.infoPosX.coerceIn(safe.minX, maxStartX) to s.infoPosY.coerceIn(safe.minY, maxStartY)
        }
    }

    private fun syncCornerShiftScheduler(s: SupremeSettings) {
        val shouldRun = isScreenInteractive && s.floatingInfoEnabled && s.infoAutoCornerShift && Settings.canDrawOverlays(this)
        if (!shouldRun) {
            cornerShiftJob?.cancel()
            cornerShiftJob = null
            lastCornerShiftConfigKey = ""
            return
        }
        val intervalMin = s.infoCornerIntervalMin.coerceIn(1, 60)
        val configKey = "${s.infoAutoCornerShift}|$intervalMin"
        if (cornerShiftJob?.isActive == true && configKey == lastCornerShiftConfigKey) {
            return
        }
        lastCornerShiftConfigKey = configKey
        cornerShiftJob?.cancel()
        cornerShiftJob = ioScope.launch {
            val intervalMs = intervalMin * 60_000L
            val bootId = currentBootId()
            while (isActive) {
                val cur = settings
                if (!cur.floatingInfoEnabled || !cur.infoAutoCornerShift) break
                val nowElapsed = SystemClock.elapsedRealtime()
                val storedBoot = cur.infoBootId
                val storedDeadline = cur.infoNextCornerMoveElapsedMs
                val deadlineMs = when {
                    storedBoot != bootId || storedDeadline <= 0L -> {
                        // Reboot detected or uninitialized schedule: keep last corner, start a fresh interval
                        val freshDeadline = nowElapsed + intervalMs
                        container.settingsStore.update { st ->
                            st.copy(
                                infoBootId = bootId,
                                infoNextCornerMoveElapsedMs = freshDeadline
                            )
                        }
                        freshDeadline
                    }
                    nowElapsed >= storedDeadline -> {
                        // Deadline elapsed during service restart (same boot): advance monotonically by 1 corner
                        val nextCorner = (cur.infoCurrentCorner.coerceIn(0, 3) + 1) % 4
                        val freshDeadline = nowElapsed + intervalMs
                        container.settingsStore.update { st ->
                            st.copy(
                                infoCurrentCorner = nextCorner,
                                infoBootId = bootId,
                                infoNextCornerMoveElapsedMs = freshDeadline
                            )
                        }
                        freshDeadline
                    }
                    else -> storedDeadline
                }

                val waitMs = (deadlineMs - SystemClock.elapsedRealtime()).coerceAtLeast(250L)
                delay(waitMs)
                if (!isActive) break

                val latest = settings
                if (!latest.floatingInfoEnabled || !latest.infoAutoCornerShift) break
                val nextCorner = (latest.infoCurrentCorner.coerceIn(0, 3) + 1) % 4
                val nextDeadline = SystemClock.elapsedRealtime() + latest.infoCornerIntervalMin.coerceIn(1, 60) * 60_000L
                container.settingsStore.update { st ->
                    st.copy(
                        infoCurrentCorner = nextCorner,
                        infoBootId = currentBootId(),
                        infoNextCornerMoveElapsedMs = nextDeadline
                    )
                }
            }
        }
    }

    private fun syncInfoOverlayIsolated(s: SupremeSettings) {
        try {
            if (!s.floatingInfoEnabled) {
                syncCornerShiftScheduler(s)
                removeInfoViewSafe()
                lastInfoStyleKey = ""
                container.telemetryBus.updateOverlayRuntime {
                    it.copy(infoStatus = OverlayStatus.OFF, infoAttached = false, infoLastError = null)
                }
                return
            }

            if (!Settings.canDrawOverlays(this)) {
                syncCornerShiftScheduler(s)
                removeInfoViewSafe()
                lastInfoStyleKey = ""
                container.telemetryBus.updateOverlayRuntime {
                    it.copy(
                        infoStatus = OverlayStatus.WAITING_FOR_PERMISSIONS,
                        infoAttached = false,
                        infoLastError = "Draw over apps required"
                    )
                }
                return
            }

            val effectiveInfoTouchThrough = s.infoTouchThrough
            val flags = buildNetInfoWindowFlags(effectiveInfoTouchThrough)
            val safe = safeOverlayBoundsPx()
            val maxWidthPx = dp(s.infoWidthDp.coerceIn(35, 360)).coerceAtMost((safe.maxX - safe.minX).coerceAtLeast(dp(35)))
            val maxHeightPx = dp(s.infoHeightDp.coerceIn(35, 360)).coerceAtMost((safe.maxY - safe.minY).coerceAtLeast(dp(35)))
            // Use real measured size when available so the window and hitbox shrink tightly to visible content.
            val estWidthPx = (infoView?.width ?: 0).takeIf { it > 0 }?.coerceAtMost(maxWidthPx) ?: maxWidthPx.coerceAtMost(dp(140))
            val estHeightPx = (infoView?.height ?: 0).takeIf { it > 0 }?.coerceAtMost(maxHeightPx) ?: maxHeightPx.coerceAtMost(dp(80))
            val maxStartX = (safe.maxX - estWidthPx).coerceAtLeast(safe.minX)
            val maxStartY = (safe.maxY - estHeightPx).coerceAtLeast(safe.minY)
            val (targetX, targetY) = computeInfoTargetPx(s, estWidthPx, estHeightPx)
            val desiredAlpha = registerOpacityForOverlay(
                id = OverlayOpacityCoordinator.ID_INFO,
                left = targetX,
                top = targetY,
                widthPx = estWidthPx,
                heightPx = estHeightPx,
                touchThrough = effectiveInfoTouchThrough
            )

            // Recreate the window ONLY when missing from WindowManager or when touch-through mode flips.
            // Never key recreation off `isAttachedToWindow` because it is false until the first traversal
            // frame after `wm.addView`, which previously leaked orphan background windows on rapid updates.
            val touchModeChanged = lastAppliedInfoTouchThrough != null &&
                lastAppliedInfoTouchThrough != effectiveInfoTouchThrough

            if (infoView == null || !infoViewAddedToWm || touchModeChanged) {
                removeInfoViewSafe()
                lastInfoStyleKey = ""
                val hPad = dp(if (s.infoWidthDp < 70) 5 else 10)
                val vPad = dp(if (s.infoHeightDp < 60) 4 else 8)
                val tv = TextView(this).apply {
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
                    gravity = Gravity.START or Gravity.CENTER_VERTICAL
                    includeFontPadding = false
                    ellipsize = TextUtils.TruncateAt.END
                    background = null
                    setPadding(0, 0, 0, 0)
                    maxWidth = (maxWidthPx - hPad * 2).coerceAtLeast(dp(20))
                    maxHeight = (maxHeightPx - vPad * 2).coerceAtLeast(dp(20))
                    isClickable = false
                    isLongClickable = false
                    isFocusable = false
                }
                val layout = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.START or Gravity.CENTER_VERTICAL
                    clipChildren = true
                    clipToPadding = true
                    clipToOutline = s.infoBgEnabled
                    setPadding(hPad, vPad, hPad, vPad)
                    isClickable = !effectiveInfoTouchThrough
                    isLongClickable = !effectiveInfoTouchThrough
                    isFocusable = false
                    importantForAccessibility = if (effectiveInfoTouchThrough) {
                        View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                    } else {
                        View.IMPORTANT_FOR_ACCESSIBILITY_YES
                    }
                    addView(
                        tv,
                        LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        )
                    )
                }
                val lp = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    overlayWindowType(),
                    flags,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    title = "SupremeOnInfo"
                    gravity = Gravity.TOP or Gravity.START
                    x = targetX
                    y = targetY
                    alpha = desiredAlpha
                    applyCutoutMode(this)
                }
                // Bind refs & apply style BEFORE addView so background and text appear together in frame 1
                infoView = layout
                infoParams = lp
                infoTextView = tv
                applyInfoStyle(s)
                if (effectiveInfoTouchThrough) {
                    layout.setOnTouchListener(null)
                } else {
                    attachInfoTouchGesture(layout, lp)
                }
                layout.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                    val cur = settings
                    if (v === infoView && infoViewAddedToWm && v.width > 0 && v.height > 0) {
                        val sBounds = safeOverlayBoundsPx()
                        val (tx, ty) = if (cur.infoAutoCornerShift) {
                            computeInfoTargetPx(cur, v.width, v.height)
                        } else {
                            val mx = (sBounds.maxX - v.width).coerceAtLeast(sBounds.minX)
                            val my = (sBounds.maxY - v.height).coerceAtLeast(sBounds.minY)
                            lp.x.coerceIn(sBounds.minX, mx) to lp.y.coerceIn(sBounds.minY, my)
                        }
                        val nextAlpha = registerOpacityForOverlay(
                            id = OverlayOpacityCoordinator.ID_INFO,
                            left = tx,
                            top = ty,
                            widthPx = v.width,
                            heightPx = v.height,
                            touchThrough = cur.infoTouchThrough
                        )
                        if (tx != lp.x || ty != lp.y || abs(lp.alpha - nextAlpha) > 0.005f) {
                            mainHandler.post {
                                if (v === infoView && infoViewAddedToWm) {
                                    lp.x = tx
                                    lp.y = ty
                                    lp.flags = buildNetInfoWindowFlags(settings.infoTouchThrough)
                                    lp.alpha = nextAlpha
                                    applyCutoutMode(lp)
                                    runCatching { wm.updateViewLayout(v, lp) }
                                }
                            }
                        }
                    }
                }
                layout.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) {
                        if (infoView === v) {
                            container.telemetryBus.updateOverlayRuntime {
                                it.copy(
                                    infoStatus = OverlayStatus.ACTIVE,
                                    infoAttached = true,
                                    infoHeartbeatElapsedMs = SystemClock.elapsedRealtime(),
                                    infoLastError = null
                                )
                            }
                            renderInfoIsolated()
                        }
                    }

                    override fun onViewDetachedFromWindow(v: View) {
                        if (infoView === v) {
                            container.telemetryBus.updateOverlayRuntime {
                                it.copy(
                                    infoAttached = false,
                                    infoStatus = if (settings.floatingInfoEnabled) OverlayStatus.RECOVERING else OverlayStatus.OFF
                                )
                            }
                        }
                    }
                })
                wm.addView(layout, lp)
                infoViewAddedToWm = true
                infoAddedAtElapsedMs = SystemClock.elapsedRealtime()
                renderInfoIsolated()
                if (!s.infoAutoCornerShift) {
                    lastAppliedInfoPosX = s.infoPosX
                    lastAppliedInfoPosY = s.infoPosY
                }
                lastAppliedInfoAutoShift = s.infoAutoCornerShift
                lastAppliedInfoCorner = s.infoCurrentCorner
                lastAppliedInfoTouchThrough = effectiveInfoTouchThrough
            } else {
                val lp = infoParams!!
                var changed = false
                if (lp.flags != flags) {
                    lp.flags = flags
                    changed = true
                }
                if (lp.width != WindowManager.LayoutParams.WRAP_CONTENT || lp.height != WindowManager.LayoutParams.WRAP_CONTENT) {
                    lp.width = WindowManager.LayoutParams.WRAP_CONTENT
                    lp.height = WindowManager.LayoutParams.WRAP_CONTENT
                    changed = true
                }
                if (abs(lp.alpha - desiredAlpha) > 0.005f) {
                    lp.alpha = desiredAlpha
                    changed = true
                }
                if (s.infoAutoCornerShift) {
                    val autoModeChanged = !lastAppliedInfoAutoShift ||
                        s.infoCurrentCorner != lastAppliedInfoCorner ||
                        lp.x != targetX ||
                        lp.y != targetY
                    if (autoModeChanged) {
                        lp.x = targetX
                        lp.y = targetY
                        lastAppliedInfoAutoShift = true
                        lastAppliedInfoCorner = s.infoCurrentCorner
                        changed = true
                    }
                } else {
                    val turningAutoOff = lastAppliedInfoAutoShift
                    val posChangedExternally = turningAutoOff ||
                        s.infoPosX != lastAppliedInfoPosX ||
                        s.infoPosY != lastAppliedInfoPosY
                    if (posChangedExternally) {
                        lp.x = targetX
                        lp.y = targetY
                        lastAppliedInfoPosX = s.infoPosX
                        lastAppliedInfoPosY = s.infoPosY
                        lastAppliedInfoAutoShift = false
                        changed = true
                    } else {
                        val cx = lp.x.coerceIn(safe.minX, maxStartX)
                        val cy = lp.y.coerceIn(safe.minY, maxStartY)
                        if (cx != lp.x || cy != lp.y) {
                            lp.x = cx
                            lp.y = cy
                            changed = true
                        }
                    }
                }
                if (changed) {
                    applyCutoutMode(lp)
                    wm.updateViewLayout(infoView, lp)
                }
            }

            applyInfoStyle(s)
            syncCornerShiftScheduler(s)
            val attached = infoView?.isAttachedToWindow == true
            container.telemetryBus.updateOverlayRuntime {
                it.copy(
                    infoStatus = if (attached) OverlayStatus.ACTIVE else OverlayStatus.STARTING,
                    infoAttached = attached,
                    infoHeartbeatElapsedMs = if (attached) SystemClock.elapsedRealtime() else it.infoHeartbeatElapsedMs,
                    infoLastError = null
                )
            }
        } catch (t: Throwable) {
            OverlayDiagnosticsLogger.recordFailure(this, "FLOATING_INFO", "sync", t)
            removeInfoViewSafe()
            lastInfoStyleKey = ""
            container.telemetryBus.updateOverlayRuntime {
                it.copy(
                    infoStatus = OverlayStatus.FAILED,
                    infoAttached = false,
                    infoLastError = t.message ?: t.javaClass.simpleName
                )
            }
        }
    }

    private fun attachInfoTouchGesture(view: View, lp: WindowManager.LayoutParams) {
        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false
        val touchSlop = maxOf(ViewConfiguration.get(this).scaledTouchSlop, dp(6))

        view.setOnTouchListener { _, event ->
            // Single source of truth: ONLY infoTouchThrough disables touch handling.
            // If Auto Corner Shift was active while in Touchable mode, dragging seamlessly detaches
            // from auto-shift and saves the user's chosen coordinates instead of dead-blocking touches.
            if (settings.infoTouchThrough) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = lp.x
                    initialY = lp.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (!moved && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        moved = true
                    }
                    if (moved) {
                        val safe = safeOverlayBoundsPx()
                        val maxStartX = (safe.maxX - view.width.coerceAtLeast(dp(40))).coerceAtLeast(safe.minX)
                        val maxStartY = (safe.maxY - view.height.coerceAtLeast(dp(24))).coerceAtLeast(safe.minY)
                        lp.x = (initialX + dx).coerceIn(safe.minX, maxStartX)
                        lp.y = (initialY + dy).coerceIn(safe.minY, maxStartY)
                        lp.flags = buildNetInfoWindowFlags(false)
                        lp.alpha = registerOpacityForOverlay(
                            id = OverlayOpacityCoordinator.ID_INFO,
                            left = lp.x,
                            top = lp.y,
                            widthPx = view.width.coerceAtLeast(dp(40)),
                            heightPx = view.height.coerceAtLeast(dp(24)),
                            touchThrough = false
                        )
                        applyCutoutMode(lp)
                        runCatching { wm.updateViewLayout(view, lp) }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (moved) {
                        val finalX = lp.x
                        val finalY = lp.y
                        lastAppliedInfoPosX = finalX
                        lastAppliedInfoPosY = finalY
                        lastAppliedInfoAutoShift = false
                        ioScope.launch {
                            container.settingsStore.update {
                                it.copy(
                                    infoAutoCornerShift = false,
                                    infoNextCornerMoveElapsedMs = 0L,
                                    infoPosX = finalX,
                                    infoPosY = finalY
                                )
                            }
                        }
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun applyInfoStyle(s: SupremeSettings) {
        val view = infoView ?: return
        val tv = infoTextView ?: return
        val styleKey = "${s.infoTextColorHex}|${s.infoBgColorHex}|${s.infoOpacity}|${s.infoTextSizeSp}|${s.infoBgEnabled}|${s.infoWidthDp}|${s.infoHeightDp}"
        if (styleKey == lastInfoStyleKey && (view.background != null) == s.infoBgEnabled) return
        lastInfoStyleKey = styleKey

        val textColor = OverlayColorUtils.parseColorSafe(s.infoTextColorHex, Color.parseColor("#EFF6FF"))
        val bgColor = OverlayColorUtils.parseColorSafe(s.infoBgColorHex, Color.parseColor("#0C1A26"))
        val effectiveOpacity = s.infoOpacity.coerceIn(0.15f, 1.0f)
        val alphaInt = (effectiveOpacity * 255f).roundToInt().coerceIn(38, 255)

        val safe = safeOverlayBoundsPx()
        val maxWidthPx = dp(s.infoWidthDp.coerceIn(35, 360)).coerceAtMost((safe.maxX - safe.minX).coerceAtLeast(dp(35)))
        val maxHeightPx = dp(s.infoHeightDp.coerceIn(35, 360)).coerceAtMost((safe.maxY - safe.minY).coerceAtLeast(dp(35)))
        val hPad = dp(if (s.infoWidthDp < 70) 5 else 10)
        val vPad = dp(if (s.infoHeightDp < 60) 4 else 8)
        if (view.paddingLeft != hPad || view.paddingTop != vPad) {
            view.setPadding(hPad, vPad, hPad, vPad)
        }
        tv.maxWidth = (maxWidthPx - hPad * 2).coerceAtLeast(dp(20))
        tv.maxHeight = (maxHeightPx - vPad * 2).coerceAtLeast(dp(20))

        if (s.infoBgEnabled) {
            // Fresh drawable guarantees outline & SurfaceFlinger layer refresh cleanly in sync with text
            val gd = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(Color.argb(alphaInt, Color.red(bgColor), Color.green(bgColor), Color.blue(bgColor)))
                cornerRadius = dp(13).toFloat()
            }
            view.background = gd
            view.clipToOutline = true
            view.invalidateOutline()
        } else {
            view.background = null
            view.clipToOutline = false
        }
        tv.background = null
        tv.setPadding(0, 0, 0, 0)
        tv.setTextColor(textColor)
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, s.infoTextSizeSp.coerceIn(5f, 22f))
        tv.alpha = if (s.infoBgEnabled) 1f else effectiveOpacity
        tv.requestLayout()
        tv.invalidate()
        view.requestLayout()
        view.invalidate()
    }

    private fun renderInfoIsolated() {
        val tv = infoTextView ?: return
        val view = infoView ?: return
        if (!view.isAttachedToWindow) return
        try {
            val s = settings
            val fields = s.selectedInfoFields()
            if (fields.isEmpty()) {
                if (lastRenderedInfoText != "No fields selected") {
                    lastRenderedInfoText = "No fields selected"
                    tv.text = "No fields selected"
                }
                return
            }
            val style = s.resolvedInfoDisplayStyle()
            val compact = s.resolvedTimerTimeFormat() == TimerTimeFormat.HYBRID
            val now = System.currentTimeMillis()
            val hasUsageAccess = getCachedUsageAccess()

            // Only fetch all-time foreground power streak when that field is actually selected (cached 5s)
            if (fields.contains(InfoWindowField.CURRENT_APP_AVG_POWER_ALL_TIME_W) && hasUsageAccess) {
                maybeRefreshAllTimePowerStreak(now)
            }
            if (s.screenTimeDisplayMode == "FULL" && (fields.contains(InfoWindowField.SCREEN_TIME_TODAY) || fields.contains(InfoWindowField.CURRENT_APP_USAGE_TODAY))) {
                maybeRefreshTodayRecoveredCache(now)
            }

            val lines = fields.map { field ->
                val parts = evaluateInfoFieldParts(field, compact, now, hasUsageAccess)
                OverlayDisplayFormatter.format(
                    icon = field.symbol,
                    parts = parts,
                    style = style
                )
            }
            val nextText = lines.joinToString("\n")
            if (nextText != lastRenderedInfoText) {
                lastRenderedInfoText = nextText
                tv.text = nextText
            }
            val nextDesc = fields.zip(lines).joinToString(", ") { (f, l) -> "${f.label}: $l" }
            if (nextDesc != lastRenderedInfoDesc) {
                lastRenderedInfoDesc = nextDesc
                view.contentDescription = nextDesc
            }
        } catch (t: Throwable) {
            OverlayDiagnosticsLogger.recordFailure(this, "FLOATING_INFO", "render", t)
        }
    }

    private fun maybeRefreshTodayRecoveredCache(nowMs: Long) {
        val today = TimeAndFormatUtils.todayLocalDate(nowMs)
        if (recFetchInFlight) return
        if (today == cachedRecDate && (nowMs - cachedRecFetchedMs) < 30_000L) return
        recFetchInFlight = true
        scope.launch {
            try {
                val (recScreenOn, recApps) = withContext(Dispatchers.IO) {
                    val recDao = container.database.recoveredScreenDao()
                    val usageDao = container.database.usageDao()
                    val mDev = usageDao.getHourlyDeviceAggregatesForDateSync(today)
                    val rDev = recDao.getRecoveredHourlyDeviceForDateSync(today)
                    val resolved = com.example.domain.ScreenTimeReconciler.resolveDayDisplayScreen(
                        localDate = today,
                        measuredHourlyByEpoch = mDev.associate { it.hourStartEpoch to it.screenOnMs },
                        recoveredHourlyByEpoch = rDev.associate { it.hourStartEpoch to (it.screenOnMs to it.osScreenOnMs) }
                    )
                    val appMap = recDao.getRecoveredHourlyAppsForDateSync(today)
                        .groupBy { it.packageName }
                        .mapValues { (_, list) -> list.sumOf { it.totalForegroundMs } }
                    resolved.recoveredMs to appMap
                }
                cachedRecDate = today
                cachedRecScreenOnMs = recScreenOn
                cachedRecAppByPkg = recApps
                cachedRecFetchedMs = nowMs
            } catch (_: Exception) {
            } finally {
                recFetchInFlight = false
            }
        }
    }

    private fun maybeRefreshAllTimePowerStreak(nowMs: Long) {
        val pkg = container.telemetryBus.foreground.value.packageName
        if (pkg == null) {
            cachedStreakPkg = null
            cachedStreakPowerW = null
            return
        }
        if (streakFetchInFlight) return
        if (pkg == cachedStreakPkg && (nowMs - cachedStreakFetchedMs) < 5_000L) return

        streakFetchInFlight = true
        val fgSnap = container.telemetryBus.foreground.value
        scope.launch {
            try {
                val avgW = withContext(Dispatchers.IO) {
                    val dao = container.database.usageDao()
                    val rawSessions = dao.getRawForegroundSessionsForApp(pkg).takeLast(120)
                    val slices = rawSessions.mapNotNull { rs ->
                        val e = rs.attributedEnergyJ ?: return@mapNotNull null
                        if (rs.onBatteryDurationMs <= 0L || e <= 0.0) return@mapNotNull null
                        ForegroundSessionPowerSlice(
                            startMs = rs.startTime,
                            endMs = rs.endTime,
                            durationMs = rs.onBatteryDurationMs,
                            energyJ = e
                        )
                    }
                    val allHourly = dao.getAllHourlyAggregatesForAppSync(pkg)
                    val allTimeEnergyJ = allHourly.mapNotNull { it.attributedEnergyJ }.sum() + fgSnap.activeSessionEnergyJ
                    val allTimeOnBatMs = allHourly.sumOf { it.onBatteryForegroundMs } + fgSnap.activeSessionElapsedMs
                    BatteryMathEngine.computeForegroundPowerStreakAvgW(
                        recentSessionsAsc = slices,
                        liveSessionStartMs = fgSnap.sessionStartEpochMs.takeIf { it > 0L },
                        liveSessionEndMs = nowMs,
                        liveSessionEnergyJ = fgSnap.activeSessionEnergyJ,
                        liveSessionDurationMs = fgSnap.activeSessionElapsedMs,
                        fallbackAllTimeEnergyJ = allTimeEnergyJ,
                        fallbackAllTimeOnBatteryMs = allTimeOnBatMs
                    )
                }
                cachedStreakPkg = pkg
                cachedStreakPowerW = avgW
                cachedStreakFetchedMs = System.currentTimeMillis()
            } catch (_: Exception) {
            } finally {
                streakFetchInFlight = false
            }
        }
    }

    private fun evaluateInfoFieldParts(
        field: InfoWindowField,
        compact: Boolean,
        nowMs: Long,
        hasUsageAccess: Boolean
    ): FormattedMetricParts {
        val bus = container.telemetryBus
        val bat = bus.battery.value
        val fg = bus.foreground.value
        val today = bus.todayCounters.value
        val m4 = bus.mode4.value

        if (field.requiresUsageAccess && !hasUsageAccess) {
            return FormattedMetricParts("—")
        }

        return when (field) {
            // 1. Battery & electrical (8)
            InfoWindowField.BATTERY_PCT -> if (bat.levelPct >= 0) {
                FormattedMetricParts("${bat.levelPct}", "%")
            } else FormattedMetricParts("—")
            InfoWindowField.REMAINING_CHARGE_MAH -> bat.remainingChargeMah?.let {
                FormattedMetricParts(String.format(Locale.US, "%.0f", it), " mAh")
            } ?: FormattedMetricParts("—")
            InfoWindowField.CURRENT_MA -> bat.currentMa?.let {
                FormattedMetricParts(TimeAndFormatUtils.formatCurrentPerSecValue(it), " mAh")
            } ?: FormattedMetricParts("—")
            InfoWindowField.VOLTAGE_V -> bat.voltageV?.let {
                FormattedMetricParts(String.format(Locale.US, "%.2f", it), " V")
            } ?: FormattedMetricParts("—")
            InfoWindowField.CURRENT_POWER_W -> bat.powerWatts?.let {
                FormattedMetricParts(String.format(Locale.US, "%.2f", it), " W")
            } ?: FormattedMetricParts("—")
            InfoWindowField.BATTERY_TEMP_C -> bat.temperatureC?.let {
                FormattedMetricParts(String.format(Locale.US, "%.1f", it), "°C")
            } ?: FormattedMetricParts("—")
            InfoWindowField.CHARGING_STATUS -> FormattedMetricParts(bat.statusLabel)
            InfoWindowField.SCREEN_STATE -> FormattedMetricParts(if (fg.isScreenOn) "On" else "Off")

            // 2. Battery consumption (5)
            InfoWindowField.ON_BATTERY_TIME -> FormattedMetricParts(
                TimeAndFormatUtils.formatFloatingTimerDuration(today.totalAppOnBatteryMs, compact)
            )
            InfoWindowField.ATTRIBUTED_BATTERY_TODAY_MAH -> if (today.totalAppAttributedMah > 0.0) {
                FormattedMetricParts(String.format(Locale.US, "%.0f", today.totalAppAttributedMah), " mAh")
            } else FormattedMetricParts("—")
            InfoWindowField.DEVICE_DISCHARGE_TODAY_MAH -> today.totalDischargeMah?.let {
                FormattedMetricParts(String.format(Locale.US, "%.0f", it), " mAh")
            } ?: FormattedMetricParts("—")
            InfoWindowField.ENERGY_CONSUMPTION_TODAY_J -> if (today.totalDischargeEnergyJ > 0.0) {
                if (today.totalDischargeEnergyJ >= 1000.0) {
                    FormattedMetricParts(String.format(Locale.US, "%.2f", today.totalDischargeEnergyJ / 1000.0), " kJ")
                } else {
                    FormattedMetricParts(String.format(Locale.US, "%.0f", today.totalDischargeEnergyJ), " J")
                }
            } else FormattedMetricParts("—")
            InfoWindowField.AVG_CURRENT_TODAY_MA -> {
                val avgMa = BatteryMathEngine.computeAverageCurrentMa(
                    if (today.totalAppAttributedMah > 0.0) today.totalAppAttributedMah else null,
                    today.totalAppOnBatteryMs
                )
                avgMa?.let { FormattedMetricParts(TimeAndFormatUtils.formatCurrentPerSecValue(it), " mAh") } ?: FormattedMetricParts("—")
            }

            // 3. Battery session (4)
            InfoWindowField.SESSION_DELTA_MAH -> bat.activeSessionDeltaMah?.let {
                val sign = if (bat.isCharging) "+" else "-"
                FormattedMetricParts(String.format(Locale.US, "%s%.0f", sign, it), " mAh")
            } ?: FormattedMetricParts("—")
            InfoWindowField.SESSION_AVG_RATE_MAH_H -> bat.activeSessionAvgRateMahPerHr?.let {
                FormattedMetricParts(String.format(Locale.US, "%.0f", it), " mAh/h")
            } ?: FormattedMetricParts("—")
            InfoWindowField.SESSION_AVG_POWER_W -> bat.activeSessionAvgPowerW?.let {
                FormattedMetricParts(String.format(Locale.US, "%.2f", it), " W")
            } ?: FormattedMetricParts("—")
            InfoWindowField.SESSION_AVG_SCREEN_ON_POWER_W -> bat.activeSessionScreenOnAvgPowerW?.let {
                FormattedMetricParts(String.format(Locale.US, "%.2f", it), " W")
            } ?: FormattedMetricParts("—")

            // 4. Screen-time & app (5) — Info Window time-only fields respect Complete/Full mode
            InfoWindowField.SCREEN_TIME_TODAY -> {
                val recExtra = if (settings.screenTimeDisplayMode == "FULL" && cachedRecDate == TimeAndFormatUtils.todayLocalDate(nowMs)) {
                    cachedRecScreenOnMs
                } else 0L
                val shownMs = (today.screenOnMs + recExtra).coerceAtMost(com.example.domain.ScreenTimeReconciler.dayLengthMs(TimeAndFormatUtils.todayLocalDate(nowMs)))
                FormattedMetricParts(TimeAndFormatUtils.formatFloatingTimerDuration(shownMs, compact))
            }
            InfoWindowField.CURRENT_APP_USAGE_TODAY -> if (fg.packageName != null) {
                val recAppExtra = if (settings.screenTimeDisplayMode == "FULL" && cachedRecDate == TimeAndFormatUtils.todayLocalDate(nowMs)) {
                    cachedRecAppByPkg[fg.packageName] ?: 0L
                } else 0L
                FormattedMetricParts(TimeAndFormatUtils.formatFloatingTimerDuration(fg.currentAppTodayFgMs + recAppExtra, compact))
            } else FormattedMetricParts("—")
            InfoWindowField.CURRENT_APP_SESSION -> if (fg.packageName != null) {
                FormattedMetricParts(TimeAndFormatUtils.formatFloatingTimerDuration(fg.activeSessionElapsedMs, compact))
            } else FormattedMetricParts("—")
            InfoWindowField.CURRENT_APP_NAME -> FormattedMetricParts(fg.appName?.take(20) ?: "—")
            InfoWindowField.CURRENT_APP_BATTERY_TODAY_MAH -> fg.currentAppTodayMah?.let {
                FormattedMetricParts(String.format(Locale.US, "%.0f", it), " mAh")
            } ?: FormattedMetricParts("—")

            // 5. App & device power (7)
            InfoWindowField.CURRENT_APP_AVG_POWER_TODAY_W -> fg.currentAppTodayAvgPowerW?.let {
                FormattedMetricParts(String.format(Locale.US, "%.2f", it), " W")
            } ?: FormattedMetricParts("—")
            InfoWindowField.CURRENT_APP_AVG_POWER_ALL_TIME_W -> {
                val w = if (fg.packageName == cachedStreakPkg) cachedStreakPowerW else null
                w?.let { FormattedMetricParts(String.format(Locale.US, "%.2f", it), " W") } ?: FormattedMetricParts("—")
            }
            InfoWindowField.AVG_TOTAL_POWER_TODAY_SCREEN_ON_W -> today.avgTotalPowerTodayScreenOnW?.let {
                FormattedMetricParts(String.format(Locale.US, "%.2f", it), " W")
            } ?: FormattedMetricParts("—")
            InfoWindowField.CURRENT_APP_AVG_POWER_1M_W -> fg.currentAppAvgPower1mW?.let {
                FormattedMetricParts(String.format(Locale.US, "%.2f", it), " W")
            } ?: FormattedMetricParts("—")
            InfoWindowField.CURRENT_APP_AVG_POWER_5M_W -> fg.currentAppAvgPower5mW?.let {
                FormattedMetricParts(String.format(Locale.US, "%.2f", it), " W")
            } ?: FormattedMetricParts("—")
            InfoWindowField.WHOLE_DEVICE_AVG_POWER_1M_W -> bat.wholeDeviceAvgPower1mW?.let {
                FormattedMetricParts(String.format(Locale.US, "%.2f", it), " W")
            } ?: FormattedMetricParts("—")
            InfoWindowField.WHOLE_DEVICE_AVG_POWER_5M_W -> bat.wholeDeviceAvgPower5mW?.let {
                FormattedMetricParts(String.format(Locale.US, "%.2f", it), " W")
            } ?: FormattedMetricParts("—")

            // 6. mAh Meter & Runtime Predictions (4)
            InfoWindowField.MAH_METER_SCREEN_ON_TIME -> if (m4.active) {
                val normSot = (today.screenOnMs - m4.baselineSotMs).coerceAtLeast(0L)
                FormattedMetricParts(TimeAndFormatUtils.formatFloatingTimerDuration(normSot, compact))
            } else FormattedMetricParts("—")
            InfoWindowField.MAH_METER_ATTRIBUTED_MAH -> if (m4.active) {
                val normMah = (today.totalAppAttributedMah - m4.baselineAppMah).coerceAtLeast(0.0)
                FormattedMetricParts(String.format(Locale.US, "%.0f", normMah), " mAh")
            } else FormattedMetricParts("—")
            InfoWindowField.EST_SCREEN_ON_TIME_REMAINING -> {
                val res = BatteryMathEngine.evaluateScreenOnRemaining(
                    isCharging = bat.isCharging,
                    remainingMah = bat.remainingChargeMah,
                    voltageV = bat.voltageV,
                    lastTelemetryEpochMs = bat.lastMeasurementEpochMs,
                    nowMs = nowMs,
                    screenOnEnergyJ = today.screenOnEnergyJ,
                    screenOnCoveredMs = today.screenOnCoveredMs,
                    screenOnValidIntervals = today.screenOnValidIntervals
                )
                FormattedMetricParts(
                    res.remainingMs?.let { TimeAndFormatUtils.formatFloatingTimerDuration(it, compact) }
                        ?: (res.statusText ?: "—")
                )
            }
            InfoWindowField.EST_CURRENT_APP_TIME_REMAINING -> {
                val res = BatteryMathEngine.evaluateCurrentAppRemaining(
                    isCharging = bat.isCharging,
                    hasCurrentApp = fg.packageName != null,
                    remainingMah = bat.remainingChargeMah,
                    voltageV = bat.voltageV,
                    lastTelemetryEpochMs = bat.lastMeasurementEpochMs,
                    nowMs = nowMs,
                    appTodayEnergyJ = fg.currentAppTodayEnergyJ,
                    appTodayAttributedMs = fg.currentAppTodayOnBatteryMs,
                    appValidSamples = fg.currentAppTodaySampleCount
                )
                FormattedMetricParts(
                    res.remainingMs?.let { TimeAndFormatUtils.formatFloatingTimerDuration(it, compact) }
                        ?: (res.statusText ?: "—")
                )
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // FLOATING LIVE NETWORK INFO WINDOW (GLASSMORPHIC, ICON-HEAVY, TOUCH-THROUGH & GESTURES)
    // ---------------------------------------------------------------------------------------------

    private fun buildNetInfoWindowFlags(touchThrough: Boolean): Int {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        if (touchThrough) {
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        return flags
    }

    private fun getCachedUsageAccess(forceRefreshIfStale: Boolean = false): Boolean {
        val nowEl = SystemClock.elapsedRealtime()
        if (cachedUsageAccessCheckedAtMs == 0L || (forceRefreshIfStale && nowEl - cachedUsageAccessCheckedAtMs > 4_000L)) {
            refreshUsageAccessCacheAsync()
            if (cachedUsageAccessCheckedAtMs == 0L) {
                // First cold check so initial attach doesn't falsely fail before async refresh lands
                cachedHasUsageAccess = PermissionChecker.hasUsageAccess(this)
                cachedUsageAccessCheckedAtMs = nowEl
            }
        }
        return cachedHasUsageAccess
    }

    private fun refreshUsageAccessCacheAsync() {
        ioScope.launch {
            val granted = runCatching { PermissionChecker.hasUsageAccess(this@OverlayService) }.getOrDefault(false)
            cachedHasUsageAccess = granted
            cachedUsageAccessCheckedAtMs = SystemClock.elapsedRealtime()
        }
    }

    private fun registerOpacityForOverlay(
        id: String,
        left: Int,
        top: Int,
        widthPx: Int,
        heightPx: Int,
        touchThrough: Boolean
    ): Float {
        val bounds = Rect(left, top, left + widthPx.coerceAtLeast(1), top + heightPx.coerceAtLeast(1))
        return OverlayOpacityCoordinator.registerOrUpdate(
            context = this,
            id = id,
            rectPx = bounds,
            requestedAlpha = 1.0f,
            touchThrough = touchThrough
        ) { nextAlpha ->
            mainHandler.post {
                val (v, lp) = when (id) {
                    OverlayOpacityCoordinator.ID_TIMER -> timerView to timerParams
                    OverlayOpacityCoordinator.ID_INFO -> infoView to infoParams
                    OverlayOpacityCoordinator.ID_NET_INFO -> netInfoView to netInfoParams
                    else -> null to null
                }
                if (v != null && lp != null && v.isAttachedToWindow && abs(lp.alpha - nextAlpha) > 0.005f) {
                    lp.alpha = nextAlpha
                    runCatching { wm.updateViewLayout(v, lp) }
                }
            }
        }
    }

    private fun syncNetInfoOverlayIsolated(s: SupremeSettings) {
        try {
            if (!s.floatingNetInfoEnabled) {
                removeNetInfoViewSafe()
                container.telemetryBus.updateOverlayRuntime {
                    it.copy(netInfoStatus = OverlayStatus.OFF, netInfoAttached = false, netInfoLastError = null)
                }
                return
            }

            if (!Settings.canDrawOverlays(this)) {
                removeNetInfoViewSafe()
                container.telemetryBus.updateOverlayRuntime {
                    it.copy(
                        netInfoStatus = OverlayStatus.WAITING_FOR_PERMISSIONS,
                        netInfoAttached = false,
                        netInfoLastError = "Draw over apps required"
                    )
                }
                return
            }

            val flags = buildNetInfoWindowFlags(s.netInfoTouchThrough)
            val widthPx = dp(s.netInfoWidthDp.coerceIn(120, 380))
            val safe = safeOverlayBoundsPx()
            val estHeightPx = (netInfoView?.height ?: 0).takeIf { it > 0 } ?: dp(s.netInfoHeightDp.coerceIn(64, 380))
            val cornerMode = s.resolvedNetInfoCornerMode()
            val topMargin = safe.minY + dp(8)
            val bottomMargin = (safe.screenH - safe.maxY) + dp(8)
            val cornerTarget = OverlayPositionCalculator.computeNetInfoCornerTargetPx(
                screenWidthPx = safe.screenW,
                screenHeightPx = safe.screenH,
                windowWidthPx = widthPx,
                windowHeightPx = estHeightPx,
                cornerMode = cornerMode,
                edgeMarginX = dp(10),
                topMarginY = topMargin,
                bottomMarginY = bottomMargin,
                safeMinX = safe.minX,
                safeMaxX = safe.maxX
            )
            val maxStartX = (safe.maxX - widthPx).coerceAtLeast(safe.minX)
            val maxStartY = (safe.maxY - estHeightPx).coerceAtLeast(safe.minY)
            val targetX = cornerTarget?.first ?: s.netInfoPosX.coerceIn(safe.minX, maxStartX)
            val targetY = cornerTarget?.second ?: s.netInfoPosY.coerceIn(safe.minY, maxStartY)

            val netTouchModeChanged = lastAppliedNetInfoTouchThrough != null &&
                lastAppliedNetInfoTouchThrough != s.netInfoTouchThrough
            if (netInfoView == null || !netInfoViewAddedToWm || netTouchModeChanged) {
                removeNetInfoViewSafe()
                val refs = buildNetInfoHudView()
                val layout = refs.root.apply {
                    isClickable = !s.netInfoTouchThrough
                    isLongClickable = !s.netInfoTouchThrough
                    isFocusable = false
                    importantForAccessibility = if (s.netInfoTouchThrough) {
                        View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                    } else {
                        View.IMPORTANT_FOR_ACCESSIBILITY_YES
                    }
                }
                val lp = WindowManager.LayoutParams(
                    widthPx,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    overlayWindowType(),
                    flags,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    title = "SupremeOnNetInfo"
                    gravity = Gravity.TOP or Gravity.START
                    x = targetX
                    y = targetY
                    alpha = registerOpacityForOverlay(
                        id = OverlayOpacityCoordinator.ID_NET_INFO,
                        left = targetX,
                        top = targetY,
                        widthPx = widthPx,
                        heightPx = estHeightPx,
                        touchThrough = s.netInfoTouchThrough
                    )
                    applyCutoutMode(this)
                }
                if (s.netInfoTouchThrough) {
                    layout.setOnTouchListener(null)
                } else {
                    attachNetInfoTouchGesture(layout, lp, refs)
                }
                layout.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                    if (v === netInfoView && netInfoViewAddedToWm && v.width > 0 && v.height > 0) {
                        val mode = settings.resolvedNetInfoCornerMode()
                        val sBounds = safeOverlayBoundsPx()
                        val target = if (mode != NetInfoCornerMode.FREE) {
                            OverlayPositionCalculator.computeNetInfoCornerTargetPx(
                                screenWidthPx = sBounds.screenW,
                                screenHeightPx = sBounds.screenH,
                                windowWidthPx = v.width,
                                windowHeightPx = v.height,
                                cornerMode = mode,
                                edgeMarginX = dp(10),
                                topMarginY = sBounds.minY + dp(8),
                                bottomMarginY = (sBounds.screenH - sBounds.maxY) + dp(8),
                                safeMinX = sBounds.minX,
                                safeMaxX = sBounds.maxX
                            )
                        } else {
                            val mx = (sBounds.maxX - v.width).coerceAtLeast(sBounds.minX)
                            val my = (sBounds.maxY - v.height).coerceAtLeast(sBounds.minY)
                            lp.x.coerceIn(sBounds.minX, mx) to lp.y.coerceIn(sBounds.minY, my)
                        }
                        val nx = target?.first ?: lp.x
                        val ny = target?.second ?: lp.y
                        val nextAlpha = registerOpacityForOverlay(
                            id = OverlayOpacityCoordinator.ID_NET_INFO,
                            left = nx,
                            top = ny,
                            widthPx = v.width,
                            heightPx = v.height,
                            touchThrough = settings.netInfoTouchThrough
                        )
                        if (nx != lp.x || ny != lp.y || abs(lp.alpha - nextAlpha) > 0.005f) {
                            mainHandler.post {
                                if (v === netInfoView && netInfoViewAddedToWm) {
                                    lp.x = nx
                                    lp.y = ny
                                    lp.alpha = nextAlpha
                                    applyCutoutMode(lp)
                                    runCatching { wm.updateViewLayout(v, lp) }
                                }
                            }
                        }
                    }
                }
                layout.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) {
                        if (netInfoView === v) {
                            container.telemetryBus.updateOverlayRuntime {
                                it.copy(
                                    netInfoStatus = OverlayStatus.ACTIVE,
                                    netInfoAttached = true,
                                    netInfoHeartbeatElapsedMs = SystemClock.elapsedRealtime(),
                                    netInfoLastError = null
                                )
                            }
                            renderNetInfoIsolated()
                        }
                    }

                    override fun onViewDetachedFromWindow(v: View) {
                        if (netInfoView === v) {
                            container.telemetryBus.updateOverlayRuntime {
                                it.copy(
                                    netInfoAttached = false,
                                    netInfoStatus = if (settings.floatingNetInfoEnabled) OverlayStatus.RECOVERING else OverlayStatus.OFF
                                )
                            }
                        }
                    }
                })
                wm.addView(layout, lp)
                netInfoView = layout
                netInfoParams = lp
                netInfoRefs = refs
                netInfoViewAddedToWm = true
                netInfoAddedAtElapsedMs = SystemClock.elapsedRealtime()
                lastAppliedNetInfoPosX = s.netInfoPosX
                lastAppliedNetInfoPosY = s.netInfoPosY
                lastAppliedNetInfoTouchThrough = s.netInfoTouchThrough
            } else {
                val lp = netInfoParams!!
                lp.flags = flags
                lp.width = widthPx
                lp.height = WindowManager.LayoutParams.WRAP_CONTENT
                if (cornerTarget != null) {
                    lp.x = cornerTarget.first
                    lp.y = cornerTarget.second
                } else {
                    val positionChangedExternally =
                        s.netInfoPosX != lastAppliedNetInfoPosX || s.netInfoPosY != lastAppliedNetInfoPosY
                    if (positionChangedExternally) {
                        lp.x = s.netInfoPosX.coerceIn(safe.minX, maxStartX)
                        lp.y = s.netInfoPosY.coerceIn(safe.minY, maxStartY)
                        lastAppliedNetInfoPosX = s.netInfoPosX
                        lastAppliedNetInfoPosY = s.netInfoPosY
                    } else {
                        lp.x = lp.x.coerceIn(safe.minX, maxStartX)
                        lp.y = lp.y.coerceIn(safe.minY, maxStartY)
                    }
                }
                lp.alpha = registerOpacityForOverlay(
                    id = OverlayOpacityCoordinator.ID_NET_INFO,
                    left = lp.x,
                    top = lp.y,
                    widthPx = widthPx,
                    heightPx = estHeightPx,
                    touchThrough = s.netInfoTouchThrough
                )
                wm.updateViewLayout(netInfoView, lp)
            }

            applyNetInfoStyle(s)
            val attached = netInfoView?.isAttachedToWindow == true
            container.telemetryBus.updateOverlayRuntime {
                it.copy(
                    netInfoStatus = if (attached) OverlayStatus.ACTIVE else OverlayStatus.STARTING,
                    netInfoAttached = attached,
                    netInfoHeartbeatElapsedMs = if (attached) SystemClock.elapsedRealtime() else it.netInfoHeartbeatElapsedMs,
                    netInfoLastError = null
                )
            }
        } catch (t: Throwable) {
            OverlayDiagnosticsLogger.recordFailure(this, "FLOATING_NET_INFO", "sync", t)
            removeNetInfoViewSafe()
            container.telemetryBus.updateOverlayRuntime {
                it.copy(
                    netInfoStatus = OverlayStatus.FAILED,
                    netInfoAttached = false,
                    netInfoLastError = t.message ?: t.javaClass.simpleName
                )
            }
        }
    }

    private fun buildNetInfoHudView(): NetInfoHudRefs {
        val sansMedium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val monoNums = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.START or Gravity.TOP
            clipToOutline = true
            elevation = dp(10).toFloat()
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        }

        // Section 1: Balanced two-column DOWNLOAD & UPLOAD (toolbar-free)
        val speedRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val dlCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.START
        }
        val dlLabelTv = TextView(this).apply {
            typeface = sansMedium
            text = "DOWNLOAD"
            letterSpacing = 0.06f
            setTextColor(Color.parseColor("#D922D3EE"))
            maxLines = 1
            includeFontPadding = false
        }
        val dlSpeedTv = TextView(this).apply {
            typeface = monoNums
            fontFeatureSettings = "tnum"
            setTextColor(Color.parseColor("#F8FAFC"))
            setShadowLayer(2f, 0f, 1f, Color.argb(180, 0, 0, 0))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
        }
        dlCol.addView(dlLabelTv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        dlCol.addView(dlSpeedTv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(1)
        })

        val ulCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }
        val ulLabelTv = TextView(this).apply {
            typeface = sansMedium
            text = "UPLOAD"
            letterSpacing = 0.06f
            setTextColor(Color.parseColor("#D9C084FC"))
            maxLines = 1
            includeFontPadding = false
        }
        val ulSpeedTv = TextView(this).apply {
            typeface = monoNums
            fontFeatureSettings = "tnum"
            setTextColor(Color.parseColor("#E9D5FF"))
            setShadowLayer(2f, 0f, 1f, Color.argb(180, 0, 0, 0))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
        }
        ulCol.addView(ulLabelTv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        ulCol.addView(ulSpeedTv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(1)
        })

        speedRow.addView(dlCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) })
        speedRow.addView(ulCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(speedRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // Section 2: Dual-line miniature sparkline
        val sparklineView = NetInfoSparklineView(this)
        root.addView(sparklineView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(26)).apply {
            topMargin = dp(5)
        })

        // Section 3: Session total transferred data & session duration
        val sessionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val sessionDataGroup = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
        }
        val sessionDataIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_net_data)
            setColorFilter(Color.parseColor("#38BDF8"))
        }
        val sessionDataTv = TextView(this).apply {
            typeface = sansMedium
            fontFeatureSettings = "tnum"
            setTextColor(Color.parseColor("#CBD5E1"))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
        }
        sessionDataGroup.addView(sessionDataIcon, LinearLayout.LayoutParams(dp(11), dp(11)).apply { marginEnd = dp(4) })
        sessionDataGroup.addView(sessionDataTv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val sessionTimerGroup = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }
        val sessionTimerIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_net_timer)
            setColorFilter(Color.parseColor("#94A3B8"))
        }
        val sessionTimerTv = TextView(this).apply {
            typeface = sansMedium
            fontFeatureSettings = "tnum"
            setTextColor(Color.parseColor("#CBD5E1"))
            maxLines = 1
            includeFontPadding = false
        }
        sessionTimerGroup.addView(sessionTimerIcon, LinearLayout.LayoutParams(dp(11), dp(11)).apply { marginEnd = dp(3) })
        sessionTimerGroup.addView(sessionTimerTv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        sessionRow.addView(sessionDataGroup, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
        sessionRow.addView(sessionTimerGroup, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        root.addView(sessionRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(4)
        })

        // Section 4: Cleanly aligned additional stats (controlled by main app settings)
        val detailsGroup = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val sessionSplitTv = TextView(this).apply {
            typeface = sansMedium
            fontFeatureSettings = "tnum"
            setTextColor(Color.parseColor("#94A3B8"))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
        }
        val peakRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val peakIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_net_peak)
            setColorFilter(Color.parseColor("#FBBF24"))
        }
        val peakTv = TextView(this).apply {
            typeface = sansMedium
            fontFeatureSettings = "tnum"
            setTextColor(Color.parseColor("#FDE68A"))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
        }
        peakRow.addView(peakIcon, LinearLayout.LayoutParams(dp(11), dp(11)).apply { marginEnd = dp(4) })
        peakRow.addView(peakTv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val extraLine1Tv = TextView(this).apply {
            typeface = sansMedium
            fontFeatureSettings = "tnum"
            setTextColor(Color.parseColor("#CBD5E1"))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
        }

        detailsGroup.addView(sessionSplitTv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(3) })
        detailsGroup.addView(peakRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(3) })
        detailsGroup.addView(extraLine1Tv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(3) })
        root.addView(detailsGroup, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(2)
        })

        return NetInfoHudRefs(
            root = root,
            speedRow = speedRow,
            dlCol = dlCol,
            dlLabelTv = dlLabelTv,
            dlSpeedTv = dlSpeedTv,
            ulCol = ulCol,
            ulLabelTv = ulLabelTv,
            ulSpeedTv = ulSpeedTv,
            sparklineView = sparklineView,
            sessionRow = sessionRow,
            sessionDataGroup = sessionDataGroup,
            sessionDataIcon = sessionDataIcon,
            sessionDataTv = sessionDataTv,
            sessionTimerGroup = sessionTimerGroup,
            sessionTimerIcon = sessionTimerIcon,
            sessionTimerTv = sessionTimerTv,
            detailsGroup = detailsGroup,
            sessionSplitTv = sessionSplitTv,
            peakRow = peakRow,
            peakIcon = peakIcon,
            peakTv = peakTv,
            extraLine1Tv = extraLine1Tv
        )
    }

    private fun applyNetInfoStyle(s: SupremeSettings, accentOverride: Int? = null) {
        val refs = netInfoRefs ?: return
        val preset = s.resolvedNetInfoSizePreset()
        val fontSp = s.netInfoTextSizeSp.coerceIn(7f, 22f)
        val opacity = s.netInfoOpacity.coerceIn(0.15f, 1.0f)
        val accent = accentOverride ?: lastNetInfoBorderAccent

        val hPad = when (preset) {
            NetInfoSizePreset.COMPACT -> dp(8)
            NetInfoSizePreset.LARGE -> dp(12)
            else -> dp(10)
        }
        val vPad = when (preset) {
            NetInfoSizePreset.COMPACT -> dp(6)
            NetInfoSizePreset.LARGE -> dp(9)
            else -> dp(8)
        }
        refs.root.setPadding(hPad, vPad, hPad, vPad)

        if (accent != lastNetInfoBorderAccent || abs(opacity - lastNetInfoStyledOpacity) > 0.01f || refs.root.background == null) {
            lastNetInfoBorderAccent = accent
            lastNetInfoStyledOpacity = opacity
            refs.root.background = FloatingNetInfoStyle.buildGlassBackground(
                opacity = opacity,
                accentColor = accent,
                cornerRadiusPx = dp(16).toFloat(),
                strokeWidthPx = maxOf(1, dp(1))
            )
        }

        val speedSp = (fontSp + 0.8f).coerceIn(8.5f, 22f)
        val labelSp = (fontSp - 2.8f).coerceIn(6.5f, 11f)
        val metaSp = (fontSp - 1.5f).coerceIn(7.0f, 18f)
        val detailSp = (fontSp - 1.8f).coerceIn(6.8f, 16f)

        refs.dlLabelTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, labelSp)
        refs.ulLabelTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, labelSp)
        refs.dlSpeedTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, speedSp)
        refs.ulSpeedTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, (speedSp - 0.3f).coerceAtLeast(8.0f))
        refs.sessionDataTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, metaSp)
        refs.sessionTimerTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, metaSp)
        refs.sessionSplitTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, detailSp)
        refs.peakTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, detailSp)
        refs.extraLine1Tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, detailSp)

        val sparkH = when {
            s.netInfoExpanded -> dp(34)
            preset == NetInfoSizePreset.COMPACT -> dp(20)
            preset == NetInfoSizePreset.LARGE -> dp(30)
            else -> dp(24)
        }
        val sparkLp = refs.sparklineView.layoutParams
        if (sparkLp != null && sparkLp.height != sparkH) {
            sparkLp.height = sparkH
            refs.sparklineView.layoutParams = sparkLp
        }
    }

    private fun attachNetInfoTouchGesture(
        view: View,
        lp: WindowManager.LayoutParams,
        @Suppress("UNUSED_PARAMETER") refs: NetInfoHudRefs
    ) {
        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false
        val touchSlop = maxOf(ViewConfiguration.get(this).scaledTouchSlop, dp(6))

        val detector = GestureDetector(
            this,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                    if (moved) return false
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    container.advancedNetworkMonitor.refreshSignalNow()
                    renderNetInfoIsolated()
                    return true
                }

                override fun onDoubleTap(e: MotionEvent): Boolean {
                    if (moved) return false
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    ioScope.launch {
                        container.settingsStore.update { cur ->
                            cur.copy(netInfoExpanded = !cur.netInfoExpanded)
                        }
                    }
                    return true
                }

                override fun onLongPress(e: MotionEvent) {
                    if (moved) return
                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    runCatching { startActivity(openNetworkTabIntent(this@OverlayService)) }
                }
            }
        )

        view.setOnTouchListener { _, event ->
            detector.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = lp.x
                    initialY = lp.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    view.scaleX = 0.985f
                    view.scaleY = 0.985f
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (!moved && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        moved = true
                    }
                    if (moved && !settings.netInfoPinned) {
                        val safe = safeOverlayBoundsPx()
                        val maxX = (safe.maxX - view.width.coerceAtLeast(dp(60))).coerceAtLeast(safe.minX)
                        val maxY = (safe.maxY - view.height.coerceAtLeast(dp(40))).coerceAtLeast(safe.minY)
                        lp.x = (initialX + dx).coerceIn(safe.minX, maxX)
                        lp.y = (initialY + dy).coerceIn(safe.minY, maxY)
                        runCatching { wm.updateViewLayout(view, lp) }
                        registerOpacityForOverlay(
                            id = OverlayOpacityCoordinator.ID_NET_INFO,
                            left = lp.x,
                            top = lp.y,
                            widthPx = view.width.coerceAtLeast(dp(60)),
                            heightPx = view.height.coerceAtLeast(dp(40)),
                            touchThrough = false
                        )
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.scaleX = 1.0f
                    view.scaleY = 1.0f
                    if (moved && !settings.netInfoPinned) {
                        val finalX = lp.x
                        val finalY = lp.y
                        lastAppliedNetInfoPosX = finalX
                        lastAppliedNetInfoPosY = finalY
                        ioScope.launch {
                            container.settingsStore.update {
                                it.copy(
                                    netInfoPosX = finalX,
                                    netInfoPosY = finalY,
                                    netInfoCornerMode = NetInfoCornerMode.FREE.key
                                )
                            }
                        }
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun renderNetInfoIsolated() {
        val view = netInfoView ?: return
        val refs = netInfoRefs ?: return
        if (!view.isAttachedToWindow) return
        try {
            val s = settings
            val fields = s.selectedNetInfoFields().toSet()
            val speed = container.advancedNetworkMonitor.speedSnapshot.value
            val liveState = container.advancedNetworkMonitor.liveStateSnapshot.value
            val liveNet = container.telemetryBus.network.value
            val unit = SpeedDisplayUnit.fromKey(s.advancedNetworkSpeedUnit)
            val compactPreset = s.resolvedNetInfoSizePreset() == NetInfoSizePreset.COMPACT

            // Speed-responsive subtle border glow matching current visual direction
            val speedAccent = FloatingNetInfoStyle.resolveSpeedAccentColor(speed.instCombinedBytesPerSec)
            applyNetInfoStyle(s, speedAccent)

            // Section 1: Balanced two-column DOWNLOAD & UPLOAD with automatic unit from app settings
            val showSpeedBoth = LiveNetworkInfoField.INSTANT_SPEED in fields
            val showDl = showSpeedBoth || LiveNetworkInfoField.INSTANT_DOWNLOAD in fields
            val showUl = showSpeedBoth || LiveNetworkInfoField.INSTANT_UPLOAD in fields
            refs.speedRow.visibility = if (showDl || showUl) View.VISIBLE else View.GONE
            refs.dlCol.visibility = if (showDl) View.VISIBLE else View.GONE
            refs.ulCol.visibility = if (showUl) View.VISIBLE else View.GONE
            if (showDl) {
                refs.dlSpeedTv.text = "↓ ${formatHudSpeedNumber(speed.instDownloadBytesPerSec, unit)} ${unit.label}"
            }
            if (showUl) {
                refs.ulSpeedTv.text = "↑ ${formatHudSpeedNumber(speed.instUploadBytesPerSec, unit)} ${unit.label}"
            }

            // Section 2: Dual-line miniature sparkline (last 60 seconds)
            val showSparkline = LiveNetworkInfoField.MINI_SPARKLINE in fields
            refs.sparklineView.visibility = if (showSparkline) View.VISIBLE else View.GONE
            if (showSparkline) {
                refs.sparklineView.updatePoints(speed.sparklinePoints)
            }

            // Section 3: Session Total Transferred Data & Session Duration
            val showSessData = LiveNetworkInfoField.SESSION_TOTAL_DATA in fields
            val showSessTimer = LiveNetworkInfoField.SESSION_TIMER in fields
            refs.sessionRow.visibility = if (showSessData || showSessTimer) View.VISIBLE else View.GONE
            refs.sessionDataGroup.visibility = if (showSessData) View.VISIBLE else View.GONE
            refs.sessionTimerGroup.visibility = if (showSessTimer) View.VISIBLE else View.GONE

            if (showSessData) {
                val combinedStr = TimeAndFormatUtils.formatBytes(speed.sessionCombinedBytes)
                refs.sessionDataTv.text = if (!s.netInfoExpanded && !compactPreset && !showSessTimer) {
                    "$combinedStr (↓${formatCompactBytes(speed.sessionDownloadedBytes)} ↑${formatCompactBytes(speed.sessionUploadedBytes)})"
                } else {
                    combinedStr
                }
            }
            if (showSessTimer) {
                val startMs = liveState.sessionStartTimeMs.takeIf { it > 0L } ?: speed.sessionStartMs
                val elapsedMs = if (startMs > 0L) (System.currentTimeMillis() - startMs).coerceAtLeast(0L) else 0L
                refs.sessionTimerTv.text = TimeAndFormatUtils.formatFloatingTimerDuration(
                    elapsedMs,
                    compact = compactPreset
                )
            }

            // Section 4: Additional optional stats (no toolbar / connection band / signal bars)
            val showPeak = LiveNetworkInfoField.SESSION_PEAK_SPEED in fields
            val showAvg = LiveNetworkInfoField.AVG_SPEED in fields
            val showWinData = LiveNetworkInfoField.WINDOW_TRANSFERRED in fields
            val showToday = LiveNetworkInfoField.TODAY_DATA_USED in fields

            val showSessionSplit = showSessData && s.netInfoExpanded
            refs.sessionSplitTv.visibility = if (showSessionSplit) View.VISIBLE else View.GONE
            if (showSessionSplit) {
                refs.sessionSplitTv.text = "↓ ${TimeAndFormatUtils.formatBytes(speed.sessionDownloadedBytes)}  •  ↑ ${TimeAndFormatUtils.formatBytes(speed.sessionUploadedBytes)}"
            }

            refs.peakRow.visibility = if (showPeak && (s.netInfoExpanded || !showSpeedBoth)) View.VISIBLE else View.GONE
            if (refs.peakRow.visibility == View.VISIBLE) {
                refs.peakTv.text = "Peak ↓ ${formatHudSpeedNumber(speed.sessionPeakDownloadBytesPerSec, unit)}  ↑ ${formatHudSpeedNumber(speed.sessionPeakUploadBytesPerSec, unit)} ${unit.label}"
            }

            val extraParts1 = buildList {
                if (showAvg) {
                    add("Avg ↓${formatHudSpeedNumber(speed.avgDownloadBytesPerSec, unit)} ↑${formatHudSpeedNumber(speed.avgUploadBytesPerSec, unit)} ${unit.label}")
                }
                if (showWinData) {
                    add("Win ${formatCompactBytes(speed.totalCombinedBytes)}")
                }
                if (showToday) {
                    val w = (liveNet.todayWifiRxBytes ?: 0L) + (liveNet.todayWifiTxBytes ?: 0L)
                    val m = (liveNet.todayMobileRxBytes ?: 0L) + (liveNet.todayMobileTxBytes ?: 0L)
                    val hasAny = liveNet.todayWifiRxBytes != null || liveNet.todayMobileRxBytes != null
                    if (hasAny) add("Today ${formatCompactBytes(w + m)}")
                }
            }

            refs.extraLine1Tv.visibility = if (extraParts1.isNotEmpty() && (s.netInfoExpanded || showAvg || showWinData || showToday)) View.VISIBLE else View.GONE
            refs.extraLine1Tv.text = extraParts1.joinToString(" • ")

            val anyDetailVisible = refs.sessionSplitTv.visibility == View.VISIBLE ||
                refs.peakRow.visibility == View.VISIBLE ||
                refs.extraLine1Tv.visibility == View.VISIBLE
            refs.detailsGroup.visibility = if (anyDetailVisible) View.VISIBLE else View.GONE

            val nextDesc = buildString {
                append("Live Network HUD, Download ")
                append(AdvancedNetworkEngine.formatSpeed(speed.instDownloadBytesPerSec, unit))
                append(", Upload ")
                append(AdvancedNetworkEngine.formatSpeed(speed.instUploadBytesPerSec, unit))
                if (showSessData) {
                    append(", Session total ")
                    append(TimeAndFormatUtils.formatBytes(speed.sessionCombinedBytes))
                }
            }
            if (nextDesc != lastRenderedNetInfoDesc) {
                lastRenderedNetInfoDesc = nextDesc
                view.contentDescription = nextDesc
            }
        } catch (t: Throwable) {
            OverlayDiagnosticsLogger.recordFailure(this, "FLOATING_NET_INFO", "render", t)
        }
    }

    private fun formatHudSpeedNumber(bytesPerSec: Double, unit: SpeedDisplayUnit): String {
        val v = AdvancedNetworkEngine.convertSpeed(bytesPerSec.coerceAtLeast(0.0), unit)
        return when {
            v >= 100.0 -> String.format(Locale.US, "%.0f", v)
            v >= 10.0 -> String.format(Locale.US, "%.1f", v)
            else -> String.format(Locale.US, "%.2f", v)
        }
    }

    private fun formatCompactBytes(bytes: Long): String {
        val absB = abs(bytes).toDouble()
        return when {
            absB >= 1_073_741_824.0 -> String.format(Locale.US, "%.2fG", bytes / 1_073_741_824.0)
            absB >= 1_048_576.0 -> String.format(Locale.US, "%.1fM", bytes / 1_048_576.0)
            absB >= 1_024.0 -> String.format(Locale.US, "%.0fK", bytes / 1_024.0)
            else -> "${bytes}B"
        }
    }

    private fun renderBothIsolated() {
        renderTimerIsolated()
        renderInfoIsolated()
        renderNetInfoIsolated()
    }

    private fun emitHeartbeats() {
        val nowEl = SystemClock.elapsedRealtime()
        val tAttached = timerView?.isAttachedToWindow == true
        val iAttached = infoView?.isAttachedToWindow == true
        val nAttached = netInfoView?.isAttachedToWindow == true
        container.telemetryBus.updateOverlayRuntime {
            it.copy(
                serviceRunning = true,
                timerAttached = tAttached,
                infoAttached = iAttached,
                netInfoAttached = nAttached,
                timerStatus = when {
                    !settings.floatingTimerEnabled -> OverlayStatus.OFF
                    tAttached -> OverlayStatus.ACTIVE
                    else -> it.timerStatus
                },
                infoStatus = when {
                    !settings.floatingInfoEnabled -> OverlayStatus.OFF
                    iAttached -> OverlayStatus.ACTIVE
                    else -> it.infoStatus
                },
                netInfoStatus = when {
                    !settings.floatingNetInfoEnabled -> OverlayStatus.OFF
                    nAttached -> OverlayStatus.ACTIVE
                    else -> it.netInfoStatus
                },
                timerHeartbeatElapsedMs = if (tAttached) nowEl else it.timerHeartbeatElapsedMs,
                infoHeartbeatElapsedMs = if (iAttached) nowEl else it.infoHeartbeatElapsedMs,
                netInfoHeartbeatElapsedMs = if (nAttached) nowEl else it.netInfoHeartbeatElapsedMs
            )
        }
    }

    private fun verifyAttachmentsAndRecover() {
        val s = settings
        val hasOverlay = Settings.canDrawOverlays(this)
        if (!hasOverlay) {
            updatePermissionOffStates(s)
            return
        }

        val nowElapsed = SystemClock.elapsedRealtime()
        val attachGraceMs = 2_500L

        if (s.floatingTimerEnabled && getCachedUsageAccess()) {
            val missingOrStaleDetach = timerView == null ||
                !timerViewAddedToWm ||
                (!timerView!!.isAttachedToWindow && nowElapsed - timerAddedAtElapsedMs > attachGraceMs)
            if (missingOrStaleDetach) {
                container.telemetryBus.updateOverlayRuntime {
                    it.copy(timerStatus = OverlayStatus.RECOVERING, timerAttached = false)
                }
                syncTimerOverlayIsolated(s)
            }
        }

        if (s.floatingInfoEnabled) {
            val missingOrStaleDetach = infoView == null ||
                !infoViewAddedToWm ||
                (!infoView!!.isAttachedToWindow && nowElapsed - infoAddedAtElapsedMs > attachGraceMs)
            if (missingOrStaleDetach) {
                container.telemetryBus.updateOverlayRuntime {
                    it.copy(infoStatus = OverlayStatus.RECOVERING, infoAttached = false)
                }
                syncInfoOverlayIsolated(s)
            }
        }

        if (s.floatingNetInfoEnabled) {
            val missingOrStaleDetach = netInfoView == null ||
                !netInfoViewAddedToWm ||
                (!netInfoView!!.isAttachedToWindow && nowElapsed - netInfoAddedAtElapsedMs > attachGraceMs)
            if (missingOrStaleDetach) {
                container.telemetryBus.updateOverlayRuntime {
                    it.copy(netInfoStatus = OverlayStatus.RECOVERING, netInfoAttached = false)
                }
                syncNetInfoOverlayIsolated(s)
            }
        }
    }

    private fun removeViewFromWindowManagerSafe(view: View) {
        view.setOnTouchListener(null)
        try {
            // Always call removeViewImmediate unconditionally (do NOT gate on isAttachedToWindow):
            // freshly added views are registered in WindowManagerGlobal before the first attach frame,
            // so skipping removal left permanent orphan ghost/touch-blocking windows on screen.
            wm.removeViewImmediate(view)
        } catch (_: IllegalArgumentException) {
            // Already removed by WindowManager
        } catch (_: Exception) {
            try {
                wm.removeView(view)
            } catch (_: Exception) {
            }
        }
    }

    private fun removeTimerViewSafe() {
        OverlayOpacityCoordinator.unregister(this, OverlayOpacityCoordinator.ID_TIMER)
        val old = timerView
        timerView = null
        timerParams = null
        timerViewAddedToWm = false
        timerAddedAtElapsedMs = 0L
        lastAppliedTimerTouchThrough = null
        lastRenderedTimerDesc = null
        timerRows.clear()
        if (old != null) removeViewFromWindowManagerSafe(old)
    }

    private fun removeInfoViewSafe() {
        OverlayOpacityCoordinator.unregister(this, OverlayOpacityCoordinator.ID_INFO)
        val old = infoView
        infoView = null
        infoParams = null
        infoTextView = null
        infoViewAddedToWm = false
        infoAddedAtElapsedMs = 0L
        lastAppliedInfoTouchThrough = null
        lastRenderedInfoText = null
        lastRenderedInfoDesc = null
        if (old != null) removeViewFromWindowManagerSafe(old)
    }

    private fun removeNetInfoViewSafe() {
        OverlayOpacityCoordinator.unregister(this, OverlayOpacityCoordinator.ID_NET_INFO)
        val old = netInfoView
        netInfoView = null
        netInfoParams = null
        netInfoRefs = null
        netInfoViewAddedToWm = false
        netInfoAddedAtElapsedMs = 0L
        lastAppliedNetInfoPosX = Int.MIN_VALUE
        lastAppliedNetInfoPosY = Int.MIN_VALUE
        lastAppliedNetInfoTouchThrough = null
        lastNetInfoStyledOpacity = -1f
        lastRenderedNetInfoDesc = null
        if (old != null) removeViewFromWindowManagerSafe(old)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).roundToInt()
}
