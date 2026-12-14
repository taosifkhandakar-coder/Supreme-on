package com.supremeon.intelligence.data.db

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class AppUsageRow(
    val packageName: String,
    val totalForegroundMs: Long,
    val sessionCount: Int,
    val attributedMah: Double
)

data class BatterySessionRow(
    val id: String,
    val type: String,
    val startTs: Long,
    val endTs: Long,
    val initialPct: Double,
    val finalPct: Double,
    val estimatedMah: Double?,
    val avgPowerW: Double,
    val estimatedCapacityMah: Double?
)

data class UsbEventRow(
    val id: String,
    val deviceName: String,
    val vendorId: String,
    val productId: String,
    val attachTs: Long,
    val detachTs: Long?
)

class SupremeOnDatabaseHelper(context: Context) :
    SQLiteOpenHelper(context, "supreme_on.db", null, 1) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE raw_foreground_sessions (
                id TEXT PRIMARY KEY,
                package_name TEXT NOT NULL,
                start_ts INTEGER NOT NULL,
                end_ts INTEGER NOT NULL,
                is_charging INTEGER NOT NULL DEFAULT 0,
                attributed_mah REAL,
                attributed_energy_j REAL,
                aggregated INTEGER NOT NULL DEFAULT 0
            )
        """)
        db.execSQL("CREATE INDEX idx_raw_fg_end_agg ON raw_foreground_sessions(end_ts, aggregated)")

        db.execSQL("""
            CREATE TABLE raw_screen_off_intervals (
                id TEXT PRIMARY KEY,
                start_ts INTEGER NOT NULL,
                end_ts INTEGER NOT NULL,
                remaining_before_mah REAL,
                remaining_after_mah REAL,
                discharge_mah REAL,
                had_charging_interruption INTEGER NOT NULL DEFAULT 0
            )
        """)

        db.execSQL("""
            CREATE TABLE hourly_app_aggregates (
                id TEXT PRIMARY KEY,
                package_name TEXT NOT NULL,
                hour_start_ts INTEGER NOT NULL,
                local_date TEXT NOT NULL,
                local_hour INTEGER NOT NULL,
                total_foreground_ms INTEGER NOT NULL,
                on_battery_foreground_ms INTEGER NOT NULL,
                charging_foreground_ms INTEGER NOT NULL,
                session_count INTEGER NOT NULL,
                attributed_mah REAL,
                attributed_energy_j REAL,
                wifi_rx_bytes INTEGER,
                wifi_tx_bytes INTEGER,
                mobile_rx_bytes INTEGER,
                mobile_tx_bytes INTEGER
            )
        """)
        db.execSQL("CREATE INDEX idx_hourly_date ON hourly_app_aggregates(local_date)")

        db.execSQL("""
            CREATE TABLE battery_sessions (
                id TEXT PRIMARY KEY,
                type TEXT NOT NULL,
                start_ts INTEGER NOT NULL,
                end_ts INTEGER NOT NULL,
                initial_pct REAL NOT NULL,
                final_pct REAL NOT NULL,
                initial_remaining_mah REAL,
                final_remaining_mah REAL,
                estimated_mah REAL,
                avg_power_w REAL NOT NULL,
                energy_j REAL NOT NULL,
                capacity_eligible INTEGER NOT NULL DEFAULT 0,
                estimated_capacity_mah REAL,
                compressed_profile_json TEXT NOT NULL
            )
        """)

        db.execSQL("""
            CREATE TABLE usb_connection_events (
                id TEXT PRIMARY KEY,
                device_key TEXT NOT NULL,
                device_name TEXT NOT NULL,
                vendor_id TEXT NOT NULL,
                product_id TEXT NOT NULL,
                category TEXT NOT NULL,
                attach_ts INTEGER NOT NULL,
                detach_ts INTEGER,
                detach_method TEXT NOT NULL
            )
        """)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Incremental schema migrations preserve user history
    }

    fun recordForegroundInterval(
        packageName: String,
        startTs: Long,
        endTs: Long,
        isCharging: Boolean,
        attributedMah: Double?,
        attributedEnergyJ: Double?
    ) {
        if (endTs <= startTs) return
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("id", "fg_${startTs}_${packageName}")
            put("package_name", packageName)
            put("start_ts", startTs)
            put("end_ts", endTs)
            put("is_charging", if (isCharging) 1 else 0)
            if (attributedMah != null) put("attributed_mah", attributedMah) else putNull("attributed_mah")
            if (attributedEnergyJ != null) put("attributed_energy_j", attributedEnergyJ) else putNull("attributed_energy_j")
            put("aggregated", 0)
        }
        db.insertWithOnConflict("raw_foreground_sessions", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun recordScreenOffInterval(
        startTs: Long,
        endTs: Long,
        beforeMah: Double?,
        afterMah: Double?,
        dischargeMah: Double?,
        hadChargingInterruption: Boolean
    ) {
        if (endTs <= startTs) return
        val cv = ContentValues().apply {
            put("id", "so_${startTs}")
            put("start_ts", startTs)
            put("end_ts", endTs)
            if (beforeMah != null) put("remaining_before_mah", beforeMah) else putNull("remaining_before_mah")
            if (afterMah != null) put("remaining_after_mah", afterMah) else putNull("remaining_after_mah")
            if (dischargeMah != null) put("discharge_mah", dischargeMah) else putNull("discharge_mah")
            put("had_charging_interruption", if (hadChargingInterruption) 1 else 0)
        }
        writableDatabase.insertWithOnConflict("raw_screen_off_intervals", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun upsertBatterySession(row: BatterySessionRow, initialMah: Double?, finalMah: Double?, energyJ: Double) {
        val cv = ContentValues().apply {
            put("id", row.id)
            put("type", row.type)
            put("start_ts", row.startTs)
            put("end_ts", row.endTs)
            put("initial_pct", row.initialPct)
            put("final_pct", row.finalPct)
            if (initialMah != null) put("initial_remaining_mah", initialMah) else putNull("initial_remaining_mah")
            if (finalMah != null) put("final_remaining_mah", finalMah) else putNull("final_remaining_mah")
            if (row.estimatedMah != null) put("estimated_mah", row.estimatedMah) else putNull("estimated_mah")
            put("avg_power_w", row.avgPowerW)
            put("energy_j", energyJ)
            put("capacity_eligible", if (row.estimatedCapacityMah != null) 1 else 0)
            if (row.estimatedCapacityMah != null) put("estimated_capacity_mah", row.estimatedCapacityMah) else putNull("estimated_capacity_mah")
            put("compressed_profile_json", "[]")
        }
        writableDatabase.insertWithOnConflict("battery_sessions", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun recordUsbAttach(deviceKey: String, name: String, vid: String, pid: String, attachTs: Long) {
        val cv = ContentValues().apply {
            put("id", "usb_${attachTs}_${vid}_${pid}")
            put("device_key", deviceKey)
            put("device_name", name)
            put("vendor_id", vid)
            put("product_id", pid)
            put("category", "USB Peripheral")
            put("attach_ts", attachTs)
            putNull("detach_ts")
            put("detach_method", "active")
        }
        writableDatabase.insertWithOnConflict("usb_connection_events", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun recordUsbDetach(deviceKey: String, detachTs: Long) {
        val cv = ContentValues().apply {
            put("detach_ts", detachTs)
            put("detach_method", "observed")
        }
        writableDatabase.update(
            "usb_connection_events",
            cv,
            "device_key = ? AND detach_ts IS NULL",
            arrayOf(deviceKey)
        )
    }

    fun getTodayScreenOnMs(installEpochTs: Long): Long {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val startOfDay = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(today)?.time ?: 0L
        val floor = maxOf(startOfDay, installEpochTs)
        var total = 0L
        readableDatabase.rawQuery(
            "SELECT SUM(end_ts - start_ts) FROM raw_foreground_sessions WHERE start_ts >= ?",
            arrayOf(floor.toString())
        ).use { c ->
            if (c.moveToFirst()) total += c.getLong(0)
        }
        readableDatabase.rawQuery(
            "SELECT SUM(total_foreground_ms) FROM hourly_app_aggregates WHERE local_date = ? AND hour_start_ts >= ?",
            arrayOf(today, floor.toString())
        ).use { c ->
            if (c.moveToFirst()) total += c.getLong(0)
        }
        return total
    }

    fun getTodayAppUsage(installEpochTs: Long): List<AppUsageRow> {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val startOfDay = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(today)?.time ?: 0L
        val floor = maxOf(startOfDay, installEpochTs)
        val result = mutableListOf<AppUsageRow>()
        readableDatabase.rawQuery(
            """
            SELECT package_name, SUM(end_ts - start_ts) AS dur, COUNT(*) AS cnt, COALESCE(SUM(attributed_mah), 0.0) AS mah
            FROM raw_foreground_sessions
            WHERE start_ts >= ?
            GROUP BY package_name
            ORDER BY dur DESC
            LIMIT 25
            """,
            arrayOf(floor.toString())
        ).use { c ->
            while (c.moveToNext()) {
                result.add(
                    AppUsageRow(
                        packageName = c.getString(0),
                        totalForegroundMs = c.getLong(1),
                        sessionCount = c.getInt(2),
                        attributedMah = c.getDouble(3)
                    )
                )
            }
        }
        return result
    }

    fun getRecentBatterySessions(installEpochTs: Long): List<BatterySessionRow> {
        val list = mutableListOf<BatterySessionRow>()
        readableDatabase.rawQuery(
            """
            SELECT id, type, start_ts, end_ts, initial_pct, final_pct, estimated_mah, avg_power_w, estimated_capacity_mah
            FROM battery_sessions
            WHERE start_ts >= ?
            ORDER BY start_ts DESC
            LIMIT 20
            """,
            arrayOf(installEpochTs.toString())
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    BatterySessionRow(
                        id = c.getString(0),
                        type = c.getString(1),
                        startTs = c.getLong(2),
                        endTs = c.getLong(3),
                        initialPct = c.getDouble(4),
                        finalPct = c.getDouble(5),
                        estimatedMah = if (c.isNull(6)) null else c.getDouble(6),
                        avgPowerW = c.getDouble(7),
                        estimatedCapacityMah = if (c.isNull(8)) null else c.getDouble(8)
                    )
                )
            }
        }
        return list
    }

    fun getRecentUsbEvents(installEpochTs: Long): List<UsbEventRow> {
        val list = mutableListOf<UsbEventRow>()
        readableDatabase.rawQuery(
            """
            SELECT id, device_name, vendor_id, product_id, attach_ts, detach_ts
            FROM usb_connection_events
            WHERE attach_ts >= ?
            ORDER BY attach_ts DESC
            LIMIT 20
            """,
            arrayOf(installEpochTs.toString())
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    UsbEventRow(
                        id = c.getString(0),
                        deviceName = c.getString(1),
                        vendorId = c.getString(2),
                        productId = c.getString(3),
                        attachTs = c.getLong(4),
                        detachTs = if (c.isNull(5)) null else c.getLong(5)
                    )
                )
            }
        }
        return list
    }

    fun pruneExpiredRawSessions(nowTs: Long): Int {
        val cutoff = nowTs - 24L * 60L * 60L * 1000L
        val db = writableDatabase
        db.beginTransaction()
        return try {
            val deleted = db.delete(
                "raw_foreground_sessions",
                "aggregated = 1 AND end_ts <= ?",
                arrayOf(cutoff.toString())
            )
            db.setTransactionSuccessful()
            deleted
        } finally {
            db.endTransaction()
        }
    }
}
