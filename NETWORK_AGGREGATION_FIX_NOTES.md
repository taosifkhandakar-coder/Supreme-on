# Network aggregation correction

## Scope

This patch changes only the main OS-backed network history/aggregation path and its recovery/estimation consumers. It does not modify the optional Live Network Monitor implementation (`AdvancedNetworkMonitor.kt`). It does not change battery attribution formulas, screen/app activity collection, database schema, backup format, or user settings.

## Problems corrected

1. **Device total could be inflated by UID sums.** The previous reader summed UID buckets and then used `maxOf(uidSum, querySummaryForDevice)`. Android documents `querySummaryForDevice()` as the single device-wide total bucket. A larger UID sum must not override that total. The device-wide result now wins whenever that query succeeds; UID values remain separate for application attribution.
2. **Tethering fallback could inflate device totals.** The separately queried `UID_TETHERING` fallback is now preserved as its own UID attribution entry. It does not increase a successful device-wide total and is not clipped to an artificial residual.
3. **A failed bulk UID iterator could leave partial records before fallback.** Bulk UID results are staged and committed only after the iterator completes. If it fails part-way, staged rows are discarded before per-hour fallback reads.
4. **Fallback hour queries could include bytes outside the requested interval.** Per-hour fallback and device-wide queries now use the intersection of the requested interval and each clock hour, including partial first/current hours.
5. **One incomplete transport could block a complete app transport update.** App UID rows now update Wi-Fi and Mobile fields independently only when that transport's UID snapshot completed. Fields from an incomplete transport are preserved.
6. **A partial device-hour snapshot could be committed as complete history.** The main hourly sync requires authoritative Wi-Fi and Mobile device totals for every target hour; otherwise the existing cumulative path is used.

## Attribution preservation

The patch does not force the sum of app/UID attribution to equal the device-wide total. The UID ledger remains the OS-reported attribution view, including the special tethering UID. Device totals and UID attribution are separate accounting views and can legitimately disagree on some OEMs; app rows are not proportionally trimmed to make totals match.

## Existing data

The hourly sync replaces incorrect values only in unsealed hours, consistent with the project's existing sealing policy. Sealed historical rows are intentionally left untouched. No existing app-attribution rows are deleted, and no database migration or destructive reset is included.

## Validation status

- Added/updated unit tests for device-total precedence, zero-byte authoritative totals, partial UID-read staging, and hourly snapshot completeness.
- Kotlin parser check found no syntax/parser diagnostics in the three changed production files.
- `./gradlew :app:testDebugUnitTest --no-daemon` could not run because this environment could not resolve `services.gradle.org` to download the project's Gradle 9.3.1 distribution. This is an environment/network blocker, not a successful build or test run.
- The patch has not been built or exercised on the physical Redmi device in this environment.
