package com.example.monitoring

/**
 * Pure Kotlin multi-window foreground attribution resolver.
 *
 * Resolves the single authoritative foreground application package across:
 * - Standard full-screen apps
 * - Floating / freeform / Picture-in-Picture (PiP) windows over System Launcher or another app
 * - Split-screen / multi-resume windows (distinguishing focused vs recently-interacted vs background pane)
 * - Filtering out keyboards/IMEs, SystemUI chrome, and zero-area ghost windows
 */
object ForegroundWindowResolver {

    const val WINDOW_TYPE_APPLICATION = 1
    const val WINDOW_TYPE_INPUT_METHOD = 2
    const val WINDOW_TYPE_SYSTEM = 3
    const val WINDOW_TYPE_ACCESSIBILITY_OVERLAY = 4
    const val WINDOW_TYPE_SPLIT_SCREEN_DIVIDER = 5

    const val DEFAULT_INTERACTION_FRESHNESS_MS = 10_000L

    data class WindowSnapshot(
        val windowId: Int,
        val windowType: Int,
        val layer: Int,
        val isFocused: Boolean,
        val isActive: Boolean,
        val isInPictureInPictureMode: Boolean = false,
        val boundsWidthPx: Int = 0,
        val boundsHeightPx: Int = 0,
        val packageName: String? = null
    ) {
        val isValidVisibleSize: Boolean
            get() = boundsWidthPx > 4 && boundsHeightPx > 4

        val boundsAreaPx: Long
            get() = boundsWidthPx.coerceAtLeast(0).toLong() * boundsHeightPx.coerceAtLeast(0).toLong()
    }

    enum class ResolutionSource {
        INTERACTED_WINDOW,
        FOCUSED_NON_LAUNCHER,
        FLOATING_OR_PIP_OVER_BASE,
        ACTIVE_NON_LAUNCHER,
        HIGHEST_LAYER_NON_LAUNCHER,
        LAUNCHER,
        USAGE_EVENTS_FALLBACK,
        SCREEN_OFF,
        NONE
    }

    data class Resolution(
        val packageName: String?,
        val source: ResolutionSource,
        val resolvedWindowId: Int? = null
    )

    fun resolve(
        windows: List<WindowSnapshot>,
        lastInteractedWindowId: Int?,
        lastInteractionElapsedMs: Long,
        isScreenOn: Boolean,
        isIgnoredPackage: (String) -> Boolean,
        isLauncherPackage: (String) -> Boolean,
        fallbackUsageEventsPackage: String? = null,
        lastFocusChangedElapsedMs: Long = Long.MAX_VALUE,
        previousResolvedWindowId: Int? = null,
        isImeVisible: Boolean? = null
    ): Resolution {
        if (!isScreenOn) {
            return Resolution(packageName = null, source = ResolutionSource.SCREEN_OFF)
        }

        val imeOpen = isImeVisible ?: windows.any { it.windowType == WINDOW_TYPE_INPUT_METHOD }
        val validFallback = fallbackUsageEventsPackage
            ?.trim()
            ?.takeIf { it.isNotEmpty() && !isIgnoredPackage(it) }

        // Keep only visible application windows with a valid non-ignored package
        val appWindows = windows
            .asSequence()
            .filter { w ->
                w.windowType == WINDOW_TYPE_APPLICATION &&
                    w.isValidVisibleSize &&
                    !w.packageName.isNullOrBlank() &&
                    !isIgnoredPackage(w.packageName)
            }
            .sortedWith(
                compareByDescending<WindowSnapshot> { it.layer }
                    .thenByDescending { it.isInPictureInPictureMode }
                    .thenByDescending { it.isFocused }
                    .thenByDescending { it.isActive }
                    .thenByDescending { it.boundsAreaPx }
            )
            .toList()

        if (appWindows.isEmpty()) {
            return if (validFallback != null) {
                Resolution(validFallback, ResolutionSource.USAGE_EVENTS_FALLBACK)
            } else {
                Resolution(null, ResolutionSource.NONE)
            }
        }

        val nonLauncherWindows = appWindows.filter { !isLauncherPackage(it.packageName!!) }
        val maxLauncherLayer = appWindows
            .filter { isLauncherPackage(it.packageName!!) }
            .maxOfOrNull { it.layer }
            ?: Int.MIN_VALUE

        // 1. Direct user interaction (click, view focus, scroll, non-launcher window transition)
        //    that occurred at or after the most recent OS window-focus shift, staying locked without
        //    arbitrary timeout until the window closes or another app gains focus/interaction.
        val interactionNotStaleByFocus = lastInteractedWindowId != null &&
            lastInteractionElapsedMs >= 0L &&
            lastInteractionElapsedMs <= lastFocusChangedElapsedMs
        if (interactionNotStaleByFocus) {
            val interacted = appWindows.firstOrNull { it.windowId == lastInteractedWindowId }
            if (interacted != null) {
                val interactedPkg = interacted.packageName!!
                val higherFloatingOverLauncher = isLauncherPackage(interactedPkg) &&
                    nonLauncherWindows.any { w ->
                        w.layer > interacted.layer || w.isInPictureInPictureMode
                    }
                if (!higherFloatingOverLauncher) {
                    return Resolution(
                        packageName = interactedPkg,
                        source = ResolutionSource.INTERACTED_WINDOW,
                        resolvedWindowId = interacted.windowId
                    )
                }
            }
        }

        // 2. Directly focused non-launcher window (handles split-screen focus, SurfaceView games, & focused floating windows)
        val focusedNonLauncher = nonLauncherWindows.firstOrNull { it.isFocused }
        if (focusedNonLauncher != null) {
            return Resolution(
                packageName = focusedNonLauncher.packageName!!,
                source = ResolutionSource.FOCUSED_NON_LAUNCHER,
                resolvedWindowId = focusedNonLauncher.windowId
            )
        }

        // 3. When typing on keyboard (IME open), OS window focus can move onto TYPE_INPUT_METHOD
        //    leaving no app window claiming isFocused. Keep attributing 100% of keyboard time/power
        //    to the target app window if it is still visible on screen.
        if (imeOpen && previousResolvedWindowId != null) {
            val imeTarget = appWindows.firstOrNull { it.windowId == previousResolvedWindowId }
            if (imeTarget != null) {
                val targetPkg = imeTarget.packageName!!
                val higherFloatingOverLauncher = isLauncherPackage(targetPkg) &&
                    nonLauncherWindows.any { w ->
                        w.layer > imeTarget.layer || w.isInPictureInPictureMode
                    }
                if (!higherFloatingOverLauncher) {
                    return Resolution(
                        packageName = targetPkg,
                        source = ResolutionSource.FOCUSED_NON_LAUNCHER,
                        resolvedWindowId = imeTarget.windowId
                    )
                }
            }
        }

        // 4. Floating / PiP / overlay application window stacked ABOVE the System Launcher or base window
        val floatingAboveLauncher = nonLauncherWindows.firstOrNull { w ->
            (maxLauncherLayer != Int.MIN_VALUE && w.layer > maxLauncherLayer) ||
                (w.isInPictureInPictureMode && maxLauncherLayer != Int.MIN_VALUE)
        }
        if (floatingAboveLauncher != null) {
            return Resolution(
                packageName = floatingAboveLauncher.packageName!!,
                source = ResolutionSource.FLOATING_OR_PIP_OVER_BASE,
                resolvedWindowId = floatingAboveLauncher.windowId
            )
        }

        // 5. Active non-launcher application window (e.g., split-screen pane when neither claims isFocused yet)
        val activeNonLauncher = nonLauncherWindows.firstOrNull { it.isActive }
        if (activeNonLauncher != null) {
            return Resolution(
                packageName = activeNonLauncher.packageName!!,
                source = ResolutionSource.ACTIVE_NON_LAUNCHER,
                resolvedWindowId = activeNonLauncher.windowId
            )
        }

        // 6. Highest-layer visible non-launcher window when Launcher is also below or focused transiently
        val anyHigherNonLauncher = nonLauncherWindows.firstOrNull()
        if (anyHigherNonLauncher != null && (maxLauncherLayer == Int.MIN_VALUE || anyHigherNonLauncher.layer >= maxLauncherLayer)) {
            return Resolution(
                packageName = anyHigherNonLauncher.packageName!!,
                source = ResolutionSource.HIGHEST_LAYER_NON_LAUNCHER,
                resolvedWindowId = anyHigherNonLauncher.windowId
            )
        }

        // 7. Check UsageEvents fallback if Accessibility only sees Launcher right as an app launches
        val launcherWin = appWindows.firstOrNull { isLauncherPackage(it.packageName!!) }
        if (validFallback != null && !isLauncherPackage(validFallback) && nonLauncherWindows.isEmpty()) {
            if (launcherWin == null || !launcherWin.isFocused) {
                return Resolution(validFallback, ResolutionSource.USAGE_EVENTS_FALLBACK)
            }
        }

        // 8. Genuine Launcher foreground
        if (launcherWin != null) {
            return Resolution(
                packageName = launcherWin.packageName!!,
                source = ResolutionSource.LAUNCHER,
                resolvedWindowId = launcherWin.windowId
            )
        }

        return Resolution(validFallback, if (validFallback != null) ResolutionSource.USAGE_EVENTS_FALLBACK else ResolutionSource.NONE)
    }
}
