package com.example.monitoring

import android.content.Context
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import com.example.data.db.MonitoringEventEntity
import com.example.data.db.SupremeOnDatabase
import com.example.data.db.UsbConnectionEventEntity
import com.example.data.db.UsbDeviceEntity
import com.example.domain.TimeAndFormatUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest

/**
 * Independent, event-driven USB peripheral tracking controller.
 * Separate from external power/charging monitoring; never polls continuously.
 */
class UsbMonitorController(
    private val context: Context,
    private val db: SupremeOnDatabase
) {
    /**
     * Reconciles live UsbManager deviceList on startup/recovery:
     * - Marks previously open events whose device is no longer attached as estimated disconnects.
     * - Opens records for any currently connected devices not yet recorded as open.
     */
    suspend fun reconcileConnectedDevices(nowMs: Long = System.currentTimeMillis()) = withContext(Dispatchers.IO) {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return@withContext
        val attachedDevices = try {
            usbManager.deviceList.values.toList()
        } catch (_: Exception) {
            emptyList()
        }

        val attachedKeys = attachedDevices.associateBy { buildDeviceIdentity(it).first }
        val dao = db.usbAndPowerDao()
        val openEvents = dao.getOpenUsbConnectionEvents()

        // Close stale open events as estimated disconnections
        for (open in openEvents) {
            if (!attachedKeys.containsKey(open.deviceKey)) {
                val dur = (nowMs - open.attachedAt).coerceAtLeast(0L)
                dao.updateUsbConnectionEvent(
                    open.copy(
                        detachedAt = nowMs,
                        durationMs = dur,
                        isEstimatedDisconnect = true,
                        notes = "Estimated disconnect recorded on service recovery"
                    )
                )
            }
        }

        // Ensure currently attached devices have open connection entries
        for ((key, device) in attachedKeys) {
            val open = dao.getOpenConnectionForDevice(key)
            if (open == null) {
                onUsbDeviceAttached(device, nowMs, note = "Detected active on service start")
            }
        }
    }

    suspend fun onUsbDeviceAttached(
        device: UsbDevice,
        nowMs: Long = System.currentTimeMillis(),
        note: String = ""
    ) = withContext(Dispatchers.IO) {
        val dao = db.usbAndPowerDao()
        val (deviceKey, serialFingerprint, certainty) = buildDeviceIdentity(device)
        val displayName = resolveDeviceDisplayName(device)
        val category = classifyUsbDevice(device)

        val existing = dao.getUsbDevice(deviceKey)
        val updated = if (existing == null) {
            UsbDeviceEntity(
                deviceKey = deviceKey,
                displayName = displayName,
                vendorId = device.vendorId,
                productId = device.productId,
                serialFingerprint = serialFingerprint,
                usbPath = device.deviceName,
                identityCertainty = certainty,
                category = category,
                firstSeenAt = nowMs,
                lastSeenAt = nowMs,
                totalInsertions = 1
            )
        } else {
            existing.copy(
                displayName = displayName,
                usbPath = device.deviceName,
                category = category,
                lastSeenAt = nowMs,
                totalInsertions = existing.totalInsertions + 1
            )
        }
        dao.upsertUsbDevice(updated)

        val existingOpen = dao.getOpenConnectionForDevice(deviceKey)
        if (existingOpen == null) {
            dao.insertUsbConnectionEvent(
                UsbConnectionEventEntity(
                    deviceKey = deviceKey,
                    attachedAt = nowMs,
                    detachedAt = null,
                    localDate = TimeAndFormatUtils.formatLocalDate(nowMs),
                    durationMs = 0L,
                    isEstimatedDisconnect = false,
                    notes = note
                )
            )
        }

        db.monitoringEventDao().insert(
            MonitoringEventEntity(
                timestamp = nowMs,
                category = "USB",
                status = "OK",
                message = "USB attached: $displayName ($category)"
            )
        )
    }

    suspend fun onUsbDeviceDetached(
        device: UsbDevice,
        nowMs: Long = System.currentTimeMillis()
    ) = withContext(Dispatchers.IO) {
        val dao = db.usbAndPowerDao()
        val (deviceKey, _, _) = buildDeviceIdentity(device)
        val open = dao.getOpenConnectionForDevice(deviceKey)
            ?: dao.getOpenUsbConnectionEvents().firstOrNull {
                val dev = dao.getUsbDevice(it.deviceKey)
                dev != null && dev.vendorId == device.vendorId && dev.productId == device.productId
            }

        if (open != null) {
            val dur = (nowMs - open.attachedAt).coerceAtLeast(0L)
            dao.updateUsbConnectionEvent(
                open.copy(
                    detachedAt = nowMs,
                    durationMs = dur,
                    isEstimatedDisconnect = false
                )
            )
        }
    }

    suspend fun closeAllOpenConnectionsForBackup(cutoffMs: Long) = withContext(Dispatchers.IO) {
        val dao = db.usbAndPowerDao()
        val openEvents = dao.getOpenUsbConnectionEvents()
        for (open in openEvents) {
            val endAt = maxOf(cutoffMs, open.attachedAt)
            dao.updateUsbConnectionEvent(
                open.copy(
                    detachedAt = endAt,
                    durationMs = (endAt - open.attachedAt).coerceAtLeast(0L),
                    isEstimatedDisconnect = false,
                    notes = if (open.notes.isBlank()) "Ended cleanly for backup" else "${open.notes} • Ended cleanly for backup"
                )
            )
        }
    }

    private fun buildDeviceIdentity(device: UsbDevice): Triple<String, String?, String> {
        val serial = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                // Only accessible when USB permission has been granted; gracefully catch SecurityException
                device.serialNumber?.takeIf { it.isNotBlank() }
            } else {
                @Suppress("DEPRECATION")
                device.serialNumber?.takeIf { it.isNotBlank() }
            }
        } catch (_: SecurityException) {
            null
        } catch (_: Exception) {
            null
        }

        return if (serial != null) {
            val fp = sha256Short("${device.vendorId}:${device.productId}:$serial")
            Triple("ser_${device.vendorId}_${device.productId}_$fp", fp, "SERIAL_VERIFIED")
        } else {
            val cleanPath = device.deviceName.replace("/", "_")
            Triple("vid_${device.vendorId}_pid_${device.productId}_$cleanPath", null, "PATH_AND_VID_PID")
        }
    }

    private fun resolveDeviceDisplayName(device: UsbDevice): String {
        val product = device.productName?.trim()?.takeIf { it.isNotBlank() }
        val manufacturer = device.manufacturerName?.trim()?.takeIf { it.isNotBlank() }
        return when {
            manufacturer != null && product != null -> "$manufacturer $product"
            product != null -> product
            manufacturer != null -> "$manufacturer USB Device"
            else -> "USB 0x${device.vendorId.toString(16).uppercase()}:0x${device.productId.toString(16).uppercase()}"
        }
    }

    fun classifyUsbDevice(device: UsbDevice): String {
        val classes = mutableListOf(device.deviceClass)
        var hidKeyboardOrMouse = false
        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            classes.add(intf.interfaceClass)
            if (intf.interfaceClass == UsbConstants.USB_CLASS_HID &&
                intf.interfaceSubclass == 1 &&
                (intf.interfaceProtocol == 1 || intf.interfaceProtocol == 2)
            ) {
                hidKeyboardOrMouse = true
            }
        }

        if (hidKeyboardOrMouse) return "Keyboards & Mice"
        return when {
            classes.contains(UsbConstants.USB_CLASS_AUDIO) -> "USB Audio Device"
            classes.contains(UsbConstants.USB_CLASS_MASS_STORAGE) -> "Storage Device"
            classes.contains(UsbConstants.USB_CLASS_VIDEO) -> "USB Video Device"
            classes.contains(UsbConstants.USB_CLASS_HID) -> "Human Interface Device"
            classes.contains(UsbConstants.USB_CLASS_COMM) -> "Communication Device"
            classes.contains(UsbConstants.USB_CLASS_CDC_DATA) -> "CDC Data Device"
            classes.contains(UsbConstants.USB_CLASS_PRINTER) -> "Printer"
            classes.contains(UsbConstants.USB_CLASS_STILL_IMAGE) -> "Imaging Device"
            classes.contains(UsbConstants.USB_CLASS_HUB) -> "USB Hub"
            classes.contains(UsbConstants.USB_CLASS_CSCID) -> "Smart-Card Device"
            classes.contains(UsbConstants.USB_CLASS_VENDOR_SPEC) -> "Vendor-Specific Device"
            else -> "Generic USB Device"
        }
    }

    private fun sha256Short(input: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(input.toByteArray()).take(8).joinToString("") { "%02x".format(it) }
    }
}
