"""Checks for the private mosaic trial release boundary."""
import unittest

from check_apk import verify_classes, verify_manifest


class TrialApkTest(unittest.TestCase):
    manifest = """<manifest xmlns:android="http://schemas.android.com/apk/res/android"
            package="mobi.parchment.measurement.mosaic">
        <application android:debuggable="false">
            <activity android:name="mobi.parchment.measurement.mosaic.MosaicTrialActivity"
                      android:exported="true" />
            <profileable android:shell="true" />
        </application>
    </manifest>"""
    classes = {
        "mobi.parchment.measurement.mosaic.MosaicTrialActivity",
        "mobi.parchment.measurement.mosaic.MosaicTelemetry",
        "mobi.parchment.measurement.mosaic.SettledNavigation",
        "mobi.parchment.widget.adapterview.gridpatternview.GridPatternView",
        "mobi.parchment.widget.adapterview.gridpatternview.VerticalMosaic",
        "mobi.parchment.widget.adapterview.gridpatternview.SparseWorkload",
        "mobi.parchment.widget.adapterview.gridpatternview.SparseRenderer",
    }

    def test_rejects_debuggable_unprofileable_and_instrumented_outputs(self):
        verify_manifest(self.manifest)
        for old, new in (
            ('debuggable="false"', 'debuggable="true"'),
            ('shell="true"', 'shell="false"'),
            ('shell="true"', 'shell="true" android:enabled="false"'),
            ('exported="true"', 'exported="false"'),
            ('</manifest>', '<instrumentation /></manifest>'),
            ('MosaicTrialActivity', 'GalleryActivity'),
        ):
            with self.subTest(new=new), self.assertRaises(ValueError):
                verify_manifest(self.manifest.replace(old, new))

    def test_requires_the_host_and_both_implementations(self):
        verify_classes(self.classes)
        for missing in self.classes:
            with self.subTest(missing=missing), self.assertRaises(ValueError):
                verify_classes(self.classes - {missing})

    def test_nested_class_cannot_replace_settled_navigation(self):
        navigation = "mobi.parchment.measurement.mosaic.SettledNavigation"
        with self.assertRaisesRegex(ValueError, "Missing trial classes .*SettledNavigation"):
            verify_classes((self.classes - {navigation}) | {navigation + "$Press"})

    def test_rejects_gallery_and_test_dependencies(self):
        for extra in (
            "androidx.test.runner.AndroidJUnitRunner",
            "org.robolectric.Robolectric",
            "org.junit.Test",
            "org.hamcrest.Matcher",
            "androidx.recyclerview.widget.RecyclerView",
            "mobi.parchment.compose.GalleryActivity",
        ):
            with self.subTest(extra=extra), self.assertRaises(ValueError):
                verify_classes(self.classes | {extra})
