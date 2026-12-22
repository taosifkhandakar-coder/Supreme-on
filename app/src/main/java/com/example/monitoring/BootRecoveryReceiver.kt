package com.example.monitoring

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.SupremeOnApplication
import com.example.data.db.MonitoringEventEntity
import com.example.overlay.OverlayRecoveryJobService
import com.example.overlay.OverlayService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootRecoveryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            val app = context.applicationContext as? SupremeOnApplication ?: return
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val settings = app.container.settingsStore.getCurrent()
                    val needsNetworkRecovery = settings.networkMonitorWifiEnabled || settings.networkMonitorMobileEnabled
                    if (settings.autoRecoveryEnabled || needsNetworkRecovery) {
                        app.container.database.monitoringEventDao().insert(
                            MonitoringEventEntity(
                                timestamp = System.currentTimeMillis(),
                                category = "RECOVERY",
                                status = "OK",
                                message = "Automatic monitoring & overlay recovery triggered by $action."
                            )
                        )
                        SupremeMonitoringService.start(context)
                    }
                    if (settings.floatingTimerEnabled || settings.floatingInfoEnabled || settings.floatingNetInfoEnabled) {
                        OverlayRecoveryJobService.schedulePeriodicRecovery(context)
                        OverlayService.syncOverlayState(
                            context,
                            timerEnabled = settings.floatingTimerEnabled,
                            infoEnabled = settings.floatingInfoEnabled,
                            netInfoEnabled = settings.floatingNetInfoEnabled
                        )
                    }
                } catch (_: Exception) {
                } finally {
                    pending.finish()
                }
            }
        }
    }
}
