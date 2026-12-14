import express from 'express';
import path from 'node:path';
import fs from 'node:fs';
import JSZip from 'jszip';
import { createServer as createViteServer } from 'vite';
import {
  createDefaultSettings,
  getAppIdentities,
  getBatterySessionById,
  getBatterySessions,
  getDailyAggregatesInRange,
  getDb,
  getHealthSummaryFromDb,
  getHourlyAggregatesInRange,
  getMeta,
  getSettings,
  getStorageStats,
  getUsbData,
  recordBatterySampleToDb,
  runAggregationAndCleanup,
  runInTransaction,
  saveSettings,
  setMeta,
} from './src/server/db';
import { seedInitialDataIfEmpty } from './src/server/seed';
import { buildAndroidProjectZip } from './src/server/androidSourceGenerator';
import {
  computeAppPowerAndCurrent,
  computeInstantPowerW,
  computeRemainingRuntimeSec,
  computeScreenOffBoundaryDischarge,
  reconcileBatteryAttribution,
} from './src/core/batteryPhysics';
import {
  getLocalDayBounds,
  resolvePresetRange,
  toLocalDateString,
} from './src/core/timeBoundaries';
import type { AppSettings, DatePreset, PowerSourceType } from './src/core/types';

async function startServer() {
  const db = getDb();
  seedInitialDataIfEmpty(db);

  const app = express();
  app.use(express.json({ limit: '10mb' }));

  // 1. Overview & Live Home Dashboard
  app.get('/api/overview', (req, res) => {
    const now = Date.now();
    const settings = getSettings(db);
    const todayStr = toLocalDateString(now);
    const { startTs, endTs } = resolvePresetRange('today', settings.installEpochTs, now);

    const apps = getAppIdentities(db);
    const appMap = new Map(apps.map((a) => [a.packageName, a]));

    // Combine permanently aggregated hourly records + any unaggregated today raw sessions
    const hourlyToday = getHourlyAggregatesInRange(db, startTs, endTs, settings.installEpochTs, now);
    const unaggRaw = db
      .prepare(
        `SELECT * FROM raw_foreground_sessions WHERE aggregated = 0 AND start_ts >= ? AND start_ts < ?`,
      )
      .all(Math.max(startTs, settings.installEpochTs), endTs) as Array<Record<string, unknown>>;

    const appTotals = new Map<
      string,
      {
        packageName: string;
        totalMs: number;
        onBatteryMs: number;
        sessions: number;
        mah: number;
        energyJ: number;
        wifiBytes: number;
        mobileBytes: number;
      }
    >();

    const addSlice = (
      pkg: string,
      totalMs: number,
      onBattMs: number,
      sessions: number,
      mah: number | null,
      energyJ: number | null,
      wifiBytes: number,
      mobileBytes: number,
    ) => {
      const cur = appTotals.get(pkg) ?? {
        packageName: pkg,
        totalMs: 0,
        onBatteryMs: 0,
        sessions: 0,
        mah: 0,
        energyJ: 0,
        wifiBytes: 0,
        mobileBytes: 0,
      };
      cur.totalMs += totalMs;
      cur.onBatteryMs += onBattMs;
      cur.sessions += sessions;
      cur.mah += mah ?? 0;
      cur.energyJ += energyJ ?? 0;
      cur.wifiBytes += wifiBytes;
      cur.mobileBytes += mobileBytes;
      appTotals.set(pkg, cur);
    };

    for (const h of hourlyToday) {
      if (h.localDate !== todayStr) continue;
      addSlice(
        h.packageName,
        h.totalForegroundMs,
        h.onBatteryForegroundMs,
        h.sessionCount,
        h.attributedMah,
        h.attributedEnergyJ,
        (h.wifiRxBytes ?? 0) + (h.wifiTxBytes ?? 0),
        (h.mobileRxBytes ?? 0) + (h.mobileTxBytes ?? 0),
      );
    }

    for (const r of unaggRaw) {
      const dur = Math.max(0, Number(r.end_ts) - Number(r.start_ts));
      const isChg = Number(r.is_charging) === 1;
      addSlice(
        String(r.package_name),
        dur,
        isChg ? 0 : dur,
        1,
        r.attributed_mah === null ? null : Number(r.attributed_mah),
        r.attributed_energy_j === null ? null : Number(r.attributed_energy_j),
        Number(r.wifi_rx_bytes ?? 0) + Number(r.wifi_tx_bytes ?? 0),
        Number(r.mobile_rx_bytes ?? 0) + Number(r.mobile_tx_bytes ?? 0),
      );
    }

    const totalFgMs = Array.from(appTotals.values()).reduce((a, b) => a + b.totalMs, 0);
    const totalOnBattMs = Array.from(appTotals.values()).reduce((a, b) => a + b.onBatteryMs, 0);
    const totalAppMah = Array.from(appTotals.values()).reduce((a, b) => a + b.mah, 0);
    const totalAppEnergyJ = Array.from(appTotals.values()).reduce((a, b) => a + b.energyJ, 0);
    const totalWifiBytes = Array.from(appTotals.values()).reduce((a, b) => a + b.wifiBytes, 0);
    const totalMobileBytes = Array.from(appTotals.values()).reduce((a, b) => a + b.mobileBytes, 0);
    const totalSessionsCount = Array.from(appTotals.values()).reduce((a, b) => a + b.sessions, 0);

    const topApps = Array.from(appTotals.values())
      .map((item) => {
        const meta = appMap.get(item.packageName);
        const { avgCurrentMa, avgPowerW } = computeAppPowerAndCurrent(
          item.mah,
          item.energyJ,
          item.onBatteryMs,
        );
        return {
          packageName: item.packageName,
          appName: meta?.appName ?? item.packageName,
          category: meta?.category ?? 'Other',
          isSystem: meta?.isSystem ?? false,
          iconBg: meta?.iconBg ?? '#334155',
          iconGlyph: meta?.iconGlyph ?? 'AP',
          foregroundMs: item.totalMs,
          onBatteryMs: item.onBatteryMs,
          sessions: item.sessions,
          attributedMah: Number(item.mah.toFixed(1)),
          energyJ: Number(item.energyJ.toFixed(1)),
          avgCurrentMa,
          avgPowerW,
          pctOfTotal: totalFgMs > 0 ? Number(((item.totalMs / totalFgMs) * 100).toFixed(1)) : 0,
        };
      })
      .filter((a) => settings.includeSystemApps || !a.isSystem)
      .sort((a, b) => b.foregroundMs - a.foregroundMs);

    const dailyAll = getDailyAggregatesInRange(
      db,
      toLocalDateString(settings.installEpochTs),
      todayStr,
      settings.installEpochTs,
      now,
    );
    const activeDays = Math.max(1, dailyAll.length);
    const totalHistoricalFg = dailyAll.reduce((a, b) => a + b.combinedForegroundMs, 0);
    const dailyAverageScreenOnMs = Math.round(totalHistoricalFg / activeDays);

    const sessions = getBatterySessions(db, settings.installEpochTs, now);
    const currentSession = sessions[0] ?? null;
    const todaySessions = sessions.filter((s) => s.startTs >= startTs && s.startTs <= endTs);
    const todayChargingCount = todaySessions.filter((s) => s.type === 'charging').length;
    const todayWholeDischargeMah = todaySessions
      .filter((s) => s.type === 'discharging')
      .reduce((a, b) => a + (b.estimatedMah ?? 0), 0);

    const screenOffTodayRows = db
      .prepare(
        `SELECT COALESCE(SUM(discharge_mah), 0) AS mah FROM raw_screen_off_intervals WHERE start_ts >= ? AND start_ts < ?`,
      )
      .get(startTs, endTs) as { mah: number };

    const reconciliation = reconcileBatteryAttribution({
      wholeDeviceDischargeMah: todayWholeDischargeMah > 0 ? todayWholeDischargeMah : null,
      appAttributedMah: totalAppMah,
      screenOffDischargeMah: Number(screenOffTodayRows.mah ?? 0),
    });

    const usbToday = db
      .prepare(`SELECT COUNT(*) AS c FROM usb_connection_events WHERE attach_ts >= ? AND attach_ts < ?`)
      .get(startTs, endTs) as { c: number };

    // Latest live battery reading
    const latestSampleRow = db
      .prepare(`SELECT * FROM raw_battery_samples ORDER BY ts DESC LIMIT 1`)
      .get() as Record<string, unknown> | undefined;

    const liveBattery = latestSampleRow
      ? {
          pct: Number(latestSampleRow.pct),
          remainingMah:
            latestSampleRow.remaining_mah === null ? null : Number(latestSampleRow.remaining_mah),
          currentMa: Number(latestSampleRow.current_ma),
          voltageV: Number(latestSampleRow.voltage_v),
          powerW: Number(latestSampleRow.power_w),
          tempC: Number(latestSampleRow.temp_c),
          isCharging: Number(latestSampleRow.is_charging) === 1,
          powerSource: String(latestSampleRow.power_source) as PowerSourceType,
          screenOn: Number(latestSampleRow.screen_on) === 1,
          ts: Number(latestSampleRow.ts),
          cycleCount: 142,
          quality: String(latestSampleRow.quality),
        }
      : {
          pct: currentSession?.finalPct ?? 78,
          remainingMah: currentSession?.finalRemainingMah ?? 3710,
          currentMa: currentSession ? (currentSession.type === 'charging' ? currentSession.avgCurrentMa : -currentSession.avgCurrentMa) : -420,
          voltageV: 3.92,
          powerW: currentSession?.avgPowerW ?? 1.65,
          tempC: currentSession?.avgTempC ?? 30.8,
          isCharging: currentSession?.type === 'charging',
          powerSource: (currentSession?.powerSource ?? 'BATTERY') as PowerSourceType,
          screenOn: true,
          ts: currentSession?.endTs ?? now,
          cycleCount: 142,
          quality: 'measured',
        };

    const { avgPowerW: allAppAvgPowerW } = computeAppPowerAndCurrent(
      totalAppMah,
      totalAppEnergyJ,
      totalOnBattMs,
    );
    const remainingScreenOnSec = computeRemainingRuntimeSec(
      liveBattery.remainingMah,
      liveBattery.voltageV,
      allAppAvgPowerW,
    );
    const activeTopApp = topApps[0] ?? null;
    const remainingCurrentAppSec = activeTopApp
      ? computeRemainingRuntimeSec(
          liveBattery.remainingMah,
          liveBattery.voltageV,
          activeTopApp.avgPowerW,
        )
      : null;
    const remainingDischargeSessionSec = currentSession
      ? computeRemainingRuntimeSec(
          liveBattery.remainingMah,
          liveBattery.voltageV,
          currentSession.avgPowerW,
        )
      : null;

    const health = getHealthSummaryFromDb(db, now);
    const storage = getStorageStats(db);

    // Intelligent Insights
    const insights: Array<{ category: string; title: string; detail: string; tone: 'cyan' | 'emerald' | 'amber' | 'rose' }> = [];
    if (topApps[0]) {
      insights.push({
        category: 'Usage',
        title: `Top Foreground App: ${topApps[0].appName}`,
        detail: `${topApps[0].pctOfTotal}% of today's screen-on time across ${topApps[0].sessions} foreground sessions.`,
        tone: 'cyan',
      });
    }
    const highestPowerApp = [...topApps].sort((a, b) => (b.avgPowerW ?? 0) - (a.avgPowerW ?? 0))[0];
    if (highestPowerApp && highestPowerApp.avgPowerW) {
      insights.push({
        category: 'Battery',
        title: `Highest Power Draw: ${highestPowerApp.appName}`,
        detail: `Averaging ${highestPowerApp.avgPowerW.toFixed(2)} W (${highestPowerApp.avgCurrentMa ?? 0} mA) on battery.`,
        tone: 'amber',
      });
    }
    if (health.combinedHealthPct !== null) {
      insights.push({
        category: 'Health',
        title: `Estimated Battery Health: ${health.combinedHealthPct}%`,
        detail: `Estimated ${health.combinedPrimaryMah} mAh vs ${health.designCapacityMah} mAh design capacity (${health.chargingPrimary.acceptedSessions + health.dischargingPrimary.acceptedSessions} qualified >=20pp sessions).`,
        tone: health.combinedHealthPct >= 85 ? 'emerald' : 'amber',
      });
    }
    const allowanceBytes = settings.monthlyDataAllowanceMb * 1024 * 1024;
    const monthRange = resolvePresetRange('this_month', settings.installEpochTs, now);
    const monthHourly = getHourlyAggregatesInRange(
      db,
      monthRange.startTs,
      monthRange.endTs,
      settings.installEpochTs,
      now,
    );
    const monthMobileBytes = monthHourly.reduce(
      (a, b) => a + (b.mobileRxBytes ?? 0) + (b.mobileTxBytes ?? 0),
      0,
    );
    const mobPct = allowanceBytes > 0 ? Math.round((monthMobileBytes / allowanceBytes) * 100) : 0;
    insights.push({
      category: 'Network',
      title: `Monthly Mobile Allowance: ${mobPct}% used`,
      detail: `${(monthMobileBytes / (1024 * 1024)).toFixed(1)} MB consumed of ${settings.monthlyDataAllowanceMb} MB monthly cap.`,
      tone: mobPct >= settings.mobileDataWarningPct ? 'rose' : 'cyan',
    });

    res.json({
      nowTs: now,
      todayDate: todayStr,
      settings,
      liveBattery,
      todayActivity: {
        screenOnMs: totalFgMs,
        combinedForegroundMs: totalFgMs,
        dailyAverageScreenOnMs,
        appsUsedCount: appTotals.size,
        totalSessionsCount,
        wholeDeviceDischargeMah: reconciliation.wholeDeviceDischargeMah,
        appAttributedDischargeMah: reconciliation.appAttributedMah,
        screenOffDischargeMah: reconciliation.screenOffDischargeMah,
        unallocatedDischargeMah: reconciliation.unallocatedDeviceMah,
        reconciliationAdjustmentMah: reconciliation.reconciliationAdjustmentMah,
        totalEnergyJ: Number(totalAppEnergyJ.toFixed(1)),
        chargingSessionsCount: todayChargingCount,
        totalNetworkBytes: totalWifiBytes + totalMobileBytes,
        wifiBytes: totalWifiBytes,
        mobileBytes: totalMobileBytes,
        usbConnectionsCount: Number(usbToday.c),
      },
      topApps: topApps.slice(0, 6),
      allTodayApps: topApps,
      currentSession,
      predictions: {
        remainingScreenOnSec,
        remainingCurrentAppSec,
        remainingDischargeSessionSec,
        allAppAvgPowerW,
        basis: allAppAvgPowerW ? 'estimated' : 'unavailable',
      },
      monitoringStatus: {
        appForeground: settings.monitoringEnabled.appForeground ? 'active' : 'inactive',
        screenTime: settings.monitoringEnabled.screenTime ? 'active' : 'inactive',
        battery: settings.monitoringEnabled.battery ? 'active' : 'inactive',
        network: settings.monitoringEnabled.network ? 'active' : 'inactive',
        usb: settings.monitoringEnabled.usb ? 'active' : 'inactive',
        backgroundServices: settings.monitoringEnabled.autoRecovery ? 'active' : 'inactive',
        lastSuccessfulCollectionTs: Number(getMeta(db, 'last_collection_ts') ?? now),
      },
      health,
      storage,
      insights,
    });
  });

  // 2. Usage & Screen-Time Analytics + Hierarchical Drill-down + 24h Hourly Profile
  app.get('/api/usage', (req, res) => {
    const now = Date.now();
    const settings = getSettings(db);
    const preset = (String(req.query.preset || 'last_7_days') as DatePreset);
    const customStart = req.query.startDate ? String(req.query.startDate) : undefined;
    const customEnd = req.query.endDate ? String(req.query.endDate) : undefined;
    const includeSystem =
      req.query.includeSystem !== undefined
        ? req.query.includeSystem === 'true'
        : settings.includeSystemApps;
    const sortBy = String(req.query.sortBy || 'foreground');
    const search = String(req.query.search || '').trim().toLowerCase();
    const selectedDate = req.query.selectedDate
      ? String(req.query.selectedDate)
      : toLocalDateString(now);

    const range = resolvePresetRange(preset, settings.installEpochTs, now, customStart, customEnd);
    const hourly = getHourlyAggregatesInRange(
      db,
      range.startTs,
      range.endTs,
      settings.installEpochTs,
      now,
    );
    const daily = getDailyAggregatesInRange(
      db,
      range.startDate,
      range.endDate,
      settings.installEpochTs,
      now,
    );

    const apps = getAppIdentities(db);
    const appMap = new Map(apps.map((a) => [a.packageName, a]));

    const byApp = new Map<
      string,
      {
        packageName: string;
        totalForegroundMs: number;
        onBatteryMs: number;
        chargingMs: number;
        sessions: number;
        attributedMah: number;
        attributedEnergyJ: number;
        wifiBytes: number;
        mobileBytes: number;
      }
    >();

    for (const h of hourly) {
      const cur = byApp.get(h.packageName) ?? {
        packageName: h.packageName,
        totalForegroundMs: 0,
        onBatteryMs: 0,
        chargingMs: 0,
        sessions: 0,
        attributedMah: 0,
        attributedEnergyJ: 0,
        wifiBytes: 0,
        mobileBytes: 0,
      };
      cur.totalForegroundMs += h.totalForegroundMs;
      cur.onBatteryMs += h.onBatteryForegroundMs;
      cur.chargingMs += h.chargingForegroundMs;
      cur.sessions += h.sessionCount;
      cur.attributedMah += h.attributedMah ?? 0;
      cur.attributedEnergyJ += h.attributedEnergyJ ?? 0;
      cur.wifiBytes += (h.wifiRxBytes ?? 0) + (h.wifiTxBytes ?? 0);
      cur.mobileBytes += (h.mobileRxBytes ?? 0) + (h.mobileTxBytes ?? 0);
      byApp.set(h.packageName, cur);
    }

    const totalFgAll = Array.from(byApp.values()).reduce((a, b) => a + b.totalForegroundMs, 0);

    let appRows = Array.from(byApp.values())
      .map((item) => {
        const meta = appMap.get(item.packageName);
        const { avgCurrentMa, avgPowerW } = computeAppPowerAndCurrent(
          item.attributedMah,
          item.attributedEnergyJ,
          item.onBatteryMs,
        );
        const totalNetworkBytes = item.wifiBytes + item.mobileBytes;
        return {
          packageName: item.packageName,
          appName: meta?.appName ?? item.packageName,
          category: meta?.category ?? 'Other',
          isSystem: meta?.isSystem ?? false,
          iconBg: meta?.iconBg ?? '#334155',
          iconGlyph: meta?.iconGlyph ?? 'AP',
          totalForegroundMs: item.totalForegroundMs,
          onBatteryMs: item.onBatteryMs,
          chargingMs: item.chargingMs,
          sessions: item.sessions,
          avgSessionMs: item.sessions > 0 ? Math.round(item.totalForegroundMs / item.sessions) : 0,
          attributedMah: Number(item.attributedMah.toFixed(1)),
          energyJ: Number(item.attributedEnergyJ.toFixed(1)),
          avgCurrentMa,
          avgPowerW,
          wifiBytes: item.wifiBytes,
          mobileBytes: item.mobileBytes,
          totalNetworkBytes,
          pctOfTotal: totalFgAll > 0 ? Number(((item.totalForegroundMs / totalFgAll) * 100).toFixed(1)) : 0,
        };
      })
      .filter((a) => includeSystem || !a.isSystem)
      .filter(
        (a) =>
          !search ||
          a.appName.toLowerCase().includes(search) ||
          a.packageName.toLowerCase().includes(search),
      );

    appRows = appRows.sort((a, b) => {
      switch (sortBy) {
        case 'battery':
          return b.attributedMah - a.attributedMah;
        case 'energy':
          return b.energyJ - a.energyJ;
        case 'power':
          return (b.avgPowerW ?? 0) - (a.avgPowerW ?? 0);
        case 'sessions':
          return b.sessions - a.sessions;
        case 'network':
          return b.totalNetworkBytes - a.totalNetworkBytes;
        case 'foreground':
        default:
          return b.totalForegroundMs - a.totalForegroundMs;
      }
    });

    // 24-hour usage profile for `selectedDate` + historical hourly averages across all recorded days
    const safeDate =
      selectedDate > toLocalDateString(now)
        ? toLocalDateString(now)
        : selectedDate < toLocalDateString(settings.installEpochTs)
        ? toLocalDateString(settings.installEpochTs)
        : selectedDate;
    const dayBounds = getLocalDayBounds(safeDate);
    const dayHourly = getHourlyAggregatesInRange(
      db,
      dayBounds.startTs,
      dayBounds.endTs,
      settings.installEpochTs,
      now,
    );
    const lifetimeHourly = getHourlyAggregatesInRange(
      db,
      settings.installEpochTs,
      now,
      settings.installEpochTs,
      now,
    );

    const dayHourTotals = new Array<number>(24).fill(0);
    for (const h of dayHourly) {
      if (h.localDate === safeDate && h.localHour >= 0 && h.localHour < 24) {
        dayHourTotals[h.localHour] += h.totalForegroundMs;
      }
    }
    const dayTotalMs = dayHourTotals.reduce((a, b) => a + b, 0);

    const histHourSums = new Array<number>(24).fill(0);
    const histDaySet = new Set<string>();
    for (const h of lifetimeHourly) {
      histDaySet.add(h.localDate);
      if (h.localHour >= 0 && h.localHour < 24) {
        histHourSums[h.localHour] += h.totalForegroundMs;
      }
    }
    const histDays = Math.max(1, histDaySet.size);
    const maxHourMs = Math.max(1, ...dayHourTotals);

    const hourlyProfile = dayHourTotals.map((ms, hour) => ({
      hour,
      label: `${String(hour).padStart(2, '0')}:00`,
      actualMs: ms,
      pctOfDay: dayTotalMs > 0 ? Number(((ms / dayTotalMs) * 100).toFixed(1)) : 0,
      historicalAvgMs: Math.round(histHourSums[hour] / histDays),
      intensity: Number((ms / maxHourMs).toFixed(2)),
    }));

    // Hierarchical summary structure: Years -> Months -> Days (lazy slices from daily_aggregates)
    const allDaily = getDailyAggregatesInRange(
      db,
      toLocalDateString(settings.installEpochTs),
      toLocalDateString(now),
      settings.installEpochTs,
      now,
    );

    const totalScreenOnMs = daily.reduce((a, b) => a + b.screenOnMs, 0);
    const activeDaysCount = daily.filter((d) => d.screenOnMs > 0).length;

    res.json({
      range,
      selectedDate: safeDate,
      summary: {
        totalScreenOnMs,
        dailyAverageScreenOnMs: activeDaysCount > 0 ? Math.round(totalScreenOnMs / activeDaysCount) : 0,
        activeDaysCount,
        combinedForegroundMs: totalFgAll,
        appsUsedCount: appRows.length,
        totalSessions: appRows.reduce((a, b) => a + b.sessions, 0),
      },
      apps: appRows,
      dailyTrend: daily,
      hourlyProfile,
      availableDates: allDaily.map((d) => d.localDate),
    });
  });

  // 3. Individual Application Detail
  app.get('/api/usage/app/:packageName', (req, res) => {
    const now = Date.now();
    const settings = getSettings(db);
    const pkg = decodeURIComponent(req.params.packageName);
    const appMeta = getAppIdentities(db).find((a) => a.packageName === pkg);
    if (!appMeta) {
      res.status(404).json({ error: 'Application not found' });
      return;
    }

    const hourly = getHourlyAggregatesInRange(
      db,
      settings.installEpochTs,
      now,
      settings.installEpochTs,
      now,
    ).filter((h) => h.packageName === pkg);

    const allHourlyTotalMs = getHourlyAggregatesInRange(
      db,
      settings.installEpochTs,
      now,
      settings.installEpochTs,
      now,
    ).reduce((a, b) => a + b.totalForegroundMs, 0);

    let totalFgMs = 0;
    let onBatteryMs = 0;
    let chargingMs = 0;
    let sessions = 0;
    let attrMah = 0;
    let attrEnergyJ = 0;
    let wifiRx = 0;
    let wifiTx = 0;
    let mobRx = 0;
    let mobTx = 0;

    const byDay = new Map<
      string,
      {
        localDate: string;
        totalForegroundMs: number;
        onBatteryMs: number;
        sessions: number;
        attributedMah: number;
        energyJ: number;
        wifiBytes: number;
        mobileBytes: number;
      }
    >();
    const byMonth = new Map<string, { month: string; totalForegroundMs: number; attributedMah: number; networkBytes: number }>();
    const byYear = new Map<string, { year: string; totalForegroundMs: number; attributedMah: number; networkBytes: number }>();

    for (const h of hourly) {
      totalFgMs += h.totalForegroundMs;
      onBatteryMs += h.onBatteryForegroundMs;
      chargingMs += h.chargingForegroundMs;
      sessions += h.sessionCount;
      attrMah += h.attributedMah ?? 0;
      attrEnergyJ += h.attributedEnergyJ ?? 0;
      wifiRx += h.wifiRxBytes ?? 0;
      wifiTx += h.wifiTxBytes ?? 0;
      mobRx += h.mobileRxBytes ?? 0;
      mobTx += h.mobileTxBytes ?? 0;

      const dEntry = byDay.get(h.localDate) ?? {
        localDate: h.localDate,
        totalForegroundMs: 0,
        onBatteryMs: 0,
        sessions: 0,
        attributedMah: 0,
        energyJ: 0,
        wifiBytes: 0,
        mobileBytes: 0,
      };
      dEntry.totalForegroundMs += h.totalForegroundMs;
      dEntry.onBatteryMs += h.onBatteryForegroundMs;
      dEntry.sessions += h.sessionCount;
      dEntry.attributedMah += h.attributedMah ?? 0;
      dEntry.energyJ += h.attributedEnergyJ ?? 0;
      dEntry.wifiBytes += (h.wifiRxBytes ?? 0) + (h.wifiTxBytes ?? 0);
      dEntry.mobileBytes += (h.mobileRxBytes ?? 0) + (h.mobileTxBytes ?? 0);
      byDay.set(h.localDate, dEntry);

      const mKey = h.localDate.slice(0, 7);
      const mEntry = byMonth.get(mKey) ?? { month: mKey, totalForegroundMs: 0, attributedMah: 0, networkBytes: 0 };
      mEntry.totalForegroundMs += h.totalForegroundMs;
      mEntry.attributedMah += h.attributedMah ?? 0;
      mEntry.networkBytes += (h.wifiRxBytes ?? 0) + (h.wifiTxBytes ?? 0) + (h.mobileRxBytes ?? 0) + (h.mobileTxBytes ?? 0);
      byMonth.set(mKey, mEntry);

      const yKey = h.localDate.slice(0, 4);
      const yEntry = byYear.get(yKey) ?? { year: yKey, totalForegroundMs: 0, attributedMah: 0, networkBytes: 0 };
      yEntry.totalForegroundMs += h.totalForegroundMs;
      yEntry.attributedMah += h.attributedMah ?? 0;
      yEntry.networkBytes += (h.wifiRxBytes ?? 0) + (h.wifiTxBytes ?? 0) + (h.mobileRxBytes ?? 0) + (h.mobileTxBytes ?? 0);
      byYear.set(yKey, yEntry);
    }

    const { avgCurrentMa, avgPowerW } = computeAppPowerAndCurrent(attrMah, attrEnergyJ, onBatteryMs);

    res.json({
      app: appMeta,
      overview: {
        totalForegroundMs: totalFgMs,
        onBatteryMs,
        chargingMs,
        sessions,
        avgSessionMs: sessions > 0 ? Math.round(totalFgMs / sessions) : 0,
        pctOfCombinedUsage: allHourlyTotalMs > 0 ? Number(((totalFgMs / allHourlyTotalMs) * 100).toFixed(1)) : 0,
      },
      battery: {
        attributedMah: Number(attrMah.toFixed(1)),
        estimatedEnergyJ: Number(attrEnergyJ.toFixed(1)),
        avgCurrentMa,
        avgPowerW,
        onBatteryAttributionMs: onBatteryMs,
      },
      network: {
        wifiRxBytes: wifiRx,
        wifiTxBytes: wifiTx,
        wifiTotalBytes: wifiRx + wifiTx,
        mobileRxBytes: mobRx,
        mobileTxBytes: mobTx,
        mobileTotalBytes: mobRx + mobTx,
        totalDownloadedBytes: wifiRx + mobRx,
        totalUploadedBytes: wifiTx + mobTx,
        totalNetworkBytes: wifiRx + wifiTx + mobRx + mobTx,
      },
      history: {
        hourly: hourly.slice(-48),
        daily: Array.from(byDay.values()).sort((a, b) => b.localDate.localeCompare(a.localDate)),
        monthly: Array.from(byMonth.values()).sort((a, b) => b.month.localeCompare(a.month)),
        yearly: Array.from(byYear.values()).sort((a, b) => b.year.localeCompare(a.year)),
      },
    });
  });

  // 4. Battery & Health Endpoints
  app.get('/api/battery', (_req, res) => {
    const now = Date.now();
    const settings = getSettings(db);
    const sessions = getBatterySessions(db, settings.installEpochTs, now);
    const health = getHealthSummaryFromDb(db, now);
    const screenOffIntervals = db
      .prepare(
        `SELECT * FROM raw_screen_off_intervals WHERE start_ts >= ? ORDER BY start_ts DESC LIMIT 30`,
      )
      .all(settings.installEpochTs);

    res.json({
      settings,
      health,
      sessions,
      screenOffIntervals,
    });
  });

  app.get('/api/battery/session/:id', (req, res) => {
    const id = String(req.params.id);
    const session = getBatterySessionById(db, id);
    if (!session) {
      res.status(404).json({ error: 'Battery session not found' });
      return;
    }

    const rawSamples = db
      .prepare(`SELECT * FROM raw_battery_samples WHERE session_id = ? ORDER BY ts ASC`)
      .all(id) as Array<Record<string, unknown>>;

    const compressed = JSON.parse(session.compressedProfileJson || '[]');

    res.json({
      session,
      rawSamplesAvailable: rawSamples.length > 0,
      samples:
        rawSamples.length > 0
          ? rawSamples.map((r) => ({
              ts: Number(r.ts),
              pct: Number(r.pct),
              remainingMah: r.remaining_mah === null ? null : Number(r.remaining_mah),
              currentMa: Number(r.current_ma),
              voltageV: Number(r.voltage_v),
              powerW: Number(r.power_w),
              tempC: Number(r.temp_c),
              isCharging: Number(r.is_charging) === 1,
              powerSource: String(r.power_source),
              screenOn: Number(r.screen_on) === 1,
              quality: String(r.quality),
            }))
          : compressed,
      compressedProfile: compressed,
    });
  });

  app.post('/api/battery/sample', (req, res) => {
    const body = req.body ?? {};
    const now = Date.now();
    const pct = Number(body.pct ?? 75);
    const remainingMah =
      body.remainingMah === null || body.remainingMah === undefined
        ? null
        : Number(body.remainingMah);
    const currentMa = Number(body.currentMa ?? -420);
    const voltageV = Number(body.voltageV ?? 3.92);
    const powerW = Number(computeInstantPowerW(voltageV, currentMa).toFixed(3));
    const tempC = Number(body.tempC ?? 31.0);
    const isCharging = Boolean(body.isCharging);
    const powerSource = (body.powerSource || (isCharging ? 'AC' : 'BATTERY')) as PowerSourceType;
    const screenOn = body.screenOn !== undefined ? Boolean(body.screenOn) : true;
    const quality = (body.quality || 'measured') as 'measured' | 'estimated';

    const result = recordBatterySampleToDb(db, {
      ts: now,
      pct,
      remainingMah,
      currentMa,
      voltageV,
      powerW,
      tempC,
      isCharging,
      powerSource,
      screenOn,
      quality,
    });
    res.json(result);
  });

  app.post('/api/battery/screen-transition', (req, res) => {
    const now = Date.now();
    const {
      startTs,
      endTs,
      remainingBeforeMah,
      remainingAfterMah,
      pctBefore,
      pctAfter,
      hadChargingInterruption,
    } = req.body ?? {};

    const calc = computeScreenOffBoundaryDischarge({
      remainingBeforeMah:
        remainingBeforeMah === null || remainingBeforeMah === undefined
          ? null
          : Number(remainingBeforeMah),
      remainingAfterMah:
        remainingAfterMah === null || remainingAfterMah === undefined
          ? null
          : Number(remainingAfterMah),
      pctBefore: pctBefore === null || pctBefore === undefined ? null : Number(pctBefore),
      pctAfter: pctAfter === null || pctAfter === undefined ? null : Number(pctAfter),
      hadChargingInterruption: Boolean(hadChargingInterruption),
    });

    const id = `so_live_${now}`;
    db.prepare(`
      INSERT INTO raw_screen_off_intervals (
        id, start_ts, end_ts, remaining_before_mah, remaining_after_mah,
        pct_before, pct_after, had_charging_interruption, discharge_mah,
        energy_j, quality, aggregated
      ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)
    `).run(
      id,
      Number(startTs ?? now - 60_000),
      Number(endTs ?? now),
      remainingBeforeMah ?? null,
      remainingAfterMah ?? null,
      pctBefore ?? null,
      pctAfter ?? null,
      hadChargingInterruption ? 1 : 0,
      calc.dischargeMah,
      calc.energyJ,
      calc.quality,
    );

    res.json({ id, ...calc });
  });

  // 5. Network Analytics
  app.get('/api/network', (req, res) => {
    const now = Date.now();
    const settings = getSettings(db);
    const preset = String(req.query.preset || 'last_7_days') as DatePreset;
    const includeSystem =
      req.query.includeSystem !== undefined
        ? req.query.includeSystem === 'true'
        : settings.includeSystemApps;
    const sortBy = String(req.query.sortBy || 'total');
    const customStart = req.query.startDate ? String(req.query.startDate) : undefined;
    const customEnd = req.query.endDate ? String(req.query.endDate) : undefined;

    const range = resolvePresetRange(preset, settings.installEpochTs, now, customStart, customEnd);
    const hourly = getHourlyAggregatesInRange(
      db,
      range.startTs,
      range.endTs,
      settings.installEpochTs,
      now,
    );
    const daily = getDailyAggregatesInRange(
      db,
      range.startDate,
      range.endDate,
      settings.installEpochTs,
      now,
    );

    const apps = getAppIdentities(db);
    const appMap = new Map(apps.map((a) => [a.packageName, a]));
    const perApp = new Map<
      string,
      {
        packageName: string;
        wifiRx: number;
        wifiTx: number;
        mobileRx: number;
        mobileTx: number;
      }
    >();

    let wifiRx = 0;
    let wifiTx = 0;
    let mobileRx = 0;
    let mobileTx = 0;

    for (const h of hourly) {
      const wrx = h.wifiRxBytes ?? 0;
      const wtx = h.wifiTxBytes ?? 0;
      const mrx = h.mobileRxBytes ?? 0;
      const mtx = h.mobileTxBytes ?? 0;
      wifiRx += wrx;
      wifiTx += wtx;
      mobileRx += mrx;
      mobileTx += mtx;

      const cur = perApp.get(h.packageName) ?? {
        packageName: h.packageName,
        wifiRx: 0,
        wifiTx: 0,
        mobileRx: 0,
        mobileTx: 0,
      };
      cur.wifiRx += wrx;
      cur.wifiTx += wtx;
      cur.mobileRx += mrx;
      cur.mobileTx += mtx;
      perApp.set(h.packageName, cur);
    }

    const appRows = Array.from(perApp.values())
      .map((item) => {
        const meta = appMap.get(item.packageName);
        const downloadedBytes = item.wifiRx + item.mobileRx;
        const uploadedBytes = item.wifiTx + item.mobileTx;
        const wifiTotalBytes = item.wifiRx + item.wifiTx;
        const mobileTotalBytes = item.mobileRx + item.mobileTx;
        return {
          packageName: item.packageName,
          appName: meta?.appName ?? item.packageName,
          isSystem: meta?.isSystem ?? false,
          iconBg: meta?.iconBg ?? '#334155',
          iconGlyph: meta?.iconGlyph ?? 'AP',
          wifiRxBytes: item.wifiRx,
          wifiTxBytes: item.wifiTx,
          wifiTotalBytes,
          mobileRxBytes: item.mobileRx,
          mobileTxBytes: item.mobileTx,
          mobileTotalBytes,
          downloadedBytes,
          uploadedBytes,
          totalBytes: downloadedBytes + uploadedBytes,
        };
      })
      .filter((a) => includeSystem || !a.isSystem)
      .sort((a, b) => {
        switch (sortBy) {
          case 'download':
            return b.downloadedBytes - a.downloadedBytes;
          case 'upload':
            return b.uploadedBytes - a.uploadedBytes;
          case 'wifi':
            return b.wifiTotalBytes - a.wifiTotalBytes;
          case 'mobile':
            return b.mobileTotalBytes - a.mobileTotalBytes;
          case 'total':
          default:
            return b.totalBytes - a.totalBytes;
        }
      });

    // Monthly billing cycle mobile consumption
    const monthRange = resolvePresetRange('this_month', settings.installEpochTs, now);
    const monthHourly = getHourlyAggregatesInRange(
      db,
      monthRange.startTs,
      monthRange.endTs,
      settings.installEpochTs,
      now,
    );
    const billingMobileBytes = monthHourly.reduce(
      (a, b) => a + (b.mobileRxBytes ?? 0) + (b.mobileTxBytes ?? 0),
      0,
    );

    res.json({
      range,
      totals: {
        wifiRxBytes: wifiRx,
        wifiTxBytes: wifiTx,
        wifiTotalBytes: wifiRx + wifiTx,
        mobileRxBytes: mobileRx,
        mobileTxBytes: mobileTx,
        mobileTotalBytes: mobileRx + mobileTx,
        downloadedBytes: wifiRx + mobileRx,
        uploadedBytes: wifiTx + mobileTx,
        combinedBytes: wifiRx + wifiTx + mobileRx + mobileTx,
      },
      billingCycle: {
        allowanceMb: settings.monthlyDataAllowanceMb,
        usedMb: Number((billingMobileBytes / (1024 * 1024)).toFixed(2)),
        remainingMb: Math.max(
          0,
          Number((settings.monthlyDataAllowanceMb - billingMobileBytes / (1024 * 1024)).toFixed(2)),
        ),
        startDay: settings.billingCycleStartDay,
        warningPct: settings.mobileDataWarningPct,
      },
      dailyComparison: daily.map((d) => ({
        localDate: d.localDate,
        wifiBytes: (d.wifiRxBytes ?? 0) + (d.wifiTxBytes ?? 0),
        mobileBytes: (d.mobileRxBytes ?? 0) + (d.mobileTxBytes ?? 0),
      })),
      apps: appRows,
    });
  });

  // 6. USB Peripherals & External Power Charging History (independent systems)
  app.get('/api/devices', (req, res) => {
    const now = Date.now();
    const settings = getSettings(db);
    const period = String(req.query.period || 'lifetime') as DatePreset;
    const range = resolvePresetRange(period, settings.installEpochTs, now);
    const allUsb = getUsbData(db);
    const periodUsb = getUsbData(db, range.startTs, range.endTs);

    const todayRange = resolvePresetRange('today', settings.installEpochTs, now);
    const weekRange = resolvePresetRange('this_week', settings.installEpochTs, now);
    const monthRange = resolvePresetRange('this_month', settings.installEpochTs, now);

    const countSince = (start: number) =>
      allUsb.events.filter((e) => e.attachTs >= start && e.attachTs <= now).length;

    const chargingSessions = getBatterySessions(db, settings.installEpochTs, now).filter(
      (s) => s.type === 'charging',
    );

    res.json({
      period,
      usbSummary: {
        insertionsToday: countSince(todayRange.startTs),
        insertionsWeek: countSince(weekRange.startTs),
        insertionsMonth: countSince(monthRange.startTs),
        insertionsLifetime: allUsb.events.length,
        connectedNow: allUsb.devices.filter((d) => d.isConnected).length,
        uniqueModels: allUsb.devices.length,
      },
      devices: allUsb.devices.map((dev) => {
        const devEvents = allUsb.events.filter((e) => e.deviceKey === dev.deviceKey);
        const durToday = devEvents
          .filter((e) => e.attachTs >= todayRange.startTs)
          .reduce((a, b) => a + b.durationMs, 0);
        const durMonth = devEvents
          .filter((e) => e.attachTs >= monthRange.startTs)
          .reduce((a, b) => a + b.durationMs, 0);
        const durLifetime = devEvents.reduce((a, b) => a + b.durationMs, 0);
        return {
          ...dev,
          durationTodayMs: durToday,
          durationMonthMs: durMonth,
          durationLifetimeMs: durLifetime,
        };
      }),
      events: periodUsb.events,
      chargingHistory: chargingSessions,
    });
  });

  app.post('/api/devices/usb-event', (req, res) => {
    const now = Date.now();
    const { action, deviceKey, name, vendorId, productId, serialFingerprint, category } =
      req.body ?? {};
    const key = String(deviceKey || `usb_${vendorId || '0000'}_${productId || '0000'}`);

    if (action === 'attach') {
      const existing = db.prepare(`SELECT * FROM usb_devices WHERE device_key = ?`).get(key) as
        | Record<string, unknown>
        | undefined;
      const insertions = existing ? Number(existing.insertions_count) + 1 : 1;
      db.prepare(`
        INSERT OR REPLACE INTO usb_devices (
          device_key, name, vendor_id, product_id, serial_fingerprint,
          identity_confidence, category, insertions_count, last_connected_ts, is_connected
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 1)
      `).run(
        key,
        String(name || 'USB Peripheral'),
        String(vendorId || '0x1D6B'),
        String(productId || '0x0002'),
        serialFingerprint ? String(serialFingerprint) : null,
        serialFingerprint ? 'serial_verified' : 'path_and_vid_pid',
        String(category || 'Generic USB'),
        insertions,
        now,
      );
      const evId = `uev_live_${now}`;
      db.prepare(`
        INSERT INTO usb_connection_events (
          id, device_key, device_name, vendor_id, product_id, category,
          attach_ts, detach_ts, duration_ms, detach_method
        ) VALUES (?, ?, ?, ?, ?, ?, ?, NULL, 0, 'active')
      `).run(
        evId,
        key,
        String(name || 'USB Peripheral'),
        String(vendorId || '0x1D6B'),
        String(productId || '0x0002'),
        String(category || 'Generic USB'),
        now,
      );
      res.json({ ok: true, id: evId });
      return;
    }

    if (action === 'detach') {
      db.prepare(`UPDATE usb_devices SET is_connected = 0 WHERE device_key = ?`).run(key);
      const activeEv = db
        .prepare(
          `SELECT * FROM usb_connection_events WHERE device_key = ? AND detach_ts IS NULL ORDER BY attach_ts DESC LIMIT 1`,
        )
        .get(key) as Record<string, unknown> | undefined;
      if (activeEv) {
        const dur = Math.max(0, now - Number(activeEv.attach_ts));
        db.prepare(
          `UPDATE usb_connection_events SET detach_ts = ?, duration_ms = ?, detach_method = 'observed' WHERE id = ?`,
        ).run(now, dur, String(activeEv.id));
      }
      res.json({ ok: true });
      return;
    }

    res.status(400).json({ error: 'Invalid action' });
  });

  // 7. Settings, Aggregation, Cleanup & Selective Deletion
  app.post('/api/settings', (req, res) => {
    const current = getSettings(db);
    const patch = req.body as Partial<AppSettings>;
    const updated: AppSettings = {
      ...current,
      ...patch,
      notifications: { ...current.notifications, ...(patch.notifications ?? {}) },
      monitoringEnabled: { ...current.monitoringEnabled, ...(patch.monitoringEnabled ?? {}) },
      floatingTimerConfig: { ...current.floatingTimerConfig, ...(patch.floatingTimerConfig ?? {}) },
      floatingInfoConfig: { ...current.floatingInfoConfig, ...(patch.floatingInfoConfig ?? {}) },
    };
    saveSettings(db, updated);
    res.json({ settings: updated, health: getHealthSummaryFromDb(db) });
  });

  app.post('/api/storage/aggregate-cleanup', (_req, res) => {
    const result = runAggregationAndCleanup(db, Date.now());
    const storage = getStorageStats(db);
    res.json({ result, storage });
  });

  app.post('/api/storage/delete', (req, res) => {
    const { scope, startDate, endDate } = req.body ?? {};
    const hasDates = Boolean(startDate && endDate);
    const startTs = hasDates ? getLocalDayBounds(String(startDate)).startTs : 0;
    const endTs = hasDates ? getLocalDayBounds(String(endDate)).endTs : Number.MAX_SAFE_INTEGER;

    runInTransaction(db, () => {
      switch (scope) {
        case 'usage':
        case 'screentime': {
          if (hasDates) {
            db.prepare(`DELETE FROM raw_foreground_sessions WHERE start_ts >= ? AND start_ts < ?`).run(
              startTs,
              endTs,
            );
            db.prepare(`DELETE FROM hourly_app_aggregates WHERE local_date >= ? AND local_date <= ?`).run(
              startDate,
              endDate,
            );
            db.prepare(`DELETE FROM daily_aggregates WHERE local_date >= ? AND local_date <= ?`).run(
              startDate,
              endDate,
            );
          } else {
            db.exec(`DELETE FROM raw_foreground_sessions; DELETE FROM hourly_app_aggregates; DELETE FROM daily_aggregates;`);
          }
          break;
        }
        case 'battery': {
          db.prepare(
            `DELETE FROM raw_battery_samples WHERE ts >= ? AND ts < ? AND session_id IN (SELECT id FROM battery_sessions WHERE type = 'discharging')`,
          ).run(startTs, endTs);
          db.prepare(
            `DELETE FROM battery_sessions WHERE type = 'discharging' AND start_ts >= ? AND start_ts < ?`,
          ).run(startTs, endTs);
          db.prepare(`DELETE FROM raw_screen_off_intervals WHERE start_ts >= ? AND start_ts < ?`).run(
            startTs,
            endTs,
          );
          break;
        }
        case 'health': {
          db.exec(
            `UPDATE battery_sessions SET capacity_eligible = 0, estimated_capacity_mah = NULL, capacity_rejection_reason = 'cleared_by_user';`,
          );
          break;
        }
        case 'network': {
          if (hasDates) {
            db.prepare(
              `UPDATE hourly_app_aggregates SET wifi_rx_bytes = NULL, wifi_tx_bytes = NULL, mobile_rx_bytes = NULL, mobile_tx_bytes = NULL WHERE local_date >= ? AND local_date <= ?`,
            ).run(startDate, endDate);
            db.prepare(
              `UPDATE daily_aggregates SET wifi_rx_bytes = NULL, wifi_tx_bytes = NULL, mobile_rx_bytes = NULL, mobile_tx_bytes = NULL WHERE local_date >= ? AND local_date <= ?`,
            ).run(startDate, endDate);
          } else {
            db.exec(
              `UPDATE hourly_app_aggregates SET wifi_rx_bytes = NULL, wifi_tx_bytes = NULL, mobile_rx_bytes = NULL, mobile_tx_bytes = NULL;
               UPDATE daily_aggregates SET wifi_rx_bytes = NULL, wifi_tx_bytes = NULL, mobile_rx_bytes = NULL, mobile_tx_bytes = NULL;`,
            );
          }
          break;
        }
        case 'usb': {
          if (hasDates) {
            db.prepare(`DELETE FROM usb_connection_events WHERE attach_ts >= ? AND attach_ts < ?`).run(
              startTs,
              endTs,
            );
          } else {
            db.exec(`DELETE FROM usb_connection_events; DELETE FROM usb_devices;`);
          }
          break;
        }
        case 'charging': {
          db.prepare(
            `DELETE FROM raw_battery_samples WHERE ts >= ? AND ts < ? AND session_id IN (SELECT id FROM battery_sessions WHERE type = 'charging')`,
          ).run(startTs, endTs);
          db.prepare(
            `DELETE FROM battery_sessions WHERE type = 'charging' AND start_ts >= ? AND start_ts < ?`,
          ).run(startTs, endTs);
          break;
        }
        case 'all': {
          db.exec(`
            DELETE FROM raw_foreground_sessions;
            DELETE FROM raw_screen_off_intervals;
            DELETE FROM raw_battery_samples;
            DELETE FROM hourly_app_aggregates;
            DELETE FROM daily_aggregates;
            DELETE FROM battery_sessions;
            DELETE FROM usb_connection_events;
            DELETE FROM usb_devices;
          `);
          break;
        }
      }
    });

    res.json({ ok: true, storage: getStorageStats(db) });
  });

  app.post('/api/storage/fresh-install-reset', (_req, res) => {
    const now = Date.now();
    runInTransaction(db, () => {
      db.exec(`
        DELETE FROM raw_foreground_sessions;
        DELETE FROM raw_screen_off_intervals;
        DELETE FROM raw_battery_samples;
        DELETE FROM hourly_app_aggregates;
        DELETE FROM daily_aggregates;
        DELETE FROM battery_sessions;
        DELETE FROM usb_connection_events;
        DELETE FROM usb_devices;
      `);
      const cur = getSettings(db);
      saveSettings(db, { ...cur, installEpochTs: now });
      setMeta(db, 'last_collection_ts', String(now));
    });
    res.json({ ok: true, installEpochTs: now, storage: getStorageStats(db) });
  });

  app.post('/api/storage/reseed', (_req, res) => {
    runInTransaction(db, () => {
      db.exec(`
        DELETE FROM raw_foreground_sessions;
        DELETE FROM raw_screen_off_intervals;
        DELETE FROM raw_battery_samples;
        DELETE FROM hourly_app_aggregates;
        DELETE FROM daily_aggregates;
        DELETE FROM battery_sessions;
        DELETE FROM usb_connection_events;
        DELETE FROM usb_devices;
        DELETE FROM app_identities;
      `);
    });
    seedInitialDataIfEmpty(db, Date.now());
    res.json({ ok: true, storage: getStorageStats(db) });
  });

  // 8. CSV Exports & ZIP Backup/Restore & Android Source ZIP
  app.get('/api/export/csv', (req, res) => {
    const type = String(req.query.type || 'daily_summary');
    const settings = getSettings(db);
    const now = Date.now();

    if (type === 'usb_charging') {
      const { events } = getUsbData(db);
      const charging = getBatterySessions(db, settings.installEpochTs, now).filter(
        (s) => s.type === 'charging',
      );
      const lines = [
        'record_type,id,device_or_source,vendor_id,product_id,category_or_pct_range,start_iso,end_iso,duration_sec,detail',
      ];
      for (const e of events) {
        lines.push(
          [
            'USB_PERIPHERAL',
            e.id,
            `"${e.deviceName.replace(/"/g, '""')}"`,
            e.vendorId,
            e.productId,
            `"${e.category}"`,
            new Date(e.attachTs).toISOString(),
            e.detachTs ? new Date(e.detachTs).toISOString() : 'ACTIVE',
            Math.round(e.durationMs / 1000),
            e.detachMethod,
          ].join(','),
        );
      }
      for (const c of charging) {
        lines.push(
          [
            'CHARGING_SESSION',
            c.id,
            c.powerSource,
            '',
            '',
            `${c.initialPct}%->${c.finalPct}%`,
            new Date(c.startTs).toISOString(),
            new Date(c.endTs).toISOString(),
            Math.round(c.durationMs / 1000),
            `charged_mah=${c.estimatedMah ?? 'unavailable'};avg_power_w=${c.avgPowerW}`,
          ].join(','),
        );
      }
      res.setHeader('Content-Type', 'text/csv; charset=utf-8');
      res.setHeader(
        'Content-Disposition',
        'attachment; filename="supremeon-usb-and-charging-history.csv"',
      );
      res.send(lines.join('\n'));
      return;
    }

    // Detailed daily summary CSV
    const daily = getDailyAggregatesInRange(
      db,
      toLocalDateString(settings.installEpochTs),
      toLocalDateString(now),
      settings.installEpochTs,
      now,
    );
    const lines = [
      'local_date,screen_on_sec,screen_off_sec,apps_used,total_sessions,whole_device_discharge_mah,app_attributed_mah,screen_off_mah,unallocated_mah,total_energy_j,charging_sessions,discharging_sessions,wifi_mb,mobile_mb,usb_insertions,quality',
    ];
    for (const d of daily) {
      const wifiMb =
        d.wifiRxBytes !== null || d.wifiTxBytes !== null
          ? (((d.wifiRxBytes ?? 0) + (d.wifiTxBytes ?? 0)) / (1024 * 1024)).toFixed(2)
          : '';
      const mobMb =
        d.mobileRxBytes !== null || d.mobileTxBytes !== null
          ? (((d.mobileRxBytes ?? 0) + (d.mobileTxBytes ?? 0)) / (1024 * 1024)).toFixed(2)
          : '';
      lines.push(
        [
          d.localDate,
          Math.round(d.screenOnMs / 1000),
          Math.round(d.screenOffMs / 1000),
          d.appsUsedCount,
          d.totalSessions,
          d.wholeDeviceDischargeMah ?? '',
          d.appAttributedDischargeMah ?? '',
          d.screenOffDischargeMah ?? '',
          d.unallocatedDischargeMah ?? '',
          d.totalEnergyJ ?? '',
          d.chargingSessionsCount,
          d.dischargingSessionsCount,
          wifiMb,
          mobMb,
          d.usbInsertionsCount,
          d.quality,
        ].join(','),
      );
    }

    res.setHeader('Content-Type', 'text/csv; charset=utf-8');
    res.setHeader('Content-Disposition', 'attachment; filename="supremeon-daily-summary.csv"');
    res.send(lines.join('\n'));
  });

  app.get('/api/backup/export', async (_req, res) => {
    const now = Date.now();
    const zip = new JSZip();
    const tables = [
      'app_identities',
      'hourly_app_aggregates',
      'daily_aggregates',
      'battery_sessions',
      'usb_devices',
      'usb_connection_events',
      'settings',
      'monitoring_meta',
    ];
    const dump: Record<string, unknown> = {
      schemaVersion: 1,
      exportedAtTs: now,
      app: 'Supreme ON',
      tables: {},
    };
    for (const t of tables) {
      (dump.tables as Record<string, unknown>)[t] = db.prepare(`SELECT * FROM ${t}`).all();
    }
    const payload = JSON.stringify(dump, null, 2);
    zip.file('supremeon-backup.json', payload);
    zip.file(
      'manifest.json',
      JSON.stringify({
        schemaVersion: 1,
        exportedAt: new Date(now).toISOString(),
        recordLength: payload.length,
      }),
    );

    const buf = await zip.generateAsync({ type: 'nodebuffer', compression: 'DEFLATE' });
    setMeta(db, 'last_backup_ts', String(now));
    res.setHeader('Content-Type', 'application/zip');
    res.setHeader('Content-Disposition', 'attachment; filename="supremeon-backup.zip"');
    res.send(buf);
  });

  app.post('/api/backup/restore', async (req, res) => {
    try {
      const { base64Zip } = req.body ?? {};
      if (!base64Zip || typeof base64Zip !== 'string') {
        res.status(400).json({ error: 'Missing backup archive payload' });
        return;
      }
      const buf = Buffer.from(base64Zip, 'base64');
      const zip = await JSZip.loadAsync(buf);
      const dataFile = zip.file('supremeon-backup.json');
      if (!dataFile) {
        res.status(400).json({ error: 'Invalid backup archive: missing supremeon-backup.json' });
        return;
      }
      const parsed = JSON.parse(await dataFile.async('string')) as {
        schemaVersion: number;
        app: string;
        tables: Record<string, Array<Record<string, unknown>>>;
      };
      if (parsed.schemaVersion !== 1 || parsed.app !== 'Supreme ON' || !parsed.tables) {
        res.status(400).json({ error: 'Incompatible backup schema version' });
        return;
      }

      runInTransaction(db, () => {
        const ordered = [
          'usb_connection_events',
          'usb_devices',
          'battery_sessions',
          'daily_aggregates',
          'hourly_app_aggregates',
          'app_identities',
          'settings',
          'monitoring_meta',
        ];
        for (const t of ordered) {
          db.exec(`DELETE FROM ${t};`);
        }
        const insertOrder = [
          'app_identities',
          'hourly_app_aggregates',
          'daily_aggregates',
          'battery_sessions',
          'usb_devices',
          'usb_connection_events',
          'settings',
          'monitoring_meta',
        ];
        for (const t of insertOrder) {
          const rows = parsed.tables[t] ?? [];
          if (rows.length === 0) continue;
          const cols = Object.keys(rows[0]);
          const placeholders = cols.map(() => '?').join(',');
          const stmt = db.prepare(`INSERT OR REPLACE INTO ${t} (${cols.join(',')}) VALUES (${placeholders})`);
          for (const row of rows) {
            stmt.run(...cols.map((c) => row[c] ?? null));
          }
        }
      });

      res.json({ ok: true, storage: getStorageStats(db) });
    } catch (err) {
      res.status(400).json({ error: err instanceof Error ? err.message : 'Restore failed' });
    }
  });

  app.get('/api/deliverables/android-zip', async (_req, res) => {
    const buf = await buildAndroidProjectZip();
    res.setHeader('Content-Type', 'application/zip');
    res.setHeader('Content-Disposition', 'attachment; filename="SupremeON-Android-Project.zip"');
    res.send(buf);
  });

  // Vite middleware in development, static dist in production
  const isProd = process.env.NODE_ENV === 'production';
  if (!isProd) {
    const vite = await createViteServer({
      server: { middlewareMode: true },
      appType: 'spa',
    });
    app.use(vite.middlewares);
  } else {
    const distDir = path.resolve(process.cwd(), 'dist');
    app.use(express.static(distDir));
    app.get('*', (_req, res) => {
      const indexHtml = path.join(distDir, 'index.html');
      if (fs.existsSync(indexHtml)) {
        res.sendFile(indexHtml);
      } else {
        res.status(404).send('Build not found');
      }
    });
  }

  const PORT = 3000;
  app.listen(PORT, '0.0.0.0', () => {
    console.log(`Supreme ON server listening on http://localhost:${PORT}`);
  });
}

startServer().catch((err) => {
  console.error('Failed to start Supreme ON server:', err);
  process.exit(1);
});
