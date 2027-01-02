# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Tests for scripts/security-allowlist.py check and osv-config gates."""

from __future__ import annotations

import datetime
import importlib.util
import io
from pathlib import Path
import sys
import tempfile
import types
import unittest
from unittest.mock import patch


SCRIPT_PATH = Path(__file__).resolve().with_name("security-allowlist.py")


def _load_security_allowlist():
    stub_yaml = types.ModuleType("yaml")
    stub_yaml.safe_load = lambda text: None
    with patch.dict(sys.modules, {"yaml": sys.modules.get("yaml", stub_yaml)}):
        spec = importlib.util.spec_from_file_location("security_allowlist_mod", SCRIPT_PATH)
        assert spec is not None and spec.loader is not None
        module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(module)
        return module


class SecurityAllowlistTest(unittest.TestCase):
    def setUp(self) -> None:
        self.mod = _load_security_allowlist()
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.root = Path(scratch.name)
        self.today = datetime.date(2026, 6, 1)

    def _write(self, name: str, content: str) -> Path:
        path = self.root / name
        path.write_text(content, encoding="utf-8")
        return path

    def test_load_entries_handles_missing_empty_and_malformed_top_level(self) -> None:
        missing = self.root / "missing.yaml"
        self.assertEqual(self.mod.load_entries(missing), [])

        existing = self._write("allow.yaml", "placeholder")
        out = io.StringIO()
        with patch.object(self.mod.yaml, "safe_load", return_value=None):
            self.assertEqual(self.mod.load_entries(existing, out=out), [])

        with patch.object(self.mod.yaml, "safe_load", return_value=["not", "a", "dict"]):
            self.assertIsNone(self.mod.load_entries(existing, out=out))
            self.assertIn("must be a mapping", out.getvalue())

        out2 = io.StringIO()
        with patch.object(self.mod.yaml, "safe_load", return_value={"exceptions": "bad"}):
            self.assertIsNone(self.mod.load_entries(existing, out=out2))
            self.assertIn("'exceptions' must be a list", out2.getvalue())

        with patch.object(self.mod.yaml, "safe_load", return_value={"exceptions": [{"cve": "CVE-1"}]}):
            self.assertEqual(self.mod.load_entries(existing), [{"cve": "CVE-1"}])

    def test_expiry_of_and_entry_errors_cover_all_validation_branches(self) -> None:
        self.assertEqual(self.mod.expiry_of({"expires": datetime.date(2026, 7, 1)}), datetime.date(2026, 7, 1))
        self.assertEqual(self.mod.expiry_of({"expires": "2026-07-01"}), datetime.date(2026, 7, 1))
        self.assertIsNone(self.mod.expiry_of({"expires": "not-a-date"}))
        self.assertIsNone(self.mod.expiry_of({"expires": 12345}))

        self.assertEqual(self.mod.entry_errors("bad", 0, self.today), ["entry #0 is not a mapping"])

        missing_fields = self.mod.entry_errors({}, 1, self.today)
        self.assertEqual(len(missing_fields), 4)
        self.assertTrue(all("entry #1: missing required field" in err for err in missing_fields))

        bad_date = self.mod.entry_errors(
            {"cve": "CVE-1", "reason": "ok", "owner": "team", "expires": "nope"}, 0, self.today
        )
        self.assertEqual(bad_date, ["CVE-1: expires must be a YYYY-MM-DD date"])

        past = self.mod.entry_errors(
            {"cve": "CVE-2", "reason": "ok", "owner": "team", "expires": "2026-05-01"}, 0, self.today
        )
        self.assertIn("expired on 2026-05-01", past[0])

        too_far = self.mod.entry_errors(
            {"cve": "CVE-3", "reason": "ok", "owner": "team", "expires": "2026-12-31"}, 0, self.today
        )
        self.assertIn("more than 90 days out", too_far[0])

        valid = self.mod.entry_errors(
            {"cve": "CVE-4", "reason": "ok", "owner": "team", "expires": "2026-07-01"}, 0, self.today
        )
        self.assertEqual(valid, [])

    def test_check_reports_pass_and_failure(self) -> None:
        allow = self._write("allow.yaml", "stub")
        future = (datetime.date.today() + datetime.timedelta(days=10)).isoformat()
        good_payload = {
            "exceptions": [
                {"cve": "GHSA-1", "reason": "accepted", "owner": "sec", "expires": future},
            ]
        }
        out = io.StringIO()
        with patch.object(self.mod.yaml, "safe_load", return_value=good_payload):
            self.assertEqual(self.mod.check(allow, out=out), 0)
        self.assertIn("1 exception(s), all current.", out.getvalue())

        bad_out = io.StringIO()
        with patch.object(self.mod.yaml, "safe_load", return_value={"exceptions": [{"cve": "GHSA-2"}]}):
            self.assertEqual(self.mod.check(allow, out=bad_out), 1)
        self.assertIn("::error file=", bad_out.getvalue())

        bad_top = io.StringIO()
        with patch.object(self.mod.yaml, "safe_load", return_value=123):
            self.assertEqual(self.mod.check(allow, out=bad_top), 1)

    def test_osv_config_merges_base_and_rejects_hidden_ignores(self) -> None:
        allow = self._write("allow.yaml", "stub")
        future = (datetime.date.today() + datetime.timedelta(days=15)).isoformat()
        good_payload = {
            "exceptions": [
                {"cve": "GHSA-9999", "reason": 'quoted "reason"', "owner": "sec", "expires": future},
            ]
        }
        base_ok = self._write(
            "base-ok.toml",
            '[[PackageOverrides]]\nname = "demo"\n[PackageOverrides.license]\noverride = ["Apache-2.0"]\n',
        )
        stdout = io.StringIO()
        stderr = io.StringIO()
        with (
            patch.object(self.mod.yaml, "safe_load", return_value=good_payload),
            patch("sys.stdout", stdout),
            patch("sys.stderr", stderr),
        ):
            self.assertEqual(self.mod.osv_config(allow, str(base_ok)), 0)
        rendered = stdout.getvalue()
        self.assertIn("[[PackageOverrides]]", rendered)
        self.assertIn("[[IgnoredVulns]]", rendered)
        self.assertIn('id = "GHSA-9999"', rendered)
        self.assertIn(f"effectiveUntil = {future}", rendered)
        self.assertIn(r'reason = "quoted \"reason\""', rendered)

        # Invalid allowlist causes osv_config to fail fast
        with (
            patch.object(self.mod.yaml, "safe_load", return_value={"exceptions": [{"cve": "X"}]}),
            patch("sys.stderr", io.StringIO()),
        ):
            self.assertEqual(self.mod.osv_config(allow, ""), 1)

        # Base files hiding vulnerabilities must be refused
        for name, toml_body in (
            ("base-ignored.toml", '[[IgnoredVulns]]\nid = "CVE-1"\n'),
            ("base-pkg-ignore.toml", '[[PackageOverrides]]\nname = "a"\nignore = true\n'),
            ("base-vuln-ignore.toml", '[[PackageOverrides]]\nname = "a"\n[PackageOverrides.vulnerability]\nignore = true\n'),
            ("base-ignore-until.toml", '[[PackageOverrides]]\nname = "a"\nignoreUntil = "2026-12-31"\n'),
        ):
            base_bad = self._write(name, toml_body)
            err = io.StringIO()
            with (
                patch.object(self.mod.yaml, "safe_load", return_value=good_payload),
                patch("sys.stderr", err),
            ):
                self.assertEqual(self.mod.osv_config(allow, str(base_bad)), 1, name)
            self.assertIn("::error file=", err.getvalue())

    def test_main_dispatches_check_and_osv_config(self) -> None:
        allow = self.root / "absent.yaml"
        with patch("sys.argv", ["security-allowlist.py", "check", str(allow)]), patch("sys.stdout", io.StringIO()):
            self.assertEqual(self.mod.main(), 0)
        with (
            patch("sys.argv", ["security-allowlist.py", "osv-config", str(allow)]),
            patch("sys.stdout", io.StringIO()),
            patch("sys.stderr", io.StringIO()),
        ):
            self.assertEqual(self.mod.main(), 0)
