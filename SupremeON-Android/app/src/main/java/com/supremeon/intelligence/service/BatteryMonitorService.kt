package com.supremeon.intelligence.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.content.IntentCompat
import com.supremeon.intelligence.data.db.BatterySessionRow
import com.supremeon.intelligence.data.db.SupremeOnDatabaseHelper
import com.supremeon.intelligence.domain.BatteryPhysics

class BatteryMonitorService : Service() {
    companion object {
        private const val CHANNEL_ID = "supreme_on_monitor"
        private const val NOTIF_ID = 1001
    }

    private lateinit var dbHelper: SupremeOnDatabaseHelper
    private val handler = Handler(Looper.getMainLooper())
    private var activeSessionId: String? = null
    private var activeType: String? = null
    private var activeStartTs: Long = 0L
    private var initialPct: Double = 0.0
    private var initialMah: Double? = null
    private var powerSumW: Double = 0.0
    private var sampleCount: Int = 0

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val device = IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                ?: return
            val key = "0x%04X:0x%04X".format(device.vendorId, device.productId)
            val name = device.productName ?: device.deviceName
            val now = System.currentTimeMillis()
            when (intent.action) {
                UsbManager.ACTION_USB_DEVICE_ATTACHED ->
                    dbHelper.recordUsbAttach(key, name, "0x%04X".format(device.vendorId), "0x%04X".format(device.productId), now)
                UsbManager.ACTION_USB_DEVICE_DETACHED ->
                    dbHelper.recordUsbDetach(key, now)
            }
        }
    }

    private val sampleRunnable = object : Runnable {
        override fun run() {
            sampleBattery()
            handler.postDelayed(this, 10_000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        dbHelper = SupremeOnDatabaseHelper(applicationContext)
        ensureChannel()
        val notif = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Supreme ON Monitoring Active")
            .setContentText("Recording battery physics, USB events & session boundaries")
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notif)
        }

        val usbFilter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        registerReceiver(usbReceiver, usbFilter)
        handler.post(sampleRunnable)
    }

    private fun sampleBattery() {
        val now = System.currentTimeMillis()
        val bm = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val intent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100)?.coerceAtLeast(1) ?: 100
        val pct = if (level >= 0) (level * 100.0) / scale else bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).toDouble()
        val voltageMv = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 3850) ?: 3850
        val voltageV = voltageMv / 1000.0
        val currentUa = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val currentMa = currentUa / 1000.0
        val uah = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        val remMah = if (uah > 0) uah / 1000.0 else null
        val isCharging = bm.isCharging
        val type = if (isCharging) "charging" else "discharging"
        val powerW = BatteryPhysics.computePowerWatts(voltageV, currentMa)

        if (activeType != type) {
            activeSessionId = "bs_${type}_${now}"
            activeType = type
            activeStartTs = now
            initialPct = pct
            initialMah = remMah
            powerSumW = 0.0
            sampleCount = 0
        }

        powerSumW += powerW
        sampleCount += 1
        val avgPwr = powerSumW / sampleCount.coerceAtLeast(1)
        val estMah = if (initialMah != null && remMah != null) {
            kotlin.math.abs(if (isCharging) remMah - initialMah!! else initialMah!! - remMah)
        } else null
        val capMah = BatteryPhysics.estimateCapacityMah(initialPct, pct, initialMah, remMah, isCharging)
        val durationSec = ((now - activeStartTs) / 1000.0).coerceAtLeast(1.0)

        dbHelper.upsertBatterySession(
            row = BatterySessionRow(
                id = activeSessionId ?: "bs_${type}_${now}",
                type = type,
                startTs = activeStartTs,
                endTs = now,
                initialPct = initialPct,
                finalPct = pct,
                estimatedMah = estMah,
                avgPowerW = avgPwr,
                estimatedCapacityMah = capMah
            ),
            initialMah = initialMah,
            finalMah = remMah,
            energyJ = avgPwr * durationSec
        )
    }

    private fun ensureChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ch = NotificationChannel(CHANNEL_ID, "Supreme ON Telemetry", NotificationManager.IMPORTANCE_LOW)
        nm.createNotificationChannel(ch)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        handler.removeCallbacks(sampleRunnable)
        runCatching { unregisterReceiver(usbReceiver) }
        super.onDestroy()
    }
}
