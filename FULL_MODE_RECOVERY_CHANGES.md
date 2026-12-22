# Full Mode Recovery Changes

This source package contains an implementation update for Supreme ON's Full-mode recovery model.

## Intended data model

- **M** is the measured hourly dataset produced by the live monitoring and aggregation pipeline. Its existing battery-attribution calculation is retained.
- **H** is a separate recovered hourly dataset. Historical OS screen/app activity and available NetworkStats data are stored in the recovered tables, never inserted into M by the historical UsageEvents recovery path.
- **F = M + H**. H contains only contributions not already represented in M. For screen/app activity, the comparison is interval-based rather than a subtraction of two aggregate totals.
- Screen-on/off time, foreground time, sessions, and available mobile/Wi-Fi byte directions are recovered facts. Battery/resource values in H are estimates derived from measured baselines and remain explicitly distinguishable from measured values.
- A null metric means unknown/unavailable; it is not a measured zero.

## Changes in this package

1. Removed the service-side historical UsageEvents reconciliation that inserted OS-reconstructed foreground intervals into `raw_foreground_sessions` as `PARTIAL`. Historical UsageEvents now have one recovery path: `ScreenTimeRecoveryEngine` into H. Live focus tracking and checkpoint-based interrupted-live-session recovery remain intact.
2. Expanded the recovered hourly app/device Room entities to have the same number of metric/schema columns as the corresponding measured hourly entities. New columns are nullable where data may be unavailable.
3. Added Room migrations 8 -> 9 (H metric fields), 9 -> 10 (M schema-alignment fields), and 10 -> 11 (compact interval provenance). Existing measured values are not rewritten by these migrations.
4. Persisted recovered screen/app interval coverage in compact hourly fields. Incremental scans subtract previously recovered spans and append only newly discovered non-overlapping spans. Repeated scans do not add the same interval twice.
5. When an hour-level ceiling forces app/device recovered duration to be scaled, the compact interval coverage is also limited to the duration actually stored. This prevents the provenance ledger from claiming time that the aggregate no longer contains.
6. Preserved recovered resource/network sidecar fields and network-only H rows when a later screen-time scan updates the same hour.
7. Made network completeness directional: Wi-Fi RX, Wi-Fi TX, mobile RX, and mobile TX are checked independently. An existing measured direction suppresses only the matching H direction.
8. Materialized available OS per-app network history as H rows even when an app has no recovered foreground interval in that hour. These network-only rows do not invent foreground time.
9. Persisted estimated resource values and model/confidence/timestamp metadata into the expanded H rows. Historical UsageEvents cannot establish whether the phone was charging, so recovered charging/on-battery foreground split remains null.
10. Added a per-hour, local-calendar-day estimate refresh gate. An unsealed H hour's resource estimates keep the same value for the remainder of the local day once estimated; new screen-time/session/network facts may still be added immediately. A new model version can trigger a new estimate.
11. Updated backup import parsing for the expanded measured and recovered hourly schemas while remaining tolerant of older backups that lack the new columns.
12. Added regression assertions for recovered sidecar preservation, network-only row preservation, independent network directions, daily estimate refresh, and incremental non-overlapping interval union.

## Sealing behaviour

H uses the application's existing `sealedUntilEpochMs` watermark. Screen recovery and estimation skip H rows older than the shared watermark; therefore the corresponding H hour becomes immutable when the measured hourly sealing boundary advances past that hour. H is not intended to have an independent sealing schedule.

The existing watermark is based on the start of a local calendar day roughly ten days old, not a separate exact `hourStart + 240 hours` deadline. The implementation preserves this existing project-wide sealing contract rather than silently changing retention semantics.

## Important limitations and migration notes

- **Legacy H intervals:** Existing recovered aggregates created before interval provenance was added have `foregroundIntervalsCompact` / device interval fields set to null. Exact historical sub-hour coverage cannot be reconstructed from an old aggregate total. Until Android provides an authoritative scan for that hour, merging remains conservative (`max(existing, fresh)`) for those legacy rows rather than risking double counting. New H rows store exact compact intervals and support interval-union updates.
- **Old raw PARTIAL rows:** Historical UsageEvents intervals written by older app versions may still exist in `raw_foreground_sessions`. They are not automatically deleted or bulk-reclassified because the same `PARTIAL` quality is also used for legitimate interrupted live-session checkpoint records. If a user deletes only hourly aggregates while retaining raw sessions, the normal aggregation engine may rebuild hourly rows from retained raw records. A truly empty M reset must include the raw measured source records/coverage as well as the hourly aggregates; the new source no longer creates additional historical UsageEvents rows in M.
- **Network baseline gate:** The current estimator coordinator still requires a sufficient measured battery/resource baseline before it runs the historical OS network query. When the baseline is insufficient, H screen facts remain available but network-only recovery can be delayed. Resource estimates are correctly unavailable until a baseline exists.
- **Android history availability:** Recovery can only use historical UsageEvents and NetworkStats that Android still exposes to this app and for which required permissions/access are granted. It cannot reconstruct history Android has already discarded.
- **Build verification:** The Android Gradle build and JUnit suite could not be run in this environment. `./gradlew testDebugUnitTest --no-daemon` attempted to download Gradle 9.3.1 and failed because `services.gradle.org` was unreachable; no Android SDK (`ANDROID_HOME`/`android.jar`) was available. Kotlin syntax parsing was checked on the key modified recovery/estimation sources, but this is not a substitute for a full Android build and test run.
