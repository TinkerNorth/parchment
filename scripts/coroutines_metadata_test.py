"""Check the coroutines publication's Maven and Gradle metadata independently."""

from copy import deepcopy
from pathlib import Path
import tomllib

from verify_compose_consumer import VERSION, verify_coroutines_metadata
from verify_compose_consumer_test import KotlinMetadataFixture, pom_dependency


CATALOG = Path(__file__).resolve().parents[1] / "gradle/libs.versions.toml"
VERSIONS = tomllib.loads(CATALOG.read_text(encoding="utf-8"))["versions"]
API = [
    ("mobi.parchment", "parchment", VERSION),
    ("org.jetbrains.kotlinx", "kotlinx-coroutines-core", VERSIONS["coroutines"]),
    ("org.jetbrains.kotlin", "kotlin-stdlib", VERSIONS["coroutinesStdlib"]),
]
ANDROID = ("org.jetbrains.kotlinx", "kotlinx-coroutines-android", VERSIONS["coroutines"])


class CoroutinesMetadataTest(KotlinMetadataFixture):
    def setUp(self):
        self.write_publication("parchment-coroutines", "Parchment Coroutines", API, [ANDROID])

    def reject_variants(self, variants):
        self.write_module(variants)
        with self.assertRaises(ValueError):
            verify_coroutines_metadata(self.library)

    def test_valid_metadata_includes_android_only_at_runtime(self):
        verify_coroutines_metadata(self.library)

    def test_each_input_must_exist(self):
        for path in (self.pom, self.module, self.library, self.sources, self.javadoc):
            with self.subTest(file=path.name):
                original = path.read_bytes()
                path.unlink()
                try:
                    with self.assertRaises(FileNotFoundError):
                        verify_coroutines_metadata(self.library)
                finally:
                    path.write_bytes(original)

    def test_pom_identity_packaging_versions_and_scopes(self):
        core = pom_dependency(*API[0], "compile")
        android = pom_dependency(*ANDROID, "runtime")
        for old, new in (
            ("<name>Parchment Coroutines</name>", ""), ("<licenses>", "<licenses/><licenses>"),
            ("mobi.parchment", "wrong.group"), ("parchment-coroutines", "other"),
            (VERSION, "2.0"), ("<packaging>aar", "<packaging>jar"),
            (core, core.replace(VERSION, "")), (core, core + core),
            (core, core.replace("</dependency>", "<optional>true</optional></dependency>")),
            (core, core.replace("</dependency>", "<classifier>missing</classifier></dependency>")),
            (core, core.replace("</dependency>", "<scope>runtime</scope></dependency>")),
            (core, core.replace("compile", "runtime")), (android, android.replace("runtime", "compile")),
            (android, ""), (android, android.replace(ANDROID[2], "0.1")),
        ):
            with self.subTest(old=old, new=new), self.assertRaises(ValueError):
                self.pom.write_text(self.xml.replace(old, new, 1), encoding="utf-8")
                verify_coroutines_metadata(self.library)

    def test_module_identity(self):
        for key in self.component:
            with self.subTest(key=key), self.assertRaises(ValueError):
                self.write_module(self.variants, self.component | {key: "other"})
                verify_coroutines_metadata(self.library)

    def test_gradle_format_and_unique_variant_names(self):
        with self.subTest(version="unknown"), self.assertRaises(ValueError):
            self.write_module(self.variants, version="unknown")
            verify_coroutines_metadata(self.library)
        for name in ("", self.variants[0]["name"]):
            with self.subTest(name=name):
                variants = deepcopy(self.variants)
                variants[1]["name"] = name
                self.reject_variants(variants)

    def test_each_variant_is_required_once_with_the_right_attributes(self):
        for index, variant in enumerate(self.variants):
            with self.subTest(missing=index):
                self.reject_variants(self.variants[:index] + self.variants[index + 1:])
            with self.subTest(duplicate=index):
                self.reject_variants([*self.variants, variant])
            kind = "org.gradle.docstype" if index >= 2 else "org.gradle.libraryelements"
            for key in ("org.gradle.category", "org.gradle.usage", "org.gradle.dependency.bundling", kind):
                with self.subTest(index=index, key=key):
                    variants = deepcopy(self.variants)
                    variants[index]["attributes"][key] = "wrong"
                    self.reject_variants(variants)

    def test_dependencies_are_checked_per_variant(self):
        with self.subTest(scope="android on compile classpath"):
            variants = deepcopy(self.variants)
            variants[0]["dependencies"] = variants[1]["dependencies"]
            self.reject_variants(variants)
        for index in (0, 1):
            deps = self.variants[index]["dependencies"]
            stale = deps[0] | {"version": {"requires": "0.1"}}
            for changed in (deps[1:], [*deps, deps[0]], [stale, *deps[1:]]):
                with self.subTest(index=index, dependencies=changed):
                    variants = deepcopy(self.variants)
                    variants[index]["dependencies"] = changed
                    self.reject_variants(variants)

    def test_each_variant_identifies_the_exact_staged_file(self):
        for index, entry in enumerate(self.variants):
            for count in (0, 2):
                with self.subTest(index=index, files=count):
                    variants = deepcopy(self.variants)
                    variants[index]["files"] = entry["files"] * count
                    self.reject_variants(variants)
            for key, value in (("name", "wrong"), ("url", "other"), ("size", 0), ("sha256", "0" * 64)):
                with self.subTest(index=index, key=key):
                    variants = deepcopy(self.variants)
                    variants[index]["files"][0][key] = value
                    self.reject_variants(variants)
