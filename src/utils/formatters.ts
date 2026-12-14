import { formatDurationFull, formatTimerCompact, formatTimerFull } from '../core/timeBoundaries';

export { formatDurationFull, formatTimerCompact, formatTimerFull };

export function formatBytes(bytes: number | null | undefined): string {
  if (bytes === null || bytes === undefined || !Number.isFinite(bytes)) return 'Unavailable';
  if (bytes === 0) return '0 B';
  const units = ['B', 'KB', 'MB', 'GB', 'TB'];
  let val = Math.abs(bytes);
  let idx = 0;
  while (val >= 1024 && idx < units.length - 1) {
    val /= 1024;
    idx += 1;
  }
  const decimals = idx >= 2 ? 2 : idx === 1 ? 1 : 0;
  return `${val.toFixed(decimals)} ${units[idx]}`;
}

export function formatDateTime(ts: number | null | undefined): string {
  if (!ts) return 'Unavailable';
  return new Date(ts).toLocaleString(undefined, {
    month: 'short',
    day: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
  });
}

export function formatShortTime(ts: number): string {
  return new Date(ts).toLocaleTimeString(undefined, {
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
  });
}

export function formatRuntimeEstimate(sec: number | null | undefined): string {
  if (sec === null || sec === undefined || !Number.isFinite(sec) || sec <= 0) {
    return 'Unavailable';
  }
  return formatDurationFull(sec * 1000);
}

export function triggerBrowserDownload(url: string, filename?: string): void {
  const a = document.createElement('a');
  a.href = url;
  if (filename) a.download = filename;
  document.body.appendChild(a);
  a.click();
  document.body.removeChild(a);
}

export interface BrowserBatteryReading {
  supported: boolean;
  pct: number;
  isCharging: boolean;
  chargingTimeSec: number;
  dischargingTimeSec: number;
}

export async function readBrowserBatteryApi(): Promise<BrowserBatteryReading | null> {
  try {
    const nav = navigator as Navigator & {
      getBattery?: () => Promise<{
        level: number;
        charging: boolean;
        chargingTime: number;
        dischargingTime: number;
      }>;
    };
    if (!nav.getBattery) return null;
    const bat = await nav.getBattery();
    return {
      supported: true,
      pct: Math.round(bat.level * 100),
      isCharging: bat.charging,
      chargingTimeSec: bat.chargingTime,
      dischargingTimeSec: bat.dischargingTime,
    };
  } catch {
    return null;
  }
}

export function readBrowserNetworkInfo(): {
  online: boolean;
  effectiveType: string;
  downlinkMbps: number | null;
  rttMs: number | null;
} {
  const nav = navigator as Navigator & {
    connection?: {
      effectiveType?: string;
      downlink?: number;
      rtt?: number;
      type?: string;
    };
  };
  return {
    online: navigator.onLine,
    effectiveType: nav.connection?.type || nav.connection?.effectiveType || (navigator.onLine ? 'Wi-Fi / Broadband' : 'Offline'),
    downlinkMbps: nav.connection?.downlink ?? null,
    rttMs: nav.connection?.rtt ?? null,
  };
}
