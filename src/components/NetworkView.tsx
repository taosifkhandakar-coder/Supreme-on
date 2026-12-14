import React, { useEffect, useState } from 'react';
import { DualComparisonChart } from './Charts';
import { formatBytes, readBrowserNetworkInfo } from '../utils/formatters';
import type { AppSettings, DatePreset } from '../core/types';

interface NetworkResponse {
  range: { startDate: string; endDate: string };
  totals: {
    wifiRxBytes: number;
    wifiTxBytes: number;
    wifiTotalBytes: number;
    mobileRxBytes: number;
    mobileTxBytes: number;
    mobileTotalBytes: number;
    downloadedBytes: number;
    uploadedBytes: number;
    combinedBytes: number;
  };
  billingCycle: {
    allowanceMb: number;
    usedMb: number;
    remainingMb: number;
    startDay: number;
    warningPct: number;
  };
  dailyComparison: Array<{
    localDate: string;
    wifiBytes: number;
    mobileBytes: number;
  }>;
  apps: Array<{
    packageName: string;
    appName: string;
    isSystem: boolean;
    iconBg: string;
    iconGlyph: string;
    wifiRxBytes: number;
    wifiTxBytes: number;
    wifiTotalBytes: number;
    mobileRxBytes: number;
    mobileTxBytes: number;
    mobileTotalBytes: number;
    downloadedBytes: number;
    uploadedBytes: number;
    totalBytes: number;
  }>;
}

const NET_PRESETS: Array<{ id: DatePreset; label: string }> = [
  { id: 'today', label: 'Today' },
  { id: 'yesterday', label: 'Yesterday' },
  { id: 'last_7_days', label: 'Last 7 Days' },
  { id: 'this_month', label: 'This Month' },
  { id: 'last_30_days', label: 'Last 30 Days' },
  { id: 'lifetime', label: 'Lifetime' },
];

export const NetworkView: React.FC<{
  settings: AppSettings;
  onUpdateSettings: (patch: Partial<AppSettings>) => Promise<void>;
  refreshToken: number;
}> = ({ settings, onUpdateSettings, refreshToken }) => {
  const [preset, setPreset] = useState<DatePreset>('last_7_days');
  const [sortBy, setSortBy] = useState('total');
  const [includeSystem, setIncludeSystem] = useState(settings.includeSystemApps);
  const [data, setData] = useState<NetworkResponse | null>(null);
  const [allowanceInput, setAllowanceInput] = useState(String(settings.monthlyDataAllowanceMb));
  const [cycleDayInput, setCycleDayInput] = useState(String(settings.billingCycleStartDay));
  const [warningInput, setWarningInput] = useState(String(settings.mobileDataWarningPct));
  const [savedNotice, setSavedNotice] = useState<string | null>(null);

  const browserNet = readBrowserNetworkInfo();

  useEffect(() => {
    const params = new URLSearchParams({
      preset,
      sortBy,
      includeSystem: String(includeSystem),
    });
    fetch(`/api/network?${params.toString()}`)
      .then((r) => r.json())
      .then((json: NetworkResponse) => setData(json));
  }, [preset, sortBy, includeSystem, refreshToken]);

  const handleSaveAllowance = async (e: React.FormEvent) => {
    e.preventDefault();
    await onUpdateSettings({
      monthlyDataAllowanceMb: Math.max(100, Number(allowanceInput) || 51200),
      billingCycleStartDay: Math.min(28, Math.max(1, Number(cycleDayInput) || 1)),
      mobileDataWarningPct: Math.min(100, Math.max(10, Number(warningInput) || 80)),
    });
    setSavedNotice('Updated monthly data allowance & alert thresholds.');
  };

  const pctUsed =
    data && data.billingCycle.allowanceMb > 0
      ? Math.min(100, (data.billingCycle.usedMb / data.billingCycle.allowanceMb) * 100)
      : 0;

  return (
    <div className="space-y-6">
      {/* Network Dashboard Header & Totals */}
      <section className="rounded-xl border border-slate-200 dark:border-[#1B2433] bg-white dark:bg-[#0E141E] p-6">
        <div className="flex flex-wrap items-center justify-between gap-3 pb-4 border-b border-slate-200 dark:border-slate-800">
          <div>
            <h2 className="text-base font-semibold text-slate-900 dark:text-slate-50">
              Network Traffic Monitor
            </h2>
            <p className="text-xs text-slate-500 dark:text-slate-400 mt-0.5">
              Connection: {browserNet.online ? 'Connected' : 'Offline'} · {browserNet.effectiveType}
              {browserNet.downlinkMbps ? ` · ${browserNet.downlinkMbps} Mbps` : ''}
            </p>
          </div>
          <div className="flex flex-wrap items-center gap-1.5">
            {NET_PRESETS.map((p) => (
              <button
                key={p.id}
                type="button"
                onClick={() => setPreset(p.id)}
                className={`px-3 py-1.5 text-xs font-medium rounded-lg whitespace-nowrap ${
                  preset === p.id
                    ? 'bg-cyan-600 text-white'
                    : 'bg-slate-100 dark:bg-[#090D14] text-slate-600 dark:text-slate-300'
                }`}
              >
                {p.label}
              </button>
            ))}
          </div>
        </div>

        {data && (
          <div className="mt-5 grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-6 gap-4">
            <div>
              <p className="text-xs text-slate-500">Combined Traffic</p>
              <p className="mt-1 font-mono text-lg font-semibold text-cyan-600 dark:text-cyan-400 tabular-nums">
                {formatBytes(data.totals.combinedBytes)}
              </p>
            </div>
            <div>
              <p className="text-xs text-slate-500">Total Downloaded</p>
              <p className="mt-1 font-mono text-lg font-semibold text-slate-900 dark:text-slate-100 tabular-nums">
                {formatBytes(data.totals.downloadedBytes)}
              </p>
            </div>
            <div>
              <p className="text-xs text-slate-500">Total Uploaded</p>
              <p className="mt-1 font-mono text-lg font-semibold text-slate-900 dark:text-slate-100 tabular-nums">
                {formatBytes(data.totals.uploadedBytes)}
              </p>
            </div>
            <div>
              <p className="text-xs text-slate-500">Wi-Fi Total</p>
              <p className="mt-1 font-mono text-lg font-semibold text-emerald-600 dark:text-emerald-400 tabular-nums">
                {formatBytes(data.totals.wifiTotalBytes)}
              </p>
              <p className="text-[11px] font-mono text-slate-500">
                ↓ {formatBytes(data.totals.wifiRxBytes)} · ↑ {formatBytes(data.totals.wifiTxBytes)}
              </p>
            </div>
            <div>
              <p className="text-xs text-slate-500">Mobile Data Total</p>
              <p className="mt-1 font-mono text-lg font-semibold text-amber-600 dark:text-amber-400 tabular-nums">
                {formatBytes(data.totals.mobileTotalBytes)}
              </p>
              <p className="text-[11px] font-mono text-slate-500">
                ↓ {formatBytes(data.totals.mobileRxBytes)} · ↑ {formatBytes(data.totals.mobileTxBytes)}
              </p>
            </div>
            <div>
              <p className="text-xs text-slate-500">Granularity</p>
              <p className="mt-1 text-xs font-medium text-slate-700 dark:text-slate-300">
                Hourly / Daily System Buckets
              </p>
            </div>
          </div>
        )}
      </section>

      {/* Wi-Fi vs Mobile Comparison Chart + Billing Allowance */}
      {data && (
        <div className="grid grid-cols-1 lg:grid-cols-3 gap-6 items-stretch">
          <section className="lg:col-span-2 rounded-xl border border-slate-200 dark:border-[#1B2433] bg-white dark:bg-[#0E141E] p-6">
            <h3 className="text-base font-semibold text-slate-900 dark:text-slate-50 pb-4 border-b border-slate-200 dark:border-slate-800">
              Wi-Fi vs Mobile Data Comparison
            </h3>
            <div className="mt-4">
              <DualComparisonChart
                items={data.dailyComparison.map((d) => ({
                  label: d.localDate,
                  primaryVal: Number((d.wifiBytes / (1024 * 1024)).toFixed(1)),
                  secondaryVal: Number((d.mobileBytes / (1024 * 1024)).toFixed(1)),
                }))}
                primaryLabel="Wi-Fi (MB)"
                secondaryLabel="Mobile (MB)"
                primaryColor="#06B6D4"
                secondaryColor="#F59E0B"
                formatValue={(v) => `${Math.round(v)} MB`}
              />
            </div>
          </section>

          <section className="rounded-xl border border-slate-200 dark:border-[#1B2433] bg-white dark:bg-[#0E141E] p-6 flex flex-col justify-between">
            <div>
              <h3 className="text-base font-semibold text-slate-900 dark:text-slate-50 pb-3 border-b border-slate-200 dark:border-slate-800">
                Monthly Data Allowance
              </h3>
              <div className="mt-4">
                <div className="flex items-baseline justify-between text-xs font-mono">
                  <span className="text-slate-500">Cycle Day {data.billingCycle.startDay}</span>
                  <span className="font-semibold text-slate-900 dark:text-slate-100">
                    {pctUsed.toFixed(1)}% used
                  </span>
                </div>
                <div className="mt-2 h-2.5 w-full rounded-full bg-slate-200 dark:bg-slate-800 overflow-hidden">
                  <div
                    className={`h-full rounded-full ${
                      pctUsed >= data.billingCycle.warningPct ? 'bg-rose-500' : 'bg-cyan-500'
                    }`}
                    style={{ width: `${pctUsed}%` }}
                  />
                </div>
                <p className="mt-2 text-xs font-mono text-slate-600 dark:text-slate-400">
                  {data.billingCycle.usedMb} MB used · {data.billingCycle.remainingMb} MB remaining
                </p>
              </div>

              <form onSubmit={handleSaveAllowance} className="mt-4 space-y-3 text-xs">
                <label className="block">
                  <span className="text-slate-500">Monthly Allowance (MB)</span>
                  <input
                    type="number"
                    value={allowanceInput}
                    onChange={(e) => setAllowanceInput(e.target.value)}
                    className="mt-1 w-full rounded-lg border border-slate-200 dark:border-slate-700 bg-slate-50 dark:bg-[#090D14] px-2.5 py-1.5 font-mono"
                  />
                </label>
                <div className="grid grid-cols-2 gap-2">
                  <label className="block">
                    <span className="text-slate-500">Cycle Day</span>
                    <input
                      type="number"
                      min={1}
                      max={28}
                      value={cycleDayInput}
                      onChange={(e) => setCycleDayInput(e.target.value)}
                      className="mt-1 w-full rounded-lg border border-slate-200 dark:border-slate-700 bg-slate-50 dark:bg-[#090D14] px-2.5 py-1.5 font-mono"
                    />
                  </label>
                  <label className="block">
                    <span className="text-slate-500">Warning (%)</span>
                    <input
                      type="number"
                      min={10}
                      max={100}
                      value={warningInput}
                      onChange={(e) => setWarningInput(e.target.value)}
                      className="mt-1 w-full rounded-lg border border-slate-200 dark:border-slate-700 bg-slate-50 dark:bg-[#090D14] px-2.5 py-1.5 font-mono"
                    />
                  </label>
                </div>
                <button
                  type="submit"
                  className="w-full py-2 text-xs font-medium rounded-lg bg-cyan-600 text-white hover:bg-cyan-500"
                >
                  Save Allowance Policy
                </button>
                {savedNotice && <p className="text-emerald-500 font-mono">{savedNotice}</p>}
              </form>
            </div>
          </section>
        </div>
      )}

      {/* Per-Application Network Table */}
      <section className="rounded-xl border border-slate-200 dark:border-[#1B2433] bg-white dark:bg-[#0E141E] p-6">
        <div className="flex flex-wrap items-center justify-between gap-3 pb-4 border-b border-slate-200 dark:border-slate-800">
          <h3 className="text-base font-semibold text-slate-900 dark:text-slate-50">
            Per-Application Network Consumption
          </h3>
          <div className="flex flex-wrap items-center gap-3">
            <select
              aria-label="Sort network applications"
              value={sortBy}
              onChange={(e) => setSortBy(e.target.value)}
              className="rounded-lg border border-slate-200 dark:border-slate-700 bg-slate-50 dark:bg-[#090D14] px-2.5 py-1.5 text-xs"
            >
              <option value="total">Sort: Highest Total</option>
              <option value="download">Sort: Highest Download</option>
              <option value="upload">Sort: Highest Upload</option>
              <option value="wifi">Sort: Highest Wi-Fi</option>
              <option value="mobile">Sort: Highest Mobile</option>
            </select>
            <label className="inline-flex items-center gap-1.5 text-xs text-slate-600 dark:text-slate-300 cursor-pointer">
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

        {data && data.apps.length > 0 ? (
          <div className="mt-4 overflow-x-auto">
            <table className="w-full text-xs">
              <thead>
                <tr className="text-left text-slate-500 border-b border-slate-200 dark:border-slate-800">
                  <th className="py-2 pr-3">Application</th>
                  <th className="py-2 pr-3 text-right">Downloaded</th>
                  <th className="py-2 pr-3 text-right">Uploaded</th>
                  <th className="py-2 pr-3 text-right">Wi-Fi</th>
                  <th className="py-2 pr-3 text-right">Mobile</th>
                  <th className="py-2 text-right">Total</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100 dark:divide-slate-800/60 font-mono tabular-nums">
                {data.apps.map((app) => (
                  <tr key={app.packageName}>
                    <td className="py-2.5 pr-3 font-sans">
                      <div className="flex items-center gap-2.5">
                        <span
                          style={{ backgroundColor: app.iconBg }}
                          className="w-7 h-7 rounded-md text-white font-mono text-[11px] font-bold flex items-center justify-center shrink-0"
                        >
                          {app.iconGlyph}
                        </span>
                        <span className="font-medium text-slate-900 dark:text-slate-100">
                          {app.appName}
                        </span>
                      </div>
                    </td>
                    <td className="py-2.5 pr-3 text-right">{formatBytes(app.downloadedBytes)}</td>
                    <td className="py-2.5 pr-3 text-right">{formatBytes(app.uploadedBytes)}</td>
                    <td className="py-2.5 pr-3 text-right text-emerald-600 dark:text-emerald-400">
                      {formatBytes(app.wifiTotalBytes)}
                    </td>
                    <td className="py-2.5 pr-3 text-right text-amber-600 dark:text-amber-400">
                      {formatBytes(app.mobileTotalBytes)}
                    </td>
                    <td className="py-2.5 text-right font-semibold">{formatBytes(app.totalBytes)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        ) : (
          <div className="py-10 text-center text-xs text-slate-500">
            No network traffic records in the selected window.
          </div>
        )}
      </section>
    </div>
  );
};
