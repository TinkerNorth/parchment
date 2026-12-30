import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest
from unittest import mock
from zipfile import ZipFile

from verify_consumer_archives import (
    BINARY_ARTIFACTS,
    _find_android_jar,
    _kotlin_string,
    _run_consumer,
    _run_gradle_plugin_consumer,
    compile_generated_factory,
    gradle_plugin_consumer_build_script,
    gradle_plugin_consumer_settings_script,
    metadata_consumer_build_script,
    pom_consumer_build_script,
    prepare_pom_repository,
    verify_consumer_resolution,
    verify_generated_factory,
    verify_manifest,
)


class VerifyConsumerArchivesTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        self.repo = self.root / "repo"
        self.resolved_dir = self.root / "resolved"
        self.resolved_dir.mkdir()
        self.version = "2.4.0"

    def _stage_file(self, artifact, suffix, content):
        directory = self.repo / "mobi" / "parchment" / artifact / self.version
        directory.mkdir(parents=True, exist_ok=True)
        path = directory / f"{artifact}-{self.version}{suffix}"
        path.write_bytes(content)
        return path

    def _stage_and_resolve(self, tamper_resolved=False):
        manifest = {}
        for artifact, primary_suffix in (
            ("parchment", ".aar"),
            ("parchment-recyclerview", ".aar"),
            ("parchment-adpf", ".aar"),
            ("parchment-layout-compiler", ".jar"),
            ("parchment-compose", ".aar"),
            ("parchment-compose-native", ".aar"),
            ("parchment-coroutines", ".aar"),
        ):
            manifest[artifact] = {}
            self._stage_file(artifact, primary_suffix, f"{artifact}-primary".encode())
            for kind in ("sources", "javadoc"):
                staged = self._stage_file(artifact, f"-{kind}.jar", f"{artifact}-{kind}".encode())
                resolved = self.resolved_dir / f"resolved-{artifact}-{kind}.jar"
                resolved.write_bytes(b"tampered" if (tamper_resolved and kind == "javadoc") else staged.read_bytes())
                manifest[artifact][kind] = str(resolved)
        return manifest

    def test_consumer_build_scripts_are_strictly_offline_and_cover_all_three_modes(self):
        meta_script = metadata_consumer_build_script(self.repo, self.version, self.root / "out.json")
        pom_script = pom_consumer_build_script(self.repo, self.version, self.root / "out.json")
        plugin_settings = gradle_plugin_consumer_settings_script(self.repo)
        plugin_build = gradle_plugin_consumer_build_script(self.version)
        for script in (meta_script, pom_script, plugin_settings, plugin_build):
            self.assertNotIn("mavenCentral", script)
            self.assertNotIn("google()", script)
            self.assertNotIn("gradlePluginPortal", script)
            self.assertNotIn("includeBuild", script)
            self.assertNotIn("https://", script)
            self.assertNotIn("groovy.", script)
        for script in (meta_script, pom_script):
            self.assertIn("parchment-recyclerview", script)
            self.assertIn("parchment-adpf", script)
            self.assertIn("parchment-layout-compiler", script)
            self.assertIn("parchment-compose-native", script)
            self.assertNotIn("parchment-bom", script)
        self.assertIn("gradleMetadata()", meta_script)
        self.assertNotIn("mavenPom()", meta_script)
        self.assertIn("DocsType.SOURCES", meta_script)
        self.assertIn("DocsType.JAVADOC", meta_script)
        self.assertIn("releaseJavadocElements", meta_script)
        self.assertIn("javadocElements", meta_script)
        self.assertIn("isTransitive = false", meta_script)
        self.assertIn("mavenPom()", pom_script)
        self.assertIn("ignoreGradleMetadataRedirection()", pom_script)
        self.assertIn("createArtifactResolutionQuery", pom_script)
        self.assertIn("SourcesArtifact", pom_script)
        self.assertIn("JavadocArtifact", pom_script)
        self.assertIn("pluginManagement", plugin_settings)
        self.assertIn('id("mobi.parchment.layout-compiler") version "2.4.0"', plugin_build)
        self.assertIn('layout("sample_row", "SampleRowFactory")', plugin_build)
        self.assertIn("GenerateLayoutFactoriesTask", plugin_build)

    def _stage_compose_bom(self):
        catalog = self.root / "gradle/libs.versions.toml"
        catalog.parent.mkdir()
        catalog.write_text('[versions]\ncomposeBom = "1.0"\n', encoding="utf-8")
        pom = self.repo / "consumer-inputs/compose-bom-1.0.pom"
        pom.parent.mkdir(parents=True)
        data = b"<project/>\r\n"
        pom.write_bytes(data)
        pin = self.root / "checks/consumers/compose-bom.sha256"
        pin.parent.mkdir(parents=True)
        pin.write_text(f"{hashlib.sha256(data).hexdigest()}  {pom.name}\n", encoding="utf-8")
        return pom, pin

    def test_offline_pom_repository_uses_only_staged_inputs_with_an_empty_gradle_home(self):
        pom, _ = self._stage_compose_bom()
        pom.with_suffix(".module").write_bytes(b"metadata")
        pom.with_name("compose-bom-0.9.pom").write_bytes(b"stale")
        expected = {Path("androidx/compose/compose-bom/1.0") / pom.name: pom.read_bytes()}
        for spec in BINARY_ARTIFACTS:
            for suffix in spec.all_suffixes:
                data = f"{spec.artifact_id}{suffix}".encode()
                staged = self._stage_file(spec.artifact_id, suffix, data)
                if suffix != ".module":
                    expected[staged.relative_to(self.repo)] = data

        target = self.root / "isolated"
        with mock.patch.dict(os.environ, {"GRADLE_USER_HOME": str(self.root / "empty")}):
            prepare_pom_repository(self.repo, self.version, self.root, target)
        actual = {path.relative_to(target): path.read_bytes() for path in target.rglob("*") if path.is_file()}
        self.assertEqual(actual, expected)

    def test_missing_or_tampered_staged_compose_bom_cannot_fall_back_to_a_valid_cache(self):
        pom, _ = self._stage_compose_bom()
        home = self.root / "gradle-home"
        cache = home / "caches/modules-2/files-2.1/androidx.compose/compose-bom/1.0/hash"
        cache.mkdir(parents=True)
        pom.rename(cache / pom.name)
        target = self.root / "isolated"
        with mock.patch.dict(os.environ, {"GRADLE_USER_HOME": str(home)}):
            with self.assertRaisesRegex(ValueError, "Missing staged .*compose-bom"):
                prepare_pom_repository(self.repo, self.version, self.root, target)
            self.assertFalse(target.exists())
            pom.write_bytes(b"tampered")
            with self.assertRaisesRegex(ValueError, "SHA-256 mismatch .*compose-bom"):
                prepare_pom_repository(self.repo, self.version, self.root, target)
            self.assertFalse(target.exists())

    def test_offline_pom_pin_requires_a_digest_and_the_catalog_version(self):
        pom, pin = self._stage_compose_bom()
        digest = pin.read_text(encoding="utf-8").split()[0]
        target = self.root / "isolated"
        for invalid in (pom.name, f"invalid  {pom.name}", f"{digest}  compose-bom-0.9.pom"):
            with self.subTest(pin=invalid):
                pin.write_text(invalid, encoding="utf-8")
                with self.assertRaisesRegex(ValueError, "POM pin .*compose-bom:1.0"):
                    prepare_pom_repository(self.repo, self.version, self.root, target)
                self.assertFalse(target.exists())

    def test_verify_manifest_accepts_matching_digests_and_invokes_archive_checker(self):
        manifest = self._stage_and_resolve()
        checked = []

        def fake_checker(module, version, primary, sources, javadoc, repo_root):
            checked.append((module, version, primary.name, sources.name, javadoc.name))
            return 10

        counts = verify_manifest(
            "gradle-metadata",
            manifest,
            self.repo,
            self.version,
            self.root,
            archive_checker=fake_checker,
        )
        self.assertEqual(counts, {
            "library": 10, "recyclerview": 10, "adpf": 10, "layout-compiler": 10,
            "compose": 10, "compose-native": 10, "coroutines": 10,
        })
        self.assertEqual(
            checked,
            [
                ("library", "2.4.0", "parchment-2.4.0.aar", "resolved-parchment-sources.jar", "resolved-parchment-javadoc.jar"),
                (
                    "recyclerview",
                    "2.4.0",
                    "parchment-recyclerview-2.4.0.aar",
                    "resolved-parchment-recyclerview-sources.jar",
                    "resolved-parchment-recyclerview-javadoc.jar",
                ),
                (
                    "adpf",
                    "2.4.0",
                    "parchment-adpf-2.4.0.aar",
                    "resolved-parchment-adpf-sources.jar",
                    "resolved-parchment-adpf-javadoc.jar",
                ),
                (
                    "layout-compiler",
                    "2.4.0",
                    "parchment-layout-compiler-2.4.0.jar",
                    "resolved-parchment-layout-compiler-sources.jar",
                    "resolved-parchment-layout-compiler-javadoc.jar",
                ),
                *((
                    module, "2.4.0", f"parchment-{module}-2.4.0.aar", f"resolved-parchment-{module}-sources.jar",
                    f"resolved-parchment-{module}-javadoc.jar",
                ) for module in ("compose", "compose-native", "coroutines")),
            ],
        )

    def test_verify_manifest_rejects_digest_mismatch(self):
        manifest = self._stage_and_resolve(tamper_resolved=True)
        with self.assertRaisesRegex(ValueError, "SHA-256 mismatch"):
            verify_manifest(
                "pom-only",
                manifest,
                self.repo,
                self.version,
                self.root,
                archive_checker=lambda *args: 1,
            )

    def test_verify_manifest_rejects_missing_resolved_file(self):
        manifest = self._stage_and_resolve()
        Path(manifest["parchment"]["sources"]).unlink()
        with self.assertRaisesRegex(ValueError, "missing resolved"):
            verify_manifest(
                "gradle-metadata",
                manifest,
                self.repo,
                self.version,
                self.root,
                archive_checker=lambda *args: 1,
            )

    def test_verify_manifest_propagates_archive_verification_failures(self):
        manifest = self._stage_and_resolve()

        def failing_checker(*args):
            raise ValueError("broken anchor in resolved javadoc")

        with self.assertRaisesRegex(ValueError, "broken anchor"):
            verify_manifest(
                "gradle-metadata",
                manifest,
                self.repo,
                self.version,
                self.root,
                archive_checker=failing_checker,
            )

    def test_run_consumer_passes_strict_offline_no_daemon_flags(self):
        consumer_dir = self.root / "consumer"
        consumer_dir.mkdir()
        output_path = self.root / "resolved.json"
        gradlew = self.root / "gradlew"
        gradlew.write_text("#!/bin/sh\n", encoding="utf-8")
        recorded = {}

        def fake_run(command, **kwargs):
            recorded["command"] = command
            recorded["kwargs"] = kwargs
            output_path.write_text('{"parchment": {}}', encoding="utf-8")

        with mock.patch("verify_consumer_archives.subprocess.run", side_effect=fake_run):
            result = _run_consumer(gradlew, "gradle-metadata", "// script", output_path, consumer_dir)

        self.assertEqual(result, {"parchment": {}})
        command = recorded["command"]
        self.assertTrue(recorded["kwargs"].get("check"))
        for required_flag in (
            "--offline",
            "--no-daemon",
            "-Dorg.gradle.vfs.watch=false",
            "--console=plain",
            "--no-configuration-cache",
            "--warning-mode=fail",
            "resolveCompanionArchives",
        ):
            self.assertIn(required_flag, command)

    def test_run_gradle_plugin_consumer_writes_layout_and_passes_offline_cc_flags(self):
        consumer_dir = self.root / "plugin-consumer"
        consumer_dir.mkdir()
        gradlew = self.root / "gradlew"
        gradlew.write_text("#!/bin/sh\n", encoding="utf-8")
        recorded = {}

        def fake_run(command, **kwargs):
            recorded["command"] = command
            recorded["kwargs"] = kwargs
            out_file = consumer_dir / "build/generated/parchment/com/example/generated/SampleRowFactory.java"
            out_file.parent.mkdir(parents=True, exist_ok=True)
            out_file.write_text(
                "package com.example.generated;\n"
                "public final class SampleRowFactory implements TypedViewFactory {\n"
                "    void bind() { v1.setId(R.id.title); }\n"
                "}\n",
                encoding="utf-8",
            )

        with mock.patch("verify_consumer_archives.subprocess.run", side_effect=fake_run):
            generated = _run_gradle_plugin_consumer(gradlew, self.repo, self.version, consumer_dir)

        verify_generated_factory(generated)
        self.assertTrue((consumer_dir / "src/main/res/layout/sample_row.xml").is_file())
        command = recorded["command"]
        self.assertTrue(recorded["kwargs"].get("check"))
        for required_flag in (
            "--offline",
            "--no-daemon",
            "-Dorg.gradle.vfs.watch=false",
            "--console=plain",
            "--configuration-cache",
            "--warning-mode=fail",
            "generateFactories",
        ):
            self.assertIn(required_flag, command)

    def test_verify_generated_factory_rejects_missing_malformed_or_fallback_output(self):
        missing = self.root / "SampleRowFactory.java"
        with self.assertRaisesRegex(ValueError, "missing generated factory"):
            verify_generated_factory(missing)

        missing.write_text("package com.example.generated;\nclass Wrong {}\n", encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "TypedViewFactory"):
            verify_generated_factory(missing)

        missing.write_text(
            "package com.example.generated;\n"
            "public final class SampleRowFactory implements TypedViewFactory {\n"
            "    void f() { LayoutInflater.from(c); int x = R.id.title; }\n"
            "}\n",
            encoding="utf-8",
        )
        with self.assertRaisesRegex(ValueError, "LayoutInflater"):
            verify_generated_factory(missing)

    def test_kotlin_strings_escape_dollar_interpolation(self):
        self.assertEqual(_kotlin_string(r'a$b\c"d'), r'"a\$b\\c\"d"')
        dollar_repo = self.root / "repo$cost"
        dollar_repo.mkdir()
        dollar_out = self.root / "out$var.json"
        for script in (
            metadata_consumer_build_script(dollar_repo, self.version, dollar_out),
            pom_consumer_build_script(dollar_repo, self.version, dollar_out),
            gradle_plugin_consumer_settings_script(dollar_repo),
        ):
            self.assertIn("repo%24cost", script)
            self.assertNotIn("repo$cost", script)
        for script in (
            metadata_consumer_build_script(dollar_repo, self.version, dollar_out),
            pom_consumer_build_script(dollar_repo, self.version, dollar_out),
        ):
            self.assertIn(r"out\$var.json", script)
            self.assertNotIn("out$var.json", script)
        self.assertIn(r'"1.0\$rc"', gradle_plugin_consumer_build_script("1.0$rc"))

    def _valid_sample_row_factory_source(self):
        return (
            "package com.example.generated;\n\n"
            "import android.content.Context;\n"
            "import android.view.View;\n"
            "import android.view.ViewGroup;\n"
            "import android.widget.FrameLayout;\n"
            "import android.widget.LinearLayout;\n"
            "import android.widget.RelativeLayout;\n"
            "import android.widget.TextView;\n"
            "import com.example.R;\n"
            "import java.util.Objects;\n"
            "import mobi.parchment.widget.adapterview.TypedViewFactory;\n\n"
            "public final class SampleRowFactory implements TypedViewFactory {\n"
            "    public static final SampleRowFactory INSTANCE = new SampleRowFactory();\n\n"
            "    public SampleRowFactory() {}\n\n"
            "    @Override\n"
            "    public View createView(\n"
            "            final Context context, final ViewGroup parent, final int viewType) {\n"
            '        Objects.requireNonNull(context, "context");\n'
            "        final LinearLayout root = new LinearLayout(context);\n"
            "        root.setLayoutParams(\n"
            "                createRootLayoutParams(\n"
            "                        parent,\n"
            "                        ViewGroup.LayoutParams.MATCH_PARENT,\n"
            "                        ViewGroup.LayoutParams.WRAP_CONTENT));\n"
            "        root.setOrientation(LinearLayout.VERTICAL);\n"
            "        final TextView v1 = new TextView(context);\n"
            "        v1.setId(R.id.title);\n"
            "        root.addView(\n"
            "                v1,\n"
            "                new LinearLayout.LayoutParams(\n"
            "                        ViewGroup.LayoutParams.MATCH_PARENT,\n"
            "                        ViewGroup.LayoutParams.WRAP_CONTENT));\n"
            "        return root;\n"
            "    }\n\n"
            "    private static ViewGroup.LayoutParams createRootLayoutParams(\n"
            "            final ViewGroup parent, final int width, final int height) {\n"
            "        if (parent instanceof LinearLayout) {\n"
            "            return new LinearLayout.LayoutParams(width, height);\n"
            "        }\n"
            "        if (parent instanceof FrameLayout) {\n"
            "            return new FrameLayout.LayoutParams(width, height);\n"
            "        }\n"
            "        if (parent instanceof RelativeLayout) {\n"
            "            return new RelativeLayout.LayoutParams(width, height);\n"
            "        }\n"
            "        return new ViewGroup.LayoutParams(width, height);\n"
            "    }\n"
            "}\n"
        )

    def _build_core_aar(self, name="parchment-2.4.0.aar", *, include_typed_view_factory=True, signature=None):
        javac = shutil.which("javac")
        if javac is None and os.environ.get("JAVA_HOME"):
            candidate = Path(os.environ["JAVA_HOME"]) / "bin" / "javac"
            if candidate.is_file():
                javac = str(candidate)
        self.assertIsNotNone(javac, "javac is required to run compile gate unit tests")

        aar_path = self.root / name
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            src = tmp_path / "src"
            out = tmp_path / "out"
            out.mkdir()

            def write_java(rel_path, content):
                target = src / rel_path
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_text(content, encoding="utf-8")
                return target

            sources = [
                write_java("android/content/Context.java", "package android.content; public class Context {}\n"),
                write_java("android/view/View.java", "package android.view; public class View {}\n"),
                write_java("android/view/ViewGroup.java", "package android.view; public class ViewGroup extends View {}\n"),
                write_java(
                    "androidx/annotation/NonNull.java",
                    "package androidx.annotation;\n"
                    "import java.lang.annotation.*;\n"
                    "@Retention(RetentionPolicy.CLASS)\n"
                    "public @interface NonNull {}\n",
                ),
            ]
            if include_typed_view_factory:
                method_sig = (
                    signature
                    if signature is not None
                    else "@NonNull View createView(@NonNull Context context, ViewGroup parent, int viewType);"
                )
                sources.append(
                    write_java(
                        "mobi/parchment/widget/adapterview/TypedViewFactory.java",
                        "package mobi.parchment.widget.adapterview;\n"
                        "import android.content.Context;\n"
                        "import android.view.View;\n"
                        "import android.view.ViewGroup;\n"
                        "import androidx.annotation.NonNull;\n"
                        f"public interface TypedViewFactory {{ {method_sig} }}\n",
                    )
                )
            else:
                sources.append(
                    write_java(
                        "mobi/parchment/widget/adapterview/Placeholder.java",
                        "package mobi.parchment.widget.adapterview; public final class Placeholder {}\n",
                    )
                )
            subprocess.run(
                [javac, "--release", "17", "-d", str(out), *(str(s) for s in sources)],
                check=True,
                capture_output=True,
                text=True,
            )
            classes_jar = tmp_path / "classes.jar"
            with ZipFile(classes_jar, "w") as jar:
                for cls in sorted((out / "mobi").rglob("*.class")):
                    jar.write(cls, cls.relative_to(out).as_posix())
            with ZipFile(aar_path, "w") as aar:
                aar.write(classes_jar, "classes.jar")
        return aar_path

    def test_compile_generated_factory_compiles_valid_factory_with_stubs_and_android_jar(self):
        core_aar = self._build_core_aar()
        generated = self.root / "SampleRowFactory.java"
        generated.write_text(self._valid_sample_row_factory_source(), encoding="utf-8")

        # 1. Pure-JDK stub fallback path (no ANDROID_HOME / ANDROID_SDK_ROOT).
        env_without_sdk = {
            k: v for k, v in os.environ.items() if k not in ("ANDROID_HOME", "ANDROID_SDK_ROOT")
        }
        with mock.patch.dict(os.environ, env_without_sdk, clear=True):
            compiled = compile_generated_factory(generated, core_aar, repo_root=self.root)
        self.assertEqual(compiled, "com/example/generated/SampleRowFactory.class")

        # 2. Real Android SDK android.jar path whenever Android SDK is installed on the host.
        real_android_jar = _find_android_jar(repo_root=None)
        if real_android_jar is not None:
            compiled_sdk = compile_generated_factory(
                generated, core_aar, android_jar=real_android_jar
            )
            self.assertEqual(compiled_sdk, "com/example/generated/SampleRowFactory.class")

    def test_compile_generated_factory_rejects_broken_code_warnings_and_missing_or_mismatched_core(self):
        core_aar = self._build_core_aar()
        env_without_sdk = {
            k: v for k, v in os.environ.items() if k not in ("ANDROID_HOME", "ANDROID_SDK_ROOT")
        }

        # Syntax / unresolved symbol error in generated factory.
        broken = self.root / "BrokenFactory.java"
        broken.write_text(
            self._valid_sample_row_factory_source().replace("SampleRowFactory", "BrokenFactory").replace(
                "v1.setId(R.id.title);", "v1.nonExistentMethod(R.id.title);"
            ),
            encoding="utf-8",
        )
        with mock.patch.dict(os.environ, env_without_sdk, clear=True):
            with self.assertRaisesRegex(ValueError, "javac failed"):
                compile_generated_factory(broken, core_aar, repo_root=self.root)

        # Compiler warning (redundant cast / rawtypes) must fail under -Xlint:all -Werror.
        warning_factory = self.root / "WarningFactory.java"
        warning_factory.write_text(
            self._valid_sample_row_factory_source()
            .replace("SampleRowFactory", "WarningFactory")
            .replace("return root;", "final LinearLayout redundant = (LinearLayout) root; return redundant;"),
            encoding="utf-8",
        )
        with mock.patch.dict(os.environ, env_without_sdk, clear=True):
            with self.assertRaisesRegex(ValueError, "javac failed"):
                compile_generated_factory(warning_factory, core_aar, repo_root=self.root)

        # Core AAR missing TypedViewFactory.
        missing_type_aar = self._build_core_aar(
            "parchment-missing-type.aar", include_typed_view_factory=False
        )
        valid = self.root / "SampleRowFactory.java"
        valid.write_text(self._valid_sample_row_factory_source(), encoding="utf-8")
        with mock.patch.dict(os.environ, env_without_sdk, clear=True):
            with self.assertRaisesRegex(ValueError, "javac failed"):
                compile_generated_factory(valid, missing_type_aar, repo_root=self.root)

        # Core AAR with binary-incompatible TypedViewFactory signature.
        bad_sig_aar = self._build_core_aar(
            "parchment-bad-sig.aar",
            signature="@NonNull View createView(@NonNull Context context);",
        )
        with mock.patch.dict(os.environ, env_without_sdk, clear=True):
            with self.assertRaisesRegex(ValueError, "javac failed"):
                compile_generated_factory(valid, bad_sig_aar, repo_root=self.root)

        # Missing AAR and AAR without classes.jar.
        with self.assertRaisesRegex(ValueError, "missing core AAR"):
            compile_generated_factory(valid, self.root / "nonexistent.aar", repo_root=self.root)

        empty_aar = self.root / "empty.aar"
        with ZipFile(empty_aar, "w") as zf:
            zf.writestr("AndroidManifest.xml", "<manifest/>")
        with self.assertRaisesRegex(ValueError, "classes.jar"):
            compile_generated_factory(valid, empty_aar, repo_root=self.root)

    def test_find_android_jar_picks_highest_api_and_supports_local_properties(self):
        sdk_dir = self.root / "fake-sdk"
        for api in ("android-9", "android-35", "android-36", "android-37.1", "android-Baklava"):
            jar = sdk_dir / "platforms" / api / "android.jar"
            jar.parent.mkdir(parents=True, exist_ok=True)
            jar.write_bytes(b"PK")

        with mock.patch.dict(os.environ, {"ANDROID_HOME": str(sdk_dir)}, clear=True):
            found = _find_android_jar(repo_root=self.root)
        self.assertEqual(found, sdk_dir / "platforms" / "android-37.1" / "android.jar")

        # Fallback to local.properties when env vars are unset.
        (self.root / "local.properties").write_text(f"sdk.dir={sdk_dir}\n", encoding="utf-8")
        with mock.patch.dict(os.environ, {}, clear=True):
            found_local = _find_android_jar(repo_root=self.root)
        self.assertEqual(found_local, sdk_dir / "platforms" / "android-37.1" / "android.jar")

        (self.root / "local.properties").unlink()
        with mock.patch.dict(os.environ, {}, clear=True):
            self.assertIsNone(_find_android_jar(repo_root=self.root))

    def test_verify_consumer_resolution_compiles_generated_factory_against_staged_core_aar(self):
        generated_path = self.root / "SampleRowFactory.java"
        generated_path.write_text(self._valid_sample_row_factory_source(), encoding="utf-8")
        expected_core_aar = (
            self.repo.resolve() / "mobi" / "parchment" / "parchment" / self.version / f"parchment-{self.version}.aar"
        )
        compile_calls = []

        def fake_compile(generated, core_aar, *, repo_root=None):
            compile_calls.append((generated, core_aar, repo_root))
            return "com/example/generated/SampleRowFactory.class"

        with (
            mock.patch("verify_consumer_archives.check_bom_directory") as check_bom,
            mock.patch("verify_consumer_archives.prepare_pom_repository"),
            mock.patch("verify_consumer_archives.verify_kotlin_publications"),
            mock.patch("verify_consumer_archives._run_consumer", return_value={}),
            mock.patch(
                "verify_consumer_archives.verify_manifest",
                return_value={"library": 1, "recyclerview": 1, "adpf": 1, "layout-compiler": 1,
                              "compose": 1, "compose-native": 1, "coroutines": 1},
            ),
            mock.patch(
                "verify_consumer_archives._run_gradle_plugin_consumer",
                return_value=generated_path,
            ),
            mock.patch("verify_consumer_archives.verify_generated_factory"),
            mock.patch(
                "verify_consumer_archives.compile_generated_factory",
                side_effect=fake_compile,
            ),
        ):
            verify_consumer_resolution(self.repo, self.version, self.root / "gradlew", self.root)

        check_bom.assert_called_once_with(self.repo.resolve() / "mobi/parchment/parchment-bom" / self.version, self.version)
        self.assertEqual(len(compile_calls), 1)
        self.assertEqual(compile_calls[0][0], generated_path)
        self.assertEqual(compile_calls[0][1], expected_core_aar)
        self.assertEqual(compile_calls[0][2], self.root.resolve())
