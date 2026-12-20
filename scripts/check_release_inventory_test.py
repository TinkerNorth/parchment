import hashlib
import json
from pathlib import Path
import tempfile
import unittest
from zipfile import ZipFile

from check_release_inventory import check_bundle, check_components


class ReleaseInventoryTest(unittest.TestCase):
    purl = "pkg:maven/mobi.parchment/parchment@2.3.0?type=aar"
    seed = {"components": [{"purl": purl}]}
    spdx = {"packages": [{"externalRefs": [{"referenceType": "purl", "referenceLocator": purl}]}]}

    def _build_bundle(self, version="2.4.0", bridge_version=None, adpf_version=None, signed=True):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        bundle = Path(temporary.name)
        bridge_version = version if bridge_version is None else bridge_version
        adpf_version = version if adpf_version is None else adpf_version
        all_purls = []
        checksum_lines = []

        def write_zip(name, entries):
            path = bundle / name
            with ZipFile(path, "w") as jar:
                for entry, content in entries.items():
                    jar.writestr(entry, content)
            return path

        for artifact, ver in (
            ("parchment", version),
            ("parchment-recyclerview", bridge_version),
            ("parchment-adpf", adpf_version),
        ):
            aar = write_zip(f"{artifact}-{ver}.aar", {"classes.jar": b"PK\x05\x06" + b"\x00" * 18})
            pom = bundle / f"{artifact}-{ver}.pom"
            pom.write_text("<project/>", encoding="utf-8")
            sources = write_zip(f"{artifact}-{ver}-sources.jar", {"mobi/parchment/Demo.java": "public class Demo {}"})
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
                digest = hashlib.sha256(path.read_bytes()).hexdigest()
                checksum_lines.append(f"{digest} *{path.name}")
                if signed:
                    (bundle / f"{path.name}.sigstore.json").write_text("{}", encoding="utf-8")

        spdx = {
            "packages": [
                {"externalRefs": [{"referenceType": "purl", "referenceLocator": p}]} for p in all_purls
            ]
        }
        cdx = {"components": [{"purl": p} for p in all_purls]}
        (bundle / "parchment.sbom.spdx.json").write_text(json.dumps(spdx), encoding="utf-8")
        (bundle / "parchment.sbom.cdx.json").write_text(json.dumps(cdx), encoding="utf-8")
        (bundle / "SHA256SUMS").write_text("\n".join(checksum_lines) + "\n", encoding="utf-8")
        if signed:
            (bundle / "SHA256SUMS.sigstore.json").write_text("{}", encoding="utf-8")
        return bundle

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

    def test_rejects_missing_sources_or_javadoc_jar(self):
        for missing in (
            "parchment-2.4.0-sources.jar",
            "parchment-recyclerview-2.4.0-javadoc.jar",
            "parchment-adpf-2.4.0-sources.jar",
            "parchment-adpf-2.4.0-javadoc.jar",
        ):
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

    def test_rejects_empty_or_corrupt_companion_archives(self):
        bundle = self._build_bundle()
        javadoc = bundle / "parchment-2.4.0-javadoc.jar"
        with ZipFile(javadoc, "w") as jar:
            jar.writestr("not-index.txt", "oops")
        # Update SHA256SUMS so checksum matches, proving content validation catches it.
        lines = []
        for line in (bundle / "SHA256SUMS").read_text(encoding="utf-8").splitlines():
            if line.endswith(javadoc.name):
                lines.append(f"{hashlib.sha256(javadoc.read_bytes()).hexdigest()} *{javadoc.name}")
            else:
                lines.append(line)
        (bundle / "SHA256SUMS").write_text("\n".join(lines) + "\n", encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "index.html"):
            check_bundle(bundle)

    def test_rejects_missing_companion_sigstore_bundle_when_signed(self):
        bundle = self._build_bundle(signed=True)
        (bundle / "parchment-2.4.0-javadoc.jar.sigstore.json").unlink()
        with self.assertRaisesRegex(ValueError, "sigstore.json"):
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
