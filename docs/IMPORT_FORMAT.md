# Structured import — format version 1

This format currently targets database schema 20. Historical notes must be converted into these structured records before import; the app does not parse prose. [historical-workout.json](examples/historical-workout.json) is an executable, fictional example tested by Android CI. It imports a custom exercise, structured variation, finished session, 10-second hold, exercise notes and a Yellow + Black + Purple band stack. Durable unfinished workout-entry drafts are included in backups. App-private exercise reference videos are deliberately separate from JSON backup data.

## Envelope and merge rules

The root object contains `format: "vibe-trainer"`, numeric `version: 1`, and a `tables` object. The legacy format identifier is intentionally unchanged so Vibe Check can import Vibe Trainer backups after the Android identity change. Optional `preferences` contains the supported profile/palette settings. Unknown root fields, table names or preference keys are rejected.

Palette preferences use the stable IDs `ocean`, `sunset`, `forest` and `mono`. Older built-in IDs, unknown IDs and the former `custom` value are normalized to `ocean`; legacy custom colour integers are accepted during import but intentionally discarded. The optional `themeMode` preference accepts `system`, `dark` or `light`; missing and unknown values resolve safely to `system`, while explicit dark/light choices remain unchanged. New exports include only the stable preset and theme-mode IDs.

Each supplied table is an array of row objects. A table can be omitted to leave it untouched. Every included row must supply exactly its database columns, including explicit `null` for optional values. Export a backup from the app for the complete schema and field names; definitions also live in `data/local/Entities.kt`. Exported schema JSON is included in CI's validation artifact.

Rows merge by stable primary key: an existing row is updated; a new row is inserted. Omitted rows are retained, including existing relationship rows. Import is not an exact replacement or deletion format. Duplicate primary keys within a supplied table are rejected. Reimporting an unchanged file is idempotent. Keep stable IDs when correcting a prior import; use new IDs for new records.

All database writes occur in one transaction. Invalid types, values, references or catalogue changes cause rollback of the whole import. Preference validation occurs before database writes; the Settings screen applies valid preferences after the database transaction succeeds. File size is limited to 50 million characters.

## Primitive values

Schema 18 adds `body_measurements.isWeightCleared` (Boolean/0/1, default false).
Older version-1 body rows missing this column import as active. Clearing a Body
calendar date marks every bodyweight row on that local date cleared, retaining
IDs, values, units, timestamps and legacy notes; photos and standalone note files
are untouched. Cleared weights are excluded from the Body calendar/trend and new
nearest-weight lookup, not from backups. Only Bodyweight rows may carry a true
flag. Backups preserve the flag and require an updated app; older apps reject the
extra column. Importing an older, explicitly included row can restore its active
state under the existing merge-by-ID rules; omission still is not deletion.

Body's Settings kg/lb preference converts presentation and input, not backup data.
Switching it never rewrites measurements. Actual edits preserve an existing row's
storage unit; new Body rows store kg after converting pounds input when needed.

- Text must be a JSON string; numeric strings are not silently converted.
- Integer columns require whole numbers within their storage range. Counts, positions and other Int-backed fields cannot exceed 2,147,483,647.
- Boolean fields accept JSON `true`/`false` or integer `1`/`0`; backups export SQLite's integer form.
- Decimal values must be finite numbers. NaN, infinity and numeric overflow are rejected.
- Weights, rep counts, holds, rest durations, positions and timestamps cannot be negative. RPE is optional and must be between 0 and 10. Recorded bodyweight must be positive.
- Timestamps are Unix milliseconds, e.g. `1789461600000` = 15 September 2026, 08:40 UTC. Tracker `epochDay` is a local calendar date represented as days from 1 January 1970. Hold durations are milliseconds; programme hold/rest targets are seconds.
- Custom measurements/ROM may use signed values where appropriate. Their units must be preserved; no unit conversion occurs during import.

## Enumerations

| Field | Allowed values |
|---|---|
| mode | STRENGTH, STRETCHING |
| tag | STRENGTH, STRETCHING, BOTH |
| trackingType | WEIGHT_REPS, BODYWEIGHT_REPS, ASSISTED_REPS, HOLD, SKILL_HOLD, REPS, ROM_MEASUREMENT |
| role | PRIMARY, SECONDARY |
| workout status | DRAFT, FINISHED, DISCARDED |
| setType | WORKING, WARM_UP |
| result | COMPLETED, FAILED |
| tracker valueType | BOOLEAN, NUMBER, COUNT, DURATION, RATING, TEXT, CHOICE, DATETIME |
| targetComparison | AT_LEAST, AT_MOST, EXACTLY, RANGE, or null |
| tracker heatmapMode | RELATIVE, GOAL |

Legacy workout snapshots may have an empty `trackingType`; new imports should supply the actual type. Completed zero attempts are permitted and excluded by progression calculations. Failed/partial attempts use `FAILED` and zero/null outcomes, never positive reps or holds.

## Definitions and relationships

The app must have seeded its catalogue before import. Seeded exercises, their aliases/muscle mappings, seeded variations, muscles and the four built-in bands are read-only: identical rows from a backup are accepted, but changed or new seeded definitions are rejected. Exercise/variation `inputConfig` is user-editable and can be restored without changing catalogue identities or historical snapshots. Custom bands may be imported with their own stable ID, name, colour and positive width; existing band/set snapshot columns are reused. Local override rows customise existing base/variant names and muscles without changing protected seed definitions or IDs; new custom exercises still use their own ID and mappings. Custom variations use `isSeeded: false`. `core:` and `free:` exercise ID prefixes are reserved. Cross-version catalogue reconciliation is not implemented; conflicting definitions require reconciliation before import.

`seed_metadata` is validated but ignored on import: it describes this installation's seeding state and must not control a different installation.

For historical workouts, retain `plannedExerciseId` for the intended movement and put the performed movement in `actualExerciseId`. A set's variation must belong to that performed exercise. Exercise and per-set variation name/type/input snapshots plus `workout_muscles` preserve history independently of future definition edits. Older version-1 documents that omit variation configuration or variation snapshots inherit them during import. Referenced muscles, exercises, sets, bands and other foreign-key targets must exist in the database or the same import.

Programme prescriptions (`targetSets`, rep/hold targets, `targetRpe` and `restSeconds`) belong to each `programme_exercises` assignment. Catalogue exercise and variation rows retain legacy prescription columns only so older version-1 backups round-trip without silently discarding data; current UI and workout creation ignore those legacy values. Schema 13 introduced assignment-owned prescriptions: it preserves every non-null assignment value, backfills only completely empty assignment prescriptions from legacy exercise rows, and snapshots structured assignment targets onto new workout exercises. Existing assignment rest is always preserved because older schemas cannot distinguish an intentional 120-second rest from a default.

Finished workouts require `finishedAt >= startedAt`. The merged database may contain at most one DRAFT. Supplying a second active draft is rejected; finish/discard the existing one or update its ID intentionally.

Deleting or adding a set slot in the logger persists the current slot count in that workout exercise's existing `targetSets` column, including zero. Surviving sets and entry drafts are renumbered without changing their IDs or measurements. Programme prescriptions and the original textual `targets` remain unchanged. The one-time Planche band correction changes configuration only in catalogue/variation defaults, assignments and DRAFT snapshots; finished snapshots and band selections are untouched. Neither behaviour changes the schema or version-1 envelope. Import remains a merge, not a way to propagate deletions.

Band link IDs are `band-yellow` (0.6 cm), `band-red` (1.2 cm), `band-black` (2.2 cm) and `band-purple` (3.1 cm). Each stacked band has a separate `workout_set_bands` row. No force conversion occurs during import.

At most eight band definitions (built-in and custom combined) may be configured. Imports whose merged catalogue exceeds eight are rejected transactionally; no band definition or selection is silently dropped.

Logger tick/done locks are device-local UI preferences keyed by stable set ID, not a new database status or backup preference. They survive app restart but are not transferred by JSON export/import; pre-existing local locks are not inferred from or rewritten by imported `result` values. New installations and sets without an explicit local tick start unlocked, including historical records. The composable logger's fixed logical columns and per-set variant headers do not rename bands or rewrite saved measurement orders. Inactive-variant raw-input/snapshot buffers survive restart in entry drafts and current backups without becoming logged measurements. Untouched recorded sets are not rewritten when ticked.

Habit values must match the field: a numerical field has only `numericValue`, a Boolean field only `booleanValue`, and text/choice/date-time fields only `textValue`. Other value columns are null. Counts are non-negative whole numbers; durations are non-negative. Numeric targets require both comparison and target value, or both null. There is one value per `(fieldId, epochDay)`.

Schema 17 adds nullable `trackers.heatmapFieldId` and `trackers.heatmapMode` (default `"RELATIVE"`). Version-1 backups missing either column receive those defaults before validation. A non-null legacy primary ID must reference an active field owned by that habit; invalid modes/references roll back the import. Legacy multiple fields and their values still round-trip without deletion, but Habits now uses only the first active field in configured order, regardless of an older primary selection. Extra fields cannot be added or recorded through the editor. Its next successful edit or recording marks legacy extras internally archived and updates an obsolete primary pointer, without deleting their values or rewriting earlier day-outcome snapshots. Existing threshold columns still round-trip but no longer control shading. Goal-mode calendars evaluate historical values against the current goal without rewriting saved values or Home's saved day-outcome snapshots. Measurement type/unit locking and non-negative input validation apply to new editor writes, not to restoration of compatible historical backups; finite legacy signed NUMBER/RATING values remain importable.

Photos are not part of this JSON format; export them separately. Legacy set `notes` remains a database field for compatibility; new notes should be stored at exercise or workout level.

## Additive More/Exercises data (schema 20)

The Room19-to-20 upgrade preserves existing columns/IDs and adds nullable
`workouts.programmeNameSnapshot`, separate `workout_sets.distanceValue`/
`distanceUnit`, raw Distance/unit and variant-cache fields in entry drafts, local
base/variant overrides, independent variant mappings and set-level muscle snapshots.
Existing programme-name and Distance fields are not guessed or backfilled.
Existing variants receive their current parent catalogue muscles as independent
defaults; this never remaps historical sets.

Older version-1 rows can omit these added fields/tables. On a same-ID merge,
omission preserves newer data rather than clearing it; new rows receive the
nullable/empty defaults. Explicit supplied values still undergo reference/type
validation and whole-import rollback. Override presence distinguishes intentionally
empty muscles from legacy fallback. New set snapshots own their muscles; old
records retain workout-level mappings. Reference videos stay local, base/variant
owned and outside JSON.

For supplied muscle-mapping tables, imported child rows or explicit parent
presence flags select which owners' mappings are replaced. This includes false/0
flags with no mappings; omitted flags and omitted child rows preserve the owner's
existing mappings, even when the supplied array is empty.

ROM and Distance never share fields. Legacy ROM(cm) remains unchanged, including
finite historical signed values. New Distance inputs use the existing finite,
nonnegative entry limits and cm defaults. Raw inactive buffers do not become
recorded values or qualify completion. Future-only programme-name snapshots
preserve the original day/workout name alongside them.

Variant-cache entries accept either JSON objects or encoded JSON strings. Both
restore the same set/variant identity and exact independent raw values and units.

The `vibe-trainer`/version-1 envelope is unchanged, but newer exports contain schema
20 columns/tables and Distance configuration. Older strict-schema app binaries
cannot import them. Import remains a merge, not deletion or a private-media backup.

## Set timing (schema 16)

Exercise and variation `inputConfig` may include optional `resistanceMetric=BODYWEIGHT|KILOGRAMS|BANDS` and `measurementMetric=REPETITIONS|HOLD|SKILL_HOLD|RANGE_OF_MOTION|DISTANCE` (one enum value, not the literal alternatives). Unknown or duplicate explicit metric keys are rejected transactionally. These keys select the composable logger's renderers; legacy backing flags and units remain supported. Ambiguous legacy combinations are retained and require explicit selection in the logger, not an import-time conversion. New ROM drafts use degrees; recorded `cm` values remain in centimetres. Distance is added by schema 20; the version-1 envelope remains unchanged.

The optional legacy `measurementOrder` entry, for example `measurementOrder=rpe,reps,weight`, still round-trips. Keys are `bodyweight`, `weight`, `reps`, `tut`, `totalTime`, `rpe`, `addedWeight`, `bands`, `rom` and `distance`. An omitted variation order inherits the exercise default for new sets; recorded configurations retain their own order. The current logger uses fixed logical columns instead of this display order. Duplicate entries, duplicate keys and unknown measurement keys are rejected transactionally.

`inputConfig` still supports legacy `manyTuts=true` or `manyTuts=false`. When omitted, new Handstand entries default to many and other exercises to one; saved variation configurations freeze the chosen setting. Settings now select hold or skill hold explicitly rather than exposing the former one/many switch.

`workout_sets.tutEntriesMillis` is a JSON-array string containing zero to eight non-negative integer millisecond durations, for example `"[1500,2000]"`. A non-empty array must sum to `holdMillis`; the scalar total keeps existing progress consumers compatible. `timeUnderTensionMillis` remains the separate total-time measurement and is not reinterpreted. Legacy version-1 rows may omit the new column: import supplies `"[]"` and retains both original scalar durations unchanged.

`workout_entry_drafts.tutEntries` is a JSON-array string of up to eight text inputs, retaining incomplete decimal entry. Older draft rows may omit it; import supplies `""`. Existing multi-attempt values are retained when a hold-type variant is selected and no additional slots are offered in hold mode. Skill hold exposes all attempts. The envelope format/version remain unchanged.
