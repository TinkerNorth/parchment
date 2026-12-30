import hashlib
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from zipfile import ZipFile

from check_release_inventory import (
    MARKER_ARTIFACT,
    MARKER_GROUP,
    PLUGIN_DESCRIPTOR,
    check_bundle,
    check_components,
)
from rehearse_release_gates import RehearsalConfig, rehearse_release_gates


class ReleaseInventoryTest(unittest.TestCase):
    purl = "pkg:maven/mobi.parchment/parchment@2.3.0?type=aar"
    seed = {"components": [{"purl": purl}]}
    spdx = {"packages": [{"externalRefs": [{"referenceType": "purl", "referenceLocator": purl}]}]}

    def _build_bundle(
        self,
        version="2.4.0",
        bridge_version=None,
        adpf_version=None,
        plugin_version=None,
        marker_version=None,
        signed=True,
    ):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        bundle = Path(temporary.name)
        bridge_version = version if bridge_version is None else bridge_version
        adpf_version = version if adpf_version is None else adpf_version
        plugin_version = version if plugin_version is None else plugin_version
        marker_version = plugin_version if marker_version is None else marker_version
        all_purls = []
        checksum_lines = []

        def write_zip(name, entries):
            path = bundle / name
            with ZipFile(path, "w") as jar:
                for entry, content in entries.items():
                    jar.writestr(entry, content)
            return path

        def record_file(path):
            digest = hashlib.sha256(path.read_bytes()).hexdigest()
            checksum_lines.append(f"{digest} *{path.name}")
            if signed:
                (bundle / f"{path.name}.sigstore.json").write_text("{}", encoding="utf-8")
            return digest

        def write_metadata(artifact, ver):
            metadata = bundle / f"{artifact}-{ver}.module"
            metadata.write_text(json.dumps({
                "formatVersion": "1.1",
                "component": {"group": "mobi.parchment", "module": artifact, "version": ver},
                "variants": [{"name": "runtimeElements"}],
            }), encoding="utf-8")
            record_file(metadata)

        for artifact, ver in (
            ("parchment", version),
            ("parchment-recyclerview", bridge_version),
            ("parchment-adpf", adpf_version),
            ("parchment-compose", version),
            ("parchment-compose-native", version),
            ("parchment-coroutines", version),
        ):
            aar = write_zip(f"{artifact}-{ver}.aar", {"classes.jar": b"PK\x05\x06" + b"\x00" * 18})
            pom = bundle / f"{artifact}-{ver}.pom"
            pom.write_text("<project/>", encoding="utf-8")
            write_metadata(artifact, ver)
            extension = "kt" if artifact.startswith(("parchment-compose", "parchment-coroutines")) else "java"
            sources = write_zip(f"{artifact}-{ver}-sources.jar", {f"mobi/parchment/Demo.{extension}": "public class Demo {}"})
            javadoc = write_zip(f"{artifact}-{ver}-javadoc.jar", {"index.html": "<title>API</title>"})
            purl = f"pkg:maven/mobi.parchment/{artifact}@{ver}?type=aar"
            all_purls.append(purl)
            seed = {
                "components": [
                    {
                        "type": "library",
                        "group": "mobi.parchment",
                        "name": artifact,
                        "version": ver,
                        "purl": purl,
                        "hashes": [{"alg": "SHA-256", "content": hashlib.sha256(aar.read_bytes()).hexdigest()}],
                    }
                ]
            }
            (bundle / f"{artifact}-components.cdx.json").write_text(json.dumps(seed), encoding="utf-8")
            for path in (aar, pom, sources, javadoc):
                record_file(path)

        bom = bundle / f"parchment-bom-{version}.pom"
        bom.write_text("<project><packaging>pom</packaging></project>", encoding="utf-8")
        purl = f"pkg:maven/mobi.parchment/parchment-bom@{version}?type=pom"
        all_purls.append(purl)
        bom_seed = {"components": [{
            "type": "library", "group": "mobi.parchment", "name": "parchment-bom", "version": version,
            "purl": purl, "hashes": [{"alg": "SHA-256", "content": record_file(bom)}],
        }]}
        (bundle / "parchment-bom-components.cdx.json").write_text(json.dumps(bom_seed), encoding="utf-8")
        write_metadata("parchment-bom", version)
        write_metadata("parchment-layout-compiler", plugin_version)
        plugin_jar = write_zip(
            f"parchment-layout-compiler-{plugin_version}.jar",
            {
                PLUGIN_DESCRIPTOR: "implementation-class=mobi.parchment.layoutcompiler.ParchmentLayoutCompilerPlugin\n",
                "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin.class": b"\xca\xfe\xba\xbe",
            },
        )
        plugin_pom = bundle / f"parchment-layout-compiler-{plugin_version}.pom"
        plugin_pom.write_text("<project/>", encoding="utf-8")
        plugin_sources = write_zip(
            f"parchment-layout-compiler-{plugin_version}-sources.jar",
            {"mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin.java": "public class Plugin {}"},
        )
        plugin_javadoc = write_zip(
            f"parchment-layout-compiler-{plugin_version}-javadoc.jar",
            {"index.html": "<title>API</title>"},
        )
        marker_pom = bundle / f"{MARKER_ARTIFACT}-{marker_version}.pom"
        marker_pom.write_text("<project><packaging>pom</packaging></project>", encoding="utf-8")

        plugin_purl = f"pkg:maven/mobi.parchment/parchment-layout-compiler@{plugin_version}"
        marker_purl = f"pkg:maven/{MARKER_GROUP}/{MARKER_ARTIFACT}@{marker_version}?type=pom"
        all_purls.extend((plugin_purl, marker_purl))
        plugin_seed = {
            "components": [
                {
                    "type": "library",
                    "group": "mobi.parchment",
                    "name": "parchment-layout-compiler",
                    "version": plugin_version,
                    "purl": plugin_purl,
                    "hashes": [{"alg": "SHA-256", "content": hashlib.sha256(plugin_jar.read_bytes()).hexdigest()}],
                },
                {
                    "type": "library",
                    "group": MARKER_GROUP,
                    "name": MARKER_ARTIFACT,
                    "version": marker_version,
                    "purl": marker_purl,
                    "hashes": [{"alg": "SHA-256", "content": hashlib.sha256(marker_pom.read_bytes()).hexdigest()}],
                },
            ]
        }
        (bundle / "parchment-layout-compiler-components.cdx.json").write_text(
            json.dumps(plugin_seed), encoding="utf-8"
        )
        for path in (plugin_jar, plugin_pom, plugin_sources, plugin_javadoc, marker_pom):
            record_file(path)

        spdx = {
            "packages": [
                {"externalRefs": [{"referenceType": "purl", "referenceLocator": p}]} for p in all_purls
            ]
        }
        cdx = {"components": [{"purl": p} for p in all_purls]}
        (bundle / "parchment.sbom.spdx.json").write_text(json.dumps(spdx), encoding="utf-8")
        (bundle / "parchment.sbom.cdx.json").write_text(json.dumps(cdx), encoding="utf-8")
        for path in bundle.glob("*.json"):
            if not path.name.endswith(".sigstore.json"):
                record_file(path)
        (bundle / "SHA256SUMS").write_text("\n".join(checksum_lines) + "\n", encoding="utf-8")
        if signed:
            (bundle / "SHA256SUMS.sigstore.json").write_text("{}", encoding="utf-8")
        return bundle

    def _update_sha256sums(self, bundle, path):
        digest = hashlib.sha256(path.read_bytes()).hexdigest()
        lines = []
        for line in (bundle / "SHA256SUMS").read_text(encoding="utf-8").splitlines():
            if line.endswith(f"*{path.name}"):
                lines.append(f"{digest} *{path.name}")
            else:
                lines.append(line)
        (bundle / "SHA256SUMS").write_text("\n".join(lines) + "\n", encoding="utf-8")
        return digest

    def test_accepts_two_inventories_that_include_the_maven_component(self):
        check_components(self.seed, self.spdx, self.seed)

    def test_refuses_an_empty_component_inventory(self):
        with self.assertRaisesRegex(ValueError, "no Maven components"):
            check_components({"components": []}, self.spdx, self.seed)

    def test_refuses_an_spdx_with_only_the_source_repository(self):
        with self.assertRaisesRegex(ValueError, "SPDX"):
            check_components(self.seed, {"packages": [{"name": "parchment"}]}, self.seed)

    def test_refuses_a_cyclonedx_with_only_the_source_repository(self):
        with self.assertRaisesRegex(ValueError, "CycloneDX"):
            check_components(self.seed, self.spdx, {"components": []})

    def test_accepts_complete_bundle_with_companion_jars_checksums_and_signatures(self):
        bundle = self._build_bundle()
        check_bundle(bundle)

    def test_allows_separately_downloaded_tag_provenance(self):
        bundle = self._build_bundle()
        (bundle / "parchment.intoto.jsonl").write_text("{}\n", encoding="utf-8")
        check_bundle(bundle)

    def test_rejects_extra_payload_even_with_checksum_and_signature(self):
        bundle = self._build_bundle()
        stale = bundle / "parchment-compose-2.3.0.aar"
        stale.write_bytes((bundle / "parchment-compose-2.4.0.aar").read_bytes())
        (bundle / f"{stale.name}.sigstore.json").write_text("{}", encoding="utf-8")
        with (bundle / "SHA256SUMS").open("a", encoding="utf-8") as sums:
            sums.write(f"{hashlib.sha256(stale.read_bytes()).hexdigest()} *{stale.name}\n")
        with self.assertRaisesRegex(ValueError, stale.name):
            check_bundle(bundle)

    def test_rejects_unlisted_files_or_orphaned_checksums(self):
        for name in ("other.pom", "other.sigstore.json", "other.intoto.jsonl"):
            with self.subTest(name=name):
                bundle = self._build_bundle()
                (bundle / name).write_bytes(b"extra")
                with self.assertRaisesRegex(ValueError, name):
                    check_bundle(bundle)
        bundle = self._build_bundle()
        with (bundle / "SHA256SUMS").open("a", encoding="utf-8") as sums:
            sums.write(f"{'0' * 64} *extra.module\n")
        with self.assertRaisesRegex(ValueError, "extra.module"):
            check_bundle(bundle)

    def test_offline_rehearsal_requires_the_same_staged_maven_payloads(self):
        version = "3.2.0-rc1"
        bundle = self._build_bundle(version=version)
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        repo = Path(temporary.name)
        staged = {}
        for path in bundle.iterdir():
            if path.suffix not in (".aar", ".jar", ".pom", ".module"):
                continue
            artifact = path.name.split(f"-{version}")[0]
            group = MARKER_GROUP if artifact == MARKER_ARTIFACT else "mobi.parchment"
            target = repo / group.replace(".", "/") / artifact / version / path.name
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(path.read_bytes())
            staged[path.name] = target
        self.assertEqual(len(staged), 38)
        config = RehearsalConfig(
            repo=repo, version=version, gates=("release-artifacts",), release_bundle=bundle,
        )
        self.assertTrue(rehearse_release_gates(config).passed)
        for name in (
            f"parchment-compose-{version}.aar",
            f"parchment-coroutines-{version}-sources.jar",
            f"parchment-layout-compiler-{version}-javadoc.jar",
            f"parchment-bom-{version}.module",
            f"{MARKER_ARTIFACT}-{version}.pom",
        ):
            with self.subTest(name=name):
                path = staged[name]
                payload = path.read_bytes()
                path.write_bytes(payload[::-1])
                report = rehearse_release_gates(config)
                path.write_bytes(payload)
                self.assertFalse(report.passed)
                self.assertIn(name, report.results[0].output_excerpt)
        missing = f"parchment-{version}.pom"
        staged[missing].unlink()
        report = rehearse_release_gates(config)
        self.assertFalse(report.passed)
        self.assertIn(missing, report.results[0].output_excerpt)

    def test_cli_requires_bundle_to_match_requested_version(self):
        bundle = self._build_bundle(version="3.2.0")
        script = Path(__file__).with_name("check_release_inventory.py")
        command = [sys.executable, "-I", "-B", str(script), str(bundle), "--version"]
        candidate = subprocess.run([*command, "3.2.0"], capture_output=True, text=True)
        self.assertEqual(candidate.returncode, 0, candidate.stderr)
        stale = subprocess.run([*command, "3.2.1"], capture_output=True, text=True)
        self.assertEqual(stale.returncode, 1, stale.stderr)
        self.assertIn("3.2.0", stale.stderr)
        self.assertIn("3.2.1", stale.stderr)

    def test_rebuild_must_match_both_file_sets_and_every_byte(self):
        from check_release_inventory import compare_rebuilt
        bundle = self._build_bundle()
        rebuilt = bundle / "rebuilt"
        rebuilt.mkdir()
        for entry in bundle.iterdir():
            if entry.name.endswith((".jar", ".aar", ".module", ".pom", "-components.cdx.json")):
                (rebuilt / entry.name).write_bytes(entry.read_bytes())
        compare_rebuilt(bundle, rebuilt)
        metadata = rebuilt / "parchment-compose-2.4.0.module"
        metadata.write_bytes(b"changed")
        with self.assertRaisesRegex(ValueError, "differs.*module"):
            compare_rebuilt(bundle, rebuilt)
        metadata.unlink()
        with self.assertRaisesRegex(ValueError, "missing.*parchment-compose-2.4.0.module"):
            compare_rebuilt(bundle, rebuilt)
        (rebuilt / "unexpected.jar").write_bytes(b"extra")
        with self.assertRaisesRegex(ValueError, "unexpected.jar"):
            compare_rebuilt(bundle, rebuilt)

    def test_signed_module_metadata_must_describe_its_actual_component(self):
        bundle = self._build_bundle()
        metadata = bundle / "parchment-compose-2.4.0.module"
        metadata.write_bytes((bundle / "parchment-adpf-2.4.0.module").read_bytes())
        self._update_sha256sums(bundle, metadata)
        with self.assertRaisesRegex(ValueError, "parchment-compose-2.4.0.module"):
            check_bundle(bundle)

    def test_kotlin_companion_rejects_java_only_sources(self):
        bundle = self._build_bundle()
        sources = bundle / "parchment-compose-native-2.4.0-sources.jar"
        with ZipFile(sources, "w") as jar:
            jar.writestr("Fake.java", "class Fake {}")
        self._update_sha256sums(bundle, sources)
        with self.assertRaisesRegex(ValueError, "no Kotlin sources"):
            check_bundle(bundle)

    def test_rejects_missing_sources_javadoc_plugin_or_marker_pom(self):
        for missing in (
            "parchment-2.4.0-sources.jar",
            "parchment-recyclerview-2.4.0-javadoc.jar",
            "parchment-adpf-2.4.0-sources.jar",
            "parchment-adpf-2.4.0-javadoc.jar",
            "parchment-layout-compiler-2.4.0.jar",
            "parchment-layout-compiler-2.4.0-sources.jar",
            "parchment-layout-compiler-2.4.0-javadoc.jar",
            f"{MARKER_ARTIFACT}-2.4.0.pom",
        ):
            with self.subTest(missing=missing):
                bundle = self._build_bundle()
                (bundle / missing).unlink()
                with self.assertRaisesRegex(ValueError, missing):
                    check_bundle(bundle)

    def test_rejects_missing_or_mismatched_sha256sums_entry(self):
        bundle = self._build_bundle()
        sums = (bundle / "SHA256SUMS").read_text(encoding="utf-8")
        (bundle / "SHA256SUMS").write_text(
            sums.replace("parchment-2.4.0-javadoc.jar", "other.jar"), encoding="utf-8"
        )
        with self.assertRaisesRegex(ValueError, "SHA256SUMS"):
            check_bundle(bundle)

        bundle2 = self._build_bundle()
        (bundle2 / "parchment-2.4.0-sources.jar").write_bytes(b"tampered")
        with self.assertRaisesRegex(ValueError, "checksum|SHA256SUMS|corrupt|zip"):
            check_bundle(bundle2)

    def test_rejects_empty_or_corrupt_companion_archives_and_invalid_plugin_jar(self):
        bundle = self._build_bundle()
        javadoc = bundle / "parchment-2.4.0-javadoc.jar"
        with ZipFile(javadoc, "w") as jar:
            jar.writestr("not-index.txt", "oops")
        self._update_sha256sums(bundle, javadoc)
        with self.assertRaisesRegex(ValueError, "index.html"):
            check_bundle(bundle)

        # Plugin JAR missing Gradle plugin descriptor
        bundle_no_desc = self._build_bundle()
        plugin_jar = bundle_no_desc / "parchment-layout-compiler-2.4.0.jar"
        with ZipFile(plugin_jar, "w") as jar:
            jar.writestr("mobi/parchment/layoutcompiler/Plugin.class", b"\xca\xfe\xba\xbe")
        new_digest = self._update_sha256sums(bundle_no_desc, plugin_jar)
        seed_path = bundle_no_desc / "parchment-layout-compiler-components.cdx.json"
        seed = json.loads(seed_path.read_text(encoding="utf-8"))
        seed["components"][0]["hashes"][0]["content"] = new_digest
        seed_path.write_text(json.dumps(seed), encoding="utf-8")
        self._update_sha256sums(bundle_no_desc, seed_path)
        with self.assertRaisesRegex(ValueError, PLUGIN_DESCRIPTOR):
            check_bundle(bundle_no_desc)

        # Plugin JAR with descriptor but no .class files
        bundle_no_classes = self._build_bundle()
        plugin_jar = bundle_no_classes / "parchment-layout-compiler-2.4.0.jar"
        with ZipFile(plugin_jar, "w") as jar:
            jar.writestr(PLUGIN_DESCRIPTOR, "implementation-class=x\n")
        new_digest = self._update_sha256sums(bundle_no_classes, plugin_jar)
        seed_path = bundle_no_classes / "parchment-layout-compiler-components.cdx.json"
        seed = json.loads(seed_path.read_text(encoding="utf-8"))
        seed["components"][0]["hashes"][0]["content"] = new_digest
        seed_path.write_text(json.dumps(seed), encoding="utf-8")
        self._update_sha256sums(bundle_no_classes, seed_path)
        with self.assertRaisesRegex(ValueError, "compiled classes"):
            check_bundle(bundle_no_classes)

    def test_empty_sources_and_corrupt_documentation_fail_even_with_updated_checksums(self):
        for artifact, extension in (("parchment", "java"), ("parchment-coroutines", "kt")):
            with self.subTest(artifact=artifact):
                bundle = self._build_bundle()
                path = bundle / f"{artifact}-2.4.0-sources.jar"
                with ZipFile(path, "w") as jar:
                    jar.writestr(f"mobi/parchment/Demo.{extension}", b"")
                self._update_sha256sums(bundle, path)
                with self.assertRaisesRegex(ValueError, "contains no .* sources"):
                    check_bundle(bundle)
        bundle = self._build_bundle()
        docs = bundle / "parchment-compose-native-2.4.0-javadoc.jar"
        docs.write_bytes(docs.read_bytes()[:-22])  # Truncate the ZIP end-of-central-directory record.
        self._update_sha256sums(bundle, docs)
        with self.assertRaisesRegex(ValueError, "javadoc.jar is not a valid zip"):
            check_bundle(bundle)

    def test_rejects_wrong_plugin_or_marker_purl_and_inventory_hash_mismatch(self):
        bundle_bad_purl = self._build_bundle()
        seed_path = bundle_bad_purl / "parchment-layout-compiler-components.cdx.json"
        seed = json.loads(seed_path.read_text(encoding="utf-8"))
        wrong_purl = "pkg:maven/mobi.parchment/parchment-layout-compiler@2.4.0?type=jar"
        seed["components"][0]["purl"] = wrong_purl
        seed_path.write_text(json.dumps(seed), encoding="utf-8")
        self._update_sha256sums(bundle_bad_purl, seed_path)
        for sbom_name in ("parchment.sbom.spdx.json", "parchment.sbom.cdx.json"):
            sbom_path = bundle_bad_purl / sbom_name
            sbom_path.write_text(
                sbom_path.read_text(encoding="utf-8").replace(
                    "pkg:maven/mobi.parchment/parchment-layout-compiler@2.4.0", wrong_purl
                ),
                encoding="utf-8",
            )
            self._update_sha256sums(bundle_bad_purl, sbom_path)
        with self.assertRaisesRegex(ValueError, "PURL"):
            check_bundle(bundle_bad_purl)

        bundle_bad_marker_hash = self._build_bundle()
        seed_path = bundle_bad_marker_hash / "parchment-layout-compiler-components.cdx.json"
        seed = json.loads(seed_path.read_text(encoding="utf-8"))
        seed["components"][1]["hashes"][0]["content"] = "0" * 64
        seed_path.write_text(json.dumps(seed), encoding="utf-8")
        self._update_sha256sums(bundle_bad_marker_hash, seed_path)
        with self.assertRaisesRegex(ValueError, "Inventory hash mismatch"):
            check_bundle(bundle_bad_marker_hash)

    def test_rejects_missing_companion_or_marker_sigstore_bundle_when_signed(self):
        for missing_sig in (
            "parchment.sbom.spdx.json.sigstore.json",
            "parchment.sbom.cdx.json.sigstore.json",
            "parchment-compose-native-components.cdx.json.sigstore.json",
            "parchment-bom-components.cdx.json.sigstore.json",
            "parchment-2.4.0-javadoc.jar.sigstore.json",
            "parchment-layout-compiler-2.4.0.jar.sigstore.json",
            f"{MARKER_ARTIFACT}-2.4.0.pom.sigstore.json",
        ):
            with self.subTest(missing_sig=missing_sig):
                bundle = self._build_bundle(signed=True)
                (bundle / missing_sig).unlink()
                with self.assertRaisesRegex(ValueError, "sigstore.json"):
                    check_bundle(bundle)

    def test_rejects_inventory_changes_even_when_the_same_purls_are_present(self):
        for name in (
            "parchment.sbom.spdx.json", "parchment.sbom.cdx.json",
            "parchment-compose-components.cdx.json", "parchment-bom-components.cdx.json",
        ):
            with self.subTest(file=name):
                bundle = self._build_bundle()
                path = bundle / name
                path.write_bytes(path.read_bytes() + b"\n")
                with self.assertRaisesRegex(ValueError, f"checksum mismatch for {name}"):
                    check_bundle(bundle)

    def test_rejects_missing_or_empty_sha256sums_sigstore_bundle(self):
        bundle = self._build_bundle(signed=True)
        (bundle / "SHA256SUMS.sigstore.json").unlink()
        with self.assertRaisesRegex(ValueError, "SHA256SUMS.sigstore.json"):
            check_bundle(bundle)

        bundle_empty_sums_sig = self._build_bundle(signed=True)
        (bundle_empty_sums_sig / "SHA256SUMS.sigstore.json").write_text("", encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "SHA256SUMS.sigstore.json"):
            check_bundle(bundle_empty_sums_sig)

        unsigned_bundle = self._build_bundle(signed=False)
        with self.assertRaisesRegex(ValueError, "SHA256SUMS.sigstore.json"):
            check_bundle(unsigned_bundle)

        bundle_empty_companion_sig = self._build_bundle(signed=True)
        (bundle_empty_companion_sig / "parchment-2.4.0-sources.jar.sigstore.json").write_text("", encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "parchment-2.4.0-sources.jar.sigstore.json"):
            check_bundle(bundle_empty_companion_sig)

    def test_rejects_version_mismatch_between_artifacts(self):
        bundle = self._build_bundle(version="2.4.0", bridge_version="2.5.0")
        with self.assertRaisesRegex(ValueError, "version"):
            check_bundle(bundle)
        bundle_adpf = self._build_bundle(version="2.4.0", adpf_version="2.5.0")
        with self.assertRaisesRegex(ValueError, "version"):
            check_bundle(bundle_adpf)
        bundle_plugin = self._build_bundle(version="2.4.0", plugin_version="2.5.0")
        with self.assertRaisesRegex(ValueError, "version"):
            check_bundle(bundle_plugin)
        bundle_marker = self._build_bundle(version="2.4.0", marker_version="2.5.0")
        with self.assertRaisesRegex(ValueError, "version"):
            check_bundle(bundle_marker)
