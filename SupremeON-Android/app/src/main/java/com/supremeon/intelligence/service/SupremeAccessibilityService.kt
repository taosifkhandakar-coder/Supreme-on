package com.supremeon.intelligence.service

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.view.accessibility.AccessibilityEvent
import com.supremeon.intelligence.data.db.SupremeOnDatabaseHelper
import com.supremeon.intelligence.domain.BatteryPhysics

class SupremeAccessibilityService : AccessibilityService() {
    private lateinit var dbHelper: SupremeOnDatabaseHelper
    private var currentPackage: String? = null
    private var sessionStartTs: Long = 0L
    private var startRemainingMah: Double? = null
    private var screenOn: Boolean = true
    private var screenOffStartTs: Long = 0L
    private var remainingBeforeScreenOffMah: Double? = null
    private var installEpochTs: Long = 0L

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val now = System.currentTimeMillis()
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    closeCurrentInterval(now)
                    screenOn = false
                    screenOffStartTs = now
                    remainingBeforeScreenOffMah = readChargeCounterMah()
                }
                Intent.ACTION_SCREEN_ON -> {
                    screenOn = true
                    val afterMah = readChargeCounterMah()
                    val bm = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
                    val charging = bm.isCharging
                    val offMah = BatteryPhysics.computeScreenOffDischargeMah(
                        remainingBeforeScreenOffMah,
                        afterMah,
                        hadChargingInterruption = charging
                    )
                    if (screenOffStartTs > 0L) {
                        dbHelper.recordScreenOffInterval(
                            startTs = screenOffStartTs,
                            endTs = now,
                            beforeMah = remainingBeforeScreenOffMah,
                            afterMah = afterMah,
                            dischargeMah = offMah,
                            hadChargingInterruption = charging
                        )
                    }
                    screenOffStartTs = 0L
                }
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        dbHelper = SupremeOnDatabaseHelper(applicationContext)
        val prefs = getSharedPreferences("supreme_on_prefs", Context.MODE_PRIVATE)
        installEpochTs = prefs.getLong("install_epoch_ts", 0L)
        if (installEpochTs == 0L) {
            installEpochTs = System.currentTimeMillis()
            prefs.edit().putLong("install_epoch_ts", installEpochTs).apply()
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        registerReceiver(screenReceiver, filter)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!screenOn || event == null) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == currentPackage) return
        val now = System.currentTimeMillis()
        closeCurrentInterval(now)
        currentPackage = pkg
        sessionStartTs = now
        startRemainingMah = readChargeCounterMah()
    }

    private fun closeCurrentInterval(endTs: Long) {
        val pkg = currentPackage ?: return
        if (endTs > sessionStartTs && sessionStartTs >= installEpochTs) {
            val bm = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val charging = bm.isCharging
            val endMah = readChargeCounterMah()
            val deltaMah = if (!charging && startRemainingMah != null && endMah != null) {
                (startRemainingMah!! - endMah).coerceAtLeast(0.0)
            } else null
            dbHelper.recordForegroundInterval(
                packageName = pkg,
                startTs = sessionStartTs,
                endTs = endTs,
                isCharging = charging,
                attributedMah = deltaMah,
                attributedEnergyJ = deltaMah?.let { it * 3.85 * 3.6 }
            )
        }
        currentPackage = null
    }

    private fun readChargeCounterMah(): Double? {
        val bm = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val uah = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        return if (uah > 0) uah / 1000.0 else null
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        runCatching { unregisterReceiver(screenReceiver) }
        super.onDestroy()
    }
}
