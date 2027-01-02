"""Layout-compiler plugin JAR, marker/plugin POM, and standalone Javadoc tests."""

import hashlib
import json
from pathlib import Path
import unittest
from zipfile import ZipFile

from check_maven_archives import (
    LAYOUT_COMPILER_DESCRIPTOR,
    LAYOUT_COMPILER_IMPL_CLASS,
    check_built,
    check_marker_pom,
    check_plugin_jar,
    check_plugin_pom,
    check_publication,
    check_resolved_archives,
    public_pages_from_jar,
)
from check_maven_archives_adpf_test import _elf64_bytes
from check_maven_archives_test import _MavenDocsFixtureMixin, _class_bytes


class MavenArchivesPluginTest(_MavenDocsFixtureMixin, unittest.TestCase):
    def _central_portal_metadata_xml(self, omit=None):
        sections = {
            "name": "<name>Parchment Layout Compiler</name>",
            "description": "<description>Gradle plugin compiling Android XML layouts</description>",
            "url": "<url>https://github.com/TinkerNorth/parchment</url>",
            "licenses": (
                "<licenses><license>"
                "<name>The Apache Software License, Version 2.0</name>"
                "<url>https://www.apache.org/licenses/LICENSE-2.0.txt</url>"
                "</license></licenses>"
            ),
            "developers": (
                "<developers><developer>"
                "<id>emir-hasanbegovic</id><name>Emir Hasanbegovic</name>"
                "</developer></developers>"
            ),
            "scm": (
                "<scm>"
                "<url>https://github.com/TinkerNorth/parchment</url>"
                "<connection>scm:git:git://github.com/TinkerNorth/parchment.git</connection>"
                "<developerConnection>scm:git:ssh://git@github.com/TinkerNorth/parchment.git</developerConnection>"
                "</scm>"
            ),
        }
        return "".join(value for key, value in sections.items() if key != omit)

    def _plugin_pom_xml(
        self,
        *,
        group="mobi.parchment",
        artifact="parchment-layout-compiler",
        version="3.0.0",
        packaging=None,
        deps=(),
        omit_metadata=None,
    ):
        pkg_xml = f"<packaging>{packaging}</packaging>" if packaging is not None else ""
        dep_xml = ""
        if deps:
            items = "".join(
                f"<dependency><groupId>{g}</groupId><artifactId>{a}</artifactId><version>{v}</version></dependency>"
                for g, a, v in deps
            )
            dep_xml = f"<dependencies>{items}</dependencies>"
        return (
            '<project xmlns="http://maven.apache.org/POM/4.0.0">'
            f"<groupId>{group}</groupId><artifactId>{artifact}</artifactId><version>{version}</version>"
            f"{pkg_xml}{self._central_portal_metadata_xml(omit=omit_metadata)}{dep_xml}</project>"
        )

    def _marker_pom_xml(
        self,
        *,
        group="mobi.parchment.layout-compiler",
        artifact="mobi.parchment.layout-compiler.gradle.plugin",
        version="3.0.0",
        packaging="pom",
        deps=(("mobi.parchment", "parchment-layout-compiler", "3.0.0"),),
        omit_metadata=None,
    ):
        pkg_xml = f"<packaging>{packaging}</packaging>" if packaging is not None else ""
        items = "".join(
            f"<dependency><groupId>{g}</groupId><artifactId>{a}</artifactId><version>{v}</version></dependency>"
            for g, a, v in deps
        )
        return (
            '<project xmlns="http://maven.apache.org/POM/4.0.0">'
            f"<groupId>{group}</groupId><artifactId>{artifact}</artifactId><version>{version}</version>"
            f"{pkg_xml}{self._central_portal_metadata_xml(omit=omit_metadata)}"
            f"<dependencies>{items}</dependencies></project>"
        )

    def _write_plugin_jar(self, path, entries):
        path.parent.mkdir(parents=True, exist_ok=True)
        with ZipFile(path, "w") as jar:
            for name, payload in entries.items():
                jar.writestr(name, payload)
        return path

    def _write_standalone_docs_zip(self, path, documents, indices=None):
        path.parent.mkdir(parents=True, exist_ok=True)
        docs = dict(documents)
        pkg = "mobi.parchment.layoutcompiler"
        default_indices = {
            "package": [{"l": pkg}],
            "type": [{"p": pkg, "l": "ParchmentLayoutCompilerPlugin"}],
            "member": [{"p": pkg, "c": "ParchmentLayoutCompilerPlugin", "l": "apply(org.gradle.api.Project)"}],
            "tag": [],
        }
        for kind, entries in (default_indices if indices is None else indices).items():
            docs[f"{kind}-search-index.js"] = f"{kind}SearchIndex = {json.dumps(entries)};update();"
        with ZipFile(path, "w") as jar:
            for name, contents in docs.items():
                jar.writestr(name, contents)
        return path

    def test_public_pages_from_jar_excludes_package_info_module_info_and_non_public_classes(self):
        pub = 0x0001
        priv = 0x0002
        synth = 0x1000
        jar_path = self._write_plugin_jar(
            self.root / "plugin-classes.jar",
            {
                "mobi/parchment/layoutcompiler/package-info.class": _class_bytes(
                    "mobi/parchment/layoutcompiler/package-info", 0x1600
                ),
                "module-info.class": _class_bytes("module-info", 0x8000),
                "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin.class": _class_bytes(
                    "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin", pub
                ),
                "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin$Option.class": _class_bytes(
                    "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin$Option",
                    pub,
                    [
                        (
                            "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin$Option",
                            "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin",
                            "Option",
                            pub | 0x0008,
                        )
                    ],
                ),
                "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin$Secret.class": _class_bytes(
                    "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin$Secret",
                    0,
                    [
                        (
                            "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin$Secret",
                            "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin",
                            "Secret",
                            priv | 0x0008,
                        )
                    ],
                ),
                "mobi/parchment/layoutcompiler/Identifiers.class": _class_bytes(
                    "mobi/parchment/layoutcompiler/Identifiers", 0
                ),
                "mobi/parchment/layoutcompiler/Synth.class": _class_bytes(
                    "mobi/parchment/layoutcompiler/Synth", pub | synth
                ),
            },
        )
        self.assertEqual(
            public_pages_from_jar(jar_path),
            {
                "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin.html",
                "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin.Option.html",
            },
        )

    def test_check_plugin_jar_enforces_descriptor_impl_class_and_pure_java_invariants(self):
        base_entries = {
            LAYOUT_COMPILER_DESCRIPTOR: f"implementation-class={LAYOUT_COMPILER_IMPL_CLASS}\n",
            "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin.class": _class_bytes(
                "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin", 0x0001
            ),
        }
        valid = self._write_plugin_jar(self.root / "valid-plugin.jar", base_entries)
        check_plugin_jar(valid)

        missing_desc = dict(base_entries)
        del missing_desc[LAYOUT_COMPILER_DESCRIPTOR]
        with self.assertRaisesRegex(ValueError, "missing plugin descriptor"):
            check_plugin_jar(self._write_plugin_jar(self.root / "missing-desc.jar", missing_desc))

        bad_impl = dict(base_entries)
        bad_impl[LAYOUT_COMPILER_DESCRIPTOR] = "implementation-class=mobi.parchment.WrongPlugin\n"
        with self.assertRaisesRegex(ValueError, "implementation-class"):
            check_plugin_jar(self._write_plugin_jar(self.root / "bad-impl.jar", bad_impl))

        missing_class = {LAYOUT_COMPILER_DESCRIPTOR: base_entries[LAYOUT_COMPILER_DESCRIPTOR]}
        with self.assertRaisesRegex(ValueError, "missing implementation class"):
            check_plugin_jar(self._write_plugin_jar(self.root / "missing-class.jar", missing_class))

        with_so = dict(base_entries, **{"jni/arm64-v8a/libstray.so": _elf64_bytes()})
        with self.assertRaisesRegex(ValueError, r"native \.so"):
            check_plugin_jar(self._write_plugin_jar(self.root / "with-so.jar", with_so))

        with_kotlin = dict(base_entries, **{"kotlin/Unit.class": _class_bytes("kotlin/Unit", 0x0001)})
        with self.assertRaisesRegex(ValueError, "Kotlin stdlib"):
            check_plugin_jar(self._write_plugin_jar(self.root / "with-kotlin.jar", with_kotlin))

    def test_check_plugin_and_marker_poms_enforce_coordinates_dependencies_and_central_metadata(self):
        plugin_pom = self.root / "plugin.pom"
        plugin_pom.write_text(self._plugin_pom_xml(), encoding="utf-8")
        check_plugin_pom(plugin_pom, "3.0.0")
        plugin_pom.write_text(self._plugin_pom_xml(packaging="jar"), encoding="utf-8")
        check_plugin_pom(plugin_pom, "3.0.0")

        for label, kwargs, pattern in (
            ("unwanted-dep", dict(deps=(("org.example", "extra", "1.0"),)), "zero dependencies"),
            ("wrong-artifact", dict(artifact="parchment"), "coordinates"),
            ("wrong-version", dict(version="2.9.0"), "coordinates"),
            ("wrong-packaging", dict(packaging="aar"), "jar packaging"),
            ("missing-name", dict(omit_metadata="name"), "<name>"),
            ("missing-description", dict(omit_metadata="description"), "<description>"),
            ("missing-url", dict(omit_metadata="url"), "<url>"),
            ("missing-licenses", dict(omit_metadata="licenses"), "<licenses>"),
            ("missing-developers", dict(omit_metadata="developers"), "<developers>"),
            ("missing-scm", dict(omit_metadata="scm"), "<scm>"),
        ):
            with self.subTest(plugin_case=label):
                bad = self.root / f"bad-plugin-{label}.pom"
                bad.write_text(self._plugin_pom_xml(**kwargs), encoding="utf-8")
                with self.assertRaisesRegex(ValueError, pattern):
                    check_plugin_pom(bad, "3.0.0")

        marker_pom = self.root / "marker.pom"
        marker_pom.write_text(self._marker_pom_xml(), encoding="utf-8")
        check_marker_pom(marker_pom, "3.0.0")

        for label, kwargs, pattern in (
            ("wrong-packaging", dict(packaging="jar"), "packaging"),
            ("wrong-group", dict(group="mobi.parchment"), "coordinates"),
            ("wrong-artifact", dict(artifact="wrong.gradle.plugin"), "coordinates"),
            ("wrong-version", dict(version="3.0.1"), "coordinates"),
            ("zero-deps", dict(deps=()), "exactly 1 dependency"),
            (
                "two-deps",
                dict(
                    deps=(
                        ("mobi.parchment", "parchment-layout-compiler", "3.0.0"),
                        ("org.example", "extra", "1.0"),
                    )
                ),
                "exactly 1 dependency",
            ),
            (
                "wrong-dep-version",
                dict(deps=(("mobi.parchment", "parchment-layout-compiler", "2.9.9"),)),
                "does not match",
            ),
            ("missing-scm", dict(omit_metadata="scm"), "<scm>"),
            ("missing-developers", dict(omit_metadata="developers"), "<developers>"),
        ):
            with self.subTest(marker_case=label):
                bad = self.root / f"bad-marker-{label}.pom"
                bad.write_text(self._marker_pom_xml(**kwargs), encoding="utf-8")
                with self.assertRaisesRegex(ValueError, pattern):
                    check_marker_pom(bad, "3.0.0")

    def test_layout_compiler_built_resolved_and_staged_publications_verify_end_to_end(self):
        repo_root = self.root / "lc-workspace"
        (repo_root / "gradle.properties").parent.mkdir(parents=True)
        (repo_root / "gradle.properties").write_text("VERSION_NAME=3.0.0\n", encoding="utf-8")

        pkg_dir = repo_root / "layout-compiler/src/main/java/mobi/parchment/layoutcompiler"
        pkg_dir.mkdir(parents=True)
        plugin_src = "package mobi.parchment.layoutcompiler;\npublic final class ParchmentLayoutCompilerPlugin {}\n"
        pkg_info_src = "/** Layout compiler docs. */\npackage mobi.parchment.layoutcompiler;\n"
        (pkg_dir / "ParchmentLayoutCompilerPlugin.java").write_text(plugin_src, encoding="utf-8")
        (pkg_dir / "package-info.java").write_text(pkg_info_src, encoding="utf-8")

        jar_entries = {
            LAYOUT_COMPILER_DESCRIPTOR: f"implementation-class={LAYOUT_COMPILER_IMPL_CLASS}\n",
            "mobi/parchment/layoutcompiler/package-info.class": _class_bytes(
                "mobi/parchment/layoutcompiler/package-info", 0x1600
            ),
            "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin.class": _class_bytes(
                "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin", 0x0001
            ),
        }
        source_entries = {
            "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin.java": plugin_src,
            "mobi/parchment/layoutcompiler/package-info.java": pkg_info_src,
        }
        standalone_docs = {
            "index.html": (
                '<title>Parchment Layout Compiler 3.0.0 API</title>'
                '<a href="mobi/parchment/layoutcompiler/package-summary.html"></a>'
            ),
            "allclasses.html": "",
            "overview-tree.html": "",
            "index-files/index-1.html": "",
            "mobi/parchment/layoutcompiler/package-summary.html": (
                '<a href="package-tree.html"></a>'
                '<a href="../../../index-files/index-1.html"></a>'
                '<a href="ParchmentLayoutCompilerPlugin.html"></a>'
            ),
            "mobi/parchment/layoutcompiler/package-tree.html": "",
            "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin.html": (
                '<section id="apply(org.gradle.api.Project)"></section>'
            ),
            "stylesheet.css": "body { font-family: sans-serif; }",
        }

        built_libs = repo_root / "layout-compiler/build/libs"
        self._write_plugin_jar(built_libs / "parchment-layout-compiler-3.0.0.jar", jar_entries)
        self._write_plugin_jar(built_libs / "parchment-layout-compiler-3.0.0-sources.jar", source_entries)
        self._write_standalone_docs_zip(
            built_libs / "parchment-layout-compiler-3.0.0-javadoc.jar", standalone_docs
        )
        check_built("layout-compiler", repo_root=repo_root)

        m2 = self.root / "m2-lc"
        prefix = m2 / "mobi/parchment/parchment-layout-compiler/3.0.0/parchment-layout-compiler-3.0.0"
        staged_jar = self._write_plugin_jar(Path(f"{prefix}.jar"), jar_entries)
        staged_sources = self._write_plugin_jar(Path(f"{prefix}-sources.jar"), source_entries)
        staged_javadoc = self._write_standalone_docs_zip(Path(f"{prefix}-javadoc.jar"), standalone_docs)
        Path(f"{prefix}.pom").write_text(self._plugin_pom_xml(), encoding="utf-8")
        marker_pom = (
            m2
            / "mobi/parchment/layout-compiler/mobi.parchment.layout-compiler.gradle.plugin/3.0.0"
            / "mobi.parchment.layout-compiler.gradle.plugin-3.0.0.pom"
        )
        marker_pom.parent.mkdir(parents=True, exist_ok=True)
        marker_pom.write_text(self._marker_pom_xml(), encoding="utf-8")

        module_json = {
            "variants": [
                {
                    "attributes": {"org.gradle.docstype": "sources"},
                    "files": [
                        {
                            "url": staged_sources.name,
                            "sha256": hashlib.sha256(staged_sources.read_bytes()).hexdigest(),
                        }
                    ],
                },
                {
                    "attributes": {"org.gradle.docstype": "javadoc"},
                    "files": [
                        {
                            "url": staged_javadoc.name,
                            "sha256": hashlib.sha256(staged_javadoc.read_bytes()).hexdigest(),
                        }
                    ],
                },
            ]
        }
        Path(f"{prefix}.module").write_text(json.dumps(module_json), encoding="utf-8")

        page_count = check_resolved_archives(
            "layout-compiler", "3.0.0", staged_jar, staged_sources, staged_javadoc, repo_root=repo_root
        )
        self.assertEqual(page_count, 7)
        check_publication("layout-compiler", prefix, marker_pom=marker_pom, repo_root=repo_root)

        with self.assertRaisesRegex(ValueError, "--marker-pom"):
            check_publication("layout-compiler", prefix, repo_root=repo_root)

        bad_module = json.loads(json.dumps(module_json))
        bad_module["variants"][1]["files"][0]["sha256"] = "0" * 64
        Path(f"{prefix}.module").write_text(json.dumps(bad_module), encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "Gradle metadata"):
            check_publication("layout-compiler", prefix, marker_pom=marker_pom, repo_root=repo_root)
        Path(f"{prefix}.module").write_text(json.dumps(module_json), encoding="utf-8")

        bad_css_docs = dict(standalone_docs, **{"stylesheet.css": "@import url('resources/fonts/dejavu.css');"})
        bad_css_jar = self._write_standalone_docs_zip(self.root / "bad-css-lc.jar", bad_css_docs)
        with self.assertRaisesRegex(ValueError, "dejavu.css"):
            check_resolved_archives(
                "layout-compiler", "3.0.0", staged_jar, staged_sources, bad_css_jar, repo_root=repo_root
            )

        dep_only_docs = dict(standalone_docs, **{"deprecated-list.html": ""})
        dep_only_jar = self._write_standalone_docs_zip(self.root / "dep-only-lc.jar", dep_only_docs)
        with self.assertRaisesRegex(ValueError, "deprecated.html"):
            check_resolved_archives(
                "layout-compiler", "3.0.0", staged_jar, staged_sources, dep_only_jar, repo_root=repo_root
            )

    def test_standalone_javadoc_constant_values_anchor_handling(self):
        repo_root = self.root / "lc-const-workspace"
        (repo_root / "gradle.properties").parent.mkdir(parents=True)
        (repo_root / "gradle.properties").write_text("VERSION_NAME=3.0.0\n", encoding="utf-8")

        pkg_dir = repo_root / "layout-compiler/src/main/java/mobi/parchment/layoutcompiler"
        pkg_dir.mkdir(parents=True)
        plugin_src = "package mobi.parchment.layoutcompiler;\npublic final class ParchmentLayoutCompilerPlugin {}\n"
        (pkg_dir / "ParchmentLayoutCompilerPlugin.java").write_text(plugin_src, encoding="utf-8")

        jar_entries = {
            LAYOUT_COMPILER_DESCRIPTOR: f"implementation-class={LAYOUT_COMPILER_IMPL_CLASS}\n",
            "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin.class": _class_bytes(
                "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin", 0x0001
            ),
        }
        source_entries = {
            "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin.java": plugin_src,
        }
        base_docs = {
            "index.html": (
                '<title>Parchment Layout Compiler 3.0.0 API</title>'
                '<a href="mobi/parchment/layoutcompiler/package-summary.html"></a>'
            ),
            "allclasses.html": "",
            "overview-tree.html": "",
            "index-files/index-1.html": "",
            "mobi/parchment/layoutcompiler/package-summary.html": (
                '<a href="package-tree.html"></a>'
                '<a href="../../../index-files/index-1.html"></a>'
                '<a href="../../../constant-values.html"></a>'
                '<a href="ParchmentLayoutCompilerPlugin.html"></a>'
            ),
            "mobi/parchment/layoutcompiler/package-tree.html": "",
            "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin.html": (
                '<section id="apply(org.gradle.api.Project)"></section>'
            ),
            "stylesheet.css": "body { font-family: sans-serif; }",
        }

        staged_jar = self._write_plugin_jar(self.root / "lc-const.jar", jar_entries)
        staged_sources = self._write_plugin_jar(self.root / "lc-const-sources.jar", source_entries)

        broken_docs = dict(
            base_docs,
            **{
                "constant-values.html": (
                    '<a href="#mobi.parchment">mobi.parchment.*</a>'
                    '<section class="constants-summary" id="mobi.parchment.layoutcompiler"></section>'
                )
            },
        )
        broken_jar = self._write_standalone_docs_zip(self.root / "lc-const-broken.jar", broken_docs)
        with self.assertRaisesRegex(ValueError, r"constant-values\.html.*#mobi\.parchment"):
            check_resolved_archives(
                "layout-compiler", "3.0.0", staged_jar, staged_sources, broken_jar, repo_root=repo_root
            )

        patched_docs = dict(
            base_docs,
            **{
                "constant-values.html": (
                    '<a href="#mobi.parchment">mobi.parchment.*</a>'
                    '<section class="constants-summary" id="mobi.parchment.layoutcompiler">'
                    '<span id="mobi.parchment"></span></section>'
                )
            },
        )
        patched_jar = self._write_standalone_docs_zip(self.root / "lc-const-patched.jar", patched_docs)
        check_resolved_archives(
            "layout-compiler", "3.0.0", staged_jar, staged_sources, patched_jar, repo_root=repo_root
        )

        jdk21_docs = dict(
            base_docs,
            **{
                "constant-values.html": (
                    '<a href="#mobi.parchment">mobi.parchment.*</a>'
                    '<section class="constants-summary" id="mobi.parchment"></section>'
                )
            },
        )
        jdk21_jar = self._write_standalone_docs_zip(self.root / "lc-const-jdk21.jar", jdk21_docs)
        check_resolved_archives(
            "layout-compiler", "3.0.0", staged_jar, staged_sources, jdk21_jar, repo_root=repo_root
        )
