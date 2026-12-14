import React, { useState } from 'react';
import { formatDurationFull, formatShortTime } from '../utils/formatters';

export const BatteryGauge: React.FC<{
  pct: number;
  isCharging: boolean;
  powerW: number;
  remainingMah: number | null;
  designCapacityMah: number;
}> = ({ pct, isCharging, powerW, remainingMah, designCapacityMah }) => {
  const clamped = Math.max(0, Math.min(100, pct));
  const r = 64;
  const circ = 2 * Math.PI * r;
  const dash = (clamped / 100) * circ;
  const strokeColor = isCharging ? '#10B981' : clamped <= 20 ? '#F43F5E' : '#06B6D4';

  return (
    <div className="relative flex items-center justify-center w-44 h-44 shrink-0">
      <svg viewBox="0 0 160 160" className="w-full h-full -rotate-90">
        <circle
          cx="80"
          cy="80"
          r={r}
          fill="none"
          stroke="currentColor"
          strokeWidth="10"
          className="text-slate-200 dark:text-slate-800"
        />
        <circle
          cx="80"
          cy="80"
          r={r}
          fill="none"
          stroke={strokeColor}
          strokeWidth="10"
          strokeLinecap="round"
          strokeDasharray={`${dash} ${circ}`}
          className="transition-all duration-300"
        />
      </svg>
      <div className="absolute inset-0 flex flex-col items-center justify-center text-center">
        <span className="font-mono text-3xl font-bold tracking-tight text-slate-900 dark:text-slate-50 tabular-nums">
          {clamped.toFixed(0)}%
        </span>
        <span className="text-xs font-medium text-slate-500 dark:text-slate-400 mt-0.5">
          {isCharging ? 'Charging' : 'Discharging'}
        </span>
        <span className="font-mono text-[11px] text-cyan-600 dark:text-cyan-400 mt-1 tabular-nums">
          {remainingMah !== null ? `${Math.round(remainingMah)} / ${designCapacityMah} mAh` : `${powerW.toFixed(2)} W`}
        </span>
      </div>
    </div>
  );
};

export const Hourly24BarChart: React.FC<{
  data: Array<{
    hour: number;
    label: string;
    actualMs: number;
    pctOfDay: number;
    historicalAvgMs: number;
    intensity: number;
  }>;
}> = ({ data }) => {
  const [hoverIdx, setHoverIdx] = useState<number | null>(null);
  const maxVal = Math.max(
    60_000,
    ...data.map((d) => Math.max(d.actualMs, d.historicalAvgMs)),
  );

  const width = 720;
  const height = 220;
  const padL = 44;
  const padR = 16;
  const padT = 18;
  const padB = 28;
  const plotW = width - padL - padR;
  const plotH = height - padT - padB;
  const colW = plotW / 24;

  const avgPoints = data
    .map((d, i) => {
      const x = padL + i * colW + colW / 2;
      const y = padT + plotH - (d.historicalAvgMs / maxVal) * plotH;
      return `${x.toFixed(1)},${y.toFixed(1)}`;
    })
    .join(' ');

  const hovered = hoverIdx !== null ? data[hoverIdx] : null;

  return (
    <div className="relative w-full">
      {hovered && (
        <div className="mb-2 flex flex-wrap items-center justify-between gap-2 rounded-lg border border-slate-200 dark:border-slate-800 bg-slate-50 dark:bg-[#0B1018] px-3 py-1.5 text-xs">
          <span className="font-mono font-semibold text-slate-900 dark:text-slate-100">
            {hovered.label}–{String((hovered.hour + 1) % 24).padStart(2, '0')}:00
          </span>
          <div className="flex items-center gap-4 font-mono tabular-nums">
            <span className="text-cyan-600 dark:text-cyan-400">
              Actual: {formatDurationFull(hovered.actualMs)} ({hovered.pctOfDay}%)
            </span>
            <span className="text-amber-600 dark:text-amber-400">
              Hist Avg: {formatDurationFull(hovered.historicalAvgMs)}
            </span>
          </div>
        </div>
      )}
      <svg viewBox={`0 0 ${width} ${height}`} className="w-full h-56 overflow-visible">
        {[0, 0.25, 0.5, 0.75, 1].map((frac) => {
          const y = padT + plotH - frac * plotH;
          const mins = Math.round((maxVal * frac) / 60_000);
          return (
            <g key={frac}>
              <line
                x1={padL}
                y1={y}
                x2={width - padR}
                y2={y}
                stroke="currentColor"
                strokeDasharray={frac === 0 ? undefined : '2 3'}
                className="text-slate-200 dark:text-slate-800"
              />
              <text
                x={padL - 6}
                y={y + 3}
                textAnchor="end"
                className="fill-slate-400 dark:fill-slate-500 text-[10px] font-mono"
              >
                {mins}m
              </text>
            </g>
          );
        })}

        {data.map((d, i) => {
          const barH = (d.actualMs / maxVal) * plotH;
          const x = padL + i * colW + 4;
          const y = padT + plotH - barH;
          const bw = Math.max(6, colW - 8);
          const isHov = hoverIdx === i;
          return (
            <g
              key={d.hour}
              onMouseEnter={() => setHoverIdx(i)}
              onMouseLeave={() => setHoverIdx(null)}
              className="cursor-pointer"
            >
              <rect
                x={padL + i * colW}
                y={padT}
                width={colW}
                height={plotH}
                fill="transparent"
              />
              <rect
                x={x}
                y={y}
                width={bw}
                height={Math.max(1, barH)}
                rx="2"
                fill={isHov ? '#22D3EE' : '#06B6D4'}
                fillOpacity={d.actualMs > 0 ? (isHov ? 1 : 0.85) : 0.12}
              />
              {i % 3 === 0 && (
                <text
                  x={padL + i * colW + colW / 2}
                  y={height - 8}
                  textAnchor="middle"
                  className="fill-slate-500 dark:fill-slate-400 text-[10px] font-mono"
                >
                  {String(d.hour).padStart(2, '0')}
                </text>
              )}
            </g>
          );
        })}

        {data.length > 1 && (
          <polyline
            fill="none"
            stroke="#F59E0B"
            strokeWidth="1.75"
            strokeDasharray="4 3"
            points={avgPoints}
          />
        )}
      </svg>
      <div className="mt-1 flex items-center gap-5 text-xs text-slate-500 dark:text-slate-400">
        <span className="inline-flex items-center gap-1.5">
          <span className="inline-block w-3 h-2 rounded-xs bg-cyan-500" />
          Actual Hourly Screen-On
        </span>
        <span className="inline-flex items-center gap-1.5">
          <span className="inline-block w-4 h-0.5 border-t-2 border-dashed border-amber-500" />
          Historical Hourly Average
        </span>
      </div>
    </div>
  );
};

export const DualComparisonChart: React.FC<{
  items: Array<{
    label: string;
    primaryVal: number;
    secondaryVal?: number;
  }>;
  primaryLabel: string;
  secondaryLabel?: string;
  primaryColor?: string;
  secondaryColor?: string;
  formatValue: (v: number) => string;
}> = ({
  items,
  primaryLabel,
  secondaryLabel,
  primaryColor = '#06B6D4',
  secondaryColor = '#F59E0B',
  formatValue,
}) => {
  const [hoverIdx, setHoverIdx] = useState<number | null>(null);
  if (items.length === 0) {
    return (
      <div className="h-44 flex items-center justify-center text-xs text-slate-500 dark:text-slate-400 border border-dashed border-slate-200 dark:border-slate-800 rounded-lg">
        No recorded intervals in the selected range.
      </div>
    );
  }

  const maxVal = Math.max(
    1,
    ...items.map((d) => Math.max(d.primaryVal, d.secondaryVal ?? 0)),
  );
  const width = 680;
  const height = 190;
  const padL = 56;
  const padR = 14;
  const padT = 16;
  const padB = 28;
  const plotW = width - padL - padR;
  const plotH = height - padT - padB;
  const groupW = plotW / items.length;
  const hovered = hoverIdx !== null ? items[hoverIdx] : null;

  return (
    <div className="w-full">
      {hovered && (
        <div className="mb-2 flex flex-wrap items-center justify-between gap-2 rounded-lg border border-slate-200 dark:border-slate-800 bg-slate-50 dark:bg-[#0B1018] px-3 py-1.5 text-xs font-mono tabular-nums">
          <span className="font-semibold text-slate-900 dark:text-slate-100">{hovered.label}</span>
          <div className="flex items-center gap-4">
            <span style={{ color: primaryColor }}>
              {primaryLabel}: {formatValue(hovered.primaryVal)}
            </span>
            {secondaryLabel && hovered.secondaryVal !== undefined && (
              <span style={{ color: secondaryColor }}>
                {secondaryLabel}: {formatValue(hovered.secondaryVal)}
              </span>
            )}
          </div>
        </div>
      )}
      <svg viewBox={`0 0 ${width} ${height}`} className="w-full h-48 overflow-visible">
        {[0, 0.5, 1].map((frac) => {
          const y = padT + plotH - frac * plotH;
          return (
            <g key={frac}>
              <line
                x1={padL}
                y1={y}
                x2={width - padR}
                y2={y}
                stroke="currentColor"
                strokeDasharray={frac === 0 ? undefined : '2 3'}
                className="text-slate-200 dark:text-slate-800"
              />
              <text
                x={padL - 6}
                y={y + 3}
                textAnchor="end"
                className="fill-slate-400 dark:fill-slate-500 text-[10px] font-mono"
              >
                {formatValue(maxVal * frac)}
              </text>
            </g>
          );
        })}

        {items.map((d, i) => {
          const h1 = (d.primaryVal / maxVal) * plotH;
          const hasSec = d.secondaryVal !== undefined;
          const bw = hasSec ? Math.max(4, Math.min(16, groupW * 0.36)) : Math.max(6, Math.min(26, groupW * 0.6));
          const cx = padL + i * groupW + groupW / 2;
          const labelStep = Math.max(1, Math.ceil(items.length / 8));
          return (
            <g
              key={d.label + i}
              onMouseEnter={() => setHoverIdx(i)}
              onMouseLeave={() => setHoverIdx(null)}
              className="cursor-pointer"
            >
              <rect x={padL + i * groupW} y={padT} width={groupW} height={plotH} fill="transparent" />
              <rect
                x={hasSec ? cx - bw - 1 : cx - bw / 2}
                y={padT + plotH - h1}
                width={bw}
                height={Math.max(1, h1)}
                rx="2"
                fill={primaryColor}
                fillOpacity={hoverIdx === i ? 1 : 0.85}
              />
              {hasSec && (
                <rect
                  x={cx + 1}
                  y={padT + plotH - ((d.secondaryVal ?? 0) / maxVal) * plotH}
                  width={bw}
                  height={Math.max(1, ((d.secondaryVal ?? 0) / maxVal) * plotH)}
                  rx="2"
                  fill={secondaryColor}
                  fillOpacity={hoverIdx === i ? 1 : 0.85}
                />
              )}
              {i % labelStep === 0 && (
                <text
                  x={cx}
                  y={height - 8}
                  textAnchor="middle"
                  className="fill-slate-500 dark:fill-slate-400 text-[10px] font-mono"
                >
                  {d.label.slice(5)}
                </text>
              )}
            </g>
          );
        })}
      </svg>
      <div className="mt-1 flex items-center gap-5 text-xs text-slate-500 dark:text-slate-400">
        <span className="inline-flex items-center gap-1.5">
          <span className="inline-block w-3 h-2 rounded-xs" style={{ backgroundColor: primaryColor }} />
          {primaryLabel}
        </span>
        {secondaryLabel && (
          <span className="inline-flex items-center gap-1.5">
            <span className="inline-block w-3 h-2 rounded-xs" style={{ backgroundColor: secondaryColor }} />
            {secondaryLabel}
          </span>
        )}
      </div>
    </div>
  );
};

export const SessionMultiChart: React.FC<{
  samples: Array<{
    ts: number;
    pct: number;
    currentMa: number;
    voltageV: number;
    powerW: number;
    tempC: number;
    screenOn: boolean;
  }>;
  metric: 'powerW' | 'currentMa' | 'voltageV' | 'pct' | 'tempC';
}> = ({ samples, metric }) => {
  const [hoverIdx, setHoverIdx] = useState<number | null>(null);
  if (samples.length < 2) {
    return (
      <div className="h-44 flex items-center justify-center text-xs text-slate-500 dark:text-slate-400 border border-dashed border-slate-200 dark:border-slate-800 rounded-lg">
        Insufficient samples for time-series profile.
      </div>
    );
  }

  const values = samples.map((s) => (metric === 'currentMa' ? Math.abs(s.currentMa) : s[metric]));
  const minVal = metric === 'pct' ? 0 : Math.min(...values) * 0.9;
  const maxVal = metric === 'pct' ? 100 : Math.max(0.1, Math.max(...values) * 1.1);
  const span = Math.max(0.01, maxVal - minVal);

  const width = 680;
  const height = 190;
  const padL = 50;
  const padR = 14;
  const padT = 14;
  const padB = 26;
  const plotW = width - padL - padR;
  const plotH = height - padT - padB;

  const tMin = samples[0].ts;
  const tSpan = Math.max(1, samples[samples.length - 1].ts - tMin);

  const points = samples
    .map((s, i) => {
      const x = padL + ((s.ts - tMin) / tSpan) * plotW;
      const y = padT + plotH - ((values[i] - minVal) / span) * plotH;
      return `${x.toFixed(1)},${y.toFixed(1)}`;
    })
    .join(' ');

  const colorMap: Record<typeof metric, string> = {
    powerW: '#06B6D4',
    currentMa: '#10B981',
    voltageV: '#6366F1',
    pct: '#22C55E',
    tempC: '#F59E0B',
  };
  const unitMap: Record<typeof metric, string> = {
    powerW: 'W',
    currentMa: 'mA',
    voltageV: 'V',
    pct: '%',
    tempC: '°C',
  };

  const hov = hoverIdx !== null ? samples[hoverIdx] : null;

  return (
    <div className="w-full">
      {hov && (
        <div className="mb-2 flex flex-wrap items-center justify-between gap-2 rounded-lg border border-slate-200 dark:border-slate-800 bg-slate-50 dark:bg-[#0B1018] px-3 py-1.5 text-xs font-mono tabular-nums">
          <span>{formatShortTime(hov.ts)}</span>
          <div className="flex items-center gap-3">
            <span>{hov.pct.toFixed(1)}%</span>
            <span>{Math.abs(hov.currentMa)} mA</span>
            <span>{hov.powerW.toFixed(2)} W</span>
            <span>{hov.voltageV.toFixed(2)} V</span>
            <span>{hov.tempC.toFixed(1)} °C</span>
            <span className={hov.screenOn ? 'text-cyan-500' : 'text-slate-400'}>
              {hov.screenOn ? 'Screen On' : 'Screen Off'}
            </span>
          </div>
        </div>
      )}
      <svg viewBox={`0 0 ${width} ${height}`} className="w-full h-48 overflow-visible">
        {/* Screen-on background bands */}
        {samples.map((s, i) => {
          if (i === samples.length - 1 || !s.screenOn) return null;
          const x1 = padL + ((s.ts - tMin) / tSpan) * plotW;
          const x2 = padL + ((samples[i + 1].ts - tMin) / tSpan) * plotW;
          return (
            <rect
              key={`band-${i}`}
              x={x1}
              y={padT}
              width={Math.max(2, x2 - x1)}
              height={plotH}
              fill="#06B6D4"
              fillOpacity="0.08"
            />
          );
        })}

        {[0, 0.5, 1].map((frac) => {
          const y = padT + plotH - frac * plotH;
          const val = minVal + frac * span;
          return (
            <g key={frac}>
              <line
                x1={padL}
                y1={y}
                x2={width - padR}
                y2={y}
                stroke="currentColor"
                strokeDasharray="2 3"
                className="text-slate-200 dark:text-slate-800"
              />
              <text
                x={padL - 6}
                y={y + 3}
                textAnchor="end"
                className="fill-slate-400 dark:fill-slate-500 text-[10px] font-mono"
              >
                {val.toFixed(metric === 'voltageV' ? 2 : 1)} {unitMap[metric]}
              </text>
            </g>
          );
        })}

        <polyline fill="none" stroke={colorMap[metric]} strokeWidth="2.2" points={points} />

        {samples.map((s, i) => {
          const x = padL + ((s.ts - tMin) / tSpan) * plotW;
          const y = padT + plotH - ((values[i] - minVal) / span) * plotH;
          return (
            <g
              key={i}
              onMouseEnter={() => setHoverIdx(i)}
              onMouseLeave={() => setHoverIdx(null)}
              className="cursor-pointer"
            >
              <circle
                cx={x}
                cy={y}
                r={hoverIdx === i ? 5 : 2.5}
                fill={colorMap[metric]}
              />
              <rect x={x - 6} y={padT} width={12} height={plotH} fill="transparent" />
            </g>
          );
        })}

        <text x={padL} y={height - 6} className="fill-slate-400 text-[10px] font-mono">
          {formatShortTime(samples[0].ts)}
        </text>
        <text
          x={width - padR}
          y={height - 6}
          textAnchor="end"
          className="fill-slate-400 text-[10px] font-mono"
        >
          {formatShortTime(samples[samples.length - 1].ts)}
        </text>
      </svg>
      <div className="mt-1 text-[11px] text-slate-500 dark:text-slate-400">
        Shaded bands indicate screen-on intervals during the session.
      </div>
    </div>
  );
};
