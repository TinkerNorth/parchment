"""Check the release AAR boundaries of both Kotlin companions without running Gradle."""

import io
from pathlib import Path
import tempfile
import unittest
from zipfile import ZipFile

from check_companion_payloads import verify_payload
from check_maven_archives_test import _class_bytes


ROOT = Path(__file__).resolve().parents[1]
PROPERTIES = "META-INF/com/android/build/gradle/aar-metadata.properties"
SETTINGS = """aarFormatVersion=1.0
aarMetadataVersion=1.0
minCompileSdk=37
minCompileMinorSdk={minor}
minCompileSdkExtension=0
minAndroidGradlePluginVersion=1.0.0
coreLibraryDesugaringEnabled=false
"""
LAYOUTS = (
    "compose_shelf", "parchment_compose_grid", "parchment_compose_list",
    "parchment_compose_pair", "parchment_compose_pattern_grid",
)


def archive(entries):
    out = io.BytesIO()
    with ZipFile(out, "w") as jar:
        for name, data in entries.items():
            jar.writestr(name, data)
    return out.getvalue()


def classes(module):
    inventory = ROOT / f"checks/consumers/{module}-classes.txt"
    names = inventory.read_text(encoding="utf-8").splitlines()
    entries = {name: _class_bytes(name.removesuffix(".class"), 0x21) for name in names}
    entries[f"META-INF/parchment-{module}.kotlin_module"] = b"metadata"
    return entries


def payload(module):
    package, sdk = ("compose.library", 24) if module == "compose" else ("coroutines", 21)
    manifest = f"""<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    package="mobi.parchment.{package}">
    <uses-sdk android:minSdkVersion="{sdk}" />
</manifest>"""
    entries = {
        "AndroidManifest.xml": manifest, "R.txt": "",
        PROPERTIES: SETTINGS.format(minor=1 if module == "compose" else 0),
        "classes.jar": archive(classes(module)),
    }
    if module == "compose":
        ids = (*LAYOUTS, "parchment_compose_background", "parchment_compose_foreground")
        entries["R.txt"] = "".join(f"int id {name} 0x0\n" for name in sorted(ids))
        entries["R.txt"] += "".join(f"int layout {name} 0x0\n" for name in LAYOUTS)
        for name in LAYOUTS:
            path = f"res/layout/{name}.xml"
            entries[path] = (ROOT / "compose/src/main" / path).read_bytes()
    return entries


class CompanionPayloadTest(unittest.TestCase):
    def setUp(self):
        self.root = Path(self.enterContext(tempfile.TemporaryDirectory()))

    def check(self, module, entries):
        library = self.root / f"parchment-{module}-release.aar"
        library.write_bytes(archive(entries))
        verify_payload(library, module)

    def test_release_payloads(self):
        for module in ("compose", "coroutines"):
            with self.subTest(module=module):
                entries = payload(module)
                self.check(module, entries)
                for name in (PROPERTIES, "R.txt"):
                    entries[name] = "".join(reversed(entries[name].splitlines(keepends=True)))
                self.check(module, entries)

    def test_outer_archive_requires_every_file_and_excludes_examples(self):
        for module in ("compose", "coroutines"):
            entries = payload(module)
            for missing in entries:
                with self.subTest(module=module, missing=missing), self.assertRaises(ValueError):
                    self.check(module, {name: data for name, data in entries.items() if name != missing})
            for extra in ("res/layout/gallery_screen.xml", "libs/other.jar", "assets/sample.txt"):
                with self.subTest(module=module, extra=extra), self.assertRaises(ValueError):
                    self.check(module, entries | {extra: b"unexpected"})

    def test_jar_rejects_unlisted_classes_and_non_class_files(self):
        entries = payload("coroutines")
        jar = classes("coroutines")
        for owner in (
            "other/Foreign", "mobi/parchment/coroutines/Unexpected", "mobi/parchment/coroutines/ViewportTest",
            "mobi/parchment/coroutines/ScrollAwaitKt$Extra", "mobi/parchment/coroutines/test/Probe",
        ):
            changed = jar | {owner + ".class": _class_bytes(owner, 0x21)}
            with self.subTest(owner=owner), self.assertRaises(ValueError):
                self.check("coroutines", entries | {"classes.jar": archive(changed)})
        for name in ("META-INF/other.kotlin_module", "META-INF/services/other"):
            with self.subTest(name=name), self.assertRaises(ValueError):
                self.check("coroutines", entries | {"classes.jar": archive(jar | {name: b"unexpected"})})

    def test_jar_requires_exact_class_names_owners_and_kotlin_metadata(self):
        entries = payload("coroutines")
        jar = classes("coroutines")
        metadata = "META-INF/parchment-coroutines.kotlin_module"
        wrong = jar.copy()
        wrong["META-INF/other.kotlin_module"] = wrong.pop(metadata)
        owner = "mobi/parchment/coroutines/ScrollAwaitKt.class"
        for missing in jar:
            with self.subTest(missing=missing), self.assertRaises(ValueError):
                changed = {name: data for name, data in jar.items() if name != missing}
                self.check("coroutines", entries | {"classes.jar": archive(changed)})
        for changed in (wrong, jar | {metadata: b""}, jar | {owner: _class_bytes("other/ScrollAwaitKt", 0x21)}):
            with self.assertRaises(ValueError):
                self.check("coroutines", entries | {"classes.jar": archive(changed)})

    def test_nested_jar_rejects_duplicate_and_corrupt_entries(self):
        entries = payload("coroutines")
        jar = io.BytesIO(entries["classes.jar"])
        metadata = "META-INF/parchment-coroutines.kotlin_module"
        with ZipFile(jar, "a") as duplicate, self.assertWarnsRegex(UserWarning, "Duplicate name"):
            duplicate.writestr(metadata, b"metadata")
        with self.assertRaisesRegex(ValueError, "Duplicate"):
            self.check("coroutines", entries | {"classes.jar": jar.getvalue()})
        damaged = entries["classes.jar"].replace(b"metadata", b"METADATA", 1)
        with self.assertRaisesRegex(ValueError, "corrupt"):
            self.check("coroutines", entries | {"classes.jar": damaged})

    def test_manifest_has_only_the_expected_package_and_minimum_sdk(self):
        entries = payload("coroutines")
        manifest = entries["AndroidManifest.xml"]
        for before, after in (
            ("mobi.parchment.coroutines", "mobi.parchment.compose.library"),
            ('"21"', '"24"'),
            ("<manifest ", '<manifest android:versionCode="1" '),
            ("<uses-sdk ", '<uses-sdk android:targetSdkVersion="37" '),
            ("</manifest>", '<application><activity android:name=".Gallery"/></application></manifest>'),
            ("/>", "><unexpected/></uses-sdk>"),
        ):
            with self.subTest(after=after), self.assertRaises(ValueError):
                self.check("coroutines", entries | {"AndroidManifest.xml": manifest.replace(before, after)})

    def test_resource_bytes_and_symbols_match_the_companion(self):
        entries = payload("compose")
        layout = "res/layout/compose_shelf.xml"
        with self.assertRaises(ValueError):
            self.check("compose", entries | {layout: entries[layout].replace(b"horizontal", b"vertical")})
        symbols = entries["R.txt"].splitlines(keepends=True)
        for changed in (symbols[1:], symbols + symbols[:1]):
            with self.subTest(symbols=changed), self.assertRaises(ValueError):
                self.check("compose", entries | {"R.txt": "".join(changed)})
        for module in ("compose", "coroutines"):
            entries = payload(module)
            with self.subTest(module=module), self.assertRaises(ValueError):
                self.check(module, entries | {"R.txt": entries["R.txt"] + "int id gallery 0x0\n"})

    def test_each_companion_requires_its_own_minimum_compile_minor_sdk(self):
        for module, wrong in (("coroutines", 1), ("compose", 0)):
            with self.subTest(module=module, minor=wrong), self.assertRaises(ValueError):
                self.check(module, payload(module) | {PROPERTIES: SETTINGS.format(minor=wrong)})

    def test_aar_settings_are_exact(self):
        entries = payload("coroutines")
        settings = entries[PROPERTIES]
        for changed in (
            settings.replace("Sdk=37", "Sdk=36"), settings.replace("false", "true"),
            settings.replace("minCompileMinorSdk=0\n", ""), settings + "extra=true\n",
            settings + "aarFormatVersion=1.0\n",
        ):
            with self.subTest(settings=changed), self.assertRaises(ValueError):
                self.check("coroutines", entries | {PROPERTIES: changed})
