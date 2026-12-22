# Supreme ON

**Supreme ON** is a 100% offline Android device-intelligence platform written in Kotlin and Jetpack Compose with a battery-efficient OLED dark UI and permanent local SQLite (Room) persistence.

## Package Identity
- **Application Name:** `Supreme ON`
- **Application ID:** `com.aistudio.supremeon.kxqvzm`
- **Namespace:** `com.example`
- **Min SDK:** 24 | **Target SDK:** 36 | **Compile SDK:** 36.1
- **Privacy:** No `INTERNET` permission. Accessibility uses `canRetrieveWindowContent = false`. `allowBackup="false"` keeps raw telemetry strictly local to the device unless explicitly exported.

## Key Capabilities
1. **Live Telemetry & OLED Dashboard (`Home`)**: Real-time battery gauge (%, remaining mAh via charge-counter, mA, V, W, °C, cycle count when supported), Today's activity KPIs, Top Apps, measured-only runtime predictions & drain rates, automatic local insights, subsystem health indicators, and instant `Complete` ↔ `Full` screen-time mode switching.
2. **Screen-Time & Foreground App Analytics (`Usage`)**: Privacy-strict AccessibilityService foreground detection with persisted Usage-Access reconciliation (even after restarts or OEM kills), overlap-safe gap-only session inserts, single-application attribution paused on screen-off, 10 date presets + custom local-calendar range, 24-hour usage profile chart, lazy `Lifetime → Year → Month → Day → Hour` drill-down, search/filter/sort options, and individual App Detail analytics.
3. **Gap-Only Screen-Time Recovery, Full-Mode Estimates & Complete / Full Display Modes**:
   - **Separate storage (Room v7)**: `measured_coverage_hours`, `recovered_hourly_app_screen`, `recovered_hourly_device_screen`, and `recovered_daily_screen` store recovered screen time. Derived Full-mode usage estimates live in separate tables (`estimated_hourly_app`, `estimated_hourly_device`, `estimated_daily`, `estimated_true_battery_hourly_app`, `estimated_true_battery_hourly_device`, `app_estimation_profile`, `device_estimation_profile`, `estimation_state`, and `operation_reports`). Estimates are **never** written into measured tables and are excluded from ZIP backups (rebuilt automatically after restore).
   - **How recovery & estimation work**: Scans Android `UsageStatsManager.queryEvents()` (up to 14 days, honoring the optional `Include pre-install history` toggle which defaults to **OFF**) and fills strictly uncovered gaps against the persistent measured-coverage ledger. Historical Wi-Fi and mobile data totals are **never estimated** — they are recovered directly from Android `NetworkStatsManager.queryDetails()` (with `querySummary()` fallback) across all UIDs when retained by the OS. Only battery metrics (`mAh`, energy `J`, and component breakdown) are estimated for recovered hours using a deterministic offline model from measured discharging baselines (recency half-life 21d, shrinkage `k=1.5` toward category/global prior, proportional device cap via `ScreenTimeReconciler`).
   - **Protected baselines**: Baseline profiles never read from recovered or estimated tables. Automatic recalculation runs debounced via `EstimationCoordinator` inside `DatabaseMaintenanceCoordinator.runExclusiveMaintenance` whenever measured data, recovery, restore, deletions, or `designCapacityMah` change.
   - **Android API limitation**: Device-level `SCREEN_INTERACTIVE` / `SCREEN_NON_INTERACTIVE` recovery requires **Android 9+ (API 28+)**; shutdown/startup guards require API 26/27.
   - **Display modes**:
     - `Complete` *(default)*: Shows directly measured telemetry only — unchanged from baseline behavior.
     - `Full`: Adds gap-only recovered screen time (`UsageEvents`), OS-recovered Wi-Fi/mobile totals (`NetworkStatsManager`), and derived battery/energy estimates (`est.` with diagonally hatched amber styling). Network usage is never estimated.
     - **Live/present metrics remain measured-only in both modes**: live current/voltage/power, runtime ETA, live drain rate, battery health & capacity, temperature, battery & charging sessions, USB and power-source history.
   - **Weekly provenance & Distribution comparison**: Missing days with recovered device screen-on time promote to `Recovered` in `Full` mode; `CONFIRMED_ZERO` days with conflicting recovered events remain `CONFIRMED_ZERO` and surface an explicit conflict warning. Weekly > Distribution includes a device-total vs. selected-app cumulative curve sharing identical timestamps and clamping app totals to device totals.
   - **Controls (`Settings`)**: Organized into a searchable 10-category hub with deep links, reusable `OperationReportView` (with Copy/Share and Backup History), and 3-tier **Delete & Reset** with inline scope chips, live row counts, dry-run impact counts, stale-backup nudge, and hold-to-confirm protection.
4. **Battery Intelligence, Health & Sessions (`Battery`)**: Configurable 1s–60s + adaptive sampling, exact pre-screen-OFF/post-screen-ON charge-counter boundary mAh calculation (each OFF span is reserved once and excluded from overlapping sample mAh integration), 2-minute logical session continuation, charging plateau exclusion, >=20 percentage-point capacity & health estimation, permanent compressed session graphs, and measured-only drain/health rate tags.
5. **Live & Historical Network Analytics (`Network`)**: Android `NetworkStatsManager` Wi-Fi & mobile download/upload tracking without VPN interception, independent **Wi-Fi** and **Mobile Data** live monitoring toggles, 2-minute reconnection grace window, per-app breakdowns, independent direction & transport (`All networks` / `Wi-Fi` / `Mobile`) cumulative curve filters, and monthly billing-cycle allowance alerts.
6. **Independent USB & External Power (`Devices`)**: Event-driven USB peripheral tracking separate from AC/USB/Wireless power-source history, plus SAF CSV export.
7. **Floating Overlays & Data Management (`Settings`)**: Customizable 4-mode Floating Timer and Floating Info Window with clean **Touchable** and **Untouchable** modes. Idempotent hourly/daily aggregation with 24-hour raw data cleanup, SHA-256 verified ZIP backup/restore preserving recovered provenance (excluding rebuildable estimates), Daily CSV export with separate `Measured`, `Recovered`, `Full`, `Provenance`, `HasConflictWithConfirmedZero`, `MeasuredMah`, `EstimatedMah`, `FullMah`, `EstimatedEnergyJ`, and `EstimateConfidence` columns, and 3-tier selective history deletion.

## Background Reliability (OEM Battery Managers)
Android OEM skins (HyperOS/MIUI, Samsung One UI, OnePlus/Oppo/Vivo/Realme) can aggressively stop background services even when Usage Access and Accessibility are granted. Allow **Unrestricted / No restrictions** battery usage, enable **Autostart**, and lock Supreme ON in Recents when needed. See the in-app **Permission Setup Wizard** for device-specific steps.

## Build & Test Instructions
```bash
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

### One-tap GitHub Actions build

The repository also includes `.github/workflows/android-build.yml`. Upload the extracted project contents to a GitHub repository's root, commit them to `main` or `master`, then open **Actions → Android Build → Run workflow**. The workflow compiles the debug APK and attaches it as the **supreme-on-debug-apk** artifact. Full steps and the debug-signing note are in [`GITHUB_ACTIONS_BUILD.md`](GITHUB_ACTIONS_BUILD.md). The exact battery boundary accounting rule is documented in [`SCREEN_OFF_BOUNDARY_FIX.md`](SCREEN_OFF_BOUNDARY_FIX.md).
