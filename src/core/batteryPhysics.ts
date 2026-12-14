import type {
  BatterySample,
  BatterySessionSummary,
  CapacityEstimateSummary,
  MeasurementQuality,
  ScreenOffInterval,
} from './types';

export const TWO_MINUTES_MS = 120_000;
export const DEFAULT_MAX_GAP_MS = 90_000;

/**
 * Instantaneous battery power: Power (W) = Voltage (V) * Current (A)
 * `currentMa` can be signed or unsigned depending on caller; uses magnitude for instantaneous power magnitude.
 */
export function computeInstantPowerW(voltageV: number, currentMa: number): number {
  if (!Number.isFinite(voltageV) || !Number.isFinite(currentMa) || voltageV <= 0) {
    return 0;
  }
  return Math.abs(voltageV * (currentMa / 1000));
}

/**
 * Estimates screen-off device-level discharge using boundary charge-counter readings (Part 3 §7).
 * Formula: Screen-Off Discharge (mAh) = Remaining Charge Before Screen-Off (mAh) - Remaining Charge After Screen-On (mAh)
 */
export function computeScreenOffBoundaryDischarge(params: {
  remainingBeforeMah: number | null;
  remainingAfterMah: number | null;
  pctBefore: number | null;
  pctAfter: number | null;
  hadChargingInterruption: boolean;
  avgVoltageV?: number;
}): {
  dischargeMah: number | null;
  energyJ: number | null;
  quality: MeasurementQuality;
  reason?: string;
} {
  const {
    remainingBeforeMah,
    remainingAfterMah,
    pctBefore,
    pctAfter,
    hadChargingInterruption,
    avgVoltageV = 3.85,
  } = params;

  if (hadChargingInterruption) {
    return {
      dischargeMah: null,
      energyJ: null,
      quality: 'unavailable',
      reason: 'charging_interruption',
    };
  }

  if (
    remainingBeforeMah === null ||
    remainingAfterMah === null ||
    !Number.isFinite(remainingBeforeMah) ||
    !Number.isFinite(remainingAfterMah) ||
    remainingBeforeMah <= 0 ||
    remainingAfterMah < 0
  ) {
    return {
      dischargeMah: null,
      energyJ: null,
      quality: 'unavailable',
      reason: 'missing_or_invalid_charge_counter',
    };
  }

  const delta = remainingBeforeMah - remainingAfterMah;
  if (delta < 0) {
    // Charge counter increased without a reported charging event -> inconsistent reading
    return {
      dischargeMah: null,
      energyJ: null,
      quality: 'unavailable',
      reason: 'inconsistent_negative_discharge',
    };
  }

  // Cross-check with percentage change if available (e.g. counter stuck while % dropped significantly)
  if (
    pctBefore !== null &&
    pctAfter !== null &&
    pctBefore - pctAfter >= 5 &&
    delta === 0
  ) {
    return {
      dischargeMah: null,
      energyJ: null,
      quality: 'partial',
      reason: 'charge_counter_stalled',
    };
  }

  const dischargeMah = Number(delta.toFixed(2));
  const energyJ = Number((dischargeMah * avgVoltageV * 3.6).toFixed(2));
  return {
    dischargeMah,
    energyJ,
    quality: 'measured',
  };
}

/**
 * Numerical integration of battery samples with gap detection and charging plateau exclusion (Part 6 §20, §22).
 */
export function integrateBatterySamples(
  samples: BatterySample[],
  maxGapMs: number = DEFAULT_MAX_GAP_MS,
): {
  energyJ: number;
  screenOnEnergyJ: number;
  screenOffEnergyJ: number;
  screenOnDurationMs: number;
  screenOffDurationMs: number;
  avgCurrentMa: number;
  avgPowerW: number;
  minPowerW: number;
  maxPowerW: number;
  screenOnAvgPowerW: number | null;
  screenOnMinPowerW: number | null;
  screenOnMaxPowerW: number | null;
  screenOffAvgPowerW: number | null;
  screenOffMinPowerW: number | null;
  screenOffMaxPowerW: number | null;
  plateauExcludedMs: number;
  plateauConfidence: 'high' | 'uncertain' | 'none';
  gapCount: number;
  totalGapMs: number;
} {
  if (samples.length === 0) {
    return {
      energyJ: 0,
      screenOnEnergyJ: 0,
      screenOffEnergyJ: 0,
      screenOnDurationMs: 0,
      screenOffDurationMs: 0,
      avgCurrentMa: 0,
      avgPowerW: 0,
      minPowerW: 0,
      maxPowerW: 0,
      screenOnAvgPowerW: null,
      screenOnMinPowerW: null,
      screenOnMaxPowerW: null,
      screenOffAvgPowerW: null,
      screenOffMinPowerW: null,
      screenOffMaxPowerW: null,
      plateauExcludedMs: 0,
      plateauConfidence: 'none',
      gapCount: 0,
      totalGapMs: 0,
    };
  }

  const sorted = [...samples].sort((a, b) => a.ts - b.ts);
  let energyJ = 0;
  let screenOnEnergyJ = 0;
  let screenOffEnergyJ = 0;
  let screenOnDurationMs = 0;
  let screenOffDurationMs = 0;
  let currentWeightedSum = 0;
  let activeDurationMs = 0;
  let plateauExcludedMs = 0;
  let activeChargingEnergyJ = 0;
  let activeChargingDurationMs = 0;
  let activeScreenOnChargingEnergyJ = 0;
  let activeScreenOnChargingMs = 0;
  let activeScreenOffChargingEnergyJ = 0;
  let activeScreenOffChargingMs = 0;

  let gapCount = 0;
  let totalGapMs = 0;

  let minPowerW = Number.POSITIVE_INFINITY;
  let maxPowerW = 0;
  let screenOnMin = Number.POSITIVE_INFINITY;
  let screenOnMax = 0;
  let screenOffMin = Number.POSITIVE_INFINITY;
  let screenOffMax = 0;
  let hasScreenOn = false;
  let hasScreenOff = false;

  // Detect charging plateau (stabilized >= 99% or ~80% battery protection limit with very low current < 180mA)
  const isPlateauSample = (s: BatterySample) =>
    s.isCharging &&
    Math.abs(s.currentMa) <= 180 &&
    (s.pct >= 99 || (s.pct >= 79 && s.pct <= 81));

  for (let i = 0; i < sorted.length; i++) {
    const s = sorted[i];
    const p = computeInstantPowerW(s.voltageV, s.currentMa);
    if (!isPlateauSample(s)) {
      minPowerW = Math.min(minPowerW, p);
      maxPowerW = Math.max(maxPowerW, p);
      if (s.screenOn) {
        hasScreenOn = true;
        screenOnMin = Math.min(screenOnMin, p);
        screenOnMax = Math.max(screenOnMax, p);
      } else {
        hasScreenOff = true;
        screenOffMin = Math.min(screenOffMin, p);
        screenOffMax = Math.max(screenOffMax, p);
      }
    }

    if (i === 0) continue;
    const prev = sorted[i - 1];
    const dtMs = s.ts - prev.ts;
    if (dtMs <= 0) continue;

    if (dtMs > maxGapMs) {
      gapCount += 1;
      totalGapMs += dtMs;
      continue;
    }

    const dtSec = dtMs / 1000;
    const pPrev = computeInstantPowerW(prev.voltageV, prev.currentMa);
    const avgP = (pPrev + p) / 2;
    const avgAbsI = (Math.abs(prev.currentMa) + Math.abs(s.currentMa)) / 2;
    const sliceEnergy = avgP * dtSec;

    energyJ += sliceEnergy;
    activeDurationMs += dtMs;
    currentWeightedSum += avgAbsI * dtMs;

    const plateau = isPlateauSample(prev) && isPlateauSample(s);
    if (plateau) {
      plateauExcludedMs += dtMs;
    } else {
      activeChargingEnergyJ += sliceEnergy;
      activeChargingDurationMs += dtMs;
    }

    if (prev.screenOn) {
      screenOnDurationMs += dtMs;
      screenOnEnergyJ += sliceEnergy;
      if (!plateau) {
        activeScreenOnChargingEnergyJ += sliceEnergy;
        activeScreenOnChargingMs += dtMs;
      }
    } else {
      screenOffDurationMs += dtMs;
      screenOffEnergyJ += sliceEnergy;
      if (!plateau) {
        activeScreenOffChargingEnergyJ += sliceEnergy;
        activeScreenOffChargingMs += dtMs;
      }
    }
  }

  const avgCurrentMa = activeDurationMs > 0 ? currentWeightedSum / activeDurationMs : Math.abs(sorted[0].currentMa);
  const avgPowerW =
    activeChargingDurationMs > 0
      ? activeChargingEnergyJ / (activeChargingDurationMs / 1000)
      : activeDurationMs > 0
      ? energyJ / (activeDurationMs / 1000)
      : computeInstantPowerW(sorted[0].voltageV, sorted[0].currentMa);

  const screenOnAvgPowerW =
    activeScreenOnChargingMs > 0
      ? activeScreenOnChargingEnergyJ / (activeScreenOnChargingMs / 1000)
      : screenOnDurationMs > 0
      ? screenOnEnergyJ / (screenOnDurationMs / 1000)
      : null;

  const screenOffAvgPowerW =
    activeScreenOffChargingMs > 0
      ? activeScreenOffChargingEnergyJ / (activeScreenOffChargingMs / 1000)
      : screenOffDurationMs > 0
      ? screenOffEnergyJ / (screenOffDurationMs / 1000)
      : null;

  let plateauConfidence: 'high' | 'uncertain' | 'none' = 'none';
  if (plateauExcludedMs > 0) {
    const lastPct = sorted[sorted.length - 1].pct;
    plateauConfidence = lastPct >= 99 || (lastPct >= 79 && lastPct <= 81) ? 'high' : 'uncertain';
  } else if (sorted.some((s) => s.isCharging && s.pct >= 79 && s.pct <= 81)) {
    plateauConfidence = 'uncertain';
  }

  return {
    energyJ: Number(energyJ.toFixed(2)),
    screenOnEnergyJ: Number(screenOnEnergyJ.toFixed(2)),
    screenOffEnergyJ: Number(screenOffEnergyJ.toFixed(2)),
    screenOnDurationMs,
    screenOffDurationMs,
    avgCurrentMa: Number(avgCurrentMa.toFixed(1)),
    avgPowerW: Number(avgPowerW.toFixed(3)),
    minPowerW: Number((minPowerW === Number.POSITIVE_INFINITY ? 0 : minPowerW).toFixed(3)),
    maxPowerW: Number(maxPowerW.toFixed(3)),
    screenOnAvgPowerW: screenOnAvgPowerW !== null ? Number(screenOnAvgPowerW.toFixed(3)) : null,
    screenOnMinPowerW: hasScreenOn && screenOnMin !== Number.POSITIVE_INFINITY ? Number(screenOnMin.toFixed(3)) : null,
    screenOnMaxPowerW: hasScreenOn ? Number(screenOnMax.toFixed(3)) : null,
    screenOffAvgPowerW: screenOffAvgPowerW !== null ? Number(screenOffAvgPowerW.toFixed(3)) : null,
    screenOffMinPowerW: hasScreenOff && screenOffMin !== Number.POSITIVE_INFINITY ? Number(screenOffMin.toFixed(3)) : null,
    screenOffMaxPowerW: hasScreenOff ? Number(screenOffMax.toFixed(3)) : null,
    plateauExcludedMs,
    plateauConfidence,
    gapCount,
    totalGapMs,
  };
}

/**
 * Determines whether a new charging/discharging session should continue the previous logical session
 * under the 2-minute continuation rule (Part 8 §27):
 * - Same session type (charging->charging or discharging->discharging)
 * - Interruption gap <= 2 minutes (120,000 ms)
 * - Never merges charging with discharging.
 */
export function shouldContinueLogicalSession(
  previous: Pick<BatterySessionSummary, 'type' | 'endTs'>,
  nextType: 'charging' | 'discharging',
  nextStartTs: number,
): { continueSession: boolean; gapMs: number } {
  const gapMs = Math.max(0, nextStartTs - previous.endTs);
  if (previous.type !== nextType) {
    return { continueSession: false, gapMs };
  }
  return {
    continueSession: gapMs <= TWO_MINUTES_MS,
    gapMs,
  };
}

/**
 * Estimates battery capacity from a single session (Part 7 §23-24).
 * Formula: Estimated Capacity (mAh) = (abs(delta_mAh) / abs(delta_pct)) * 100
 * Requires abs(delta_pct) >= 20 percentage points (NOT ending % > 20%).
 */
export function evaluateSessionCapacityEligibility(params: {
  type: 'charging' | 'discharging';
  initialPct: number;
  finalPct: number;
  initialRemainingMah: number | null;
  finalRemainingMah: number | null;
  designCapacityMah?: number;
}): {
  eligible: boolean;
  estimatedCapacityMah: number | null;
  rejectionReason: string | null;
} {
  const { type, initialPct, finalPct, initialRemainingMah, finalRemainingMah, designCapacityMah = 5000 } = params;

  if (
    initialRemainingMah === null ||
    finalRemainingMah === null ||
    !Number.isFinite(initialRemainingMah) ||
    !Number.isFinite(finalRemainingMah) ||
    initialRemainingMah < 0 ||
    finalRemainingMah < 0
  ) {
    return { eligible: false, estimatedCapacityMah: null, rejectionReason: 'invalid_remaining_mah' };
  }

  if (
    !Number.isFinite(initialPct) ||
    !Number.isFinite(finalPct) ||
    initialPct < 0 ||
    initialPct > 100 ||
    finalPct < 0 ||
    finalPct > 100
  ) {
    return { eligible: false, estimatedCapacityMah: null, rejectionReason: 'invalid_percentage' };
  }

  const pctDelta = type === 'charging' ? finalPct - initialPct : initialPct - finalPct;
  const mahDelta =
    type === 'charging'
      ? finalRemainingMah - initialRemainingMah
      : initialRemainingMah - finalRemainingMah;

  if (Math.abs(pctDelta) < 20) {
    return { eligible: false, estimatedCapacityMah: null, rejectionReason: 'below_20pp_change' };
  }

  if (pctDelta <= 0 || mahDelta <= 0) {
    return { eligible: false, estimatedCapacityMah: null, rejectionReason: 'inconsistent_direction' };
  }

  const est = (mahDelta / pctDelta) * 100;
  // Reject obvious physical measurement outliers (<30% or >150% of nominal design capacity)
  if (est < designCapacityMah * 0.3 || est > designCapacityMah * 1.5) {
    return { eligible: false, estimatedCapacityMah: null, rejectionReason: 'outlier_rejected' };
  }

  return {
    eligible: true,
    estimatedCapacityMah: Number(est.toFixed(1)),
    rejectionReason: null,
  };
}

function rejectStatisticalOutliers(values: number[]): number[] {
  if (values.length < 4) return values;
  const sorted = [...values].sort((a, b) => a - b);
  const q1 = sorted[Math.floor(sorted.length * 0.25)];
  const q3 = sorted[Math.floor(sorted.length * 0.75)];
  const iqr = q3 - q1;
  const low = q1 - 1.5 * iqr;
  const high = q3 + 1.5 * iqr;
  return sorted.filter((v) => v >= low && v <= high);
}

/**
 * Computes separate primary (latest 100 valid sessions each for charging & discharging)
 * and supplementary 60-day rolling capacity & health estimates (Part 7 §25-26).
 */
export function computeCapacityHealthSummary(
  sessions: BatterySessionSummary[],
  designCapacityMah: number,
  nowTs: number = Date.now(),
): CapacityEstimateSummary {
  const validCharging = sessions
    .filter((s) => s.type === 'charging' && s.capacityEligible && s.estimatedCapacityMah !== null)
    .sort((a, b) => b.endTs - a.endTs)
    .slice(0, 100);

  const validDischarging = sessions
    .filter((s) => s.type === 'discharging' && s.capacityEligible && s.estimatedCapacityMah !== null)
    .sort((a, b) => b.endTs - a.endTs)
    .slice(0, 100);

  const sixtyDaysAgo = nowTs - 60 * 24 * 60 * 60 * 1000;
  const recent60 = sessions.filter(
    (s) => s.capacityEligible && s.estimatedCapacityMah !== null && s.endTs >= sixtyDaysAgo && s.endTs <= nowTs,
  );

  const summarizeGroup = (group: BatterySessionSummary[]) => {
    const rawVals = group.map((g) => g.estimatedCapacityMah as number);
    const filtered = rejectStatisticalOutliers(rawVals);
    if (filtered.length === 0) {
      return {
        estimatedMah: null,
        healthPct: null,
        acceptedSessions: 0,
        quality: 'unavailable' as MeasurementQuality,
        confidence: 'insufficient' as const,
      };
    }
    const avg = filtered.reduce((acc, v) => acc + v, 0) / filtered.length;
    const health = designCapacityMah > 0 ? (avg / designCapacityMah) * 100 : null;
    const confidence: 'high' | 'moderate' | 'low' | 'insufficient' =
      filtered.length >= 20 ? 'high' : filtered.length >= 5 ? 'moderate' : 'low';
    return {
      estimatedMah: Math.round(avg),
      healthPct: health !== null ? Number(health.toFixed(1)) : null,
      acceptedSessions: filtered.length,
      quality: 'estimated' as MeasurementQuality,
      confidence,
    };
  };

  const cStat = summarizeGroup(validCharging);
  const dStat = summarizeGroup(validDischarging);
  const rStat = summarizeGroup(recent60);

  let combinedPrimaryMah: number | null = null;
  let combinedHealthPct: number | null = null;
  if (cStat.estimatedMah !== null && dStat.estimatedMah !== null) {
    const totalW = cStat.acceptedSessions + dStat.acceptedSessions;
    combinedPrimaryMah = Math.round(
      (cStat.estimatedMah * cStat.acceptedSessions + dStat.estimatedMah * dStat.acceptedSessions) / totalW,
    );
  } else {
    combinedPrimaryMah = cStat.estimatedMah ?? dStat.estimatedMah;
  }
  if (combinedPrimaryMah !== null && designCapacityMah > 0) {
    combinedHealthPct = Number(((combinedPrimaryMah / designCapacityMah) * 100).toFixed(1));
  }

  return {
    designCapacityMah,
    chargingPrimary: {
      ...cStat,
      windowLabel: `Latest ${cStat.acceptedSessions}/100 valid charging sessions`,
    },
    dischargingPrimary: {
      ...dStat,
      windowLabel: `Latest ${dStat.acceptedSessions}/100 valid discharging sessions`,
    },
    combinedPrimaryMah,
    combinedHealthPct,
    recent60Day: rStat,
  };
}

/**
 * Reconciles whole-device discharge against app-attributed discharge and screen-off discharge (Part 9 §31).
 */
export function reconcileBatteryAttribution(params: {
  wholeDeviceDischargeMah: number | null;
  appAttributedMah: number;
  screenOffDischargeMah: number | null;
}): {
  wholeDeviceDischargeMah: number | null;
  appAttributedMah: number;
  screenOffDischargeMah: number | null;
  unallocatedDeviceMah: number | null;
  reconciliationAdjustmentMah: number;
} {
  const { wholeDeviceDischargeMah, appAttributedMah, screenOffDischargeMah } = params;
  const screenOff = screenOffDischargeMah ?? 0;

  if (wholeDeviceDischargeMah === null) {
    return {
      wholeDeviceDischargeMah: null,
      appAttributedMah: Number(appAttributedMah.toFixed(2)),
      screenOffDischargeMah,
      unallocatedDeviceMah: null,
      reconciliationAdjustmentMah: 0,
    };
  }

  const accounted = appAttributedMah + screenOff;
  if (accounted <= wholeDeviceDischargeMah) {
    return {
      wholeDeviceDischargeMah: Number(wholeDeviceDischargeMah.toFixed(2)),
      appAttributedMah: Number(appAttributedMah.toFixed(2)),
      screenOffDischargeMah,
      unallocatedDeviceMah: Number((wholeDeviceDischargeMah - accounted).toFixed(2)),
      reconciliationAdjustmentMah: 0,
    };
  }

  // Never allow app attribution + screen-off to exceed whole-device discharge silently
  const excess = accounted - wholeDeviceDischargeMah;
  const adjustedApps = Math.max(0, wholeDeviceDischargeMah - screenOff);
  return {
    wholeDeviceDischargeMah: Number(wholeDeviceDischargeMah.toFixed(2)),
    appAttributedMah: Number(adjustedApps.toFixed(2)),
    screenOffDischargeMah,
    unallocatedDeviceMah: 0,
    reconciliationAdjustmentMah: Number((-excess).toFixed(2)),
  };
}

/**
 * Floating Timer Remaining Energy & Time calculations (Part 10 §34):
 * Remaining Energy (J) = Remaining Battery Charge (mAh) * Current Battery Voltage (V) * 3.6
 * Remaining Time (s) = Remaining Energy (J) / Average Power (W)
 */
export function computeRemainingRuntimeSec(
  remainingMah: number | null,
  voltageV: number,
  avgPowerW: number | null,
): number | null {
  if (
    remainingMah === null ||
    avgPowerW === null ||
    !Number.isFinite(remainingMah) ||
    !Number.isFinite(voltageV) ||
    !Number.isFinite(avgPowerW) ||
    remainingMah <= 0 ||
    voltageV <= 0 ||
    avgPowerW <= 0.05
  ) {
    return null;
  }
  const remainingEnergyJ = remainingMah * voltageV * 3.6;
  return Math.round(remainingEnergyJ / avgPowerW);
}

/**
 * Average Current (mA) = Total Attributed mAh / Total On-Battery Foreground Time (hours)
 * Average Power (W) = Total Attributed Energy (J) / Total On-Battery Foreground Time (seconds)
 */
export function computeAppPowerAndCurrent(
  attributedMah: number | null,
  attributedEnergyJ: number | null,
  onBatteryForegroundMs: number,
): { avgCurrentMa: number | null; avgPowerW: number | null } {
  if (onBatteryForegroundMs <= 0) {
    return { avgCurrentMa: null, avgPowerW: null };
  }
  const hours = onBatteryForegroundMs / 3_600_000;
  const seconds = onBatteryForegroundMs / 1000;
  return {
    avgCurrentMa: attributedMah !== null ? Number((attributedMah / hours).toFixed(1)) : null,
    avgPowerW: attributedEnergyJ !== null ? Number((attributedEnergyJ / seconds).toFixed(3)) : null,
  };
}

export function sumScreenOffIntervals(intervals: ScreenOffInterval[]): {
  totalDurationMs: number;
  totalDischargeMah: number | null;
  totalEnergyJ: number | null;
} {
  let totalDurationMs = 0;
  let mahSum = 0;
  let energySum = 0;
  let hasAnyMah = false;
  let hasAnyEnergy = false;

  for (const iv of intervals) {
    totalDurationMs += Math.max(0, iv.endTs - iv.startTs);
    if (iv.dischargeMah !== null) {
      mahSum += iv.dischargeMah;
      hasAnyMah = true;
    }
    if (iv.energyJ !== null) {
      energySum += iv.energyJ;
      hasAnyEnergy = true;
    }
  }

  return {
    totalDurationMs,
    totalDischargeMah: hasAnyMah ? Number(mahSum.toFixed(2)) : null,
    totalEnergyJ: hasAnyEnergy ? Number(energySum.toFixed(2)) : null,
  };
}
