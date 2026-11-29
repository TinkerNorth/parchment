import shutil
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

from check_version_consistency import check_versions


class VersionConsistencyTest(unittest.TestCase):
    properties = "VERSION_NAME=2.3.0\n"
    candidate = "## [2.3.0] - In preparation\n## [2.2.0] - 2026-09-17\n"
    released = "## [2.3.0] - 2026-12-01\n## [2.2.0] - 2026-09-17\n"

    def snippets(self, direct, catalog):
        return (f'implementation("mobi.parchment:parchment:{direct}")\n'
                f'parchment = {{ group = "mobi.parchment", name = "parchment", version = "{catalog}" }}')

    def test_candidate_build_and_published_install_can_have_different_versions(self):
        readme = self.snippets("2.2.0", "2.2.0")
        check_versions(self.properties, self.candidate, readme, "2.3.0")

    def test_dated_release_supplies_both_install_versions(self):
        readme = self.snippets("2.3.0", "2.3.0")
        check_versions(self.properties, self.released, readme)

    def test_unreleased_notes_may_precede_the_latest_version(self):
        log = "## [Unreleased]\n" + self.released
        check_versions(self.properties, log, self.snippets("2.3.0", "2.3.0"))

    def test_rejects_a_tag_other_than_the_build_version(self):
        with self.assertRaisesRegex(ValueError, "tag"):
            check_versions(self.properties, self.candidate, self.snippets("2.2.0", "2.2.0"), "2.2.0")

    def test_each_install_example_must_point_at_the_published_version(self):
        for versions in [("2.3.0", "2.2.0"), ("2.2.0", "2.3.0")]:
            with self.subTest(versions=versions), self.assertRaisesRegex(ValueError, "README"):
                check_versions(self.properties, self.candidate, self.snippets(*versions))

    def test_missing_install_examples_are_detected(self):
        for line in self.snippets("2.2.0", "2.2.0").splitlines():
            with self.subTest(line=line), self.assertRaisesRegex(ValueError, "README"):
                check_versions(self.properties, self.candidate, line)

    def test_requires_one_valid_build_version_and_a_matching_top_entry(self):
        for properties in ["", "VERSION_NAME=broken", "VERSION_NAME=2.4.0",
                           "VERSION_NAME=2.3.0\nVERSION_NAME=3.0.0"]:
            with self.subTest(properties=properties), self.assertRaises(ValueError):
                check_versions(properties, self.candidate, self.snippets("2.2.0", "2.2.0"))

    def test_candidate_needs_a_published_predecessor(self):
        with self.assertRaisesRegex(ValueError, "published"):
            check_versions(self.properties, "## [2.3.0] - In preparation", "")

    def test_rejects_malformed_or_out_of_order_changelog_entries(self):
        for log in ["", self.candidate.replace("2.2.0", "2.4.0"),
                    self.candidate.replace("2026-09-17", "In preparation"),
                    self.candidate.replace("In preparation", "unknown"),
                    self.candidate.replace("2.2.0", "2.3.0"), self.released + "## [Unreleased]"]:
            with self.subTest(log=log), self.assertRaises(ValueError):
                check_versions(self.properties, log, self.snippets("2.2.0", "2.2.0"))

    def test_impossible_release_dates_cannot_mark_a_version_as_published(self):
        for invalid in ("2026-99-99", "2026-02-29"):
            with self.subTest(date=invalid), self.assertRaisesRegex(ValueError, "date"):
                check_versions(self.properties, self.released.replace("2026-12-01", invalid),
                               self.snippets("2.3.0", "2.3.0"))

    def test_real_leap_day_can_mark_a_published_version(self):
        check_versions(self.properties, self.released.replace("2026-12-01", "2028-02-29"),
                       self.snippets("2.3.0", "2.3.0"))

    def test_cli_refuses_a_sample_with_a_missing_or_independent_version(self):
        source = Path(__file__).with_name("check_version_consistency.py")
        binding = 'versionName = providers.gradleProperty("VERSION_NAME").get()'
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "scripts").mkdir()
            (root / "sample").mkdir()
            script = root / "scripts/check_version_consistency.py"
            shutil.copyfile(source, script)
            (root / "gradle.properties").write_text(self.properties, encoding="utf-8")
            (root / "CHANGELOG.md").write_text(self.candidate, encoding="utf-8")
            (root / "README.md").write_text(self.snippets("2.2.0", "2.2.0"), encoding="utf-8")
            for sample in ("", 'versionName = "2.3.0"', 'versionName = "2.0.0-SNAPSHOT"',
                           binding + '\nversionName = "2.0.0-SNAPSHOT"'):
                with self.subTest(sample=sample):
                    (root / "sample/build.gradle.kts").write_text(sample, encoding="utf-8")
                    result = subprocess.run([sys.executable, str(script), "2.3.0"],
                                            capture_output=True, text=True, check=False)
                    self.assertNotEqual(result.returncode, 0)
                    self.assertIn("sample", result.stderr)

    def test_repository_declares_its_build_and_install_versions_consistently(self):
        root = Path(__file__).resolve().parents[1]
        check_versions((root / "gradle.properties").read_text(encoding="utf-8"),
                       (root / "CHANGELOG.md").read_text(encoding="utf-8"), (root / "README.md").read_text(encoding="utf-8"))
