package com.example.monitoring

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Build
import android.os.PowerManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import com.example.SupremeOnApplication
import java.util.concurrent.ConcurrentHashMap

/**
 * Privacy-strict AccessibilityService for real-time single-application foreground detection.
 * Collects ONLY the focused application's package name. Never inspects screen text, passwords,
 * messages, or window content. Pauses completely when the screen is off.
 *
 * Multi-window / Floating / PiP / Split-screen architecture:
 * - Because `canRetrieveWindowContent="false"`, `AccessibilityWindowInfo.root` is typically null.
 * - Maintains a bounded `windowId -> packageName` cache from window/view accessibility events,
 *   pruned against active `windows` on every tick.
 * - Tracks the most recently user-interacted window (`TYPE_VIEW_FOCUSED`, `TYPE_VIEW_CLICKED`,
 *   `TYPE_VIEW_SCROLLED`) so split-screen focus changes immediately without waiting for Activity transitions.
 * - Delegates window ranking to [ForegroundWindowResolver] so floating/PiP windows (e.g., over System
 *   Launcher or Supreme ON) attribute to the active floating app rather than the underlying window.
 */
class SupremeAccessibilityService : AccessibilityService() {

    private var lastReportedPackage: String? = null
    private var lastEventTimeMs: Long = 0L

    private val windowPackageCache = ConcurrentHashMap<Int, String>()
    private var lastInteractedWindowId: Int? = null
    private var lastInteractionTimeMs: Long = 0L
    private var currentFocusedAppWindowId: Int? = null
    private var lastFocusChangedTimeMs: Long = 0L
    private var lastResolvedWindowId: Int? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        val app = applicationContext as? SupremeOnApplication ?: return
        val cur = app.container.telemetryBus.foreground.value
        app.container.telemetryBus.updateForeground(cur.copy(accessibilityConnected = true))
        detectFocusedWindowNow()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val app = applicationContext as? SupremeOnApplication ?: return
        val bus = app.container.telemetryBus

        // Completely pause attribution while screen is off
        val pm = getSystemService(POWER_SERVICE) as? PowerManager
        val screenInteractive = pm?.isInteractive ?: true
        if (!screenInteractive) {
            bus.setAccessibilityResolution(null, 0L)
            return
        }

        val now = System.currentTimeMillis()
        val eventPkg = event.packageName?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        val eventWinId = event.windowId

        // Detect keyboard/IME windows & events: dynamically learn IME packages, credit IME typing
        // duration/focus to the underlying active target app, and exclude keyboard from focus itself.
        if (isKeyboardOrImeEvent(event, eventPkg, eventWinId)) {
            val targetPkg = bus.accessibilityActiveWindowPkg ?: lastReportedPackage
            val targetWinId = lastResolvedWindowId ?: currentFocusedAppWindowId
            if (targetPkg != null && !isIgnoredPackage(targetPkg)) {
                bus.recordImeActivity(targetPkg, now)
                bus.setAccessibilityResolution(targetPkg, now)
            }
            if (targetWinId != null) {
                lastInteractedWindowId = targetWinId
                lastInteractionTimeMs = now
            }
            return
        }

        // Ignore transient system chrome & non-application overlays
        if (isIgnoredSystemOverlayEvent(event, eventPkg, eventWinId)) return

        // Update windowId -> package cache & recent user interaction state
        if (eventWinId >= 0 && eventPkg != null && !isIgnoredPackage(eventPkg)) {
            windowPackageCache[eventWinId] = eventPkg
            when (event.eventType) {
                AccessibilityEvent.TYPE_VIEW_FOCUSED,
                AccessibilityEvent.TYPE_VIEW_CLICKED,
                AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                    lastInteractedWindowId = eventWinId
                    lastInteractionTimeMs = now
                }
                AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                    if (!InputMethodFilter.isLauncherPackage(this, eventPkg)) {
                        lastInteractedWindowId = eventWinId
                        lastInteractionTimeMs = now
                    }
                }
            }
        }

        val resolved = resolveAcrossInteractiveWindows(
            app = app,
            now = now,
            eventPkgHint = eventPkg,
            eventWinId = eventWinId,
            eventType = event.eventType,
            isScreenOn = screenInteractive
        )
        val candidatePkg = resolved.packageName ?: return

        if (candidatePkg.isBlank() || isIgnoredPackage(candidatePkg)) {
            return
        }

        if (resolved.resolvedWindowId != null) {
            lastResolvedWindowId = resolved.resolvedWindowId
        }
        // Always keep bus resolution metadata current for syncLiveForegroundApp & onActivityResumed
        bus.setAccessibilityResolution(candidatePkg, now)

        // Debounce rapid duplicate window events for the same package
        if (candidatePkg == lastReportedPackage && (now - lastEventTimeMs) < 350L) return

        lastReportedPackage = candidatePkg
        lastEventTimeMs = now
        bus.emitForegroundAppChange(candidatePkg, now)
    }

    override fun onInterrupt() {
        // No audio/haptic feedback used
    }

    override fun onDestroy() {
        val app = applicationContext as? SupremeOnApplication
        app?.container?.telemetryBus?.let { bus ->
            bus.setAccessibilityResolution(null, 0L)
            bus.updateForeground(bus.foreground.value.copy(accessibilityConnected = false))
        }
        windowPackageCache.clear()
        super.onDestroy()
    }

    private fun isIgnoredPackage(pkg: String): Boolean {
        return InputMethodFilter.isKeyboardPackage(this, pkg) ||
            InputMethodFilter.isIgnoredSystemUiPackage(pkg)
    }

    private fun isKeyboardOrImeEvent(
        event: AccessibilityEvent,
        eventPkg: String?,
        winId: Int
    ): Boolean {
        val isWinIme = if (winId >= 0) {
            runCatching {
                windows?.firstOrNull { it.id == winId }?.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD
            }.getOrDefault(false)
        } else false
        if (isWinIme) {
            InputMethodFilter.registerObservedImePackage(eventPkg)
            return true
        }
        return eventPkg != null && InputMethodFilter.isKeyboardPackage(this, eventPkg)
    }

    private fun isIgnoredSystemOverlayEvent(
        event: AccessibilityEvent,
        eventPkg: String?,
        winId: Int
    ): Boolean {
        if (eventPkg != null && isIgnoredPackage(eventPkg)) {
            return true
        }
        val cls = event.className?.toString()
        if (InputMethodFilter.isTransientOverlayClassName(cls)) {
            return true
        }
        return try {
            if (winId >= 0) {
                val matched = windows?.firstOrNull { it.id == winId }
                matched != null && matched.type != AccessibilityWindowInfo.TYPE_APPLICATION
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun detectFocusedWindowNow() {
        val app = applicationContext as? SupremeOnApplication ?: return
        val pm = getSystemService(POWER_SERVICE) as? PowerManager
        val screenInteractive = pm?.isInteractive ?: true
        if (!screenInteractive) return

        val now = System.currentTimeMillis()
        val resolution = resolveAcrossInteractiveWindows(
            app = app,
            now = now,
            eventPkgHint = null,
            eventWinId = -1,
            eventType = AccessibilityEvent.TYPE_WINDOWS_CHANGED,
            isScreenOn = true
        )
        val pkg = resolution.packageName ?: return
        if (isIgnoredPackage(pkg)) return

        if (resolution.resolvedWindowId != null) {
            lastResolvedWindowId = resolution.resolvedWindowId
        }
        app.container.telemetryBus.setAccessibilityResolution(pkg, now)
        lastReportedPackage = pkg
        lastEventTimeMs = now
        app.container.telemetryBus.emitForegroundAppChange(pkg, now)
    }

    private fun resolveAcrossInteractiveWindows(
        app: SupremeOnApplication,
        now: Long,
        eventPkgHint: String?,
        eventWinId: Int,
        eventType: Int,
        isScreenOn: Boolean
    ): ForegroundWindowResolver.Resolution {
        val snapshots = buildWindowSnapshots(eventPkgHint, eventWinId)

        val isImeOpen = snapshots.any { it.windowType == ForegroundWindowResolver.WINDOW_TYPE_INPUT_METHOD }
        if (isImeOpen) {
            val activePkg = app.container.telemetryBus.accessibilityActiveWindowPkg ?: lastReportedPackage
            if (activePkg != null && !isIgnoredPackage(activePkg)) {
                app.container.telemetryBus.recordImeActivity(activePkg, now)
            }
        }

        // Track genuine OS window-focus transitions across valid non-launcher application windows
        val focusedNonLauncherWin = snapshots.firstOrNull {
            it.windowType == ForegroundWindowResolver.WINDOW_TYPE_APPLICATION &&
                it.isValidVisibleSize &&
                it.isFocused &&
                !it.packageName.isNullOrBlank() &&
                !isIgnoredPackage(it.packageName) &&
                !InputMethodFilter.isLauncherPackage(this, it.packageName)
        }
        if (focusedNonLauncherWin != null && focusedNonLauncherWin.windowId != currentFocusedAppWindowId) {
            currentFocusedAppWindowId = focusedNonLauncherWin.windowId
            lastFocusChangedTimeMs = now
        }

        // Only query UsageEvents fallback if snapshots have no non-Launcher window or only Launcher
        val hasResolvedNonLauncher = snapshots.any {
            it.windowType == ForegroundWindowResolver.WINDOW_TYPE_APPLICATION &&
                it.isValidVisibleSize &&
                !it.packageName.isNullOrBlank() &&
                !isIgnoredPackage(it.packageName) &&
                !InputMethodFilter.isLauncherPackage(this, it.packageName)
        }
        val usageFallback = when {
            !hasResolvedNonLauncher -> app.container.networkAndUsageReader.queryCurrentForegroundPackage(now)
            eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                eventPkgHint != null &&
                !isIgnoredPackage(eventPkgHint) &&
                !InputMethodFilter.isLauncherPackage(this, eventPkgHint) -> eventPkgHint
            else -> null
        }

        val interactedElapsedMs = if (lastInteractedWindowId != null && lastInteractionTimeMs > 0L) {
            (now - lastInteractionTimeMs).coerceAtLeast(0L)
        } else {
            Long.MAX_VALUE
        }
        val focusChangedElapsedMs = if (currentFocusedAppWindowId != null && lastFocusChangedTimeMs > 0L) {
            (now - lastFocusChangedTimeMs).coerceAtLeast(0L)
        } else {
            Long.MAX_VALUE
        }

        val resolution = ForegroundWindowResolver.resolve(
            windows = snapshots,
            lastInteractedWindowId = lastInteractedWindowId,
            lastInteractionElapsedMs = interactedElapsedMs,
            isScreenOn = isScreenOn,
            isIgnoredPackage = ::isIgnoredPackage,
            isLauncherPackage = { pkg -> InputMethodFilter.isLauncherPackage(this, pkg) },
            fallbackUsageEventsPackage = usageFallback,
            lastFocusChangedElapsedMs = focusChangedElapsedMs,
            previousResolvedWindowId = lastResolvedWindowId,
            isImeVisible = isImeOpen
        )

        // If snapshots didn't know a non-launcher event's window (e.g. brand-new activity without windowId),
        // trust explicit non-ignored TYPE_WINDOW_STATE_CHANGED over nothing.
        if (resolution.packageName == null &&
            eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            eventPkgHint != null &&
            !isIgnoredPackage(eventPkgHint)
        ) {
            return ForegroundWindowResolver.Resolution(
                packageName = eventPkgHint,
                source = ForegroundWindowResolver.ResolutionSource.USAGE_EVENTS_FALLBACK
            )
        }

        return resolution
    }

    private fun buildWindowSnapshots(
        eventPkgHint: String?,
        eventWinId: Int
    ): List<ForegroundWindowResolver.WindowSnapshot> {
        val activeWindows = try {
            windows ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }

        val activeIds = HashSet<Int>(activeWindows.size)
        val rect = Rect()
        val list = ArrayList<ForegroundWindowResolver.WindowSnapshot>(activeWindows.size)

        for (w in activeWindows) {
            val id = w.id
            activeIds.add(id)

            val rootPkg = runCatching { w.root?.packageName?.toString()?.trim() }.getOrNull()
                ?.takeIf { it.isNotEmpty() }
            val resolvedPkg = rootPkg
                ?: (if (id == eventWinId) eventPkgHint else null)
                ?: windowPackageCache[id]

            if (w.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD && resolvedPkg != null) {
                InputMethodFilter.registerObservedImePackage(resolvedPkg)
            } else if (resolvedPkg != null && !isIgnoredPackage(resolvedPkg)) {
                windowPackageCache[id] = resolvedPkg
            }

            w.getBoundsInScreen(rect)
            val isPip = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                runCatching { w.isInPictureInPictureMode }.getOrDefault(false)
            } else {
                false
            }

            list.add(
                ForegroundWindowResolver.WindowSnapshot(
                    windowId = id,
                    windowType = w.type,
                    layer = w.layer,
                    isFocused = w.isFocused,
                    isActive = w.isActive,
                    isInPictureInPictureMode = isPip,
                    boundsWidthPx = rect.width(),
                    boundsHeightPx = rect.height(),
                    packageName = resolvedPkg
                )
            )
        }

        // Prune closed windows from cache and clear stale window IDs
        if (activeIds.isNotEmpty()) {
            windowPackageCache.keys.retainAll(activeIds)
            if (lastInteractedWindowId != null && lastInteractedWindowId !in activeIds) {
                lastInteractedWindowId = null
                lastInteractionTimeMs = 0L
            }
            if (currentFocusedAppWindowId != null && currentFocusedAppWindowId !in activeIds) {
                currentFocusedAppWindowId = null
                lastFocusChangedTimeMs = 0L
            }
            if (lastResolvedWindowId != null && lastResolvedWindowId !in activeIds) {
                lastResolvedWindowId = null
            }
        }
        return list
    }
}
