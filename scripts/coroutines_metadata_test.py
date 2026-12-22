"""Check the private coroutines publication's Maven and Gradle metadata independently."""

from copy import deepcopy
import hashlib
import json
from pathlib import Path
import tempfile
import tomllib
import unittest

from verify_compose_consumer import VERSION, verify_coroutines_metadata


CATALOG = Path(__file__).resolve().parents[1] / "examples/compose/gradle/libs.versions.toml"
VERSIONS = tomllib.loads(CATALOG.read_text(encoding="utf-8"))["versions"]
COMPONENT = {"group": "mobi.parchment", "module": "parchment-coroutines", "version": VERSION}
API = [
    ("mobi.parchment", "parchment", VERSION),
    ("org.jetbrains.kotlinx", "kotlinx-coroutines-core", VERSIONS["coroutines"]),
    ("org.jetbrains.kotlin", "kotlin-stdlib", VERSIONS["coroutinesStdlib"]),
]
ANDROID = ("org.jetbrains.kotlinx", "kotlinx-coroutines-android", VERSIONS["coroutines"])


def pom_dependency(group, artifact, version, scope):
    return (
        f"<dependency><groupId>{group}</groupId><artifactId>{artifact}</artifactId>"
        f"<version>{version}</version><scope>{scope}</scope></dependency>"
    )


def variant(kind, usage, artifact, dependencies=()):
    attributes = {"org.gradle.usage": usage, "org.gradle.dependency.bundling": "external"}
    if kind == "Source":
        attributes.update({"org.gradle.category": "documentation", "org.gradle.docstype": "sources"})
    else:
        attributes.update({"org.gradle.category": "library", "org.gradle.libraryelements": "aar"})
    entry = {
        "name": f"releaseVariantRelease{kind}Publication",
        "attributes": attributes,
        "files": [{
            "name": artifact.name, "url": artifact.name, "size": artifact.stat().st_size,
            "sha256": hashlib.sha256(artifact.read_bytes()).hexdigest(),
        }],
    }
    if dependencies:
        entry["dependencies"] = [
            {"group": group, "module": module, "version": {"requires": version}}
            for group, module, version in dependencies
        ]
    return entry


class CoroutinesMetadataTest(unittest.TestCase):
    def setUp(self):
        root = Path(self.enterContext(tempfile.TemporaryDirectory()))
        self.library = root / f"parchment-coroutines-{VERSION}.aar"
        self.sources = root / f"parchment-coroutines-{VERSION}-sources.jar"
        self.library.write_bytes(b"compiled")
        self.sources.write_bytes(b"sources")
        self.pom = self.library.with_suffix(".pom")
        self.module = self.library.with_suffix(".module")
        compile_deps = "".join(pom_dependency(*dep, "compile") for dep in API)
        self.xml = (
            '<project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion>'
            '<groupId>mobi.parchment</groupId><artifactId>parchment-coroutines</artifactId>'
            f'<version>{VERSION}</version><packaging>aar</packaging><dependencies>'
            f'{compile_deps}{pom_dependency(*ANDROID, "runtime")}</dependencies></project>'
        )
        self.pom.write_text(self.xml, encoding="utf-8")
        self.variants = [
            variant("Api", "java-api", self.library, API),
            variant("Runtime", "java-runtime", self.library, [ANDROID, *API]),
            variant("Source", "java-runtime", self.sources),
        ]
        self.write_module(self.variants)

    def write_module(self, variants, component=COMPONENT, version="1.1"):
        data = {"formatVersion": version, "component": component, "variants": variants}
        self.module.write_text(json.dumps(data), encoding="utf-8")

    def reject_variants(self, variants):
        self.write_module(variants)
        with self.assertRaises(ValueError):
            verify_coroutines_metadata(self.library)

    def test_valid_metadata_includes_android_only_at_runtime(self):
        verify_coroutines_metadata(self.library)

    def test_each_input_must_exist(self):
        for path in (self.pom, self.module, self.library, self.sources):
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
        for key in COMPONENT:
            with self.subTest(key=key), self.assertRaises(ValueError):
                self.write_module(self.variants, COMPONENT | {key: "other"})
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
            kind = "org.gradle.docstype" if index == 2 else "org.gradle.libraryelements"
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
