import React, { useEffect, useRef, useState } from 'react';
import { Battery, Cpu, Flame, Move, Wifi, Zap } from 'lucide-react';
import { computeRemainingRuntimeSec } from '../core/batteryPhysics';
import { formatTimerCompact, formatTimerFull } from '../utils/formatters';
import type { AppSettings, BatterySessionSummary } from '../core/types';

interface FloatingOverlaysProps {
  settings: AppSettings;
  liveBattery: {
    pct: number;
    remainingMah: number | null;
    currentMa: number;
    voltageV: number;
    powerW: number;
    tempC: number;
    isCharging: boolean;
  };
  todayActivity: {
    screenOnMs: number;
    appAttributedDischargeMah: number | null;
  };
  topApp: {
    appName: string;
    foregroundMs: number;
    attributedMah: number;
    avgPowerW: number | null;
  } | null;
  currentSession: BatterySessionSummary | null;
  allAppAvgPowerW: number | null;
  onUpdateSettings: (patch: Partial<AppSettings>) => void;
}

export const FloatingOverlays: React.FC<FloatingOverlaysProps> = ({
  settings,
  liveBattery,
  todayActivity,
  topApp,
  currentSession,
  allAppAvgPowerW,
  onUpdateSettings,
}) => {
  const timerCfg = settings.floatingTimerConfig;
  const infoCfg = settings.floatingInfoConfig;

  // Mode D activation-based counters (resets to zero every activation)
  const [modeDStart, setModeDStart] = useState<{
    ts: number;
    mahStart: number;
  } | null>(null);
  const [prevStandardMode, setPrevStandardMode] = useState<'A' | 'B' | 'C'>('A');
  const [nowTick, setNowTick] = useState(() => Date.now());
  const [cornerIdx, setCornerIdx] = useState(0);

  const holdTimerRef = useRef<number | null>(null);
  const heldLongEnoughRef = useRef(false);
  const dragRef = useRef<{
    target: 'timer' | 'info';
    startX: number;
    startY: number;
    origX: number;
    origY: number;
  } | null>(null);
  const [timerPos, setTimerPos] = useState({ x: timerCfg.x, y: timerCfg.y });
  const [infoPos, setInfoPos] = useState({ x: infoCfg.x, y: infoCfg.y });

  useEffect(() => {
    setTimerPos({ x: timerCfg.x, y: timerCfg.y });
  }, [timerCfg.x, timerCfg.y]);

  useEffect(() => {
    setInfoPos({ x: infoCfg.x, y: infoCfg.y });
  }, [infoCfg.x, infoCfg.y]);

  useEffect(() => {
    if (!settings.monitoringEnabled.floatingTimer && !settings.monitoringEnabled.floatingInfoWindow) {
      return;
    }
    const id = window.setInterval(() => setNowTick(Date.now()), 1000);
    return () => window.clearInterval(id);
  }, [settings.monitoringEnabled.floatingTimer, settings.monitoringEnabled.floatingInfoWindow]);

  // Automatic corner shifting for Floating Info Window
  useEffect(() => {
    if (!settings.monitoringEnabled.floatingInfoWindow || !infoCfg.autoCornerShift) return;
    const id = window.setInterval(() => {
      setCornerIdx((c) => (c + 1) % 4);
    }, Math.max(5, infoCfg.cornerShiftIntervalSec) * 1000);
    return () => window.clearInterval(id);
  }, [
    settings.monitoringEnabled.floatingInfoWindow,
    infoCfg.autoCornerShift,
    infoCfg.cornerShiftIntervalSec,
  ]);

  useEffect(() => {
    const onMove = (e: PointerEvent) => {
      if (!dragRef.current) return;
      const dx = e.clientX - dragRef.current.startX;
      const dy = e.clientY - dragRef.current.startY;
      const nx = Math.max(8, Math.min(window.innerWidth - 160, dragRef.current.origX + dx));
      const ny = Math.max(8, Math.min(window.innerHeight - 140, dragRef.current.origY + dy));
      if (dragRef.current.target === 'timer') {
        setTimerPos({ x: nx, y: ny });
      } else {
        setInfoPos({ x: nx, y: ny });
      }
    };
    const onUp = () => {
      if (!dragRef.current) return;
      const tgt = dragRef.current.target;
      dragRef.current = null;
      if (tgt === 'timer') {
        onUpdateSettings({
          floatingTimerConfig: { ...timerCfg, x: timerPos.x, y: timerPos.y },
        });
      } else {
        onUpdateSettings({
          floatingInfoConfig: { ...infoCfg, x: infoPos.x, y: infoPos.y },
        });
      }
    };
    window.addEventListener('pointermove', onMove);
    window.addEventListener('pointerup', onUp);
    return () => {
      window.removeEventListener('pointermove', onMove);
      window.removeEventListener('pointerup', onUp);
    };
  });

  const formatT = (ms: number) =>
    timerCfg.timeFormat === 'compact' ? formatTimerCompact(ms) : formatTimerFull(ms);

  // Compute the 4 value-only rows for Modes A, B, C, D (Part 10 §34-36)
  const getTimerRows = (): [string, string, string, string] => {
    const mode = timerCfg.mode;
    if (mode === 'A') {
      const mah = Math.round(todayActivity.appAttributedDischargeMah ?? 0);
      const pwr = allAppAvgPowerW ?? 0;
      const remSec = computeRemainingRuntimeSec(
        liveBattery.remainingMah,
        liveBattery.voltageV,
        allAppAvgPowerW,
      );
      return [
        `A${mah}`,
        formatT(todayActivity.screenOnMs),
        pwr.toFixed(2),
        remSec !== null ? formatT(remSec * 1000) : '--:--:--',
      ];
    }
    if (mode === 'B') {
      const mah = Math.round(topApp?.attributedMah ?? 0);
      const fgMs = topApp?.foregroundMs ?? 0;
      const pwr = topApp?.avgPowerW ?? 0;
      const remSec = computeRemainingRuntimeSec(
        liveBattery.remainingMah,
        liveBattery.voltageV,
        topApp?.avgPowerW ?? null,
      );
      return [
        `B${mah}`,
        formatT(fgMs),
        pwr.toFixed(2),
        remSec !== null ? formatT(remSec * 1000) : '--:--:--',
      ];
    }
    if (mode === 'C') {
      const mah = Math.round(currentSession?.estimatedMah ?? 0);
      const durMs = currentSession?.screenOnDurationMs ?? 0;
      const pwr = currentSession?.avgPowerW ?? 0;
      const remSec = computeRemainingRuntimeSec(
        liveBattery.remainingMah,
        liveBattery.voltageV,
        currentSession?.avgPowerW ?? null,
      );
      return [
        `C${mah}`,
        formatT(durMs),
        pwr.toFixed(2),
        remSec !== null ? formatT(remSec * 1000) : '--:--:--',
      ];
    }
    // Mode D: Activation-based resettable counters
    const elapsedMs = modeDStart ? Math.max(0, nowTick - modeDStart.ts) : 0;
    const activePwr = allAppAvgPowerW ?? liveBattery.powerW;
    const mahSince = modeDStart
      ? Math.max(0, Number(((activePwr * (elapsedMs / 1000)) / (liveBattery.voltageV * 3.6)).toFixed(1)))
      : 0;
    const remSec = computeRemainingRuntimeSec(
      liveBattery.remainingMah,
      liveBattery.voltageV,
      activePwr,
    );
    return [
      `D${mahSince.toFixed(1)}`,
      formatT(elapsedMs),
      activePwr.toFixed(2),
      remSec !== null ? formatT(remSec * 1000) : '--:--:--',
    ];
  };

  const handleTimerTapStart = () => {
    heldLongEnoughRef.current = false;
    holdTimerRef.current = window.setTimeout(() => {
      heldLongEnoughRef.current = true;
      // 2-second tap-and-hold toggles Mode D
      if (timerCfg.mode === 'D') {
        setModeDStart(null);
        onUpdateSettings({
          floatingTimerConfig: { ...timerCfg, mode: prevStandardMode },
        });
      } else {
        setPrevStandardMode(timerCfg.mode as 'A' | 'B' | 'C');
        setModeDStart({
          ts: Date.now(),
          mahStart: liveBattery.remainingMah ?? 0,
        });
        onUpdateSettings({
          floatingTimerConfig: { ...timerCfg, mode: 'D' },
        });
      }
    }, 2000);
  };

  const handleTimerTapEnd = () => {
    if (holdTimerRef.current !== null) {
      window.clearTimeout(holdTimerRef.current);
      holdTimerRef.current = null;
    }
    if (heldLongEnoughRef.current) return;
    // Normal tap cycles standard modes A -> B -> C (or D if active)
    const order: Array<'A' | 'B' | 'C' | 'D'> = modeDStart ? ['A', 'B', 'C', 'D'] : ['A', 'B', 'C'];
    const idx = order.indexOf(timerCfg.mode);
    const next = order[(idx + 1) % order.length];
    onUpdateSettings({
      floatingTimerConfig: { ...timerCfg, mode: next },
    });
  };

  const cornerCoords = [
    { x: 20, y: 84 },
    { x: Math.max(20, (typeof window !== 'undefined' ? window.innerWidth : 1200) - infoCfg.width - 20), y: 84 },
    { x: Math.max(20, (typeof window !== 'undefined' ? window.innerWidth : 1200) - infoCfg.width - 20), y: Math.max(120, (typeof window !== 'undefined' ? window.innerHeight : 800) - infoCfg.height - 96) },
    { x: 20, y: Math.max(120, (typeof window !== 'undefined' ? window.innerHeight : 800) - infoCfg.height - 96) },
  ];

  const effectiveInfoPos = infoCfg.autoCornerShift ? cornerCoords[cornerIdx] : infoPos;
  const rows = getTimerRows();

  const renderInfoRow = (rowKey: AppSettings['floatingInfoConfig']['rows'][number]) => {
    switch (rowKey) {
      case 'battery_pct':
        return { icon: <Battery className="w-3.5 h-3.5" />, label: 'Batt', val: `${liveBattery.pct.toFixed(0)}%` };
      case 'current_ma':
        return { icon: <Zap className="w-3.5 h-3.5" />, label: 'Curr', val: `${liveBattery.currentMa} mA` };
      case 'power_w':
        return { icon: <Cpu className="w-3.5 h-3.5" />, label: 'Power', val: `${liveBattery.powerW.toFixed(2)} W` };
      case 'temp_c':
        return { icon: <Flame className="w-3.5 h-3.5" />, label: 'Temp', val: `${liveBattery.tempC.toFixed(1)} °C` };
      case 'fg_app':
        return { icon: <Move className="w-3.5 h-3.5" />, label: 'App', val: topApp?.appName ?? 'Idle' };
      case 'net_speed':
        return { icon: <Wifi className="w-3.5 h-3.5" />, label: 'Net', val: navigator.onLine ? 'Online' : 'Offline' };
    }
  };

  return (
    <>
      {settings.monitoringEnabled.floatingTimer && (
        <div
          data-testid="floating-timer-overlay"
          style={{
            left: timerPos.x,
            top: timerPos.y,
            color: timerCfg.textColor,
            backgroundColor: timerCfg.bgEnabled ? timerCfg.bgColor : 'transparent',
            opacity: timerCfg.opacity,
            fontSize: `${timerCfg.textSizePx}px`,
            fontWeight: timerCfg.fontWeight,
          }}
          className="fixed z-40 rounded-xl border border-slate-700/60 shadow-lg select-none font-mono tabular-nums"
        >
          <div className="flex items-center justify-between gap-2 px-2 pt-1.5 pb-0.5">
            <button
              type="button"
              aria-label="Drag floating timer"
              onPointerDown={(e) => {
                e.preventDefault();
                dragRef.current = {
                  target: 'timer',
                  startX: e.clientX,
                  startY: e.clientY,
                  origX: timerPos.x,
                  origY: timerPos.y,
                };
              }}
              className="cursor-grab active:cursor-grabbing opacity-60 hover:opacity-100 p-0.5"
            >
              <Move className="w-3 h-3" />
            </button>
            <button
              type="button"
              aria-label="Cycle floating timer mode"
              onPointerDown={handleTimerTapStart}
              onPointerUp={handleTimerTapEnd}
              onClick={(e) => e.stopPropagation()}
              title="Tap to cycle A/B/C · Hold 2s for Mode D"
              className="text-[10px] opacity-70 hover:opacity-100 px-1 rounded border border-current/30"
            >
              {timerCfg.mode}
            </button>
          </div>
          <button
            type="button"
            aria-label="Floating timer readout"
            onPointerDown={handleTimerTapStart}
            onPointerUp={handleTimerTapEnd}
            className="w-full text-left px-3 pb-2 pt-0.5 flex flex-col leading-tight cursor-pointer"
          >
            <span>{rows[0]}</span>
            <span>{rows[1]}</span>
            <span>{rows[2]}</span>
            <span>{rows[3]}</span>
          </button>
        </div>
      )}

      {settings.monitoringEnabled.floatingInfoWindow && (
        <div
          data-testid="floating-info-overlay"
          style={{
            left: effectiveInfoPos.x,
            top: effectiveInfoPos.y,
            width: infoCfg.width,
            minHeight: infoCfg.height,
            color: infoCfg.textColor,
            backgroundColor: infoCfg.bgEnabled ? infoCfg.bgColor : 'transparent',
            opacity: infoCfg.opacity,
            fontSize: `${infoCfg.textSizePx}px`,
            pointerEvents: infoCfg.nonTouchable ? 'none' : 'auto',
          }}
          className="fixed z-40 rounded-xl border border-slate-700/60 shadow-lg p-2.5 select-none font-mono tabular-nums"
        >
          {!infoCfg.nonTouchable && !infoCfg.autoCornerShift && (
            <div className="flex items-center justify-between mb-1 opacity-70">
              <span className="text-[10px]">Info Window</span>
              <button
                type="button"
                aria-label="Drag floating info window"
                onPointerDown={(e) => {
                  e.preventDefault();
                  dragRef.current = {
                    target: 'info',
                    startX: e.clientX,
                    startY: e.clientY,
                    origX: infoPos.x,
                    origY: infoPos.y,
                  };
                }}
                className="cursor-grab active:cursor-grabbing p-0.5"
              >
                <Move className="w-3 h-3" />
              </button>
            </div>
          )}
          <div className="space-y-1">
            {infoCfg.rows.map((rk) => {
              const r = renderInfoRow(rk);
              return (
                <div key={rk} className="flex items-center justify-between gap-2">
                  <span className="inline-flex items-center gap-1.5 opacity-75">
                    {infoCfg.iconBased && r.icon}
                    {!infoCfg.valueOnly && <span>{r.label}</span>}
                  </span>
                  <span className="font-semibold truncate">{r.val}</span>
                </div>
              );
            })}
          </div>
        </div>
      )}
    </>
  );
};
