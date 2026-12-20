from pathlib import Path
import tempfile
import unittest
from unittest import mock

from verify_consumer_archives import (
    _kotlin_string,
    _run_consumer,
    metadata_consumer_build_script,
    pom_consumer_build_script,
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
        for artifact in ("parchment", "parchment-recyclerview", "parchment-adpf"):
            manifest[artifact] = {}
            self._stage_file(artifact, ".aar", b"aar-bytes")
            for kind in ("sources", "javadoc"):
                staged = self._stage_file(artifact, f"-{kind}.jar", f"{artifact}-{kind}".encode())
                resolved = self.resolved_dir / f"resolved-{artifact}-{kind}.jar"
                resolved.write_bytes(b"tampered" if (tamper_resolved and kind == "javadoc") else staged.read_bytes())
                manifest[artifact][kind] = str(resolved)
        return manifest

    def test_consumer_build_scripts_are_strictly_offline_and_cover_both_modes(self):
        meta_script = metadata_consumer_build_script(self.repo, self.version, self.root / "out.json")
        pom_script = pom_consumer_build_script(self.repo, self.version, self.root / "out.json")
        for script in (meta_script, pom_script):
            self.assertNotIn("mavenCentral", script)
            self.assertNotIn("google()", script)
            self.assertNotIn("https://", script)
            self.assertNotIn("groovy.", script)
            self.assertIn("parchment-recyclerview", script)
            self.assertIn("parchment-adpf", script)
        self.assertIn("DocsType.SOURCES", meta_script)
        self.assertIn("DocsType.JAVADOC", meta_script)
        self.assertIn("releaseJavadocElements", meta_script)
        self.assertIn("isTransitive = false", meta_script)
        self.assertIn("mavenPom()", pom_script)
        self.assertIn("ignoreGradleMetadataRedirection()", pom_script)
        self.assertIn("createArtifactResolutionQuery", pom_script)
        self.assertIn("SourcesArtifact", pom_script)
        self.assertIn("JavadocArtifact", pom_script)

    def test_verify_manifest_accepts_matching_digests_and_invokes_archive_checker(self):
        manifest = self._stage_and_resolve()
        checked = []

        def fake_checker(module, version, aar, sources, javadoc, repo_root):
            checked.append((module, version, aar.name, sources.name, javadoc.name))
            return 10

        counts = verify_manifest(
            "gradle-metadata",
            manifest,
            self.repo,
            self.version,
            self.root,
            archive_checker=fake_checker,
        )
        self.assertEqual(counts, {"library": 10, "recyclerview": 10, "adpf": 10})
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

    def test_kotlin_strings_escape_dollar_interpolation(self):
        self.assertEqual(_kotlin_string(r'a$b\c"d'), r'"a\$b\\c\"d"')
        dollar_repo = self.root / "repo$cost"
        dollar_repo.mkdir()
        dollar_out = self.root / "out$var.json"
        for script in (
            metadata_consumer_build_script(dollar_repo, self.version, dollar_out),
            pom_consumer_build_script(dollar_repo, self.version, dollar_out),
        ):
            self.assertIn("repo%24cost", script)
            self.assertIn(r"out\$var.json", script)
            self.assertNotIn("repo$cost", script)
            self.assertNotIn("out$var.json", script)
