import type { DatePreset, RawForegroundSession } from './types';

export function pad2(n: number): string {
  return String(Math.floor(n)).padStart(2, '0');
}

/**
 * Formats a local Date as YYYY-MM-DD in the user's local calendar.
 */
export function toLocalDateString(ts: number): string {
  const d = new Date(ts);
  return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())}`;
}

/**
 * Parses YYYY-MM-DD into local midnight [startMs, endMs).
 */
export function getLocalDayBounds(localDate: string): { startTs: number; endTs: number } {
  const [y, m, d] = localDate.split('-').map(Number);
  const start = new Date(y, m - 1, d, 0, 0, 0, 0).getTime();
  const end = new Date(y, m - 1, d + 1, 0, 0, 0, 0).getTime();
  return { startTs: start, endTs: end };
}

/**
 * Returns local clock hour start timestamp for a given timestamp.
 */
export function getLocalHourBucketStart(ts: number): {
  hourStartTs: number;
  hourEndTs: number;
  localDate: string;
  localHour: number;
} {
  const d = new Date(ts);
  const hourStart = new Date(d.getFullYear(), d.getMonth(), d.getDate(), d.getHours(), 0, 0, 0).getTime();
  const hourEnd = new Date(d.getFullYear(), d.getMonth(), d.getDate(), d.getHours() + 1, 0, 0, 0).getTime();
  return {
    hourStartTs: hourStart,
    hourEndTs: hourEnd,
    localDate: toLocalDateString(hourStart),
    localHour: d.getHours(),
  };
}

/**
 * Strictly clamps any query interval [startTs, endTs] so that:
 * 1. Pre-install history before `installEpochTs` is never queried or pulled.
 * 2. Future / tomorrow data after `nowTs` never bleeds into today.
 */
export function clampQueryWindow(
  startTs: number,
  endTs: number,
  installEpochTs: number,
  nowTs: number = Date.now(),
): { startTs: number; endTs: number; isValid: boolean } {
  const clampedStart = Math.max(startTs, installEpochTs);
  const clampedEnd = Math.min(endTs, nowTs);
  return {
    startTs: clampedStart,
    endTs: clampedEnd,
    isValid: clampedEnd > clampedStart,
  };
}

/**
 * Resolves a date preset or custom date range to local calendar boundaries,
 * strictly respecting installEpochTs and nowTs so tomorrow's data never bleeds into today.
 */
export function resolvePresetRange(
  preset: DatePreset,
  installEpochTs: number,
  nowTs: number = Date.now(),
  customStartDate?: string,
  customEndDate?: string,
): { startTs: number; endTs: number; startDate: string; endDate: string } {
  const now = new Date(nowTs);
  const todayStr = toLocalDateString(nowTs);
  const todayStart = getLocalDayBounds(todayStr).startTs;
  const todayEnd = getLocalDayBounds(todayStr).endTs;

  let rawStart = todayStart;
  let rawEnd = nowTs;

  switch (preset) {
    case 'today': {
      rawStart = todayStart;
      rawEnd = Math.min(todayEnd, nowTs);
      break;
    }
    case 'yesterday': {
      const yDate = new Date(now.getFullYear(), now.getMonth(), now.getDate() - 1);
      const yStr = toLocalDateString(yDate.getTime());
      const bounds = getLocalDayBounds(yStr);
      rawStart = bounds.startTs;
      rawEnd = bounds.endTs;
      break;
    }
    case 'this_week': {
      // Monday-start local week
      const dayOfWeek = (now.getDay() + 6) % 7;
      const mon = new Date(now.getFullYear(), now.getMonth(), now.getDate() - dayOfWeek);
      rawStart = mon.getTime();
      rawEnd = nowTs;
      break;
    }
    case 'last_7_days': {
      const d7 = new Date(now.getFullYear(), now.getMonth(), now.getDate() - 6);
      rawStart = d7.getTime();
      rawEnd = nowTs;
      break;
    }
    case 'last_30_days': {
      const d30 = new Date(now.getFullYear(), now.getMonth(), now.getDate() - 29);
      rawStart = d30.getTime();
      rawEnd = nowTs;
      break;
    }
    case 'this_month': {
      rawStart = new Date(now.getFullYear(), now.getMonth(), 1).getTime();
      rawEnd = nowTs;
      break;
    }
    case 'last_month': {
      rawStart = new Date(now.getFullYear(), now.getMonth() - 1, 1).getTime();
      rawEnd = new Date(now.getFullYear(), now.getMonth(), 1).getTime();
      break;
    }
    case 'this_year': {
      rawStart = new Date(now.getFullYear(), 0, 1).getTime();
      rawEnd = nowTs;
      break;
    }
    case 'lifetime': {
      rawStart = installEpochTs;
      rawEnd = nowTs;
      break;
    }
    case 'custom': {
      const sBounds = getLocalDayBounds(customStartDate || todayStr);
      const eBounds = getLocalDayBounds(customEndDate || todayStr);
      rawStart = sBounds.startTs;
      rawEnd = Math.min(eBounds.endTs, nowTs);
      break;
    }
  }

  const clamped = clampQueryWindow(rawStart, rawEnd, installEpochTs, nowTs);
  return {
    startTs: clamped.startTs,
    endTs: clamped.endTs,
    startDate: toLocalDateString(clamped.startTs),
    endDate: toLocalDateString(Math.max(clamped.startTs, clamped.endTs - 1)),
  };
}

/**
 * Second-level precision duration formatter: e.g. "1h 23m 55s", "45m 12s", "18s".
 */
export function formatDurationFull(ms: number): string {
  const totalSec = Math.max(0, Math.floor(ms / 1000));
  const hours = Math.floor(totalSec / 3600);
  const mins = Math.floor((totalSec % 3600) / 60);
  const secs = totalSec % 60;
  if (hours > 0) {
    return `${hours}h ${mins}m ${secs}s`;
  }
  if (mins > 0) {
    return `${mins}m ${secs}s`;
  }
  return `${secs}s`;
}

/**
 * Floating timer full precision format: HH:MM:SS
 */
export function formatTimerFull(ms: number): string {
  const totalSec = Math.max(0, Math.floor(ms / 1000));
  const hours = Math.floor(totalSec / 3600);
  const mins = Math.floor((totalSec % 3600) / 60);
  const secs = totalSec % 60;
  return `${pad2(hours)}:${pad2(mins)}:${pad2(secs)}`;
}

/**
 * Floating timer compact format:
 * - When hours >= 1: HH:MM
 * - When duration < 1 hour: +MM:SS
 */
export function formatTimerCompact(ms: number): string {
  const totalSec = Math.max(0, Math.floor(ms / 1000));
  const hours = Math.floor(totalSec / 3600);
  const mins = Math.floor((totalSec % 3600) / 60);
  const secs = totalSec % 60;
  if (hours >= 1) {
    return `${pad2(hours)}:${pad2(mins)}`;
  }
  return `+${pad2(mins)}:${pad2(secs)}`;
}

export interface FocusEvent {
  ts: number;
  type: 'app_focus' | 'screen_off' | 'screen_on' | 'charge_start' | 'charge_stop';
  packageName?: string;
}

/**
 * Enforces single-application foreground attribution (Part 3 §5-6 & Part 18 §1-4):
 * - Only one app receives foreground attribution at any instant.
 * - Focus transition from App A to App B closes A and starts B cleanly.
 * - Screen-off completely pauses attribution; screen-on resumes when a focused app is reported.
 * - Charging state transitions split intervals cleanly so on-battery vs charging time stay separate.
 */
export function buildNonOverlappingSessions(
  events: FocusEvent[],
  initialCharging: boolean = false,
): Array<Omit<RawForegroundSession, 'id' | 'attributedMah' | 'attributedEnergyJ' | 'wifiRxBytes' | 'wifiTxBytes' | 'mobileRxBytes' | 'mobileTxBytes' | 'quality' | 'aggregated'>> {
  const sorted = [...events].sort((a, b) => a.ts - b.ts);
  const sessions: Array<
    Omit<
      RawForegroundSession,
      | 'id'
      | 'attributedMah'
      | 'attributedEnergyJ'
      | 'wifiRxBytes'
      | 'wifiTxBytes'
      | 'mobileRxBytes'
      | 'mobileTxBytes'
      | 'quality'
      | 'aggregated'
    >
  > = [];

  let screenOn = true;
  let isCharging = initialCharging;
  let activePkg: string | null = null;
  let activeStartTs: number | null = null;

  const closeActive = (endTs: number) => {
    if (activePkg && activeStartTs !== null && endTs > activeStartTs) {
      sessions.push({
        packageName: activePkg,
        startTs: activeStartTs,
        endTs,
        isCharging,
        screenOn: true,
      });
    }
    activeStartTs = null;
  };

  for (const ev of sorted) {
    if (ev.type === 'screen_off') {
      closeActive(ev.ts);
      screenOn = false;
      activePkg = null;
    } else if (ev.type === 'screen_on') {
      screenOn = true;
      if (ev.packageName) {
        activePkg = ev.packageName;
        activeStartTs = ev.ts;
      }
    } else if (ev.type === 'app_focus') {
      if (!screenOn) {
        continue;
      }
      if (ev.packageName === activePkg && activeStartTs !== null) {
        continue;
      }
      closeActive(ev.ts);
      if (ev.packageName) {
        activePkg = ev.packageName;
        activeStartTs = ev.ts;
      } else {
        activePkg = null;
      }
    } else if (ev.type === 'charge_start' || ev.type === 'charge_stop') {
      const nextCharging = ev.type === 'charge_start';
      if (nextCharging !== isCharging) {
        if (screenOn && activePkg && activeStartTs !== null) {
          closeActive(ev.ts);
          isCharging = nextCharging;
          activeStartTs = ev.ts;
        } else {
          isCharging = nextCharging;
        }
      }
    }
  }

  return sessions;
}

/**
 * Splits a foreground session across local clock-hour boundaries so each hour bucket
 * receives its exact proportional duration, energy, mAh, and network slice without double counting.
 */
export function splitSessionByLocalHours(session: RawForegroundSession): Array<{
  localDate: string;
  localHour: number;
  hourStartTs: number;
  durationMs: number;
  onBatteryMs: number;
  chargingMs: number;
  attributedMah: number | null;
  attributedEnergyJ: number | null;
  wifiRxBytes: number | null;
  wifiTxBytes: number | null;
  mobileRxBytes: number | null;
  mobileTxBytes: number | null;
}> {
  if (!session.screenOn || session.endTs <= session.startTs) {
    return [];
  }
  const totalDuration = session.endTs - session.startTs;
  const slices: Array<{
    localDate: string;
    localHour: number;
    hourStartTs: number;
    durationMs: number;
    onBatteryMs: number;
    chargingMs: number;
    attributedMah: number | null;
    attributedEnergyJ: number | null;
    wifiRxBytes: number | null;
    wifiTxBytes: number | null;
    mobileRxBytes: number | null;
    mobileTxBytes: number | null;
  }> = [];

  let cursor = session.startTs;
  while (cursor < session.endTs) {
    const bucket = getLocalHourBucketStart(cursor);
    const sliceEnd = Math.min(session.endTs, bucket.hourEndTs);
    const sliceDuration = sliceEnd - cursor;
    const ratio = sliceDuration / totalDuration;

    slices.push({
      localDate: bucket.localDate,
      localHour: bucket.localHour,
      hourStartTs: bucket.hourStartTs,
      durationMs: sliceDuration,
      onBatteryMs: session.isCharging ? 0 : sliceDuration,
      chargingMs: session.isCharging ? sliceDuration : 0,
      attributedMah: session.attributedMah !== null ? session.attributedMah * ratio : null,
      attributedEnergyJ: session.attributedEnergyJ !== null ? session.attributedEnergyJ * ratio : null,
      wifiRxBytes: session.wifiRxBytes !== null ? Math.round(session.wifiRxBytes * ratio) : null,
      wifiTxBytes: session.wifiTxBytes !== null ? Math.round(session.wifiTxBytes * ratio) : null,
      mobileRxBytes: session.mobileRxBytes !== null ? Math.round(session.mobileRxBytes * ratio) : null,
      mobileTxBytes: session.mobileTxBytes !== null ? Math.round(session.mobileTxBytes * ratio) : null,
    });

    cursor = sliceEnd;
  }

  return slices;
}
