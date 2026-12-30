import hashlib
from pathlib import Path
import tempfile
import unittest

from maven_inventory import inventory


class MavenInventoryTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.pom = self.root / "library.pom"
        self.pom.write_text(
            '<project xmlns="http://maven.apache.org/POM/4.0.0">'
            '<groupId>mobi.parchment</groupId><artifactId>parchment</artifactId>'
            '<version>2.3.0</version><packaging>aar</packaging>'
            '<licenses><license><name>Apache License 2.0</name></license></licenses></project>',
            encoding="utf-8",
        )
        self.aar = self.root / "library.aar"
        self.aar.write_bytes(b"contents")
        self.lock = self.root / "gradle.lockfile"
        self.lock.write_text("# Generated\nempty=releaseRuntimeClasspath\n", encoding="utf-8")

        self.plugin_pom = self.root / "parchment-layout-compiler-3.0.0.pom"
        self.plugin_pom.write_text(
            '<project xmlns="http://maven.apache.org/POM/4.0.0">'
            '<groupId>mobi.parchment</groupId><artifactId>parchment-layout-compiler</artifactId>'
            '<version>3.0.0</version>'
            '<licenses><license><name>The Apache Software License, Version 2.0</name></license></licenses></project>',
            encoding="utf-8",
        )
        self.plugin_jar = self.root / "parchment-layout-compiler-3.0.0.jar"
        self.plugin_jar.write_bytes(b"plugin-jar-bytes")
        self.plugin_lock = self.root / "plugin.gradle.lockfile"
        self.plugin_lock.write_text(
            "# Generated\n"
            "com.android.tools.build:gradle-api:9.5.3=compileClasspath\n"
            "empty=runtimeClasspath\n",
            encoding="utf-8",
        )
        self.marker_pom = self.root / "mobi.parchment.layout-compiler.gradle.plugin-3.0.0.pom"
        self.marker_pom.write_text(
            self._marker_pom_xml(),
            encoding="utf-8",
        )

    def _marker_pom_xml(
        self,
        *,
        group="mobi.parchment.layout-compiler",
        artifact="mobi.parchment.layout-compiler.gradle.plugin",
        version="3.0.0",
        packaging="pom",
        license_name="The Apache Software License, Version 2.0",
        deps=(("mobi.parchment", "parchment-layout-compiler", "3.0.0"),),
    ):
        dep_xml = "".join(
            f"<dependency><groupId>{g}</groupId><artifactId>{a}</artifactId><version>{v}</version></dependency>"
            for g, a, v in deps
        )
        lic_xml = f"<licenses><license><name>{license_name}</name></license></licenses>" if license_name else ""
        pkg_xml = f"<packaging>{packaging}</packaging>" if packaging else ""
        return (
            '<project xmlns="http://maven.apache.org/POM/4.0.0">'
            f"<groupId>{group}</groupId><artifactId>{artifact}</artifactId><version>{version}</version>"
            f"{pkg_xml}{lic_xml}<dependencies>{dep_xml}</dependencies></project>"
        )

    def test_names_and_hashes_the_maven_component_even_with_no_runtime_dependencies(self):
        components = inventory(self.pom, self.aar, self.lock)["components"]
        self.assertEqual(len(components), 1)
        library = components[0]
        self.assertEqual(library["purl"], "pkg:maven/mobi.parchment/parchment@2.3.0?type=aar")
        self.assertEqual(library["hashes"][0]["content"], hashlib.sha256(b"contents").hexdigest())
        self.assertEqual(library["licenses"][0]["license"]["name"], "Apache License 2.0")

    def test_platform_hashes_the_pom_without_a_runtime_classpath(self):
        bom = self.root / "parchment-bom-2.3.0.pom"
        bom.write_text(self.pom.read_text().replace(">parchment<", ">parchment-bom<").replace(">aar<", ">pom<"))
        (component,) = inventory(bom, bom, None)["components"]
        self.assertEqual(component["purl"], "pkg:maven/mobi.parchment/parchment-bom@2.3.0?type=pom")
        self.assertEqual(component["hashes"][0]["content"], hashlib.sha256(bom.read_bytes()).hexdigest())
        with self.assertRaisesRegex(ValueError, "lockfile"):
            inventory(bom, bom, self.lock)
        with self.assertRaisesRegex(ValueError, "lockfile"):
            inventory(self.pom, self.aar, None)
        with self.assertRaisesRegex(ValueError, "same POM"):
            inventory(bom, self.pom, None)

    def test_adds_only_packages_in_the_published_runtime_classpath(self):
        self.lock.write_text(
            "one:shipped:1=debugRuntimeClasspath,releaseRuntimeClasspath\n"
            "two:debug-only:2=debugRuntimeClasspath\nempty=\n",
            encoding="utf-8",
        )
        packages = inventory(self.pom, self.aar, self.lock)["components"]
        self.assertEqual([item["purl"] for item in packages[1:]], ["pkg:maven/one/shipped@1"])

    def test_jar_uses_canonical_purl_without_type_jar_and_reads_empty_runtime_classpath(self):
        components = inventory(self.plugin_pom, self.plugin_jar, self.plugin_lock)["components"]
        self.assertEqual(len(components), 1)
        plugin = components[0]
        self.assertEqual(plugin["purl"], "pkg:maven/mobi.parchment/parchment-layout-compiler@3.0.0")
        self.assertNotIn("?type=jar", plugin["purl"])
        self.assertEqual(plugin["hashes"][0]["content"], hashlib.sha256(b"plugin-jar-bytes").hexdigest())
        self.assertEqual(plugin["licenses"][0]["license"]["name"], "The Apache Software License, Version 2.0")

    def test_jar_handles_non_empty_runtime_classpath_and_ignores_compile_only_deps(self):
        self.plugin_lock.write_text(
            "com.android.tools.build:gradle-api:9.5.3=compileClasspath\n"
            "org.example:shipped:1.2.3=compileClasspath,runtimeClasspath\n"
            "empty=\n",
            encoding="utf-8",
        )
        components = inventory(self.plugin_pom, self.plugin_jar, self.plugin_lock)["components"]
        self.assertEqual(
            [item["purl"] for item in components],
            [
                "pkg:maven/mobi.parchment/parchment-layout-compiler@3.0.0",
                "pkg:maven/org.example/shipped@1.2.3",
            ],
        )

    def test_rejects_lockfile_missing_or_contradicting_runtime_configuration(self):
        self.plugin_lock.write_text(
            "com.android.tools.build:gradle-api:9.5.3=compileClasspath\nempty=\n",
            encoding="utf-8",
        )
        with self.assertRaisesRegex(ValueError, "does not lock runtimeClasspath"):
            inventory(self.plugin_pom, self.plugin_jar, self.plugin_lock)

        self.plugin_lock.write_text(
            "org.example:shipped:1.2.3=runtimeClasspath\nempty=runtimeClasspath\n",
            encoding="utf-8",
        )
        with self.assertRaisesRegex(ValueError, "empty=runtimeClasspath"):
            inventory(self.plugin_pom, self.plugin_jar, self.plugin_lock)

        self.lock.write_text("two:debug-only:2=debugRuntimeClasspath\nempty=\n", encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "does not lock releaseRuntimeClasspath"):
            inventory(self.pom, self.aar, self.lock)

    def test_marker_pom_emits_typed_pom_component_with_hash_and_license(self):
        components = inventory(
            self.plugin_pom, self.plugin_jar, self.plugin_lock, marker_pom_path=self.marker_pom
        )["components"]
        self.assertEqual(len(components), 2)
        self.assertEqual(components[0]["purl"], "pkg:maven/mobi.parchment/parchment-layout-compiler@3.0.0")
        marker = components[1]
        self.assertEqual(marker["group"], "mobi.parchment.layout-compiler")
        self.assertEqual(marker["name"], "mobi.parchment.layout-compiler.gradle.plugin")
        self.assertEqual(marker["version"], "3.0.0")
        self.assertEqual(
            marker["purl"],
            "pkg:maven/mobi.parchment.layout-compiler/mobi.parchment.layout-compiler.gradle.plugin@3.0.0?type=pom",
        )
        self.assertEqual(
            marker["hashes"][0]["content"],
            hashlib.sha256(self.marker_pom.read_bytes()).hexdigest(),
        )
        self.assertEqual(marker["licenses"][0]["license"]["name"], "The Apache Software License, Version 2.0")

    def test_rejects_invalid_or_mismatched_marker_pom_and_unsupported_artifact_types(self):
        cases = (
            ("wrong-packaging", dict(packaging="jar"), "packaging"),
            ("wrong-group", dict(group="mobi.parchment.other"), "coordinates"),
            ("wrong-artifact", dict(artifact="other.gradle.plugin"), "coordinates"),
            ("wrong-version", dict(version="3.0.1"), "coordinates"),
            ("missing-license", dict(license_name=""), "licenses"),
            ("mismatched-license", dict(license_name="MIT"), "licenses"),
            ("zero-deps", dict(deps=()), "exactly 1 dependency"),
            (
                "two-deps",
                dict(
                    deps=(
                        ("mobi.parchment", "parchment-layout-compiler", "3.0.0"),
                        ("org.example", "extra", "1.0.0"),
                    )
                ),
                "exactly 1 dependency",
            ),
            (
                "wrong-dep-version",
                dict(deps=(("mobi.parchment", "parchment-layout-compiler", "2.9.9"),)),
                "does not match plugin",
            ),
            (
                "wrong-dep-artifact",
                dict(deps=(("mobi.parchment", "parchment", "3.0.0"),)),
                "does not match plugin",
            ),
        )
        for label, kwargs, pattern in cases:
            with self.subTest(case=label):
                bad_marker = self.root / f"bad-{label}.pom"
                bad_marker.write_text(self._marker_pom_xml(**kwargs), encoding="utf-8")
                with self.assertRaisesRegex(ValueError, pattern):
                    inventory(self.plugin_pom, self.plugin_jar, self.plugin_lock, marker_pom_path=bad_marker)

        with self.assertRaisesRegex(ValueError, "--marker-pom"):
            inventory(self.pom, self.aar, self.lock, marker_pom_path=self.marker_pom)

        weird = self.root / "plugin.zip"
        weird.write_bytes(b"zip")
        with self.assertRaisesRegex(ValueError, "Unsupported"):
            inventory(self.plugin_pom, weird, self.plugin_lock)
