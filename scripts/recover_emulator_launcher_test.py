"""The CI preflight may restart only a launcher identified by its focused ANR dialog."""
import os
from pathlib import Path
import subprocess
import tempfile
import unittest


SCRIPT = Path(__file__).with_name("recover-emulator-launcher.sh").resolve()
LAUNCHER = "com.google.android.apps.nexuslauncher"
AOSP = "com.android.launcher3"
FAKE_ADB = """#!/bin/sh
printf '%s\\n' "$*" >> "$CALLS"
case "$*" in
  'shell dumpsys window') printf '  mCurrentFocus=%s\\n' "$WINDOW" ;;
  'shell dumpsys input')
    if [ "$HISTORICAL" = yes ] && [ ! -e "$CALLS.second" ]; then
      touch "$CALLS.second"
      printf '  FocusedWindows: <none>\\n  FocusRequests:\\nInput Dispatcher State at time of last ANR:\\n'
    fi
    printf "  FocusedWindows:\\n    displayId=0, name='12 $HOME_PACKAGE/.Launcher'\\n  FocusRequests:\\n" ;;
  'shell am '*) exit 0 ;;
  *) exit 4 ;;
esac
"""


class RecoverEmulatorLauncherTest(unittest.TestCase):
    def run_preflight(self, window, historical=False, launcher=LAUNCHER):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            adb = root / "adb"
            adb.write_text(FAKE_ADB)
            adb.chmod(0o755)
            calls = root / "calls"
            env = os.environ.copy()
            env.update(
                PATH=directory + os.pathsep + env["PATH"],
                CALLS=str(calls),
                WINDOW=window,
                HOME_PACKAGE=launcher,
                HISTORICAL="yes" if historical else "no",
            )
            result = subprocess.run([str(SCRIPT)], cwd=root, env=env, capture_output=True)
            return result.returncode, calls.read_text().splitlines()

    def test_only_the_focused_external_launcher_anr_is_restarted(self):
        for launcher in (LAUNCHER, AOSP):
            with self.subTest(launcher=launcher):
                window = f"Window{{123 u0 Application Not Responding: {launcher}}}"
                status, calls = self.run_preflight(window, launcher=launcher)
                self.assertEqual(status, 0)
                self.assertEqual(calls, [
                    "shell dumpsys window",
                    f"shell am force-stop --user current {launcher}",
                    "shell am start -W --user current -a android.intent.action.MAIN "
                    f"-c android.intent.category.HOME -p {launcher}",
                    "shell dumpsys input",
                ])

    def test_the_previous_anr_snapshot_cannot_satisfy_the_live_focus_check(self):
        status, calls = self.run_preflight(
            f"Window{{123 u0 Application Not Responding: {LAUNCHER}}}", historical=True
        )
        self.assertEqual(status, 0)
        self.assertEqual(calls.count("shell dumpsys input"), 2)

    def test_the_instrumented_apps_anr_remains_visible_and_fails_the_gate(self):
        for package in ("mobi.parchment.test", "mobi.parchment.compose.test"):
            with self.subTest(package=package):
                window = f"Window{{123 u0 Application Not Responding: {package}}}"
                self.assertEqual(self.run_preflight(window), (1, ["shell dumpsys window"]))

    def test_other_windows_and_a_healthy_launcher_are_untouched(self):
        windows = [
            f"Window{{123 u0 Application Not Responding: {LAUNCHER}.other}}",
            f"Window{{123 u0 {LAUNCHER}/.NexusLauncherActivity}}",
            f"Window{{123 u0 Application Not Responding: {AOSP}.other}}",
            f"Window{{123 u0 {AOSP}/.uioverrides.QuickstepLauncher}}",
            "Window{123 u0 Application Not Responding: com.google.android.apps.messaging}",
            "Window{123 u0 NotificationShade}",
            "null",
        ]
        for window in windows:
            with self.subTest(window=window):
                self.assertEqual(self.run_preflight(window), (0, ["shell dumpsys window"]))
