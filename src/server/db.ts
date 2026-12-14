import fs from 'node:fs';
import path from 'node:path';
import { DatabaseSync } from 'node:sqlite';
import {
  aggregateSessionsToHourly,
  RAW_RETENTION_MS,
  rollUpDailyAggregate,
  selectExpiredRawRecords,
} from '../core/aggregation';
import {
  computeCapacityHealthSummary,
  evaluateSessionCapacityEligibility,
  integrateBatterySamples,
  shouldContinueLogicalSession,
} from '../core/batteryPhysics';
import {
  clampQueryWindow,
  getLocalDayBounds,
  toLocalDateString,
} from '../core/timeBoundaries';
import type {
  AppIdentity,
  AppSettings,
  BatterySample,
  BatterySessionSummary,
  CompressedSessionPoint,
  DailyAggregate,
  HourlyAppAggregate,
  RawForegroundSession,
  ScreenOffInterval,
  UsbConnectionEvent,
  UsbDeviceRecord,
} from '../core/types';

export const DB_SCHEMA_VERSION = 1;
const DATA_DIR = path.resolve(process.cwd(), 'data');
export const DB_PATH = path.join(DATA_DIR, 'supremeon.db');

export function createDefaultSettings(installEpochTs: number): AppSettings {
  return {
    installEpochTs,
    designCapacityMah: 5000,
    samplingIntervalSec: 5,
    adaptiveLowPower: true,
    includeSystemApps: false,
    autoUiRefresh: true,
    uiRefreshIntervalSec: 5,
    theme: 'dark',
    monthlyDataAllowanceMb: 51200, // 50 GB
    billingCycleStartDay: 1,
    mobileDataWarningPct: 80,
    dailyDataAlertMb: 2048,
    notifications: {
      excessiveScreenTime: true,
      highAppUsage: true,
      highMobileData: true,
      monthlyDataThreshold: true,
      highBatteryTemp: true,
      unusualDischarge: true,
      monitoringInterruption: true,
      permissionRevocation: true,
    },
    monitoringEnabled: {
      appForeground: true,
      screenTime: true,
      battery: true,
      network: true,
      usb: true,
      floatingTimer: false,
      floatingInfoWindow: false,
      autoRecovery: true,
    },
    floatingTimerConfig: {
      mode: 'A',
      timeFormat: 'full',
      textColor: '#06B6D4',
      bgColor: '#070A0F',
      bgEnabled: true,
      opacity: 0.92,
      textSizePx: 14,
      fontWeight: 600,
      x: 24,
      y: 96,
    },
    floatingInfoConfig: {
      x: 24,
      y: 260,
      width: 210,
      height: 124,
      textSizePx: 12,
      textColor: '#E2E8F0',
      bgColor: '#0B111A',
      bgEnabled: true,
      opacity: 0.9,
      valueOnly: false,
      iconBased: true,
      autoCornerShift: false,
      cornerShiftIntervalSec: 30,
      nonTouchable: false,
      rows: ['battery_pct', 'current_ma', 'power_w', 'temp_c', 'fg_app'],
    },
    wizardCompleted: false,
  };
}

let dbInstance: DatabaseSync | null = null;

export function getDb(): DatabaseSync {
  if (dbInstance) return dbInstance;
  if (!fs.existsSync(DATA_DIR)) {
    fs.mkdirSync(DATA_DIR, { recursive: true });
  }
  const db = new DatabaseSync(DB_PATH);
  db.exec('PRAGMA journal_mode = WAL;');
  db.exec('PRAGMA foreign_keys = ON;');
  migrateSchema(db);
  dbInstance = db;
  return db;
}

function migrateSchema(db: DatabaseSync): void {
  db.exec(`
    CREATE TABLE IF NOT EXISTS schema_meta (
      key TEXT PRIMARY KEY,
      value TEXT NOT NULL
    );

    CREATE TABLE IF NOT EXISTS app_identities (
      package_name TEXT PRIMARY KEY,
      app_name TEXT NOT NULL,
      category TEXT NOT NULL,
      is_system INTEGER NOT NULL DEFAULT 0,
      uid INTEGER NOT NULL,
      icon_bg TEXT NOT NULL,
      icon_glyph TEXT NOT NULL
    );

    CREATE TABLE IF NOT EXISTS raw_foreground_sessions (
      id TEXT PRIMARY KEY,
      package_name TEXT NOT NULL REFERENCES app_identities(package_name) ON DELETE CASCADE,
      start_ts INTEGER NOT NULL,
      end_ts INTEGER NOT NULL,
      is_charging INTEGER NOT NULL DEFAULT 0,
      screen_on INTEGER NOT NULL DEFAULT 1,
      attributed_mah REAL,
      attributed_energy_j REAL,
      wifi_rx_bytes INTEGER,
      wifi_tx_bytes INTEGER,
      mobile_rx_bytes INTEGER,
      mobile_tx_bytes INTEGER,
      quality TEXT NOT NULL,
      aggregated INTEGER NOT NULL DEFAULT 0
    );
    CREATE INDEX IF NOT EXISTS idx_raw_fg_start ON raw_foreground_sessions(start_ts);
    CREATE INDEX IF NOT EXISTS idx_raw_fg_end_agg ON raw_foreground_sessions(end_ts, aggregated);
    CREATE INDEX IF NOT EXISTS idx_raw_fg_pkg ON raw_foreground_sessions(package_name);

    CREATE TABLE IF NOT EXISTS raw_screen_off_intervals (
      id TEXT PRIMARY KEY,
      start_ts INTEGER NOT NULL,
      end_ts INTEGER NOT NULL,
      remaining_before_mah REAL,
      remaining_after_mah REAL,
      pct_before REAL,
      pct_after REAL,
      had_charging_interruption INTEGER NOT NULL DEFAULT 0,
      discharge_mah REAL,
      energy_j REAL,
      quality TEXT NOT NULL,
      aggregated INTEGER NOT NULL DEFAULT 0
    );
    CREATE INDEX IF NOT EXISTS idx_screen_off_start ON raw_screen_off_intervals(start_ts);

    CREATE TABLE IF NOT EXISTS raw_battery_samples (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      session_id TEXT NOT NULL,
      ts INTEGER NOT NULL,
      pct REAL NOT NULL,
      remaining_mah REAL,
      current_ma REAL NOT NULL,
      voltage_v REAL NOT NULL,
      power_w REAL NOT NULL,
      temp_c REAL NOT NULL,
      is_charging INTEGER NOT NULL,
      power_source TEXT NOT NULL,
      screen_on INTEGER NOT NULL,
      quality TEXT NOT NULL,
      aggregated INTEGER NOT NULL DEFAULT 0
    );
    CREATE INDEX IF NOT EXISTS idx_samples_session_ts ON raw_battery_samples(session_id, ts);
    CREATE INDEX IF NOT EXISTS idx_samples_ts_agg ON raw_battery_samples(ts, aggregated);

    CREATE TABLE IF NOT EXISTS hourly_app_aggregates (
      id TEXT PRIMARY KEY,
      package_name TEXT NOT NULL REFERENCES app_identities(package_name) ON DELETE CASCADE,
      hour_start_ts INTEGER NOT NULL,
      local_date TEXT NOT NULL,
      local_hour INTEGER NOT NULL,
      total_foreground_ms INTEGER NOT NULL,
      on_battery_foreground_ms INTEGER NOT NULL,
      charging_foreground_ms INTEGER NOT NULL,
      session_count INTEGER NOT NULL,
      launch_count INTEGER NOT NULL,
      attributed_mah REAL,
      attributed_energy_j REAL,
      avg_current_ma REAL,
      avg_power_w REAL,
      wifi_rx_bytes INTEGER,
      wifi_tx_bytes INTEGER,
      mobile_rx_bytes INTEGER,
      mobile_tx_bytes INTEGER,
      quality TEXT NOT NULL
    );
    CREATE INDEX IF NOT EXISTS idx_hourly_date ON hourly_app_aggregates(local_date);
    CREATE INDEX IF NOT EXISTS idx_hourly_pkg_ts ON hourly_app_aggregates(package_name, hour_start_ts);

    CREATE TABLE IF NOT EXISTS daily_aggregates (
      local_date TEXT PRIMARY KEY,
      screen_on_ms INTEGER NOT NULL,
      screen_off_ms INTEGER NOT NULL,
      combined_foreground_ms INTEGER NOT NULL,
      apps_used_count INTEGER NOT NULL,
      total_sessions INTEGER NOT NULL,
      whole_device_discharge_mah REAL,
      app_attributed_discharge_mah REAL,
      screen_off_discharge_mah REAL,
      unallocated_discharge_mah REAL,
      reconciliation_adjustment_mah REAL,
      total_energy_j REAL,
      charging_sessions_count INTEGER NOT NULL,
      discharging_sessions_count INTEGER NOT NULL,
      wifi_rx_bytes INTEGER,
      wifi_tx_bytes INTEGER,
      mobile_rx_bytes INTEGER,
      mobile_tx_bytes INTEGER,
      usb_insertions_count INTEGER NOT NULL,
      quality TEXT NOT NULL
    );

    CREATE TABLE IF NOT EXISTS battery_sessions (
      id TEXT PRIMARY KEY,
      type TEXT NOT NULL,
      start_ts INTEGER NOT NULL,
      end_ts INTEGER NOT NULL,
      initial_pct REAL NOT NULL,
      final_pct REAL NOT NULL,
      pct_change REAL NOT NULL,
      initial_remaining_mah REAL,
      final_remaining_mah REAL,
      estimated_mah REAL,
      duration_ms INTEGER NOT NULL,
      screen_on_duration_ms INTEGER NOT NULL,
      screen_off_duration_ms INTEGER NOT NULL,
      screen_on_mah REAL,
      screen_off_mah REAL,
      screen_on_energy_j REAL,
      screen_off_energy_j REAL,
      power_source TEXT NOT NULL,
      avg_current_ma REAL NOT NULL,
      avg_power_w REAL NOT NULL,
      min_power_w REAL NOT NULL,
      max_power_w REAL NOT NULL,
      screen_on_avg_power_w REAL,
      screen_on_min_power_w REAL,
      screen_on_max_power_w REAL,
      screen_off_avg_power_w REAL,
      screen_off_min_power_w REAL,
      screen_off_max_power_w REAL,
      plateau_excluded_ms INTEGER NOT NULL DEFAULT 0,
      plateau_confidence TEXT NOT NULL DEFAULT 'none',
      energy_j REAL NOT NULL,
      avg_temp_c REAL NOT NULL,
      sample_count INTEGER NOT NULL,
      gap_count INTEGER NOT NULL DEFAULT 0,
      total_gap_ms INTEGER NOT NULL DEFAULT 0,
      capacity_eligible INTEGER NOT NULL DEFAULT 0,
      capacity_rejection_reason TEXT,
      estimated_capacity_mah REAL,
      compressed_profile_json TEXT NOT NULL,
      quality TEXT NOT NULL,
      is_active INTEGER NOT NULL DEFAULT 0
    );
    CREATE INDEX IF NOT EXISTS idx_bsess_type_end ON battery_sessions(type, end_ts);

    CREATE TABLE IF NOT EXISTS usb_devices (
      device_key TEXT PRIMARY KEY,
      name TEXT NOT NULL,
      vendor_id TEXT NOT NULL,
      product_id TEXT NOT NULL,
      serial_fingerprint TEXT,
      identity_confidence TEXT NOT NULL,
      category TEXT NOT NULL,
      insertions_count INTEGER NOT NULL,
      last_connected_ts INTEGER NOT NULL,
      is_connected INTEGER NOT NULL DEFAULT 0
    );

    CREATE TABLE IF NOT EXISTS usb_connection_events (
      id TEXT PRIMARY KEY,
      device_key TEXT NOT NULL REFERENCES usb_devices(device_key) ON DELETE CASCADE,
      device_name TEXT NOT NULL,
      vendor_id TEXT NOT NULL,
      product_id TEXT NOT NULL,
      category TEXT NOT NULL,
      attach_ts INTEGER NOT NULL,
      detach_ts INTEGER,
      duration_ms INTEGER NOT NULL,
      detach_method TEXT NOT NULL
    );
    CREATE INDEX IF NOT EXISTS idx_usb_attach ON usb_connection_events(attach_ts);
    CREATE INDEX IF NOT EXISTS idx_usb_dev ON usb_connection_events(device_key);

    CREATE TABLE IF NOT EXISTS settings (
      key TEXT PRIMARY KEY,
      value_json TEXT NOT NULL
    );

    CREATE TABLE IF NOT EXISTS monitoring_meta (
      key TEXT PRIMARY KEY,
      value TEXT NOT NULL
    );
  `);

  db.prepare(`INSERT OR REPLACE INTO schema_meta (key, value) VALUES ('version', ?)`).run(
    String(DB_SCHEMA_VERSION),
  );
}

export function getSettings(db: DatabaseSync): AppSettings {
  const row = db.prepare(`SELECT value_json FROM settings WHERE key = 'app_settings'`).get() as
    | { value_json: string }
    | undefined;
  if (!row) {
    const def = createDefaultSettings(Date.now());
    saveSettings(db, def);
    return def;
  }
  return JSON.parse(row.value_json) as AppSettings;
}

export function saveSettings(db: DatabaseSync, settings: AppSettings): void {
  db.prepare(`INSERT OR REPLACE INTO settings (key, value_json) VALUES ('app_settings', ?)`).run(
    JSON.stringify(settings),
  );
}

export function setMeta(db: DatabaseSync, key: string, value: string): void {
  db.prepare(`INSERT OR REPLACE INTO monitoring_meta (key, value) VALUES (?, ?)`).run(key, value);
}

export function getMeta(db: DatabaseSync, key: string): string | null {
  const row = db.prepare(`SELECT value FROM monitoring_meta WHERE key = ?`).get(key) as
    | { value: string }
    | undefined;
  return row ? row.value : null;
}

export function runInTransaction<T>(db: DatabaseSync, fn: () => T): T {
  db.exec('BEGIN IMMEDIATE;');
  try {
    const res = fn();
    db.exec('COMMIT;');
    return res;
  } catch (err) {
    db.exec('ROLLBACK;');
    throw err;
  }
}

/**
 * Downsamples raw battery samples into a lightweight compressed profile (<= 72 points)
 * so historical session charts remain accessible permanently after raw-sample cleanup.
 */
export function compressSamples(samples: BatterySample[], maxPoints = 72): CompressedSessionPoint[] {
  if (samples.length === 0) return [];
  const sorted = [...samples].sort((a, b) => a.ts - b.ts);
  if (sorted.length <= maxPoints) {
    return sorted.map((s) => ({
      ts: s.ts,
      pct: s.pct,
      currentMa: s.currentMa,
      voltageV: s.voltageV,
      powerW: s.powerW,
      tempC: s.tempC,
      screenOn: s.screenOn,
    }));
  }
  const step = (sorted.length - 1) / (maxPoints - 1);
  const out: CompressedSessionPoint[] = [];
  for (let i = 0; i < maxPoints; i++) {
    const idx = Math.round(i * step);
    const s = sorted[idx];
    out.push({
      ts: s.ts,
      pct: s.pct,
      currentMa: s.currentMa,
      voltageV: s.voltageV,
      powerW: s.powerW,
      tempC: s.tempC,
      screenOn: s.screenOn,
    });
  }
  return out;
}

/**
 * Runs idempotent hourly & daily aggregation and then safely prunes raw monitoring sessions/samples
 * whose sessions ended more than 24 hours ago AND have been successfully aggregated.
 */
export function runAggregationAndCleanup(
  db: DatabaseSync,
  nowTs: number = Date.now(),
): {
  aggregatedHourlyCount: number;
  updatedDaysCount: number;
  deletedRawSessions: number;
  deletedRawScreenOff: number;
  deletedRawSamples: number;
} {
  return runInTransaction(db, () => {
    const rawRows = db
      .prepare(`SELECT * FROM raw_foreground_sessions WHERE end_ts <= ? ORDER BY start_ts ASC`)
      .all(nowTs) as Array<Record<string, unknown>>;

    const rawSessions: RawForegroundSession[] = rawRows.map((r) => ({
      id: String(r.id),
      packageName: String(r.package_name),
      startTs: Number(r.start_ts),
      endTs: Number(r.end_ts),
      isCharging: Number(r.is_charging) === 1,
      screenOn: Number(r.screen_on) === 1,
      attributedMah: r.attributed_mah === null ? null : Number(r.attributed_mah),
      attributedEnergyJ: r.attributed_energy_j === null ? null : Number(r.attributed_energy_j),
      wifiRxBytes: r.wifi_rx_bytes === null ? null : Number(r.wifi_rx_bytes),
      wifiTxBytes: r.wifi_tx_bytes === null ? null : Number(r.wifi_tx_bytes),
      mobileRxBytes: r.mobile_rx_bytes === null ? null : Number(r.mobile_rx_bytes),
      mobileTxBytes: r.mobile_tx_bytes === null ? null : Number(r.mobile_tx_bytes),
      quality: String(r.quality) as RawForegroundSession['quality'],
      aggregated: Number(r.aggregated) === 1,
    }));

    const unaggregated = rawSessions.filter((s) => !s.aggregated);
    const touchedDates = new Set<string>();

    // Compute hourly aggregates for unaggregated sessions and merge idempotently
    let aggregatedHourlyCount = 0;
    if (unaggregated.length > 0) {
      const incomingHourly = aggregateSessionsToHourly(unaggregated);
      const getExisting = db.prepare(`SELECT * FROM hourly_app_aggregates WHERE id = ?`);
      const upsertHourly = db.prepare(`
        INSERT OR REPLACE INTO hourly_app_aggregates (
          id, package_name, hour_start_ts, local_date, local_hour,
          total_foreground_ms, on_battery_foreground_ms, charging_foreground_ms,
          session_count, launch_count, attributed_mah, attributed_energy_j,
          avg_current_ma, avg_power_w, wifi_rx_bytes, wifi_tx_bytes,
          mobile_rx_bytes, mobile_tx_bytes, quality
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
      `);

      for (const h of incomingHourly) {
        touchedDates.add(h.localDate);
        const existing = getExisting.get(h.id) as Record<string, unknown> | undefined;
        let merged = h;
        if (existing) {
          const totalFg = Number(existing.total_foreground_ms) + h.totalForegroundMs;
          const onBattFg = Number(existing.on_battery_foreground_ms) + h.onBatteryForegroundMs;
          const chgFg = Number(existing.charging_foreground_ms) + h.chargingForegroundMs;
          const attrMah =
            existing.attributed_mah !== null || h.attributedMah !== null
              ? Number(existing.attributed_mah ?? 0) + Number(h.attributedMah ?? 0)
              : null;
          const attrEnergy =
            existing.attributed_energy_j !== null || h.attributedEnergyJ !== null
              ? Number(existing.attributed_energy_j ?? 0) + Number(h.attributedEnergyJ ?? 0)
              : null;
          const avgCurrent =
            attrMah !== null && onBattFg > 0
              ? Number((attrMah / (onBattFg / 3_600_000)).toFixed(1))
              : null;
          const avgPower =
            attrEnergy !== null && onBattFg > 0
              ? Number((attrEnergy / (onBattFg / 1000)).toFixed(3))
              : null;

          merged = {
            ...h,
            totalForegroundMs: totalFg,
            onBatteryForegroundMs: onBattFg,
            chargingForegroundMs: chgFg,
            sessionCount: Number(existing.session_count) + h.sessionCount,
            launchCount: Number(existing.launch_count) + h.launchCount,
            attributedMah: attrMah !== null ? Number(attrMah.toFixed(2)) : null,
            attributedEnergyJ: attrEnergy !== null ? Number(attrEnergy.toFixed(2)) : null,
            avgCurrentMa: avgCurrent,
            avgPowerW: avgPower,
            wifiRxBytes:
              existing.wifi_rx_bytes !== null || h.wifiRxBytes !== null
                ? Number(existing.wifi_rx_bytes ?? 0) + Number(h.wifiRxBytes ?? 0)
                : null,
            wifiTxBytes:
              existing.wifi_tx_bytes !== null || h.wifiTxBytes !== null
                ? Number(existing.wifi_tx_bytes ?? 0) + Number(h.wifiTxBytes ?? 0)
                : null,
            mobileRxBytes:
              existing.mobile_rx_bytes !== null || h.mobileRxBytes !== null
                ? Number(existing.mobile_rx_bytes ?? 0) + Number(h.mobileRxBytes ?? 0)
                : null,
            mobileTxBytes:
              existing.mobile_tx_bytes !== null || h.mobileTxBytes !== null
                ? Number(existing.mobile_tx_bytes ?? 0) + Number(h.mobileTxBytes ?? 0)
                : null,
          };
        }

        upsertHourly.run(
          merged.id,
          merged.packageName,
          merged.hourStartTs,
          merged.localDate,
          merged.localHour,
          merged.totalForegroundMs,
          merged.onBatteryForegroundMs,
          merged.chargingForegroundMs,
          merged.sessionCount,
          merged.launchCount,
          merged.attributedMah,
          merged.attributedEnergyJ,
          merged.avgCurrentMa,
          merged.avgPowerW,
          merged.wifiRxBytes,
          merged.wifiTxBytes,
          merged.mobileRxBytes,
          merged.mobileTxBytes,
          merged.quality,
        );
        aggregatedHourlyCount += 1;
      }

      const markAgg = db.prepare(`UPDATE raw_foreground_sessions SET aggregated = 1 WHERE id = ?`);
      for (const s of unaggregated) {
        markAgg.run(s.id);
      }
    }

    // Mark unaggregated screen-off intervals and collect dates
    const screenOffRows = db
      .prepare(`SELECT * FROM raw_screen_off_intervals ORDER BY start_ts ASC`)
      .all() as Array<Record<string, unknown>>;
    const screenOffList: ScreenOffInterval[] = screenOffRows.map((r) => ({
      id: String(r.id),
      startTs: Number(r.start_ts),
      endTs: Number(r.end_ts),
      remainingBeforeMah: r.remaining_before_mah === null ? null : Number(r.remaining_before_mah),
      remainingAfterMah: r.remaining_after_mah === null ? null : Number(r.remaining_after_mah),
      pctBefore: r.pct_before === null ? null : Number(r.pct_before),
      pctAfter: r.pct_after === null ? null : Number(r.pct_after),
      hadChargingInterruption: Number(r.had_charging_interruption) === 1,
      dischargeMah: r.discharge_mah === null ? null : Number(r.discharge_mah),
      energyJ: r.energy_j === null ? null : Number(r.energy_j),
      quality: String(r.quality) as ScreenOffInterval['quality'],
      aggregated: Number(r.aggregated) === 1,
    }));

    const markScreenOffAgg = db.prepare(`UPDATE raw_screen_off_intervals SET aggregated = 1 WHERE id = ?`);
    for (const iv of screenOffList) {
      if (!iv.aggregated) {
        touchedDates.add(toLocalDateString(iv.startTs));
        markScreenOffAgg.run(iv.id);
        iv.aggregated = true;
      }
    }

    // Also ensure any local dates present in hourly aggregates have up-to-date daily_aggregates
    const allDates = db.prepare(`SELECT DISTINCT local_date FROM hourly_app_aggregates`).all() as Array<{
      local_date: string;
    }>;
    for (const d of allDates) {
      touchedDates.add(d.local_date);
    }

    let updatedDaysCount = 0;
    const upsertDaily = db.prepare(`
      INSERT OR REPLACE INTO daily_aggregates (
        local_date, screen_on_ms, screen_off_ms, combined_foreground_ms,
        apps_used_count, total_sessions, whole_device_discharge_mah,
        app_attributed_discharge_mah, screen_off_discharge_mah,
        unallocated_discharge_mah, reconciliation_adjustment_mah,
        total_energy_j, charging_sessions_count, discharging_sessions_count,
        wifi_rx_bytes, wifi_tx_bytes, mobile_rx_bytes, mobile_tx_bytes,
        usb_insertions_count, quality
      ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    `);

    for (const localDate of touchedDates) {
      const bounds = getLocalDayBounds(localDate);
      const dayHourlyRows = db
        .prepare(`SELECT * FROM hourly_app_aggregates WHERE local_date = ?`)
        .all(localDate) as Array<Record<string, unknown>>;

      const dayHourly: HourlyAppAggregate[] = dayHourlyRows.map((r) => ({
        id: String(r.id),
        packageName: String(r.package_name),
        hourStartTs: Number(r.hour_start_ts),
        localDate: String(r.local_date),
        localHour: Number(r.local_hour),
        totalForegroundMs: Number(r.total_foreground_ms),
        onBatteryForegroundMs: Number(r.on_battery_foreground_ms),
        chargingForegroundMs: Number(r.charging_foreground_ms),
        sessionCount: Number(r.session_count),
        launchCount: Number(r.launch_count),
        attributedMah: r.attributed_mah === null ? null : Number(r.attributed_mah),
        attributedEnergyJ: r.attributed_energy_j === null ? null : Number(r.attributed_energy_j),
        avgCurrentMa: r.avg_current_ma === null ? null : Number(r.avg_current_ma),
        avgPowerW: r.avg_power_w === null ? null : Number(r.avg_power_w),
        wifiRxBytes: r.wifi_rx_bytes === null ? null : Number(r.wifi_rx_bytes),
        wifiTxBytes: r.wifi_tx_bytes === null ? null : Number(r.wifi_tx_bytes),
        mobileRxBytes: r.mobile_rx_bytes === null ? null : Number(r.mobile_rx_bytes),
        mobileTxBytes: r.mobile_tx_bytes === null ? null : Number(r.mobile_tx_bytes),
        quality: String(r.quality) as HourlyAppAggregate['quality'],
      }));

      const dayScreenOff = screenOffList.filter(
        (iv) => iv.startTs >= bounds.startTs && iv.startTs < bounds.endTs,
      );

      const dischargeRow = db
        .prepare(
          `SELECT COALESCE(SUM(estimated_mah), 0) AS total_mah, COUNT(*) AS cnt
           FROM battery_sessions
           WHERE type = 'discharging' AND start_ts >= ? AND start_ts < ?`,
        )
        .get(bounds.startTs, bounds.endTs) as { total_mah: number; cnt: number };

      const chargeRow = db
        .prepare(
          `SELECT COUNT(*) AS cnt FROM battery_sessions WHERE type = 'charging' AND start_ts >= ? AND start_ts < ?`,
        )
        .get(bounds.startTs, bounds.endTs) as { cnt: number };

      const usbRow = db
        .prepare(
          `SELECT COUNT(*) AS cnt FROM usb_connection_events WHERE attach_ts >= ? AND attach_ts < ?`,
        )
        .get(bounds.startTs, bounds.endTs) as { cnt: number };

      const wholeDischarge = dischargeRow.cnt > 0 ? Number(dischargeRow.total_mah.toFixed(2)) : null;

      const daily = rollUpDailyAggregate(
        localDate,
        dayHourly,
        dayScreenOff,
        wholeDischarge,
        Number(chargeRow.cnt),
        Number(dischargeRow.cnt),
        Number(usbRow.cnt),
      );

      upsertDaily.run(
        daily.localDate,
        daily.screenOnMs,
        daily.screenOffMs,
        daily.combinedForegroundMs,
        daily.appsUsedCount,
        daily.totalSessions,
        daily.wholeDeviceDischargeMah,
        daily.appAttributedDischargeMah,
        daily.screenOffDischargeMah,
        daily.unallocatedDischargeMah,
        daily.reconciliationAdjustmentMah,
        daily.totalEnergyJ,
        daily.chargingSessionsCount,
        daily.dischargingSessionsCount,
        daily.wifiRxBytes,
        daily.wifiTxBytes,
        daily.mobileRxBytes,
        daily.mobileTxBytes,
        daily.usbInsertionsCount,
        daily.quality,
      );
      updatedDaysCount += 1;
    }

    // 24-hour raw data retention cleanup (only delete records whose session ended >24h ago AND aggregated=1)
    const refreshedRawFg = rawSessions.map((s) => ({ ...s, aggregated: true }));
    const expiredFg = selectExpiredRawRecords(refreshedRawFg, nowTs, RAW_RETENTION_MS);
    const delFg = db.prepare(`DELETE FROM raw_foreground_sessions WHERE id = ?`);
    for (const r of expiredFg.toDelete) {
      delFg.run(r.id);
    }

    const expiredOff = selectExpiredRawRecords(screenOffList, nowTs, RAW_RETENTION_MS);
    const delOff = db.prepare(`DELETE FROM raw_screen_off_intervals WHERE id = ?`);
    for (const r of expiredOff.toDelete) {
      delOff.run(r.id);
    }

    // Prune raw battery samples for finalized sessions older than 24h (compressed profiles remain in battery_sessions)
    const cutoff = nowTs - RAW_RETENTION_MS;
    const delSamplesRes = db
      .prepare(
        `DELETE FROM raw_battery_samples
         WHERE ts <= ?
           AND session_id IN (SELECT id FROM battery_sessions WHERE is_active = 0 AND end_ts <= ?)`,
      )
      .run(cutoff, cutoff);

    setMeta(db, 'last_aggregation_ts', String(nowTs));
    setMeta(db, 'last_cleanup_ts', String(nowTs));

    return {
      aggregatedHourlyCount,
      updatedDaysCount,
      deletedRawSessions: expiredFg.toDelete.length,
      deletedRawScreenOff: expiredOff.toDelete.length,
      deletedRawSamples: Number(delSamplesRes.changes),
    };
  });
}

export function getStorageStats(db: DatabaseSync) {
  try {
    db.exec('PRAGMA wal_checkpoint(PASSIVE);');
  } catch {
    // ignore if locked
  }
  const walPath = `${DB_PATH}-wal`;
  const fileSizeBytes =
    (fs.existsSync(DB_PATH) ? fs.statSync(DB_PATH).size : 0) +
    (fs.existsSync(walPath) ? fs.statSync(walPath).size : 0);
  const counts = {
    rawForeground: Number(
      (db.prepare(`SELECT COUNT(*) AS c FROM raw_foreground_sessions`).get() as { c: number }).c,
    ),
    rawScreenOff: Number(
      (db.prepare(`SELECT COUNT(*) AS c FROM raw_screen_off_intervals`).get() as { c: number }).c,
    ),
    rawBatterySamples: Number(
      (db.prepare(`SELECT COUNT(*) AS c FROM raw_battery_samples`).get() as { c: number }).c,
    ),
    hourlyAggregates: Number(
      (db.prepare(`SELECT COUNT(*) AS c FROM hourly_app_aggregates`).get() as { c: number }).c,
    ),
    dailyAggregates: Number(
      (db.prepare(`SELECT COUNT(*) AS c FROM daily_aggregates`).get() as { c: number }).c,
    ),
    batterySessions: Number(
      (db.prepare(`SELECT COUNT(*) AS c FROM battery_sessions`).get() as { c: number }).c,
    ),
    usbEvents: Number(
      (db.prepare(`SELECT COUNT(*) AS c FROM usb_connection_events`).get() as { c: number }).c,
    ),
  };

  const temporaryBytes =
    counts.rawForeground * 240 + counts.rawScreenOff * 160 + counts.rawBatterySamples * 128;
  const aggregateBytes = counts.hourlyAggregates * 280 + counts.dailyAggregates * 340;
  const sessionBytes = counts.batterySessions * 2400;

  return {
    dbSizeBytes: fileSizeBytes,
    totalHistoricalRecords:
      counts.hourlyAggregates +
      counts.dailyAggregates +
      counts.batterySessions +
      counts.usbEvents +
      counts.rawForeground +
      counts.rawBatterySamples,
    temporaryBytes,
    aggregateBytes,
    sessionHistoryBytes: sessionBytes,
    counts,
    lastAggregationTs: getMeta(db, 'last_aggregation_ts')
      ? Number(getMeta(db, 'last_aggregation_ts'))
      : null,
    lastCleanupTs: getMeta(db, 'last_cleanup_ts') ? Number(getMeta(db, 'last_cleanup_ts')) : null,
    lastBackupTs: getMeta(db, 'last_backup_ts') ? Number(getMeta(db, 'last_backup_ts')) : null,
  };
}

export function mapBatterySessionRow(r: Record<string, unknown>): BatterySessionSummary {
  return {
    id: String(r.id),
    type: String(r.type) as 'charging' | 'discharging',
    startTs: Number(r.start_ts),
    endTs: Number(r.end_ts),
    initialPct: Number(r.initial_pct),
    finalPct: Number(r.final_pct),
    pctChange: Number(r.pct_change),
    initialRemainingMah: r.initial_remaining_mah === null ? null : Number(r.initial_remaining_mah),
    finalRemainingMah: r.final_remaining_mah === null ? null : Number(r.final_remaining_mah),
    estimatedMah: r.estimated_mah === null ? null : Number(r.estimated_mah),
    durationMs: Number(r.duration_ms),
    screenOnDurationMs: Number(r.screen_on_duration_ms),
    screenOffDurationMs: Number(r.screen_off_duration_ms),
    screenOnMah: r.screen_on_mah === null ? null : Number(r.screen_on_mah),
    screenOffMah: r.screen_off_mah === null ? null : Number(r.screen_off_mah),
    screenOnEnergyJ: r.screen_on_energy_j === null ? null : Number(r.screen_on_energy_j),
    screenOffEnergyJ: r.screen_off_energy_j === null ? null : Number(r.screen_off_energy_j),
    powerSource: String(r.power_source) as BatterySessionSummary['powerSource'],
    avgCurrentMa: Number(r.avg_current_ma),
    avgPowerW: Number(r.avg_power_w),
    minPowerW: Number(r.min_power_w),
    maxPowerW: Number(r.max_power_w),
    screenOnAvgPowerW: r.screen_on_avg_power_w === null ? null : Number(r.screen_on_avg_power_w),
    screenOnMinPowerW: r.screen_on_min_power_w === null ? null : Number(r.screen_on_min_power_w),
    screenOnMaxPowerW: r.screen_on_max_power_w === null ? null : Number(r.screen_on_max_power_w),
    screenOffAvgPowerW: r.screen_off_avg_power_w === null ? null : Number(r.screen_off_avg_power_w),
    screenOffMinPowerW: r.screen_off_min_power_w === null ? null : Number(r.screen_off_min_power_w),
    screenOffMaxPowerW: r.screen_off_max_power_w === null ? null : Number(r.screen_off_max_power_w),
    plateauExcludedMs: Number(r.plateau_excluded_ms),
    plateauConfidence: String(r.plateau_confidence) as BatterySessionSummary['plateauConfidence'],
    energyJ: Number(r.energy_j),
    avgTempC: Number(r.avg_temp_c),
    sampleCount: Number(r.sample_count),
    gapCount: Number(r.gap_count),
    totalGapMs: Number(r.total_gap_ms),
    capacityEligible: Number(r.capacity_eligible) === 1,
    capacityRejectionReason:
      r.capacity_rejection_reason === null ? null : String(r.capacity_rejection_reason),
    estimatedCapacityMah:
      r.estimated_capacity_mah === null ? null : Number(r.estimated_capacity_mah),
    compressedProfileJson: String(r.compressed_profile_json),
    quality: String(r.quality) as BatterySessionSummary['quality'],
    isActive: Number(r.is_active) === 1,
  };
}

export function getBatterySessionById(
  db: DatabaseSync,
  id: string,
): BatterySessionSummary | null {
  const row = db.prepare(`SELECT * FROM battery_sessions WHERE id = ?`).get(id) as
    | Record<string, unknown>
    | undefined;
  return row ? mapBatterySessionRow(row) : null;
}

export function getBatterySessions(
  db: DatabaseSync,
  installEpochTs: number,
  nowTs: number = Date.now(),
): BatterySessionSummary[] {
  const rows = db
    .prepare(
      `SELECT * FROM battery_sessions WHERE start_ts >= ? AND start_ts <= ? ORDER BY start_ts DESC`,
    )
    .all(installEpochTs, nowTs) as Array<Record<string, unknown>>;

  return rows.map(mapBatterySessionRow);
}

export function getAppIdentities(db: DatabaseSync): AppIdentity[] {
  const rows = db.prepare(`SELECT * FROM app_identities ORDER BY app_name ASC`).all() as Array<
    Record<string, unknown>
  >;
  return rows.map((r) => ({
    packageName: String(r.package_name),
    appName: String(r.app_name),
    category: String(r.category),
    isSystem: Number(r.is_system) === 1,
    uid: Number(r.uid),
    iconBg: String(r.icon_bg),
    iconGlyph: String(r.icon_glyph),
  }));
}

export function getHourlyAggregatesInRange(
  db: DatabaseSync,
  startTs: number,
  endTs: number,
  installEpochTs: number,
  nowTs: number = Date.now(),
): HourlyAppAggregate[] {
  const clamped = clampQueryWindow(startTs, endTs, installEpochTs, nowTs);
  if (!clamped.isValid) return [];

  const startHourBucket = Math.floor(clamped.startTs / 3600_000) * 3600_000;
  const rows = db
    .prepare(
      `SELECT * FROM hourly_app_aggregates
       WHERE hour_start_ts >= ? AND hour_start_ts < ?
       ORDER BY hour_start_ts ASC`,
    )
    .all(startHourBucket, clamped.endTs) as Array<Record<string, unknown>>;

  return rows.map((r) => ({
    id: String(r.id),
    packageName: String(r.package_name),
    hourStartTs: Number(r.hour_start_ts),
    localDate: String(r.local_date),
    localHour: Number(r.local_hour),
    totalForegroundMs: Number(r.total_foreground_ms),
    onBatteryForegroundMs: Number(r.on_battery_foreground_ms),
    chargingForegroundMs: Number(r.charging_foreground_ms),
    sessionCount: Number(r.session_count),
    launchCount: Number(r.launch_count),
    attributedMah: r.attributed_mah === null ? null : Number(r.attributed_mah),
    attributedEnergyJ: r.attributed_energy_j === null ? null : Number(r.attributed_energy_j),
    avgCurrentMa: r.avg_current_ma === null ? null : Number(r.avg_current_ma),
    avgPowerW: r.avg_power_w === null ? null : Number(r.avg_power_w),
    wifiRxBytes: r.wifi_rx_bytes === null ? null : Number(r.wifi_rx_bytes),
    wifiTxBytes: r.wifi_tx_bytes === null ? null : Number(r.wifi_tx_bytes),
    mobileRxBytes: r.mobile_rx_bytes === null ? null : Number(r.mobile_rx_bytes),
    mobileTxBytes: r.mobile_tx_bytes === null ? null : Number(r.mobile_tx_bytes),
    quality: String(r.quality) as HourlyAppAggregate['quality'],
  }));
}

export function getDailyAggregatesInRange(
  db: DatabaseSync,
  startDate: string,
  endDate: string,
  installEpochTs: number,
  nowTs: number = Date.now(),
): DailyAggregate[] {
  const minDate = toLocalDateString(installEpochTs);
  const maxDate = toLocalDateString(nowTs);
  const safeStart = startDate < minDate ? minDate : startDate;
  const safeEnd = endDate > maxDate ? maxDate : endDate;
  if (safeEnd < safeStart) return [];

  const rows = db
    .prepare(
      `SELECT * FROM daily_aggregates WHERE local_date >= ? AND local_date <= ? ORDER BY local_date ASC`,
    )
    .all(safeStart, safeEnd) as Array<Record<string, unknown>>;

  return rows.map((r) => ({
    localDate: String(r.local_date),
    screenOnMs: Number(r.screen_on_ms),
    screenOffMs: Number(r.screen_off_ms),
    combinedForegroundMs: Number(r.combined_foreground_ms),
    appsUsedCount: Number(r.apps_used_count),
    totalSessions: Number(r.total_sessions),
    wholeDeviceDischargeMah:
      r.whole_device_discharge_mah === null ? null : Number(r.whole_device_discharge_mah),
    appAttributedDischargeMah:
      r.app_attributed_discharge_mah === null ? null : Number(r.app_attributed_discharge_mah),
    screenOffDischargeMah:
      r.screen_off_discharge_mah === null ? null : Number(r.screen_off_discharge_mah),
    unallocatedDischargeMah:
      r.unallocated_discharge_mah === null ? null : Number(r.unallocated_discharge_mah),
    reconciliationAdjustmentMah:
      r.reconciliation_adjustment_mah === null ? null : Number(r.reconciliation_adjustment_mah),
    totalEnergyJ: r.total_energy_j === null ? null : Number(r.total_energy_j),
    chargingSessionsCount: Number(r.charging_sessions_count),
    dischargingSessionsCount: Number(r.discharging_sessions_count),
    wifiRxBytes: r.wifi_rx_bytes === null ? null : Number(r.wifi_rx_bytes),
    wifiTxBytes: r.wifi_tx_bytes === null ? null : Number(r.wifi_tx_bytes),
    mobileRxBytes: r.mobile_rx_bytes === null ? null : Number(r.mobile_rx_bytes),
    mobileTxBytes: r.mobile_tx_bytes === null ? null : Number(r.mobile_tx_bytes),
    usbInsertionsCount: Number(r.usb_insertions_count),
    quality: String(r.quality) as DailyAggregate['quality'],
  }));
}

export function getUsbData(db: DatabaseSync, startTs?: number, endTs?: number) {
  const devicesRows = db.prepare(`SELECT * FROM usb_devices ORDER BY last_connected_ts DESC`).all() as Array<
    Record<string, unknown>
  >;
  const devices: UsbDeviceRecord[] = devicesRows.map((r) => ({
    deviceKey: String(r.device_key),
    name: String(r.name),
    vendorId: String(r.vendor_id),
    productId: String(r.product_id),
    serialFingerprint: r.serial_fingerprint === null ? null : String(r.serial_fingerprint),
    identityConfidence: String(r.identity_confidence) as UsbDeviceRecord['identityConfidence'],
    category: String(r.category) as UsbDeviceRecord['category'],
    insertionsCount: Number(r.insertions_count),
    lastConnectedTs: Number(r.last_connected_ts),
    isConnected: Number(r.is_connected) === 1,
  }));

  const eventsRows =
    startTs !== undefined && endTs !== undefined
      ? (db
          .prepare(
            `SELECT * FROM usb_connection_events WHERE attach_ts >= ? AND attach_ts <= ? ORDER BY attach_ts DESC`,
          )
          .all(startTs, endTs) as Array<Record<string, unknown>>)
      : (db.prepare(`SELECT * FROM usb_connection_events ORDER BY attach_ts DESC`).all() as Array<
          Record<string, unknown>
        >);

  const events: UsbConnectionEvent[] = eventsRows.map((r) => ({
    id: String(r.id),
    deviceKey: String(r.device_key),
    deviceName: String(r.device_name),
    vendorId: String(r.vendor_id),
    productId: String(r.product_id),
    category: String(r.category) as UsbConnectionEvent['category'],
    attachTs: Number(r.attach_ts),
    detachTs: r.detach_ts === null ? null : Number(r.detach_ts),
    durationMs: Number(r.duration_ms),
    detachMethod: String(r.detach_method) as UsbConnectionEvent['detachMethod'],
  }));

  return { devices, events };
}

export function recordBatterySampleToDb(
  db: DatabaseSync,
  sample: Omit<BatterySample, 'id' | 'sessionId'>,
): { sessionId: string; activeSession: BatterySessionSummary } {
  return runInTransaction(db, () => {
    const settings = getSettings(db);
    const targetType: 'charging' | 'discharging' = sample.isCharging ? 'charging' : 'discharging';
    const activeRow = db
      .prepare(`SELECT * FROM battery_sessions WHERE is_active = 1 ORDER BY end_ts DESC LIMIT 1`)
      .get() as Record<string, unknown> | undefined;

    let sessionId: string;
    if (activeRow) {
      const prevType = String(activeRow.type) as 'charging' | 'discharging';
      const prevEnd = Number(activeRow.end_ts);
      const check = shouldContinueLogicalSession({ type: prevType, endTs: prevEnd }, targetType, sample.ts);
      if (prevType === targetType && check.continueSession) {
        sessionId = String(activeRow.id);
      } else {
        // Finalize previous session
        db.prepare(`UPDATE battery_sessions SET is_active = 0 WHERE id = ?`).run(String(activeRow.id));
        // Check if there was a recent finalized session of the SAME type within 2 minutes
        const recentSame = db
          .prepare(
            `SELECT * FROM battery_sessions WHERE type = ? AND is_active = 0 ORDER BY end_ts DESC LIMIT 1`,
          )
          .get(targetType) as Record<string, unknown> | undefined;
        if (
          recentSame &&
          shouldContinueLogicalSession(
            { type: targetType, endTs: Number(recentSame.end_ts) },
            targetType,
            sample.ts,
          ).continueSession
        ) {
          sessionId = String(recentSame.id);
          db.prepare(`UPDATE battery_sessions SET is_active = 1 WHERE id = ?`).run(sessionId);
        } else {
          sessionId = `bs_${targetType}_${sample.ts}`;
        }
      }
    } else {
      const recentSame = db
        .prepare(`SELECT * FROM battery_sessions WHERE type = ? ORDER BY end_ts DESC LIMIT 1`)
        .get(targetType) as Record<string, unknown> | undefined;
      if (
        recentSame &&
        shouldContinueLogicalSession(
          { type: targetType, endTs: Number(recentSame.end_ts) },
          targetType,
          sample.ts,
        ).continueSession
      ) {
        sessionId = String(recentSame.id);
        db.prepare(`UPDATE battery_sessions SET is_active = 1 WHERE id = ?`).run(sessionId);
      } else {
        sessionId = `bs_${targetType}_${sample.ts}`;
      }
    }

    db.prepare(`
      INSERT INTO raw_battery_samples (
        session_id, ts, pct, remaining_mah, current_ma, voltage_v,
        power_w, temp_c, is_charging, power_source, screen_on, quality, aggregated
      ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)
    `).run(
      sessionId,
      sample.ts,
      sample.pct,
      sample.remainingMah,
      sample.currentMa,
      sample.voltageV,
      sample.powerW,
      sample.tempC,
      sample.isCharging ? 1 : 0,
      sample.powerSource,
      sample.screenOn ? 1 : 0,
      sample.quality,
    );

    const sessSampleRows = db
      .prepare(`SELECT * FROM raw_battery_samples WHERE session_id = ? ORDER BY ts ASC`)
      .all(sessionId) as Array<Record<string, unknown>>;

    const sessSamples: BatterySample[] = sessSampleRows.map((r) => ({
      id: Number(r.id),
      sessionId: String(r.session_id),
      ts: Number(r.ts),
      pct: Number(r.pct),
      remainingMah: r.remaining_mah === null ? null : Number(r.remaining_mah),
      currentMa: Number(r.current_ma),
      voltageV: Number(r.voltage_v),
      powerW: Number(r.power_w),
      tempC: Number(r.temp_c),
      isCharging: Number(r.is_charging) === 1,
      powerSource: String(r.power_source) as BatterySample['powerSource'],
      screenOn: Number(r.screen_on) === 1,
      quality: String(r.quality) as BatterySample['quality'],
    }));

    const first = sessSamples[0];
    const last = sessSamples[sessSamples.length - 1];
    const integrated = integrateBatterySamples(sessSamples);
    const capCheck = evaluateSessionCapacityEligibility({
      type: targetType,
      initialPct: first.pct,
      finalPct: last.pct,
      initialRemainingMah: first.remainingMah,
      finalRemainingMah: last.remainingMah,
      designCapacityMah: settings.designCapacityMah,
    });

    const estMah =
      first.remainingMah !== null && last.remainingMah !== null
        ? Number(Math.abs(last.remainingMah - first.remainingMah).toFixed(1))
        : null;

    const avgTemp =
      sessSamples.reduce((a, b) => a + b.tempC, 0) / Math.max(1, sessSamples.length);

    const compressed = compressSamples(sessSamples);
    const summary: BatterySessionSummary = {
      id: sessionId,
      type: targetType,
      startTs: first.ts,
      endTs: last.ts,
      initialPct: first.pct,
      finalPct: last.pct,
      pctChange: Number(Math.abs(last.pct - first.pct).toFixed(1)),
      initialRemainingMah: first.remainingMah,
      finalRemainingMah: last.remainingMah,
      estimatedMah: estMah,
      durationMs: Math.max(0, last.ts - first.ts),
      screenOnDurationMs: integrated.screenOnDurationMs,
      screenOffDurationMs: integrated.screenOffDurationMs,
      screenOnMah: estMah !== null && integrated.energyJ > 0 ? Number(((estMah * integrated.screenOnEnergyJ) / integrated.energyJ).toFixed(1)) : null,
      screenOffMah: estMah !== null && integrated.energyJ > 0 ? Number(((estMah * integrated.screenOffEnergyJ) / integrated.energyJ).toFixed(1)) : null,
      screenOnEnergyJ: integrated.screenOnEnergyJ,
      screenOffEnergyJ: integrated.screenOffEnergyJ,
      powerSource: last.powerSource,
      avgCurrentMa: integrated.avgCurrentMa,
      avgPowerW: integrated.avgPowerW,
      minPowerW: integrated.minPowerW,
      maxPowerW: integrated.maxPowerW,
      screenOnAvgPowerW: integrated.screenOnAvgPowerW,
      screenOnMinPowerW: integrated.screenOnMinPowerW,
      screenOnMaxPowerW: integrated.screenOnMaxPowerW,
      screenOffAvgPowerW: integrated.screenOffAvgPowerW,
      screenOffMinPowerW: integrated.screenOffMinPowerW,
      screenOffMaxPowerW: integrated.screenOffMaxPowerW,
      plateauExcludedMs: integrated.plateauExcludedMs,
      plateauConfidence: integrated.plateauConfidence,
      energyJ: integrated.energyJ,
      avgTempC: Number(avgTemp.toFixed(1)),
      sampleCount: sessSamples.length,
      gapCount: integrated.gapCount,
      totalGapMs: integrated.totalGapMs,
      capacityEligible: capCheck.eligible,
      capacityRejectionReason: capCheck.rejectionReason,
      estimatedCapacityMah: capCheck.estimatedCapacityMah,
      compressedProfileJson: JSON.stringify(compressed),
      quality: last.quality,
      isActive: true,
    };

    db.prepare(`
      INSERT OR REPLACE INTO battery_sessions (
        id, type, start_ts, end_ts, initial_pct, final_pct, pct_change,
        initial_remaining_mah, final_remaining_mah, estimated_mah, duration_ms,
        screen_on_duration_ms, screen_off_duration_ms, screen_on_mah, screen_off_mah,
        screen_on_energy_j, screen_off_energy_j, power_source, avg_current_ma,
        avg_power_w, min_power_w, max_power_w, screen_on_avg_power_w,
        screen_on_min_power_w, screen_on_max_power_w, screen_off_avg_power_w,
        screen_off_min_power_w, screen_off_max_power_w, plateau_excluded_ms,
        plateau_confidence, energy_j, avg_temp_c, sample_count, gap_count,
        total_gap_ms, capacity_eligible, capacity_rejection_reason,
        estimated_capacity_mah, compressed_profile_json, quality, is_active
      ) VALUES (
        ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?
      )
    `).run(
      summary.id,
      summary.type,
      summary.startTs,
      summary.endTs,
      summary.initialPct,
      summary.finalPct,
      summary.pctChange,
      summary.initialRemainingMah,
      summary.finalRemainingMah,
      summary.estimatedMah,
      summary.durationMs,
      summary.screenOnDurationMs,
      summary.screenOffDurationMs,
      summary.screenOnMah,
      summary.screenOffMah,
      summary.screenOnEnergyJ,
      summary.screenOffEnergyJ,
      summary.powerSource,
      summary.avgCurrentMa,
      summary.avgPowerW,
      summary.minPowerW,
      summary.maxPowerW,
      summary.screenOnAvgPowerW,
      summary.screenOnMinPowerW,
      summary.screenOnMaxPowerW,
      summary.screenOffAvgPowerW,
      summary.screenOffMinPowerW,
      summary.screenOffMaxPowerW,
      summary.plateauExcludedMs,
      summary.plateauConfidence,
      summary.energyJ,
      summary.avgTempC,
      summary.sampleCount,
      summary.gapCount,
      summary.totalGapMs,
      summary.capacityEligible ? 1 : 0,
      summary.capacityRejectionReason,
      summary.estimatedCapacityMah,
      summary.compressedProfileJson,
      summary.quality,
      summary.isActive ? 1 : 0,
    );

    setMeta(db, 'last_collection_ts', String(sample.ts));
    return { sessionId, activeSession: summary };
  });
}

export function getHealthSummaryFromDb(db: DatabaseSync, nowTs: number = Date.now()) {
  const settings = getSettings(db);
  const sessions = getBatterySessions(db, settings.installEpochTs, nowTs);
  return computeCapacityHealthSummary(sessions, settings.designCapacityMah, nowTs);
}
