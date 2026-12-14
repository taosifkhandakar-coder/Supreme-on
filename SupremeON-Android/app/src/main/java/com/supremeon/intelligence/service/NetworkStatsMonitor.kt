package com.supremeon.intelligence.service

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.ConnectivityManager

data class NetworkTotals(
    val wifiRxBytes: Long,
    val wifiTxBytes: Long,
    val mobileRxBytes: Long,
    val mobileTxBytes: Long
)

object NetworkStatsMonitor {
    @Suppress("DEPRECATION")
    fun queryTotalsSince(context: Context, startTs: Long, endTs: Long): NetworkTotals {
        val nsm = context.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
        var wifiRx = 0L
        var wifiTx = 0L
        var mobRx = 0L
        var mobTx = 0L

        runCatching {
            val stats = nsm.querySummary(ConnectivityManager.TYPE_WIFI, null, startTs, endTs)
            val bucket = NetworkStats.Bucket()
            while (stats.hasNextBucket()) {
                stats.getNextBucket(bucket)
                wifiRx += bucket.rxBytes
                wifiTx += bucket.txBytes
            }
            stats.close()
        }

        runCatching {
            val stats = nsm.querySummary(ConnectivityManager.TYPE_MOBILE, null, startTs, endTs)
            val bucket = NetworkStats.Bucket()
            while (stats.hasNextBucket()) {
                stats.getNextBucket(bucket)
                mobRx += bucket.rxBytes
                mobTx += bucket.txBytes
            }
            stats.close()
        }

        return NetworkTotals(wifiRx, wifiTx, mobRx, mobTx)
    }
}
