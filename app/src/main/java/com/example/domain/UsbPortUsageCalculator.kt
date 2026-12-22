package com.example.domain

import com.example.data.db.ExternalPowerEventEntity
import com.example.data.db.PowerSources
import com.example.data.db.UsbConnectionEventEntity

data class UsbPortUsageSummary(
    val filterTotalUses: Int,
    val filterWiredChargingUses: Int,
    val filterUsbPeripheralUses: Int,
    val todayTotalUses: Int,
    val weekTotalUses: Int,
    val monthTotalUses: Int,
    val lifetimeTotalUses: Int,
    val activeWiredChargingCount: Int,
    val activeUsbPeripheralCount: Int
) {
    val activeTotalCount: Int get() = activeWiredChargingCount + activeUsbPeripheralCount
}

/**
 * Computes physical USB port usage counts by combining USB host peripheral insertions
 * with wired charging/external-power connections (AC, USB, and wired OTHER), while
 * excluding non-physical WIRELESS charging pads.
 */
object UsbPortUsageCalculator {

    fun isPhysicalUsbPortPowerSource(powerSource: String): Boolean {
        val norm = powerSource.trim().uppercase()
        return norm != PowerSources.WIRELESS &&
            norm != PowerSources.BATTERY &&
            norm.isNotEmpty()
    }

    fun computeSummary(
        usbEvents: List<UsbConnectionEventEntity>,
        powerEvents: List<ExternalPowerEventEntity>,
        periodIndex: Int, // 0=Today, 1=Week, 2=Month, 3=Lifetime
        todayStartDate: String,
        weekStartDate: String,
        monthStartDate: String
    ): UsbPortUsageSummary {
        val uniqueUsb = usbEvents.distinctBy { it.id }
        val uniqueWiredPower = powerEvents
            .distinctBy { it.id }
            .filter { isPhysicalUsbPortPowerSource(it.powerSource) }

        val filterUsb = when (periodIndex) {
            0 -> uniqueUsb.count { it.localDate >= todayStartDate }
            1 -> uniqueUsb.count { it.localDate >= weekStartDate }
            2 -> uniqueUsb.count { it.localDate >= monthStartDate }
            else -> uniqueUsb.size
        }
        val filterWired = when (periodIndex) {
            0 -> uniqueWiredPower.count { it.localDate >= todayStartDate }
            1 -> uniqueWiredPower.count { it.localDate >= weekStartDate }
            2 -> uniqueWiredPower.count { it.localDate >= monthStartDate }
            else -> uniqueWiredPower.size
        }

        val todayTotal = uniqueUsb.count { it.localDate == todayStartDate } +
            uniqueWiredPower.count { it.localDate == todayStartDate }
        val weekTotal = uniqueUsb.count { it.localDate >= weekStartDate } +
            uniqueWiredPower.count { it.localDate >= weekStartDate }
        val monthTotal = uniqueUsb.count { it.localDate >= monthStartDate } +
            uniqueWiredPower.count { it.localDate >= monthStartDate }
        val lifetimeTotal = uniqueUsb.size + uniqueWiredPower.size

        return UsbPortUsageSummary(
            filterTotalUses = filterUsb + filterWired,
            filterWiredChargingUses = filterWired,
            filterUsbPeripheralUses = filterUsb,
            todayTotalUses = todayTotal,
            weekTotalUses = weekTotal,
            monthTotalUses = monthTotal,
            lifetimeTotalUses = lifetimeTotal,
            activeWiredChargingCount = uniqueWiredPower.count { it.endTime == null },
            activeUsbPeripheralCount = uniqueUsb.count { it.detachedAt == null }
        )
    }
}
