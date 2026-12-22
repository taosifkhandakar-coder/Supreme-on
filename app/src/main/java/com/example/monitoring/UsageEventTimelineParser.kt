package com.example.monitoring

import com.example.domain.TimeIntervalUtils
import com.example.domain.TimeSpan

/**
 * Pure Kotlin representation of a relevant Android UsageEvents.Event entry so timeline
 * reconstruction logic is 100% unit-testable on the JVM without device/emulator mocks.
 */
data class RawUsageEventRecord(
    val timestampMs: Long,
    val eventType: Int,
    val packageName: String,
    val className: String? = null
)

data class ParsedUsageTimeline(
    val earliestEventMs: Long?,
    val appIntervals: List<ReconciledForegroundInterval>,
    val deviceScreenOnIntervals: List<TimeSpan>,
    val deviceScreenOffIntervals: List<TimeSpan>,
    val sawDeviceScreenEvents: Boolean,
    val sawAnyLifecycleEvent: Boolean,
    val inferredIntervalCount: Int = 0,
    val hasInferredMultiResume: Boolean = false
)

/**
 * Pure Kotlin state machine converting ordered UsageEvents into clean, non-overlapping
 * foreground app sessions and (on API 28+) device screen-on / screen-off windows.
 *
 * Guarantees:
 * - Honors explicit API-level availability guards for shutdown (API 26), startup (API 27),
 *   and screen interactive/non-interactive events (API 28).
 * - Deterministic tie-breaking for identical timestamps (close/stop events before open/start).
 * - Multi-resume Activity stack handles split-screen / floating windows / PiP cleanly and
 *   reports when fallback top-of-stack ownership was inferred.
 * - Drops orphan pause/stop closes with no matching open start.
 * - Closes active app and screen-on spans on SCREEN_NON_INTERACTIVE, DEVICE_SHUTDOWN,
 *   and DEVICE_STARTUP boundaries (never bleeding across reboots or screen-off).
 * - Drops intervals shorter than [minDurationMs] (default 500ms).
 * - Emits still-open foreground app at [windowEndMs] ONLY when explicitly confirmed via
 *   [confirmedOpenPackageAtEnd].
 */
object UsageEventTimelineParser {
    // Stable Android SDK UsageEvents.Event integer constants (matching android.app.usage.UsageEvents.Event)
    const val EVENT_MOVE_TO_FOREGROUND = 1     // == ACTIVITY_RESUMED (API 29)
    const val EVENT_MOVE_TO_BACKGROUND = 2     // == ACTIVITY_PAUSED (API 29)
    const val EVENT_SCREEN_INTERACTIVE = 15    // API 28+ (P)
    const val EVENT_SCREEN_NON_INTERACTIVE = 16 // API 28+ (P)
    const val EVENT_KEYGUARD_SHOWN = 17        // API 28+ (P)
    const val EVENT_KEYGUARD_HIDDEN = 18       // API 28+ (P)
    const val EVENT_ACTIVITY_STOPPED = 23      // API 29+ (Q)
    const val EVENT_DEVICE_SHUTDOWN = 26       // API 26+ (guarded via API 26 check)
    const val EVENT_DEVICE_STARTUP = 27        // API 27+ (guarded via API 27 check)

    /**
     * Deterministic ordering when multiple events share the exact same millisecond:
     * close/stop/lock/shutdown settle BEFORE startup/screen-on/resume so zero-duration
     * flaps never swallow the newly active state.
     */
    private fun eventPriorityAtSameTimestamp(eventType: Int): Int = when (eventType) {
        EVENT_DEVICE_SHUTDOWN -> 0
        EVENT_SCREEN_NON_INTERACTIVE -> 1
        EVENT_KEYGUARD_SHOWN -> 2
        EVENT_ACTIVITY_STOPPED -> 3
        EVENT_MOVE_TO_BACKGROUND -> 4
        EVENT_DEVICE_STARTUP -> 5
        EVENT_SCREEN_INTERACTIVE -> 6
        EVENT_KEYGUARD_HIDDEN -> 7
        EVENT_MOVE_TO_FOREGROUND -> 8
        else -> 9
    }

    fun parse(
        events: List<RawUsageEventRecord>,
        windowStartMs: Long,
        windowEndMs: Long,
        sdkInt: Int,
        minDurationMs: Long = 100L,
        confirmedOpenPackageAtEnd: String? = null,
        isScreenOnAtEnd: Boolean? = null,
        shouldIgnoreAppEvent: (packageName: String, className: String?) -> Boolean = { _, _ -> false },
        isLauncherPackage: (packageName: String) -> Boolean = { false }
    ): ParsedUsageTimeline {
        if (windowEndMs <= windowStartMs || events.isEmpty()) {
            return ParsedUsageTimeline(
                earliestEventMs = null,
                appIntervals = emptyList(),
                deviceScreenOnIntervals = emptyList(),
                deviceScreenOffIntervals = emptyList(),
                sawDeviceScreenEvents = false,
                sawAnyLifecycleEvent = false,
                inferredIntervalCount = 0,
                hasInferredMultiResume = false
            )
        }

        val sorted = events
            .filter { it.timestampMs in windowStartMs..windowEndMs }
            .sortedWith(
                compareBy<RawUsageEventRecord> { it.timestampMs }
                    .thenBy { eventPriorityAtSameTimestamp(it.eventType) }
            )
        val earliestTs = sorted.firstOrNull()?.timestampMs

        val supportsShutdown = sdkInt >= 26
        val supportsStartup = sdkInt >= 27
        val supportsScreenEvents = sdkInt >= 28

        val appIntervals = mutableListOf<ReconciledForegroundInterval>()
        val screenOnIntervals = mutableListOf<TimeSpan>()
        val screenOffIntervals = mutableListOf<TimeSpan>()

        var activePkg: String? = null
        var activeClass: String? = null
        var activeStart = 0L
        var activeIsInferred = false
        var inferredIntervalCount = 0
        val resumedStack = ArrayList<Pair<String, String?>>()

        var screenState: Boolean? = null // true = interactive/on, false = non-interactive/off, null = unknown
        var screenStateStart = 0L
        var sawDeviceScreenEvents = false
        var sawAnyLifecycleEvent = false

        fun closeActiveApp(atMs: Long) {
            val pkg = activePkg ?: return
            if (atMs > activeStart) {
                appIntervals.add(ReconciledForegroundInterval(pkg, activeStart, atMs))
                if (activeIsInferred && (atMs - activeStart) >= minDurationMs) {
                    inferredIntervalCount++
                }
            }
            activePkg = null
            activeClass = null
            activeStart = 0L
            activeIsInferred = false
        }

        fun closeScreenState(atMs: Long) {
            val st = screenState ?: return
            if (atMs > screenStateStart) {
                if (st) screenOnIntervals.add(TimeSpan(screenStateStart, atMs))
                else screenOffIntervals.add(TimeSpan(screenStateStart, atMs))
            }
            screenState = null
            screenStateStart = 0L
        }

        for (ev in sorted) {
            val ts = ev.timestampMs
            when (ev.eventType) {
                EVENT_SCREEN_INTERACTIVE -> {
                    if (!supportsScreenEvents) continue
                    sawDeviceScreenEvents = true
                    if (screenState == false && ts > screenStateStart) {
                        screenOffIntervals.add(TimeSpan(screenStateStart, ts))
                    }
                    if (screenState != true) {
                        screenState = true
                        screenStateStart = ts
                    }
                }
                EVENT_SCREEN_NON_INTERACTIVE -> {
                    if (!supportsScreenEvents) continue
                    sawDeviceScreenEvents = true
                    resumedStack.clear()
                    closeActiveApp(ts)
                    if (screenState == true && ts > screenStateStart) {
                        screenOnIntervals.add(TimeSpan(screenStateStart, ts))
                    }
                    if (screenState != false) {
                        screenState = false
                        screenStateStart = ts
                    }
                }
                EVENT_KEYGUARD_SHOWN -> {
                    if (!supportsScreenEvents) continue
                    // Lock screen covers apps; close active app interval without forcing screen off
                    resumedStack.clear()
                    closeActiveApp(ts)
                }
                EVENT_DEVICE_SHUTDOWN -> {
                    if (!supportsShutdown) continue
                    sawDeviceScreenEvents = sawDeviceScreenEvents || supportsScreenEvents
                    resumedStack.clear()
                    closeActiveApp(ts)
                    closeScreenState(ts)
                }
                EVENT_DEVICE_STARTUP -> {
                    if (!supportsStartup) continue
                    // Do NOT bridge anything from before shutdown/startup to startup
                    resumedStack.clear()
                    activePkg = null
                    activeClass = null
                    activeStart = 0L
                    activeIsInferred = false
                    screenState = null
                    screenStateStart = 0L
                }
                EVENT_MOVE_TO_FOREGROUND -> {
                    if (shouldIgnoreAppEvent(ev.packageName, ev.className)) continue
                    sawAnyLifecycleEvent = true
                    // Remove any stale duplicate of this package/class (or classless entry for the same package)
                    resumedStack.removeAll {
                        it.first == ev.packageName &&
                            (it.second == ev.className || it.second == null || ev.className == null)
                    }
                    resumedStack.add(ev.packageName to ev.className)
                    // Single-owner rule consistent with ForegroundWindowResolver:
                    // if a floating/non-launcher app is still resumed when launcher resumes,
                    // the non-launcher app continues owning the foreground time (launcher gets 0).
                    val incomingIsLauncher = isLauncherPackage(ev.packageName)
                    val activeIsNonLauncher = activePkg != null && !isLauncherPackage(activePkg!!)
                    if (incomingIsLauncher && activeIsNonLauncher) {
                        continue
                    }
                    if (activePkg != null && activePkg != ev.packageName && ts > activeStart) {
                        appIntervals.add(ReconciledForegroundInterval(activePkg!!, activeStart, ts))
                        if (activeIsInferred && (ts - activeStart) >= minDurationMs) {
                            inferredIntervalCount++
                        }
                    }
                    if (activePkg != ev.packageName) {
                        activePkg = ev.packageName
                        activeClass = ev.className
                        activeStart = ts
                        // Multiple distinct non-launcher packages resumed simultaneously (e.g. split-screen / PiP / floating)
                        activeIsInferred = resumedStack.map { it.first }.filterNot(isLauncherPackage).distinct().size > 1
                    } else {
                        activeClass = ev.className
                    }
                }
                EVENT_MOVE_TO_BACKGROUND, EVENT_ACTIVITY_STOPPED -> {
                    if (shouldIgnoreAppEvent(ev.packageName, ev.className)) continue
                    sawAnyLifecycleEvent = true
                    // Ignore orphan closes when this activity/package wasn't tracked as resumed
                    val wasInStack = resumedStack.any {
                        it.first == ev.packageName &&
                            (ev.className == null || it.second == null || it.second == ev.className)
                    }
                    resumedStack.removeAll {
                        it.first == ev.packageName &&
                            (ev.eventType == EVENT_ACTIVITY_STOPPED && ev.className == null ||
                                ev.className == null || it.second == null || it.second == ev.className)
                    }
                    val matchesActive = activePkg == ev.packageName &&
                        (activeClass == null || ev.className == null || activeClass == ev.className)
                    if (matchesActive && ts > activeStart) {
                        appIntervals.add(ReconciledForegroundInterval(activePkg!!, activeStart, ts))
                        if (activeIsInferred && (ts - activeStart) >= minDurationMs) {
                            inferredIntervalCount++
                        }
                        // Prefer non-launcher resumed activity if another app is still open (floating/split-screen/PiP)
                        val nextNonLauncher = resumedStack.lastOrNull { !isLauncherPackage(it.first) }
                        val nextResumed = nextNonLauncher ?: resumedStack.lastOrNull()
                        if (nextResumed != null) {
                            activePkg = nextResumed.first
                            activeClass = nextResumed.second
                            activeStart = ts
                            activeIsInferred = true
                        } else {
                            activePkg = null
                            activeClass = null
                            activeStart = 0L
                            activeIsInferred = false
                        }
                    } else if (matchesActive && ts == activeStart) {
                        // Zero-duration active closed cleanly at same timestamp
                        val nextNonLauncher = resumedStack.lastOrNull { !isLauncherPackage(it.first) }
                        val nextResumed = nextNonLauncher ?: resumedStack.lastOrNull()
                        if (nextResumed != null) {
                            activePkg = nextResumed.first
                            activeClass = nextResumed.second
                            activeStart = ts
                            activeIsInferred = true
                        } else {
                            activePkg = null
                            activeClass = null
                            activeStart = 0L
                            activeIsInferred = false
                        }
                    } else if (!wasInStack && activePkg == null) {
                        // Orphan close ignored intentionally
                    }
                }
            }
        }

        // Emit still-open app at window end ONLY when explicitly confirmed as currently foreground
        if (activePkg != null &&
            confirmedOpenPackageAtEnd != null &&
            confirmedOpenPackageAtEnd == activePkg &&
            isScreenOnAtEnd != false &&
            windowEndMs > activeStart
        ) {
            appIntervals.add(ReconciledForegroundInterval(activePkg!!, activeStart, windowEndMs))
            if (activeIsInferred && (windowEndMs - activeStart) >= minDurationMs) {
                inferredIntervalCount++
            }
        }

        // Emit still-open screen state at window end ONLY when explicitly confirmed
        if (supportsScreenEvents && screenState != null && isScreenOnAtEnd != null && screenState == isScreenOnAtEnd && windowEndMs > screenStateStart) {
            if (screenState == true) {
                screenOnIntervals.add(TimeSpan(screenStateStart, windowEndMs))
            } else {
                screenOffIntervals.add(TimeSpan(screenStateStart, windowEndMs))
            }
        }

        // Enforce strict non-overlapping ownership invariant (I4) and clip to screen-on spans when present (I1/I3)
        val mergedScreenOn = TimeIntervalUtils.mergeSpans(screenOnIntervals)
        val mergedScreenOff = TimeIntervalUtils.mergeSpans(screenOffIntervals)
        val sortedApps = appIntervals
            .filter { it.endTime > it.startTime }
            .sortedWith(compareBy<ReconciledForegroundInterval> { it.startTime }.thenBy { it.endTime })
        val disjointApps = ArrayList<ReconciledForegroundInterval>(sortedApps.size)
        var cursorEnd = Long.MIN_VALUE
        for (iv in sortedApps) {
            if (iv.endTime <= cursorEnd) continue
            val s = maxOf(iv.startTime, cursorEnd)
            if (iv.endTime <= s) continue
            if (sawDeviceScreenEvents && mergedScreenOn.isNotEmpty()) {
                for (clipped in TimeIntervalUtils.intersectSpan(TimeSpan(s, iv.endTime), mergedScreenOn)) {
                    if (clipped.durationMs >= minDurationMs) {
                        disjointApps.add(ReconciledForegroundInterval(iv.packageName, clipped.startMs, clipped.endMs))
                    }
                }
            } else if ((iv.endTime - s) >= minDurationMs) {
                disjointApps.add(ReconciledForegroundInterval(iv.packageName, s, iv.endTime))
            }
            cursorEnd = iv.endTime
        }

        val filteredScreenOn = mergedScreenOn.filter { it.durationMs >= minDurationMs }
        val filteredScreenOff = mergedScreenOff.filter { it.durationMs >= minDurationMs }

        return ParsedUsageTimeline(
            earliestEventMs = earliestTs,
            appIntervals = disjointApps,
            deviceScreenOnIntervals = filteredScreenOn,
            deviceScreenOffIntervals = filteredScreenOff,
            sawDeviceScreenEvents = sawDeviceScreenEvents,
            sawAnyLifecycleEvent = sawAnyLifecycleEvent,
            inferredIntervalCount = inferredIntervalCount,
            hasInferredMultiResume = inferredIntervalCount > 0
        )
    }
}
