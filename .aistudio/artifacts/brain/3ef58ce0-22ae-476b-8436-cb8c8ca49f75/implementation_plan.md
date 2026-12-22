# Incremental Battery Calculation Migration Proposal

Migrate Supreme ON's live battery session processing from repeated full-session scans to an exact, crash-safe incremental calculation engine backed by a dedicated Room v8 checkpoint table, while keeping full-session recalculation as the authoritative verifier for finalize, restore, and recovery.

---

### User Review & Critical Decisions

> [!IMPORTANT]
> All four core architectural choices below were confirmed during clarification. Review the complete proposal and explicitly approve before any code or database schema changes are made.

- **Confirmed Decision 1 — Checkpoint Persistence**: Use a dedicated **`battery_session_checkpoints`** table via a backward-compatible **Room v7 → v8** migration (keeping `battery_sessions` schema untouched).
- **Confirmed Decision 2 — Charging Plateau Exactness**: Use exact streaming mode with **targeted re-evaluation** whenever a higher charging `peakPowerW` raises `idleThresholdW` or a candidate plateau run flips state.
- **Confirmed Decision 3 — Retained Full-Scan Verification**: Run incremental computation on every live sample tick, and retain full-session `computeSessionPowerBreakdown()` verification on **session finalize, restore/merge, and anomaly/corruption recovery**.
- **Confirmed Decision 4 — Memory Management**: Replace the unbounded `activeSessionSamples` list with a **bounded tail window** in memory for both charging and discharging sessions.

---

### 1. Overview, Audit Findings & Current Bottlenecks

#### How the Pipeline Works Today
Every battery sample tick inside the monitoring service appends a `RawBatterySampleEntity` to SQLite (`raw_battery_samples`) and to an unbounded in-memory `MutableList<RawBatterySampleEntity>` (`activeSessionSamples`), then calls `BatteryMathEngine.computeSessionPowerBreakdown(activeSessionSamples, isChargingDir)`.

#### Identified Bottlenecks (Verified in Code)
1. **Quadratic-plus CPU work**: Each live sample triggers `samples.sortedBy { it.timestamp }`, multiple `mapNotNull` passes, a `BooleanArray(N)`, plateau-detection scans, and four temporary `MutableList<Double>` allocations. For an **N**-sample session, cumulative work grows as **O(N² log N)**.
2. **Unbounded heap growth**: `activeSessionSamples` grows without bound for the entire session. A 10-hour discharging session at 2-second sampling retains **~18,000 entity objects** in memory, and startup recovery / same-type resume paths execute `SELECT * FROM raw_battery_samples WHERE sessionId = ?` to reload the entire list.
3. **GC & allocation churn**: Every tick allocates 5–7 temporary collections proportional to `N`, even though only the newest interval `[prev, cur]` changed.
4. **Full-session DB read on finalize**: Session finalization loads every sample row for the session to compute final breakdown and the 120-point `compressedProfileJson`. (Under our approved decision, this remains intact as the safety verifier.)

#### Existing Calculation Quirks Discovered (Reported — NOT Silently Changed)
To guarantee strict equivalence during optimization, these existing behaviors are documented separately and preserved verbatim unless you later ask to revise them:
- **`totalEnergyJ` asymmetry**: On **discharging** sessions, `totalEnergyJ` uses step-integrated energy (`addNullable(session.totalEnergyJ, stepEnergyJ)`), while `screenOnEnergyJ`/`screenOffEnergyJ` come from `powerBreakdown`. On **charging** sessions, `totalEnergyJ` prefers plateau-excluded `powerBreakdown.activeEnergyJ`.
- **Temperature vs. current plateau inclusion**: `avgTempC`, `minTempC`, `maxTempC`, `minVoltageV`, and `maxVoltageV` include **all** samples (including charging plateaus), whereas `peakCurrentMa`, `allPowers`, `onPowers`, and `offPowers` **exclude** plateau samples.
- **Screen-state interval attribution**: Energy and integrated mAh over `[prev, cur]` are attributed to **`cur.isScreenOn`** (not `prev.isScreenOn`).
- **Fallback average mismatch**: When `activeCoveredMs == 0`, `overallAvgW` falls back to the unweighted sample mean (`allPowers.average()`).
- **Live vs. finalize fallback**: Live ticks fall back `avgPowerW` to instantaneous `r.powerWatts`, while finalization falls back to `session.avgPowerW`.

---

### 2. Affected Calculations & Unchanged Systems

| Scope | Component / Metric | Impact |
| :--- | :--- | :--- |
| **Directly Updated** | Live tick power/energy/current/temp/voltage breakdown | Moves from O(N log N) full scan to O(1) incremental reducer with exact plateau tracking |
| **Directly Updated** | Active session startup restore & same-type resume | Restores running state from `battery_session_checkpoints` instead of reloading all raw rows |
| **Directly Updated** | Service in-memory buffer | Replaced with bounded tail window + compact plateau-run summary |
| **Directly Updated** | Restore, merge, and date-range delete handlers | Invalidates/deletes stale checkpoints atomically when underlying history changes |
| **Kept Verified (Full Scan)** | Session finalization & `compressedProfileJson` generation | Retains full-scan verification; logs drift diagnostics if incremental ≠ full scan |
| **Kept Verified (Full Scan)** | Backup split/repair helpers | Continues using full `computeSessionPowerBreakdown()` on raw slices |
| **Indirectly Protected (No Formula Change)** | `BatterySessionEntity`, `LiveBatterySnapshot`, Home/Battery/Detail screens, `SupremeViewModel`, Overlays | Receive identical schema, units, fallback rules, and atomic updates |
| **Completely Unchanged** | Hourly/daily usage & energy aggregates, True Battery Use (`true_battery_*`), `InsightsEngine`, `ResourceRankingEngine`, `TwentyFourHourAnalyticsEngine`, `ScreenTimeRecoveryEngine`, `EstimationEngine`, `BatteryHealthRecordEntity` capacity rules | None — they read `Hourly*`/`Daily*` aggregates or finalized `BatterySessionEntity` rows, never `activeSessionSamples` |

> [!NOTE]
> `BatterySessionDetailScreen` charts continue reading `compressedProfileJson` (max 120 points) and paged `raw_battery_samples` (`LIMIT/OFFSET`). No UI layout, chart format, or derived analytics formula requires modification.

---

### 3. Recommended Incremental Architecture

```text
┌─────────────────────────────────────────────────────────────────────────┐
│                       Incoming Battery Sample                           │
│  (timestamp, pct, chargeUah, currentUa, voltageMv, powerW, temp, scr)   │
└────────────────────────────────────┬────────────────────────────────────┘
                                     │
                                     ▼
┌─────────────────────────────────────────────────────────────────────────┐
│              IncrementalBatteryReducer (Pure Kotlin, O(1))              │
│                                                                         │
│  1. Monotonic / Duplicate / Gap Guard:                                  │
│     • Duplicate (same id or ts == lastTs)     → ignore safely           │
│     • Out-of-order (ts < lastTs)              → flag DIRTY_REBUILD      │
│     • Charging/discharging transition         → finalize/segment reset  │
│     • Gap > MAX_VALID_INTEGRATION_GAP_MS      → advance prev, no energy │
│     • BatteryStats / chargeCounter reset      → keep existing guards    │
│                                                                         │
│  2. Core Streaming Accumulators (Exact):                                │
│     • activeEnergyJ, activeCoveredMs                                    │
│     • screenOn/Off EnergyJ & CoveredMs (attributed to cur.isScreenOn)   │
│     • currentMahIntegrated, currentCoveredMs (+ screenOn/Off splits)    │
│     • min/max power (overall, on, off) + unweighted sums/counts         │
│     • temp sum/count/min/max, voltage min/max, peakCurrentMa            │
│                                                                         │
│  3. Charging Plateau State Machine (Exact Mode):                        │
│     • Discharging: zero plateau logic (always pure O(1))                │
│     • Charging: tracks peakPowerW, idleThresholdW, pending low-power    │
│       run summary (startIdx/ts/pct/uah, duration, accumulated deltas).  │
│     • When peakPowerW increases and raises idleThresholdW past a        │
│       previously classified threshold band → targeted DB re-evaluation  │
│       (rare: typically 0–2 times during initial fast-charge ramp).      │
└────────────────────────────────────┬────────────────────────────────────┘
                                     │
                         Single Room @Transaction
              ┌──────────────────────┴──────────────────────┐
              ▼                                             ▼
┌──────────────────────────────┐            ┌─────────────────────────────┐
│  battery_sessions (updated)  │            │ battery_session_checkpoints │
│  + raw_battery_samples (ins) │            │  (1 row per open session)   │
└─────────────┬────────────────┘            └─────────────────────────────┘
              │
              ▼
┌─────────────────────────────────────────────────────────────────────────┐
│         LiveBatterySnapshot  →  ViewModel  →  Cards / Detail / Overlay  │
└─────────────────────────────────────────────────────────────────────────┘

         [On Finalize / Restore / Out-of-Order / Checkpoint Mismatch]
              │
              ▼
┌─────────────────────────────────────────────────────────────────────────┐
│   Full-Scan Verifier: computeSessionPowerBreakdown(raw_battery_samples) │
│   • Guarantees bit-equivalent finalized values & 120-pt chart profile   │
│   • Compares incremental vs full scan (logs drift event if > epsilon)   │
│   • Deletes/clears checkpoint row once session is finalized             │
└─────────────────────────────────────────────────────────────────────────┘
```

#### Why Every Non-Trivial Dependency Remains Exact
1. **Peak-dependent charging threshold**: For charging sessions, `idleThresholdW = clamp(max(0.9, peakPowerW * 0.16), 0.9, 2.5)`. We track `maxEvaluatedPeakW` (the peak wattage used for the current classification). Most chargers hit peak wattage early, so subsequent samples run in O(1). If a later sample raises `peakPowerW` such that `idleThresholdW` rises strictly above the threshold used before (`newThreshold > oldThreshold + 1e-6`) **and** the session has any sample with `levelPct >= 75` and `powerW <= newThreshold` (tracked by a single boolean `hasHighPctCandidateSample`), we trigger one targeted full-session re-evaluation from SQLite and refresh the checkpoint. If no sample is at `>= 75%` yet, even a peak jump needs **zero** re-evaluation!
2. **Active vs. pending charging plateau runs**: While charging at `>= 75%` and low power, the tail run is held in a compact **pending run** accumulator (start timestamp, base `%`, start `uAh`, running energy/current/time/min/max deltas). Until the run either ends or crosses the 180s mid-session pause threshold, we expose exact live values by applying the current end-of-session rule (`isFinalZeroDrop` / `isEndSafetyPlateau`) without mutating committed pre-run totals. If the charger later resumes normal power:
   - If the run qualified as a mid-session pause (`>= 180s`, `gainedMah < 15`), commit it as excluded plateau.
   - Otherwise, fold its compact deltas back into the active totals in O(1) — zero rescan!
3. **Bounded memory tail window**: Keep only the most recent **N = 16** raw samples (or the minimal tail needed for gap/resume inspection and diagnostic context) in a fixed ring buffer for both charging and discharging sessions. Historical samples stay strictly in `raw_battery_samples` on disk.
4. **Sequential trapezoidal integration**: Every interval uses `prevSample` stored directly in the checkpoint row (timestamp, `levelPct`, `chargeCounterUah`, `currentMicroAmps`, `voltageMv`, `powerWatts`, `isScreenOn`, `isPlateau`). `dt <= 0` skips duplicates; `dt > MAX_VALID_INTEGRATION_GAP_MS` updates `prevSample` without adding energy/current; `ts < prevSample.timestamp` marks `dirty = true` and rebuilds from DB.
5. **Same-type session resume**: When a session resumes across a short interruption (`<= 120s`), the checkpoint's `prevSample` boundary is reset (never bridging opposite-direction energy) while all committed running totals continue seamlessly in O(1).

---

### 4. Key Product Decisions & Trade-Offs

| Decision | Category | Rationale & Trade-Off |
| :--- | :--- | :--- |
| Dedicated `battery_session_checkpoints` table (v7 → v8) | **Necessary** | Keeps `battery_sessions` compact and avoids altering queries/exports/backups; cleanly droppable or rebuildable since it is strictly derived state |
| Atomic `@Transaction` for sample + session + checkpoint writes | **Necessary** | Guarantees zero partial updates or torn checkpoint/session pairs on crash or kill |
| Keep full-scan verification on finalize & restore | **Necessary** | Provides permanent ground-truth safety net and automated drift detection |
| Targeted re-eval on charging `peakPowerW` increase when `>= 75%` | **Necessary** | Preserves mathematical equivalence to full scan without paying O(N) on every tick |
| Pure O(1) streaming on discharging sessions | **Necessary** | Discharging never uses plateau logic, eliminating >90% of real-world CPU work immediately |
| Bounded tail buffer (16 samples) in service | **Necessary** | Caps heap usage at constant ~4 KB regardless of session length (even multi-day sessions) |
| Exclude checkpoints from backup archives & rebuild on restore | **Recommended** | Checkpoints are purely derived from `raw_battery_samples`; excluding them keeps backup format 100% backward-compatible and prevents stale restored state |
| Diagnostic drift logging (`MonitoringEventEntity`, category `BATTERY_INCR_DRIFT`) | **Optional (Low Cost)** | Surfaces any unexpected mismatch > `1e-4` during finalize verification without affecting user data |
| Removing full-scan from finalize entirely | **Risky — NOT Recommended** | Would save only 1 scan per session (negligible) while losing our primary equivalence safeguard |

---

### 5. Database & Checkpoint Design (Room v7 → v8)

> [!WARNING]
> This introduces a **Room schema version bump (`version = 7` → `version = 8`)** with a strictly additive `CREATE TABLE IF NOT EXISTS` migration (`MIGRATION_7_8`). No existing table, column, index, or row is altered or deleted.

#### Proposed Table: `battery_session_checkpoints`
- **Primary Key**: `sessionId` (`INTEGER`, foreign-key-style link to `battery_sessions.id`; cascading cleanup on finalize/delete, NOT enforcing strict FK constraint so restores/deletes can never fail unexpectedly).
- **Schema & Versioning Fields**: `checkpointVersion` (Int = 1), `dirty` (Boolean), `isCharging` (Boolean).
- **Source Watermarks**: `lastSampleId` (Long), `lastSampleTimestamp` (Long), `sampleCount` (Int), `minSampleTimestamp` (Long), `firstChargeUah` (Long?).
- **Previous Sample Snapshot** (for exact trapezoidal integration): `prevLevelPct`, `prevChargeUah`, `prevCurrentUa`, `prevVoltageMv`, `prevPowerW`, `prevIsScreenOn`, `prevIsPlateau`.
- **Committed Active Accumulators** (Double / Long / Int):
  - Energy & coverage: `activeEnergyJ`, `activeCoveredMs`, `screenOnEnergyJ`, `screenOnCoveredMs`, `screenOffEnergyJ`, `screenOffCoveredMs`.
  - Current & mAh: `currentMahIntegrated`, `currentCoveredMs`, `screenOnCurrentMah`, `screenOnCurrentMs`, `screenOffCurrentMah`, `screenOffCurrentMs`.
  - Min/Max & fallback sums: `overallMinW`, `overallMaxW`, `overallPowerSum`, `overallPowerCount`, `onMinW`, `onMaxW`, `onPowerSum`, `onPowerCount`, `offMinW`, `offMaxW`, `offPowerSum`, `offPowerCount`.
  - Non-plateau peak current: `peakCurrentMa`.
  - All-sample stats (matching existing code): `tempSumC`, `tempCount`, `minTempC`, `maxTempC`, `minVoltageV`, `maxVoltageV`.
- **Charging Plateau State**: `peakPowerW`, `evaluatedThresholdW`, `hasHighPctCandidateSample`, `plateauExcludedMs`, `plateauUncertain`, plus compact pending-run fields (`pendingRunActive`, `pendingRunStartTs`, `pendingRunBasePct`, `pendingRunStartUah`, `pendingRunCount`, and pending deltas mirroring the active accumulators so closing/folding is O(1)).
- **Integrity Field**: `updatedAtMs` (Long).

#### Transaction & Safety Guarantees
- Every live sample tick executes inside a single `db.withTransaction { ... }`:
  1. Insert `RawBatterySampleEntity` into `raw_battery_samples`.
  2. Update `BatterySessionEntity` in `battery_sessions`.
  3. Upsert `BatterySessionCheckpointEntity` in `battery_session_checkpoints`.
- If the transaction fails or the process dies mid-write, **none** of the three updates commit, keeping DB state 100% consistent.
- **Checkpoint validity check on startup/resume**: Compare `checkpoint.sampleCount`, `checkpoint.lastSampleTimestamp`, and `checkpoint.lastSampleId` against `raw_battery_samples` aggregate queries (`COUNT(*)`, `MAX(timestamp)`, `MAX(id)`). On **any** mismatch, `dirty == true`, or unknown `checkpointVersion`, automatically rebuild the checkpoint from `raw_battery_samples` via the full-scan reducer before resuming.
- **Derived state rule**: `battery_session_checkpoints` is never the sole source of truth. `raw_battery_samples` and `battery_sessions` remain authoritative.

---

### 6. Historical Reconciliation, Backup & Recovery Strategy

- **Session Finalization**: Runs full-scan `computeSessionPowerBreakdown()` on `raw_battery_samples` for the session, compares key totals (`activeEnergyJ`, `screenOnEnergyJ`, `screenOffEnergyJ`, `activeCurrentMa`, `plateauExcludedMs`, `overallAvgW`) against the incremental checkpoint, logs a `BATTERY_INCR_DRIFT` monitoring event if delta exceeds tolerance, writes the finalized `BatterySessionEntity` + `compressedProfileJson`, and deletes the session's checkpoint row inside the same transaction.
- **Backup & Export**: `battery_session_checkpoints` is intentionally **omitted** from backups so existing backup archives remain 100% compatible in both directions.
- **Restore & Merge**: Immediately after merging or replacing `battery_sessions` / `raw_battery_samples`, delete all rows in `battery_session_checkpoints` (or invalidate affected `sessionId`s). Any open session automatically rebuilds a fresh verified checkpoint on next start/tick.
- **Date-Range Delete / Cleanup**: Whenever raw battery samples are deleted for a date range or session, delete matching checkpoint rows in the same transaction.
- **Expired 24h Raw Cleanup**: Already strictly requires `isFinalized = 1 AND endTime < cutoff AND compressedProfileJson != ''`, so open sessions with active checkpoints are never pruned.

---

### 7. UI Compatibility & Protection Strategy

- **Zero UI code changes required**: `LiveBatterySnapshot` and `BatterySessionEntity` keep identical field names, semantics, nullability, and units.
- **No transient glitches**: Because `activeSession` and `LiveBatterySnapshot` are updated strictly **after** the reducer commits a valid step (or finishes a targeted charging re-evaluation), UI cards, progress bars, session detail views, and overlays never observe half-updated totals or flickers.
- **Recovery smoothness**: If an out-of-order sample or checkpoint mismatch triggers a rebuild, the rebuild completes synchronously on the background IO dispatcher inside the monitoring mutex before publishing the next `LiveBatterySnapshot`.

---

### 8. Migration, Rollback & Feature Flag Plan

1. **Additive Migration (`MIGRATION_7_8`)**: Single `CREATE TABLE IF NOT EXISTS battery_session_checkpoints (...)`. Existing rows are untouched; migration runs in `< 5 ms`.
2. **Dual-Check Safety Rollout**: During Phase 3 implementation, keep the full-scan verifier active on finalize and run automated equivalence tests across all scenarios below.
3. **Instant Rollback Path**: If any unexpected issue ever arises in production, the checkpoint table can be cleared/ignored (`DROP` not even required) and the service can fall back directly to `computeSessionPowerBreakdown(getSamplesForSession(id))` with **zero data loss**, because `raw_battery_samples` and `battery_sessions` remain unchanged.

---

### 9. Testing & Equivalence Criteria

Before declaring Phase 3 complete, implement a dedicated Robolectric + pure JVM test suite covering:
1. **Bit-level equivalence** (`|Δ| <= 1e-6` for energy/power/mAh, exact match for ms/counts/flags) against legacy `computeSessionPowerBreakdown()` across:
   - Short sessions (1, 2, 5 samples) and long sessions (5,000+ samples).
   - Discharging sessions with screen-on/off toggling and voltage-fallback current steps.
   - Charging sessions: 100% trickle plateau, 80%/85%/90% safety-limit plateau, mid-session 180s pause, final zero-power drop, and **late charging peak ramp** forcing threshold re-evaluation.
2. **Edge cases**: duplicate timestamps, missing/null fields (`powerWatts`, `currentMicroAmps`, `voltageMv`, `tempTenthsC`, `chargeCounterUah`), gaps exceeding `MAX_VALID_INTEGRATION_GAP_MS`, out-of-order timestamps triggering rebuild, and charging/discharging direction transitions.
3. **Crash/recovery integrity**: Room `MIGRATION_7_8` test, process death mid-session resuming from checkpoint, corrupted/stale checkpoint detection triggering automatic rebuild, and transactional rollback integrity.
4. **Restore/merge & cleanup**: restoring a legacy v7 backup without checkpoints, merging overlapping sessions, deleting a date range invalidating affected checkpoints, and verifying expired cleanup skips open sessions.
5. **UI/ViewModel regression**: verify `LiveBatterySnapshot`, session detail display merge, and `compressedProfileJson` chart points stay identical.
6. **Performance benchmark test**: compare elapsed wall time and allocation behavior for 1,000 and 10,000-sample discharging and charging sessions (full scan per tick vs. incremental reducer).

---

### 10. Expected Performance Improvements & Risks

| Metric (10-hour session, ~18,000 samples @ 2s) | Current Full Scan | Proposed Incremental |
| :--- | :--- | :--- |
| **Work per live tick** | O(N log N) — sort + 5 passes | **O(1)** (rare targeted re-eval only on late charging peak at ≥ 75%) |
| **Cumulative CPU over session** | O(N² log N) (~160M+ ops) | **O(N)** (~18K ops — **>1,000× reduction**) |
| **Heap retained in service** | O(N) (~18,000 entities) | **O(1)** (16-sample ring buffer + 1 checkpoint) |
| **Per-tick allocations** | 5–7 temporary lists + `BooleanArray(N)` | 1 immutable checkpoint snapshot copy |
| **Startup / resume DB read** | `SELECT *` all session rows | `SELECT * WHERE sessionId = ?` (1 row) + 1 aggregate watermark query |
| **Finalize cost** | 1 full scan + 120-pt compress | Unchanged (1 full verification scan + 120-pt compress) |

#### Residual Risks & Mitigations
- **Subtle floating-point drift over long runs**: Summing thousands of small steps can differ from full-scan summation by ~`1e-12` to `1e-9` — mitigated by tolerance comparison and full-scan verification at finalize.
- **Unusual charger ramp behavior near 75%+**: Could trigger 1–3 targeted re-evaluations per charging session — still orders of magnitude faster than scanning on every tick, and guaranteed 100% exact.
- **Room v7 → v8 migration failure risk**: Minimized by strictly additive `CREATE TABLE IF NOT EXISTS` with no table rebuilds or foreign-key enforcement.
