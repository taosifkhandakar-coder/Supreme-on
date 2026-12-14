import React, { useRef, useState } from 'react';
import {
  Archive,
  Database,
  Download,
  RefreshCw,
  RotateCcw,
  ShieldCheck,
  Smartphone,
  Trash2,
  Upload,
} from 'lucide-react';
import { formatBytes, formatDateTime, triggerBrowserDownload } from '../utils/formatters';
import type { AppSettings } from '../core/types';

interface StorageStats {
  dbSizeBytes: number;
  totalHistoricalRecords: number;
  temporaryBytes: number;
  aggregateBytes: number;
  sessionHistoryBytes: number;
  counts: {
    rawForeground: number;
    rawScreenOff: number;
    rawBatterySamples: number;
    hourlyAggregates: number;
    dailyAggregates: number;
    batterySessions: number;
    usbEvents: number;
  };
  lastAggregationTs: number | null;
  lastCleanupTs: number | null;
  lastBackupTs: number | null;
}

export const SettingsView: React.FC<{
  settings: AppSettings;
  storage: StorageStats;
  onUpdateSettings: (patch: Partial<AppSettings>) => Promise<void>;
  onOpenWizard: () => void;
  onRefresh: () => void;
}> = ({ settings, storage, onUpdateSettings, onOpenWizard, onRefresh }) => {
  const [statusMsg, setStatusMsg] = useState<string | null>(null);
  const [confirmScope, setConfirmScope] = useState<string | null>(null);
  const [delStart, setDelStart] = useState('');
  const [delEnd, setDelEnd] = useState('');
  const fileInputRef = useRef<HTMLInputElement | null>(null);

  const toggleMonitor = async (key: keyof AppSettings['monitoringEnabled']) => {
    await onUpdateSettings({
      monitoringEnabled: {
        ...settings.monitoringEnabled,
        [key]: !settings.monitoringEnabled[key],
      },
    });
  };

  const toggleNotif = async (key: keyof AppSettings['notifications']) => {
    await onUpdateSettings({
      notifications: {
        ...settings.notifications,
        [key]: !settings.notifications[key],
      },
    });
  };

  const handleRunAggregationCleanup = async () => {
    const res = await fetch('/api/storage/aggregate-cleanup', { method: 'POST' });
    const json = await res.json();
    setStatusMsg(
      `Aggregation complete: ${json.result.updatedDaysCount} daily summaries updated; ${json.result.deletedRawSessions} expired raw sessions & ${json.result.deletedRawSamples} raw samples pruned safely (>24h).`,
    );
    onRefresh();
  };

  const handleConfirmDelete = async () => {
    if (!confirmScope) return;
    await fetch('/api/storage/delete', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        scope: confirmScope,
        startDate: delStart || undefined,
        endDate: delEnd || undefined,
      }),
    });
    setStatusMsg(`Deleted selected history (${confirmScope}). Independent histories preserved.`);
    setConfirmScope(null);
    onRefresh();
  };

  const handleFreshInstallReset = async () => {
    await fetch('/api/storage/fresh-install-reset', { method: 'POST' });
    setStatusMsg('Install epoch reset to current timestamp. Past data cleared and isolated.');
    onRefresh();
  };

  const handleReseedBaseline = async () => {
    await fetch('/api/storage/reseed', { method: 'POST' });
    setStatusMsg('Restored 21-day post-install telemetry baseline.');
    onRefresh();
  };

  const handleRestoreBackup = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) return;
    const arr = new Uint8Array(await file.arrayBuffer());
    let binary = '';
    for (let i = 0; i < arr.length; i++) {
      binary += String.fromCharCode(arr[i]);
    }
    const base64Zip = btoa(binary);
    const res = await fetch('/api/backup/restore', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ base64Zip }),
    });
    const json = await res.json();
    if (!res.ok) {
      setStatusMsg(`Restore error: ${json.error}`);
    } else {
      setStatusMsg('Backup integrity verified and SQLite database restored.');
      onRefresh();
    }
    e.target.value = '';
  };

  return (
    <div className="space-y-6">
      {/* Independent Monitoring Controls & Theme */}
      <section className="rounded-xl border border-slate-200 dark:border-[#1B2433] bg-white dark:bg-[#0E141E] p-6">
        <div className="flex flex-wrap items-center justify-between gap-3 pb-4 border-b border-slate-200 dark:border-slate-800">
          <div>
            <h2 className="text-base font-semibold text-slate-900 dark:text-slate-50">
              Monitoring Modules &amp; Interface
            </h2>
            <p className="text-xs text-slate-500 dark:text-slate-400 mt-0.5">
              Independently toggle tracking subsystems without disrupting unrelated monitors
            </p>
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <button
              type="button"
              onClick={onOpenWizard}
              className="inline-flex items-center gap-1.5 px-3 py-1.5 text-xs font-medium rounded-lg border border-slate-200 dark:border-slate-700 hover:bg-slate-100 dark:hover:bg-slate-800 whitespace-nowrap"
            >
              <ShieldCheck className="w-3.5 h-3.5 text-cyan-500" />
              Permission Setup Wizard
            </button>
            <button
              type="button"
              onClick={() =>
                onUpdateSettings({ theme: settings.theme === 'dark' ? 'light' : 'dark' })
              }
              className="px-3 py-1.5 text-xs font-medium rounded-lg bg-slate-900 dark:bg-slate-800 text-white hover:bg-slate-700 whitespace-nowrap"
            >
              Theme: {settings.theme === 'dark' ? 'OLED Dark' : 'Light'}
            </button>
          </div>
        </div>

        <div className="mt-4 grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3 text-xs">
          {(
            [
              ['appForeground', 'App Foreground Tracking'],
              ['screenTime', 'Screen-Time Tracking'],
              ['battery', 'Battery Monitoring'],
              ['network', 'Network Monitoring'],
              ['usb', 'USB Peripheral Tracking'],
              ['floatingTimer', 'Floating Timer (A/B/C/D)'],
              ['floatingInfoWindow', 'Floating Info Window'],
              ['autoRecovery', 'Automatic Service Recovery'],
            ] as const
          ).map(([key, label]) => (
            <label
              key={key}
              className="flex items-center justify-between gap-2 p-3 rounded-lg bg-slate-50 dark:bg-[#090D14] border border-slate-200/80 dark:border-slate-800/80 cursor-pointer"
            >
              <span className="text-slate-700 dark:text-slate-200 font-medium">{label}</span>
              <input
                type="checkbox"
                checked={settings.monitoringEnabled[key]}
                onChange={() => toggleMonitor(key)}
                className="rounded border-slate-400 text-cyan-600"
              />
            </label>
          ))}
        </div>

        <div className="mt-4 pt-4 border-t border-slate-200 dark:border-slate-800 flex flex-wrap items-center justify-between gap-4 text-xs">
          <label className="inline-flex items-center gap-2 cursor-pointer">
            <input
              type="checkbox"
              checked={settings.autoUiRefresh}
              onChange={(e) => onUpdateSettings({ autoUiRefresh: e.target.checked })}
              className="rounded border-slate-400 text-cyan-600"
            />
            <span>Automatic UI Refresh (Background monitoring runs independently)</span>
          </label>
          <span className="font-mono text-slate-500">
            Install Epoch: {formatDateTime(settings.installEpochTs)}
          </span>
        </div>
      </section>

      {/* Floating Timer & Info Window Customization */}
      <section className="rounded-xl border border-slate-200 dark:border-[#1B2433] bg-white dark:bg-[#0E141E] p-6">
        <h2 className="text-base font-semibold text-slate-900 dark:text-slate-50 pb-3 border-b border-slate-200 dark:border-slate-800">
          Floating Timer &amp; Information Window Customization
        </h2>

        <div className="mt-4 grid grid-cols-1 lg:grid-cols-2 gap-6 text-xs">
          <div className="space-y-3">
            <p className="font-medium text-slate-800 dark:text-slate-200">
              Floating Timer (Values-Only 4-Row Layout)
            </p>
            <div className="grid grid-cols-2 gap-3">
              <label className="block">
                <span className="text-slate-500">Active Mode</span>
                <select
                  value={settings.floatingTimerConfig.mode}
                  onChange={(e) =>
                    onUpdateSettings({
                      floatingTimerConfig: {
                        ...settings.floatingTimerConfig,
                        mode: e.target.value as 'A' | 'B' | 'C' | 'D',
                      },
                    })
                  }
                  className="mt-1 w-full rounded-lg border border-slate-200 dark:border-slate-700 bg-slate-50 dark:bg-[#090D14] px-2.5 py-1.5"
                >
                  <option value="A">A — Today Screen-On</option>
                  <option value="B">B — Foreground App</option>
                  <option value="C">C — Discharging Session</option>
                  <option value="D">D — Activation Counter</option>
                </select>
              </label>

              <label className="block">
                <span className="text-slate-500">Time Format</span>
                <select
                  value={settings.floatingTimerConfig.timeFormat}
                  onChange={(e) =>
                    onUpdateSettings({
                      floatingTimerConfig: {
                        ...settings.floatingTimerConfig,
                        timeFormat: e.target.value as 'full' | 'compact',
                      },
                    })
                  }
                  className="mt-1 w-full rounded-lg border border-slate-200 dark:border-slate-700 bg-slate-50 dark:bg-[#090D14] px-2.5 py-1.5"
                >
                  <option value="full">Full (HH:MM:SS)</option>
                  <option value="compact">Compact (02:35 / +45:32)</option>
                </select>
              </label>

              <label className="block">
                <span className="text-slate-500">Text Hex Color</span>
                <input
                  type="text"
                  value={settings.floatingTimerConfig.textColor}
                  onChange={(e) =>
                    onUpdateSettings({
                      floatingTimerConfig: {
                        ...settings.floatingTimerConfig,
                        textColor: e.target.value,
                      },
                    })
                  }
                  className="mt-1 w-full rounded-lg border border-slate-200 dark:border-slate-700 bg-slate-50 dark:bg-[#090D14] px-2.5 py-1.5 font-mono"
                />
              </label>

              <label className="block">
                <span className="text-slate-500">Background Hex Color</span>
                <input
                  type="text"
                  value={settings.floatingTimerConfig.bgColor}
                  onChange={(e) =>
                    onUpdateSettings({
                      floatingTimerConfig: {
                        ...settings.floatingTimerConfig,
                        bgColor: e.target.value,
                      },
                    })
                  }
                  className="mt-1 w-full rounded-lg border border-slate-200 dark:border-slate-700 bg-slate-50 dark:bg-[#090D14] px-2.5 py-1.5 font-mono"
                />
              </label>
            </div>

            <div className="flex flex-wrap items-center gap-4 pt-1">
              <label className="inline-flex items-center gap-1.5 cursor-pointer">
                <input
                  type="checkbox"
                  checked={settings.floatingTimerConfig.bgEnabled}
                  onChange={(e) =>
                    onUpdateSettings({
                      floatingTimerConfig: {
                        ...settings.floatingTimerConfig,
                        bgEnabled: e.target.checked,
                      },
                    })
                  }
                />
                Show Background
              </label>
              <label className="inline-flex items-center gap-2">
                <span className="text-slate-500">Opacity</span>
                <input
                  type="range"
                  min={0.3}
                  max={1}
                  step={0.05}
                  value={settings.floatingTimerConfig.opacity}
                  onChange={(e) =>
                    onUpdateSettings({
                      floatingTimerConfig: {
                        ...settings.floatingTimerConfig,
                        opacity: Number(e.target.value),
                      },
                    })
                  }
                />
              </label>
            </div>
          </div>

          <div className="space-y-3">
            <p className="font-medium text-slate-800 dark:text-slate-200">
              Floating Information Window
            </p>
            <div className="grid grid-cols-2 gap-3">
              <label className="inline-flex items-center gap-2 cursor-pointer p-2 rounded-lg bg-slate-50 dark:bg-[#090D14]">
                <input
                  type="checkbox"
                  checked={settings.floatingInfoConfig.valueOnly}
                  onChange={(e) =>
                    onUpdateSettings({
                      floatingInfoConfig: {
                        ...settings.floatingInfoConfig,
                        valueOnly: e.target.checked,
                      },
                    })
                  }
                />
                Value-Only Display
              </label>
              <label className="inline-flex items-center gap-2 cursor-pointer p-2 rounded-lg bg-slate-50 dark:bg-[#090D14]">
                <input
                  type="checkbox"
                  checked={settings.floatingInfoConfig.iconBased}
                  onChange={(e) =>
                    onUpdateSettings({
                      floatingInfoConfig: {
                        ...settings.floatingInfoConfig,
                        iconBased: e.target.checked,
                      },
                    })
                  }
                />
                Icon-Based Rows
              </label>
              <label className="inline-flex items-center gap-2 cursor-pointer p-2 rounded-lg bg-slate-50 dark:bg-[#090D14]">
                <input
                  type="checkbox"
                  checked={settings.floatingInfoConfig.autoCornerShift}
                  onChange={(e) =>
                    onUpdateSettings({
                      floatingInfoConfig: {
                        ...settings.floatingInfoConfig,
                        autoCornerShift: e.target.checked,
                      },
                    })
                  }
                />
                Auto Corner Shift
              </label>
              <label className="inline-flex items-center gap-2 cursor-pointer p-2 rounded-lg bg-slate-50 dark:bg-[#090D14]">
                <input
                  type="checkbox"
                  checked={settings.floatingInfoConfig.nonTouchable}
                  onChange={(e) =>
                    onUpdateSettings({
                      floatingInfoConfig: {
                        ...settings.floatingInfoConfig,
                        nonTouchable: e.target.checked,
                      },
                    })
                  }
                />
                Non-Touchable Pass-Through
              </label>
            </div>
          </div>
        </div>
      </section>

      {/* Storage Management, Aggregation, CSV & ZIP Backup + Android Studio ZIP */}
      <section className="rounded-xl border border-slate-200 dark:border-[#1B2433] bg-white dark:bg-[#0E141E] p-6">
        <div className="flex flex-wrap items-center justify-between gap-3 pb-4 border-b border-slate-200 dark:border-slate-800">
          <div className="flex items-center gap-2">
            <Database className="w-4 h-4 text-cyan-500" />
            <div>
              <h2 className="text-base font-semibold text-slate-900 dark:text-slate-50">
                SQLite Storage Management, Aggregation &amp; Backup
              </h2>
              <p className="text-xs text-slate-500 dark:text-slate-400">
                Permanent hourly/daily summaries retained · Raw sessions pruned automatically 24h after completion
              </p>
            </div>
          </div>

          <button
            type="button"
            onClick={handleRunAggregationCleanup}
            className="inline-flex items-center gap-1.5 px-3 py-1.5 text-xs font-medium rounded-lg bg-cyan-600 text-white hover:bg-cyan-500 whitespace-nowrap"
          >
            <RefreshCw className="w-3.5 h-3.5" />
            Run Hourly Aggregation &amp; 24h Cleanup
          </button>
        </div>

        {statusMsg && <p className="mt-3 text-xs font-mono text-cyan-600 dark:text-cyan-400">{statusMsg}</p>}

        <div className="mt-4 grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-6 gap-4 text-xs">
          <div>
            <p className="text-slate-500">SQLite DB Size</p>
            <p className="mt-1 font-mono text-base font-semibold text-slate-900 dark:text-slate-100">
              {formatBytes(storage.dbSizeBytes)}
            </p>
          </div>
          <div>
            <p className="text-slate-500">Total Records</p>
            <p className="mt-1 font-mono text-base font-semibold text-slate-900 dark:text-slate-100">
              {storage.totalHistoricalRecords.toLocaleString()}
            </p>
          </div>
          <div>
            <p className="text-slate-500">Temp / Raw Queue</p>
            <p className="mt-1 font-mono text-base font-semibold text-amber-600 dark:text-amber-400">
              {formatBytes(storage.temporaryBytes)}
            </p>
            <p className="font-mono text-[11px] text-slate-500">
              {storage.counts.rawForeground} raw fg · {storage.counts.rawBatterySamples} samples
            </p>
          </div>
          <div>
            <p className="text-slate-500">Permanent Aggregates</p>
            <p className="mt-1 font-mono text-base font-semibold text-emerald-600 dark:text-emerald-400">
              {formatBytes(storage.aggregateBytes)}
            </p>
            <p className="font-mono text-[11px] text-slate-500">
              {storage.counts.dailyAggregates} days · {storage.counts.hourlyAggregates} hours
            </p>
          </div>
          <div>
            <p className="text-slate-500">Last Aggregation</p>
            <p className="mt-1 font-mono text-xs text-slate-700 dark:text-slate-300">
              {formatDateTime(storage.lastAggregationTs)}
            </p>
          </div>
          <div>
            <p className="text-slate-500">Last Backup</p>
            <p className="mt-1 font-mono text-xs text-slate-700 dark:text-slate-300">
              {formatDateTime(storage.lastBackupTs)}
            </p>
          </div>
        </div>

        <div className="mt-5 pt-4 border-t border-slate-200 dark:border-slate-800 flex flex-wrap items-center gap-2.5">
          <button
            type="button"
            onClick={() =>
              triggerBrowserDownload('/api/export/csv?type=daily_summary', 'supremeon-daily-summary.csv')
            }
            className="inline-flex items-center gap-1.5 px-3 py-2 text-xs font-medium rounded-lg border border-slate-200 dark:border-slate-700 hover:bg-slate-100 dark:hover:bg-slate-800 whitespace-nowrap"
          >
            <Download className="w-3.5 h-3.5" />
            Export Daily Summary CSV
          </button>

          <button
            type="button"
            onClick={() => triggerBrowserDownload('/api/backup/export', 'supremeon-backup.zip')}
            className="inline-flex items-center gap-1.5 px-3 py-2 text-xs font-medium rounded-lg border border-slate-200 dark:border-slate-700 hover:bg-slate-100 dark:hover:bg-slate-800 whitespace-nowrap"
          >
            <Archive className="w-3.5 h-3.5" />
            Export Full Backup (.zip)
          </button>

          <button
            type="button"
            onClick={() => fileInputRef.current?.click()}
            className="inline-flex items-center gap-1.5 px-3 py-2 text-xs font-medium rounded-lg border border-slate-200 dark:border-slate-700 hover:bg-slate-100 dark:hover:bg-slate-800 whitespace-nowrap"
          >
            <Upload className="w-3.5 h-3.5" />
            Restore Backup (.zip)
          </button>
          <input
            ref={fileInputRef}
            type="file"
            accept=".zip"
            onChange={handleRestoreBackup}
            className="hidden"
          />

          <button
            type="button"
            onClick={() =>
              triggerBrowserDownload('/api/deliverables/android-zip', 'SupremeON-Android-Project.zip')
            }
            className="inline-flex items-center gap-1.5 px-3 py-2 text-xs font-medium rounded-lg bg-slate-900 dark:bg-slate-800 text-white hover:bg-slate-700 whitespace-nowrap"
          >
            <Smartphone className="w-3.5 h-3.5 text-cyan-400" />
            Download Code on the Go / Android Project (.zip)
          </button>
        </div>

        <p className="mt-3 text-[11px] text-slate-500 dark:text-slate-400">
          Code on the Go (Phone-only build): Extract the ZIP, open the inner{' '}
          <span className="font-mono text-slate-700 dark:text-slate-300">SupremeON-Android</span>{' '}
          folder (containing <span className="font-mono">settings.gradle.kts</span>) via Open Existing Project, allow Gradle Sync to finish online once, and tap Run.
        </p>
      </section>

      {/* Selective History Deletion & Fresh Install Testing */}
      <section className="rounded-xl border border-slate-200 dark:border-[#1B2433] bg-white dark:bg-[#0E141E] p-6">
        <div className="flex flex-wrap items-center justify-between gap-3 pb-4 border-b border-slate-200 dark:border-slate-800">
          <div>
            <h2 className="text-base font-semibold text-slate-900 dark:text-slate-50">
              Independent History Management &amp; Alerts
            </h2>
            <p className="text-xs text-slate-500 dark:text-slate-400 mt-0.5">
              Deleting screen-time or battery records never touches USB or charging history unless explicitly selected
            </p>
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <button
              type="button"
              onClick={handleFreshInstallReset}
              className="inline-flex items-center gap-1.5 px-3 py-1.5 text-xs font-medium rounded-lg border border-amber-500/40 text-amber-600 dark:text-amber-400 hover:bg-amber-500/10 whitespace-nowrap"
            >
              <RotateCcw className="w-3.5 h-3.5" />
              Simulate Fresh Install (Zero Past Data)
            </button>
            <button
              type="button"
              onClick={handleReseedBaseline}
              className="px-3 py-1.5 text-xs font-medium rounded-lg border border-slate-200 dark:border-slate-700 hover:bg-slate-100 dark:hover:bg-slate-800 whitespace-nowrap"
            >
              Restore Sample History
            </button>
          </div>
        </div>

        <div className="mt-4 flex flex-wrap items-center gap-3 text-xs">
          <label className="flex items-center gap-1.5">
            <span className="text-slate-500">Optional From:</span>
            <input
              type="date"
              value={delStart}
              onChange={(e) => setDelStart(e.target.value)}
              className="rounded-lg border border-slate-200 dark:border-slate-700 bg-slate-50 dark:bg-[#090D14] px-2 py-1 font-mono"
            />
          </label>
          <label className="flex items-center gap-1.5">
            <span className="text-slate-500">To:</span>
            <input
              type="date"
              value={delEnd}
              onChange={(e) => setDelEnd(e.target.value)}
              className="rounded-lg border border-slate-200 dark:border-slate-700 bg-slate-50 dark:bg-[#090D14] px-2 py-1 font-mono"
            />
          </label>
        </div>

        <div className="mt-4 flex flex-wrap items-center gap-2">
          {(
            [
              ['usage', 'Delete App Usage'],
              ['screentime', 'Delete Screen-Time'],
              ['battery', 'Delete Battery Discharge'],
              ['health', 'Delete Health Estimates'],
              ['network', 'Delete Network History'],
              ['usb', 'Delete USB History'],
              ['charging', 'Delete Charging History'],
              ['all', 'Delete Complete History'],
            ] as const
          ).map(([scope, label]) => (
            <button
              key={scope}
              type="button"
              onClick={() => setConfirmScope(scope)}
              className={`inline-flex items-center gap-1.5 px-3 py-1.5 text-xs font-medium rounded-lg border whitespace-nowrap ${
                scope === 'all'
                  ? 'border-rose-500/40 text-rose-600 dark:text-rose-400 hover:bg-rose-500/10'
                  : 'border-slate-200 dark:border-slate-700 text-slate-700 dark:text-slate-300 hover:bg-slate-100 dark:hover:bg-slate-800'
              }`}
            >
              <Trash2 className="w-3 h-3" />
              {label}
            </button>
          ))}
        </div>

        {confirmScope && (
          <div className="mt-4 p-4 rounded-lg border border-rose-500/40 bg-rose-500/5 flex flex-wrap items-center justify-between gap-3 text-xs">
            <span className="text-slate-800 dark:text-slate-200">
              Confirm permanent deletion for scope <strong>{confirmScope}</strong>
              {delStart && delEnd ? ` (${delStart} to ${delEnd})` : ' (all dates)'}?
            </span>
            <div className="flex items-center gap-2">
              <button
                type="button"
                onClick={() => setConfirmScope(null)}
                className="px-3 py-1.5 rounded-lg border border-slate-200 dark:border-slate-700"
              >
                Cancel
              </button>
              <button
                type="button"
                onClick={handleConfirmDelete}
                className="px-3 py-1.5 rounded-lg bg-rose-600 text-white hover:bg-rose-500"
              >
                Confirm Delete
              </button>
            </div>
          </div>
        )}

        {/* Notification Toggles */}
        <div className="mt-6 pt-4 border-t border-slate-200 dark:border-slate-800">
          <p className="text-xs font-medium text-slate-700 dark:text-slate-300 mb-3">
            Optional Notification Alerts
          </p>
          <div className="grid grid-cols-2 sm:grid-cols-4 gap-2.5 text-xs">
            {(
              [
                ['excessiveScreenTime', 'Excessive Screen Time'],
                ['highAppUsage', 'High App Usage'],
                ['highMobileData', 'High Mobile Data'],
                ['monthlyDataThreshold', 'Monthly Data Threshold'],
                ['highBatteryTemp', 'High Battery Temp'],
                ['unusualDischarge', 'Unusual Discharge'],
                ['monitoringInterruption', 'Service Interruption'],
                ['permissionRevocation', 'Permission Revocation'],
              ] as const
            ).map(([k, label]) => (
              <label key={k} className="inline-flex items-center gap-2 cursor-pointer">
                <input
                  type="checkbox"
                  checked={settings.notifications[k]}
                  onChange={() => toggleNotif(k)}
                  className="rounded border-slate-400 text-cyan-600"
                />
                <span className="text-slate-600 dark:text-slate-400">{label}</span>
              </label>
            ))}
          </div>
        </div>
      </section>
    </div>
  );
};
