import { computeAppPowerAndCurrent } from './batteryPhysics';
import { splitSessionByLocalHours } from './timeBoundaries';
import type {
  DailyAggregate,
  HourlyAppAggregate,
  RawForegroundSession,
  ScreenOffInterval,
} from './types';

export const RAW_RETENTION_MS = 24 * 60 * 60 * 1000;

/**
 * Aggregates raw foreground sessions into idempotent hourly application aggregates (Part 5 §16).
 * Preserves unavailable fields as null rather than fabricating zeros.
 * Computes weighted average current and power from cumulative totals and underlying on-battery durations.
 */
export function aggregateSessionsToHourly(
  sessions: RawForegroundSession[],
): HourlyAppAggregate[] {
  const map = new Map<
    string,
    {
      packageName: string;
      hourStartTs: number;
      localDate: string;
      localHour: number;
      totalForegroundMs: number;
      onBatteryForegroundMs: number;
      chargingForegroundMs: number;
      sessionCount: number;
      attributedMahSum: number;
      hasMah: boolean;
      attributedEnergyJSum: number;
      hasEnergy: boolean;
      wifiRxSum: number;
      hasWifiRx: boolean;
      wifiTxSum: number;
      hasWifiTx: boolean;
      mobileRxSum: number;
      hasMobileRx: boolean;
      mobileTxSum: number;
      hasMobileTx: boolean;
    }
  >();

  for (const session of sessions) {
    if (!session.screenOn || session.endTs <= session.startTs) continue;
    const slices = splitSessionByLocalHours(session);
    for (const slice of slices) {
      const id = `${slice.localDate}_${String(slice.localHour).padStart(2, '0')}_${session.packageName}`;
      let acc = map.get(id);
      if (!acc) {
        acc = {
          packageName: session.packageName,
          hourStartTs: slice.hourStartTs,
          localDate: slice.localDate,
          localHour: slice.localHour,
          totalForegroundMs: 0,
          onBatteryForegroundMs: 0,
          chargingForegroundMs: 0,
          sessionCount: 0,
          attributedMahSum: 0,
          hasMah: false,
          attributedEnergyJSum: 0,
          hasEnergy: false,
          wifiRxSum: 0,
          hasWifiRx: false,
          wifiTxSum: 0,
          hasWifiTx: false,
          mobileRxSum: 0,
          hasMobileRx: false,
          mobileTxSum: 0,
          hasMobileTx: false,
        };
        map.set(id, acc);
      }

      acc.totalForegroundMs += slice.durationMs;
      acc.onBatteryForegroundMs += slice.onBatteryMs;
      acc.chargingForegroundMs += slice.chargingMs;
      acc.sessionCount += 1;

      if (slice.attributedMah !== null) {
        acc.attributedMahSum += slice.attributedMah;
        acc.hasMah = true;
      }
      if (slice.attributedEnergyJ !== null) {
        acc.attributedEnergyJSum += slice.attributedEnergyJ;
        acc.hasEnergy = true;
      }
      if (slice.wifiRxBytes !== null) {
        acc.wifiRxSum += slice.wifiRxBytes;
        acc.hasWifiRx = true;
      }
      if (slice.wifiTxBytes !== null) {
        acc.wifiTxSum += slice.wifiTxBytes;
        acc.hasWifiTx = true;
      }
      if (slice.mobileRxBytes !== null) {
        acc.mobileRxSum += slice.mobileRxBytes;
        acc.hasMobileRx = true;
      }
      if (slice.mobileTxBytes !== null) {
        acc.mobileTxSum += slice.mobileTxBytes;
        acc.hasMobileTx = true;
      }
    }
  }

  const result: HourlyAppAggregate[] = [];
  for (const [id, acc] of map.entries()) {
    const attributedMah = acc.hasMah ? Number(acc.attributedMahSum.toFixed(2)) : null;
    const attributedEnergyJ = acc.hasEnergy ? Number(acc.attributedEnergyJSum.toFixed(2)) : null;
    const { avgCurrentMa, avgPowerW } = computeAppPowerAndCurrent(
      attributedMah,
      attributedEnergyJ,
      acc.onBatteryForegroundMs,
    );

    result.push({
      id,
      packageName: acc.packageName,
      hourStartTs: acc.hourStartTs,
      localDate: acc.localDate,
      localHour: acc.localHour,
      totalForegroundMs: acc.totalForegroundMs,
      onBatteryForegroundMs: acc.onBatteryForegroundMs,
      chargingForegroundMs: acc.chargingForegroundMs,
      sessionCount: acc.sessionCount,
      launchCount: acc.sessionCount,
      attributedMah,
      attributedEnergyJ,
      avgCurrentMa,
      avgPowerW,
      wifiRxBytes: acc.hasWifiRx ? acc.wifiRxSum : null,
      wifiTxBytes: acc.hasWifiTx ? acc.wifiTxSum : null,
      mobileRxBytes: acc.hasMobileRx ? acc.mobileRxSum : null,
      mobileTxBytes: acc.hasMobileTx ? acc.mobileTxSum : null,
      quality: acc.hasMah ? 'estimated' : 'partial',
    });
  }

  return result.sort((a, b) => a.hourStartTs - b.hourStartTs || a.packageName.localeCompare(b.packageName));
}

/**
 * Determines which raw sessions and raw screen-off intervals are eligible for 24-hour cleanup (Part 5 §17).
 * Rule: Raw data is deleted ONLY if:
 * 1. The session has ended (`endTs <= nowTs - 24h`)
 * 2. It has already been successfully aggregated into permanent hourly/daily summaries (`aggregated === true`).
 */
export function selectExpiredRawRecords<T extends { endTs: number; aggregated: boolean }>(
  records: T[],
  nowTs: number = Date.now(),
  retentionMs: number = RAW_RETENTION_MS,
): { toDelete: T[]; toRetain: T[] } {
  const cutoff = nowTs - retentionMs;
  const toDelete: T[] = [];
  const toRetain: T[] = [];

  for (const r of records) {
    if (r.aggregated && r.endTs <= cutoff) {
      toDelete.push(r);
    } else {
      toRetain.push(r);
    }
  }

  return { toDelete, toRetain };
}

/**
 * Rolls up hourly aggregates + screen-off intervals into a DailyAggregate summary.
 */
export function rollUpDailyAggregate(
  localDate: string,
  hourlyForDay: HourlyAppAggregate[],
  screenOffForDay: ScreenOffInterval[],
  wholeDeviceDischargeMah: number | null,
  chargingSessionsCount: number,
  dischargingSessionsCount: number,
  usbInsertionsCount: number,
): DailyAggregate {
  let combinedForegroundMs = 0;
  let totalSessions = 0;
  let appMahSum = 0;
  let hasAppMah = false;
  let energySum = 0;
  let hasEnergy = false;
  let wifiRx = 0;
  let hasWifiRx = false;
  let wifiTx = 0;
  let hasWifiTx = false;
  let mobileRx = 0;
  let hasMobileRx = false;
  let mobileTx = 0;
  let hasMobileTx = false;
  const apps = new Set<string>();

  for (const h of hourlyForDay) {
    if (h.localDate !== localDate) continue;
    apps.add(h.packageName);
    combinedForegroundMs += h.totalForegroundMs;
    totalSessions += h.sessionCount;
    if (h.attributedMah !== null) {
      appMahSum += h.attributedMah;
      hasAppMah = true;
    }
    if (h.attributedEnergyJ !== null) {
      energySum += h.attributedEnergyJ;
      hasEnergy = true;
    }
    if (h.wifiRxBytes !== null) {
      wifiRx += h.wifiRxBytes;
      hasWifiRx = true;
    }
    if (h.wifiTxBytes !== null) {
      wifiTx += h.wifiTxBytes;
      hasWifiTx = true;
    }
    if (h.mobileRxBytes !== null) {
      mobileRx += h.mobileRxBytes;
      hasMobileRx = true;
    }
    if (h.mobileTxBytes !== null) {
      mobileTx += h.mobileTxBytes;
      hasMobileTx = true;
    }
  }

  let screenOffMs = 0;
  let screenOffMahSum = 0;
  let hasScreenOffMah = false;
  for (const s of screenOffForDay) {
    screenOffMs += Math.max(0, s.endTs - s.startTs);
    if (s.dischargeMah !== null) {
      screenOffMahSum += s.dischargeMah;
      hasScreenOffMah = true;
    }
  }

  const appAttributed = hasAppMah ? Number(appMahSum.toFixed(2)) : null;
  const screenOffDischarge = hasScreenOffMah ? Number(screenOffMahSum.toFixed(2)) : null;
  let unallocated: number | null = null;
  let adjustment: number | null = null;

  if (wholeDeviceDischargeMah !== null) {
    const accounted = (appAttributed ?? 0) + (screenOffDischarge ?? 0);
    if (accounted <= wholeDeviceDischargeMah) {
      unallocated = Number((wholeDeviceDischargeMah - accounted).toFixed(2));
      adjustment = 0;
    } else {
      unallocated = 0;
      adjustment = Number((wholeDeviceDischargeMah - accounted).toFixed(2));
    }
  }

  return {
    localDate,
    screenOnMs: combinedForegroundMs,
    screenOffMs,
    combinedForegroundMs,
    appsUsedCount: apps.size,
    totalSessions,
    wholeDeviceDischargeMah,
    appAttributedDischargeMah: appAttributed,
    screenOffDischargeMah: screenOffDischarge,
    unallocatedDischargeMah: unallocated,
    reconciliationAdjustmentMah: adjustment,
    totalEnergyJ: hasEnergy ? Number(energySum.toFixed(2)) : null,
    chargingSessionsCount,
    dischargingSessionsCount,
    wifiRxBytes: hasWifiRx ? wifiRx : null,
    wifiTxBytes: hasWifiTx ? wifiTx : null,
    mobileRxBytes: hasMobileRx ? mobileRx : null,
    mobileTxBytes: hasMobileTx ? mobileTx : null,
    usbInsertionsCount,
    quality: hasAppMah ? 'estimated' : 'partial',
  };
}
