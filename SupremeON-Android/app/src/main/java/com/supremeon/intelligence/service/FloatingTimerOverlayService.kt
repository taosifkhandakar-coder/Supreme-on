package com.supremeon.intelligence.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.supremeon.intelligence.data.db.SupremeOnDatabaseHelper
import com.supremeon.intelligence.domain.BatteryPhysics
import kotlin.math.abs

class FloatingTimerOverlayService : Service() {
    companion object {
        private const val CHANNEL_ID = "supreme_on_overlay"
        private const val NOTIF_ID = 1002
    }

    private lateinit var wm: WindowManager
    private lateinit var dbHelper: SupremeOnDatabaseHelper
    private var container: LinearLayout? = null
    private lateinit var rowViews: List<TextView>
    private val handler = Handler(Looper.getMainLooper())
    private var mode = 'A'
    private var modeDStartTs = 0L

    private val tickRunnable = object : Runnable {
        override fun run() {
            updateOverlayValues()
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        dbHelper = SupremeOnDatabaseHelper(applicationContext)
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Supreme ON Floating Timer", NotificationManager.IMPORTANCE_LOW))
        val notif = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Supreme ON Floating Timer")
            .setContentText("Tap to cycle modes A/B/C · Hold 2s for Mode D")
            .setSmallIcon(android.R.drawable.ic_menu_recent_history)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notif)
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 32
            y = 180
        }

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(215, 7, 10, 15))
            setPadding(20, 14, 20, 14)
        }

        rowViews = (0..3).map {
            TextView(this).apply {
                setTextColor(Color.parseColor("#06B6D4"))
                textSize = 13f
                typeface = Typeface.MONOSPACE
                layout.addView(this)
            }
        }

        var downX = 0f
        var downY = 0f
        var origX = 0
        var origY = 0
        var heldLong = false
        val holdRunnable = Runnable {
            heldLong = true
            if (mode == 'D') {
                mode = 'A'
            } else {
                mode = 'D'
                modeDStartTs = System.currentTimeMillis()
            }
            updateOverlayValues()
        }

        layout.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    origX = params.x
                    origY = params.y
                    heldLong = false
                    handler.postDelayed(holdRunnable, 2000L)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (abs(dx) > 12f || abs(dy) > 12f) {
                        handler.removeCallbacks(holdRunnable)
                        params.x = (origX + dx).toInt()
                        params.y = (origY + dy).toInt()
                        wm.updateViewLayout(layout, params)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(holdRunnable)
                    val moved = abs(event.rawX - downX) > 12f || abs(event.rawY - downY) > 12f
                    if (!moved && !heldLong) {
                        mode = when (mode) {
                            'A' -> 'B'
                            'B' -> 'C'
                            'C' -> if (modeDStartTs > 0L) 'D' else 'A'
                            else -> 'A'
                        }
                        updateOverlayValues()
                    }
                    true
                }
                else -> false
            }
        }

        container = layout
        wm.addView(layout, params)
        handler.post(tickRunnable)
    }

    private fun updateOverlayValues() {
        val prefs = getSharedPreferences("supreme_on_prefs", Context.MODE_PRIVATE)
        val installTs = prefs.getLong("install_epoch_ts", System.currentTimeMillis())
        val bm = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val uah = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        val remMah = if (uah > 0) uah / 1000.0 else null
        val curMa = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) / 1000.0
        val pwrW = BatteryPhysics.computePowerWatts(3.85, curMa)
        val remSec = BatteryPhysics.estimateRemainingRuntimeSec(remMah, 3.85, pwrW)
        val screenOnMs = if (mode == 'D') (System.currentTimeMillis() - modeDStartTs).coerceAtLeast(0L) else dbHelper.getTodayScreenOnMs(installTs)

        rowViews[0].text = "${mode}${remMah?.toInt() ?: 0}"
        rowViews[1].text = BatteryPhysics.formatTimerHms(screenOnMs)
        rowViews[2].text = "%.2f".format(pwrW)
        rowViews[3].text = if (remSec != null) BatteryPhysics.formatTimerHms(remSec * 1000L) else "--:--:--"
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        handler.removeCallbacks(tickRunnable)
        container?.let { runCatching { wm.removeView(it) } }
        super.onDestroy()
    }
}
