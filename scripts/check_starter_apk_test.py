# SPDX-License-Identifier: Apache-2.0
"""Negative controls for the installed example's APK and launcher."""

import unittest
from unittest.mock import patch

import check_starter_launch as launch
from check_starter_apk import ACTIVITY, LIST, PACKAGE, SHELF, verify_classes, verify_manifest

MANIFEST = f"""
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{PACKAGE}">
    <uses-sdk android:minSdkVersion="24" />
    <application android:debuggable="true">
        <activity android:name="{ACTIVITY}" android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
    </application>
</manifest>"""
COMPONENT = PACKAGE + "/.StarterActivity"
SERIAL = "emulator-5554"
START = f"Status: ok\nLaunchState: COLD\nActivity: {COMPONENT}\nComplete"
WINDOW = f"""<hierarchy>
  <node package="{PACKAGE}" resource-id="{PACKAGE}:id/print_title" bounds="[1,2][230,50]" text="Print shelf"/>
  <node package="{PACKAGE}" resource-id="{PACKAGE}:id/print_card" bounds="[1,70][180,280]" text="Print 01"/>
</hierarchy>UI hierarchy dumped to /dev/tty"""


class StarterChecks(unittest.TestCase):
    def test_debug_launcher_and_library_classes(self):
        verify_manifest(MANIFEST)
        verify_classes({ACTIVITY, LIST, SHELF})
        self.assertEqual(launch.launcher_component(COMPONENT), COMPONENT)
        launch.verify_start(START)
        self.assertTrue(launch.starter_visible(WINDOW))

    def test_rejects_missing_or_unlaunchable_activity(self):
        for original, replacement in (
            (PACKAGE, "other.package"),
            (ACTIVITY, PACKAGE + ".Other"),
            ('exported="true"', 'exported="false"'),
            ('exported="true"', 'enabled="false" exported="true"'),
            ("<application ", '<application android:enabled="false" '),
            ("<application ", '<application android:permission="android.permission.DUMP" '),
            ("<activity ", '<activity android:permission="android.permission.DUMP" '),
            ("<category", '<data android:scheme="http"/><category'),
            ("<category", "</intent-filter><intent-filter><category"),
            ("android.intent.category.LAUNCHER", "android.intent.category.DEFAULT"),
            ("</application>", '<activity-alias android:exported="true"/></application>'),
        ):
            with self.subTest(replacement=replacement), self.assertRaises(ValueError):
                verify_manifest(MANIFEST.replace(original, replacement))

    def test_rejects_non_debug_or_test_only_builds_network_and_sdk_drift(self):
        for original, replacement in (
            ('"24"', '"26"'),
            ('debuggable="true"', 'debuggable="false"'),
            ('debuggable="true"', 'debuggable="true" android:testOnly="true"'),
            ("<uses-sdk", "<instrumentation/><uses-sdk"),
            ("<uses-sdk", '<uses-permission android:name="android.permission.INTERNET"/><uses-sdk'),
            ("<uses-sdk", '<uses-permission-sdk-23 android:name="android.permission.INTERNET"/><uses-sdk'),
        ):
            with self.subTest(replacement=replacement), self.assertRaises(ValueError):
                verify_manifest(MANIFEST.replace(original, replacement))

    def test_rejects_missing_classes_and_unrelated_features(self):
        required = {ACTIVITY, LIST, SHELF}
        for name in required:
            with self.subTest(missing=name), self.assertRaises(ValueError):
                verify_classes(required - {name})
        for name in ("androidx.compose.foundation.ScrollKt", "androidx.recyclerview.widget.RecyclerView",
                     "androidx.paging.Pager", "mobi.parchment.compose.GalleryKt",
                     "mobi.parchment.measurement.mosaic.MosaicTrialActivity", "androidx.test.runner.AndroidJUnitRunner"):
            with self.subTest(extra=name), self.assertRaises(ValueError):
                verify_classes(required | {name})

    def test_rejects_wrong_target_warm_start_or_launch_failure(self):
        for resolution, result in (
            ("No activity found", START), (COMPONENT, START.replace("COLD", "WARM")),
            (COMPONENT, START.replace(COMPONENT, "other/.MainActivity")),
            (COMPONENT, START.replace("ok", "timeout")),
        ):
            with self.subTest(resolution=resolution, result=result), self.assertRaises(ValueError):
                launch.launcher_component(resolution)
                launch.verify_start(result)

    def test_requires_visible_heading_and_first_card_in_the_starter(self):
        for value, change in (("Print 01", "Print 02"), ("Print shelf", ""), ("print_card", "unrelated"),
                              ("[180,280]", "[1,280]"), ("[1,70]", "missing"),
                              ('package="' + PACKAGE, 'package="other')):
            with self.subTest(change=change):
                self.assertFalse(launch.starter_visible(WINDOW.replace(value, change)))

    def test_rejects_unverified_devices_before_installing(self):
        for outputs in (["other"], [SERIAL, "0"]):
            with self.subTest(outputs=outputs), patch.object(launch, "adb", side_effect=outputs) as adb:
                with self.assertRaises(ValueError):
                    launch.check_launcher()
                self.assertEqual(adb.call_count, len(outputs))

    def test_rejects_a_different_apk_before_installing(self):
        with patch.object(launch, "adb", side_effect=[SERIAL, "1"]) as adb, \
                patch.object(launch, "verify_apk", side_effect=ValueError("wrong package")) as verify:
            with self.assertRaisesRegex(ValueError, "wrong package"):
                launch.check_launcher()
            verify.assert_called_once_with(launch.APK)
            self.assertEqual(adb.call_count, 2)

    @patch.object(launch, "verify_apk")
    def test_never_removes_an_existing_installation(self, verify):
        outputs = [SERIAL, "1", "Failure [INSTALL_FAILED_ALREADY_EXISTS]"]
        with patch.object(launch, "adb", side_effect=outputs) as adb:
            with self.assertRaises(ValueError):
                launch.check_launcher()
        verify.assert_called_once_with(launch.APK)
        self.assertEqual(adb.call_count, 3)
        self.assertEqual(adb.call_args.args, ("-s", SERIAL, "install", "-R", launch.APK))

    @patch.object(launch, "verify_apk")
    @patch.object(launch.time, "sleep")
    def test_waits_for_both_labels_and_cleans_up_after_timeout(self, sleep, verify):
        for windows in (["", WINDOW], [WINDOW.replace("Print 01", "Print 02")] * 5):
            with self.subTest(attempts=len(windows)):
                responses = [SERIAL, "1", "Success", COMPONENT, START, *windows, "Success"]
                with patch.object(launch, "adb", side_effect=responses) as adb, patch("builtins.print"):
                    if WINDOW in windows:
                        launch.check_launcher()
                    else:
                        with self.assertRaisesRegex(ValueError, "never showed"):
                            launch.check_launcher()
                verify.assert_called_with(launch.APK)
                sleep.assert_called_with(1)
                adb.assert_called_with("-s", SERIAL, "uninstall", PACKAGE)
                self.assertEqual(adb.call_count, len(responses))

    @patch.object(launch, "verify_apk")
    def test_launcher_intent_and_cleanup_even_after_failure(self, verify):
        for status, cleanup in ((START, "Success"), ("Status: timeout", "Success"), (START, "Failure")):
            with self.subTest(status=status, cleanup=cleanup):
                responses = [SERIAL, "1", "Success", COMPONENT, status]
                if status == START:
                    responses.append(WINDOW)
                responses.append(cleanup)
                with patch.object(launch, "adb", side_effect=responses) as adb, patch("builtins.print"):
                    if status == START and cleanup == "Success":
                        launch.check_launcher()
                    else:
                        with self.assertRaises(ValueError):
                            launch.check_launcher()
                verify.assert_called_with(launch.APK)
                self.assertEqual(adb.call_args_list[0].args, ("get-serialno",))
                for command in adb.call_args_list[1:]:
                    self.assertEqual(command.args[:2], ("-s", SERIAL))
                self.assertEqual(adb.call_args_list[3].args[2:],
                                 ("shell", "cmd", "package", "resolve-activity", "--brief", *launch.INTENT))
                self.assertEqual(adb.call_args_list[4].args[-2:], ("-n", COMPONENT))
                self.assertNotIn("-n", launch.INTENT)
                adb.assert_called_with("-s", SERIAL, "uninstall", PACKAGE)
