import React, { useEffect, useState } from 'react';
import { ArrowLeft, AlertTriangle, Battery, Zap } from 'lucide-react';
import { SessionMultiChart } from './Charts';
import { formatDateTime, formatDurationFull } from '../utils/formatters';
import type {
  AppSettings,
  BatterySessionSummary,
  CapacityEstimateSummary,
} from '../core/types';

interface BatteryResponse {
  settings: AppSettings;
  health: CapacityEstimateSummary;
  sessions: BatterySessionSummary[];
  screenOffIntervals: Array<{
    id: string;
    start_ts: number;
    end_ts: number;
    remaining_before_mah: number | null;
    remaining_after_mah: number | null;
    discharge_mah: number | null;
    energy_j: number | null;
    quality: string;
  }>;
}

interface SessionDetailResponse {
  session: BatterySessionSummary;
  rawSamplesAvailable: boolean;
  samples: Array<{
    ts: number;
    pct: number;
    remainingMah?: number | null;
    currentMa: number;
    voltageV: number;
    powerW: number;
    tempC: number;
    screenOn: boolean;
    quality?: string;
  }>;
}

export const BatteryView: React.FC<{
  settings: AppSettings;
  onUpdateSettings: (patch: Partial<AppSettings>) => Promise<void>;
  refreshToken: number;
}> = ({ settings, onUpdateSettings, refreshToken }) => {
  const [data, setData] = useState<BatteryResponse | null>(null);
  const [filterType, setFilterType] = useState<'all' | 'charging' | 'discharging'>('all');
  const [selectedSessionId, setSelectedSessionId] = useState<string | null>(null);
  const [sessionDetail, setSessionDetail] = useState<SessionDetailResponse | null>(null);
  const [chartMetric, setChartMetric] = useState<'powerW' | 'currentMa' | 'voltageV' | 'pct' | 'tempC'>('powerW');
  const [designInput, setDesignInput] = useState(String(settings.designCapacityMah));
  const [statusNote, setStatusNote] = useState<string | null>(null);

  useEffect(() => {
    setDesignInput(String(settings.designCapacityMah));
  }, [settings.designCapacityMah]);

  useEffect(() => {
    fetch('/api/battery')
      .then((r) => r.json())
      .then((json: BatteryResponse) => setData(json));
  }, [refreshToken]);

  useEffect(() => {
    if (!selectedSessionId) {
      setSessionDetail(null);
      return;
    }
    fetch(`/api/battery/session/${encodeURIComponent(selectedSessionId)}`)
      .then((r) => r.json())
      .then((json: SessionDetailResponse) => setSessionDetail(json));
  }, [selectedSessionId, refreshToken]);

  const handleSaveDesignCapacity = async (e: React.FormEvent) => {
    e.preventDefault();
    const val = Number(designInput);
    if (!Number.isFinite(val) || val < 500 || val > 25000) {
      setStatusNote('Enter a valid design capacity between 500 and 25,000 mAh.');
      return;
    }
    await onUpdateSettings({ designCapacityMah: Math.round(val) });
    setStatusNote(`Updated design capacity to ${Math.round(val)} mAh.`);
  };

  const handleLogTestSample = async (isCharging: boolean) => {
    const res = await fetch('/api/battery/sample', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        pct: isCharging ? 84 : 76,
        remainingMah: isCharging ? 4010 : 3620,
        currentMa: isCharging ? 2450 : -520,
        voltageV: isCharging ? 4.24 : 3.88,
        tempC: isCharging ? 34.1 : 30.6,
        isCharging,
        powerSource: isCharging ? 'AC' : 'BATTERY',
        screenOn: true,
        quality: 'measured',
      }),
    });
    if (res.ok) {
      setStatusNote(
        `Recorded ${isCharging ? 'charging' : 'discharging'} sample (2-minute logical session continuation evaluated).`,
      );
      fetch('/api/battery')
        .then((r) => r.json())
        .then((json: BatteryResponse) => setData(json));
    }
  };

  if (selectedSessionId && sessionDetail) {
    const s = sessionDetail.session;
    return (
      <div className="space-y-6">
        <div className="flex items-center justify-between gap-4">
          <button
            type="button"
            onClick={() => setSelectedSessionId(null)}
            className="inline-flex items-center gap-1.5 px-3 py-1.5 text-xs font-medium rounded-lg border border-slate-200 dark:border-slate-800 bg-white dark:bg-[#0E141E] text-slate-700 dark:text-slate-200 hover:bg-slate-100 dark:hover:bg-slate-800"
          >
            <ArrowLeft className="w-3.5 h-3.5" />
            Back to Battery Sessions
          </button>
          <span className="font-mono text-xs text-slate-500">
            {sessionDetail.rawSamplesAvailable
              ? 'Raw high-resolution samples available'
              : 'Permanent compressed session profile (raw samples cleaned after 24h)'}
          </span>
        </div>

        <section className="rounded-xl border border-slate-200 dark:border-[#1B2433] bg-white dark:bg-[#0E141E] p-6">
          <div className="flex flex-wrap items-center justify-between gap-3 pb-4 border-b border-slate-200 dark:border-slate-800">
            <div>
              <h2 className="text-base font-semibold text-slate-900 dark:text-slate-50">
                {s.type === 'charging' ? 'Charging Session Detail' : 'Discharging Session Detail'}
              </h2>
              <p className="text-xs font-mono text-slate-500 mt-0.5">
                {formatDateTime(s.startTs)} → {formatDateTime(s.endTs)} · {s.powerSource}
              </p>
            </div>
            <div className="text-right font-mono text-xs">
              <span className="text-slate-900 dark:text-slate-100 font-semibold">
                {s.initialPct}% → {s.finalPct}% ({s.pctChange}% Δ)
              </span>
              <p className="text-slate-500">
                {s.capacityEligible
                  ? `Capacity Est: ${s.estimatedCapacityMah} mAh`
                  : `Capacity Excluded (${s.capacityRejectionReason || 'ineligible'})`}
              </p>
            </div>
          </div>

          <div className="mt-4 grid grid-cols-2 sm:grid-cols-4 lg:grid-cols-6 gap-4 text-xs">
            <div>
              <p className="text-slate-500">Duration</p>
              <p className="mt-1 font-mono font-semibold text-slate-900 dark:text-slate-100">
                {formatDurationFull(s.durationMs)}
              </p>
            </div>
            <div>
              <p className="text-slate-500">Screen On / Off</p>
              <p className="mt-1 font-mono font-semibold text-slate-900 dark:text-slate-100">
                {formatDurationFull(s.screenOnDurationMs)} / {formatDurationFull(s.screenOffDurationMs)}
              </p>
            </div>
            <div>
              <p className="text-slate-500">Transferred mAh</p>
              <p className="mt-1 font-mono font-semibold text-cyan-600 dark:text-cyan-400">
                {s.estimatedMah !== null ? `${s.estimatedMah} mAh` : 'Unavailable'}
              </p>
            </div>
            <div>
              <p className="text-slate-500">Avg / Max Power</p>
              <p className="mt-1 font-mono font-semibold text-slate-900 dark:text-slate-100">
                {s.avgPowerW.toFixed(2)} W / {s.maxPowerW.toFixed(2)} W
              </p>
            </div>
            <div>
              <p className="text-slate-500">Energy</p>
              <p className="mt-1 font-mono font-semibold text-slate-900 dark:text-slate-100">
                {s.energyJ.toLocaleString()} J
              </p>
            </div>
            <div>
              <p className="text-slate-500">Avg Temp / Gaps</p>
              <p className="mt-1 font-mono font-semibold text-slate-900 dark:text-slate-100">
                {s.avgTempC}°C · {s.gapCount} gaps
              </p>
            </div>
          </div>

          {s.type === 'charging' && (
            <div className="mt-4 pt-4 border-t border-slate-200 dark:border-slate-800 grid grid-cols-1 sm:grid-cols-2 gap-4 text-xs">
              <div className="p-3 rounded-lg bg-slate-50 dark:bg-[#090D14]">
                <p className="font-medium text-slate-700 dark:text-slate-300">Screen-On Charging Power</p>
                <p className="mt-1 font-mono text-slate-600 dark:text-slate-400">
                  Min {s.screenOnMinPowerW?.toFixed(2) ?? '—'} W · Avg {s.screenOnAvgPowerW?.toFixed(2) ?? '—'} W · Max {s.screenOnMaxPowerW?.toFixed(2) ?? '—'} W
                </p>
              </div>
              <div className="p-3 rounded-lg bg-slate-50 dark:bg-[#090D14]">
                <p className="font-medium text-slate-700 dark:text-slate-300">Screen-Off Charging Power</p>
                <p className="mt-1 font-mono text-slate-600 dark:text-slate-400">
                  Min {s.screenOffMinPowerW?.toFixed(2) ?? '—'} W · Avg {s.screenOffAvgPowerW?.toFixed(2) ?? '—'} W · Max {s.screenOffMaxPowerW?.toFixed(2) ?? '—'} W
                </p>
              </div>
            </div>
          )}

          {s.plateauExcludedMs > 0 && (
            <p className="mt-3 text-xs text-amber-600 dark:text-amber-400 font-mono">
              Charging plateau excluded from active average power: {formatDurationFull(s.plateauExcludedMs)} (Confidence: {s.plateauConfidence})
            </p>
          )}
        </section>

        <section className="rounded-xl border border-slate-200 dark:border-[#1B2433] bg-white dark:bg-[#0E141E] p-6">
          <div className="flex flex-wrap items-center justify-between gap-3 pb-4 border-b border-slate-200 dark:border-slate-800">
            <h3 className="text-base font-semibold text-slate-900 dark:text-slate-50">
              Time-Series Telemetry Profile
            </h3>
            <div className="flex flex-wrap items-center gap-1 p-1 rounded-lg bg-slate-100 dark:bg-[#090D14]">
              {(
                [
                  { id: 'powerW', label: 'Power (W)' },
                  { id: 'currentMa', label: 'Current (mA)' },
                  { id: 'voltageV', label: 'Voltage (V)' },
                  { id: 'pct', label: 'Level (%)' },
                  { id: 'tempC', label: 'Temp (°C)' },
                ] as const
              ).map((m) => (
                <button
                  key={m.id}
                  type="button"
                  onClick={() => setChartMetric(m.id)}
                  className={`px-2.5 py-1 text-xs font-medium rounded-md whitespace-nowrap ${
                    chartMetric === m.id
                      ? 'bg-white dark:bg-slate-800 text-slate-900 dark:text-white'
                      : 'text-slate-500'
                  }`}
                >
                  {m.label}
                </button>
              ))}
            </div>
          </div>

          <div className="mt-4">
            <SessionMultiChart samples={sessionDetail.samples} metric={chartMetric} />
          </div>
        </section>

        <section className="rounded-xl border border-slate-200 dark:border-[#1B2433] bg-white dark:bg-[#0E141E] p-6">
          <h3 className="text-base font-semibold text-slate-900 dark:text-slate-50 pb-3 border-b border-slate-200 dark:border-slate-800">
            Chronological Sample Points ({sessionDetail.samples.length})
          </h3>
          <div className="mt-3 max-h-64 overflow-y-auto">
            <table className="w-full text-xs font-mono tabular-nums">
              <thead>
                <tr className="text-left text-slate-500 border-b border-slate-200 dark:border-slate-800">
                  <th className="py-2 pr-3">Timestamp</th>
                  <th className="py-2 pr-3 text-right">Level</th>
                  <th className="py-2 pr-3 text-right">Current</th>
                  <th className="py-2 pr-3 text-right">Voltage</th>
                  <th className="py-2 pr-3 text-right">Power</th>
                  <th className="py-2 pr-3 text-right">Temp</th>
                  <th className="py-2 text-right">Screen</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100 dark:divide-slate-800/60">
                {sessionDetail.samples.map((pt, i) => (
                  <tr key={i}>
                    <td className="py-1.5 pr-3">{formatDateTime(pt.ts)}</td>
                    <td className="py-1.5 pr-3 text-right">{pt.pct.toFixed(1)}%</td>
                    <td className="py-1.5 pr-3 text-right">{pt.currentMa} mA</td>
                    <td className="py-1.5 pr-3 text-right">{pt.voltageV.toFixed(2)} V</td>
                    <td className="py-1.5 pr-3 text-right">{pt.powerW.toFixed(2)} W</td>
                    <td className="py-1.5 pr-3 text-right">{pt.tempC.toFixed(1)} °C</td>
                    <td className="py-1.5 text-right">{pt.screenOn ? 'On' : 'Off'}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>
      </div>
    );
  }

  const sessions = data?.sessions ?? [];
  const filteredSessions = sessions.filter((s) => filterType === 'all' || s.type === filterType);
  const health = data?.health;

  return (
    <div className="space-y-6">
      {/* Sampling & Live Capture Bar */}
      <section className="rounded-xl border border-slate-200 dark:border-[#1B2433] bg-white dark:bg-[#0E141E] p-6">
        <div className="flex flex-wrap items-center justify-between gap-4 pb-4 border-b border-slate-200 dark:border-slate-800">
          <div>
            <h2 className="text-base font-semibold text-slate-900 dark:text-slate-50">
              Configurable Battery Sampling
            </h2>
            <p className="text-xs text-slate-500 dark:text-slate-400 mt-0.5">
              1s–60s precision intervals with adaptive low-power mode and 2-minute session continuation
            </p>
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <button
              type="button"
              onClick={() => handleLogTestSample(false)}
              className="px-3 py-1.5 text-xs font-medium rounded-lg border border-slate-200 dark:border-slate-700 hover:bg-slate-100 dark:hover:bg-slate-800 whitespace-nowrap"
            >
              Record Discharge Sample
            </button>
            <button
              type="button"
              onClick={() => handleLogTestSample(true)}
              className="inline-flex items-center gap-1.5 px-3 py-1.5 text-xs font-medium rounded-lg bg-emerald-600 text-white hover:bg-emerald-500 whitespace-nowrap"
            >
              <Zap className="w-3.5 h-3.5" />
              Record Charge Sample
            </button>
          </div>
        </div>

        <div className="mt-4 flex flex-wrap items-center justify-between gap-4">
          <div className="flex flex-wrap items-center gap-1.5">
            {([1, 2, 5, 10, 15, 30, 60] as const).map((sec) => (
              <button
                key={sec}
                type="button"
                onClick={() => onUpdateSettings({ samplingIntervalSec: sec })}
                className={`px-3 py-1.5 text-xs font-mono font-medium rounded-lg transition-colors whitespace-nowrap ${
                  settings.samplingIntervalSec === sec
                    ? 'bg-cyan-600 text-white'
                    : 'bg-slate-100 dark:bg-[#090D14] text-slate-600 dark:text-slate-300'
                }`}
              >
                {sec}s
              </button>
            ))}
          </div>

          <label className="inline-flex items-center gap-2 text-xs text-slate-600 dark:text-slate-300 cursor-pointer">
            <input
              type="checkbox"
              checked={settings.adaptiveLowPower}
              onChange={(e) => onUpdateSettings({ adaptiveLowPower: e.target.checked })}
              className="rounded border-slate-400 text-cyan-600"
            />
            Adaptive Low-Power Sampling
          </label>
        </div>

        {settings.samplingIntervalSec === 1 && (
          <div className="mt-3 flex items-center gap-2 text-xs text-amber-600 dark:text-amber-400">
            <AlertTriangle className="w-4 h-4 shrink-0" />
            <span>
              1-second high-precision sampling increases background battery overhead and may be throttled by Android background restrictions.
            </span>
          </div>
        )}
        {statusNote && (
          <p className="mt-2 text-xs font-mono text-cyan-600 dark:text-cyan-400">{statusNote}</p>
        )}
      </section>

      {/* Battery Health & Capacity Estimation */}
      {health && (
        <section className="rounded-xl border border-slate-200 dark:border-[#1B2433] bg-white dark:bg-[#0E141E] p-6">
          <div className="flex flex-wrap items-end justify-between gap-4 pb-4 border-b border-slate-200 dark:border-slate-800">
            <div>
              <h2 className="text-base font-semibold text-slate-900 dark:text-slate-50">
                Battery Health &amp; Capacity Estimation
              </h2>
              <p className="text-xs text-slate-500 dark:text-slate-400 mt-0.5">
                Formula: (Δ Remaining mAh ÷ Δ % Points) × 100 · Requires ≥ 20 percentage-point delta per session
              </p>
            </div>
            <form onSubmit={handleSaveDesignCapacity} className="flex items-center gap-2">
              <label className="text-xs text-slate-500 flex items-center gap-1.5">
                <span>Design (mAh)</span>
                <input
                  type="number"
                  value={designInput}
                  onChange={(e) => setDesignInput(e.target.value)}
                  className="w-24 rounded-lg border border-slate-200 dark:border-slate-700 bg-slate-50 dark:bg-[#090D14] px-2.5 py-1 text-xs font-mono"
                />
              </label>
              <button
                type="submit"
                className="px-3 py-1.5 text-xs font-medium rounded-lg bg-slate-900 dark:bg-slate-800 text-white hover:bg-slate-700 whitespace-nowrap"
              >
                Update Design
              </button>
            </form>
          </div>

          <div className="mt-5 grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-y-5 lg:gap-y-0 lg:divide-x divide-slate-200 dark:divide-slate-800/80">
            <div className="lg:pr-5">
              <p className="text-xs text-slate-500">Combined Estimated Health</p>
              <p className="mt-1 font-mono text-2xl font-bold text-emerald-600 dark:text-emerald-400 tabular-nums">
                {health.combinedHealthPct !== null ? `${health.combinedHealthPct}%` : 'Unavailable'}
              </p>
              <p className="mt-1 font-mono text-xs text-slate-500 tabular-nums">
                {health.combinedPrimaryMah ?? '—'} / {health.designCapacityMah} mAh
              </p>
            </div>

            <div className="lg:px-5">
              <p className="text-xs text-slate-500">Charging Sessions (Up to 100)</p>
              <p className="mt-1 font-mono text-xl font-semibold text-slate-900 dark:text-slate-100 tabular-nums">
                {health.chargingPrimary.estimatedMah !== null
                  ? `${health.chargingPrimary.estimatedMah} mAh (${health.chargingPrimary.healthPct}%)`
                  : 'Unavailable'}
              </p>
              <p className="mt-1 text-[11px] text-slate-500">
                {health.chargingPrimary.acceptedSessions} valid sessions · Confidence: {health.chargingPrimary.confidence}
              </p>
            </div>

            <div className="lg:px-5">
              <p className="text-xs text-slate-500">Discharging Sessions (Up to 100)</p>
              <p className="mt-1 font-mono text-xl font-semibold text-slate-900 dark:text-slate-100 tabular-nums">
                {health.dischargingPrimary.estimatedMah !== null
                  ? `${health.dischargingPrimary.estimatedMah} mAh (${health.dischargingPrimary.healthPct}%)`
                  : 'Unavailable'}
              </p>
              <p className="mt-1 text-[11px] text-slate-500">
                {health.dischargingPrimary.acceptedSessions} valid sessions · Confidence: {health.dischargingPrimary.confidence}
              </p>
            </div>

            <div className="lg:pl-5">
              <p className="text-xs text-slate-500">60-Day Rolling Estimate</p>
              <p className="mt-1 font-mono text-xl font-semibold text-cyan-600 dark:text-cyan-400 tabular-nums">
                {health.recent60Day.estimatedMah !== null
                  ? `${health.recent60Day.estimatedMah} mAh (${health.recent60Day.healthPct}%)`
                  : 'Unavailable'}
              </p>
              <p className="mt-1 text-[11px] text-slate-500">
                {health.recent60Day.acceptedSessions} sessions in 60d · {health.recent60Day.quality}
              </p>
            </div>
          </div>
        </section>
      )}

      {/* Charging & Discharging Session History */}
      <section className="rounded-xl border border-slate-200 dark:border-[#1B2433] bg-white dark:bg-[#0E141E] p-6">
        <div className="flex flex-wrap items-center justify-between gap-3 pb-4 border-b border-slate-200 dark:border-slate-800">
          <div>
            <h2 className="text-base font-semibold text-slate-900 dark:text-slate-50">
              Charging &amp; Discharging Session History
            </h2>
            <p className="text-xs text-slate-500 dark:text-slate-400 mt-0.5">
              Tap any session to inspect multi-series telemetry charts and screen-on vs screen-off stats
            </p>
          </div>
          <div className="flex items-center gap-1 p-1 rounded-lg bg-slate-100 dark:bg-[#090D14]">
            {(['all', 'charging', 'discharging'] as const).map((t) => (
              <button
                key={t}
                type="button"
                onClick={() => setFilterType(t)}
                className={`px-3 py-1 text-xs font-medium rounded-md capitalize whitespace-nowrap ${
                  filterType === t
                    ? 'bg-white dark:bg-slate-800 text-slate-900 dark:text-white'
                    : 'text-slate-500'
                }`}
              >
                {t}
              </button>
            ))}
          </div>
        </div>

        {filteredSessions.length === 0 ? (
          <div className="py-10 text-center text-xs text-slate-500">
            No charging or discharging sessions recorded in the current history.
          </div>
        ) : (
          <div className="mt-4 overflow-x-auto">
            <table className="w-full text-xs">
              <thead>
                <tr className="text-left text-slate-500 border-b border-slate-200 dark:border-slate-800">
                  <th className="py-2 pr-3">Session</th>
                  <th className="py-2 pr-3">Level Δ</th>
                  <th className="py-2 pr-3 text-right">Duration</th>
                  <th className="py-2 pr-3 text-right">Est. mAh</th>
                  <th className="py-2 pr-3 text-right">Avg Power</th>
                  <th className="py-2 pr-3 text-right">Energy</th>
                  <th className="py-2 text-right">Capacity Est.</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100 dark:divide-slate-800/60 font-mono tabular-nums">
                {filteredSessions.map((s) => (
                  <tr
                    key={s.id}
                    onClick={() => setSelectedSessionId(s.id)}
                    className="cursor-pointer hover:bg-slate-50 dark:hover:bg-slate-800/40"
                  >
                    <td className="py-2.5 pr-3 font-sans">
                      <div className="flex items-center gap-2">
                        <Battery
                          className={`w-4 h-4 shrink-0 ${
                            s.type === 'charging' ? 'text-emerald-500' : 'text-cyan-500'
                          }`}
                        />
                        <div>
                          <p className="font-medium text-slate-900 dark:text-slate-100">
                            {s.type === 'charging' ? `Charging (${s.powerSource})` : 'Discharging'}
                            {s.isActive ? ' · Active' : ''}
                          </p>
                          <p className="text-[11px] font-mono text-slate-500">
                            {formatDateTime(s.startTs)}
                          </p>
                        </div>
                      </div>
                    </td>
                    <td className="py-2.5 pr-3">
                      {s.initialPct}% → {s.finalPct}% ({s.pctChange}pp)
                    </td>
                    <td className="py-2.5 pr-3 text-right">{formatDurationFull(s.durationMs)}</td>
                    <td className="py-2.5 pr-3 text-right">
                      {s.estimatedMah !== null ? `${s.estimatedMah} mAh` : 'Unavailable'}
                    </td>
                    <td className="py-2.5 pr-3 text-right">{s.avgPowerW.toFixed(2)} W</td>
                    <td className="py-2.5 pr-3 text-right">{s.energyJ.toLocaleString()} J</td>
                    <td className="py-2.5 text-right">
                      {s.capacityEligible && s.estimatedCapacityMah
                        ? `${s.estimatedCapacityMah} mAh`
                        : 'Excluded'}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>
    </div>
  );
};
