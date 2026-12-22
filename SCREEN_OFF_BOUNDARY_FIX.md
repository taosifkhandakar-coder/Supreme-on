# Screen-OFF boundary attribution fix

## Required attribution rule

For each valid screen-OFF span, Supreme ON uses the final persisted battery sample immediately before screen-off and the first battery reading after screen-on:

`OFF mAh = (charge counter before OFF - charge counter after ON) / 1000`

The complete delta belongs to screen-OFF. It is not prorated by elapsed time. A valid zero delta is still a captured boundary measurement.

## Preventing duplicate mAh

- The screen-OFF handler reuses the exact hardware reading returned by the final persisted screen-ON sample. It does not take a second, potentially different boundary reading.
- At wake, the exact boundary delta is reserved on the active discharging session.
- Every raw OFF sample interval inside that same measured span is marked `excludeMahFromAttribution`. The wake sample is marked too. Both the incremental reducer and full-session reconstruction skip mAh for those intervals.
- Sample power/energy integration is retained. The mAh exclusion is deliberately separate from energy integration.
- The incremental checkpoint is rebuilt after these interval markers are persisted, so its accumulated values match a full scan of the same raw samples.
- If a boundary cannot be measured, or charging interrupted that span, the code does not mark its samples as boundary-owned; normal sample-derived fallback remains available.
- `screenOffBoundaryDurationMs` records how much OFF duration the reserved boundary deltas cover. That prevents the two-bucket fallback from allocating already measured OFF time a second time, while leaving uncovered OFF time eligible for a reasonable fallback estimate.
- Live updates and finalization use the same `resolveScreenOnOffMah` allocator. For every known non-negative session total, the returned values satisfy `ON mAh + OFF mAh = total mAh` (within floating-point precision).

## Persistence and backup compatibility

Room schema version 16 adds the per-sample exclusion marker and boundary-covered duration. Migration 15→16 supplies defaults for existing records and backfills the best recoverable covered duration for schema-15 sessions that already had a captured boundary. Backup restore reads these fields when present and uses the legacy session OFF duration as a compatibility fallback for older backups. Compressed session profiles now preserve interval exclusion markers while remaining backward-compatible with legacy seven-column profiles.

## Regression coverage

`ScreenOffBoundaryAttributionTest` covers exact boundary reservation, valid zero-delta boundaries, uncovered OFF-time fallback, two-bucket closure, incremental/full-scan equivalence, exclusion of multiple OFF sample intervals from mAh, continued energy integration, and compressed-profile marker preservation.


A captured zero is still a valid boundary result: it is preserved as `0 mAh` for the covered OFF span and is not treated as a missing reading. If either boundary charge reading is unavailable, the interval crossed a charging interruption, or the counter is inconsistent, the exact boundary reservation is not made and the existing sample/stored/time fallback is used for that uncovered OFF period.
