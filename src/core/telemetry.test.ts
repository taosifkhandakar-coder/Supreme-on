import test from 'node:test';
import assert from 'node:assert/strict';
import {
  buildNonOverlappingSessions,
  clampQueryWindow,
  formatDurationFull,
  formatTimerCompact,
  formatTimerFull,
  resolvePresetRange,
  splitSessionByLocalHours,
  toLocalDateString,
} from './timeBoundaries';
import {
  computeCapacityHealthSummary,
  computeInstantPowerW,
  computeRemainingRuntimeSec,
  computeScreenOffBoundaryDischarge,
  evaluateSessionCapacityEligibility,
  integrateBatterySamples,
  reconcileBatteryAttribution,
  shouldContinueLogicalSession,
} from './batteryPhysics';
import {
  aggregateSessionsToHourly,
  RAW_RETENTION_MS,
  selectExpiredRawRecords,
} from './aggregation';
import type { BatterySample, BatterySessionSummary, RawForegroundSession } from './types';

test('install epoch clamping prevents pre-install pull and future bleed', () => {
  const now = new Date(2026, 11, 5, 14, 30, 0).getTime(); // Dec 5, 2026 14:30 local
  const installTs = new Date(2026, 11, 4, 10, 0, 0).getTime(); // Installed Dec 4 10:00

  // Lifetime starts strictly at installTs, never before
  const lifetime = resolvePresetRange('lifetime', installTs, now);
  assert.equal(lifetime.startTs, installTs);
  assert.equal(lifetime.endTs, now);

  // Today ends strictly at `now`, never bleeding into tomorrow
  const today = resolvePresetRange('today', installTs, now);
  const tomorrowStart = new Date(2026, 11, 6, 0, 0, 0).getTime();
  assert.ok(today.endTs <= now);
  assert.ok(today.endTs < tomorrowStart);

  // Custom range into tomorrow is clamped to `now`
  const tomorrowStr = toLocalDateString(tomorrowStart);
  const custom = resolvePresetRange('custom', installTs, now, tomorrowStr, tomorrowStr);
  const clamped = clampQueryWindow(custom.startTs, tomorrowStart + 3600_000, installTs, now);
  assert.equal(clamped.endTs, now);
});

test('duration formatters preserve second-level precision and floating timer modes', () => {
  assert.equal(formatDurationFull((1 * 3600 + 23 * 60 + 55) * 1000), '1h 23m 55s');
  assert.equal(formatTimerFull((2 * 3600 + 35 * 60 + 9) * 1000), '02:35:09');
  assert.equal(formatTimerCompact((2 * 3600 + 35 * 60 + 9) * 1000), '02:35');
  assert.equal(formatTimerCompact((45 * 60 + 32) * 1000), '+45:32');
});

test('single-application foreground attribution never overlaps and pauses on screen-off', () => {
  const base = new Date(2026, 11, 5, 10, 0, 0).getTime();
  const sessions = buildNonOverlappingSessions([
    { ts: base, type: 'app_focus', packageName: 'com.youtube' },
    { ts: base + 600_000, type: 'app_focus', packageName: 'com.whatsapp' },
    { ts: base + 900_000, type: 'screen_off' },
    // App focus while screen is off must be ignored
    { ts: base + 1_000_000, type: 'app_focus', packageName: 'com.spotify' },
    { ts: base + 1_500_000, type: 'screen_on', packageName: 'com.whatsapp' },
    { ts: base + 1_800_000, type: 'charge_start' },
    { ts: base + 2_100_000, type: 'screen_off' },
  ]);

  assert.equal(sessions.length, 4);
  assert.deepEqual(
    sessions.map((s) => [s.packageName, s.endTs - s.startTs, s.isCharging]),
    [
      ['com.youtube', 600_000, false],
      ['com.whatsapp', 300_000, false],
      ['com.whatsapp', 300_000, false],
      ['com.whatsapp', 300_000, true],
    ],
  );
  // Ensure zero overlap between consecutive intervals
  for (let i = 1; i < sessions.length; i++) {
    assert.ok(sessions[i].startTs >= sessions[i - 1].endTs);
  }
});

test('screen-off boundary consumption validates charge counters and charging interruptions', () => {
  const valid = computeScreenOffBoundaryDischarge({
    remainingBeforeMah: 3800,
    remainingAfterMah: 3745,
    pctBefore: 80,
    pctAfter: 79,
    hadChargingInterruption: false,
  });
  assert.equal(valid.dischargeMah, 55);
  assert.equal(valid.quality, 'measured');

  const interrupted = computeScreenOffBoundaryDischarge({
    remainingBeforeMah: 3800,
    remainingAfterMah: 4100,
    pctBefore: 80,
    pctAfter: 86,
    hadChargingInterruption: true,
  });
  assert.equal(interrupted.dischargeMah, null);
  assert.equal(interrupted.quality, 'unavailable');

  const negative = computeScreenOffBoundaryDischarge({
    remainingBeforeMah: 3700,
    remainingAfterMah: 3750,
    pctBefore: 78,
    pctAfter: 78,
    hadChargingInterruption: false,
  });
  assert.equal(negative.dischargeMah, null);
});

test('2-minute logical session continuation merges same-type <= 120s gaps and never merges charging with discharging', () => {
  const t0 = 1_700_000_000_000;
  const sameWithin2Min = shouldContinueLogicalSession(
    { type: 'charging', endTs: t0 },
    'charging',
    t0 + 95_000,
  );
  assert.equal(sameWithin2Min.continueSession, true);
  assert.equal(sameWithin2Min.gapMs, 95_000);

  const sameOver2Min = shouldContinueLogicalSession(
    { type: 'charging', endTs: t0 },
    'charging',
    t0 + 125_000,
  );
  assert.equal(sameOver2Min.continueSession, false);

  const crossType = shouldContinueLogicalSession(
    { type: 'charging', endTs: t0 },
    'discharging',
    t0 + 10_000,
  );
  assert.equal(crossType.continueSession, false);
});

test('capacity estimation enforces >= 20 percentage point delta and separates charging/discharging pools', () => {
  // Valid 20pp delta: 600 mAh / 20 * 100 = 3000 mAh
  const ok = evaluateSessionCapacityEligibility({
    type: 'charging',
    initialPct: 30,
    finalPct: 50,
    initialRemainingMah: 900,
    finalRemainingMah: 1500,
    designCapacityMah: 3200,
  });
  assert.equal(ok.eligible, true);
  assert.equal(ok.estimatedCapacityMah, 3000);

  // Reject < 20pp change even if ending % > 20%
  const rejectSmallDelta = evaluateSessionCapacityEligibility({
    type: 'charging',
    initialPct: 75,
    finalPct: 90,
    initialRemainingMah: 3000,
    finalRemainingMah: 3600,
    designCapacityMah: 4000,
  });
  assert.equal(rejectSmallDelta.eligible, false);
  assert.equal(rejectSmallDelta.rejectionReason, 'below_20pp_change');

  const now = Date.now();
  const mockSession = (
    id: string,
    type: 'charging' | 'discharging',
    est: number,
    endTs: number,
  ): BatterySessionSummary => ({
    id,
    type,
    startTs: endTs - 3600_000,
    endTs,
    initialPct: 20,
    finalPct: 60,
    pctChange: 40,
    initialRemainingMah: 1000,
    finalRemainingMah: 2800,
    estimatedMah: 1800,
    durationMs: 3600_000,
    screenOnDurationMs: 1800_000,
    screenOffDurationMs: 1800_000,
    screenOnMah: 900,
    screenOffMah: 900,
    screenOnEnergyJ: 12000,
    screenOffEnergyJ: 12000,
    powerSource: type === 'charging' ? 'AC' : 'BATTERY',
    avgCurrentMa: 1500,
    avgPowerW: 6,
    minPowerW: 4,
    maxPowerW: 12,
    screenOnAvgPowerW: 6,
    screenOnMinPowerW: 4,
    screenOnMaxPowerW: 12,
    screenOffAvgPowerW: 6,
    screenOffMinPowerW: 4,
    screenOffMaxPowerW: 12,
    plateauExcludedMs: 0,
    plateauConfidence: 'none',
    energyJ: 24000,
    avgTempC: 31,
    sampleCount: 10,
    gapCount: 0,
    totalGapMs: 0,
    capacityEligible: true,
    capacityRejectionReason: null,
    estimatedCapacityMah: est,
    compressedProfileJson: '[]',
    quality: 'estimated',
    isActive: false,
  });

  const summary = computeCapacityHealthSummary(
    [
      mockSession('c1', 'charging', 4500, now - 1000),
      mockSession('d1', 'discharging', 4600, now - 2000),
    ],
    5000,
    now,
  );
  assert.equal(summary.chargingPrimary.estimatedMah, 4500);
  assert.equal(summary.chargingPrimary.healthPct, 90);
  assert.equal(summary.dischargingPrimary.estimatedMah, 4600);
  assert.equal(summary.combinedPrimaryMah, 4550);
  assert.equal(summary.combinedHealthPct, 91);
});

test('power integration excludes charging plateau and reconciles app vs whole-device discharge', () => {
  const t0 = 1_700_000_000_000;
  const samples: BatterySample[] = [
    { sessionId: 's1', ts: t0, pct: 90, remainingMah: 4500, currentMa: 3000, voltageV: 4.0, powerW: 12, tempC: 34, isCharging: true, powerSource: 'AC', screenOn: false, quality: 'measured' },
    { sessionId: 's1', ts: t0 + 10_000, pct: 95, remainingMah: 4750, currentMa: 3000, voltageV: 4.0, powerW: 12, tempC: 34, isCharging: true, powerSource: 'AC', screenOn: false, quality: 'measured' },
    // Plateau at 100% with low trickle current (100mA)
    { sessionId: 's1', ts: t0 + 20_000, pct: 100, remainingMah: 5000, currentMa: 100, voltageV: 4.35, powerW: 0.435, tempC: 30, isCharging: true, powerSource: 'AC', screenOn: false, quality: 'measured' },
    { sessionId: 's1', ts: t0 + 50_000, pct: 100, remainingMah: 5000, currentMa: 80, voltageV: 4.35, powerW: 0.348, tempC: 29, isCharging: true, powerSource: 'AC', screenOn: false, quality: 'measured' },
  ];
  assert.equal(computeInstantPowerW(4.0, 3000), 12);
  const integrated = integrateBatterySamples(samples);
  assert.equal(integrated.plateauExcludedMs, 30_000);
  assert.ok(integrated.avgPowerW > 5); // Active average is not dragged down to ~0.4W by trickle plateau

  const rec = reconcileBatteryAttribution({
    wholeDeviceDischargeMah: 500,
    appAttributedMah: 380,
    screenOffDischargeMah: 60,
  });
  assert.equal(rec.unallocatedDeviceMah, 60);
  assert.equal(rec.reconciliationAdjustmentMah, 0);

  // Runtime prediction: 2500 mAh * 3.8V * 3.6 = 34200 J; at 3.8W -> 9000s
  assert.equal(computeRemainingRuntimeSec(2500, 3.8, 3.8), 9000);
});

test('hourly aggregation splits across hours idempotently and 24h cleanup preserves unaggregated or active records', () => {
  const start = new Date(2026, 11, 3, 10, 45, 0).getTime(); // 10:45 -> 11:15 (30 min split across 10:00 and 11:00)
  const end = start + 30 * 60 * 1000;
  const session: RawForegroundSession = {
    id: 'raw-1',
    packageName: 'com.browser',
    startTs: start,
    endTs: end,
    isCharging: false,
    screenOn: true,
    attributedMah: 120,
    attributedEnergyJ: 1620,
    wifiRxBytes: 1_000_000,
    wifiTxBytes: 200_000,
    mobileRxBytes: null,
    mobileTxBytes: null,
    quality: 'estimated',
    aggregated: true,
  };

  const slices = splitSessionByLocalHours(session);
  assert.equal(slices.length, 2);
  assert.equal(slices[0].localHour, 10);
  assert.equal(slices[0].durationMs, 15 * 60 * 1000);
  assert.equal(slices[1].localHour, 11);
  assert.equal(slices[1].durationMs, 15 * 60 * 1000);

  const hourly = aggregateSessionsToHourly([session]);
  assert.equal(hourly.length, 2);
  assert.equal(hourly[0].attributedMah, 60);
  assert.equal(hourly[0].mobileRxBytes, null); // Unavailable remains null, never 0

  const now = end + RAW_RETENTION_MS + 1000;
  const { toDelete, toRetain } = selectExpiredRawRecords(
    [
      session,
      { ...session, id: 'raw-unagg', aggregated: false },
      { ...session, id: 'raw-recent', endTs: now - 3600_000, aggregated: true },
    ],
    now,
  );
  assert.deepEqual(
    toDelete.map((r) => r.id),
    ['raw-1'],
  );
  assert.deepEqual(
    toRetain.map((r) => r.id),
    ['raw-unagg', 'raw-recent'],
  );
});
