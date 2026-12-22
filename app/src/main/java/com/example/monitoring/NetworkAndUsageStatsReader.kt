package com.example.monitoring

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Process
import android.util.LruCache
import com.example.data.db.AppIdentityEntity
import com.example.domain.AppNetworkBucketPoint
import com.example.domain.OsNetworkHourBytes
import com.example.domain.OsNetworkHourSnapshot
import com.example.domain.RawUidNetworkUsage
import com.example.domain.ScreenTimeReconciler
import com.example.domain.TimeAndFormatUtils
import java.util.Calendar
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class UidNetworkTotals(
    val uid: Int,
    val wifiRxBytes: Long,
    val wifiTxBytes: Long,
    val mobileRxBytes: Long,
    val mobileTxBytes: Long
) {
    val totalWifiBytes: Long get() = wifiRxBytes + wifiTxBytes
    val totalMobileBytes: Long get() = mobileRxBytes + mobileTxBytes
    val totalBytes: Long get() = totalWifiBytes + totalMobileBytes
}

data class DeviceNetworkWindowTotals(
    val wifiRxBytes: Long?,
    val wifiTxBytes: Long?,
    val mobileRxBytes: Long?,
    val mobileTxBytes: Long?,
    val perUid: Map<Int, UidNetworkTotals>,
    val statsAvailable: Boolean,
    val tetheringWifiRxBytes: Long = 0L,
    val tetheringWifiTxBytes: Long = 0L,
    val tetheringMobileRxBytes: Long = 0L,
    val tetheringMobileTxBytes: Long = 0L,
    val wifiDeviceSummaryAvailable: Boolean = false,
    val mobileDeviceSummaryAvailable: Boolean = false
) {
    val tetheringTotalBytes: Long
        get() = tetheringWifiRxBytes + tetheringWifiTxBytes + tetheringMobileRxBytes + tetheringMobileTxBytes
}

data class ReconciledForegroundInterval(
    val packageName: String,
    val startTime: Long,
    val endTime: Long
)

class NetworkAndUsageStatsReader(private val context: Context) {
    private val iconCache = LruCache<String, Drawable>(400)
    private val labelCache = LruCache<String, String>(500)

    companion object {
        const val PKG_TETHERING = "system.uid.tethering"
        const val PKG_REMOVED = "system.uid.removed"
        const val PKG_SYSTEM_OS = "system.uid.0"

        /** Whole-device OS summary is the authority; UID totals are fallback attribution only. */
        internal fun selectDeviceOrUidTotal(
            deviceSummaryBytes: Long?,
            uidSummaryBytes: Long,
            explicitTetherFallbackBytes: Long
        ): Long = deviceSummaryBytes?.coerceAtLeast(0L)
            ?: (uidSummaryBytes.coerceAtLeast(0L) + explicitTetherFallbackBytes.coerceAtLeast(0L))

        fun resolveUidPackageKey(uid: Int, packages: List<String>): String? {
            if (packages.isNotEmpty()) return packages.first()
            return when (uid) {
                NetworkStats.Bucket.UID_TETHERING -> PKG_TETHERING
                NetworkStats.Bucket.UID_REMOVED -> PKG_REMOVED
                Process.SYSTEM_UID, 0 -> PKG_SYSTEM_OS
                else -> null
            }
        }

        /**
         * Proportionally clips a NetworkStats.Bucket's rx/tx bytes to the overlap between
         * [bucketStart, effectiveBucketEnd] and [windowStart, windowEnd], where
         * `effectiveBucketEnd = minOf(bucketEnd, nowMs)` so currently-open live OS buckets
         * (e.g., 12:00-14:00 at 12:52) never undercount in-progress traffic while completed
         * multi-hour buckets split accurately across hour and midnight boundaries.
         */
        internal fun clipBucketBytes(
            bucketStart: Long,
            bucketEnd: Long,
            rxBytes: Long,
            txBytes: Long,
            windowStart: Long,
            windowEnd: Long,
            nowMs: Long = Long.MAX_VALUE
        ): Pair<Long, Long> {
            val safeRx = rxBytes.coerceAtLeast(0L)
            val safeTx = txBytes.coerceAtLeast(0L)
            if (safeRx == 0L && safeTx == 0L) return 0L to 0L
            if (windowEnd <= windowStart) return 0L to 0L
            // If bucket timestamps are missing/invalid, trust the query window
            if (bucketStart <= 0L || bucketEnd <= bucketStart) {
                return safeRx to safeTx
            }
            val effectiveEnd = minOf(bucketEnd, maxOf(bucketStart + 1L, nowMs))
            val overlapStart = maxOf(bucketStart, windowStart)
            val overlapEnd = minOf(effectiveEnd, windowEnd)
            if (overlapEnd <= overlapStart) return 0L to 0L
            if (bucketStart >= windowStart && effectiveEnd <= windowEnd) {
                return safeRx to safeTx
            }
            val bucketDur = (effectiveEnd - bucketStart).coerceAtLeast(1L).toDouble()
            val overlapDur = (overlapEnd - overlapStart).coerceAtLeast(0L).toDouble()
            val ratio = (overlapDur / bucketDur).coerceIn(0.0, 1.0)
            return (safeRx * ratio).toLong().coerceIn(0L, safeRx) to
                (safeTx * ratio).toLong().coerceIn(0L, safeTx)
        }

        /**
         * Remainder-safe proportional split of a NetworkStats.Bucket across local clock hours
         * (DST-aware). Guarantees sum(slices.rxBytes) == rxBytes and sum(slices.txBytes) == txBytes.
         */
        fun splitNetworkBucketAcrossHours(
            startMs: Long,
            endMs: Long,
            rxBytes: Long,
            txBytes: Long
        ): List<NetworkHourSlice> {
            val safeRx = rxBytes.coerceAtLeast(0L)
            val safeTx = txBytes.coerceAtLeast(0L)
            if (safeRx == 0L && safeTx == 0L) return emptyList()
            val effectiveEnd = if (endMs > startMs) endMs else startMs + 1L
            val hourSlices = com.example.domain.TimeAndFormatUtils.splitAcrossLocalHours(startMs, effectiveEnd)
            if (hourSlices.isEmpty()) {
                return listOf(NetworkHourSlice(com.example.domain.TimeAndFormatUtils.startOfLocalHour(startMs), safeRx, safeTx))
            }
            if (hourSlices.size == 1) {
                return listOf(NetworkHourSlice(hourSlices[0].hourStartEpoch, safeRx, safeTx))
            }
            val totalDur = hourSlices.sumOf { it.durationMs.coerceAtLeast(1L) }.toDouble()
            var remRx = safeRx
            var remTx = safeTx
            return hourSlices.mapIndexed { idx, slice ->
                val isLast = idx == hourSlices.lastIndex
                val sRx = if (isLast) remRx.coerceAtLeast(0L) else {
                    ((safeRx.toDouble() * slice.durationMs.coerceAtLeast(1L)) / totalDur).toLong().coerceIn(0L, remRx)
                }
                val sTx = if (isLast) remTx.coerceAtLeast(0L) else {
                    ((safeTx.toDouble() * slice.durationMs.coerceAtLeast(1L)) / totalDur).toLong().coerceIn(0L, remTx)
                }
                remRx -= sRx
                remTx -= sTx
                NetworkHourSlice(slice.hourStartEpoch, sRx, sTx)
            }.filter { it.rxBytes > 0L || it.txBytes > 0L }
        }

        fun resolveVirtualUidDisplay(uid: Int): Pair<String, Boolean>? = when (uid) {
            NetworkStats.Bucket.UID_TETHERING -> "Hotspot & Tethering" to true
            NetworkStats.Bucket.UID_REMOVED -> "Removed Apps" to true
            Process.SYSTEM_UID, 0 -> "Android OS & System" to true
            else -> null
        }

        fun resolveVirtualPackageIdentity(
            packageName: String,
            nowMs: Long = System.currentTimeMillis()
        ): AppIdentityEntity? {
            return when {
                packageName == PKG_TETHERING -> AppIdentityEntity(
                    packageName = PKG_TETHERING,
                    appName = "Hotspot & Tethering",
                    uid = NetworkStats.Bucket.UID_TETHERING,
                    isSystemApp = true,
                    firstSeenAt = nowMs,
                    lastSeenAt = nowMs
                )
                packageName == PKG_REMOVED -> AppIdentityEntity(
                    packageName = PKG_REMOVED,
                    appName = "Removed Apps",
                    uid = NetworkStats.Bucket.UID_REMOVED,
                    isSystemApp = true,
                    firstSeenAt = nowMs,
                    lastSeenAt = nowMs
                )
                packageName == PKG_SYSTEM_OS -> AppIdentityEntity(
                    packageName = PKG_SYSTEM_OS,
                    appName = "Android OS & System",
                    uid = Process.SYSTEM_UID,
                    isSystemApp = true,
                    firstSeenAt = nowMs,
                    lastSeenAt = nowMs
                )
                packageName.startsWith("system.uid.") -> {
                    val uid = packageName.removePrefix("system.uid.").toIntOrNull() ?: -1
                    AppIdentityEntity(
                        packageName = packageName,
                        appName = if (uid >= 0) "System Service (UID $uid)" else "System Service",
                        uid = uid,
                        isSystemApp = true,
                        firstSeenAt = nowMs,
                        lastSeenAt = nowMs
                    )
                }
                else -> null
            }
        }

        fun isVirtualSystemPackage(packageName: String): Boolean =
            packageName.startsWith("system.uid.")
    }

    fun resolveAppIdentity(packageName: String, nowMs: Long = System.currentTimeMillis()): AppIdentityEntity {
        resolveVirtualPackageIdentity(packageName, nowMs)?.let { virtual ->
            labelCache.put(packageName, virtual.appName)
            return virtual
        }
        val pm = context.packageManager
        return try {
            val ai = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getApplicationInfo(packageName, 0)
            }
            val label = pm.getApplicationLabel(ai)?.toString()?.takeIf { it.isNotBlank() } ?: packageName
            labelCache.put(packageName, label)
            val isSystem = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0 ||
                (ai.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
            AppIdentityEntity(
                packageName = packageName,
                appName = label,
                uid = ai.uid,
                isSystemApp = isSystem,
                firstSeenAt = nowMs,
                lastSeenAt = nowMs
            )
        } catch (_: Exception) {
            AppIdentityEntity(
                packageName = packageName,
                appName = packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() },
                uid = -1,
                isSystemApp = packageName.startsWith("com.android.") || packageName == "android",
                firstSeenAt = nowMs,
                lastSeenAt = nowMs
            )
        }
    }

    fun getAppLabel(packageName: String): String {
        labelCache.get(packageName)?.let { return it }
        return resolveAppIdentity(packageName).appName
    }

    fun getAppIcon(packageName: String): Drawable? {
        iconCache.get(packageName)?.let { return it }
        return try {
            val d = context.packageManager.getApplicationIcon(packageName)
            iconCache.put(packageName, d)
            d
        } catch (_: Exception) {
            null
        }
    }

    fun getPackageNamesForUid(uid: Int): List<String> {
        return try {
            context.packageManager.getPackagesForUid(uid)?.toList() ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    @Suppress("DEPRECATION")
    fun readCurrentConnectionStatus(): Triple<String, Boolean, Boolean> {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val activeNet = cm.activeNetwork
            val activeCaps = activeNet?.let { cm.getNetworkCapabilities(it) }

            fun isValidatedInternet(caps: NetworkCapabilities?): Boolean {
                if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return false
                val notSuspended = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED)
                } else true
                val validated = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) &&
                        !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)
                } else true
                return notSuspended && validated
            }

            // Prefer activeNet if validated; otherwise prefer any validated INTERNET network (e.g. 4G active while Wi-Fi has no internet)
            val resolvedCaps: NetworkCapabilities = when {
                isValidatedInternet(activeCaps) -> activeCaps!!
                else -> {
                    val validatedAlt = cm.allNetworks.firstOrNull { net ->
                        val c = cm.getNetworkCapabilities(net)
                        isValidatedInternet(c)
                    }?.let { cm.getNetworkCapabilities(it) }
                    validatedAlt ?: activeCaps ?: cm.allNetworks.firstOrNull { net ->
                        cm.getNetworkCapabilities(net)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
                    }?.let { cm.getNetworkCapabilities(it) }
                    ?: return Triple("Offline", false, false)
                }
            }

            val connected = resolvedCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                (Build.VERSION.SDK_INT < Build.VERSION_CODES.P ||
                    resolvedCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED))
            val metered = !resolvedCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            val type = when {
                resolvedCaps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
                    !resolvedCaps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Mobile Data"
                resolvedCaps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                    !resolvedCaps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Wi-Fi"
                resolvedCaps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                resolvedCaps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile Data"
                resolvedCaps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                resolvedCaps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) -> "Bluetooth"
                else -> "Other"
            }
            Triple(type, connected, metered)
        } catch (_: Exception) {
            Triple("Unavailable", false, false)
        }
    }

    /**
     * Reads real Android NetworkStatsManager totals strictly bounded >= installEpochMs.
     * Never fabricates data when Usage Access is denied or system restricts access.
     */
    @Suppress("DEPRECATION")
    suspend fun readNetworkTotalsInWindow(
        startMs: Long,
        endMs: Long,
        installEpochMs: Long
    ): DeviceNetworkWindowTotals = withContext(Dispatchers.IO) {
        val clampedStart = maxOf(startMs, installEpochMs)
        if (!PermissionChecker.hasUsageAccess(context) || endMs <= clampedStart) {
            return@withContext DeviceNetworkWindowTotals(null, null, null, null, emptyMap(), false)
        }

        try {
            val nsm = context.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
            val nowMs = System.currentTimeMillis()
            val uidMap = mutableMapOf<Int, LongArray>() // [wifiRx, wifiTx, mobRx, mobTx]

            var wifiRxTotal = 0L
            var wifiTxTotal = 0L
            var wifiSawTethering = false
            var wifiAvailable = false
            try {
                var wifiStats: NetworkStats? = null
                try {
                    wifiStats = nsm.querySummary(
                        ConnectivityManager.TYPE_WIFI,
                        null,
                        clampedStart,
                        endMs
                    )
                    val bucket = NetworkStats.Bucket()
                    while (wifiStats.hasNextBucket()) {
                        wifiStats.getNextBucket(bucket)
                        if (bucket.uid == NetworkStats.Bucket.UID_ALL) continue
                        val (rx, tx) = clipBucketBytes(
                            bucketStart = bucket.startTimeStamp,
                            bucketEnd = bucket.endTimeStamp,
                            rxBytes = bucket.rxBytes,
                            txBytes = bucket.txBytes,
                            windowStart = clampedStart,
                            windowEnd = endMs,
                            nowMs = nowMs
                        )
                        if (rx == 0L && tx == 0L) continue
                        wifiRxTotal += rx
                        wifiTxTotal += tx
                        if (bucket.uid == NetworkStats.Bucket.UID_TETHERING) {
                            wifiSawTethering = true
                        }
                        val arr = uidMap.getOrPut(bucket.uid) { LongArray(4) }
                        arr[0] += rx
                        arr[1] += tx
                    }
                    wifiAvailable = true
                } finally {
                    runCatching { wifiStats?.close() }
                }
            } catch (_: Exception) {
                wifiAvailable = false
            }

            // Explicit UID_TETHERING fallback for OEMs that omit negative UIDs from querySummary()
            var wifiFallbackTetherRx = 0L
            var wifiFallbackTetherTx = 0L
            if (!wifiSawTethering) {
                try {
                    var tetherStats: NetworkStats? = null
                    try {
                        tetherStats = nsm.queryDetailsForUid(
                            ConnectivityManager.TYPE_WIFI,
                            null,
                            clampedStart,
                            endMs,
                            NetworkStats.Bucket.UID_TETHERING
                        )
                        val bucket = NetworkStats.Bucket()
                        var tRx = 0L
                        var tTx = 0L
                        while (tetherStats.hasNextBucket()) {
                            tetherStats.getNextBucket(bucket)
                            val (cRx, cTx) = clipBucketBytes(
                                bucketStart = bucket.startTimeStamp,
                                bucketEnd = bucket.endTimeStamp,
                                rxBytes = bucket.rxBytes,
                                txBytes = bucket.txBytes,
                                windowStart = clampedStart,
                                windowEnd = endMs,
                                nowMs = nowMs
                            )
                            tRx += cRx
                            tTx += cTx
                        }
                        if (tRx > 0L || tTx > 0L) {
                            val arr = uidMap.getOrPut(NetworkStats.Bucket.UID_TETHERING) { LongArray(4) }
                            arr[0] += tRx
                            arr[1] += tTx
                            wifiFallbackTetherRx = tRx
                            wifiFallbackTetherTx = tTx
                            wifiAvailable = true
                        }
                    } finally {
                        runCatching { tetherStats?.close() }
                    }
                } catch (_: Exception) {
                }
            }

            var mobRxTotal = 0L
            var mobTxTotal = 0L
            var mobSawTethering = false
            var mobAvailable = false
            try {
                var mobStats: NetworkStats? = null
                try {
                    mobStats = nsm.querySummary(
                        ConnectivityManager.TYPE_MOBILE,
                        null,
                        clampedStart,
                        endMs
                    )
                    val bucket = NetworkStats.Bucket()
                    while (mobStats.hasNextBucket()) {
                        mobStats.getNextBucket(bucket)
                        if (bucket.uid == NetworkStats.Bucket.UID_ALL) continue
                        val (rx, tx) = clipBucketBytes(
                            bucketStart = bucket.startTimeStamp,
                            bucketEnd = bucket.endTimeStamp,
                            rxBytes = bucket.rxBytes,
                            txBytes = bucket.txBytes,
                            windowStart = clampedStart,
                            windowEnd = endMs,
                            nowMs = nowMs
                        )
                        if (rx == 0L && tx == 0L) continue
                        mobRxTotal += rx
                        mobTxTotal += tx
                        if (bucket.uid == NetworkStats.Bucket.UID_TETHERING) {
                            mobSawTethering = true
                        }
                        val arr = uidMap.getOrPut(bucket.uid) { LongArray(4) }
                        arr[2] += rx
                        arr[3] += tx
                    }
                    mobAvailable = true
                } finally {
                    runCatching { mobStats?.close() }
                }
            } catch (_: Exception) {
                mobAvailable = false
            }

            // Explicit UID_TETHERING fallback for OEMs that omit hotspot/tethering from querySummary()
            var mobFallbackTetherRx = 0L
            var mobFallbackTetherTx = 0L
            if (!mobSawTethering) {
                try {
                    var tetherStats: NetworkStats? = null
                    try {
                        tetherStats = nsm.queryDetailsForUid(
                            ConnectivityManager.TYPE_MOBILE,
                            null,
                            clampedStart,
                            endMs,
                            NetworkStats.Bucket.UID_TETHERING
                        )
                        val bucket = NetworkStats.Bucket()
                        var tRx = 0L
                        var tTx = 0L
                        while (tetherStats.hasNextBucket()) {
                            tetherStats.getNextBucket(bucket)
                            val (cRx, cTx) = clipBucketBytes(
                                bucketStart = bucket.startTimeStamp,
                                bucketEnd = bucket.endTimeStamp,
                                rxBytes = bucket.rxBytes,
                                txBytes = bucket.txBytes,
                                windowStart = clampedStart,
                                windowEnd = endMs,
                                nowMs = nowMs
                            )
                            tRx += cRx
                            tTx += cTx
                        }
                        if (tRx > 0L || tTx > 0L) {
                            val arr = uidMap.getOrPut(NetworkStats.Bucket.UID_TETHERING) { LongArray(4) }
                            arr[2] += tRx
                            arr[3] += tTx
                            mobFallbackTetherRx = tRx
                            mobFallbackTetherTx = tTx
                            mobAvailable = true
                        }
                    } finally {
                        runCatching { tetherStats?.close() }
                    }
                } catch (_: Exception) {
                }
            }

            // Whole-device hourly snapshot. It remains separate from per-UID attribution and is
            // authoritative for the device row whenever the API returns a bucket (including zero).
            var devWifiRx: Long? = null
            var devWifiTx: Long? = null
            try {
                val devWifi = nsm.querySummaryForDevice(ConnectivityManager.TYPE_WIFI, null, clampedStart, endMs)
                if (devWifi != null) {
                    val (cRx, cTx) = clipBucketBytes(
                        bucketStart = devWifi.startTimeStamp,
                        bucketEnd = devWifi.endTimeStamp,
                        rxBytes = devWifi.rxBytes,
                        txBytes = devWifi.txBytes,
                        windowStart = clampedStart,
                        windowEnd = endMs,
                        nowMs = nowMs
                    )
                    devWifiRx = cRx
                    devWifiTx = cTx
                    wifiAvailable = true
                }
            } catch (_: Exception) {
            }
            // Device summary wins exactly when available. UID totals are attribution fallback only;
            // max(uid, device) would let a duplicated/inflated UID breakdown inflate device totals.
            wifiRxTotal = selectDeviceOrUidTotal(devWifiRx, wifiRxTotal, wifiFallbackTetherRx)
            wifiTxTotal = selectDeviceOrUidTotal(devWifiTx, wifiTxTotal, wifiFallbackTetherTx)

            var devMobRx: Long? = null
            var devMobTx: Long? = null
            try {
                val devMob = nsm.querySummaryForDevice(ConnectivityManager.TYPE_MOBILE, null, clampedStart, endMs)
                if (devMob != null) {
                    val (cRx, cTx) = clipBucketBytes(
                        bucketStart = devMob.startTimeStamp,
                        bucketEnd = devMob.endTimeStamp,
                        rxBytes = devMob.rxBytes,
                        txBytes = devMob.txBytes,
                        windowStart = clampedStart,
                        windowEnd = endMs,
                        nowMs = nowMs
                    )
                    devMobRx = cRx
                    devMobTx = cTx
                    mobAvailable = true
                }
            } catch (_: Exception) {
            }
            mobRxTotal = selectDeviceOrUidTotal(devMobRx, mobRxTotal, mobFallbackTetherRx)
            mobTxTotal = selectDeviceOrUidTotal(devMobTx, mobTxTotal, mobFallbackTetherTx)

            val tetherArr = uidMap[NetworkStats.Bucket.UID_TETHERING]
            val perUid = uidMap.mapValues { (uid, arr) ->
                UidNetworkTotals(
                    uid = uid,
                    wifiRxBytes = arr[0],
                    wifiTxBytes = arr[1],
                    mobileRxBytes = arr[2],
                    mobileTxBytes = arr[3]
                )
            }

            DeviceNetworkWindowTotals(
                wifiRxBytes = if (wifiAvailable) wifiRxTotal else null,
                wifiTxBytes = if (wifiAvailable) wifiTxTotal else null,
                mobileRxBytes = if (mobAvailable) mobRxTotal else null,
                mobileTxBytes = if (mobAvailable) mobTxTotal else null,
                perUid = perUid,
                statsAvailable = wifiAvailable || mobAvailable,
                tetheringWifiRxBytes = tetherArr?.get(0) ?: 0L,
                tetheringWifiTxBytes = tetherArr?.get(1) ?: 0L,
                tetheringMobileRxBytes = tetherArr?.get(2) ?: 0L,
                tetheringMobileTxBytes = tetherArr?.get(3) ?: 0L,
                wifiDeviceSummaryAvailable = devWifiRx != null && devWifiTx != null,
                mobileDeviceSummaryAvailable = devMobRx != null && devMobTx != null
            )
        } catch (_: Exception) {
            DeviceNetworkWindowTotals(null, null, null, null, emptyMap(), false)
        }
    }

    /**
     * Reads UID-deduplicated app-wise Mobile & Wi-Fi Download/Upload totals for any exact epoch range.
     * Shared UIDs with multiple packages are grouped by UID so bytes are NEVER double-counted.
     */
    suspend fun readDetailedAppNetworkUsageInWindow(
        startMs: Long,
        endMs: Long,
        installEpochMs: Long
    ): Pair<Boolean, List<RawUidNetworkUsage>> = withContext(Dispatchers.IO) {
        val window = readNetworkTotalsInWindow(startMs, endMs, installEpochMs)
        if (!window.statsAvailable) {
            return@withContext false to emptyList()
        }
        val list = window.perUid.values
            .filter { it.totalBytes > 0L }
            .map { uidTotals ->
                val uid = uidTotals.uid
                val packages = getPackageNamesForUid(uid)
                val primaryPkg = resolveUidPackageKey(uid, packages) ?: "system.uid.$uid"
                val (appName, isSystem) = when {
                    packages.isNotEmpty() -> {
                        val id = resolveAppIdentity(primaryPkg)
                        val displayName = if (packages.size > 1) {
                            "${id.appName} (+${packages.size - 1})"
                        } else id.appName
                        displayName to id.isSystemApp
                    }
                    else -> resolveVirtualUidDisplay(uid) ?: ("System Service (UID $uid)" to true)
                }
                RawUidNetworkUsage(
                    uid = uid,
                    primaryPackageName = primaryPkg,
                    sharedPackages = packages,
                    appName = appName,
                    isSystemApp = isSystem,
                    wifiRxBytes = uidTotals.wifiRxBytes,
                    wifiTxBytes = uidTotals.wifiTxBytes,
                    mobileRxBytes = uidTotals.mobileRxBytes,
                    mobileTxBytes = uidTotals.mobileTxBytes
                )
            }
        true to list
    }

    enum class BucketGranularity(val label: String) {
        HOURLY("Hourly"),
        DAILY("Daily"),
        WEEKLY("Weekly"),
        MONTHLY("Monthly")
    }

    /**
     * Queries OS-level time-bucketed NetworkStatsManager.queryDetailsForUid across Mobile & Wi-Fi
     * without fabricating sub-bucket granularity when OS buckets are coarser.
     */
    @Suppress("DEPRECATION")
    suspend fun readAppNetworkBucketsForUid(
        uid: Int,
        startMs: Long,
        endMs: Long,
        installEpochMs: Long,
        granularity: BucketGranularity
    ): List<AppNetworkBucketPoint> = withContext(Dispatchers.IO) {
        val clampedStart = maxOf(startMs, installEpochMs)
        if (!PermissionChecker.hasUsageAccess(context) || endMs <= clampedStart) {
            return@withContext emptyList()
        }
        try {
            val nsm = context.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
            val grouped = linkedMapOf<String, LongArray>() // key -> [startMs, endMs, wRx, wTx, mRx, mTx]
            val labels = mutableMapOf<String, String>()

            fun keyFor(ts: Long): Triple<String, String, Pair<Long, Long>> {
                val cal = Calendar.getInstance().apply { timeInMillis = ts }
                return when (granularity) {
                    BucketGranularity.HOURLY -> {
                        val bStart = TimeAndFormatUtils.startOfLocalHour(ts)
                        val key = bStart.toString()
                        val lbl = String.format(Locale.US, "%02d:00", cal.get(Calendar.HOUR_OF_DAY))
                        Triple(key, lbl, bStart to (bStart + 3_600_000L))
                    }
                    BucketGranularity.DAILY -> {
                        val date = TimeAndFormatUtils.formatLocalDate(ts)
                        val bStart = TimeAndFormatUtils.startOfLocalDay(ts)
                        val lbl = date.substring(5) // MM-dd
                        Triple(date, lbl, bStart to (bStart + 86_400_000L))
                    }
                    BucketGranularity.WEEKLY -> {
                        val weekYear = cal.get(Calendar.YEAR)
                        val weekOfYear = cal.get(Calendar.WEEK_OF_YEAR)
                        cal.set(Calendar.DAY_OF_WEEK, cal.firstDayOfWeek)
                        val wStart = TimeAndFormatUtils.startOfLocalDay(cal.timeInMillis)
                        val key = "$weekYear-W$weekOfYear"
                        val lbl = "W$weekOfYear (${TimeAndFormatUtils.formatLocalDate(wStart).substring(5)})"
                        Triple(key, lbl, wStart to (wStart + 7 * 86_400_000L))
                    }
                    BucketGranularity.MONTHLY -> {
                        val yr = cal.get(Calendar.YEAR)
                        val mo = cal.get(Calendar.MONTH) + 1
                        cal.set(Calendar.DAY_OF_MONTH, 1)
                        val mStart = TimeAndFormatUtils.startOfLocalDay(cal.timeInMillis)
                        val key = String.format(Locale.US, "%04d-%02d", yr, mo)
                        val lbl = "${TimeAndFormatUtils.monthName(mo).take(3)} $yr"
                        Triple(key, lbl, mStart to (mStart + 30 * 86_400_000L))
                    }
                }
            }

            fun ingest(networkType: Int, isWifi: Boolean) {
                try {
                    var stats: NetworkStats? = null
                    try {
                        stats = nsm.queryDetailsForUid(networkType, null, clampedStart, endMs, uid)
                        val bucket = NetworkStats.Bucket()
                        while (stats?.hasNextBucket() == true) {
                            stats.getNextBucket(bucket)
                            if (bucket.rxBytes == 0L && bucket.txBytes == 0L) continue
                            val repTs = bucket.startTimeStamp.coerceIn(clampedStart, endMs)
                            val (key, lbl, span) = keyFor(repTs)
                            labels[key] = lbl
                            val arr = grouped.getOrPut(key) {
                                longArrayOf(span.first, span.second, 0L, 0L, 0L, 0L)
                            }
                            if (isWifi) {
                                arr[2] += bucket.rxBytes
                                arr[3] += bucket.txBytes
                            } else {
                                arr[4] += bucket.rxBytes
                                arr[5] += bucket.txBytes
                            }
                        }
                    } finally {
                        runCatching { stats?.close() }
                    }
                } catch (_: Exception) {
                }
            }

            ingest(ConnectivityManager.TYPE_WIFI, isWifi = true)
            ingest(ConnectivityManager.TYPE_MOBILE, isWifi = false)

            grouped.entries
                .sortedBy { it.value[0] }
                .map { (key, arr) ->
                    AppNetworkBucketPoint(
                        startMs = arr[0],
                        endMs = arr[1],
                        label = labels[key] ?: key,
                        wifiRxBytes = arr[2],
                        wifiTxBytes = arr[3],
                        mobileRxBytes = arr[4],
                        mobileTxBytes = arr[5]
                    )
                }
        } catch (_: Exception) {
            emptyList()
        }
    }

    data class NetworkHourSlice(
        val hourStartEpoch: Long,
        val rxBytes: Long,
        val txBytes: Long
    )

    /**
     * Recovers genuine OS-reported per-hour Wi-Fi & Mobile network totals across ALL UIDs
     * using Android NetworkStatsManager.queryDetails() (single pass per transport), with a
     * per-hour querySummary() fallback if an OEM restricts or returns empty queryDetails().
     *
     * Multi-hour OEM buckets are split proportionally across local clock hours without losing bytes.
     * Requires PACKAGE_USAGE_STATS (Usage Access). Never estimates or fabricates missing data.
     */
    @Suppress("DEPRECATION")
    suspend fun readHistoricalHourlyNetworkBuckets(
        startMs: Long,
        endMs: Long,
        targetHours: Set<Long> = emptySet()
    ): Map<Long, OsNetworkHourSnapshot> = withContext(Dispatchers.IO) {
        if (!PermissionChecker.hasUsageAccess(context) || endMs <= startMs) {
            return@withContext emptyMap()
        }
        try {
            val nsm = context.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
            // hourStart -> [UID wifiRx, UID wifiTx, UID mobileRx, UID mobileTx,
            //               UID wifiSeen, UID mobileSeen, device wifiRx, device wifiTx,
            //               device mobileRx, device mobileTx, device wifiAvailable, device mobileAvailable]
            // Device totals and UID attribution are intentionally kept separate: they are not additive sources.
            val devByHour = mutableMapOf<Long, LongArray>()
            val wifiUidCoverage = mutableSetOf<Long>()
            val mobileUidCoverage = mutableSetOf<Long>()
            // hourStart -> (uid -> [wifiRx, wifiTx, mobRx, mobTx, wifiSeen(0/1), mobSeen(0/1)])
            val uidByHour = mutableMapOf<Long, MutableMap<Int, LongArray>>()
            val uidPackagesCache = mutableMapOf<Int, List<String>>()

            fun record(hourStart: Long, uid: Int, isWifi: Boolean, rx: Long, tx: Long) {
                val safeRx = rx.coerceAtLeast(0L)
                val safeTx = tx.coerceAtLeast(0L)
                val d = devByHour.getOrPut(hourStart) { LongArray(12) }
                val uMap = uidByHour.getOrPut(hourStart) { mutableMapOf() }
                val u = uMap.getOrPut(uid) { LongArray(6) }
                if (isWifi) {
                    d[0] += safeRx; d[1] += safeTx; d[4] = 1L
                    u[0] += safeRx; u[1] += safeTx; u[4] = 1L
                } else {
                    d[2] += safeRx; d[3] += safeTx; d[5] = 1L
                    u[2] += safeRx; u[3] += safeTx; u[5] = 1L
                }
            }

            val nowMs = System.currentTimeMillis()
            val windowHourSet = TimeAndFormatUtils.splitAcrossLocalHours(startMs, endMs)
                .map { it.hourStartEpoch }
                .toSet()
            val candidateHours = (if (targetHours.isNotEmpty()) targetHours else windowHourSet)
                .intersect(windowHourSet)
            if (candidateHours.isEmpty()) return@withContext emptyMap()
            candidateHours.forEach { devByHour[it] = LongArray(12) }

            fun ingestTransport(networkType: Int, isWifi: Boolean) {
                var detailsOk = false
                var sawAnyBucketForTransport = false
                var sawTethering = false
                try {
                    var stats: NetworkStats? = null
                    try {
                        stats = nsm.queryDetails(networkType, null, startMs, endMs)
                        val bucket = NetworkStats.Bucket()
                        while (stats?.hasNextBucket() == true) {
                            stats.getNextBucket(bucket)
                            if (bucket.uid == NetworkStats.Bucket.UID_ALL) continue
                            val rx = bucket.rxBytes
                            val tx = bucket.txBytes
                            if (rx <= 0L && tx <= 0L) continue
                            sawAnyBucketForTransport = true
                            if (bucket.uid == NetworkStats.Bucket.UID_TETHERING) {
                                sawTethering = true
                            }
                            // Split over UNCLAMPED OS bucket span first (capping only open future edge at nowMs)
                            // so midnight-overlapping 2-hour buckets don't dump yesterday's bytes into today.
                            val rawStart = if (bucket.startTimeStamp > 0L) bucket.startTimeStamp else startMs
                            val rawEnd = if (bucket.endTimeStamp > rawStart) {
                                minOf(bucket.endTimeStamp, maxOf(rawStart + 1L, nowMs))
                            } else {
                                maxOf(rawStart + 1L, minOf(endMs, nowMs))
                            }
                            val slices = splitNetworkBucketAcrossHours(rawStart, rawEnd, rx, tx)
                            for (slice in slices) {
                                val h = slice.hourStartEpoch
                                if (targetHours.isNotEmpty()) {
                                    if (h !in targetHours) continue
                                } else if (h !in windowHourSet) {
                                    continue
                                }
                                record(h, bucket.uid, isWifi, slice.rxBytes, slice.txBytes)
                            }
                        }
                        detailsOk = true
                    } finally {
                        runCatching { stats?.close() }
                    }
                } catch (_: Exception) {
                    detailsOk = false
                }

                val uidCoverage = if (isWifi) wifiUidCoverage else mobileUidCoverage
                if (detailsOk && sawAnyBucketForTransport) {
                    // A successful non-empty queryDetails() covers the requested whole interval,
                    // including hours with zero traffic. This permits stale UID rows to be cleared safely.
                    uidCoverage.addAll(candidateHours)
                }

                val fallbackHours = candidateHours

                // Fallback for OEMs that restrict queryDetails() OR return an empty result.
                if ((!detailsOk || !sawAnyBucketForTransport) && fallbackHours.isNotEmpty()) {
                    for (hourStart in fallbackHours) {
                        val hourEnd = hourStart + ScreenTimeReconciler.hourLengthMs(hourStart)
                        try {
                            var stats: NetworkStats? = null
                            try {
                                stats = nsm.querySummary(networkType, null, hourStart, hourEnd)
                                if (stats != null) uidCoverage.add(hourStart)
                                val bucket = NetworkStats.Bucket()
                                while (stats?.hasNextBucket() == true) {
                                    stats.getNextBucket(bucket)
                                    if (bucket.uid == NetworkStats.Bucket.UID_ALL) continue
                                    val (rx, tx) = clipBucketBytes(
                                        bucketStart = bucket.startTimeStamp,
                                        bucketEnd = bucket.endTimeStamp,
                                        rxBytes = bucket.rxBytes,
                                        txBytes = bucket.txBytes,
                                        windowStart = hourStart,
                                        windowEnd = hourEnd,
                                        nowMs = nowMs
                                    )
                                    if (rx <= 0L && tx <= 0L) continue
                                    if (bucket.uid == NetworkStats.Bucket.UID_TETHERING) {
                                        sawTethering = true
                                    }
                                    record(hourStart, bucket.uid, isWifi, rx, tx)
                                }
                            } finally {
                                runCatching { stats?.close() }
                            }
                        } catch (_: Exception) {
                        }
                    }
                }

                // Explicit UID_TETHERING fallback if omitted from queryDetails()/querySummary()
                if (!sawTethering) {
                    try {
                        var tetherStats: NetworkStats? = null
                        try {
                            tetherStats = nsm.queryDetailsForUid(
                                networkType,
                                null,
                                startMs,
                                endMs,
                                NetworkStats.Bucket.UID_TETHERING
                            )
                            val bucket = NetworkStats.Bucket()
                            while (tetherStats.hasNextBucket()) {
                                tetherStats.getNextBucket(bucket)
                                val rx = bucket.rxBytes
                                val tx = bucket.txBytes
                                if (rx <= 0L && tx <= 0L) continue
                                val rawStart = if (bucket.startTimeStamp > 0L) bucket.startTimeStamp else startMs
                                val rawEnd = if (bucket.endTimeStamp > rawStart) {
                                    minOf(bucket.endTimeStamp, maxOf(rawStart + 1L, nowMs))
                                } else {
                                    maxOf(rawStart + 1L, minOf(endMs, nowMs))
                                }
                                val slices = splitNetworkBucketAcrossHours(rawStart, rawEnd, rx, tx)
                                for (slice in slices) {
                                    val h = slice.hourStartEpoch
                                    if (targetHours.isNotEmpty()) {
                                        if (h !in targetHours) continue
                                    } else if (h !in windowHourSet) {
                                        continue
                                    }
                                    record(h, NetworkStats.Bucket.UID_TETHERING, isWifi, slice.rxBytes, slice.txBytes)
                                }
                            }
                        } finally {
                            runCatching { tetherStats?.close() }
                        }
                    } catch (_: Exception) {
                    }
                }

                // Query a direct whole-device snapshot per hour. When present it is authoritative;
                // UID sums remain a separate attribution fallback and never raise this total.
                val checkHours = candidateHours
                for (hourStart in checkHours) {
                    val hourEnd = hourStart + ScreenTimeReconciler.hourLengthMs(hourStart)
                    val devBucket = runCatching {
                        nsm.querySummaryForDevice(networkType, null, hourStart, hourEnd)
                    }.getOrNull() ?: continue
                    val (devRx, devTx) = clipBucketBytes(
                        bucketStart = devBucket.startTimeStamp,
                        bucketEnd = devBucket.endTimeStamp,
                        rxBytes = devBucket.rxBytes,
                        txBytes = devBucket.txBytes,
                        windowStart = hourStart,
                        windowEnd = hourEnd,
                        nowMs = nowMs
                    )
                    val d = devByHour.getOrPut(hourStart) { LongArray(12) }
                    if (isWifi) {
                        d[6] = devRx.coerceAtLeast(0L)
                        d[7] = devTx.coerceAtLeast(0L)
                        d[10] = 1L
                    } else {
                        d[8] = devRx.coerceAtLeast(0L)
                        d[9] = devTx.coerceAtLeast(0L)
                        d[11] = 1L
                    }
                }
            }

            ingestTransport(ConnectivityManager.TYPE_WIFI, isWifi = true)
            ingestTransport(ConnectivityManager.TYPE_MOBILE, isWifi = false)

            devByHour.mapValues { (hourStart, d) ->
                val rawUids = uidByHour[hourStart].orEmpty()
                val byUid = mutableMapOf<Int, OsNetworkHourBytes>()
                val byPkg = mutableMapOf<String, OsNetworkHourBytes>()
                for ((uid, u) in rawUids) {
                    val bytes = OsNetworkHourBytes(
                        wifiRxBytes = if (u[4] > 0L) u[0] else null,
                        wifiTxBytes = if (u[4] > 0L) u[1] else null,
                        mobileRxBytes = if (u[5] > 0L) u[2] else null,
                        mobileTxBytes = if (u[5] > 0L) u[3] else null
                    )
                    byUid[uid] = bytes
                    val pkgs = uidPackagesCache.getOrPut(uid) { getPackageNamesForUid(uid) }
                    // Assign shared-UID bytes ONLY to the primary package key to prevent multiplying bytes
                    // when callers sum across byPackage entries; byUid still retains full UID precision.
                    val primaryKey = resolveUidPackageKey(uid, pkgs)
                    if (primaryKey != null) {
                        byPkg[primaryKey] = bytes
                    }
                }
                val wifiUidCovered = hourStart in wifiUidCoverage
                val mobileUidCovered = hourStart in mobileUidCoverage
                OsNetworkHourSnapshot(
                    // Prefer a direct whole-device bucket whenever available. UID totals are only a fallback.
                    deviceWifiRxBytes = when {
                        d[10] > 0L -> d[6]
                        wifiUidCovered -> d[0]
                        else -> null
                    },
                    deviceWifiTxBytes = when {
                        d[10] > 0L -> d[7]
                        wifiUidCovered -> d[1]
                        else -> null
                    },
                    deviceMobileRxBytes = when {
                        d[11] > 0L -> d[8]
                        mobileUidCovered -> d[2]
                        else -> null
                    },
                    deviceMobileTxBytes = when {
                        d[11] > 0L -> d[9]
                        mobileUidCovered -> d[3]
                        else -> null
                    },
                    byUid = byUid,
                    byPackage = byPkg,
                    wifiUidStatsAvailable = wifiUidCovered,
                    mobileUidStatsAvailable = mobileUidCovered
                )
            }
        } catch (_: Exception) {
            emptyMap()
        }
    }

    /**
     * Reads a full UsageEvents snapshot for [sinceMs, untilMs] (without clamping to installEpochMs
     * so optional pre-install recovery works when enabled). Converts raw events through the pure
     * [UsageEventTimelineParser] with explicit API guards for shutdown/startup/screen events.
     */
    suspend fun readUsageRecoverySnapshot(
        sinceMs: Long,
        untilMs: Long,
        confirmedOpenPackageAtEnd: String? = null,
        isScreenOnAtEnd: Boolean? = null
    ): ParsedUsageTimeline = withContext(Dispatchers.IO) {
        if (!PermissionChecker.hasUsageAccess(context) || untilMs <= sinceMs) {
            return@withContext ParsedUsageTimeline(
                earliestEventMs = null,
                appIntervals = emptyList(),
                deviceScreenOnIntervals = emptyList(),
                deviceScreenOffIntervals = emptyList(),
                sawDeviceScreenEvents = false,
                sawAnyLifecycleEvent = false
            )
        }
        try {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val events = usm.queryEvents(sinceMs, untilMs)
            val event = UsageEvents.Event()
            val records = ArrayList<RawUsageEventRecord>(256)
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val t = event.eventType
                if (t == UsageEventTimelineParser.EVENT_MOVE_TO_FOREGROUND ||
                    t == UsageEventTimelineParser.EVENT_MOVE_TO_BACKGROUND ||
                    t == UsageEventTimelineParser.EVENT_ACTIVITY_STOPPED ||
                    t == UsageEventTimelineParser.EVENT_SCREEN_INTERACTIVE ||
                    t == UsageEventTimelineParser.EVENT_SCREEN_NON_INTERACTIVE ||
                    t == UsageEventTimelineParser.EVENT_KEYGUARD_SHOWN ||
                    t == UsageEventTimelineParser.EVENT_DEVICE_SHUTDOWN ||
                    t == UsageEventTimelineParser.EVENT_DEVICE_STARTUP
                ) {
                    records.add(
                        RawUsageEventRecord(
                            timestampMs = event.timeStamp,
                            eventType = t,
                            packageName = event.packageName.orEmpty(),
                            className = event.className
                        )
                    )
                }
            }
            UsageEventTimelineParser.parse(
                events = records,
                windowStartMs = sinceMs,
                windowEndMs = untilMs,
                sdkInt = Build.VERSION.SDK_INT,
                minDurationMs = 500L,
                confirmedOpenPackageAtEnd = confirmedOpenPackageAtEnd,
                isScreenOnAtEnd = isScreenOnAtEnd,
                shouldIgnoreAppEvent = { pkg, cls ->
                    pkg.isBlank() ||
                        InputMethodFilter.isKeyboardPackage(context, pkg) ||
                        InputMethodFilter.isIgnoredSystemUiPackage(pkg) ||
                        InputMethodFilter.isTransientOverlayClassName(cls)
                },
                isLauncherPackage = { pkg ->
                    InputMethodFilter.isLauncherPackage(context, pkg)
                }
            )
        } catch (_: Exception) {
            ParsedUsageTimeline(
                earliestEventMs = null,
                appIntervals = emptyList(),
                deviceScreenOnIntervals = emptyList(),
                deviceScreenOffIntervals = emptyList(),
                sawDeviceScreenEvents = false,
                sawAnyLifecycleEvent = false
            )
        }
    }

    /**
     * Reconciles foreground intervals from Android UsageEvents API strictly after [installEpochMs].
     * Enforces single-application foreground attribution without overlaps, with API-guarded
     * shutdown/startup/screen-off boundaries and optional confirmed open-at-end emission.
     */
    suspend fun readUsageEventsSince(
        sinceMs: Long,
        untilMs: Long,
        installEpochMs: Long,
        confirmedOpenPackageAtEnd: String? = null,
        isScreenOnAtEnd: Boolean? = null
    ): List<ReconciledForegroundInterval> = withContext(Dispatchers.IO) {
        val clampedStart = maxOf(sinceMs, installEpochMs)
        if (!PermissionChecker.hasUsageAccess(context) || untilMs <= clampedStart) {
            return@withContext emptyList()
        }
        val openPkg = confirmedOpenPackageAtEnd ?: if (isScreenOnAtEnd == true) {
            queryCurrentForegroundPackage(untilMs)
        } else null
        readUsageRecoverySnapshot(
            sinceMs = clampedStart,
            untilMs = untilMs,
            confirmedOpenPackageAtEnd = openPkg,
            isScreenOnAtEnd = isScreenOnAtEnd
        ).appIntervals
    }

    /**
     * Resolves the genuine currently-resumed foreground Activity package using Android's
     * UsageStatsManager.queryEvents() ground truth. Tracks a multi-resume Activity stack
     * for split-screen/floating modes while ignoring SystemUI overlays and soft keyboards.
     */
    fun queryCurrentForegroundPackage(nowMs: Long = System.currentTimeMillis()): String? {
        if (!PermissionChecker.hasUsageAccess(context)) return null
        return try {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return null
            // Fast 15-minute lookback first; widen to 3 hours if user has stayed inside one app longer
            val windows = longArrayOf(15 * 60_000L, 3 * 60 * 60_000L)
            for (lookback in windows) {
                val start = (nowMs - lookback).coerceAtLeast(0L)
                val events = usm.queryEvents(start, nowMs)
                val ev = UsageEvents.Event()
                val resumedStack = ArrayList<Pair<String, String?>>()
                var sawAnyLifecycleEvent = false

                while (events.hasNextEvent()) {
                    events.getNextEvent(ev)
                    val pkg = ev.packageName
                    val cls = ev.className
                    if (InputMethodFilter.isKeyboardPackage(context, pkg) ||
                        InputMethodFilter.isIgnoredSystemUiPackage(pkg) ||
                        InputMethodFilter.isTransientOverlayClassName(cls)
                    ) {
                        continue
                    }

                    @Suppress("DEPRECATION")
                    when (ev.eventType) {
                        UsageEventTimelineParser.EVENT_MOVE_TO_FOREGROUND -> {
                            resumedStack.removeAll { it.first == pkg && it.second == cls }
                            resumedStack.add(pkg to cls)
                            sawAnyLifecycleEvent = true
                        }
                        UsageEventTimelineParser.EVENT_MOVE_TO_BACKGROUND,
                        UsageEventTimelineParser.EVENT_ACTIVITY_STOPPED -> {
                            resumedStack.removeAll {
                                it.first == pkg && (cls == null || it.second == null || it.second == cls)
                            }
                            sawAnyLifecycleEvent = true
                        }
                        UsageEventTimelineParser.EVENT_SCREEN_NON_INTERACTIVE,
                        UsageEventTimelineParser.EVENT_KEYGUARD_SHOWN -> {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                                resumedStack.clear()
                                sawAnyLifecycleEvent = true
                            }
                        }
                        UsageEventTimelineParser.EVENT_DEVICE_SHUTDOWN -> {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                resumedStack.clear()
                                sawAnyLifecycleEvent = true
                            }
                        }
                        UsageEventTimelineParser.EVENT_DEVICE_STARTUP -> {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                                resumedStack.clear()
                                sawAnyLifecycleEvent = true
                            }
                        }
                    }
                }
                if (resumedStack.isNotEmpty()) {
                    // Prefer the most recently resumed non-Launcher app when multi-resume leaves Launcher in stack
                    val topNonLauncher = resumedStack.lastOrNull {
                        !InputMethodFilter.isLauncherPackage(context, it.first)
                    }
                    return topNonLauncher?.first ?: resumedStack.last().first
                }
                if (sawAnyLifecycleEvent) return null
            }
            null
        } catch (_: Exception) {
            null
        }
    }
}
