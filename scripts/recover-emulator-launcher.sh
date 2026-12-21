#!/usr/bin/env bash
# Only a cold-boot ANR belonging to this disposable CI emulator's home app is recoverable.
set -euo pipefail
focus() {
  adb shell dumpsys window | sed -n 's/^[[:space:]]*mCurrentFocus=//p' | tr -d '\r'
}

window=$(focus)
case "$window" in
  Window\{*" Application Not Responding: com.android.launcher3}") launcher=com.android.launcher3 ;;
  Window\{*" Application Not Responding: com.google.android.apps.nexuslauncher}")
    launcher=com.google.android.apps.nexuslauncher ;;
  Window\{*" Application Not Responding: mobi.parchment.test}"|\
  Window\{*" Application Not Responding: mobi.parchment.compose.test}")
    echo "Instrumented application is not responding: $window" >&2
    exit 1 ;;
  *) exit 0 ;;
esac

report=library/build/reports/androidTests/input-windows
mkdir -p "$report"
echo "Before launcher recovery: $window" | tee "$report/launcher-recovery.txt"
adb shell am force-stop --user current "$launcher"
adb shell am start -W --user current -a android.intent.action.MAIN -c android.intent.category.HOME -p "$launcher"

deadline=$((SECONDS + 30))
while (( SECONDS < deadline )); do
  focused=$(adb shell dumpsys input | sed -n '/^Input Dispatcher State at time of last ANR:/,$d; /^  FocusedWindows:/,/^  FocusRequests:/p')
  if [[ "$focused" == *" $launcher/"* ]]; then
    echo "After launcher recovery: $focused" | tee -a "$report/launcher-recovery.txt"
    exit 0
  fi
  sleep 1
done
echo "Launcher did not regain input focus: $(focus)" | tee -a "$report/launcher-recovery.txt" >&2
exit 1
