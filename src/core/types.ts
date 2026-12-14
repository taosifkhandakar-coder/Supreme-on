export type MeasurementQuality =
  | 'measured'
  | 'estimated'
  | 'recovered'
  | 'partial'
  | 'unavailable';

export type MonitoringState =
  | 'active'
  | 'inactive'
  | 'restricted'
  | 'permission_required'
  | 'unavailable';

export type PowerSourceType = 'BATTERY' | 'USB' | 'AC' | 'WIRELESS' | 'OTHER';

export type DatePreset =
  | 'today'
  | 'yesterday'
  | 'this_week'
  | 'last_7_days'
  | 'last_30_days'
  | 'this_month'
  | 'last_month'
  | 'this_year'
  | 'lifetime'
  | 'custom';

export interface AppIdentity {
  packageName: string;
  appName: string;
  category: string;
  isSystem: boolean;
  uid: number;
  iconBg: string;
  iconGlyph: string;
}

export interface RawForegroundSession {
  id: string;
  packageName: string;
  startTs: number;
  endTs: number;
  isCharging: boolean;
  screenOn: boolean;
  attributedMah: number | null;
  attributedEnergyJ: number | null;
  wifiRxBytes: number | null;
  wifiTxBytes: number | null;
  mobileRxBytes: number | null;
  mobileTxBytes: number | null;
  quality: MeasurementQuality;
  aggregated: boolean;
}

export interface ScreenOffInterval {
  id: string;
  startTs: number;
  endTs: number;
  remainingBeforeMah: number | null;
  remainingAfterMah: number | null;
  pctBefore: number | null;
  pctAfter: number | null;
  hadChargingInterruption: boolean;
  dischargeMah: number | null;
  energyJ: number | null;
  quality: MeasurementQuality;
  aggregated: boolean;
}

export interface BatterySample {
  id?: number;
  sessionId: string;
  ts: number;
  pct: number;
  remainingMah: number | null;
  currentMa: number; // positive = charging, negative = discharging
  voltageV: number;
  powerW: number;
  tempC: number;
  isCharging: boolean;
  powerSource: PowerSourceType;
  screenOn: boolean;
  quality: MeasurementQuality;
}

export interface BatterySessionSummary {
  id: string;
  type: 'charging' | 'discharging';
  startTs: number;
  endTs: number;
  initialPct: number;
  finalPct: number;
  pctChange: number;
  initialRemainingMah: number | null;
  finalRemainingMah: number | null;
  estimatedMah: number | null;
  durationMs: number;
  screenOnDurationMs: number;
  screenOffDurationMs: number;
  screenOnMah: number | null;
  screenOffMah: number | null;
  screenOnEnergyJ: number | null;
  screenOffEnergyJ: number | null;
  powerSource: PowerSourceType;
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
  energyJ: number;
  avgTempC: number;
  sampleCount: number;
  gapCount: number;
  totalGapMs: number;
  capacityEligible: boolean;
  capacityRejectionReason: string | null;
  estimatedCapacityMah: number | null;
  compressedProfileJson: string;
  quality: MeasurementQuality;
  isActive: boolean;
}

export interface CompressedSessionPoint {
  ts: number;
  pct: number;
  currentMa: number;
  voltageV: number;
  powerW: number;
  tempC: number;
  screenOn: boolean;
}

export interface HourlyAppAggregate {
  id: string; // `${localDate}_${hour}_${packageName}`
  packageName: string;
  hourStartTs: number;
  localDate: string; // YYYY-MM-DD
  localHour: number; // 0..23
  totalForegroundMs: number;
  onBatteryForegroundMs: number;
  chargingForegroundMs: number;
  sessionCount: number;
  launchCount: number;
  attributedMah: number | null;
  attributedEnergyJ: number | null;
  avgCurrentMa: number | null;
  avgPowerW: number | null;
  wifiRxBytes: number | null;
  wifiTxBytes: number | null;
  mobileRxBytes: number | null;
  mobileTxBytes: number | null;
  quality: MeasurementQuality;
}

export interface DailyAggregate {
  localDate: string; // YYYY-MM-DD
  screenOnMs: number;
  screenOffMs: number;
  combinedForegroundMs: number;
  appsUsedCount: number;
  totalSessions: number;
  wholeDeviceDischargeMah: number | null;
  appAttributedDischargeMah: number | null;
  screenOffDischargeMah: number | null;
  unallocatedDischargeMah: number | null;
  reconciliationAdjustmentMah: number | null;
  totalEnergyJ: number | null;
  chargingSessionsCount: number;
  dischargingSessionsCount: number;
  wifiRxBytes: number | null;
  wifiTxBytes: number | null;
  mobileRxBytes: number | null;
  mobileTxBytes: number | null;
  usbInsertionsCount: number;
  quality: MeasurementQuality;
}

export type UsbDeviceCategory =
  | 'USB Audio'
  | 'Communication Device'
  | 'HID (Keyboard/Mouse)'
  | 'Imaging Device'
  | 'Printer'
  | 'Mass Storage'
  | 'USB Hub'
  | 'CDC Data'
  | 'Smart Card'
  | 'USB Video'
  | 'Vendor Specific'
  | 'Generic USB';

export interface UsbDeviceRecord {
  deviceKey: string;
  name: string;
  vendorId: string;
  productId: string;
  serialFingerprint: string | null;
  identityConfidence: 'serial_verified' | 'path_and_vid_pid';
  category: UsbDeviceCategory;
  insertionsCount: number;
  lastConnectedTs: number;
  isConnected: boolean;
}

export interface UsbConnectionEvent {
  id: string;
  deviceKey: string;
  deviceName: string;
  vendorId: string;
  productId: string;
  category: UsbDeviceCategory;
  attachTs: number;
  detachTs: number | null;
  durationMs: number;
  detachMethod: 'observed' | 'estimated_interruption' | 'active';
}

export interface CapacityEstimateSummary {
  designCapacityMah: number;
  chargingPrimary: {
    estimatedMah: number | null;
    healthPct: number | null;
    acceptedSessions: number;
    windowLabel: string;
    quality: MeasurementQuality;
    confidence: 'high' | 'moderate' | 'low' | 'insufficient';
  };
  dischargingPrimary: {
    estimatedMah: number | null;
    healthPct: number | null;
    acceptedSessions: number;
    windowLabel: string;
    quality: MeasurementQuality;
    confidence: 'high' | 'moderate' | 'low' | 'insufficient';
  };
  combinedPrimaryMah: number | null;
  combinedHealthPct: number | null;
  recent60Day: {
    estimatedMah: number | null;
    healthPct: number | null;
    acceptedSessions: number;
    quality: MeasurementQuality;
    confidence: 'high' | 'moderate' | 'low' | 'insufficient';
  };
}

export interface AppSettings {
  installEpochTs: number;
  designCapacityMah: number;
  samplingIntervalSec: 1 | 2 | 5 | 10 | 15 | 30 | 60;
  adaptiveLowPower: boolean;
  includeSystemApps: boolean;
  autoUiRefresh: boolean;
  uiRefreshIntervalSec: number;
  theme: 'dark' | 'light';
  monthlyDataAllowanceMb: number;
  billingCycleStartDay: number;
  mobileDataWarningPct: number;
  dailyDataAlertMb: number;
  notifications: {
    excessiveScreenTime: boolean;
    highAppUsage: boolean;
    highMobileData: boolean;
    monthlyDataThreshold: boolean;
    highBatteryTemp: boolean;
    unusualDischarge: boolean;
    monitoringInterruption: boolean;
    permissionRevocation: boolean;
  };
  monitoringEnabled: {
    appForeground: boolean;
    screenTime: boolean;
    battery: boolean;
    network: boolean;
    usb: boolean;
    floatingTimer: boolean;
    floatingInfoWindow: boolean;
    autoRecovery: boolean;
  };
  floatingTimerConfig: {
    mode: 'A' | 'B' | 'C' | 'D';
    timeFormat: 'full' | 'compact';
    textColor: string;
    bgColor: string;
    bgEnabled: boolean;
    opacity: number;
    textSizePx: number;
    fontWeight: 500 | 600 | 700;
    x: number;
    y: number;
  };
  floatingInfoConfig: {
    x: number;
    y: number;
    width: number;
    height: number;
    textSizePx: number;
    textColor: string;
    bgColor: string;
    bgEnabled: boolean;
    opacity: number;
    valueOnly: boolean;
    iconBased: boolean;
    autoCornerShift: boolean;
    cornerShiftIntervalSec: number;
    nonTouchable: boolean;
    rows: Array<'battery_pct' | 'current_ma' | 'power_w' | 'temp_c' | 'fg_app' | 'net_speed'>;
  };
  wizardCompleted: boolean;
}
