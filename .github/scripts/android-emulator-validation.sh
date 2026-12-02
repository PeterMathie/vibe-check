#!/usr/bin/env bash
set -euo pipefail

readonly output_dir="app/build/launch-check"
mkdir -p "$output_dir"

capture_diagnostics() {
  adb devices -l > "$output_dir/adb-devices.txt" || true
  adb logcat -d -t 2000 > "$output_dir/instrumentation-logcat.txt" || true
  adb shell dumpsys activity activities > "$output_dir/instrumentation-activities.txt" || true
  adb shell dumpsys window > "$output_dir/instrumentation-window.txt" || true
}

gradle :app:assembleDebug :app:assembleDebugAndroidTest --stacktrace

# Unrelated launcher ANR dialogs steal native input focus in headless CI.
# Android terminates ANRing processes when dialogs are hidden; target ANRs still fail instrumentation.
adb shell settings put global hide_error_dialogs 1
dialog_policy="$(adb shell settings get global hide_error_dialogs | tr -d '\r')"
if [[ "$dialog_policy" != "1" ]]; then
  echo "Could not configure the disposable emulator's error-dialog policy" >&2
  exit 1
fi
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS \
  > "$output_dir/emulator-dialog-preflight.txt"

# Exclude compilation from the runtime watchdog. The expanded suite completed
# 292 cases before the 22-minute bound; retain time for the remaining cases.
set +e
timeout --signal=TERM --kill-after=30s 28m \
  gradle :app:connectedDebugAndroidTest --stacktrace
test_status=$?
set -e
adb logcat -b events -d -v threadtime -s am_anr:I am_crash:I \
  > "$output_dir/instrumentation-events.txt"
if [[ "$test_status" -ne 0 ]]; then
  capture_diagnostics
  exit "$test_status"
fi
if grep -Eq 'am_(anr|crash).*[,[:space:]]com[.]petermathie[.]vibecheck([.]test)?(:[^,[:space:]]+)?[,[:space:]]' \
  "$output_dir/instrumentation-events.txt"; then
  echo "Target application ANR/crash recorded during instrumentation" >&2
  capture_diagnostics
  exit 1
fi

adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -W -n com.petermathie.vibecheck/.MainActivity
sleep 5
adb shell pidof com.petermathie.vibecheck
adb shell screencap -p /sdcard/vibe-check-launch.png
adb pull /sdcard/vibe-check-launch.png "$output_dir/home.png"
adb logcat -d -s AndroidRuntime:E > "$output_dir/runtime-errors.txt"
