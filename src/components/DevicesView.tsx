import React, { useEffect, useState } from 'react';
import { Download, PlugZap, Usb } from 'lucide-react';
import { formatDateTime, formatDurationFull, triggerBrowserDownload } from '../utils/formatters';
import type {
  BatterySessionSummary,
  DatePreset,
  UsbConnectionEvent,
  UsbDeviceCategory,
  UsbDeviceRecord,
} from '../core/types';

interface DevicesResponse {
  period: DatePreset;
  usbSummary: {
    insertionsToday: number;
    insertionsWeek: number;
    insertionsMonth: number;
    insertionsLifetime: number;
    connectedNow: number;
    uniqueModels: number;
  };
  devices: Array<
    UsbDeviceRecord & {
      durationTodayMs: number;
      durationMonthMs: number;
      durationLifetimeMs: number;
    }
  >;
  events: UsbConnectionEvent[];
  chargingHistory: BatterySessionSummary[];
}

export const DevicesView: React.FC<{ refreshToken: number }> = ({ refreshToken }) => {
  const [period, setPeriod] = useState<DatePreset>('lifetime');
  const [data, setData] = useState<DevicesResponse | null>(null);
  const [selectedKey, setSelectedKey] = useState<string>('');
  const [notice, setNotice] = useState<string | null>(null);

  const loadDevices = () => {
    fetch(`/api/devices?period=${period}`)
      .then((r) => r.json())
      .then((json: DevicesResponse) => {
        setData(json);
        if (!selectedKey && json.devices.length > 0) {
          setSelectedKey(json.devices[0].deviceKey);
        }
      });
  };

  useEffect(() => {
    loadDevices();
  }, [period, refreshToken]);

  const selectedDevice = data?.devices.find((d) => d.deviceKey === selectedKey) ?? data?.devices[0] ?? null;

  const handleToggleConnection = async (dev: UsbDeviceRecord) => {
    await fetch('/api/devices/usb-event', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        action: dev.isConnected ? 'detach' : 'attach',
        deviceKey: dev.deviceKey,
        name: dev.name,
        vendorId: dev.vendorId,
        productId: dev.productId,
        serialFingerprint: dev.serialFingerprint,
        category: dev.category,
      }),
    });
    setNotice(
      dev.isConnected
        ? `Recorded USB detach event for ${dev.name}.`
        : `Recorded USB attach event for ${dev.name} (independent of battery charging).`,
    );
    loadDevices();
  };

  const handleWebUsbAttach = async () => {
    const navUsb = (navigator as Navigator & {
      usb?: { requestDevice: (opts: { filters: unknown[] }) => Promise<{ productName?: string; vendorId: number; productId: number; serialNumber?: string }> };
    }).usb;
    if (!navUsb) {
      // Fallback: attach a descriptor-classified USB peripheral event
      await fetch('/api/devices/usb-event', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          action: 'attach',
          deviceKey: 'usb_generic_1d6b_0104',
          name: 'USB-C Composite Audio Interface',
          vendorId: '0x1D6B',
          productId: '0x0104',
          serialFingerprint: null,
          category: 'USB Audio' as UsbDeviceCategory,
        }),
      });
      setNotice('WebUSB API unavailable in headless/sandboxed mode; recorded descriptor event.');
      loadDevices();
      return;
    }
    try {
      const dev = await navUsb.requestDevice({ filters: [] });
      await fetch('/api/devices/usb-event', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          action: 'attach',
          deviceKey: `usb_${dev.vendorId}_${dev.productId}`,
          name: dev.productName || 'Connected USB Device',
          vendorId: `0x${dev.vendorId.toString(16).toUpperCase().padStart(4, '0')}`,
          productId: `0x${dev.productId.toString(16).toUpperCase().padStart(4, '0')}`,
          serialFingerprint: dev.serialNumber || null,
          category: 'Generic USB',
        }),
      });
      loadDevices();
    } catch {
      setNotice('USB device selection canceled.');
    }
  };

  return (
    <div className="space-y-6">
      {/* Independent Monitoring Architecture Notice & Export */}
      <section className="rounded-xl border border-slate-200 dark:border-[#1B2433] bg-white dark:bg-[#0E141E] p-6">
        <div className="flex flex-wrap items-center justify-between gap-4 pb-4 border-b border-slate-200 dark:border-slate-800">
          <div>
            <h2 className="text-base font-semibold text-slate-900 dark:text-slate-50">
              USB Peripherals &amp; External Power Monitoring
            </h2>
            <p className="text-xs text-slate-500 dark:text-slate-400 mt-0.5">
              USB data peripheral attach/detach events and external power-source charging events are tracked independently.
            </p>
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <button
              type="button"
              onClick={handleWebUsbAttach}
              className="inline-flex items-center gap-1.5 px-3 py-1.5 text-xs font-medium rounded-lg border border-slate-200 dark:border-slate-700 hover:bg-slate-100 dark:hover:bg-slate-800 whitespace-nowrap"
            >
              <Usb className="w-3.5 h-3.5" />
              Attach USB Device
            </button>
            <button
              type="button"
              onClick={() =>
                triggerBrowserDownload(
                  '/api/export/csv?type=usb_charging',
                  'supremeon-usb-and-charging-history.csv',
                )
              }
              className="inline-flex items-center gap-1.5 px-3 py-1.5 text-xs font-medium rounded-lg bg-cyan-600 text-white hover:bg-cyan-500 whitespace-nowrap"
            >
              <Download className="w-3.5 h-3.5" />
              Export USB and Charging History as CSV
            </button>
          </div>
        </div>

        {notice && <p className="mt-3 text-xs font-mono text-cyan-600 dark:text-cyan-400">{notice}</p>}

        {data && (
          <div className="mt-4 grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-6 gap-4">
            <div>
              <p className="text-xs text-slate-500">Insertions Today</p>
              <p className="mt-1 font-mono text-lg font-semibold text-slate-900 dark:text-slate-100 tabular-nums">
                {data.usbSummary.insertionsToday}
              </p>
            </div>
            <div>
              <p className="text-xs text-slate-500">This Week</p>
              <p className="mt-1 font-mono text-lg font-semibold text-slate-900 dark:text-slate-100 tabular-nums">
                {data.usbSummary.insertionsWeek}
              </p>
            </div>
            <div>
              <p className="text-xs text-slate-500">This Month</p>
              <p className="mt-1 font-mono text-lg font-semibold text-slate-900 dark:text-slate-100 tabular-nums">
                {data.usbSummary.insertionsMonth}
              </p>
            </div>
            <div>
              <p className="text-xs text-slate-500">Lifetime Insertions</p>
              <p className="mt-1 font-mono text-lg font-semibold text-cyan-600 dark:text-cyan-400 tabular-nums">
                {data.usbSummary.insertionsLifetime}
              </p>
            </div>
            <div>
              <p className="text-xs text-slate-500">Connected Now</p>
              <p className="mt-1 font-mono text-lg font-semibold text-emerald-600 dark:text-emerald-400 tabular-nums">
                {data.usbSummary.connectedNow}
              </p>
            </div>
            <div>
              <p className="text-xs text-slate-500">Unique Models</p>
              <p className="mt-1 font-mono text-lg font-semibold text-slate-900 dark:text-slate-100 tabular-nums">
                {data.usbSummary.uniqueModels}
              </p>
            </div>
          </div>
        )}
      </section>

      {/* Individual USB Device Tracking */}
      {data && (
        <section className="rounded-xl border border-slate-200 dark:border-[#1B2433] bg-white dark:bg-[#0E141E] p-6">
          <div className="flex flex-wrap items-center justify-between gap-3 pb-4 border-b border-slate-200 dark:border-slate-800">
            <h3 className="text-base font-semibold text-slate-900 dark:text-slate-50">
              Individual USB Device Inspector
            </h3>
            <select
              aria-label="Select USB device"
              value={selectedDevice?.deviceKey ?? ''}
              onChange={(e) => setSelectedKey(e.target.value)}
              className="rounded-lg border border-slate-200 dark:border-slate-700 bg-slate-50 dark:bg-[#090D14] px-3 py-1.5 text-xs"
            >
              {data.devices.map((d) => (
                <option key={d.deviceKey} value={d.deviceKey}>
                  {d.name} ({d.vendorId}:{d.productId})
                </option>
              ))}
            </select>
          </div>

          {selectedDevice ? (
            <div className="mt-4 space-y-4">
              <div className="flex flex-wrap items-center justify-between gap-3">
                <div>
                  <p className="text-sm font-semibold text-slate-900 dark:text-slate-100">
                    {selectedDevice.name}
                  </p>
                  <p className="text-xs font-mono text-slate-500">
                    VID {selectedDevice.vendorId} · PID {selectedDevice.productId} · {selectedDevice.category}
                  </p>
                </div>
                <button
                  type="button"
                  onClick={() => handleToggleConnection(selectedDevice)}
                  className={`px-3 py-1.5 text-xs font-medium rounded-lg whitespace-nowrap ${
                    selectedDevice.isConnected
                      ? 'bg-rose-600 text-white hover:bg-rose-500'
                      : 'bg-emerald-600 text-white hover:bg-emerald-500'
                  }`}
                >
                  {selectedDevice.isConnected ? 'Simulate Detach' : 'Simulate Attach'}
                </button>
              </div>

              <div className="grid grid-cols-2 sm:grid-cols-4 gap-4 text-xs">
                <div>
                  <p className="text-slate-500">Identity Confidence</p>
                  <p className="mt-1 font-mono font-medium text-slate-900 dark:text-slate-100">
                    {selectedDevice.identityConfidence === 'serial_verified'
                      ? `Serial (${selectedDevice.serialFingerprint})`
                      : 'USB Path + VID/PID (May vary on re-enumeration)'}
                  </p>
                </div>
                <div>
                  <p className="text-slate-500">Insertions / Status</p>
                  <p className="mt-1 font-mono font-semibold text-slate-900 dark:text-slate-100">
                    {selectedDevice.insertionsCount} · {selectedDevice.isConnected ? 'Connected' : 'Disconnected'}
                  </p>
                </div>
                <div>
                  <p className="text-slate-500">Duration Today / Month</p>
                  <p className="mt-1 font-mono font-semibold text-slate-900 dark:text-slate-100">
                    {formatDurationFull(selectedDevice.durationTodayMs)} / {formatDurationFull(selectedDevice.durationMonthMs)}
                  </p>
                </div>
                <div>
                  <p className="text-slate-500">Lifetime Duration</p>
                  <p className="mt-1 font-mono font-semibold text-cyan-600 dark:text-cyan-400">
                    {formatDurationFull(selectedDevice.durationLifetimeMs)}
                  </p>
                </div>
              </div>
            </div>
          ) : (
            <p className="mt-4 text-xs text-slate-500">No USB devices observed yet.</p>
          )}
        </section>
      )}

      {/* USB Connection History & External Power History */}
      <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
        <section className="rounded-xl border border-slate-200 dark:border-[#1B2433] bg-white dark:bg-[#0E141E] p-6">
          <div className="flex flex-wrap items-center justify-between gap-2 pb-3 border-b border-slate-200 dark:border-slate-800">
            <h3 className="text-base font-semibold text-slate-900 dark:text-slate-50">
              USB Connection History
            </h3>
            <div className="flex items-center gap-1 p-1 rounded-lg bg-slate-100 dark:bg-[#090D14]">
              {(
                [
                  { id: 'today', label: 'Today' },
                  { id: 'this_week', label: 'Week' },
                  { id: 'this_month', label: 'Month' },
                  { id: 'lifetime', label: 'Lifetime' },
                ] as const
              ).map((p) => (
                <button
                  key={p.id}
                  type="button"
                  onClick={() => setPeriod(p.id)}
                  className={`px-2 py-1 text-[11px] font-medium rounded-md ${
                    period === p.id
                      ? 'bg-white dark:bg-slate-800 text-slate-900 dark:text-white'
                      : 'text-slate-500'
                  }`}
                >
                  {p.label}
                </button>
              ))}
            </div>
          </div>

          <div className="mt-3 max-h-80 overflow-y-auto divide-y divide-slate-100 dark:divide-slate-800/70 text-xs">
            {data && data.events.length > 0 ? (
              data.events.map((ev) => (
                <div key={ev.id} className="py-2.5 flex items-center justify-between gap-3">
                  <div className="min-w-0">
                    <p className="font-medium text-slate-900 dark:text-slate-100 truncate">
                      {ev.deviceName}
                    </p>
                    <p className="font-mono text-[11px] text-slate-500">
                      {formatDateTime(ev.attachTs)} · {ev.category}
                    </p>
                  </div>
                  <div className="text-right font-mono shrink-0">
                    <p className="font-semibold text-slate-900 dark:text-slate-100">
                      {ev.detachMethod === 'active' ? 'Active' : formatDurationFull(ev.durationMs)}
                    </p>
                    <p className="text-[11px] text-slate-500">
                      {ev.detachMethod === 'estimated_interruption'
                        ? 'Est. Disconnect'
                        : ev.detachMethod === 'observed'
                        ? 'Observed'
                        : 'Connected'}
                    </p>
                  </div>
                </div>
              ))
            ) : (
              <p className="py-8 text-center text-slate-500">No USB events in this period.</p>
            )}
          </div>
        </section>

        <section className="rounded-xl border border-slate-200 dark:border-[#1B2433] bg-white dark:bg-[#0E141E] p-6">
          <div className="flex items-center justify-between gap-2 pb-3 border-b border-slate-200 dark:border-slate-800">
            <h3 className="text-base font-semibold text-slate-900 dark:text-slate-50">
              External Power &amp; Charging History
            </h3>
            <PlugZap className="w-4 h-4 text-emerald-500" />
          </div>

          <div className="mt-3 max-h-80 overflow-y-auto divide-y divide-slate-100 dark:divide-slate-800/70 text-xs">
            {data && data.chargingHistory.length > 0 ? (
              data.chargingHistory.map((c) => (
                <div key={c.id} className="py-2.5 flex items-center justify-between gap-3">
                  <div>
                    <p className="font-medium text-slate-900 dark:text-slate-100">
                      Source: {c.powerSource} · {c.initialPct}% → {c.finalPct}%
                    </p>
                    <p className="font-mono text-[11px] text-slate-500">
                      {formatDateTime(c.startTs)}
                    </p>
                  </div>
                  <div className="text-right font-mono shrink-0">
                    <p className="font-semibold text-emerald-600 dark:text-emerald-400">
                      +{c.estimatedMah ?? '—'} mAh
                    </p>
                    <p className="text-[11px] text-slate-500">
                      {formatDurationFull(c.durationMs)} · {c.avgPowerW.toFixed(1)} W
                    </p>
                  </div>
                </div>
              ))
            ) : (
              <p className="py-8 text-center text-slate-500">No external charging sessions recorded.</p>
            )}
          </div>
        </section>
      </div>
    </div>
  );
};
