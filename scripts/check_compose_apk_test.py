# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

"""Negative controls for the non-launcher Compose probe APK purity check."""

from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import check_compose_apk
from check_compose_apk import (
    ACTIVITY,
    FORBIDDEN_PREFIXES,
    LIST,
    PACKAGE,
    REQUIRED_CLASSES,
    SHELF,
    SHELF_STATE,
    find_apkanalyzer,
    verify_apk,
    verify_classes,
    verify_manifest,
)

MANIFEST = f"""
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{PACKAGE}">
    <uses-sdk android:minSdkVersion="24" />
    <application android:allowBackup="false" android:debuggable="true" android:fullBackupContent="false">
        <activity android:name="{ACTIVITY}" android:exported="false" />
        <provider
            android:name="androidx.startup.InitializationProvider"
            android:authorities="{PACKAGE}.androidx-startup"
            android:exported="false" />
        <uses-library android:name="androidx.window.extensions" android:required="false" />
    </application>
</manifest>"""


class ComposeApkChecks(unittest.TestCase):
    def test_valid_non_launcher_manifest_and_dex_classes_pass(self):
        verify_manifest(MANIFEST)
        verify_classes(REQUIRED_CLASSES)

    def test_rejects_wrong_package_missing_application_or_missing_probe_activity(self):
        for original, replacement in (
            (PACKAGE, "other.package"),
            (ACTIVITY, PACKAGE + ".OtherActivity"),
            (f'<activity android:name="{ACTIVITY}" android:exported="false" />', ""),
            ("<application", "<other"),
        ):
            bad = MANIFEST.replace(original, replacement)
            if replacement == "<other":
                bad = bad.replace("</application>", "</other>")
            with self.subTest(original=original, replacement=replacement), self.assertRaises(ValueError):
                verify_manifest(bad)

    def test_rejects_non_debug_test_only_instrumentation_network_and_sdk_drift(self):
        for original, replacement in (
            ('"24"', '"26"'),
            ('"24"', '"21"'),
            ('<uses-sdk android:minSdkVersion="24" />', ""),
            ('debuggable="true"', 'debuggable="false"'),
            (' android:debuggable="true"', ""),
            ('debuggable="true"', 'debuggable="true" android:testOnly="true"'),
            ("<uses-sdk", "<instrumentation/><uses-sdk"),
            ("<uses-sdk", '<uses-permission android:name="android.permission.INTERNET"/><uses-sdk'),
            ("<uses-sdk", '<uses-permission-sdk-23 android:name="android.permission.INTERNET"/><uses-sdk'),
        ):
            with self.subTest(replacement=replacement), self.assertRaises(ValueError):
                verify_manifest(MANIFEST.replace(original, replacement))

    def test_rejects_any_exported_component_or_launcher_filter(self):
        for original, replacement in (
            (
                f'<activity android:name="{ACTIVITY}" android:exported="false" />',
                f'<activity android:name="{ACTIVITY}" android:exported="true" />',
            ),
            ("</application>", '<activity android:name=".Extra" android:exported="true" /></application>'),
            ("</application>", '<activity-alias android:name=".Alias" android:exported="true" /></application>'),
            ("</application>", '<receiver android:name=".BootReceiver" android:exported="true" /></application>'),
            (
                "</application>",
                '<receiver android:name="androidx.profileinstaller.ProfileInstallReceiver" '
                'android:exported="true" android:permission="android.permission.DUMP" /></application>',
            ),
            ("</application>", '<provider android:name=".DataProvider" android:exported="true" /></application>'),
            ("</application>", '<service android:name=".SyncService" android:exported="true" /></application>'),
            (
                "</application>",
                '<activity android:name=".Implicit"><intent-filter>'
                '<action android:name="android.intent.action.VIEW" /></intent-filter></activity></application>',
            ),
            (
                f'<activity android:name="{ACTIVITY}" android:exported="false" />',
                f'<activity android:name="{ACTIVITY}" android:exported="false">'
                '<intent-filter><action android:name="android.intent.action.MAIN" />'
                '<category android:name="android.intent.category.LAUNCHER" /></intent-filter></activity>',
            ),
            (
                "</application>",
                '<activity android:name=".HiddenMain" android:exported="false">'
                '<intent-filter><action android:name="android.intent.action.MAIN" /></intent-filter>'
                "</activity></application>",
            ),
            (
                "</application>",
                '<activity android:name=".HiddenLauncher" android:exported="false">'
                '<intent-filter><category android:name="android.intent.category.LAUNCHER" /></intent-filter>'
                "</activity></application>",
            ),
        ):
            with self.subTest(replacement=replacement), self.assertRaises(ValueError):
                verify_manifest(MANIFEST.replace(original, replacement))

    def test_rejects_missing_required_classes(self):
        self.assertEqual(REQUIRED_CLASSES, {ACTIVITY, SHELF, SHELF_STATE, LIST})
        for name in REQUIRED_CLASSES:
            with self.subTest(missing=name), self.assertRaises(ValueError):
                verify_classes(REQUIRED_CLASSES - {name})

    def test_rejects_every_forbidden_dex_prefix(self):
        samples = {
            "org.junit.": "org.junit.Assert",
            "junit.": "junit.framework.TestCase",
            "org.hamcrest.": "org.hamcrest.CoreMatchers",
            "org.robolectric.": "org.robolectric.Robolectric",
            "androidx.test.": "androidx.test.runner.AndroidJUnitRunner",
            "androidx.compose.ui.test.": "androidx.compose.ui.test.ComposeUiTest",
            "androidx.recyclerview.": "androidx.recyclerview.widget.RecyclerView",
            "androidx.paging.": "androidx.paging.Pager",
            "androidx.compose.foundation.": "androidx.compose.foundation.ScrollKt",
            "mobi.parchment.compose.lazy.": "mobi.parchment.compose.lazy.ParchmentStateKt",
            "mobi.parchment.measurement.": "mobi.parchment.measurement.mosaic.MosaicTrialActivity",
            "mobi.parchment.compose.Gallery": "mobi.parchment.compose.GalleryKt",
            "mobi.parchment.compose.ShelfConsumerActivity": "mobi.parchment.compose.ShelfConsumerActivity",
            "mobi.parchment.compose.LazyMosaic": "mobi.parchment.compose.LazyMosaicKt",
            "mobi.parchment.widget.adapterview.gridpatternview.VerticalMosaic": (
                "mobi.parchment.widget.adapterview.gridpatternview.VerticalMosaic"
            ),
        }
        self.assertEqual(set(samples), set(FORBIDDEN_PREFIXES))
        for prefix, class_name in samples.items():
            with self.subTest(prefix=prefix, extra=class_name), self.assertRaises(ValueError):
                verify_classes(REQUIRED_CLASSES | {class_name})

    def test_find_apkanalyzer_checks_path_and_sdk_env_vars(self):
        with patch.object(check_compose_apk.shutil, "which", return_value="/usr/bin/apkanalyzer"):
            self.assertEqual(find_apkanalyzer(), "/usr/bin/apkanalyzer")

        with tempfile.TemporaryDirectory() as directory:
            sdk = Path(directory)
            tool = sdk / "cmdline-tools/latest/bin/apkanalyzer"
            tool.parent.mkdir(parents=True)
            tool.write_text("#!/bin/sh\n", encoding="utf-8")

            for env_var in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
                with self.subTest(env_var=env_var):
                    with patch.object(check_compose_apk.shutil, "which", return_value=None), patch.dict(
                        check_compose_apk.os.environ, {env_var: str(sdk)}, clear=True
                    ):
                        self.assertEqual(find_apkanalyzer(), str(tool))

        with patch.object(check_compose_apk.shutil, "which", return_value=None), patch.dict(
            check_compose_apk.os.environ, {}, clear=True
        ):
            with self.assertRaisesRegex(ValueError, "cmdline-tools"):
                find_apkanalyzer()

    def test_verify_apk_runs_manifest_and_defined_dex_checks(self):
        dex_output = "\n".join(
            [
                "P d 1 1 100 probe.shelf.apk",
                f"C d 1 1 100 {ACTIVITY}",
                f"C d 1 1 100 {SHELF}",
                f"C d 1 1 100 {SHELF_STATE}",
                f"C d 1 1 100 {LIST}",
                "M d 1 1 100 org.junit.Assert void fail()",
            ]
        )
        apk = Path("/tmp/probe-debug.apk")
        with patch.object(check_compose_apk, "find_apkanalyzer", return_value="/sdk/apkanalyzer"), patch.object(
            check_compose_apk.subprocess, "check_output", side_effect=[MANIFEST, dex_output]
        ) as check_output, patch("builtins.print"):
            verify_apk(apk)
        self.assertEqual(
            [call.args[0] for call in check_output.call_args_list],
            [
                ["/sdk/apkanalyzer", "manifest", "print", str(apk)],
                ["/sdk/apkanalyzer", "dex", "packages", "--defined-only", str(apk)],
            ],
        )


if __name__ == "__main__":
    unittest.main()
