# Beta testing

For a phone update, use the signed `Vibe-Check-beta.apk` from a published
[beta release](https://github.com/PeterMathie/vibe-check/releases). Beta
`0.5.0-beta.1` uses the same package and signing key as Beta 3 with a higher
version code. Back up JSON and separately preserve photos/videos before an
in-place update; do not uninstall or clear app storage.

For development review, use the debug APK from the branch or Android Actions
run being reviewed and record its source revision and build identity.
`app-debug.apk` is a disposable review build, not the signed phone update;
do not replace an installed signed beta with it.

Release versioning, migration gates and unsigned build checks are documented in
[RELEASE.md](RELEASE.md).

Debug installs include sample programmes, stretches, habits and history. Production installs contain only the exercise catalogue and supporting definitions. Settings → Remove demo data removes sample personal records. JSON backup should be used before replacing existing records during an import.

## Main workflows to try

1. Programmes: confirm strength and stretching programmes share one list, and expanding two cards keeps both open. Scroll to the final **New programme** button, name a programme, then use its inline **Add exercise** immediately without reopening the editor; exercise and stretch choices must both save. Change targets/rest, reorder, duplicate and archive. Confirm **New programme** also appears in an empty list and scrolls with the content rather than floating. Existing multi-day programmes retain their day choice. Start a day whenever you choose; there is no schedule.

   With a demo workout active, confirm the floating Play/Resume action reopens it without duplication and disappears when no draft remains. Play another programme from the list and another day from a multi-day editor: each shows exactly one dialog with **Save**, **Discard**, and **Cancel** in one horizontal row, with Resume hidden behind the modal. Cancel stays in Programmes without writes. On disposable demo workouts only, **Save** must finish the old workout into History with unchanged snapshots/measurements before opening the selected workout; **Discard** must open the selected workout without adding History. An empty workout or invalid pending number must reject Save, retain the draft/input and display an error. A stale confirmation or failed selected-day start must neither lose the current workout nor navigate as success. Preserve any pre-existing review draft; do destructive switch checks in an isolated in-memory fixture if that draft is not disposable.
2. Workout: use the separate resistance and measurement fields, optional RPE and per-set variant selector. Select band dots directly; configure logging metrics and custom bands in the exercise DB. Skill hold offers another timing input after a valid number, up to eight, with an independent Total duration; hold a populated timing input to reveal its delete icon. Tick to lock a valid set and tap the highlighted tick to edit again. Collapse/reopen an exercise before ticking an untouched saved set: its original values and snapshots must not be rewritten. Exercise notes are under the labelled **Notes** footer action; editing notes must not restore deleted set slots or undo added slots.
3. Recovery: close and reopen the app after saving a set. The active workout should remain. Only Finish workout adds it to the maps, progress and activity calendar.

   On disposable/in-memory fixtures only, unlock a saved hold and erase it with the keyboard (not the timing-delete button). Its old timing must not reach History through Finish or Programmes Save/start. With no other positive working set, completion is rejected; with another valid set, History must omit the erased timing. Partial attempts, independent Total/RPE/bands and invalid editing buffers remain intact. Rename/change the width of a custom band after recording it, then edit only the historical set's RPE: unchanged selected bands retain their original name/width snapshots, while newly selected bands use current metadata.
4. Workout order: use the six-dot exercise handles to reorder the active workout, then reopen it. Workout-local order and measurements must persist without changing the programme. Existing historical substitutions remain attached to their performed exercise; the logger has no substitution action.
5. Maps: tap a region, inspect its last session and set-equivalents, switch anatomy in Settings, and open an old day from the heatmap. Back returns to the app. Strength and stretching have separate histories.
6. Progress: choose an exercise and variation, tap a graph point for its performance/RPE/notes, and compare the RPE graph below. Missing RPE leaves a gap rather than shifting sessions. Three valid sessions establish the index baseline.
7. Habits: create a tracker, add fields and units, optionally set targets, and edit one daily total. The homepage counts each completed habit once and each finished training session separately.
8. History: search names or notes, correct sets and the workout date. Changes recompute the graphs and historical maps.
9. Body: add/edit measurements, import/remove photos and export photos separately.
10. Settings: try units, plate calculations, colours, haptics and reduced motion. Export JSON, change a record, and restore the backup. Export CSV to inspect raw sets, variations and bands.

## Timers and platform checks

Explicit completion starts positive configured rest only in an active draft; autosave, unlocking and finished-history edits do not restart it. One floating top-right countdown provides cancellation. The count-up stopwatch and manual start-rest action are no longer in the logger. Android notification and precise-alarm permissions control background alerts. Test an alert with the screen locked on your phone: emulator coverage does not establish behaviour under every manufacturer's battery restrictions.

## Interpretation

The body map shows **freshness derived from training recency**, not measured fatigue or recovery. Band widths are a relative assistance proxy within one exercise variation, not calibrated force. Overall skill indices include ordered variation levels and should be read alongside the actual performance.

Cloud sync and detailed habit metric charts remain intentionally deferred. Backups contain structured records and profile preferences; photographs export as a separate ZIP.

When reporting a bug, include the screen, steps, expected result, actual result, device/Android version and whether the records were demo or personal. Avoid posting personal backups or photos in public issues.
