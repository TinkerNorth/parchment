#!/usr/bin/env bash
# Record the focused window while each AndroidJUnitRunner test is active.
set -euo pipefail
if [[ $# -eq 0 ]]; then
  echo "Usage: $0 <instrumentation command> [args...]" >&2
  exit 2
fi

output=library/build/reports/androidTests/input-windows
mkdir -p "$output"

snapshot() {
  {
    adb shell date
    adb shell dumpsys window | grep -E 'mCurrentFocus=|mFocusedApp=|mTopFocusedDisplayId=|mIsShowing=|interactiveState=INTERACTIVE_STATE_'
    adb shell dumpsys power | grep -E 'mWakefulness=|mStayOn=|Display Power: state='
  } > "$output/$1.txt" 2>&1 || true
}

# The events buffer records focus transfers before ActivityScenario closes a failed activity.
adb logcat -T 1 -v threadtime -b events -b main -b system \
  'TestRunner:I' 'input_focus:I' 'wm_set_resumed_activity:I' 'wm_set_keyguard_shown:I' \
  'wm_set_keyguard_occluded:I' 'screen_toggled:I' 'power_screen_state:I' \
  'notification_panel_revealed:I' 'notification_panel_hidden:I' 'am_anr:I' 'am_crash:I' \
  'InputDispatcher:W' '*:S' > "$output/timeline.log" 2>&1 &
recorder=$!
# A WindowManager focus request may never become an InputDispatcher window. Its result is
# available in dumpsys input even when no focus-enter event follows the request.
adb shell 'while true; do
  date "+%m-%d %T.%3N"
  dumpsys input | sed -En "/^Input Dispatcher State at time of last ANR:/q; /^  FocusedApplications:/,/^  Pointer Capture Requested:/p; /name=.*mobi[.]parchment[.](compose[.])?test[/].*inputConfig=/p"
  sleep 1
done' > "$output/dispatch.log" 2>&1 &
sampler=$!
finish() {
  snapshot after
  kill "$recorder" "$sampler" 2>/dev/null || true
  wait "$recorder" 2>/dev/null || true
  wait "$sampler" 2>/dev/null || true
}
trap finish EXIT
snapshot before
"$@"
