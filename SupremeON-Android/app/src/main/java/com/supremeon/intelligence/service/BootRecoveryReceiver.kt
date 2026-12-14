package com.supremeon.intelligence.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootRecoveryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            val prefs = context.getSharedPreferences("supreme_on_prefs", Context.MODE_PRIVATE)
            if (prefs.getBoolean("auto_recovery_enabled", true)) {
                context.startForegroundService(Intent(context, BatteryMonitorService::class.java))
            }
        }
    }
}
