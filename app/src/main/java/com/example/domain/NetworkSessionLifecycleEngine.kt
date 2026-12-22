package com.example.domain

import java.util.Calendar
import java.util.UUID

/**
 * Pure deterministic state machine and continuity / grace-period / retention logic
 * for Supreme ON's single-session Advanced Network Monitoring architecture.
 */
object NetworkSessionLifecycleEngine {

    /** Fixed 2-minute (120-second) reconnection grace period. */
    const val GRACE_PERIOD_MS: Long = 120_000L
    const val GRACE_PERIOD_SEC: Int = 120

    /** Default rolling 7-day history retention window (configurable 1 day to 10 years). */
    const val RETENTION_DAYS: Long = 7L
    const val MIN_RETENTION_DAYS: Int = 1
    const val MAX_RETENTION_DAYS: Int = 3650
    const val RETENTION_WINDOW_MS: Long = RETENTION_DAYS * 24L * 3_600L * 1000L

    fun clampRetentionDays(days: Int): Int = days.coerceIn(MIN_RETENTION_DAYS, MAX_RETENTION_DAYS)

    fun retentionWindowMs(retentionDays: Int): Long =
        clampRetentionDays(retentionDays).toLong() * 24L * 3_600L * 1000L

    fun formatRetentionLabel(retentionDays: Int): String {
        val d = clampRetentionDays(retentionDays)
        return when {
            d == 1 -> "1 day"
            d == 365 -> "1 year"
            d % 365 == 0 -> "${d / 365} years"
            d == 30 -> "30 days"
            else -> "$d days"
        }
    }

    fun shortRetentionLabel(retentionDays: Int): String {
        val d = clampRetentionDays(retentionDays)
        return when {
            d % 365 == 0 -> "${d / 365}y"
            else -> "${d}d"
        }
    }

    /** Maximum continuous duration of a single live network session (24 hours) before rolling over. */
    const val MAX_SESSION_DURATION_MS: Long = 24L * 3_600L * 1000L

    /** Sub-minute persistent checkpoint interval (6s -> compacted into 60s minimum history buckets). */
    const val HISTORY_MICRO_FLUSH_SEC: Int = 6
    const val HISTORY_BUCKET_MIN_SEC: Int = 60
    const val INITIAL_BUCKET_LABEL: String = "Initial Bucket"

    data class HistoryBucketBounds(
        val startMs: Long,
        val endMs: Long,
        val isInitialBucket: Boolean,
        val bucketLabel: String?
    )

    fun minuteFloorMs(timestampMs: Long): Long = (timestampMs / 60_000L) * 60_000L

    fun nextMinuteBoundaryMs(timestampMs: Long): Long = ((timestampMs / 60_000L) + 1L) * 60_000L

    /**
     * Resolves exact history bucket boundaries for [pointTimestampMs] inside a session starting at [sessionStartMs].
     * If [sessionStartMs] starts mid-minute (e.g. 09:04:06), the first bucket spans [09:04:06, 09:05:00]
     * as "Initial Bucket", and normal full-minute monitoring aligns cleanly from 09:05:00 onward.
     */
    fun resolveHistoryBucketBounds(sessionStartMs: Long, pointTimestampMs: Long): HistoryBucketBounds {
        val safeStart = sessionStartMs.coerceAtLeast(0L)
        val firstBoundary = nextMinuteBoundaryMs(safeStart)
        val startsMidMinute = (safeStart % 60_000L) != 0L
        val clampedPoint = pointTimestampMs.coerceAtLeast(safeStart)
        if (startsMidMinute && clampedPoint < firstBoundary) {
            return HistoryBucketBounds(
                startMs = safeStart,
                endMs = firstBoundary,
                isInitialBucket = true,
                bucketLabel = INITIAL_BUCKET_LABEL
            )
        }
        val bStart = maxOf(minuteFloorMs(clampedPoint), safeStart)
        return HistoryBucketBounds(
            startMs = bStart,
            endMs = nextMinuteBoundaryMs(bStart),
            isInitialBucket = false,
            bucketLabel = null
        )
    }

    fun newSessionId(): String = "net_${UUID.randomUUID().toString().replace("-", "").take(16)}"

    fun retentionCutoffMs(
        nowMs: Long,
        retentionDays: Int = RETENTION_DAYS.toInt()
    ): Long = (nowMs - retentionWindowMs(retentionDays)).coerceAtLeast(0L)

    /**
     * Evaluates whether current connectivity qualifies for active monitoring under [mode].
     */
    fun isNetworkQualifying(
        mode: MonitoringMode,
        hasWifiInternet: Boolean,
        hasMobileInternet: Boolean
    ): Boolean = when (mode) {
        MonitoringMode.KEEP_ON -> hasWifiInternet || hasMobileInternet
        MonitoringMode.WIFI_ONLY -> hasWifiInternet
        MonitoringMode.MOBILE_ONLY -> hasMobileInternet
        MonitoringMode.OFF -> false
    }

    fun isNetworkQualifying(
        wifiEnabled: Boolean,
        mobileEnabled: Boolean,
        hasWifiInternet: Boolean,
        hasMobileInternet: Boolean
    ): Boolean = (wifiEnabled && hasWifiInternet) || (mobileEnabled && hasMobileInternet)

    /**
     * Explicit event-driven connection state policy:
     * - If monitoring is disabled or neither enabled transport is usable -> [NetworkConnectionState.STOPPED].
     * - If a handover between Wi-Fi <-> Mobile or interface change is occurring -> [NetworkConnectionState.NETWORK_SWITCHING].
     * - If both Wi-Fi and Mobile interfaces are simultaneously usable (when both are enabled, or when
     *   a standby cellular interface stays up alongside Wi-Fi and both are tracked) -> [NetworkConnectionState.MULTIPLE_NETWORKS_AVAILABLE].
     * - Otherwise reports [NetworkConnectionState.WIFI_ACTIVE] or [NetworkConnectionState.MOBILE_ACTIVE].
     */
    fun resolveConnectionState(
        wifiEnabled: Boolean,
        mobileEnabled: Boolean,
        hasWifiInternet: Boolean,
        hasMobileInternet: Boolean,
        isSwitching: Boolean = false
    ): NetworkConnectionState {
        if (!wifiEnabled && !mobileEnabled) return NetworkConnectionState.STOPPED
        val wifiActive = wifiEnabled && hasWifiInternet
        val mobileActive = mobileEnabled && hasMobileInternet
        if (!wifiActive && !mobileActive) return NetworkConnectionState.STOPPED
        if (isSwitching) return NetworkConnectionState.NETWORK_SWITCHING
        return when {
            wifiActive && mobileActive -> NetworkConnectionState.MULTIPLE_NETWORKS_AVAILABLE
            wifiActive -> NetworkConnectionState.WIFI_ACTIVE
            else -> NetworkConnectionState.MOBILE_ACTIVE
        }
    }

    /**
     * Determines whether a connectivity transition requires resetting raw TrafficStats counter
     * baselines so interface switches never produce artificial speed spikes.
     */
    fun shouldResetCounterBaselineOnTransition(
        previousTransport: TransportAttribution?,
        currentTransport: TransportAttribution,
        previousInterface: String?,
        currentInterface: String?
    ): Boolean {
        if (currentTransport == TransportAttribution.UNAVAILABLE) return true
        if (previousTransport == null || previousTransport == TransportAttribution.UNAVAILABLE) return false
        val wifiMobileFlip = (previousTransport == TransportAttribution.WIFI && currentTransport == TransportAttribution.MOBILE) ||
            (previousTransport == TransportAttribution.MOBILE && currentTransport == TransportAttribution.WIFI)
        if (wifiMobileFlip) return true
        if (previousInterface != null && currentInterface != null && previousInterface != currentInterface) {
            return true
        }
        return false
    }

    /**
     * Classifies the active transport attribution accurately.
     * When [decomposedTrafficStats] is true (using OS per-interface total vs mobile TrafficStats deltas),
     * simultaneous Wi-Fi + standby/active cellular and VPN-wrapped physical connections remain
     * verified (`WIFI`, `MOBILE`, or `BOTH`) instead of discarding real traffic as `AMBIGUOUS`.
     */
    fun evaluateTransportAttribution(
        hasWifiInternet: Boolean,
        hasMobileInternet: Boolean,
        hasOtherInternet: Boolean,
        hasVpnActive: Boolean,
        countersSupported: Boolean,
        counterDecreased: Boolean,
        interfaceChanged: Boolean,
        wifiOnlyMobileBytesLeaked: Boolean = false,
        decomposedTrafficStats: Boolean = false,
        wifiMovedBytes: Long = 0L,
        mobileMovedBytes: Long = 0L,
        primaryTransportHint: TransportAttribution? = null
    ): Pair<TransportAttribution, SampleIntegrityStatus> {
        if (!countersSupported) {
            return TransportAttribution.UNAVAILABLE to SampleIntegrityStatus.UNAVAILABLE
        }
        if (counterDecreased) {
            val baseTransport = when {
                hasWifiInternet && !hasMobileInternet && !hasOtherInternet -> TransportAttribution.WIFI
                hasMobileInternet && !hasWifiInternet && !hasOtherInternet -> TransportAttribution.MOBILE
                hasWifiInternet && hasMobileInternet -> if (decomposedTrafficStats) TransportAttribution.BOTH else TransportAttribution.AMBIGUOUS
                else -> TransportAttribution.UNAVAILABLE
            }
            return baseTransport to SampleIntegrityStatus.COUNTER_RESET
        }
        if (!hasWifiInternet && !hasMobileInternet && !hasOtherInternet) {
            return TransportAttribution.UNAVAILABLE to SampleIntegrityStatus.UNAVAILABLE
        }
        if (hasOtherInternet) {
            return TransportAttribution.AMBIGUOUS to SampleIntegrityStatus.AMBIGUOUS
        }
        if (decomposedTrafficStats) {
            val integrity = if (interfaceChanged) SampleIntegrityStatus.INTERFACE_CHANGE else SampleIntegrityStatus.VALID
            val resolved = when {
                hasWifiInternet && hasMobileInternet -> when {
                    wifiMovedBytes > 0L && mobileMovedBytes > 0L -> TransportAttribution.BOTH
                    mobileMovedBytes > 0L -> TransportAttribution.MOBILE
                    wifiMovedBytes > 0L -> TransportAttribution.WIFI
                    primaryTransportHint == TransportAttribution.WIFI -> TransportAttribution.WIFI
                    primaryTransportHint == TransportAttribution.MOBILE -> TransportAttribution.MOBILE
                    else -> TransportAttribution.BOTH
                }
                hasWifiInternet -> TransportAttribution.WIFI
                hasMobileInternet -> TransportAttribution.MOBILE
                else -> TransportAttribution.UNAVAILABLE
            }
            return resolved to integrity
        }
        if (hasWifiInternet && hasMobileInternet) {
            // Simultaneous Wi-Fi + Mobile Data cannot be cleanly attributed from un-decomposed counters alone
            return TransportAttribution.AMBIGUOUS to SampleIntegrityStatus.AMBIGUOUS
        }
        if (hasWifiInternet) {
            if (wifiOnlyMobileBytesLeaked || hasVpnActive) {
                return TransportAttribution.AMBIGUOUS to SampleIntegrityStatus.AMBIGUOUS
            }
            return TransportAttribution.WIFI to if (interfaceChanged) {
                SampleIntegrityStatus.INTERFACE_CHANGE
            } else {
                SampleIntegrityStatus.VALID
            }
        }
        if (hasMobileInternet) {
            if (hasVpnActive) {
                return TransportAttribution.AMBIGUOUS to SampleIntegrityStatus.AMBIGUOUS
            }
            return TransportAttribution.MOBILE to if (interfaceChanged) {
                SampleIntegrityStatus.INTERFACE_CHANGE
            } else {
                SampleIntegrityStatus.VALID
            }
        }
        return TransportAttribution.UNAVAILABLE to SampleIntegrityStatus.UNAVAILABLE
    }

    sealed interface LifecycleTransition {
        data object StayIdle : LifecycleTransition

        data class StartNewSession(
            val sessionId: String,
            val startTimeMs: Long,
            val mode: MonitoringMode,
            val initialTransport: TransportAttribution
        ) : LifecycleTransition

        data class ContinueActive(
            val sessionId: String,
            val resumedFromGrace: Boolean = false,
            val transportSwitched: Boolean = false,
            val previousTransport: TransportAttribution? = null,
            val newTransport: TransportAttribution
        ) : LifecycleTransition

        data class EnterWaitingForConnection(
            val sessionId: String,
            val graceStartedAtMs: Long,
            val graceDeadlineMs: Long,
            val reason: String
        ) : LifecycleTransition

        data class StayWaitingForConnection(
            val sessionId: String,
            val graceRemainingMs: Long
        ) : LifecycleTransition

        data class FinalizeSession(
            val sessionId: String,
            val endTimeMs: Long,
            val finalStatus: MonitoringSessionStatus,
            val reason: String
        ) : LifecycleTransition
    }

    /**
     * Pure step function governing session start, direct Wi-Fi <-> Mobile Data switching,
     * 120s grace entry/countdown/resume/expiration, and immediate Master OFF finalization.
     */
    fun evaluateStep(
        masterEnabled: Boolean,
        mode: MonitoringMode,
        hasWifiInternet: Boolean,
        hasMobileInternet: Boolean,
        hasOtherInternet: Boolean,
        activeSessionId: String?,
        activeStatus: MonitoringSessionStatus,
        activeSessionStartMs: Long,
        lastActiveTransport: TransportAttribution?,
        lastVerifiedSampleAtMs: Long,
        graceStartedAtMs: Long?,
        graceDeadlineMs: Long?,
        nowMs: Long,
        resolvedCurrentTransport: TransportAttribution? = null
    ): LifecycleTransition {
        val qualifying = isNetworkQualifying(mode, hasWifiInternet, hasMobileInternet)
        val currentTransport = resolvedCurrentTransport ?: when {
            hasWifiInternet && hasMobileInternet -> TransportAttribution.BOTH
            hasWifiInternet && !hasOtherInternet -> TransportAttribution.WIFI
            hasMobileInternet && !hasOtherInternet -> TransportAttribution.MOBILE
            hasOtherInternet -> TransportAttribution.AMBIGUOUS
            else -> TransportAttribution.UNAVAILABLE
        }

        // Master OFF -> immediate stop & finalization with ZERO grace period
        if (!masterEnabled) {
            if (activeSessionId != null && activeStatus.isOpen) {
                val endAt = if (activeStatus == MonitoringSessionStatus.WAITING_FOR_CONNECTION && lastVerifiedSampleAtMs > 0L) {
                    lastVerifiedSampleAtMs
                } else {
                    maxOf(lastVerifiedSampleAtMs, activeSessionStartMs, nowMs)
                }
                return LifecycleTransition.FinalizeSession(
                    sessionId = activeSessionId,
                    endTimeMs = endAt,
                    finalStatus = MonitoringSessionStatus.STOPPED_BY_USER,
                    reason = "Advanced Network Monitoring turned OFF"
                )
            }
            return LifecycleTransition.StayIdle
        }

        // No open session currently
        if (activeSessionId == null || !activeStatus.isOpen) {
            return if (qualifying) {
                LifecycleTransition.StartNewSession(
                    sessionId = newSessionId(),
                    startTimeMs = nowMs,
                    mode = mode,
                    initialTransport = currentTransport
                )
            } else {
                LifecycleTransition.StayIdle
            }
        }

        // Automatic 24-hour session limit rollover
        if (activeSessionStartMs > 0L && (nowMs - activeSessionStartMs) >= MAX_SESSION_DURATION_MS) {
            val cappedMaxEnd = activeSessionStartMs + MAX_SESSION_DURATION_MS
            val endAt = if (activeStatus == MonitoringSessionStatus.WAITING_FOR_CONNECTION && lastVerifiedSampleAtMs > 0L) {
                lastVerifiedSampleAtMs.coerceIn(activeSessionStartMs, cappedMaxEnd)
            } else {
                minOf(maxOf(lastVerifiedSampleAtMs, activeSessionStartMs, nowMs), cappedMaxEnd)
            }
            return LifecycleTransition.FinalizeSession(
                sessionId = activeSessionId,
                endTimeMs = endAt,
                finalStatus = MonitoringSessionStatus.FINALIZED,
                reason = "24-hour session limit reached"
            )
        }

        // Currently ACTIVE session
        if (activeStatus == MonitoringSessionStatus.ACTIVE) {
            if (qualifying) {
                val switched = lastActiveTransport != null &&
                    lastActiveTransport != currentTransport &&
                    lastActiveTransport != TransportAttribution.UNAVAILABLE &&
                    currentTransport != TransportAttribution.UNAVAILABLE
                return LifecycleTransition.ContinueActive(
                    sessionId = activeSessionId,
                    resumedFromGrace = false,
                    transportSwitched = switched,
                    previousTransport = if (switched) lastActiveTransport else null,
                    newTransport = currentTransport
                )
            } else {
                // Lost qualifying network -> enter WAITING_FOR_CONNECTION with fixed 120s grace period
                val reason = when {
                    mode == MonitoringMode.MOBILE_ONLY && hasWifiInternet ->
                        "Mobile Data lost (Wi-Fi monitoring is OFF)"
                    mode == MonitoringMode.WIFI_ONLY && hasMobileInternet ->
                        "Wi-Fi lost (Mobile Data monitoring is OFF)"
                    else -> "Network connectivity lost"
                }
                return LifecycleTransition.EnterWaitingForConnection(
                    sessionId = activeSessionId,
                    graceStartedAtMs = nowMs,
                    graceDeadlineMs = nowMs + GRACE_PERIOD_MS,
                    reason = reason
                )
            }
        }

        // Currently WAITING_FOR_CONNECTION
        val deadline = graceDeadlineMs ?: ((graceStartedAtMs ?: lastVerifiedSampleAtMs) + GRACE_PERIOD_MS)
        if (qualifying) {
            return if (nowMs <= deadline) {
                // Reconnected inside fixed 120s grace window -> resume SAME session
                val switched = lastActiveTransport != null && lastActiveTransport != currentTransport
                LifecycleTransition.ContinueActive(
                    sessionId = activeSessionId,
                    resumedFromGrace = true,
                    transportSwitched = switched,
                    previousTransport = if (switched) lastActiveTransport else null,
                    newTransport = currentTransport
                )
            } else {
                // Reconnection happened AFTER 120s grace expired -> finalize old session at last verified sample
                // (Next tick starts a fresh session cleanly)
                LifecycleTransition.FinalizeSession(
                    sessionId = activeSessionId,
                    endTimeMs = lastVerifiedSampleAtMs.coerceAtLeast(activeSessionStartMs),
                    finalStatus = MonitoringSessionStatus.FINALIZED,
                    reason = "120s reconnection grace period expired"
                )
            }
        }

        // Still disconnected / non-qualifying while WAITING_FOR_CONNECTION
        return if (nowMs >= deadline) {
            LifecycleTransition.FinalizeSession(
                sessionId = activeSessionId,
                endTimeMs = lastVerifiedSampleAtMs.coerceAtLeast(activeSessionStartMs),
                finalStatus = MonitoringSessionStatus.FINALIZED,
                reason = "120s reconnection grace period expired"
            )
        } else {
            LifecycleTransition.StayWaitingForConnection(
                sessionId = activeSessionId,
                graceRemainingMs = (deadline - nowMs).coerceIn(0L, GRACE_PERIOD_MS)
            )
        }
    }

    sealed interface StartupRecoveryOutcome {
        data object StartFreshOrIdle : StartupRecoveryOutcome
        data class ResumeActive(val sessionId: String, val markPostRecoveryDiscontinuity: Boolean) : StartupRecoveryOutcome
        data class EnterOrKeepGrace(
            val sessionId: String,
            val graceStartedAtMs: Long,
            val graceDeadlineMs: Long,
            val reason: String
        ) : StartupRecoveryOutcome
        data class FinalizeInterruptedOrExpired(
            val sessionId: String,
            val endTimeMs: Long,
            val finalStatus: MonitoringSessionStatus,
            val reason: String
        ) : StartupRecoveryOutcome
    }

    /**
     * Evaluates an unfinalized session recovered from SQLite after process death or device reboot.
     */
    fun evaluateStartupRecovery(
        sessionId: String,
        masterEnabled: Boolean,
        mode: MonitoringMode,
        persistedStatus: MonitoringSessionStatus,
        sessionStartTimeMs: Long,
        lastVerifiedSampleAtMs: Long,
        persistedGraceStartedAtMs: Long?,
        persistedGraceDeadlineMs: Long?,
        currentHasWifi: Boolean,
        currentHasMobile: Boolean,
        nowMs: Long
    ): StartupRecoveryOutcome {
        val anchorLastMs = maxOf(sessionStartTimeMs, lastVerifiedSampleAtMs)
        if (!masterEnabled) {
            return StartupRecoveryOutcome.FinalizeInterruptedOrExpired(
                sessionId = sessionId,
                endTimeMs = anchorLastMs,
                finalStatus = MonitoringSessionStatus.STOPPED_BY_USER,
                reason = "Monitoring disabled prior to restart"
            )
        }
        if (nowMs < anchorLastMs) {
            // Clock moved backward -> continuity cannot be verified
            return StartupRecoveryOutcome.FinalizeInterruptedOrExpired(
                sessionId = sessionId,
                endTimeMs = anchorLastMs,
                finalStatus = MonitoringSessionStatus.INTERRUPTED,
                reason = "System clock discontinuity on recovery"
            )
        }

        val currentQualifying = isNetworkQualifying(mode, currentHasWifi, currentHasMobile)
        val elapsedSinceLastMs = nowMs - anchorLastMs

        if (sessionStartTimeMs > 0L && (nowMs - sessionStartTimeMs) >= MAX_SESSION_DURATION_MS) {
            return StartupRecoveryOutcome.FinalizeInterruptedOrExpired(
                sessionId = sessionId,
                endTimeMs = anchorLastMs,
                finalStatus = MonitoringSessionStatus.FINALIZED,
                reason = "24-hour session limit reached"
            )
        }

        if (persistedStatus == MonitoringSessionStatus.WAITING_FOR_CONNECTION) {
            val deadline = persistedGraceDeadlineMs ?: ((persistedGraceStartedAtMs ?: anchorLastMs) + GRACE_PERIOD_MS)
            return when {
                nowMs > deadline -> StartupRecoveryOutcome.FinalizeInterruptedOrExpired(
                    sessionId = sessionId,
                    endTimeMs = anchorLastMs,
                    finalStatus = MonitoringSessionStatus.FINALIZED,
                    reason = "Grace period expired while service was offline"
                )
                currentQualifying -> StartupRecoveryOutcome.ResumeActive(
                    sessionId = sessionId,
                    markPostRecoveryDiscontinuity = true
                )
                else -> StartupRecoveryOutcome.EnterOrKeepGrace(
                    sessionId = sessionId,
                    graceStartedAtMs = persistedGraceStartedAtMs ?: anchorLastMs,
                    graceDeadlineMs = deadline,
                    reason = "Resumed grace countdown after recovery"
                )
            }
        }

        // Persisted status was ACTIVE before crash/reboot
        if (elapsedSinceLastMs > GRACE_PERIOD_MS) {
            return StartupRecoveryOutcome.FinalizeInterruptedOrExpired(
                sessionId = sessionId,
                endTimeMs = anchorLastMs,
                finalStatus = MonitoringSessionStatus.INTERRUPTED,
                reason = "Unverified gap exceeded 120s during interruption"
            )
        }

        return if (currentQualifying) {
            StartupRecoveryOutcome.ResumeActive(
                sessionId = sessionId,
                markPostRecoveryDiscontinuity = elapsedSinceLastMs > 5_000L
            )
        } else {
            val deadline = anchorLastMs + GRACE_PERIOD_MS
            if (nowMs >= deadline) {
                StartupRecoveryOutcome.FinalizeInterruptedOrExpired(
                    sessionId = sessionId,
                    endTimeMs = anchorLastMs,
                    finalStatus = MonitoringSessionStatus.INTERRUPTED,
                    reason = "Network unavailable on recovery and grace window elapsed"
                )
            } else {
                StartupRecoveryOutcome.EnterOrKeepGrace(
                    sessionId = sessionId,
                    graceStartedAtMs = anchorLastMs,
                    graceDeadlineMs = deadline,
                    reason = "Waiting for qualifying network after restart"
                )
            }
        }
    }

    /**
     * Resolves exact [windowStartMs, windowEndMs] for Monitoring History time filters,
     * constrained to the configured rolling retention window (1 day to 10 years).
     */
    fun resolveHistoryTimeWindow(
        filter: MonitoringHistoryTimeFilter,
        customStartMs: Long? = null,
        customEndMs: Long? = null,
        nowMs: Long = System.currentTimeMillis(),
        retentionDays: Int = RETENTION_DAYS.toInt()
    ): Pair<Long, Long> {
        val retentionCutoff = retentionCutoffMs(nowMs, retentionDays)
        return when (filter) {
            MonitoringHistoryTimeFilter.TODAY -> {
                val cal = Calendar.getInstance().apply {
                    timeInMillis = nowMs
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                maxOf(cal.timeInMillis, retentionCutoff) to nowMs
            }
            MonitoringHistoryTimeFilter.LAST_24_HOURS -> (nowMs - 86_400_000L).coerceAtLeast(retentionCutoff) to nowMs
            MonitoringHistoryTimeFilter.LAST_7_DAYS -> (nowMs - RETENTION_WINDOW_MS).coerceAtLeast(retentionCutoff) to nowMs
            MonitoringHistoryTimeFilter.CUSTOM -> {
                val s = (customStartMs ?: retentionCutoff).coerceAtLeast(retentionCutoff).coerceAtMost(nowMs)
                val e = (customEndMs ?: nowMs).coerceIn(s, nowMs)
                s to e
            }
        }
    }
}
