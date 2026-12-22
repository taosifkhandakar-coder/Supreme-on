package com.example

import com.example.monitoring.ForegroundWindowResolver
import com.example.monitoring.ForegroundWindowResolver.ResolutionSource
import com.example.monitoring.ForegroundWindowResolver.WindowSnapshot
import com.example.monitoring.InputMethodFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ForegroundWindowResolverTest {

    private val launchers = setOf(
        "com.miui.home",
        "com.google.android.apps.nexuslauncher"
    )

    private val isIgnored: (String) -> Boolean = { pkg ->
        InputMethodFilter.isIgnoredSystemUiPackage(pkg) ||
            InputMethodFilter.matchesKeyboardHeuristic(pkg)
    }

    private val isLauncher: (String) -> Boolean = { pkg ->
        pkg in launchers
    }

    @Test
    fun floatingGameOverLauncher_attributesToFloatingGameEvenIfLauncherFocused() {
        val windows = listOf(
            WindowSnapshot(
                windowId = 10,
                windowType = ForegroundWindowResolver.WINDOW_TYPE_APPLICATION,
                layer = 1,
                isFocused = true,
                isActive = true,
                isInPictureInPictureMode = false,
                boundsWidthPx = 1080,
                boundsHeightPx = 2400,
                packageName = "com.miui.home"
            ),
            WindowSnapshot(
                windowId = 20,
                windowType = ForegroundWindowResolver.WINDOW_TYPE_APPLICATION,
                layer = 15,
                isFocused = false,
                isActive = false,
                isInPictureInPictureMode = false,
                boundsWidthPx = 720,
                boundsHeightPx = 960,
                packageName = "com.supercell.clashofclans"
            )
        )

        val resolved = ForegroundWindowResolver.resolve(
            windows = windows,
            lastInteractedWindowId = 10, // User just tapped launcher background slightly before interacting with game
            lastInteractionElapsedMs = 500L,
            isScreenOn = true,
            isIgnoredPackage = isIgnored,
            isLauncherPackage = isLauncher
        )

        assertEquals("com.supercell.clashofclans", resolved.packageName)
        assertEquals(ResolutionSource.FLOATING_OR_PIP_OVER_BASE, resolved.source)
    }

    @Test
    fun floatingAppOverSupremeOn_attributesToHighestFocusedFloatingWindow() {
        val windows = listOf(
            WindowSnapshot(
                windowId = 1,
                windowType = ForegroundWindowResolver.WINDOW_TYPE_APPLICATION,
                layer = 2,
                isFocused = false,
                isActive = true,
                boundsWidthPx = 1080,
                boundsHeightPx = 2400,
                packageName = "com.aistudio.supremeon.kxqvzm"
            ),
            WindowSnapshot(
                windowId = 2,
                windowType = ForegroundWindowResolver.WINDOW_TYPE_APPLICATION,
                layer = 12,
                isFocused = true,
                isActive = true,
                boundsWidthPx = 680,
                boundsHeightPx = 900,
                packageName = "com.supercell.clashofclans"
            )
        )

        val resolved = ForegroundWindowResolver.resolve(
            windows = windows,
            lastInteractedWindowId = null,
            lastInteractionElapsedMs = Long.MAX_VALUE,
            isScreenOn = true,
            isIgnoredPackage = isIgnored,
            isLauncherPackage = isLauncher
        )

        assertEquals("com.supercell.clashofclans", resolved.packageName)
        assertEquals(ResolutionSource.FOCUSED_NON_LAUNCHER, resolved.source)
    }

    @Test
    fun splitScreen_switchesImmediatelyToInteractedOrFocusedPane() {
        val paneTop = WindowSnapshot(
            windowId = 101,
            windowType = ForegroundWindowResolver.WINDOW_TYPE_APPLICATION,
            layer = 5,
            isFocused = false,
            isActive = true,
            boundsWidthPx = 1080,
            boundsHeightPx = 1150,
            packageName = "com.google.android.youtube"
        )
        val paneBottom = WindowSnapshot(
            windowId = 102,
            windowType = ForegroundWindowResolver.WINDOW_TYPE_APPLICATION,
            layer = 5,
            isFocused = true,
            isActive = true,
            boundsWidthPx = 1080,
            boundsHeightPx = 1150,
            packageName = "com.openai.chatgpt"
        )

        // Focus points to bottom ChatGPT pane
        val resFocused = ForegroundWindowResolver.resolve(
            windows = listOf(paneTop, paneBottom),
            lastInteractedWindowId = null,
            lastInteractionElapsedMs = 5_000L,
            isScreenOn = true,
            isIgnoredPackage = isIgnored,
            isLauncherPackage = isLauncher
        )
        assertEquals("com.openai.chatgpt", resFocused.packageName)
        assertEquals(ResolutionSource.FOCUSED_NON_LAUNCHER, resFocused.source)

        // User scrolls/taps inside top YouTube pane before OEM flips isFocused
        val resInteracted = ForegroundWindowResolver.resolve(
            windows = listOf(paneTop, paneBottom),
            lastInteractedWindowId = 101,
            lastInteractionElapsedMs = 250L,
            isScreenOn = true,
            isIgnoredPackage = isIgnored,
            isLauncherPackage = isLauncher
        )
        assertEquals("com.google.android.youtube", resInteracted.packageName)
        assertEquals(ResolutionSource.INTERACTED_WINDOW, resInteracted.source)
    }

    @Test
    fun ghostOverlaysAndZeroSizeWindows_areFilteredOut() {
        assertTrue(InputMethodFilter.isIgnoredSystemUiPackage("com.qti.phone"))
        assertTrue(InputMethodFilter.isIgnoredSystemUiPackage("com.android.systemui"))
        assertTrue(InputMethodFilter.isTransientOverlayClassName("com.android.systemui.VolumeDialogImpl"))
        assertFalse(InputMethodFilter.isTransientOverlayClassName("com.openai.chatgpt.MainActivity"))

        val windows = listOf(
            WindowSnapshot(
                windowId = 1,
                windowType = ForegroundWindowResolver.WINDOW_TYPE_APPLICATION,
                layer = 50,
                isFocused = true,
                isActive = true,
                boundsWidthPx = 1080,
                boundsHeightPx = 2400,
                packageName = "com.qti.phone"
            ),
            WindowSnapshot(
                windowId = 2,
                windowType = ForegroundWindowResolver.WINDOW_TYPE_INPUT_METHOD,
                layer = 40,
                isFocused = true,
                isActive = true,
                boundsWidthPx = 1080,
                boundsHeightPx = 800,
                packageName = "com.google.android.inputmethod.latin"
            ),
            WindowSnapshot(
                windowId = 3,
                windowType = ForegroundWindowResolver.WINDOW_TYPE_APPLICATION,
                layer = 30,
                isFocused = true,
                isActive = true,
                boundsWidthPx = 2,
                boundsHeightPx = 2, // Ghost 2x2 px overlay
                packageName = "com.ghost.overlay"
            ),
            WindowSnapshot(
                windowId = 4,
                windowType = ForegroundWindowResolver.WINDOW_TYPE_APPLICATION,
                layer = 3,
                isFocused = false,
                isActive = true,
                boundsWidthPx = 1080,
                boundsHeightPx = 2400,
                packageName = "com.openai.chatgpt"
            )
        )

        val resolved = ForegroundWindowResolver.resolve(
            windows = windows,
            lastInteractedWindowId = null,
            lastInteractionElapsedMs = Long.MAX_VALUE,
            isScreenOn = true,
            isIgnoredPackage = isIgnored,
            isLauncherPackage = isLauncher
        )

        assertEquals("com.openai.chatgpt", resolved.packageName)
        assertEquals(ResolutionSource.ACTIVE_NON_LAUNCHER, resolved.source)
    }

    @Test
    fun screenOff_returnsNullImmediately() {
        val windows = listOf(
            WindowSnapshot(
                windowId = 4,
                windowType = ForegroundWindowResolver.WINDOW_TYPE_APPLICATION,
                layer = 3,
                isFocused = true,
                isActive = true,
                boundsWidthPx = 1080,
                boundsHeightPx = 2400,
                packageName = "com.openai.chatgpt"
            )
        )

        val resolved = ForegroundWindowResolver.resolve(
            windows = windows,
            lastInteractedWindowId = 4,
            lastInteractionElapsedMs = 10L,
            isScreenOn = false,
            isIgnoredPackage = isIgnored,
            isLauncherPackage = isLauncher
        )

        assertNull(resolved.packageName)
        assertEquals(ResolutionSource.SCREEN_OFF, resolved.source)
    }

    @Test
    fun splitScreen_staysOnInteractedPanePastTenSecondsUntilOsFocusFlips() {
        val youtube = WindowSnapshot(
            windowId = 101,
            windowType = ForegroundWindowResolver.WINDOW_TYPE_APPLICATION,
            layer = 5,
            isFocused = false,
            isActive = true,
            boundsWidthPx = 1080,
            boundsHeightPx = 1150,
            packageName = "com.google.android.youtube"
        )
        val clashOfClans = WindowSnapshot(
            windowId = 102,
            windowType = ForegroundWindowResolver.WINDOW_TYPE_APPLICATION,
            layer = 5,
            isFocused = true,
            isActive = true,
            boundsWidthPx = 1080,
            boundsHeightPx = 1150,
            packageName = "com.supercell.clashofclans"
        )

        // Interacted in YouTube 25s ago, no newer OS focus change -> remains YouTube
        val stillInteracted = ForegroundWindowResolver.resolve(
            windows = listOf(youtube, clashOfClans),
            lastInteractedWindowId = 101,
            lastInteractionElapsedMs = 25_000L,
            isScreenOn = true,
            isIgnoredPackage = isIgnored,
            isLauncherPackage = isLauncher,
            lastFocusChangedElapsedMs = 30_000L
        )
        assertEquals("com.google.android.youtube", stillInteracted.packageName)
        assertEquals(ResolutionSource.INTERACTED_WINDOW, stillInteracted.source)

        // Now OS switched focus to Clash of Clans 150ms ago without an explicit click -> Clash of Clans takes focus
        val flippedToClash = ForegroundWindowResolver.resolve(
            windows = listOf(youtube, clashOfClans),
            lastInteractedWindowId = 101,
            lastInteractionElapsedMs = 25_000L,
            isScreenOn = true,
            isIgnoredPackage = isIgnored,
            isLauncherPackage = isLauncher,
            lastFocusChangedElapsedMs = 150L
        )
        assertEquals("com.supercell.clashofclans", flippedToClash.packageName)
        assertEquals(ResolutionSource.FOCUSED_NON_LAUNCHER, flippedToClash.source)
    }

    @Test
    fun imeVisible_preservesTargetAppAndLearnsObservedImePackage() {
        val customOemIme = "com.custom.oem.typingpad"
        InputMethodFilter.registerObservedImePackage(customOemIme)
        assertTrue(InputMethodFilter.matchesKeyboardHeuristic(customOemIme))

        val youtube = WindowSnapshot(
            windowId = 101,
            windowType = ForegroundWindowResolver.WINDOW_TYPE_APPLICATION,
            layer = 10,
            isFocused = false,
            isActive = true,
            boundsWidthPx = 1080,
            boundsHeightPx = 1150,
            packageName = "com.google.android.youtube"
        )
        val chatGpt = WindowSnapshot(
            windowId = 102,
            windowType = ForegroundWindowResolver.WINDOW_TYPE_APPLICATION,
            layer = 5,
            isFocused = false,
            isActive = true,
            boundsWidthPx = 1080,
            boundsHeightPx = 1150,
            packageName = "com.openai.chatgpt"
        )
        val imeWindow = WindowSnapshot(
            windowId = 201,
            windowType = ForegroundWindowResolver.WINDOW_TYPE_INPUT_METHOD,
            layer = 30,
            isFocused = true,
            isActive = true,
            boundsWidthPx = 1080,
            boundsHeightPx = 850,
            packageName = customOemIme
        )

        val resolved = ForegroundWindowResolver.resolve(
            windows = listOf(youtube, chatGpt, imeWindow),
            lastInteractedWindowId = null,
            lastInteractionElapsedMs = Long.MAX_VALUE,
            isScreenOn = true,
            isIgnoredPackage = isIgnored,
            isLauncherPackage = isLauncher,
            previousResolvedWindowId = 102,
            isImeVisible = true
        )

        assertEquals("com.openai.chatgpt", resolved.packageName)
        assertEquals(102, resolved.resolvedWindowId)
    }
}
