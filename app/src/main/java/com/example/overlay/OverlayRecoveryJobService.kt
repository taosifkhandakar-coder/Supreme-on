package com.example.overlay

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import com.example.SupremeOnApplication
import com.example.monitoring.SupremeMonitoringService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Persisted JobScheduler recovery watchdog for both Supreme ON floating overlays
 * and core monitoring service. Runs every 15 minutes (surviving reboots) plus an
 * immediate recovery pass after task removal, checking real WindowManager attachment
 * and overlay heartbeat freshness rather than trusting stale booleans.
 */
class OverlayRecoveryJobService : JobService() {

    companion object {
        const val JOB_ID_PERIODIC = 4101
        const val JOB_ID_IMMEDIATE = 4102
        private const val HEARTBEAT_STALE_MS = 45_000L

        fun schedulePeriodicRecovery(context: Context) {
            try {
                val js = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
                val existing = js.allPendingJobs.any { it.id == JOB_ID_PERIODIC }
                if (existing) return
                val job = JobInfo.Builder(
                    JOB_ID_PERIODIC,
                    ComponentName(context, OverlayRecoveryJobService::class.java)
                )
                    .setPeriodic(15 * 60 * 1000L)
                    .setPersisted(true)
                    .build()
                js.schedule(job)
            } catch (_: Exception) {
            }
        }

        fun cancelPeriodicRecovery(context: Context) {
            try {
                val js = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
                js.cancel(JOB_ID_PERIODIC)
            } catch (_: Exception) {
            }
        }

        fun scheduleImmediateRecovery(context: Context) {
            try {
                val js = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
                val job = JobInfo.Builder(
                    JOB_ID_IMMEDIATE,
                    ComponentName(context, OverlayRecoveryJobService::class.java)
                )
                    .setMinimumLatency(1_500L)
                    .setOverrideDeadline(4_500L)
                    .build()
                js.schedule(job)
            } catch (_: Exception) {
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters?): Boolean {
        val app = applicationContext as? SupremeOnApplication ?: return false
        scope.launch {
            try {
                val settings = app.container.settingsStore.getCurrent()
                val runtime = app.container.telemetryBus.overlayRuntime.value
                val nowElapsed = SystemClock.elapsedRealtime()

                if (settings.autoRecoveryEnabled && !app.container.telemetryBus.health.value.serviceRunning) {
                    runCatching { SupremeMonitoringService.start(applicationContext) }
                }

                val anyOverlayEnabled = settings.floatingTimerEnabled ||
                    settings.floatingInfoEnabled ||
                    settings.floatingNetInfoEnabled
                if (!anyOverlayEnabled) {
                    cancelPeriodicRecovery(applicationContext)
                    return@launch
                }

                if (!Settings.canDrawOverlays(applicationContext)) {
                    app.container.telemetryBus.updateOverlayRuntime {
                        it.copy(
                            timerStatus = if (settings.floatingTimerEnabled) OverlayStatus.WAITING_FOR_PERMISSIONS else OverlayStatus.OFF,
                            infoStatus = if (settings.floatingInfoEnabled) OverlayStatus.WAITING_FOR_PERMISSIONS else OverlayStatus.OFF,
                            netInfoStatus = if (settings.floatingNetInfoEnabled) OverlayStatus.WAITING_FOR_PERMISSIONS else OverlayStatus.OFF
                        )
                    }
                    return@launch
                }

                val timerUnhealthy = settings.floatingTimerEnabled && (
                    !runtime.timerAttached ||
                        runtime.timerStatus != OverlayStatus.ACTIVE ||
                        (runtime.timerHeartbeatElapsedMs > 0L && (nowElapsed - runtime.timerHeartbeatElapsedMs) > HEARTBEAT_STALE_MS)
                    )
                val infoUnhealthy = settings.floatingInfoEnabled && (
                    !runtime.infoAttached ||
                        runtime.infoStatus != OverlayStatus.ACTIVE ||
                        (runtime.infoHeartbeatElapsedMs > 0L && (nowElapsed - runtime.infoHeartbeatElapsedMs) > HEARTBEAT_STALE_MS)
                    )
                val netInfoUnhealthy = settings.floatingNetInfoEnabled && (
                    !runtime.netInfoAttached ||
                        runtime.netInfoStatus != OverlayStatus.ACTIVE ||
                        (runtime.netInfoHeartbeatElapsedMs > 0L && (nowElapsed - runtime.netInfoHeartbeatElapsedMs) > HEARTBEAT_STALE_MS)
                    )

                if (!runtime.serviceRunning || timerUnhealthy || infoUnhealthy || netInfoUnhealthy) {
                    OverlayDiagnosticsLogger.recordEvent(
                        applicationContext,
                        "RECOVERY_JOB",
                        "restarting",
                        "timerUnhealthy=$timerUnhealthy infoUnhealthy=$infoUnhealthy netInfoUnhealthy=$netInfoUnhealthy serviceRunning=${runtime.serviceRunning}"
                    )
                    app.container.telemetryBus.updateOverlayRuntime {
                        it.copy(
                            timerStatus = if (timerUnhealthy) OverlayStatus.RECOVERING else it.timerStatus,
                            infoStatus = if (infoUnhealthy) OverlayStatus.RECOVERING else it.infoStatus,
                            netInfoStatus = if (netInfoUnhealthy) OverlayStatus.RECOVERING else it.netInfoStatus
                        )
                    }
                    OverlayService.syncOverlayState(
                        applicationContext,
                        timerEnabled = settings.floatingTimerEnabled,
                        infoEnabled = settings.floatingInfoEnabled,
                        netInfoEnabled = settings.floatingNetInfoEnabled
                    )
                }
            } catch (t: Throwable) {
                OverlayDiagnosticsLogger.recordFailure(applicationContext, "RECOVERY_JOB", "onStartJob", t)
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        scope.cancel()
        return true
    }
}
