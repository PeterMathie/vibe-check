# Vibe Check

**Vibe Check**

Native, local-first Android strength, flexibility and open-ended activity tracking.

## Download Vibe Check Beta APKs

Find the current signed APK in the
[published beta releases](https://github.com/PeterMathie/vibe-check/releases).

Previous release: [Download Vibe Check 0.4.0 Beta 3](https://github.com/PeterMathie/vibe-check/releases/download/v0.4.0-beta.3/Vibe-Check-beta.apk)
or review the [Beta 3 release notes](https://github.com/PeterMathie/vibe-check/releases/tag/v0.4.0-beta.3).

APK SHA-256: `6dd27ca2b26e8ed8b7e0395f22a3abf8cbce34945c427da52f45cd437e7958bf`

This is beta software distributed outside Google Play. Android will ask you to
allow installation from the browser or file manager used to open the APK.
Download the file, open it, approve that one source when prompted, then install.

Updates signed with the same Vibe Check beta key install over this beta and
retain its app-private data. Uninstalling Vibe Check or clearing its storage
deletes that data. Make a JSON backup before updating; structured JSON excludes
progress photos and copied reference videos, which require separate handling.
The app is local-only and has no cloud account or automatic cloud backup.

See the [reviewer showcase](docs/APP_REVIEW.md) for the feature tour, privacy
model, limitations and review checklist.

## Current direction

The greenfield architecture uses Kotlin, Jetpack Compose, Room, Hilt and an explicit domain layer. Objective workout history drives recency maps, activity heatmaps and progress calculations.

Visual styling is isolated behind semantic tokens and interchangeable palettes. Production builds seed application knowledge but no personal programmes or history; debug builds add removable representative data.

See [`docs/PRODUCT_REQUIREMENTS.md`](docs/PRODUCT_REQUIREMENTS.md) for the product contract.
The current source Android identity is `com.petermathie.vibecheck`, version `0.5.0-beta.1`
(`versionCode 7`). This is a distinct install from the former Vibe Trainer
package; use its JSON export/import flow to move structured records.

For the current implementation, verified builds and agent-ready tasks, start with
[`docs/WORK_STATUS.md`](docs/WORK_STATUS.md). See
[`docs/BETA_TESTING.md`](docs/BETA_TESTING.md) for the tester walkthrough.

### Anatomy

The muscle diagram uses real male/female front/back SVG muscle path data adapted from the MIT-licensed [Jsplice/MuscleMap](https://github.com/Jsplice/MuscleMap) project. The paths are parsed and drawn natively in Compose; they are not hand-sketched placeholders.

## Development

- Stable baseline: `main`
- Active development: `develop`
- Native stack: Kotlin, Jetpack Compose, Material 3, Room, DataStore, Hilt, Coroutines/Flow
- Default units: kg
- Storage: local-first on-device SQLite

Pushing to `develop` triggers a GitHub Actions debug APK build.

### Launcher artwork

The editable source is [`docs/artwork/launcher-icon.svg`](docs/artwork/launcher-icon.svg).
It traces the original ring, heart and brain folds in solid colours, without
glow or shading. Regenerate the adaptive, themed and legacy density PNGs with JDK 17 and
your browser, without a separate SVG-rendering dependency:

```sh
"$JAVA_HOME/bin/java" --add-modules jdk.httpserver .github/scripts/RenderLauncherIcons.java
```

Open the printed local URL, click **Generate Android icons**, then stop the
helper with Ctrl+C. The helper only writes the twelve named launcher PNGs.
It centres the artwork by its vector bounds, pads the adaptive/themed foreground
inside Android's 66dp safe circle and previews the actual 108dp foreground in a
72dp circular launcher mask. Round legacy assets also retain the full mark.

### Isolated Habits review

`gradle -PhabitsReview=true :app:assembleHabitsReview :app:assembleHabitsReviewAndroidTest`
builds an opt-in debug review app and its instrumentation APK. Their application
IDs are `com.petermathie.vibecheck.habitsreview` and
`com.petermathie.vibecheck.habitsreview.test`; the launcher label is
**Vibe Check - Habits review**. They use the same production sources, demo
seeding and database schema as debug, with separate Android storage/UIDs and the
unchanged AndroidJUnitRunner. Normal debug/release and default instrumentation
are unaffected.

Use the isolated pair for Habits fixture/visual review when an existing install
must remain untouched. Do not substitute the normal debug APK: its Application
eagerly opens/seeds the database, and restoring an older APK does not undo a Room
migration. Review installation, execution and cleanup still require an allocated
review environment; cleanup must target only the review package names.
