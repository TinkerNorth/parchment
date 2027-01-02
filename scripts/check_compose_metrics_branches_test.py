# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Branch-coverage tests for check_compose_metrics archive API, --require-complete, and CLI."""

from __future__ import annotations

import io
import json
from pathlib import Path
import struct
import tempfile
import unittest
from unittest.mock import patch
from zipfile import ZipFile

import check_compose_metrics as ccm


def _encode_varint(val: int) -> bytes:
    out = bytearray()
    while val > 0x7F:
        out.append((val & 0x7F) | 0x80)
        val >>= 7
    out.append(val)
    return bytes(out)


def _proto_varint(field_num: int, val: int) -> bytes:
    return _encode_varint((field_num << 3) | 0) + _encode_varint(val)


def _proto_bytes(field_num: int, data: bytes) -> bytes:
    return _encode_varint((field_num << 3) | 2) + _encode_varint(len(data)) + data


def _bit_encode(raw: bytes) -> list[str]:
    out = bytearray()
    bits = 0
    buf = 0
    for b in raw:
        buf |= b << bits
        bits += 8
        while bits >= 7:
            out.append(buf & 0x7F)
            buf >>= 7
            bits -= 7
    if bits > 0:
        out.append(buf & 0x7F)
    return ["".join(chr((c + 1) & 0x7F) for c in out)]


def _make_d1(proto_msg: bytes, strings: list[str]) -> tuple[list[str], list[str]]:
    str_table = b""
    for idx, s in enumerate(strings):
        rec = _proto_varint(1, 1) + _proto_varint(2, idx) + _proto_bytes(6, s.encode("utf-8"))
        str_table += _proto_bytes(1, rec)
    payload = _encode_varint(len(str_table)) + str_table + proto_msg
    return _bit_encode(payload), strings


def _classfile_bytes(
    internal_name: str,
    *,
    access_flags: int = 0x0011,
    fields: tuple[tuple[int, str, str], ...] = (),
    methods: tuple[tuple[int, str, str], ...] = (),
    kotlin_kind: int | None = None,
    d1: list[str] = (),
    d2: list[str] = (),
) -> bytes:
    pool: list[bytes] = []

    def add_utf8(text: str) -> int:
        raw = text.encode("utf-8")
        pool.append(struct.pack(">BH", 1, len(raw)) + raw)
        return len(pool)

    def add_int(value: int) -> int:
        pool.append(struct.pack(">Bi", 3, value))
        return len(pool)

    def add_class(name: str) -> int:
        idx = add_utf8(name)
        pool.append(struct.pack(">BH", 7, idx))
        return len(pool)

    this_idx = add_class(internal_name)
    super_idx = add_class("java/lang/Object")

    fbuf = bytearray()
    for fflags, fname, fdesc in fields:
        fbuf.extend(struct.pack(">HHHH", fflags, add_utf8(fname), add_utf8(fdesc), 0))

    mbuf = bytearray()
    for mflags, mname, mdesc in methods:
        mbuf.extend(struct.pack(">HHHH", mflags, add_utf8(mname), add_utf8(mdesc), 0))

    attrs = bytearray()
    attr_count = 0
    if kotlin_kind is not None:
        rva_idx = add_utf8("RuntimeVisibleAnnotations")
        meta_desc = add_utf8("Lkotlin/Metadata;")
        k_key = add_utf8("k")
        k_val = add_int(kotlin_kind)
        d1_key = add_utf8("d1")
        d1_vals = [add_utf8(s) for s in d1]
        d2_key = add_utf8("d2")
        d2_vals = [add_utf8(s) for s in d2]
        ann = bytearray(struct.pack(">HHH", 1, meta_desc, 3))
        ann.extend(struct.pack(">HBH", k_key, ord("I"), k_val))
        ann.extend(struct.pack(">HBH", d1_key, ord("["), len(d1_vals)))
        for idx in d1_vals:
            ann.extend(struct.pack(">BH", ord("s"), idx))
        ann.extend(struct.pack(">HBH", d2_key, ord("["), len(d2_vals)))
        for idx in d2_vals:
            ann.extend(struct.pack(">BH", ord("s"), idx))
        attrs.extend(struct.pack(">HI", rva_idx, len(ann)))
        attrs.extend(ann)
        attr_count = 1

    out = bytearray(struct.pack(">IHHH", 0xCAFEBABE, 0, 61, len(pool) + 1))
    for entry in pool:
        out.extend(entry)
    out.extend(struct.pack(">HHHH", access_flags, this_idx, super_idx, 0))
    out.extend(struct.pack(">H", len(fields)))
    out.extend(fbuf)
    out.extend(struct.pack(">H", len(methods)))
    out.extend(mbuf)
    out.extend(struct.pack(">H", attr_count))
    out.extend(attrs)
    return bytes(out)


def _write_aar(path: Path, entries: dict[str, bytes]) -> Path:
    jar_buf = io.BytesIO()
    with ZipFile(jar_buf, "w") as jar:
        for name, blob in entries.items():
            jar.writestr(name, blob)
    path.parent.mkdir(parents=True, exist_ok=True)
    with ZipFile(path, "w") as aar:
        aar.writestr("classes.jar", jar_buf.getvalue())
    return path


class ComposeMetricsBranchesTest(unittest.TestCase):
    def setUp(self) -> None:
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.root = Path(scratch.name)

    def _build_complete_fixture(self) -> tuple[Path, Path]:
        # Public state class with static int $stable + public facade with a Composable function
        cls_proto = _proto_varint(1, 3 << 1) + _proto_varint(3, 0)
        cls_d1, cls_d2 = _make_d1(cls_proto, ["demo/CardState"])
        state_cls = _classfile_bytes(
            "demo/CardState",
            fields=((0x0019, "$stable", "I"),),
            methods=(
                (0x0002, "privateHelper", "()V"),
                (0x1001, "synthHelper", "()V"),
            ),
            kotlin_kind=1,
            d1=cls_d1,
            d2=cls_d2,
        )

        # File facade (kind=2) with one public composable `Card` (1 param) and one internal method
        comp_desc = "(ILandroidx/compose/runtime/Composer;I)V"
        strings = ["Card", comp_desc, "secret", "()V", "parchment_mod"]
        pub_fn = (
            _proto_varint(9, 3 << 1)
            + _proto_varint(6, 0)
            + _proto_bytes(100, _proto_varint(1, 0) + _proto_varint(2, 1))
        )
        int_fn = (
            _proto_varint(9, 0 << 1)
            + _proto_varint(6, 2)
            + _proto_bytes(100, _proto_varint(1, 2) + _proto_varint(2, 3))
        )
        pkg_proto = _proto_bytes(3, pub_fn) + _proto_bytes(3, int_fn) + _proto_varint(101, 4)
        pkg_d1, pkg_d2 = _make_d1(pkg_proto, strings)
        facade_cls = _classfile_bytes(
            "demo/CardKt",
            methods=(
                (0x0009, "Card", comp_desc),
                (0x0009, "secret$parchment_mod", "()V"),
            ),
            kotlin_kind=2,
            d1=pkg_d1,
            d2=pkg_d2,
        )
        aar = _write_aar(
            self.root / "parchment-compose-native-1.0.0.aar",
            {
                "META-INF/MANIFEST.MF": b"Manifest-Version: 1.0\n",
                "demo/CardState.class": state_cls,
                "demo/CardKt.class": facade_cls,
            },
        )
        report_dir = self.root / "metrics"
        (report_dir / "release").mkdir(parents=True)
        (report_dir / "parchment-compose-native-classes.txt").write_text(
            "stable class demo.CardState {\n  stable val id: Int\n  <runtime stability> = Stable\n}\n",
            encoding="utf-8",
        )
        (report_dir / "parchment-compose-native-composables.txt").write_text(
            'restartable skippable scheme("[0, [0]]") fun demo.Card(\n  stable id: Int\n)\n',
            encoding="utf-8",
        )
        (report_dir / "parchment-compose-native-composables.csv").write_text(
            "package,name,composable,skippable,restartable,readonly,inline,isLambda\n"
            "demo.Card,Card,1,1,1,0,0,0\n",
            encoding="utf-8",
        )
        (report_dir / "release/parchment-compose-native-module.json").write_text(
            json.dumps(
                {
                    "totalClasses": 1,
                    "effectivelyStableClasses": 1,
                    "inferredUnstableClasses": 0,
                    "inferredUncertainClasses": 0,
                    "totalComposables": 2,
                    "skippableComposables": 1,
                    "restartableComposables": 1,
                    "readonlyComposables": 0,
                }
            ),
            encoding="utf-8",
        )
        return report_dir, aar

    def test_parser_and_loader_error_branches(self) -> None:
        # Class parser error paths: bad line, duplicate visibility, unclosed block
        with self.assertRaisesRegex(ValueError, "Unrecognized class report line"):
            ccm.parse_classes_report("garbage line\n")
        with self.assertRaisesRegex(ValueError, "Duplicate visibility"):
            ccm.parse_classes_report("public stable internal class Foo {\n}\n")
        with self.assertRaisesRegex(ValueError, "Unclosed class block"):
            ccm.parse_classes_report("stable class Foo {\n  stable val x: Int\n")

        # Parameter parser edge cases: bare strong-skipping param, bad line, missing name, unknown modifier, conflicting stabilities
        bare = ccm._parse_param("items: Set<Int>?", "<c>", 1)
        self.assertEqual((bare.name, bare.stability), ("items", "runtime"))
        with self.assertRaisesRegex(ValueError, "Unrecognized composable parameter"):
            ccm._parse_param("no_colon_here", "<c>", 1)
        with self.assertRaisesRegex(ValueError, "Unrecognized composable parameter"):
            ccm._parse_param("   : Int", "<c>", 1)
        with self.assertRaisesRegex(ValueError, "Unknown composable parameter modifier"):
            ccm._parse_param("bogus x: Int", "<c>", 1)
        with self.assertRaisesRegex(ValueError, "Conflicting parameter stability"):
            ccm._parse_param("stable unstable x: Int", "<c>", 1)

        # Composable parser: duplicate visibility, unknown modifier, inline trailing params, multiline return type, unclosed
        with self.assertRaisesRegex(ValueError, "Duplicate visibility"):
            ccm.parse_composables_report("public internal fun A()\n")
        with self.assertRaisesRegex(ValueError, "Unknown composable modifier"):
            ccm.parse_composables_report("bogus fun A()\n")
        with self.assertRaisesRegex(ValueError, "Unrecognized composable report line"):
            ccm.parse_composables_report("not a function\n")
        with self.assertRaisesRegex(ValueError, "Unclosed composable signature"):
            ccm.parse_composables_report("restartable fun A(\n  stable x: Int\n")
        parsed = ccm.parse_composables_report(
            "restartable skippable fun A(stable a: Int,\n  stable b: String\n): Int\n"
        )
        self.assertEqual((parsed[0].name, len(parsed[0].params), parsed[0].return_type), ("A", 2, "Int"))

        # Loaders and archive edge errors
        with self.assertRaisesRegex(ValueError, "Allowlist file does not exist"):
            ccm.load_allowlist(self.root / "missing.txt")
        with self.assertRaisesRegex(ValueError, "does not exist"):
            ccm.discover_reports(self.root / "missing-dir")
        empty_dir = self.root / "empty-dir"
        empty_dir.mkdir()
        (empty_dir / "x-classes.txt").write_text("", encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "No \\*-composables.txt"):
            ccm.discover_reports(empty_dir)
        (empty_dir / "x-composables.txt").write_text("\n", encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "zero composables"):
            ccm.discover_reports(empty_dir)

        with self.assertRaisesRegex(ValueError, "does not exist or is empty"):
            ccm.load_public_classes_from_archive(self.root / "missing.aar")
        bad_zip = self.root / "bad.aar"
        bad_zip.write_bytes(b"not a zip")
        with self.assertRaisesRegex(ValueError, "not a valid zip"):
            ccm.load_public_classes_from_archive(bad_zip)
        no_classes = self.root / "noclasses.aar"
        with ZipFile(no_classes, "w") as zf:
            zf.writestr("AndroidManifest.xml", b"<m/>")
        with self.assertRaisesRegex(ValueError, "missing classes.jar"):
            ccm.load_public_classes_from_archive(no_classes)
        bad_suffix = self.root / "data.zip"
        bad_suffix.write_bytes(b"zip")
        with self.assertRaisesRegex(ValueError, "Unsupported archive type"):
            ccm.load_public_classes_from_archive(bad_suffix)
        empty_jar = self.root / "empty.jar"
        with ZipFile(empty_jar, "w") as zf:
            zf.writestr("META-INF/MANIFEST.MF", b"Manifest-Version: 1.0\n")
        with self.assertRaisesRegex(ValueError, "zero public non-synthetic classes"):
            ccm.load_public_classes_from_archive(empty_jar)
        with self.assertRaisesRegex(ValueError, "zero public non-synthetic classes"):
            ccm.load_public_api_from_archive(empty_jar)
        # Non-zip .jar triggers BadZipFile inside _read_archive_api
        bad_jar = self.root / "bad.jar"
        bad_jar.write_bytes(b"not a jar")
        with self.assertRaises(ValueError):
            ccm.load_public_api_from_archive(bad_jar)

    def test_require_complete_and_in_process_main_paths(self) -> None:
        report_dir, aar = self._build_complete_fixture()
        pub_classes, pub_funcs = ccm.load_public_api_from_archive(aar)
        self.assertIn("demo.CardState", pub_classes)
        self.assertIsNotNone(pub_funcs)
        self.assertIn("demo.Card", pub_funcs)

        # Happy path --require-complete via main()
        out = io.StringIO()
        with patch("sys.stdout", out):
            code = ccm.main([str(report_dir), "--archive", str(aar), "--require-complete"])
        self.assertEqual(code, 0)
        self.assertIn("skippable among restartable 1/1 (100%)", out.getvalue())

        # Summary with 0 restartable composables ("n/a")
        empty_res = ccm.ComposeMetricsCheckResult((), (), (), (), (), ())
        self.assertIn("(n/a)", empty_res.summary())

        # CLI argument validation errors for --require-complete
        for bad_args in (
            [str(report_dir), "--require-complete"],
            [str(report_dir), "--archive", str(aar), "--require-complete", "--include-non-public"],
        ):
            with patch("sys.stderr", io.StringIO()):
                self.assertEqual(ccm.main(bad_args), 1)

        # --public-classes combined with --archive and violating report
        pub_file = self.root / "pub.txt"
        pub_file.write_text("# comment\ndemo.CardState\n", encoding="utf-8")
        with patch("sys.stdout", io.StringIO()):
            self.assertEqual(ccm.main([str(report_dir), "--public-classes", str(pub_file), "--archive", str(aar)]), 0)

        # _require_complete negative checks: wrong JSON type, mismatched totalClasses, low totalComposables,
        # bad skippableComposables, bad CSV columns, CSV mismatch, extra report file, mismatched $stable
        mod_json = report_dir / "release/parchment-compose-native-module.json"
        orig_json = mod_json.read_text(encoding="utf-8")
        for mutator in (
            lambda: mod_json.write_text("[]", encoding="utf-8"),
            lambda: mod_json.write_text(orig_json.replace('"totalClasses": 1', '"totalClasses": 9'), encoding="utf-8"),
            lambda: mod_json.write_text(orig_json.replace('"totalComposables": 2', '"totalComposables": 0'), encoding="utf-8"),
            lambda: mod_json.write_text(orig_json.replace('"skippableComposables": 1', '"skippableComposables": 99'), encoding="utf-8"),
        ):
            mutator()
            with patch("sys.stderr", io.StringIO()):
                self.assertEqual(ccm.main([str(report_dir), "--archive", str(aar), "--require-complete"]), 1)
            mod_json.write_text(orig_json, encoding="utf-8")

        csv_path = report_dir / "parchment-compose-native-composables.csv"
        orig_csv = csv_path.read_text(encoding="utf-8")
        csv_path.write_text("bad,cols\n1,2\n", encoding="utf-8")
        with patch("sys.stderr", io.StringIO()):
            self.assertEqual(ccm.main([str(report_dir), "--archive", str(aar), "--require-complete"]), 1)
        csv_path.write_text(orig_csv.replace(",1,1,0,0,0", ",0,1,0,0,0"), encoding="utf-8")
        with patch("sys.stderr", io.StringIO()):
            self.assertEqual(ccm.main([str(report_dir), "--archive", str(aar), "--require-complete"]), 1)
        csv_path.write_text(orig_csv, encoding="utf-8")

        extra = report_dir / "extra-classes.txt"
        extra.write_text("", encoding="utf-8")
        with patch("sys.stderr", io.StringIO()):
            self.assertEqual(ccm.main([str(report_dir), "--archive", str(aar), "--require-complete"]), 1)
        extra.unlink()

        # Unstable class causes violation exit 1
        cls_txt = report_dir / "parchment-compose-native-classes.txt"
        cls_txt.write_text("unstable class demo.CardState {\n  unstable val x: Any\n}\n", encoding="utf-8")
        err = io.StringIO()
        with patch("sys.stderr", err):
            self.assertEqual(ccm.main([str(report_dir)]), 1)
        self.assertIn("unstable public class demo.CardState", err.getvalue())
