import React, { useEffect, useState } from 'react';
import { ArrowLeft, ChevronRight, Search } from 'lucide-react';
import { DualComparisonChart, Hourly24BarChart } from './Charts';
import { formatBytes, formatDurationFull } from '../utils/formatters';
import type { DailyAggregate, DatePreset, HourlyAppAggregate } from '../core/types';

interface UsageResponse {
  range: { startTs: number; endTs: number; startDate: string; endDate: string };
  selectedDate: string;
  summary: {
    totalScreenOnMs: number;
    dailyAverageScreenOnMs: number;
    activeDaysCount: number;
    combinedForegroundMs: number;
    appsUsedCount: number;
    totalSessions: number;
  };
  apps: Array<{
    packageName: string;
    appName: string;
    category: string;
    isSystem: boolean;
    iconBg: string;
    iconGlyph: string;
    totalForegroundMs: number;
    onBatteryMs: number;
    chargingMs: number;
    sessions: number;
    avgSessionMs: number;
    attributedMah: number;
    energyJ: number;
    avgCurrentMa: number | null;
    avgPowerW: number | null;
    wifiBytes: number;
    mobileBytes: number;
    totalNetworkBytes: number;
    pctOfTotal: number;
  }>;
  dailyTrend: DailyAggregate[];
  hourlyProfile: Array<{
    hour: number;
    label: string;
    actualMs: number;
    pctOfDay: number;
    historicalAvgMs: number;
    intensity: number;
  }>;
  availableDates: string[];
}

interface AppDetailResponse {
  app: {
    packageName: string;
    appName: string;
    category: string;
    isSystem: boolean;
    uid: number;
    iconBg: string;
    iconGlyph: string;
  };
  overview: {
    totalForegroundMs: number;
    onBatteryMs: number;
    chargingMs: number;
    sessions: number;
    avgSessionMs: number;
    pctOfCombinedUsage: number;
  };
  battery: {
    attributedMah: number;
    estimatedEnergyJ: number;
    avgCurrentMa: number | null;
    avgPowerW: number | null;
    onBatteryAttributionMs: number;
  };
  network: {
    wifiRxBytes: number;
    wifiTxBytes: number;
    wifiTotalBytes: number;
    mobileRxBytes: number;
    mobileTxBytes: number;
    mobileTotalBytes: number;
    totalDownloadedBytes: number;
    totalUploadedBytes: number;
    totalNetworkBytes: number;
  };
  history: {
    hourly: HourlyAppAggregate[];
    daily: Array<{
      localDate: string;
      totalForegroundMs: number;
      onBatteryMs: number;
      sessions: number;
      attributedMah: number;
      energyJ: number;
      wifiBytes: number;
      mobileBytes: number;
    }>;
    monthly: Array<{ month: string; totalForegroundMs: number; attributedMah: number; networkBytes: number }>;
    yearly: Array<{ year: string; totalForegroundMs: number; attributedMah: number; networkBytes: number }>;
  };
}

const PRESETS: Array<{ id: DatePreset; label: string }> = [
  { id: 'today', label: 'Today' },
  { id: 'yesterday', label: 'Yesterday' },
  { id: 'this_week', label: 'This Week' },
  { id: 'last_7_days', label: 'Last 7 Days' },
  { id: 'last_30_days', label: 'Last 30 Days' },
  { id: 'this_month', label: 'This Month' },
  { id: 'last_month', label: 'Last Month' },
  { id: 'this_year', label: 'This Year' },
  { id: 'lifetime', label: 'Lifetime' },
  { id: 'custom', label: 'Custom Range' },
];

export const UsageView: React.FC<{
  selectedAppPkg: string | null;
  onSelectApp: (pkg: string | null) => void;
  includeSystemDefault: boolean;
  refreshToken: number;
}> = ({ selectedAppPkg, onSelectApp, includeSystemDefault, refreshToken }) => {
  const [preset, setPreset] = useState<DatePreset>('last_7_days');
  const [customStart, setCustomStart] = useState('');
  const [customEnd, setCustomEnd] = useState('');
  const [includeSystem, setIncludeSystem] = useState(includeSystemDefault);
  const [sortBy, setSortBy] = useState('foreground');
  const [search, setSearch] = useState('');
  const [selectedDate, setSelectedDate] = useState('');
  const [explorationMode, setExplorationMode] = useState<'by_app' | 'by_date'>('by_app');
  const [drillLevel, setDrillLevel] = useState<'year' | 'month' | 'day' | 'hour'>('day');
  const [data, setData] = useState<UsageResponse | null>(null);
  const [appDetail, setAppDetail] = useState<AppDetailResponse | null>(null);
  const [detailPeriodTab, setDetailPeriodTab] = useState<'hourly' | 'daily' | 'monthly' | 'yearly'>('daily');
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    const params = new URLSearchParams({
      preset,
      includeSystem: String(includeSystem),
      sortBy,
      search,
    });
    if (preset === 'custom' && customStart && customEnd) {
      params.set('startDate', customStart);
      params.set('endDate', customEnd);
    }
    if (selectedDate) {
      params.set('selectedDate', selectedDate);
    }
    setLoading(true);
    fetch(`/api/usage?${params.toString()}`)
      .then((r) => r.json())
      .then((json: UsageResponse) => {
        setData(json);
        if (!selectedDate) setSelectedDate(json.selectedDate);
        if (!customStart) setCustomStart(json.range.startDate);
        if (!customEnd) setCustomEnd(json.range.endDate);
      })
      .finally(() => setLoading(false));
  }, [preset, customStart, customEnd, includeSystem, sortBy, search, selectedDate, refreshToken]);

  useEffect(() => {
    if (!selectedAppPkg) {
      setAppDetail(null);
      return;
    }
    fetch(`/api/usage/app/${encodeURIComponent(selectedAppPkg)}`)
      .then((r) => r.json())
      .then((json: AppDetailResponse) => setAppDetail(json));
  }, [selectedAppPkg, refreshToken]);

  if (selectedAppPkg && appDetail) {
    return (
      <div className="space-y-6">
        <div className="flex items-center justify-between gap-4">
          <button
            type="button"
            onClick={() => onSelectApp(null)}
            className="inline-flex items-center gap-1.5 px-3 py-1.5 text-xs font-medium rounded-lg border border-slate-200 dark:border-slate-800 bg-white dark:bg-[#0E141E] text-slate-700 dark:text-slate-200 hover:bg-slate-100 dark:hover:bg-slate-800"
          >
            <ArrowLeft className="w-3.5 h-3.5" />
            Back to Usage Analytics
          </button>
          <span className="font-mono text-xs text-slate-500 dark:text-slate-400">
            UID {appDetail.app.uid} · {appDetail.app.packageName}
          </span>
        </div>

        {/* App Overview */}
        <section className="rounded-xl border border-slate-200 dark:border-[#1B2433] bg-white dark:bg-[#0E141E] p-6">
          <div className="flex items-center gap-4 pb-4 border-b border-slate-200 dark:border-slate-800">
            <span
              style={{ backgroundColor: appDetail.app.iconBg }}
              className="w-12 h-12 rounded-xl text-white font-mono text-sm font-bold flex items-center justify-center shrink-0"
            >
              {appDetail.app.iconGlyph}
            </span>
            <div>
              <h2 className="text-xl font-semibold text-slate-900 dark:text-slate-50">
                {appDetail.app.appName}
              </h2>
              <p className="text-xs text-slate-500 dark:text-slate-400">
                {appDetail.app.category} · {appDetail.app.isSystem ? 'System Application' : 'User Application'}
              </p>
            </div>
          </div>

          <div className="mt-4 grid grid-cols-2 sm:grid-cols-5 gap-4">
            <div>
              <p className="text-xs text-slate-500">Total Foreground</p>
              <p className="mt-1 font-mono text-lg font-semibold text-slate-900 dark:text-slate-50 tabular-nums">
                {formatDurationFull(appDetail.overview.totalForegroundMs)}
              </p>
            </div>
            <div>
              <p className="text-xs text-slate-500">On-Battery Foreground</p>
              <p className="mt-1 font-mono text-lg font-semibold text-cyan-600 dark:text-cyan-400 tabular-nums">
                {formatDurationFull(appDetail.overview.onBatteryMs)}
              </p>
            </div>
            <div>
              <p className="text-xs text-slate-500">Sessions</p>
              <p className="mt-1 font-mono text-lg font-semibold text-slate-900 dark:text-slate-50 tabular-nums">
                {appDetail.overview.sessions}
              </p>
            </div>
            <div>
              <p className="text-xs text-slate-500">Avg Session</p>
              <p className="mt-1 font-mono text-lg font-semibold text-slate-900 dark:text-slate-50 tabular-nums">
                {formatDurationFull(appDetail.overview.avgSessionMs)}
              </p>
            </div>
            <div>
              <p className="text-xs text-slate-500">Share of Usage</p>
              <p className="mt-1 font-mono text-lg font-semibold text-slate-900 dark:text-slate-50 tabular-nums">
                {appDetail.overview.pctOfCombinedUsage}%
              </p>
            </div>
          </div>
        </section>

        {/* Battery & Network Analytics */}
        <div className="grid grid-cols-1 md:grid-cols-2 gap-6">
          <section className="rounded-xl border border-slate-200 dark:border-[#1B2433] bg-white dark:bg-[#0E141E] p-6">
            <h3 className="text-base font-semibold text-slate-900 dark:text-slate-50 pb-3 border-b border-slate-200 dark:border-slate-800">
              Battery Analytics (Estimated)
            </h3>
            <div className="mt-4 grid grid-cols-2 gap-4 text-sm">
              <div>
                <p className="text-xs text-slate-500">Attributed Discharge</p>
                <p className="mt-1 font-mono font-semibold text-slate-900 dark:text-slate-100 tabular-nums">
                  {appDetail.battery.attributedMah} mAh
                </p>
              </div>
              <div>
                <p className="text-xs text-slate-500">Estimated Energy</p>
                <p className="mt-1 font-mono font-semibold text-slate-900 dark:text-slate-100 tabular-nums">
                  {appDetail.battery.estimatedEnergyJ} J
                </p>
              </div>
              <div>
                <p className="text-xs text-slate-500">Avg Attributed Current</p>
                <p className="mt-1 font-mono font-semibold text-slate-900 dark:text-slate-100 tabular-nums">
                  {appDetail.battery.avgCurrentMa !== null ? `${appDetail.battery.avgCurrentMa} mA` : 'Unavailable'}
                </p>
              </div>
              <div>
                <p className="text-xs text-slate-500">Avg Attributed Power</p>
                <p className="mt-1 font-mono font-semibold text-slate-900 dark:text-slate-100 tabular-nums">
                  {appDetail.battery.avgPowerW !== null ? `${appDetail.battery.avgPowerW.toFixed(3)} W` : 'Unavailable'}
                </p>
              </div>
            </div>
          </section>

          <section className="rounded-xl border border-slate-200 dark:border-[#1B2433] bg-white dark:bg-[#0E141E] p-6">
            <h3 className="text-base font-semibold text-slate-900 dark:text-slate-50 pb-3 border-b border-slate-200 dark:border-slate-800">
              Network Analytics
            </h3>
            <div className="mt-4 grid grid-cols-2 gap-4 text-sm">
              <div>
                <p className="text-xs text-slate-500">Downloaded / Uploaded</p>
                <p className="mt-1 font-mono font-semibold text-slate-900 dark:text-slate-100 tabular-nums">
                  {formatBytes(appDetail.network.totalDownloadedBytes)} / {formatBytes(appDetail.network.totalUploadedBytes)}
                </p>
              </div>
              <div>
                <p className="text-xs text-slate-500">Combined Traffic</p>
                <p className="mt-1 font-mono font-semibold text-cyan-600 dark:text-cyan-400 tabular-nums">
                  {formatBytes(appDetail.network.totalNetworkBytes)}
                </p>
              </div>
              <div>
                <p className="text-xs text-slate-500">Wi-Fi Consumption</p>
                <p className="mt-1 font-mono font-semibold text-slate-900 dark:text-slate-100 tabular-nums">
                  {formatBytes(appDetail.network.wifiTotalBytes)}
                </p>
              </div>
              <div>
                <p className="text-xs text-slate-500">Mobile Data Consumption</p>
                <p className="mt-1 font-mono font-semibold text-amber-600 dark:text-amber-400 tabular-nums">
                  {formatBytes(appDetail.network.mobileTotalBytes)}
                </p>
              </div>
            </div>
          </section>
        </div>

        {/* Historical Usage */}
        <section className="rounded-xl border border-slate-200 dark:border-[#1B2433] bg-white dark:bg-[#0E141E] p-6">
          <div className="flex flex-wrap items-center justify-between gap-3 pb-4 border-b border-slate-200 dark:border-slate-800">
            <h3 className="text-base font-semibold text-slate-900 dark:text-slate-50">
              Historical App Telemetry
            </h3>
            <div className="flex items-center gap-1 p-1 rounded-lg bg-slate-100 dark:bg-[#090D14]">
              {(['hourly', 'daily', 'monthly', 'yearly'] as const).map((tab) => (
                <button
                  key={tab}
                  type="button"
                  onClick={() => setDetailPeriodTab(tab)}
                  className={`px-3 py-1 text-xs font-medium rounded-md capitalize whitespace-nowrap ${
                    detailPeriodTab === tab
                      ? 'bg-white dark:bg-slate-800 text-slate-900 dark:text-white shadow-xs'
                      : 'text-slate-500 hover:text-slate-900 dark:hover:text-slate-200'
                  }`}
                >
                  {tab}
                </button>
              ))}
            </div>
          </div>

          <div className="mt-4 overflow-x-auto">
            {detailPeriodTab === 'hourly' && (
              <table className="w-full text-xs font-mono tabular-nums">
                <thead>
                  <tr className="text-left text-slate-500 border-b border-slate-200 dark:border-slate-800">
                    <th className="py-2 pr-3">Hour Bucket</th>
                    <th className="py-2 pr-3 text-right">Foreground</th>
                    <th className="py-2 pr-3 text-right">On Battery</th>
                    <th className="py-2 pr-3 text-right">Est. mAh</th>
                    <th className="py-2 pr-3 text-right">Avg W</th>
                    <th className="py-2 text-right">Network</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100 dark:divide-slate-800/60">
                  {appDetail.history.hourly.map((h) => (
                    <tr key={h.id}>
                      <td className="py-2 pr-3">
                        {h.localDate} {String(h.localHour).padStart(2, '0')}:00
                      </td>
                      <td className="py-2 pr-3 text-right">{formatDurationFull(h.totalForegroundMs)}</td>
                      <td className="py-2 pr-3 text-right">{formatDurationFull(h.onBatteryForegroundMs)}</td>
                      <td className="py-2 pr-3 text-right">{h.attributedMah ?? '—'}</td>
                      <td className="py-2 pr-3 text-right">{h.avgPowerW !== null ? `${h.avgPowerW.toFixed(2)} W` : '—'}</td>
                      <td className="py-2 text-right">
                        {formatBytes((h.wifiRxBytes ?? 0) + (h.wifiTxBytes ?? 0) + (h.mobileRxBytes ?? 0) + (h.mobileTxBytes ?? 0))}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}

            {detailPeriodTab === 'daily' && (
              <table className="w-full text-xs font-mono tabular-nums">
                <thead>
                  <tr className="text-left text-slate-500 border-b border-slate-200 dark:border-slate-800">
                    <th className="py-2 pr-3">Date</th>
                    <th className="py-2 pr-3 text-right">Foreground</th>
                    <th className="py-2 pr-3 text-right">Sessions</th>
                    <th className="py-2 pr-3 text-right">Est. mAh</th>
                    <th className="py-2 pr-3 text-right">Wi-Fi</th>
                    <th className="py-2 text-right">Mobile</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100 dark:divide-slate-800/60">
                  {appDetail.history.daily.map((d) => (
                    <tr key={d.localDate}>
                      <td className="py-2 pr-3">{d.localDate}</td>
                      <td className="py-2 pr-3 text-right">{formatDurationFull(d.totalForegroundMs)}</td>
                      <td className="py-2 pr-3 text-right">{d.sessions}</td>
                      <td className="py-2 pr-3 text-right">{d.attributedMah.toFixed(1)}</td>
                      <td className="py-2 pr-3 text-right">{formatBytes(d.wifiBytes)}</td>
                      <td className="py-2 text-right">{formatBytes(d.mobileBytes)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}

            {detailPeriodTab === 'monthly' && (
              <table className="w-full text-xs font-mono tabular-nums">
                <thead>
                  <tr className="text-left text-slate-500 border-b border-slate-200 dark:border-slate-800">
                    <th className="py-2 pr-3">Month</th>
                    <th className="py-2 pr-3 text-right">Foreground</th>
                    <th className="py-2 pr-3 text-right">Est. mAh</th>
                    <th className="py-2 text-right">Network</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100 dark:divide-slate-800/60">
                  {appDetail.history.monthly.map((m) => (
                    <tr key={m.month}>
                      <td className="py-2 pr-3">{m.month}</td>
                      <td className="py-2 pr-3 text-right">{formatDurationFull(m.totalForegroundMs)}</td>
                      <td className="py-2 pr-3 text-right">{m.attributedMah.toFixed(1)}</td>
                      <td className="py-2 text-right">{formatBytes(m.networkBytes)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}

            {detailPeriodTab === 'yearly' && (
              <table className="w-full text-xs font-mono tabular-nums">
                <thead>
                  <tr className="text-left text-slate-500 border-b border-slate-200 dark:border-slate-800">
                    <th className="py-2 pr-3">Year</th>
                    <th className="py-2 pr-3 text-right">Foreground</th>
                    <th className="py-2 pr-3 text-right">Est. mAh</th>
                    <th className="py-2 text-right">Network</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100 dark:divide-slate-800/60">
                  {appDetail.history.yearly.map((y) => (
                    <tr key={y.year}>
                      <td className="py-2 pr-3">{y.year}</td>
                      <td className="py-2 pr-3 text-right">{formatDurationFull(y.totalForegroundMs)}</td>
                      <td className="py-2 pr-3 text-right">{y.attributedMah.toFixed(1)}</td>
                      <td className="py-2 text-right">{formatBytes(y.networkBytes)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </div>
        </section>
      </div>
    );
  }

  return (
    <div className="space-y-6">
      {/* Time Filters & Custom Range */}
      <section className="rounded-xl border border-slate-200 dark:border-[#1B2433] bg-white dark:bg-[#0E141E] p-5">
        <div className="flex flex-wrap items-center gap-1.5">
          {PRESETS.map((p) => (
            <button
              key={p.id}
              type="button"
              onClick={() => setPreset(p.id)}
              className={`px-3 py-1.5 text-xs font-medium rounded-lg transition-colors whitespace-nowrap shrink-0 ${
                preset === p.id
                  ? 'bg-cyan-600 text-white'
                  : 'bg-slate-100 dark:bg-[#090D14] text-slate-600 dark:text-slate-300 hover:bg-slate-200 dark:hover:bg-slate-800'
              }`}
            >
              {p.label}
            </button>
          ))}
        </div>

        {preset === 'custom' && (
          <div className="mt-4 pt-4 border-t border-slate-200 dark:border-slate-800 flex flex-wrap items-center gap-3 text-xs">
            <label className="flex items-center gap-2">
              <span className="text-slate-500">From</span>
              <input
                type="date"
                value={customStart}
                onChange={(e) => setCustomStart(e.target.value)}
                className="rounded-lg border border-slate-200 dark:border-slate-700 bg-slate-50 dark:bg-[#090D14] px-2.5 py-1.5 font-mono"
              />
            </label>
            <label className="flex items-center gap-2">
              <span className="text-slate-500">To</span>
              <input
                type="date"
                value={customEnd}
                onChange={(e) => setCustomEnd(e.target.value)}
                className="rounded-lg border border-slate-200 dark:border-slate-700 bg-slate-50 dark:bg-[#090D14] px-2.5 py-1.5 font-mono"
              />
            </label>
          </div>
        )}

        {data && (
          <div className="mt-5 grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-6 gap-4">
            <div>
              <p className="text-xs text-slate-500">Total Screen-On</p>
              <p className="mt-1 font-mono text-base font-semibold text-cyan-600 dark:text-cyan-400 tabular-nums">
                {formatDurationFull(data.summary.totalScreenOnMs)}
              </p>
            </div>
            <div>
              <p className="text-xs text-slate-500">Daily Average</p>
              <p className="mt-1 font-mono text-base font-semibold text-slate-900 dark:text-slate-100 tabular-nums">
                {formatDurationFull(data.summary.dailyAverageScreenOnMs)}
              </p>
            </div>
            <div>
              <p className="text-xs text-slate-500">Active Days</p>
              <p className="mt-1 font-mono text-base font-semibold text-slate-900 dark:text-slate-100 tabular-nums">
                {data.summary.activeDaysCount}
              </p>
            </div>
            <div>
              <p className="text-xs text-slate-500">App Foreground</p>
              <p className="mt-1 font-mono text-base font-semibold text-slate-900 dark:text-slate-100 tabular-nums">
                {formatDurationFull(data.summary.combinedForegroundMs)}
              </p>
            </div>
            <div>
              <p className="text-xs text-slate-500">Apps Used</p>
              <p className="mt-1 font-mono text-base font-semibold text-slate-900 dark:text-slate-100 tabular-nums">
                {data.summary.appsUsedCount}
              </p>
            </div>
            <div>
              <p className="text-xs text-slate-500">Sessions</p>
              <p className="mt-1 font-mono text-base font-semibold text-slate-900 dark:text-slate-100 tabular-nums">
                {data.summary.totalSessions}
              </p>
            </div>
          </div>
        )}
      </section>

      {/* Hierarchical Drill-Down + 24-Hour Screen-Time Dashboard */}
      {data && (
        <section className="rounded-xl border border-slate-200 dark:border-[#1B2433] bg-white dark:bg-[#0E141E] p-6">
          <div className="flex flex-wrap items-center justify-between gap-3 pb-4 border-b border-slate-200 dark:border-slate-800">
            <div>
              <div className="flex items-center gap-1.5 text-xs text-slate-500 dark:text-slate-400">
                <button
                  type="button"
                  onClick={() => setDrillLevel('year')}
                  className="hover:text-cyan-500"
                >
                  Lifetime
                </button>
                <ChevronRight className="w-3 h-3" />
                <button
                  type="button"
                  onClick={() => setDrillLevel('month')}
                  className="hover:text-cyan-500"
                >
                  {data.selectedDate.slice(0, 4)}
                </button>
                <ChevronRight className="w-3 h-3" />
                <button
                  type="button"
                  onClick={() => setDrillLevel('day')}
                  className="hover:text-cyan-500"
                >
                  {data.selectedDate.slice(0, 7)}
                </button>
                <ChevronRight className="w-3 h-3" />
                <span className="font-mono text-slate-900 dark:text-slate-100">
                  {data.selectedDate}
                </span>
              </div>
              <h2 className="mt-1 text-base font-semibold text-slate-900 dark:text-slate-50">
                {drillLevel === 'hour' || drillLevel === 'day'
                  ? `24-Hour Screen-Time Profile (${data.selectedDate})`
                  : 'Historical Daily Screen-Time Trend'}
              </h2>
            </div>

            <div className="flex flex-wrap items-center gap-2">
              <div className="flex items-center gap-1 p-1 rounded-lg bg-slate-100 dark:bg-[#090D14]">
                {(['month', 'day', 'hour'] as const).map((lvl) => (
                  <button
                    key={lvl}
                    type="button"
                    onClick={() => setDrillLevel(lvl)}
                    className={`px-2.5 py-1 text-xs font-medium rounded-md capitalize ${
                      drillLevel === lvl
                        ? 'bg-white dark:bg-slate-800 text-slate-900 dark:text-white'
                        : 'text-slate-500'
                    }`}
                  >
                    {lvl === 'month' ? 'Daily Trend' : lvl === 'day' ? '24h Profile' : 'Hour Grid'}
                  </button>
                ))}
              </div>
              <select
                aria-label="Select recorded date for 24-hour profile"
                value={data.selectedDate}
                onChange={(e) => setSelectedDate(e.target.value)}
                className="rounded-lg border border-slate-200 dark:border-slate-700 bg-slate-50 dark:bg-[#090D14] px-2.5 py-1.5 text-xs font-mono"
              >
                {data.availableDates
                  .slice()
                  .reverse()
                  .map((dt) => (
                    <option key={dt} value={dt}>
                      {dt}
                    </option>
                  ))}
              </select>
            </div>
          </div>

          <div className="mt-4">
            {drillLevel === 'month' ? (
              <DualComparisonChart
                items={data.dailyTrend.map((d) => ({
                  label: d.localDate,
                  primaryVal: Math.round(d.screenOnMs / 60_000),
                }))}
                primaryLabel="Screen-On (min)"
                formatValue={(v) => `${Math.round(v)}m`}
              />
            ) : drillLevel === 'day' ? (
              <Hourly24BarChart data={data.hourlyProfile} />
            ) : (
              <div className="grid grid-cols-2 sm:grid-cols-4 md:grid-cols-6 gap-2.5">
                {data.hourlyProfile.map((h) => (
                  <div
                    key={h.hour}
                    className="p-2.5 rounded-lg border border-slate-200 dark:border-slate-800 bg-slate-50 dark:bg-[#090D14] font-mono tabular-nums"
                  >
                    <div className="flex items-center justify-between text-xs text-slate-500">
                      <span>{h.label}</span>
                      <span>{h.pctOfDay}%</span>
                    </div>
                    <p className="mt-1 text-sm font-semibold text-slate-900 dark:text-slate-100">
                      {formatDurationFull(h.actualMs)}
                    </p>
                    <p className="text-[11px] text-amber-600 dark:text-amber-400">
                      Avg {formatDurationFull(h.historicalAvgMs)}
                    </p>
                  </div>
                ))}
              </div>
            )}
          </div>
        </section>
      )}

      {/* Application Usage Exploration */}
      <section className="rounded-xl border border-slate-200 dark:border-[#1B2433] bg-white dark:bg-[#0E141E] p-6">
        <div className="flex flex-wrap items-center justify-between gap-3 pb-4 border-b border-slate-200 dark:border-slate-800">
          <div className="flex items-center gap-2">
            <h2 className="text-base font-semibold text-slate-900 dark:text-slate-50">
              Application Usage Exploration
            </h2>
            <div className="flex items-center gap-1 p-1 rounded-lg bg-slate-100 dark:bg-[#090D14]">
              <button
                type="button"
                onClick={() => setExplorationMode('by_app')}
                className={`px-2.5 py-1 text-xs font-medium rounded-md whitespace-nowrap ${
                  explorationMode === 'by_app'
                    ? 'bg-white dark:bg-slate-800 text-slate-900 dark:text-white'
                    : 'text-slate-500'
                }`}
              >
                By Application
              </button>
              <button
                type="button"
                onClick={() => setExplorationMode('by_date')}
                className={`px-2.5 py-1 text-xs font-medium rounded-md whitespace-nowrap ${
                  explorationMode === 'by_date'
                    ? 'bg-white dark:bg-slate-800 text-slate-900 dark:text-white'
                    : 'text-slate-500'
                }`}
              >
                By Date
              </button>
            </div>
          </div>

          <div className="flex flex-wrap items-center gap-2">
            <div className="relative">
              <Search className="w-3.5 h-3.5 text-slate-400 absolute left-2.5 top-1/2 -translate-y-1/2" />
              <input
                type="text"
                aria-label="Search applications"
                placeholder="Search app or package"
                value={search}
                onChange={(e) => setSearch(e.target.value)}
                className="pl-8 pr-3 py-1.5 text-xs rounded-lg border border-slate-200 dark:border-slate-700 bg-slate-50 dark:bg-[#090D14] w-48"
              />
            </div>

            <select
              aria-label="Sort applications by"
              value={sortBy}
              onChange={(e) => setSortBy(e.target.value)}
              className="rounded-lg border border-slate-200 dark:border-slate-700 bg-slate-50 dark:bg-[#090D14] px-2.5 py-1.5 text-xs"
            >
              <option value="foreground">Sort: Foreground Time</option>
              <option value="battery">Sort: Battery (mAh)</option>
              <option value="energy">Sort: Energy (J)</option>
              <option value="power">Sort: Avg Power (W)</option>
              <option value="sessions">Sort: Sessions</option>
              <option value="network">Sort: Network Data</option>
            </select>

            <label className="inline-flex items-center gap-1.5 text-xs text-slate-600 dark:text-slate-300 cursor-pointer px-2">
              <input
                type="checkbox"
                checked={includeSystem}
                onChange={(e) => setIncludeSystem(e.target.checked)}
                className="rounded border-slate-400 text-cyan-600"
              />
              System Apps
            </label>
          </div>
        </div>

        {loading && !data ? (
          <div className="py-10 text-center text-xs text-slate-500">Loading usage analytics...</div>
        ) : explorationMode === 'by_date' && data ? (
          <div className="mt-4 overflow-x-auto">
            <table className="w-full text-xs font-mono tabular-nums">
              <thead>
                <tr className="text-left text-slate-500 border-b border-slate-200 dark:border-slate-800">
                  <th className="py-2 pr-3">Local Date</th>
                  <th className="py-2 pr-3 text-right">Screen-On</th>
                  <th className="py-2 pr-3 text-right">Apps</th>
                  <th className="py-2 pr-3 text-right">Sessions</th>
                  <th className="py-2 pr-3 text-right">Device Discharge</th>
                  <th className="py-2 pr-3 text-right">Wi-Fi</th>
                  <th className="py-2 text-right">Mobile</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100 dark:divide-slate-800/60">
                {data.dailyTrend
                  .slice()
                  .reverse()
                  .map((d) => (
                    <tr
                      key={d.localDate}
                      onClick={() => {
                        setSelectedDate(d.localDate);
                        setDrillLevel('day');
                      }}
                      className="cursor-pointer hover:bg-slate-50 dark:hover:bg-slate-800/40"
                    >
                      <td className="py-2.5 pr-3 text-cyan-600 dark:text-cyan-400 font-semibold">
                        {d.localDate}
                      </td>
                      <td className="py-2.5 pr-3 text-right">{formatDurationFull(d.screenOnMs)}</td>
                      <td className="py-2.5 pr-3 text-right">{d.appsUsedCount}</td>
                      <td className="py-2.5 pr-3 text-right">{d.totalSessions}</td>
                      <td className="py-2.5 pr-3 text-right">
                        {d.wholeDeviceDischargeMah !== null ? `${d.wholeDeviceDischargeMah} mAh` : 'Unavailable'}
                      </td>
                      <td className="py-2.5 pr-3 text-right">
                        {d.wifiRxBytes !== null ? formatBytes((d.wifiRxBytes ?? 0) + (d.wifiTxBytes ?? 0)) : 'Unavailable'}
                      </td>
                      <td className="py-2.5 text-right">
                        {d.mobileRxBytes !== null ? formatBytes((d.mobileRxBytes ?? 0) + (d.mobileTxBytes ?? 0)) : 'Unavailable'}
                      </td>
                    </tr>
                  ))}
              </tbody>
            </table>
          </div>
        ) : data && data.apps.length > 0 ? (
          <div className="mt-4 overflow-x-auto">
            <table className="w-full text-xs">
              <thead>
                <tr className="text-left text-slate-500 border-b border-slate-200 dark:border-slate-800">
                  <th className="py-2 pr-3">Application</th>
                  <th className="py-2 pr-3 text-right">Foreground</th>
                  <th className="py-2 pr-3 text-right">On-Battery</th>
                  <th className="py-2 pr-3 text-right">Sessions</th>
                  <th className="py-2 pr-3 text-right">Est. mAh</th>
                  <th className="py-2 pr-3 text-right">Avg Power</th>
                  <th className="py-2 text-right">Network</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100 dark:divide-slate-800/60">
                {data.apps.map((app) => (
                  <tr
                    key={app.packageName}
                    onClick={() => onSelectApp(app.packageName)}
                    className="cursor-pointer hover:bg-slate-50 dark:hover:bg-slate-800/40"
                  >
                    <td className="py-2.5 pr-3">
                      <div className="flex items-center gap-2.5">
                        <span
                          style={{ backgroundColor: app.iconBg }}
                          className="w-7 h-7 rounded-md text-white font-mono text-[11px] font-bold flex items-center justify-center shrink-0"
                        >
                          {app.iconGlyph}
                        </span>
                        <div className="min-w-0">
                          <p className="font-medium text-slate-900 dark:text-slate-100 truncate">
                            {app.appName}
                          </p>
                          <p className="text-[11px] text-slate-500 font-mono">{app.pctOfTotal}%</p>
                        </div>
                      </div>
                    </td>
                    <td className="py-2.5 pr-3 text-right font-mono tabular-nums">
                      {formatDurationFull(app.totalForegroundMs)}
                    </td>
                    <td className="py-2.5 pr-3 text-right font-mono tabular-nums text-slate-500">
                      {formatDurationFull(app.onBatteryMs)}
                    </td>
                    <td className="py-2.5 pr-3 text-right font-mono tabular-nums">{app.sessions}</td>
                    <td className="py-2.5 pr-3 text-right font-mono tabular-nums">
                      {app.attributedMah} mAh
                    </td>
                    <td className="py-2.5 pr-3 text-right font-mono tabular-nums">
                      {app.avgPowerW !== null ? `${app.avgPowerW.toFixed(2)} W` : 'Unavailable'}
                    </td>
                    <td className="py-2.5 text-right font-mono tabular-nums">
                      {formatBytes(app.totalNetworkBytes)}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        ) : (
          <div className="py-10 text-center text-xs text-slate-500">
            No application usage records match this filter window.
          </div>
        )}
      </section>
    </div>
  );
};
