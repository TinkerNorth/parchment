# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

"""Negative controls for the showcase APK purity check and cold-launch verification."""

from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch

_SCRIPTS_DIR = str(Path(__file__).resolve().parent)
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

import check_showcase_apk  # noqa: E402
import check_showcase_launch as launch  # noqa: E402
from check_showcase_apk import (  # noqa: E402
    ACTIVITY,
    FORBIDDEN_PREFIXES,
    LAZY_STATE,
    LIST,
    PACKAGE,
    REQUIRED_CLASSES,
    SHELF,
    find_apkanalyzer,
    verify_apk,
    verify_classes,
    verify_manifest,
)

MANIFEST = f"""
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{PACKAGE}">
    <uses-sdk android:minSdkVersion="24" />
    <uses-feature android:name="android.software.leanback" android:required="false" />
    <uses-feature android:name="android.hardware.touchscreen" android:required="false" />
    <application android:debuggable="true" android:banner="@drawable/tv_banner">
        <activity android:name="{ACTIVITY}" android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LEANBACK_LAUNCHER" />
            </intent-filter>
        </activity>
        <provider
            android:name="androidx.startup.InitializationProvider"
            android:authorities="{PACKAGE}.androidx-startup"
            android:exported="false" />
        <receiver
            android:name="androidx.profileinstaller.ProfileInstallReceiver"
            android:exported="true"
            android:permission="android.permission.DUMP" />
    </application>
</manifest>"""
COMPONENT = PACKAGE + "/.ShowcaseActivity"
FULL_COMPONENT = f"{PACKAGE}/{ACTIVITY}"
SERIAL = "emulator-5554"
START = f"Status: ok\nLaunchState: COLD\nActivity: {COMPONENT}\nComplete"
WINDOW = f"""<hierarchy>
  <node package="{PACKAGE}" resource-id="home:header" bounds="[20,24][720,116]" text="Parchment Coastal Compose Showcase"/>
  <node package="{PACKAGE}" resource-id="home:hero_atlas" bounds="[20,148][1060,560]" text="PARALLAX GALLERY Tidal atlas"/>
</hierarchy>UI hierarchy dumped to /dev/tty"""
WINDOW_NESTED_TEXT = f"""<hierarchy>
  <node package="{PACKAGE}" resource-id="home:header" bounds="[20,24][720,116]" text="">
    <node package="{PACKAGE}" resource-id="" bounds="[108,30][500,82]" text="Parchment"/>
  </node>
  <node package="{PACKAGE}" resource-id="home:hero_atlas" bounds="[20,148][1060,560]" text="">
    <node package="{PACKAGE}" resource-id="" bounds="[44,440][700,530]" text="Tidal atlas"/>
  </node>
</hierarchy>UI hierarchy dumped to /dev/tty"""


class ShowcaseChecks(unittest.TestCase):
    def test_debug_launcher_and_library_classes_pass(self):
        verify_manifest(MANIFEST)
        verify_classes(
            REQUIRED_CLASSES
            | {
                "androidx.compose.foundation.ScrollKt",
                "mobi.parchment.compose.lazy.LazyParchmentListKt",
            }
        )
        self.assertEqual(launch.launcher_component(COMPONENT), COMPONENT)
        self.assertEqual(launch.launcher_component(FULL_COMPONENT), FULL_COMPONENT)
        launch.verify_start(START)
        launch.verify_start(START.replace(COMPONENT, FULL_COMPONENT))
        self.assertTrue(launch.showcase_visible(WINDOW))
        self.assertTrue(launch.showcase_visible(WINDOW_NESTED_TEXT))

    def test_rejects_missing_or_unlaunchable_activity(self):
        for original, replacement in (
            (PACKAGE, "other.package"),
            (ACTIVITY, PACKAGE + ".Other"),
            (f'<activity android:name="{ACTIVITY}" android:exported="true">',
             f'<activity android:name="{ACTIVITY}" android:exported="false">'),
            (f'<activity android:name="{ACTIVITY}" android:exported="true">',
             f'<activity android:name="{ACTIVITY}" android:enabled="false" android:exported="true">'),
            ("<application ", '<application android:enabled="false" '),
            ("<application ", '<application android:permission="android.permission.DUMP" '),
            (f'<activity android:name="{ACTIVITY}" ',
             f'<activity android:name="{ACTIVITY}" android:permission="android.permission.DUMP" '),
            ("<category", '<data android:scheme="http"/><category'),
            ("<category", "</intent-filter><intent-filter><category"),
            ("android.intent.category.LAUNCHER", "android.intent.category.DEFAULT"),
            ("android.intent.category.LEANBACK_LAUNCHER", "android.intent.category.DEFAULT"),
            (' android:banner="@drawable/tv_banner"', ""),
            ('<uses-feature android:name="android.software.leanback" android:required="false" />', ""),
            (
                '<uses-feature android:name="android.software.leanback" android:required="false" />',
                '<uses-feature android:name="android.software.leanback" android:required="true" />',
            ),
            ('<uses-feature android:name="android.hardware.touchscreen" android:required="false" />', ""),
            (
                '<uses-feature android:name="android.hardware.touchscreen" android:required="false" />',
                '<uses-feature android:name="android.hardware.touchscreen" android:required="true" />',
            ),
            ("</application>", '<activity-alias android:exported="true"/></application>'),
            ("</application>", '<activity android:name=".Extra" android:exported="true"/></application>'),
        ):
            with self.subTest(replacement=replacement), self.assertRaises(ValueError):
                verify_manifest(MANIFEST.replace(original, replacement))

    def test_rejects_non_debug_test_only_network_and_sdk_drift(self):
        for original, replacement in (
            ('"24"', '"26"'),
            ('<uses-sdk android:minSdkVersion="24" />', ""),
            ('debuggable="true"', 'debuggable="false"'),
            ('debuggable="true"', 'debuggable="true" android:testOnly="true"'),
            ("<uses-sdk", "<instrumentation/><uses-sdk"),
            ("<uses-sdk", '<uses-permission android:name="android.permission.INTERNET"/><uses-sdk'),
            ("<uses-sdk", '<uses-permission-sdk-23 android:name="android.permission.INTERNET"/><uses-sdk'),
        ):
            with self.subTest(replacement=replacement), self.assertRaises(ValueError):
                verify_manifest(MANIFEST.replace(original, replacement))

    def test_rejects_missing_classes_and_every_forbidden_prefix(self):
        self.assertEqual(REQUIRED_CLASSES, {ACTIVITY, SHELF, LAZY_STATE, LIST})
        for name in REQUIRED_CLASSES:
            with self.subTest(missing=name), self.assertRaises(ValueError):
                verify_classes(REQUIRED_CLASSES - {name})

        samples = {
            "org.junit.": "org.junit.Assert",
            "junit.": "junit.framework.TestCase",
            "org.hamcrest.": "org.hamcrest.CoreMatchers",
            "org.robolectric.": "org.robolectric.Robolectric",
            "androidx.test.": "androidx.test.runner.AndroidJUnitRunner",
            "androidx.compose.ui.test.": "androidx.compose.ui.test.ComposeUiTest",
            "androidx.recyclerview.": "androidx.recyclerview.widget.RecyclerView",
            "androidx.paging.": "androidx.paging.Pager",
            "mobi.parchment.measurement.": "mobi.parchment.measurement.mosaic.MosaicTrialActivity",
            "mobi.parchment.compose.Gallery": "mobi.parchment.compose.GalleryKt",
            "mobi.parchment.compose.ShelfConsumerActivity": "mobi.parchment.compose.ShelfConsumerActivity",
        }
        self.assertEqual(set(samples), set(FORBIDDEN_PREFIXES))
        for prefix, name in samples.items():
            with self.subTest(prefix=prefix, extra=name), self.assertRaises(ValueError):
                verify_classes(REQUIRED_CLASSES | {name})

    def test_find_apkanalyzer_and_verify_apk(self):
        with tempfile.TemporaryDirectory() as directory:
            sdk = Path(directory)
            tool = sdk / "cmdline-tools/latest/bin/apkanalyzer"
            tool.parent.mkdir(parents=True)
            tool.write_text("#!/bin/sh\n", encoding="utf-8")
            with patch.object(check_showcase_apk.shutil, "which", return_value=None), patch.dict(
                check_showcase_apk.os.environ, {"ANDROID_SDK_ROOT": str(sdk)}, clear=True
            ):
                self.assertEqual(find_apkanalyzer(), str(tool))
        with patch.object(check_showcase_apk.shutil, "which", return_value=None), patch.dict(
            check_showcase_apk.os.environ, {}, clear=True
        ):
            with self.assertRaisesRegex(ValueError, "cmdline-tools"):
                find_apkanalyzer()

        dex_output = "\n".join(f"C d 1 1 100 {name}" for name in sorted(REQUIRED_CLASSES))
        apk = Path("examples/compose/showcase/build/outputs/apk/debug/showcase-debug.apk")
        with patch.object(check_showcase_apk, "find_apkanalyzer", return_value="/sdk/apkanalyzer"), patch.object(
            check_showcase_apk.subprocess, "check_output", side_effect=[MANIFEST, dex_output]
        ) as check_output, patch("builtins.print"):
            verify_apk(apk)
        self.assertEqual(check_output.call_count, 2)

    def test_release_mode_rejects_debuggable_and_allows_r8_minified_classes(self):
        release_manifest = MANIFEST.replace(' android:debuggable="true"', "")
        verify_manifest(release_manifest, release=True)
        verify_manifest(MANIFEST.replace('debuggable="true"', 'debuggable="false"'), release=True)
        with self.assertRaisesRegex(ValueError, "debuggable"):
            verify_manifest(MANIFEST, release=True)

        # Minified release APK keeps ShowcaseActivity and ListView, even when Compose helpers are obfuscated.
        release_classes = {ACTIVITY, LIST, "obf.a", "obf.b"}
        verify_classes(release_classes, release=True)
        for required_name in (ACTIVITY, LIST):
            with self.subTest(missing=required_name), self.assertRaises(ValueError):
                verify_classes(release_classes - {required_name}, release=True)
        with self.assertRaisesRegex(ValueError, "Unexpected"):
            verify_classes(release_classes | {"androidx.recyclerview.widget.RecyclerView"}, release=True)

        dex_output = "\n".join(f"C d 1 1 100 {name}" for name in sorted(release_classes))
        apk = Path("examples/compose/showcase/build/outputs/apk/release/showcase-release-unsigned.apk")
        with patch.object(check_showcase_apk, "find_apkanalyzer", return_value="/sdk/apkanalyzer"), patch.object(
            check_showcase_apk.subprocess, "check_output", side_effect=[release_manifest, dex_output]
        ) as check_output, patch("builtins.print"):
            verify_apk(apk, release=True)
        self.assertEqual(check_output.call_count, 2)

    def test_rejects_wrong_target_warm_start_or_launch_failure(self):
        for resolution, result in (
            ("No activity found", START),
            ("", START),
            (COMPONENT, START.replace("COLD", "WARM")),
            (COMPONENT, START.replace("COLD", "HOT")),
            (COMPONENT, START.replace(COMPONENT, "other/.MainActivity")),
            (COMPONENT, START.replace("ok", "timeout")),
        ):
            with self.subTest(resolution=resolution, result=result), self.assertRaises(ValueError):
                launch.launcher_component(resolution)
                launch.verify_start(result)

    def test_requires_visible_coastal_home_header_and_hero_atlas(self):
        for value, change in (
            ("Parchment", "Other"),
            ("Parchment Coastal Compose Showcase", ""),
            ("Tidal atlas", "Other gallery"),
            ("PARALLAX GALLERY Tidal atlas", ""),
            ('resource-id="home:header"', 'resource-id="g1:status"'),
            ('resource-id="home:hero_atlas"', 'resource-id="home:spotlight_gallery"'),
            ("[720,116]", "[20,116]"),
            ("[1060,560]", "[1060,148]"),
            ("[20,148][1060,560]", "missing"),
            ('package="' + PACKAGE, 'package="other'),
            ("</hierarchy>", ""),
        ):
            with self.subTest(value=value, change=change):
                self.assertFalse(launch.showcase_visible(WINDOW.replace(value, change)))

    def test_rejects_unverified_devices_before_installing(self):
        for outputs in (["other"], [SERIAL, "0"]):
            with self.subTest(outputs=outputs), patch.object(launch, "adb", side_effect=outputs) as adb:
                with self.assertRaises(ValueError):
                    launch.check_launcher()
                self.assertEqual(adb.call_count, len(outputs))

    def test_rejects_a_different_apk_before_installing(self):
        with patch.object(launch, "adb", side_effect=[SERIAL, "1"]) as adb, patch.object(
            launch, "verify_apk", side_effect=ValueError("wrong package")
        ) as verify:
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
    def test_waits_for_both_nodes_and_cleans_up_after_timeout(self, sleep, verify):
        for windows in (["", WINDOW], [WINDOW.replace("Tidal atlas", "Loading")] * 5):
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
                self.assertEqual(
                    adb.call_args_list[3].args[2:],
                    ("shell", "cmd", "package", "resolve-activity", "--brief", *launch.INTENT),
                )
                self.assertEqual(adb.call_args_list[4].args[-2:], ("-n", COMPONENT))
                self.assertNotIn("-n", launch.INTENT)
                adb.assert_called_with("-s", SERIAL, "uninstall", PACKAGE)


if __name__ == "__main__":
    unittest.main()
