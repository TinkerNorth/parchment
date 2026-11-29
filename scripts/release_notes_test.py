import pathlib
import tempfile
import unittest

from release_notes import release_notes


class ReleaseNotesTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.changelog = pathlib.Path(self.temp.name) / "CHANGELOG.md"
        self.changelog.write_text(
            "## [Unreleased]\n\nNext\n\n## [2.3.0] - In preparation\n\n"
            "### Fixed\n\nOne thing.\n\n## [2.2.0] - 2026-09-17\n\nOlder.\n",
            encoding="utf-8",
        )

    def test_returns_only_the_selected_version(self):
        self.assertEqual(release_notes(self.changelog, "2.3.0"), "### Fixed\n\nOne thing.")

    def test_returns_the_last_section(self):
        self.assertEqual(release_notes(self.changelog, "2.2.0"), "Older.")

    def test_refuses_an_absent_version(self):
        with self.assertRaises(ValueError):
            release_notes(self.changelog, "2.4.0")

    def test_refuses_an_empty_section(self):
        self.changelog.write_text("## [2.3.0]\n\n## [2.2.0]\nOlder.\n", encoding="utf-8")
        with self.assertRaises(ValueError):
            release_notes(self.changelog, "2.3.0")
