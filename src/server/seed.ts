import type { DatabaseSync } from 'node:sqlite';
import {
  compressSamples,
  createDefaultSettings,
  runAggregationAndCleanup,
  runInTransaction,
  saveSettings,
  setMeta,
} from './db';
import {
  computeInstantPowerW,
  computeScreenOffBoundaryDischarge,
  evaluateSessionCapacityEligibility,
  integrateBatterySamples,
} from '../core/batteryPhysics';
import { toLocalDateString } from '../core/timeBoundaries';
import type { AppIdentity, BatterySample, UsbDeviceCategory } from '../core/types';

export const DEFAULT_APPS: AppIdentity[] = [
  { packageName: 'com.google.android.youtube', appName: 'YouTube', category: 'Video & Media', isSystem: false, uid: 10142, iconBg: '#DC2626', iconGlyph: 'YT' },
  { packageName: 'com.whatsapp', appName: 'WhatsApp', category: 'Messaging', isSystem: false, uid: 10188, iconBg: '#16A34A', iconGlyph: 'WA' },
  { packageName: 'com.android.chrome', appName: 'Chrome', category: 'Browser', isSystem: false, uid: 10114, iconBg: '#2563EB', iconGlyph: 'CH' },
  { packageName: 'com.instagram.android', appName: 'Instagram', category: 'Social', isSystem: false, uid: 10203, iconBg: '#DB2777', iconGlyph: 'IG' },
  { packageName: 'com.spotify.music', appName: 'Spotify', category: 'Audio', isSystem: false, uid: 10176, iconBg: '#10B981', iconGlyph: 'SP' },
  { packageName: 'com.openai.chatgpt', appName: 'Work Notes & Docs', category: 'Productivity', isSystem: false, uid: 10234, iconBg: '#0EA5E9', iconGlyph: 'WN' },
  { packageName: 'com.google.android.apps.maps', appName: 'Maps Navigation', category: 'Navigation', isSystem: false, uid: 10155, iconBg: '#0284C7', iconGlyph: 'MP' },
  { packageName: 'com.miHoYo.GenshinImpact', appName: 'Horizon 3D', category: 'Games', isSystem: false, uid: 10290, iconBg: '#7C3AED', iconGlyph: 'H3' },
  { packageName: 'com.android.systemui', appName: 'System UI', category: 'System', isSystem: true, uid: 1000, iconBg: '#475569', iconGlyph: 'SY' },
  { packageName: 'com.google.android.gms', appName: 'Play Services', category: 'System', isSystem: true, uid: 10012, iconBg: '#64748B', iconGlyph: 'PS' },
];

// Deterministic PRNG so initial telemetry is consistent across restarts
function mulberry32(seed: number) {
  let a = seed;
  return function () {
    let t = (a += 0x6d2b79f5);
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

export function seedInitialDataIfEmpty(db: DatabaseSync, nowTs: number = Date.now()): void {
  const existing = db.prepare(`SELECT COUNT(*) AS c FROM app_identities`).get() as { c: number };
  if (existing.c > 0) return;

  // Initialize install epoch 21 days prior to `nowTs` so historical analytics,
  // capacity estimation (charging & discharging pools), and 24h raw cleanup are immediately testable,
  // while strictly keeping all records >= installEpochTs and <= nowTs (never bleeding into tomorrow).
  const DAYS_HISTORY = 21;
  const installEpochTs = nowTs - DAYS_HISTORY * 24 * 60 * 60 * 1000;
  const settings = createDefaultSettings(installEpochTs);
  const rand = mulberry32(20261206);

  runInTransaction(db, () => {
    saveSettings(db, settings);

    const insApp = db.prepare(`
      INSERT OR REPLACE INTO app_identities (
        package_name, app_name, category, is_system, uid, icon_bg, icon_glyph
      ) VALUES (?, ?, ?, ?, ?, ?, ?)
    `);
    for (const app of DEFAULT_APPS) {
      insApp.run(
        app.packageName,
        app.appName,
        app.category,
        app.isSystem ? 1 : 0,
        app.uid,
        app.iconBg,
        app.iconGlyph,
      );
    }

    const insRawFg = db.prepare(`
      INSERT INTO raw_foreground_sessions (
        id, package_name, start_ts, end_ts, is_charging, screen_on,
        attributed_mah, attributed_energy_j, wifi_rx_bytes, wifi_tx_bytes,
        mobile_rx_bytes, mobile_tx_bytes, quality, aggregated
      ) VALUES (?, ?, ?, ?, ?, 1, ?, ?, ?, ?, ?, ?, ?, 0)
    `);

    const insScreenOff = db.prepare(`
      INSERT INTO raw_screen_off_intervals (
        id, start_ts, end_ts, remaining_before_mah, remaining_after_mah,
        pct_before, pct_after, had_charging_interruption, discharge_mah,
        energy_j, quality, aggregated
      ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)
    `);

    const insSample = db.prepare(`
      INSERT INTO raw_battery_samples (
        session_id, ts, pct, remaining_mah, current_ma, voltage_v,
        power_w, temp_c, is_charging, power_source, screen_on, quality, aggregated
      ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)
    `);

    const insBattSess = db.prepare(`
      INSERT INTO battery_sessions (
        id, type, start_ts, end_ts, initial_pct, final_pct, pct_change,
        initial_remaining_mah, final_remaining_mah, estimated_mah, duration_ms,
        screen_on_duration_ms, screen_off_duration_ms, screen_on_mah, screen_off_mah,
        screen_on_energy_j, screen_off_energy_j, power_source, avg_current_ma,
        avg_power_w, min_power_w, max_power_w, screen_on_avg_power_w,
        screen_on_min_power_w, screen_on_max_power_w, screen_off_avg_power_w,
        screen_off_min_power_w, screen_off_max_power_w, plateau_excluded_ms,
        plateau_confidence, energy_j, avg_temp_c, sample_count, gap_count,
        total_gap_ms, capacity_eligible, capacity_rejection_reason,
        estimated_capacity_mah, compressed_profile_json, quality, is_active
      ) VALUES (
        ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?
      )
    `);

    const appProfiles = [
      { pkg: 'com.google.android.youtube', baseMa: 680, wifiMbPerHr: 420, mobileMbPerHr: 120, weight: 0.24 },
      { pkg: 'com.whatsapp', baseMa: 340, wifiMbPerHr: 45, mobileMbPerHr: 28, weight: 0.16 },
      { pkg: 'com.android.chrome', baseMa: 460, wifiMbPerHr: 165, mobileMbPerHr: 74, weight: 0.17 },
      { pkg: 'com.instagram.android', baseMa: 580, wifiMbPerHr: 280, mobileMbPerHr: 145, weight: 0.13 },
      { pkg: 'com.spotify.music', baseMa: 230, wifiMbPerHr: 92, mobileMbPerHr: 48, weight: 0.08 },
      { pkg: 'com.openai.chatgpt', baseMa: 390, wifiMbPerHr: 32, mobileMbPerHr: 16, weight: 0.09 },
      { pkg: 'com.google.android.apps.maps', baseMa: 710, wifiMbPerHr: 54, mobileMbPerHr: 88, weight: 0.05 },
      { pkg: 'com.miHoYo.GenshinImpact', baseMa: 1120, wifiMbPerHr: 60, mobileMbPerHr: 25, weight: 0.05 },
      { pkg: 'com.android.systemui', baseMa: 210, wifiMbPerHr: 0, mobileMbPerHr: 0, weight: 0.02 },
      { pkg: 'com.google.android.gms', baseMa: 240, wifiMbPerHr: 12, mobileMbPerHr: 8, weight: 0.01 },
    ];

    let sessionSeq = 1;
    // Generate non-overlapping foreground sessions + screen-off intervals + charging/discharging battery sessions
    for (let dayOffset = DAYS_HISTORY; dayOffset >= 0; dayOffset--) {
      const dayRef = new Date(nowTs - dayOffset * 86_400_000);
      const localDate = toLocalDateString(dayRef.getTime());
      const [y, m, d] = localDate.split('-').map(Number);
      const defaultStart = new Date(y, m - 1, d, 7, 15, 0).getTime();
      const midnightStart = new Date(y, m - 1, d, 0, 10, 0).getTime();
      const dayStart =
        dayOffset === 0 && nowTs - 120_000 <= defaultStart ? midnightStart : defaultStart;
      const maxEndForDay =
        dayOffset === 0
          ? nowTs - 120_000 // leave room for current active session ending at nowTs
          : new Date(y, m - 1, d, 23, 35, 0).getTime();

      if (maxEndForDay <= installEpochTs || maxEndForDay <= dayStart) continue;

      // Active usage windows across hours 07..23
      let cursor = Math.max(dayStart, installEpochTs);
      let curBatteryPct = 88 - Math.round(rand() * 12);
      let curRemainingMah = Math.round((curBatteryPct / 100) * 4760);

      // Morning/daytime discharging session
      const dischargeSessStart = cursor;
      const dischargeSamples: BatterySample[] = [];
      const dischargeSessId = `bs_discharging_${localDate}_1`;
      const isToday = dayOffset === 0;

      while (cursor < maxEndForDay) {
        const appPick = appProfiles[Math.floor(rand() * appProfiles.length)];
        const durMin = 6 + Math.floor(rand() * 24);
        const durMs = durMin * 60 * 1000;
        const endTs = Math.min(cursor + durMs, maxEndForDay);
        if (endTs <= cursor + 30_000) break;

        const actualDurMs = endTs - cursor;
        const hours = actualDurMs / 3_600_000;
        const isCharging = false;
        const currentMa = appPick.baseMa * (0.85 + rand() * 0.3);
        const voltageV = 3.72 + (curBatteryPct / 100) * 0.55;
        const attrMah = Number((currentMa * hours).toFixed(2));
        const attrEnergyJ = Number((attrMah * voltageV * 3.6).toFixed(2));

        const useWifi = rand() > 0.28;
        const wifiRx = useWifi ? Math.round(appPick.wifiMbPerHr * hours * 1024 * 1024 * (0.7 + rand() * 0.6)) : 0;
        const wifiTx = useWifi ? Math.round(wifiRx * 0.14) : 0;
        const mobRx = !useWifi ? Math.round(appPick.mobileMbPerHr * hours * 1024 * 1024 * (0.7 + rand() * 0.6)) : 0;
        const mobTx = !useWifi ? Math.round(mobRx * 0.16) : 0;

        insRawFg.run(
          `fg_${localDate}_${sessionSeq++}`,
          appPick.pkg,
          cursor,
          endTs,
          isCharging ? 1 : 0,
          attrMah,
          attrEnergyJ,
          wifiRx,
          wifiTx,
          mobRx,
          mobTx,
          'estimated',
        );

        // Add battery samples at start and end of this foreground block
        const startSample: BatterySample = {
          sessionId: dischargeSessId,
          ts: cursor,
          pct: Number(curBatteryPct.toFixed(1)),
          remainingMah: curRemainingMah,
          currentMa: -Math.round(currentMa),
          voltageV: Number(voltageV.toFixed(3)),
          powerW: Number(computeInstantPowerW(voltageV, currentMa).toFixed(3)),
          tempC: Number((29.5 + rand() * 5.2).toFixed(1)),
          isCharging: false,
          powerSource: 'BATTERY',
          screenOn: true,
          quality: 'measured',
        };
        dischargeSamples.push(startSample);
        if (dayOffset <= 2) {
          insSample.run(
            dischargeSessId,
            startSample.ts,
            startSample.pct,
            startSample.remainingMah,
            startSample.currentMa,
            startSample.voltageV,
            startSample.powerW,
            startSample.tempC,
            0,
            'BATTERY',
            1,
            'measured',
          );
        }

        curRemainingMah = Math.max(450, Math.round(curRemainingMah - attrMah));
        curBatteryPct = Math.max(10, Number(((curRemainingMah / 4760) * 100).toFixed(1)));

        // Screen-off gap between app bursts
        const gapMin = 12 + Math.floor(rand() * 35);
        const gapEnd = Math.min(endTs + gapMin * 60 * 1000, maxEndForDay);
        if (gapEnd > endTs + 60_000) {
          const idleHours = (gapEnd - endTs) / 3_600_000;
          const idleDrain = Math.round(32 * idleHours * (0.8 + rand() * 0.4));
          const beforeMah = curRemainingMah;
          const afterMah = Math.max(400, beforeMah - idleDrain);
          const pctBefore = curBatteryPct;
          const pctAfter = Math.max(10, Number(((afterMah / 4760) * 100).toFixed(1)));
          const boundary = computeScreenOffBoundaryDischarge({
            remainingBeforeMah: beforeMah,
            remainingAfterMah: afterMah,
            pctBefore,
            pctAfter,
            hadChargingInterruption: false,
          });
          insScreenOff.run(
            `so_${localDate}_${sessionSeq++}`,
            endTs,
            gapEnd,
            beforeMah,
            afterMah,
            pctBefore,
            pctAfter,
            0,
            boundary.dischargeMah,
            boundary.energyJ,
            boundary.quality,
          );

          const offSample: BatterySample = {
            sessionId: dischargeSessId,
            ts: gapEnd - 15_000,
            pct: pctAfter,
            remainingMah: afterMah,
            currentMa: -36,
            voltageV: Number((3.74 + (pctAfter / 100) * 0.52).toFixed(3)),
            powerW: Number(computeInstantPowerW(3.85, 36).toFixed(3)),
            tempC: Number((27.2 + rand() * 1.8).toFixed(1)),
            isCharging: false,
            powerSource: 'BATTERY',
            screenOn: false,
            quality: 'measured',
          };
          dischargeSamples.push(offSample);
          if (dayOffset <= 2) {
            insSample.run(
              dischargeSessId,
              offSample.ts,
              offSample.pct,
              offSample.remainingMah,
              offSample.currentMa,
              offSample.voltageV,
              offSample.powerW,
              offSample.tempC,
              0,
              'BATTERY',
              0,
              'measured',
            );
          }

          curRemainingMah = afterMah;
          curBatteryPct = pctAfter;
        }

        cursor = gapEnd;
        if (curBatteryPct <= 24) break;
      }

      if (dischargeSamples.length >= 2) {
        const first = dischargeSamples[0];
        const last = dischargeSamples[dischargeSamples.length - 1];
        const integ = integrateBatterySamples(dischargeSamples, 4_000_000);
        const capEval = evaluateSessionCapacityEligibility({
          type: 'discharging',
          initialPct: first.pct,
          finalPct: last.pct,
          initialRemainingMah: first.remainingMah,
          finalRemainingMah: last.remainingMah,
          designCapacityMah: settings.designCapacityMah,
        });
        const estMah =
          first.remainingMah !== null && last.remainingMah !== null
            ? Number(Math.abs(first.remainingMah - last.remainingMah).toFixed(1))
            : null;
        const avgTemp =
          dischargeSamples.reduce((a, b) => a + b.tempC, 0) / dischargeSamples.length;

        insBattSess.run(
          dischargeSessId,
          'discharging',
          first.ts,
          last.ts,
          first.pct,
          last.pct,
          Number(Math.abs(first.pct - last.pct).toFixed(1)),
          first.remainingMah,
          last.remainingMah,
          estMah,
          Math.max(0, last.ts - first.ts),
          integ.screenOnDurationMs,
          integ.screenOffDurationMs,
          estMah !== null && integ.energyJ > 0 ? Number(((estMah * integ.screenOnEnergyJ) / integ.energyJ).toFixed(1)) : null,
          estMah !== null && integ.energyJ > 0 ? Number(((estMah * integ.screenOffEnergyJ) / integ.energyJ).toFixed(1)) : null,
          integ.screenOnEnergyJ,
          integ.screenOffEnergyJ,
          'BATTERY',
          integ.avgCurrentMa,
          integ.avgPowerW,
          integ.minPowerW,
          integ.maxPowerW,
          integ.screenOnAvgPowerW,
          integ.screenOnMinPowerW,
          integ.screenOnMaxPowerW,
          integ.screenOffAvgPowerW,
          integ.screenOffMinPowerW,
          integ.screenOffMaxPowerW,
          integ.plateauExcludedMs,
          integ.plateauConfidence,
          integ.energyJ,
          Number(avgTemp.toFixed(1)),
          dischargeSamples.length,
          integ.gapCount,
          integ.totalGapMs,
          capEval.eligible ? 1 : 0,
          capEval.rejectionReason,
          capEval.estimatedCapacityMah,
          JSON.stringify(compressSamples(dischargeSamples)),
          'measured',
          isToday ? 1 : 0,
        );
      }

      // Add a completed charging session on past days (and morning recharge on some days) so capacity estimation has rich data
      if (!isToday && dischargeSessStart < maxEndForDay) {
        const chargeStart = Math.min(maxEndForDay - 45 * 60_000, cursor + 5 * 60_000);
        const chargeEnd = Math.min(chargeStart + 52 * 60_000, maxEndForDay + 20 * 60_000);
        const cSessId = `bs_charging_${localDate}_1`;
        const cInitPct = Math.min(35, Math.max(18, Math.round(curBatteryPct)));
        const cFinalPct = 96;
        const trueCap = 4740 + Math.round((rand() - 0.5) * 140);
        const cInitMah = Math.round((cInitPct / 100) * trueCap);
        const cFinalMah = Math.round((cFinalPct / 100) * trueCap);

        const cSamples: BatterySample[] = [];
        const steps = 10;
        for (let i = 0; i <= steps; i++) {
          const frac = i / steps;
          const ts = Math.round(chargeStart + frac * (chargeEnd - chargeStart));
          const pct = Number((cInitPct + frac * (cFinalPct - cInitPct)).toFixed(1));
          const rem = Math.round(cInitMah + frac * (cFinalMah - cInitMah));
          const isPlateau = pct >= 99;
          const curMa = isPlateau ? 110 : Math.round(3400 - frac * 1400);
          const voltV = Number((3.95 + frac * 0.42).toFixed(3));
          const s: BatterySample = {
            sessionId: cSessId,
            ts,
            pct,
            remainingMah: rem,
            currentMa: curMa,
            voltageV: voltV,
            powerW: Number(computeInstantPowerW(voltV, curMa).toFixed(3)),
            tempC: Number((31.2 + Math.sin(frac * Math.PI) * 5.4).toFixed(1)),
            isCharging: true,
            powerSource: dayOffset % 4 === 0 ? 'USB' : 'AC',
            screenOn: i === 2 || i === 3,
            quality: 'measured',
          };
          cSamples.push(s);
          if (dayOffset <= 2) {
            insSample.run(
              cSessId,
              s.ts,
              s.pct,
              s.remainingMah,
              s.currentMa,
              s.voltageV,
              s.powerW,
              s.tempC,
              1,
              s.powerSource,
              s.screenOn ? 1 : 0,
              'measured',
            );
          }
        }

        const cInteg = integrateBatterySamples(cSamples, 600_000);
        const cEval = evaluateSessionCapacityEligibility({
          type: 'charging',
          initialPct: cInitPct,
          finalPct: cFinalPct,
          initialRemainingMah: cInitMah,
          finalRemainingMah: cFinalMah,
          designCapacityMah: settings.designCapacityMah,
        });
        const estCharged = Number((cFinalMah - cInitMah).toFixed(1));
        insBattSess.run(
          cSessId,
          'charging',
          chargeStart,
          chargeEnd,
          cInitPct,
          cFinalPct,
          Number((cFinalPct - cInitPct).toFixed(1)),
          cInitMah,
          cFinalMah,
          estCharged,
          chargeEnd - chargeStart,
          cInteg.screenOnDurationMs,
          cInteg.screenOffDurationMs,
          Number(((estCharged * cInteg.screenOnEnergyJ) / Math.max(1, cInteg.energyJ)).toFixed(1)),
          Number(((estCharged * cInteg.screenOffEnergyJ) / Math.max(1, cInteg.energyJ)).toFixed(1)),
          cInteg.screenOnEnergyJ,
          cInteg.screenOffEnergyJ,
          dayOffset % 4 === 0 ? 'USB' : 'AC',
          cInteg.avgCurrentMa,
          cInteg.avgPowerW,
          cInteg.minPowerW,
          cInteg.maxPowerW,
          cInteg.screenOnAvgPowerW,
          cInteg.screenOnMinPowerW,
          cInteg.screenOnMaxPowerW,
          cInteg.screenOffAvgPowerW,
          cInteg.screenOffMinPowerW,
          cInteg.screenOffMaxPowerW,
          cInteg.plateauExcludedMs,
          cInteg.plateauConfidence,
          cInteg.energyJ,
          33.8,
          cSamples.length,
          cInteg.gapCount,
          cInteg.totalGapMs,
          cEval.eligible ? 1 : 0,
          cEval.rejectionReason,
          cEval.estimatedCapacityMah,
          JSON.stringify(compressSamples(cSamples)),
          'measured',
          0,
        );
      }
    }

    // Seed USB Devices & Connection History (independent from power charging events)
    const usbCatalog: Array<{
      key: string;
      name: string;
      vid: string;
      pid: string;
      serial: string | null;
      conf: 'serial_verified' | 'path_and_vid_pid';
      cat: UsbDeviceCategory;
    }> = [
      {
        key: 'usb_dac_046d_0a8f',
        name: 'FiiO KA3 USB-C Hi-Res DAC',
        vid: '0x2972',
        pid: '0x0047',
        serial: 'SN-KA3-99412A',
        conf: 'serial_verified',
        cat: 'USB Audio',
      },
      {
        key: 'usb_ssd_04e8_61f5',
        name: 'Samsung T7 Portable NVMe',
        vid: '0x04E8',
        pid: '0x61F5',
        serial: 'SN-S6XPNS0R',
        conf: 'serial_verified',
        cat: 'Mass Storage',
      },
      {
        key: 'usb_kbd_046d_c52b',
        name: 'Logitech USB-C Receiver',
        vid: '0x046D',
        pid: '0xC52B',
        serial: null,
        conf: 'path_and_vid_pid',
        cat: 'HID (Keyboard/Mouse)',
      },
      {
        key: 'usb_hub_2109_2817',
        name: 'Anker 5-Port USB-C Hub',
        vid: '0x2109',
        pid: '0x2817',
        serial: null,
        conf: 'path_and_vid_pid',
        cat: 'USB Hub',
      },
    ];

    const insUsbDev = db.prepare(`
      INSERT INTO usb_devices (
        device_key, name, vendor_id, product_id, serial_fingerprint,
        identity_confidence, category, insertions_count, last_connected_ts, is_connected
      ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    `);
    const insUsbEv = db.prepare(`
      INSERT INTO usb_connection_events (
        id, device_key, device_name, vendor_id, product_id, category,
        attach_ts, detach_ts, duration_ms, detach_method
      ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    `);

    for (let idx = 0; idx < usbCatalog.length; idx++) {
      const dev = usbCatalog[idx];
      const insertions = 3 + (idx % 3);
      insUsbDev.run(
        dev.key,
        dev.name,
        dev.vid,
        dev.pid,
        dev.serial,
        dev.conf,
        dev.cat,
        insertions,
        installEpochTs,
        0,
      );
      let lastTs = installEpochTs;
      for (let k = 0; k < insertions; k++) {
        const dayBack = Math.min(DAYS_HISTORY - 1, Math.floor((k * 4 + idx) % DAYS_HISTORY));
        const attachTs = Math.max(
          installEpochTs + 60_000,
          nowTs - dayBack * 86_400_000 - (2 + k) * 3600_000,
        );
        const durMs = (14 + k * 9) * 60_000;
        const detachTs = Math.min(nowTs - 60_000, attachTs + durMs);
        lastTs = Math.max(lastTs, attachTs);
        insUsbEv.run(
          `uev_${idx}_${k}`,
          dev.key,
          dev.name,
          dev.vid,
          dev.pid,
          dev.cat,
          attachTs,
          detachTs,
          detachTs - attachTs,
          idx === 2 && k === 0 ? 'estimated_interruption' : 'observed',
        );
      }
      db.prepare(`UPDATE usb_devices SET last_connected_ts = ? WHERE device_key = ?`).run(
        lastTs,
        dev.key,
      );
    }

    setMeta(db, 'last_collection_ts', String(nowTs));
  });

  // Run aggregation & cleanup so permanent hourly/daily aggregates exist for all days
  // and raw records older than 24h are properly summarized and pruned!
  runAggregationAndCleanup(db, nowTs);
}
