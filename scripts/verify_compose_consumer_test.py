"""Check that consumer verification catches missing, swapped, and stale artifacts."""

from copy import deepcopy
import hashlib
import io
import json
from pathlib import Path
import tempfile
import tomllib
import unittest
from unittest.mock import call, patch
from zipfile import ZipFile

from verify_compose_consumer import (
    VERSION,
    consume,
    consume_apk,
    main,
    stage,
    verify_compose_metadata,
    verify_inputs,
)


class ComposeInputsTest(unittest.TestCase):
    def setUp(self):
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.root = Path(scratch.name)
        self.staged = {}
        for module in ("parchment", "parchment-compose"):
            archive = self.root / (module + ".aar")
            archive.write_bytes(module.encode())
            self.staged[module] = archive
        self.lines = []
        for scope in ("releaseCompileClasspath", "releaseRuntimeClasspath"):
            for module, archive in self.staged.items():
                self.lines.append(f"{scope}\tmobi.parchment\t{module}\t{VERSION}\t{archive}")
            self.lines.append(f"{scope}\tandroidx.compose.ui\tui-android\t1\tunused")
            self.lines.append(f"{scope}\tandroidx.compose.runtime\truntime-android\t1\tunused")
        self.lines.append("releaseRuntimeClasspath\tandroidx.compose.runtime\truntime-saveable-android\t1\tunused")

    def test_fresh_inputs_resolve_both_staged_artifacts(self):
        verify_inputs(self.lines, self.staged)

    @patch.dict("os.environ", {"ORG_GRADLE_PROJECT_pomOnly": "false"})
    @patch("verify_compose_consumer.gradle", side_effect=InterruptedError)
    def test_readers_receive_only_the_requested_metadata_and_exact_aars(self, gradle):
        for archive in self.staged.values():
            for suffix in (".module", ".pom"):
                archive.with_suffix(suffix).write_bytes((archive.stem + suffix).encode())
        for mode, suffix in (("metadata", ".module"), ("pom", ".pom")):
            project = self.root / mode
            with self.subTest(mode=mode):
                with self.assertRaises(InterruptedError):
                    consume(project, self.staged, True, mode)
                gradle.assert_called_with(project, True, "recordInputs", "assembleRelease")
                for name, archive in self.staged.items():
                    directory = project / "consumer-maven/mobi/parchment" / name / VERSION
                    expected = (archive, archive.with_suffix(suffix))
                    self.assertEqual(
                        {p.name: p.read_bytes() for p in directory.glob("*")},
                        {p.name: p.read_bytes() for p in expected},
                    )

    @patch("verify_compose_consumer.gradle")
    def test_missing_metadata_cannot_fall_back_to_the_other_format(self, gradle):
        for mode, other in (("metadata", ".pom"), ("pom", ".module")):
            with self.subTest(mode=mode):
                for archive in self.staged.values():
                    archive.with_suffix(other).write_bytes(b"available")
                with self.assertRaisesRegex(FileNotFoundError, "parchment"):
                    consume(self.root / mode, self.staged, True, mode)
                for archive in self.staged.values():
                    archive.with_suffix(other).unlink()
        gradle.assert_not_called()

    @patch("verify_compose_consumer.gradle")
    def test_unknown_or_mismatched_reader_mode_cannot_run_gradle(self, gradle):
        for directory, mode in (("unknown", "unknown"), ("pom", "metadata"), ("metadata", "pom")):
            with self.subTest(directory=directory, mode=mode), self.assertRaisesRegex(ValueError, "mode"):
                consume(self.root / directory, self.staged, True, mode)
        gradle.assert_not_called()

    @patch("verify_compose_consumer.gradle", side_effect=InterruptedError)
    def test_coroutines_projects_only_see_the_requested_module_and_format(self, gradle):
        staged = {"parchment": self.staged["parchment"], "parchment-coroutines": self.root / "coroutines.aar"}
        for archive in staged.values():
            for suffix in (".aar", ".module", ".pom"):
                archive.with_suffix(suffix).write_bytes((archive.stem + suffix).encode())
        for compiler in ("bundled", "current"):
            for mode, suffix in (("metadata", ".module"), ("pom", ".pom")):
                project = self.root / compiler / mode
                with self.subTest(compiler=compiler, mode=mode), self.assertRaises(InterruptedError):
                    consume(project, staged, True, mode, compiler)
                gradle.assert_called_with(project, True, "recordInputs", "assembleRelease")
                repository = project / "consumer-maven/mobi/parchment"
                self.assertEqual({path.name for path in repository.iterdir()}, staged.keys())
                for name, archive in staged.items():
                    directory = repository / name / VERSION
                    self.assertEqual(
                        {p.name: p.read_bytes() for p in directory.iterdir()},
                        {p.name: p.read_bytes() for p in (archive, archive.with_suffix(suffix))},
                    )

    @patch("verify_compose_consumer.gradle")
    def test_wrong_compiler_directory_or_compose_artifact_fails_before_gradle(self, gradle):
        staged = {"parchment": self.staged["parchment"], "parchment-coroutines": self.root / "coroutines.aar"}
        for folder, compiler in (("bundled", "other"), ("bundled", "current")):
            with self.subTest(folder=folder, compiler=compiler), self.assertRaisesRegex(ValueError, "compiler"):
                consume(self.root / folder / "metadata", staged, True, "metadata", compiler)
        with self.assertRaisesRegex(ValueError, "artifacts"):
            consume(self.root / "current/metadata", self.staged, True, "metadata", "current")
        gradle.assert_not_called()

    def test_missing_duplicate_wrong_version_and_foreign_inputs_fail(self):
        for index, line in enumerate(self.lines):
            with self.subTest(missing=line), self.assertRaises(ValueError):
                verify_inputs(self.lines[:index] + self.lines[index + 1:], self.staged)
        first = self.lines[0]
        for bad in (first.replace(VERSION, "older"), first.replace("parchment\t", "other\t")):
            with self.subTest(changed=bad), self.assertRaises(ValueError):
                verify_inputs([bad] + self.lines[1:], self.staged)
        with self.assertRaises(ValueError):
            verify_inputs(self.lines + [first], self.staged)

    def test_unrequested_recycler_dependency_fails(self):
        for scope in ("releaseCompileClasspath", "releaseRuntimeClasspath"):
            row = f"{scope}\tandroidx.recyclerview\trecyclerview\t1\tunused"
            with self.subTest(scope=scope), self.assertRaisesRegex(ValueError, "RecyclerView"):
                verify_inputs(self.lines + [row], self.staged)

    def test_example_and_test_dependencies_fail_in_both_scopes(self):
        extras = (
            ("androidx.paging", "paging-common-android", "Paging"),
            ("androidx.compose.foundation", "foundation", "Foundation"),
            ("androidx.compose.foundation", "foundation-android", "Foundation"),
        )
        for scope in ("releaseCompileClasspath", "releaseRuntimeClasspath"):
            for group, name, label in extras:
                row = f"{scope}\t{group}\t{name}\t1\tunused"
                with self.subTest(scope=scope, name=name), self.assertRaisesRegex(ValueError, label):
                    verify_inputs(self.lines + [row], self.staged)

    def test_layout_primitives_do_not_imply_full_foundation(self):
        row = "releaseRuntimeClasspath\tandroidx.compose.foundation\tfoundation-layout-android\t1\tunused"
        verify_inputs(self.lines + [row], self.staged)

    def test_changed_bytes_fail_even_at_matching_coordinates(self):
        wrong = self.root / "wrong.aar"
        wrong.write_bytes(b"another release")
        first = self.lines[0].replace(str(self.staged["parchment"]), str(wrong))
        with self.assertRaisesRegex(ValueError, "bytes"):
            verify_inputs([first] + self.lines[1:], self.staged)


class StagedArchivesTest(unittest.TestCase):
    def test_each_staged_companion_must_match_the_release_output(self):
        root = Path(self.enterContext(tempfile.TemporaryDirectory()))
        self.enterContext(patch("verify_compose_consumer.ROOT", root))
        mocks = {}
        for function in (
            "gradle", "verify_payload", "verify_library", "verify_compose_metadata",
            "verify_coroutines", "verify_coroutines_metadata",
        ):
            mocks[function] = self.enterContext(patch(f"verify_compose_consumer.{function}"))
        repository = root / "repository"
        for module in ("compose", "coroutines"):
            name = f"parchment-{module}"
            output = root / module / "build/outputs/aar" / f"{name}-release.aar"
            staged = repository / "mobi/parchment" / name / VERSION / f"{name}-{VERSION}.aar"
            for path in (output, staged):
                path.parent.mkdir(parents=True)
                path.write_bytes(name.encode())
        artifacts = stage(repository, True)
        flags = (f"-Dmaven.repo.local={repository}", f"-PVERSION_NAME={VERSION}")
        self.assertEqual(
            mocks["gradle"].call_args_list,
            [
                call(root, True, *flags, ":library:publishToMavenLocal"),
                call(
                    root / "examples/compose",
                    True,
                    *flags,
                    ":parchment-compose:publishToMavenLocal",
                    ":parchment-coroutines:publishToMavenLocal",
                ),
            ],
        )
        mocks["verify_compose_metadata"].assert_called_once_with(artifacts["parchment-compose"])
        mocks["verify_coroutines_metadata"].assert_called_once_with(artifacts["parchment-coroutines"])
        for module in ("compose", "coroutines"):
            name = f"parchment-{module}"
            artifacts[name].write_bytes(b"wrong release")
            with self.subTest(module=module), self.assertRaisesRegex(ValueError, module):
                stage(repository, True)
            artifacts[name].write_bytes(name.encode())


class ArchiveFixture(unittest.TestCase):
    def setUp(self):
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.root = Path(scratch.name)
        self.library = self.root / "test.aar"
        self.layouts = set()

    def write_aar(self, names, omit_layout=None):
        output = io.BytesIO()
        with ZipFile(output, "w") as jar:
            for name in names:
                jar.writestr(name, b"fixture")
        with ZipFile(self.library, "w") as aar:
            aar.writestr("classes.jar", output.getvalue())
            for layout in self.layouts - {omit_layout}:
                aar.writestr(layout, b"layout")

    def write_sources(self, entries, manifest=b"Manifest-Version: 1.0\n"):
        with ZipFile(self.root / "test-sources.jar", "w") as jar:
            jar.writestr("META-INF/MANIFEST.MF", manifest)
            for name, content in entries:
                jar.writestr(name, content)


def pom_dependency(group, artifact, version, scope):
    version_tag = "" if version is None else f"<version>{version}</version>"
    return (
        f"<dependency><groupId>{group}</groupId><artifactId>{artifact}</artifactId>"
        f"{version_tag}<scope>{scope}</scope></dependency>"
    )


class KotlinMetadataFixture(unittest.TestCase):
    def write_publication(self, artifact, name, api, runtime, *, bom=None, version=VERSION):
        root = Path(self.enterContext(tempfile.TemporaryDirectory()))
        self.library = root / f"{artifact}-{version}.aar"
        self.sources = root / f"{artifact}-{version}-sources.jar"
        self.javadoc = root / f"{artifact}-{version}-javadoc.jar"
        self.library.write_bytes(b"compiled")
        self.sources.write_bytes(b"sources")
        with ZipFile(self.javadoc, "w") as docs:
            docs.writestr("index.html", f"<html><title>{artifact}</title></html>")
        self.pom = self.library.with_suffix(".pom")
        self.module = self.library.with_suffix(".module")
        self.component = {
            "group": "mobi.parchment",
            "module": artifact,
            "version": version,
            "attributes": {"org.gradle.status": "release"},
        }
        compile_deps = "".join(pom_dependency(*dep, "compile") for dep in api)
        runtime_deps = "".join(pom_dependency(*dep, "runtime") for dep in runtime)
        management = "" if bom is None else (
            "<dependencyManagement><dependencies><dependency>"
            "<groupId>androidx.compose</groupId><artifactId>compose-bom</artifactId>"
            f"<version>{bom}</version><type>pom</type><scope>import</scope>"
            "</dependency></dependencies></dependencyManagement>"
        )
        self.xml = (
            '<project xmlns="http://maven.apache.org/POM/4.0.0">'
            "<!-- do_not_remove: published-with-gradle-metadata -->"
            "<modelVersion>4.0.0</modelVersion>"
            f"<groupId>mobi.parchment</groupId><artifactId>{artifact}</artifactId>"
            f"<version>{version}</version><packaging>aar</packaging>"
            f"<name>{name}</name><description>{name} for Android</description>"
            "<url>https://github.com/TinkerNorth/parchment</url><inceptionYear>2014</inceptionYear>"
            "<licenses><license><name>The Apache Software License, Version 2.0</name>"
            "<url>https://www.apache.org/licenses/LICENSE-2.0.txt</url>"
            "<distribution>repo</distribution></license></licenses>"
            "<developers><developer><id>emir-hasanbegovic</id><name>Emir Hasanbegovic</name>"
            "<url>https://github.com/emir-hasanbegovic</url></developer></developers>"
            "<scm><connection>scm:git:git://github.com/TinkerNorth/parchment.git</connection>"
            "<developerConnection>scm:git:ssh://git@github.com/TinkerNorth/parchment.git</developerConnection>"
            "<url>https://github.com/TinkerNorth/parchment</url></scm>"
            f"{management}<dependencies>{compile_deps}{runtime_deps}</dependencies></project>"
        )
        self.pom.write_text(self.xml, encoding="utf-8")

        def entry(group, module, required):
            result = {"group": group, "module": module}
            if required is not None:
                result["version"] = {"requires": required}
            return result

        api_entries = [entry(*dep) for dep in api]
        if bom is not None:
            api_entries.insert(
                1,
                {
                    "group": "androidx.compose",
                    "module": "compose-bom",
                    "version": {"requires": bom},
                    "attributes": {"org.gradle.category": "platform"},
                },
            )
        runtime_entries = [entry(*dep) for dep in runtime] + api_entries
        self.variants = [
            self._variant("Api", "java-api", self.library, api_entries),
            self._variant("Runtime", "java-runtime", self.library, runtime_entries),
            self._variant("Source", "java-runtime", self.sources),
            self._variant("Javadoc", "java-runtime", self.javadoc),
        ]
        self.write_module(self.variants)

    def _variant(self, kind, usage, artifact, dependencies=()):
        attributes = {"org.gradle.usage": usage, "org.gradle.dependency.bundling": "external"}
        if kind in ("Source", "Javadoc"):
            attributes.update(
                {
                    "org.gradle.category": "documentation",
                    "org.gradle.docstype": "sources" if kind == "Source" else "javadoc",
                }
            )
        else:
            attributes.update({"org.gradle.category": "library", "org.gradle.libraryelements": "aar"})
        entry = {
            "name": "releaseJavadocElements" if kind == "Javadoc" else f"releaseVariantRelease{kind}Publication",
            "attributes": attributes,
            "files": [
                {
                    "name": artifact.name,
                    "url": artifact.name,
                    "size": artifact.stat().st_size,
                    "sha256": hashlib.sha256(artifact.read_bytes()).hexdigest(),
                    "sha512": hashlib.sha512(artifact.read_bytes()).hexdigest(),
                }
            ],
        }
        if dependencies:
            entry["dependencies"] = deepcopy(dependencies)
        return entry

    def write_module(self, variants, component=None, version="1.1"):
        data = {
            "formatVersion": version,
            "component": self.component if component is None else component,
            "variants": variants,
        }
        self.module.write_text(json.dumps(data), encoding="utf-8")


class ComposeMetadataTest(KotlinMetadataFixture):
    def setUp(self):
        catalog = Path(__file__).resolve().parents[1] / "gradle/libs.versions.toml"
        self.versions = tomllib.loads(catalog.read_text(encoding="utf-8"))["versions"]
        self.write_publication(
            "parchment-compose",
            "Parchment Compose",
            [
                ("mobi.parchment", "parchment", VERSION),
                ("androidx.compose.runtime", "runtime", None),
                ("androidx.compose.ui", "ui", None),
                ("org.jetbrains.kotlin", "kotlin-stdlib", self.versions["kotlin"]),
            ],
            [
                ("androidx.compose.runtime", "runtime-saveable", None),
                ("androidx.core", "core", self.versions["androidxCore"]),
                ("androidx.customview", "customview-poolingcontainer", self.versions["poolingContainer"]),
            ],
            bom=self.versions["composeBom"],
        )

    def reject_variants(self, variants, pattern=None):
        self.write_module(variants)
        if pattern is None:
            with self.assertRaises(ValueError):
                verify_compose_metadata(self.library)
        else:
            with self.assertRaisesRegex(ValueError, pattern):
                verify_compose_metadata(self.library)

    def test_valid_compose_metadata_passes(self):
        verify_compose_metadata(self.library)

    def test_all_publication_files_are_required(self):
        for path in (self.pom, self.module, self.library, self.sources, self.javadoc):
            with self.subTest(file=path.name):
                original = path.read_bytes()
                path.unlink()
                try:
                    with self.assertRaises(FileNotFoundError):
                        verify_compose_metadata(self.library)
                finally:
                    path.write_bytes(original)

    def test_central_pom_fields_and_gradle_marker_are_required(self):
        for old, new in (
            ("<!-- do_not_remove: published-with-gradle-metadata -->", ""),
            ("<modelVersion>4.0.0", "<modelVersion>4.0.1"),
            ("<name>Parchment Compose", "<name>Parchment Coroutines"),
            ("<description>Parchment Compose for Android</description>", "<description/>"),
            ("</description>", "<other/></description>"),
            ("https://github.com/TinkerNorth/parchment", "https://example.org"),
            ("<inceptionYear>2014</inceptionYear>", ""),
            ("The Apache Software License, Version 2.0", "wrong license"),
            ("<distribution>repo</distribution>", ""),
            ("<id>emir-hasanbegovic</id>", "<id/>"),
            ("<name>Emir Hasanbegovic</name>", "<name/>"),
            ("<url>https://github.com/emir-hasanbegovic</url>", ""),
            ("<developerConnection>", "<url>extra</url><developerConnection>"),
            ("scm:git:ssh:", "scm:wrong:"),
            ("</project>", "<profiles/></project>"),
        ):
            with self.subTest(old=old), self.assertRaises(ValueError):
                self.assertIn(old, self.xml)
                self.pom.write_text(self.xml.replace(old, new, 1), encoding="utf-8")
                verify_compose_metadata(self.library)

    def test_javadoc_requires_real_html_even_when_the_metadata_digest_matches(self):
        for content in (b"", b"<html><title>parchment-coroutines</title></html>"):
            with self.subTest(content=content):
                with ZipFile(self.javadoc, "w") as docs:
                    docs.writestr("index.html", content)
                self.variants[3] = self._variant("Javadoc", "java-runtime", self.javadoc)
                self.reject_variants(self.variants, "index.html")

    def test_rejects_ambiguous_or_redirected_module_metadata(self):
        for field in ("available-at", "dependencyConstraints", "capabilities"):
            with self.subTest(field=field):
                variants = deepcopy(self.variants)
                variants[0][field] = [{"group": "elsewhere"}]
                self.reject_variants(variants)
        self.write_module(self.variants)
        with self.assertRaises(ValueError):
            self.module.write_text(
                self.module.read_text(encoding="utf-8").replace(
                    '"formatVersion":',
                    '"formatVersion": "invalid", "formatVersion":',
                    1,
                ),
                encoding="utf-8",
            )
            verify_compose_metadata(self.library)

    def test_pom_coordinates_packaging_bom_and_dependency_scopes(self):
        saveable = (
            "<dependency><groupId>androidx.compose.runtime</groupId>"
            "<artifactId>runtime-saveable</artifactId><scope>runtime</scope></dependency>"
        )
        runtime_dep = (
            "<dependency><groupId>androidx.compose.runtime</groupId>"
            "<artifactId>runtime</artifactId><scope>compile</scope></dependency>"
        )
        for old, new in (
            ("mobi.parchment", "wrong.group"),
            ("parchment-compose", "other"),
            (f"<version>{VERSION}</version><packaging>", "<version>9.9.9</version><packaging>"),
            ("<packaging>aar</packaging>", "<packaging>jar</packaging>"),
            (self.versions["composeBom"], "2020.01.00"),
            ("<type>pom</type><scope>import</scope>", "<type>jar</type><scope>import</scope>"),
            (saveable, saveable.replace("runtime</scope>", "compile</scope>")),
            (runtime_dep, runtime_dep.replace("compile</scope>", "runtime</scope>")),
            (saveable, ""),
            (runtime_dep, runtime_dep.replace("</dependency>", "<optional>true</optional></dependency>")),
        ):
            with self.subTest(old=old, new=new):
                self.pom.write_text(self.xml.replace(old, new, 1), encoding="utf-8")
                with self.assertRaises(ValueError):
                    verify_compose_metadata(self.library)

    def test_pom_and_module_reject_foundation_recyclerview_and_paging_dependencies(self):
        forbidden = (
            ("androidx.compose.foundation", "foundation", "Foundation"),
            ("androidx.compose.foundation", "foundation-android", "Foundation"),
            ("androidx.recyclerview", "recyclerview", "RecyclerView"),
            ("androidx.paging", "paging-common-android", "Paging"),
        )
        for group, artifact, label in forbidden:
            dep_xml = (
                f"<dependency><groupId>{group}</groupId><artifactId>{artifact}</artifactId>"
                "<version>1.0.0</version><scope>runtime</scope></dependency>"
            )
            with self.subTest(target="pom", dep=f"{group}:{artifact}"):
                self.pom.write_text(
                    self.xml.replace("</dependencies></project>", dep_xml + "</dependencies></project>", 1),
                    encoding="utf-8",
                )
                with self.assertRaisesRegex(ValueError, label):
                    verify_compose_metadata(self.library)
            self.pom.write_text(self.xml, encoding="utf-8")

            for variant_index in (0, 1):
                with self.subTest(target="module", variant=variant_index, dep=f"{group}:{artifact}"):
                    variants = deepcopy(self.variants)
                    variants[variant_index]["dependencies"].append(
                        {"group": group, "module": artifact, "version": {"requires": "1.0.0"}}
                    )
                    self.reject_variants(variants, label)

    def test_module_variants_attributes_scopes_and_digests(self):
        for key in self.component:
            with self.subTest(component_key=key), self.assertRaises(ValueError):
                self.write_module(self.variants, self.component | {key: "wrong"})
                verify_compose_metadata(self.library)
        with self.subTest(formatVersion="2.0"), self.assertRaises(ValueError):
            self.write_module(self.variants, version="2.0")
            verify_compose_metadata(self.library)

        for index, entry in enumerate(self.variants):
            with self.subTest(missing_variant=index):
                self.reject_variants(self.variants[:index] + self.variants[index + 1:])
            with self.subTest(duplicate_variant=index):
                self.reject_variants([*self.variants, entry])
            kind = "org.gradle.docstype" if index >= 2 else "org.gradle.libraryelements"
            for attr in ("org.gradle.category", "org.gradle.usage", "org.gradle.dependency.bundling", kind):
                with self.subTest(variant=index, attr=attr):
                    variants = deepcopy(self.variants)
                    variants[index]["attributes"][attr] = "wrong"
                    self.reject_variants(variants)
            for key, value in (
                ("name", "wrong"), ("url", "wrong"), ("size", 0), ("sha256", "0" * 64), ("sha512", "0" * 128),
            ):
                with self.subTest(variant=index, file_key=key):
                    variants = deepcopy(self.variants)
                    variants[index]["files"][0][key] = value
                    self.reject_variants(variants)

        with self.subTest(scope="saveable on java-api"):
            variants = deepcopy(self.variants)
            variants[0]["dependencies"].append({"group": "androidx.compose.runtime", "module": "runtime-saveable"})
            self.reject_variants(variants)

        with self.subTest(bom="missing platform attribute"):
            variants = deepcopy(self.variants)
            del variants[0]["dependencies"][1]["attributes"]
            self.reject_variants(variants)


class ComposeApkConsumerTest(unittest.TestCase):
    def setUp(self):
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.root = Path(scratch.name)
        self.staged = {}
        for module in ("parchment", "parchment-compose"):
            archive = self.root / f"{module}-{VERSION}.aar"
            archive.write_bytes(module.encode())
            archive.with_suffix(".module").write_bytes(f"{module}.module".encode())
            archive.with_suffix(".pom").write_bytes(f"{module}.pom".encode())
            self.staged[module] = archive

    @patch("verify_compose_consumer.check_compose_apk.verify_apk")
    @patch("verify_compose_consumer.gradle")
    def test_consume_apk_copies_fixture_builds_debug_apk_and_verifies_purity(self, gradle, verify_apk):
        project = self.root / "compose-apk/metadata"
        with patch("builtins.print"):
            consume_apk(project, self.staged, True, "metadata")

        gradle.assert_called_once_with(project, True, "assembleDebug")
        verify_apk.assert_called_once_with(project / "build/outputs/apk/debug/reader-debug.apk")
        self.assertTrue((project / "build.gradle.kts").is_file())
        self.assertTrue((project / "settings.gradle.kts").is_file())
        self.assertTrue((project / "gradle.properties").is_file())
        self.assertTrue((project / "gradle/libs.versions.toml").is_file())
        self.assertFalse((project / "gradle/compose.versions.toml").exists())
        self.assertTrue((project / "src/main/AndroidManifest.xml").is_file())
        self.assertTrue((project / "src/main/java/probe/shelf/apk/ShelfProbeActivity.kt").is_file())
        self.assertFalse((project / "record-inputs.gradle.kts").exists())
        for name, archive in self.staged.items():
            directory = project / "consumer-maven/mobi/parchment" / name / VERSION
            self.assertEqual(
                {p.name: p.read_bytes() for p in directory.iterdir()},
                {p.name: p.read_bytes() for p in (archive, archive.with_suffix(".module"))},
            )

    @patch("verify_compose_consumer.check_compose_apk.verify_apk")
    @patch("verify_compose_consumer.gradle")
    def test_consume_apk_rejects_bad_mode_artifacts_or_missing_metadata(self, gradle, verify_apk):
        for directory, mode in (("unknown", "unknown"), ("pom", "metadata"), ("metadata", "pom")):
            with self.subTest(directory=directory, mode=mode), self.assertRaisesRegex(ValueError, "mode"):
                consume_apk(self.root / directory, self.staged, True, mode)

        wrong = {"parchment": self.staged["parchment"], "parchment-coroutines": self.root / "coroutines.aar"}
        with self.assertRaisesRegex(ValueError, "artifacts"):
            consume_apk(self.root / "bad-artifacts/metadata", wrong, True, "metadata")

        self.staged["parchment"].with_suffix(".module").unlink()
        with self.assertRaises(FileNotFoundError):
            consume_apk(self.root / "missing-module/metadata", self.staged, True, "metadata")

        gradle.assert_not_called()
        verify_apk.assert_not_called()

    def test_main_runs_compose_apk_consumer_after_library_consumers(self):
        staged = {
            "parchment": self.root / "parchment.aar",
            "parchment-compose": self.root / "parchment-compose.aar",
            "parchment-coroutines": self.root / "parchment-coroutines.aar",
        }
        with patch("verify_compose_consumer.stage", return_value=staged) as mock_stage, patch(
            "verify_compose_consumer.consume"
        ) as mock_consume, patch("verify_compose_consumer.consume_apk") as mock_consume_apk:
            main(["--offline"])

        mock_stage.assert_called_once()
        self.assertEqual(mock_consume.call_count, 6)
        mock_consume_apk.assert_called_once()
        apk_project, apk_staged, apk_offline, apk_mode = mock_consume_apk.call_args.args
        self.assertEqual((apk_project.parent.name, apk_project.name), ("compose-apk", "metadata"))
        self.assertEqual(apk_staged, {"parchment": staged["parchment"], "parchment-compose": staged["parchment-compose"]})
        self.assertTrue(apk_offline)
        self.assertEqual(apk_mode, "metadata")
