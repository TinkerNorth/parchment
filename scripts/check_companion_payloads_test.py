"""Check the release AAR boundaries of both Kotlin companions without running Gradle."""

import io
from pathlib import Path
import struct
import tempfile
import unittest
from zipfile import ZipFile

from check_companion_payloads import REQUIRED_PUBLIC_CLASSES, verify_payload, verify_profile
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


def _class_bytes_with_methods(internal_name, access_flags, methods=(("<init>", "()V"),)):
    pool = []

    def add_utf8(text):
        raw = text.encode("utf-8")
        pool.append(struct.pack(">BH", 1, len(raw)) + raw)
        return len(pool)

    def add_class(name):
        pool.append(struct.pack(">BH", 7, add_utf8(name)))
        return len(pool)

    this_idx = add_class(internal_name)
    super_idx = add_class("java/lang/Object")
    encoded_methods = bytearray()
    for method_name, method_desc in methods:
        encoded_methods.extend(
            struct.pack(">HHHH", 0x0001, add_utf8(method_name), add_utf8(method_desc), 0)
        )

    out = bytearray(struct.pack(">IHHH", 0xCAFEBABE, 0, 61, len(pool) + 1))
    for entry in pool:
        out.extend(entry)
    out.extend(struct.pack(">HHHH", access_flags, this_idx, super_idx, 0))
    out.extend(struct.pack(">H", 0))  # fields
    out.extend(struct.pack(">H", len(methods)))
    out.extend(encoded_methods)
    out.extend(struct.pack(">H", 0))  # class attrs
    return bytes(out)


def classes(module, method_overrides=None):
    names = [f"{owner}.class" for owner in sorted(REQUIRED_PUBLIC_CLASSES[module])]
    overrides = method_overrides or {}
    entries = {
        name: _class_bytes_with_methods(
            name.removesuffix(".class"),
            0x21,
            overrides.get(name, (("<init>", "()V"),)),
        )
        for name in names
    }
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
    consumer_rules = ROOT / module / "consumer-rules.pro"
    if consumer_rules.is_file():
        entries["proguard.txt"] = consumer_rules.read_bytes()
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

    def test_jar_rejects_foreign_forbidden_test_classes_and_non_class_files(self):
        entries = payload("coroutines")
        jar = classes("coroutines")
        for owner in (
            "other/Foreign",
            "mobi/parchment/compose/LeakedCompose",
            "mobi/parchment/coroutines/ViewportTest",
            "mobi/parchment/coroutines/ScrollProbe",
            "mobi/parchment/coroutines/R",
            "mobi/parchment/coroutines/BuildConfig",
            "mobi/parchment/coroutines/test/Helper",
        ):
            changed = jar | {owner + ".class": _class_bytes(owner, 0x21)}
            with self.subTest(owner=owner), self.assertRaises(ValueError):
                self.check("coroutines", entries | {"classes.jar": archive(changed)})
        # Compose must also reject compose-native and example/gallery leaks.
        compose_entries = payload("compose")
        compose_jar = classes("compose")
        for owner in (
            "mobi/parchment/compose/lazy/ParchmentState",
            "mobi/parchment/compose/GalleryKt",
            "mobi/parchment/compose/ShelfConsumerActivity",
            "mobi/parchment/compose/LazyMosaicKt",
        ):
            changed = compose_jar | {owner + ".class": _class_bytes(owner, 0x21)}
            with self.subTest(compose_leak=owner), self.assertRaises(ValueError):
                self.check("compose", compose_entries | {"classes.jar": archive(changed)})
        # Benign new synthetic lambda or helper inside the companion's own package passes!
        benign = "mobi/parchment/coroutines/ScrollAwaitKt$newHelper$1"
        self.check("coroutines", entries | {"classes.jar": archive(jar | {benign + ".class": _class_bytes(benign, 0x21)})})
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

    def _valid_lint_jar(self, *, registry="mobi.parchment.lint.ParchmentIssueRegistry", extra_entries=None):
        entries = {
            "META-INF/services/com.android.tools.lint.client.api.IssueRegistry": f"{registry}\n",
            f"{registry.replace('.', '/')}.class": _class_bytes(registry.replace(".", "/"), 0x21),
        }
        if extra_entries:
            entries.update(extra_entries)
        return archive(entries)

    def test_optional_proguard_profiles_and_lint_jar_pass_when_valid(self):
        for module, sample_class in (
            ("compose", "Lmobi/parchment/compose/ParchmentShelfKt;"),
            ("coroutines", "Lmobi/parchment/coroutines/ScrollAwaitKt;"),
        ):
            with self.subTest(module=module):
                consumer_rules = ROOT / module / "consumer-rules.pro"
                proguard_rules = (
                    consumer_rules.read_bytes()
                    if consumer_rules.is_file()
                    else b"# Consumer keep rules\n-keep class mobi.parchment.** { *; }\n"
                )
                entries = payload(module) | {
                    "proguard.txt": proguard_rules,
                    "baseline-prof.txt": f"# Baseline rules\n{sample_class}\nHSPLmobi/parchment/**;->*(**)V\n",
                    "startup-prof.txt": f"{sample_class}\n",
                    "lint.jar": self._valid_lint_jar(),
                }
                self.check(module, entries)

    def test_invalid_proguard_rules_fail(self):
        for bad in (b"", b"   \n\t\n", b"# comment only\n", b"not a proguard option\n", b"\xff\xfe", b"-keep\x00bad"):
            with self.subTest(bad=bad), self.assertRaises(ValueError):
                self.check("coroutines", payload("coroutines") | {"proguard.txt": bad})

    def test_invalid_baseline_or_startup_profiles_fail(self):
        bad_profiles = (
            b"",
            b"# comments only\n",
            b"not-valid-hrf\n",
            b"HSPLmobi/parchment/coroutines/ScrollAwaitKt;\n",  # flags on class rule
            b"Lmobi/parchment/coroutines/ScrollAwaitKt;->run()V\n",  # missing flags on method rule
            b"Landroidx/core/Widget;\n",  # leaked external package
            b"Lmobi/parchment/coroutines/DeletedClassKt;\n",  # stale class absent from classes.jar
            b"HSPLmobi/parchment/coroutines/ScrollAwaitKt;->missingMethod()V\n",  # dead method rule
            b"\xff\xfe",  # invalid UTF-8
        )
        for filename in ("baseline-prof.txt", "startup-prof.txt"):
            for bad in bad_profiles:
                with self.subTest(filename=filename, bad=bad), self.assertRaises(ValueError):
                    self.check("coroutines", payload("coroutines") | {filename: bad})

    def test_profile_method_rules_are_bytecode_verified_in_payload(self):
        target_class = "mobi/parchment/coroutines/ScrollAwaitKt.class"
        jar_with_mangled = archive(
            classes(
                "coroutines",
                method_overrides={
                    target_class: (
                        ("<init>", "()V"),
                        (
                            "measure-0kLqBqw",
                            "(Landroidx/compose/foundation/lazy/layout/LazyLayoutMeasureScope;J)"
                            "Landroidx/compose/ui/layout/MeasureResult;",
                        ),
                    ),
                },
            )
        )
        base = payload("coroutines") | {"classes.jar": jar_with_mangled}

        # Exact mangled method and ** wildcard pass.
        self.check(
            "coroutines",
            base
            | {
                "baseline-prof.txt": (
                    "Lmobi/parchment/coroutines/ScrollAwaitKt;\n"
                    "HSPLmobi/parchment/coroutines/ScrollAwaitKt;->measure-0kLqBqw(**)"
                    "Landroidx/compose/ui/layout/MeasureResult;\n"
                    "HSPLmobi/parchment/coroutines/**;->*(**)V\n"
                ),
            },
        )

        # Dead unmangled method, wrong return type, and unmatched wildcard method all FAIL.
        bad_rules = (
            (
                "dead-unmangled",
                "HSPLmobi/parchment/coroutines/ScrollAwaitKt;->measure(**)"
                "Landroidx/compose/ui/layout/MeasureResult;\n",
            ),
            (
                "wrong-return",
                "HSPLmobi/parchment/coroutines/ScrollAwaitKt;->measure-0kLqBqw(**)V\n",
            ),
            (
                "unmatched-wildcard",
                "HSPLmobi/parchment/coroutines/**;->*(**)F\n",
            ),
        )
        for label, bad_rule in bad_rules:
            with self.subTest(case=label), self.assertRaisesRegex(ValueError, "Unmatched HRF method rule"):
                self.check("coroutines", base | {"baseline-prof.txt": bad_rule})

        # 4-argument verify_profile (without class_methods) remains backward compatible and validates wildcards.
        known = frozenset({"mobi/parchment/coroutines/ScrollAwaitKt"})
        verify_profile(
            b"Lmobi/parchment/coroutines/ScrollAwaitKt;\nHSPLmobi/parchment/coroutines/**;->*(**)V\n",
            "baseline-prof.txt",
            "coroutines",
            known,
        )
        with self.assertRaisesRegex(ValueError, "matched zero classes"):
            verify_profile(
                b"Lmobi/parchment/missing/**;\n",
                "baseline-prof.txt",
                "coroutines",
                known,
            )

    def test_invalid_lint_jar_fails(self):
        service = "META-INF/services/com.android.tools.lint.client.api.IssueRegistry"
        bad_jars = (
            ("not-a-zip", b"not a zip file"),
            ("missing-service", archive({"mobi/parchment/lint/Check.class": _class_bytes("mobi/parchment/lint/Check", 0x21)})),
            ("empty-service", archive({service: "\n# comment\n"})),
            ("missing-registry-class", archive({service: "mobi.parchment.lint.MissingRegistry\n"})),
            ("corrupt-class-magic", archive({service: "mobi.parchment.lint.Reg\n", "mobi/parchment/lint/Reg.class": b"BAD!"})),
            (
                "bundled-kotlin-stdlib",
                self._valid_lint_jar(extra_entries={"kotlin/Unit.class": _class_bytes("kotlin/Unit", 0x21)}),
            ),
        )
        for label, bad_jar in bad_jars:
            with self.subTest(label=label), self.assertRaises(ValueError):
                self.check("compose", payload("compose") | {"lint.jar": bad_jar})

    def test_stray_unrecognized_entry_still_fails_with_valid_extras(self):
        entries = payload("compose")
        entries.setdefault("proguard.txt", b"-keep class mobi.parchment.compose.** { *; }\n")
        with self.assertRaises(ValueError):
            self.check("compose", entries | {"stray.txt": b"unexpected"})

    def test_checkout_consumer_rules_make_proguard_required_and_exact(self):
        from unittest.mock import patch

        fake_root = self.root / "fake-checkout"
        rules = b"-keep class mobi.parchment.coroutines.** { *; }\n"
        (fake_root / "coroutines").mkdir(parents=True)
        (fake_root / "coroutines/consumer-rules.pro").write_bytes(rules)
        base_entries = {k: v for k, v in payload("coroutines").items() if k != "proguard.txt"}
        with patch("check_companion_payloads.ROOT", fake_root):
            # Missing proguard.txt now fails when consumer-rules.pro exists in checkout.
            with self.assertRaises(ValueError):
                self.check("coroutines", base_entries)
            # Drifted proguard.txt fails.
            with self.assertRaisesRegex(ValueError, "ProGuard"):
                self.check("coroutines", base_entries | {"proguard.txt": rules + b"# drift\n"})
            # Exact match passes.
            self.check("coroutines", base_entries | {"proguard.txt": rules})
