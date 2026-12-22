# Network snapshot reconciliation changes

## What was wrong

The network pipeline had several independently useful snapshots, but it treated them as if they were interchangeable:

1. A whole-device daily window from `NetworkStatsManager`.
2. Per-UID/per-package usage for app attribution.
3. Hourly whole-device and per-UID buckets used for hourly distribution.
4. Legacy daily/hourly rollup values produced by a cumulative-today remainder path.
5. Live `TrafficStats` deltas used by the advanced network/session monitor.

A daily rollup could therefore retain values from the old cumulative-remainder path while hourly OS buckets were being refreshed. In addition, the daily reader used a maximum of whole-device bytes and the UID sum. That allowed a duplicated or inflated UID breakdown to exceed the whole-device total. The Network screen could then prefer a persisted daily row over a more recent OS window. Tethering was also visualized as if it were a third transport even though it is already included in Wi-Fi/mobile totals.

## New source hierarchy

- For the daily device total, `querySummaryForDevice()` is authoritative for each transport when it succeeds. A valid zero is retained as zero.
- Per-UID summaries are used only when that transport's whole-device summary is unavailable. They are never maxed against or added to a successful device summary.
- The UID tethering bucket remains an attribution/detail subset. It is not added to the device total a second time.
- Daily totals and hourly distribution are now separate products. `daily_aggregates` stores source-tagged whole-window values. Hourly tables store only actual per-hour OS snapshots/UID attribution and are not summed over the daily snapshot to replace it.
- Wi-Fi and mobile daily provenance are tracked independently (`wifiNetworkTotalsSource`, `mobileNetworkTotalsSource`). A temporary failure of one transport's device query cannot downgrade or overwrite the last stronger snapshot for that transport. A later successful device summary upgrades the transport again.

## Hourly snapshot rules

- The cumulative-today remainder is not written into the current hourly row.
- The recent unsealed hourly window is synchronized from OS bucket snapshots. On service startup, date rollover, and at least every six hours, the app also revisits up to seven prior local calendar days, bounded by app installation and the seal watermark.
- A returned device-hour bucket takes precedence for that hour's device total. UID totals are fallback when the direct hourly device bucket is unavailable and UID coverage is known.
- Explicit zero values are applied only when the reader has coverage for that transport/hour. Missing/unavailable values do not automatically become zero.
- Existing app/device hourly entities are updated with `.copy()` changing only their network byte fields. Screen-on/off durations, app foreground time, battery mAh, energy, and session counts are not recalculated from network snapshots.
- Sealed hours are not rewritten.

## Screen-on/off boundary behavior

NetworkStats windows are wall-clock intervals, not screen-state intervals. The daily whole-device window and hourly OS windows therefore include traffic consumed while the display is OFF as well as while it is ON. This is intentional: network bytes are not assigned to screen-on or screen-off buckets, and they are not used to alter battery boundary attribution. The existing screen-on/off session state machine and battery attribution path remain unchanged. When the device wakes after a long screen-off period, the bounded recent hourly resync fills available unsealed network hours from Android history.

## Advanced live network monitor

The advanced monitor's `TrafficStats` counters and session deltas remain a separate live/session diagnostic stream. They are not added to `daily_aggregates` or hourly device totals. This prevents mixing cumulative interface counters/session deltas with `NetworkStatsManager` daily/hourly snapshots. They may still be shown in their own live/session views.

## Network screen presentation

- Wi-Fi and Mobile remain the only independent transport shares and donut slices.
- Hotspot/tethering is shown as an informational subset with RX/TX and absolute bytes, not as an additional percentage or chart slice.
- Tethering details are clamped to the selected transport totals so UI rounding or OEM UID attribution cannot visually claim more than the corresponding transport total.
- For Today, the UI selects the strongest currently available source per transport. A fresh direct device summary wins. A weaker live UID fallback does not displace a previously saved whole-device summary. If only UID fallback exists, it can refresh an earlier UID fallback.

## Database and backup

Room schema version is now 13. Migration 12 -> 13 adds independent Wi-Fi/mobile provenance fields and copies the prior shared OS provenance into both fields where known. Backup import reads the new fields and falls back to the prior shared provenance for older backups. Intelligent backup merge preserves source metadata alongside retained daily totals.

## Validation and limitations

Regression tests cover whole-device summary priority over larger UID sums, preservation of device-window daily totals across daily rebuilds, and independent per-transport provenance during rebuild. The app's on-device results still need verification on the target Xiaomi/HyperOS device because OEM `NetworkStatsManager` behavior, accounting windows, VPN handling, and Xiaomi Security Center's definitions can differ. The screenshot discrepancy alone cannot prove that every extra byte came from the old fallback path.

The Android Gradle build and JUnit suite could not be run in this environment because the Gradle distribution host was unreachable and no Android SDK was installed. Do not treat this source ZIP as a verified APK.
