#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""CLI, index-loading, ledger ratcheting, and lexer/bytecode edge-branch tests for check_test_hygiene.py."""

from __future__ import annotations

from contextlib import redirect_stderr, redirect_stdout
import io
import json
from pathlib import Path
import struct
import tempfile
import unittest

from check_test_hygiene import (
    analyze_test_hygiene,
    compare_against_ledger,
    discover_test_files,
    format_report,
    load_ledger,
    main,
    write_ledger,
)
from check_unused_bytecode_test import _SyntheticClassBuilder, _parsed
from parchment_verify.classfile import (
    ACC_FINAL,
    ACC_PRIVATE,
    ACC_PUBLIC,
    ACC_STATIC,
    ACC_SUPER,
    ACC_SYNTHETIC,
    KOTLIN_FUNCTION_IS_INLINE_BIT,
)
from parchment_verify.classfile_test import (
    _flags_with_visibility,
    _make_d1,
    _proto_bytes,
    _proto_varint,
)
from parchment_verify.test_hygiene_bytecode import (
    _is_kotlin_test_backing_field_accessor,
    load_classes_from_dirs,
)
from parchment_verify.test_hygiene_lex import (
    extract_method_body,
    skip_balanced,
    skip_string_literal,
)
from parchment_verify.unused_bytecode_index import BytecodeSnapshot, write_bytecode_index


class CheckTestHygieneCliTest(unittest.TestCase):
    def _write(self, root: Path, rel: str, content: str) -> Path:
        path = root / rel
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content, encoding="utf-8")
        return path

    def test_cli_ledger_write_check_regressions_stale_ratchet_max_only_and_source_only(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self._write(
                root,
                "library/src/test/java/demo/MiscTest.java",
                'package demo;\nimport org.junit.Test;\npublic class MiscTest {\n  @SuppressWarnings("rawtypes")\n  @SuppressWarnings("unchecked")\n  @Test public void a() {}\n}\n',
            )
            # Transitive Robolectric test without direct android.* import -> must NOT fail in --source-only!
            self._write(
                root,
                "library/src/test/java/demo/RunnerTest.java",
                "package demo;\nimport org.junit.Test;\nimport org.junit.runner.RunWith;\n"
                "import org.robolectric.RobolectricTestRunner;\n"
                "@RunWith(RobolectricTestRunner.class)\n"
                "public class RunnerTest { @Test public void t() { Helper.touch(); } }\n",
            )
            ledger = root / "ledger.json"

            with redirect_stdout(io.StringIO()):
                self.assertEqual(main(["--write-ledger", "--repo", str(root), "--ledger", str(ledger), "--source-only"]), 0)
            loaded = load_ledger(ledger)
            self.assertEqual(loaded["banned_test_filenames"], ["library/src/test/java/demo/MiscTest.java"])
            self.assertEqual(loaded["unguarded_test_suppressions"], {"library/src/test/java/demo/MiscTest.java": 2})

            # Exact --source-only check passes (skipping bytecode-dependent unnecessary_android_runner!)
            out_pass = io.StringIO()
            with redirect_stdout(out_pass):
                self.assertEqual(main(["--check", "--repo", str(root), "--ledger", str(ledger), "--source-only"]), 0)
            self.assertIn("PASS:", out_pass.getvalue())

            # Count increase fails
            self._write(
                root,
                "library/src/test/java/demo/MiscTest.java",
                'package demo;\nimport org.junit.Test;\npublic class MiscTest {\n  @SuppressWarnings("rawtypes")\n  @SuppressWarnings("unchecked")\n  @SuppressWarnings("deprecation")\n  @Test public void a() {}\n}\n',
            )
            out_reg = io.StringIO()
            with redirect_stdout(out_reg):
                self.assertEqual(main(["--check", "--repo", str(root), "--ledger", str(ledger), "--source-only"]), 1)
            self.assertIn("REGRESSIONS", out_reg.getvalue())

            # Partial count decrease (2 -> 1) triggers exact-mode stale ratchet!
            self._write(
                root,
                "library/src/test/java/demo/MiscTest.java",
                'package demo;\nimport org.junit.Test;\npublic class MiscTest {\n  @SuppressWarnings("rawtypes")\n  @Test public void a() {}\n}\n',
            )
            out_shrink = io.StringIO()
            with redirect_stdout(out_shrink):
                self.assertEqual(main(["--check", "--repo", str(root), "--ledger", str(ledger), "--source-only"]), 1)
            self.assertIn("STALE LEDGER ENTRIES", out_shrink.getvalue())
            self.assertIn("1 < ledger cap 2", out_shrink.getvalue())

            # Removing the file triggers stale entry removal; --max-only permits it
            self._write(
                root,
                "library/src/test/java/demo/CleanTest.java",
                "package demo;\nimport org.junit.Test;\npublic class CleanTest {\n  @Test public void a() {}\n}\n",
            )
            (root / "library/src/test/java/demo/MiscTest.java").unlink()
            out_stale = io.StringIO()
            with redirect_stdout(out_stale):
                self.assertEqual(main(["--check", "--repo", str(root), "--ledger", str(ledger), "--source-only"]), 1)
            self.assertIn("STALE LEDGER ENTRIES", out_stale.getvalue())
            with redirect_stdout(io.StringIO()):
                self.assertEqual(
                    main(["--check", "--max-only", "--repo", str(root), "--ledger", str(ledger), "--source-only"]),
                    0,
                )

            # Check without ledger requires 0 violations
            with redirect_stdout(io.StringIO()):
                self.assertEqual(
                    main(["--check", "--repo", str(root), "--ledger", str(root / "nonexistent.json"), "--source-only"]),
                    0,
                )

            # --require-bytecode fails with exit 2 when no classes compiled
            with redirect_stderr(io.StringIO()):
                self.assertEqual(main(["--check", "--repo", str(root), "--require-bytecode"]), 2)

            # --report --format json
            out_json = io.StringIO()
            with redirect_stdout(out_json):
                self.assertEqual(main(["--report", "--format", "json", "--repo", str(root), "--source-only"]), 0)
            self.assertEqual(json.loads(out_json.getvalue())["scanned_files"], 2)

            # Invalid ledger raises exit 2
            bad_ledger = root / "bad.json"
            bad_ledger.write_text('{"schema_version": 1, "ignored_tests": "not-a-list"}', encoding="utf-8")
            with redirect_stderr(io.StringIO()):
                self.assertEqual(main(["--check", "--repo", str(root), "--ledger", str(bad_ledger), "--source-only"]), 2)

            rep = analyze_test_hygiene(root)
            write_ledger(ledger, rep)
            diff = compare_against_ledger(rep, load_ledger(ledger), exact=True)
            self.assertTrue(diff.passed)
            self.assertIn("PASS:", format_report(rep, diff))

    def test_kotlin_edge_cases_bytecode_discovery_and_index_mode(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self._write(
                root,
                "compose/src/test/java/demo/KotlinEdgeTest.kt",
                "package demo\n"
                "import org.junit.Ignore\n"
                "import org.junit.Test\n"
                "@Ignore\n"
                "class KotlinEdgeTest {\n"
                '    private val block = """hello /* not comment */ // still string"""""\n'
                "    @Test fun `spaced name one`() =\n"
                "        listOf(\"a\\\"b\", 'x').map { it }.let {\n"
                "            check(it.size == 2)\n"
                "        }\n"
                "    @Test fun `spaced name two`() =\n"
                "        listOf(\"a\\\"b\", 'x').map { it }.let {\n"
                "            check(it.size == 2)\n"
                "        }\n"
                "}\n",
            )
            self._write(
                root,
                "library/src/test/java/demo/JavaLexTest.java",
                "package demo;\n"
                "import org.junit.Test;\n"
                "public class JavaLexTest {\n"
                '    private static final String TB = """\n'
                '        line \\"quote\\"\n'
                '        """;\n'
                "    private static final long serialVersionUID = 1L;\n"
                "    /* block comment */\n"
                '    @SuppressWarnings("unchecked") // inline reason\n'
                "    @Test public void single() { char c = '\\''; int x = TB.length(); }\n"
                "}\n",
            )
            self._write(
                root,
                "library/src/test/java/demo/DifferentStemTest.kt",
                "package demo\n"
                "import org.junit.Test\n"
                "import org.junit.runner.RunWith\n"
                "import org.robolectric.RobolectricTestRunner\n"
                "@RunWith(RobolectricTestRunner::class)\n"
                "class ActualRunnerClass {\n"
                "    @Test fun sameOne() = helper()\n"
                "    @Test fun sameTwo() = helper()\n"
                "    private fun helper() { ProdAndroid().touch() }\n"
                "}\n",
            )

            main_dir = root / "library/build/intermediates/javac/debug/compileDebugJavaWithJavac/classes/demo"
            main_dir.mkdir(parents=True)
            prod_cls = _SyntheticClassBuilder("demo/ProdAndroid", super_name="android/view/View")
            prod_cls.add_method(ACC_PUBLIC, "touch", "()V", code=bytes([0xB1]))
            (main_dir / "ProdAndroid.class").write_bytes(prod_cls.build())

            test_dir = root / "library/build/intermediates/javac/debugUnitTest/compileDebugUnitTestJavaWithJavac/classes/demo"
            test_dir.mkdir(parents=True)
            strings = ["demo/KtTestMeta", "privInline", "()V"]
            in_fn = (
                _proto_varint(9, _flags_with_visibility(1) | KOTLIN_FUNCTION_IS_INLINE_BIT)
                + _proto_varint(2, 1)
                + _proto_bytes(100, _proto_varint(1, 1) + _proto_varint(2, 2))
            )
            proto = _proto_varint(1, _flags_with_visibility(3)) + _proto_varint(3, 0) + _proto_bytes(9, in_fn)
            d1, d2 = _make_d1(proto, strings=strings)
            kt_bc = _SyntheticClassBuilder("demo/KtTestMeta", access_flags=ACC_PUBLIC | ACC_FINAL | ACC_SUPER)
            kt_bc.add_kotlin_metadata(1, d1, d2)
            kt_bc.add_field(ACC_PRIVATE | ACC_STATIC | ACC_FINAL, "CONST_INLINE", "I", constant_int=5)
            kt_bc.add_field(ACC_PRIVATE | ACC_STATIC | ACC_FINAL, "serialVersionUID", "J")
            kt_bc.add_field(ACC_PRIVATE | ACC_STATIC | ACC_FINAL, "$stable", "I")
            kt_bc.add_field(ACC_PRIVATE, "liveVal", "I")
            f_ref = kt_bc.fieldref("demo/KtTestMeta", "liveVal", "I")
            kt_bc.add_method(ACC_PUBLIC, "useLive", "()I", code=struct.pack(">BH", 0xB4, f_ref) + bytes([0xAC]))
            kt_bc.add_method(ACC_PRIVATE, "getLiveVal", "()I", code=struct.pack(">BH", 0xB4, f_ref) + bytes([0xAC]))
            kt_bc.add_method(ACC_PRIVATE, "privInline", "()V", code=bytes([0xB1]))
            kt_bc.add_method(ACC_PRIVATE, "getProp$delegate", "()Ljava/lang/Object;", code=bytes([0x01, 0xB0]))
            kt_bc.add_method(ACC_PUBLIC, "equals", "(Ljava/lang/Object;)Z", code=bytes([0x04, 0xAC]))
            kt_bc.add_method(ACC_PRIVATE, "component1", "()I", code=bytes([0x03, 0xAC]))
            kt_bc.add_method(ACC_PRIVATE, "copy", "()Ldemo/KtTestMeta;", code=bytes([0x01, 0xB0]))
            kt_bc.add_method(ACC_PRIVATE, "readObject", "(Ljava/io/ObjectInputStream;)V", code=bytes([0xB1]))
            (test_dir / "KtTestMeta.class").write_bytes(kt_bc.build())

            anon_bc = _SyntheticClassBuilder("demo/KtTestMeta$1")
            anon_bc.add_inner("demo/KtTestMeta$1", "demo/KtTestMeta", "1", ACC_PRIVATE)
            anon_bc.add_method(ACC_PRIVATE, "anonHelper", "()V", code=bytes([0xB1]))
            (test_dir / "KtTestMeta$1.class").write_bytes(anon_bc.build())
            actual_bc = _SyntheticClassBuilder("demo/ActualRunnerClass")
            actual_bc.add_method(
                ACC_PUBLIC,
                "sameOne",
                "()V",
                code=struct.pack(">BH", 0xB6, actual_bc.methodref("demo/ProdAndroid", "touch", "()V")) + bytes([0xB1]),
            )
            (test_dir / "ActualRunnerClass.class").write_bytes(actual_bc.build())
            (test_dir / "package-info.class").write_bytes(b"ignored")

            out_rep = io.StringIO()
            with redirect_stdout(out_rep):
                self.assertEqual(main(["--report", "--repo", str(root)]), 0)
            self.assertIn("Test hygiene audit", out_rep.getvalue())

            ledger = root / "hygiene.json"
            with redirect_stdout(io.StringIO()):
                self.assertEqual(
                    main([
                        "--write-ledger",
                        "--repo", str(root),
                        "--ledger", str(ledger),
                        "--test-classes", str(test_dir),
                        "--main-classes", str(main_dir),
                    ]),
                    0,
                )

            # Verify --index (.json.gz) produces identical exact-pass result!
            idx_path = root / "merged.json.gz"
            write_bytecode_index(
                idx_path,
                BytecodeSnapshot(
                    audited_classes={"demo/ProdAndroid": _parsed(prod_cls)},
                    app_classes=set(),
                    extra_main_classes={},
                    test_classes={
                        "demo/KtTestMeta": _parsed(kt_bc),
                        "demo/KtTestMeta$1": _parsed(anon_bc),
                        "demo/ActualRunnerClass": _parsed(actual_bc),
                    },
                    extra_root_classes=set(),
                ),
            )
            out_json = io.StringIO()
            with redirect_stdout(out_json):
                self.assertEqual(
                    main([
                        "--check",
                        "--repo", str(root),
                        "--ledger", str(ledger),
                        "--index", str(idx_path),
                        "--require-bytecode",
                        "--format", "json",
                    ]),
                    0,
                )
            payload = json.loads(out_json.getvalue())
            self.assertTrue(payload["diff"]["passed"])
            self.assertEqual(payload["findings"]["dead_test_helpers"], [])
            self.assertEqual(
                payload["findings"]["duplicate_test_bodies"],
                [
                    "compose:test:KotlinEdgeTest#spaced name one == KotlinEdgeTest#spaced name two",
                    "library:test:ActualRunnerClass#sameOne == ActualRunnerClass#sameTwo",
                ],
            )
            self.assertEqual(payload["findings"]["unnecessary_android_runner"], [])
            self.assertEqual(payload["findings"]["unguarded_test_suppressions"], {})

            # Invalid count-map ledger + missing ledger validation
            bad_count = root / "bad_count.json"
            bad_count.write_text(
                json.dumps(
                    {
                        "schema_version": 1,
                        **{
                            k: []
                            for k in (
                                "ignored_tests",
                                "duplicate_test_bodies",
                                "duplicate_test_names",
                                "shadowed_junit_methods",
                                "dead_test_helpers",
                                "banned_test_filenames",
                                "multiple_top_level_test_classes",
                                "unnecessary_android_runner",
                            )
                        },
                        "oversized_test_files": {"a.java": -1},
                        "duplicated_inline_test_doubles": {},
                        "unguarded_test_suppressions": {},
                        "test_private_reflection": {},
                        "flat_test_directories": {},
                    }
                ),
                encoding="utf-8",
            )
            with self.assertRaises(ValueError):
                load_ledger(bad_count)
            with self.assertRaises(FileNotFoundError):
                load_ledger(root / "does-not-exist.json")

    def test_lexing_and_bytecode_edge_branches(self) -> None:
        self.assertEqual(skip_string_literal('"""abc"""', 0, is_kotlin=True), 9)
        self.assertEqual(skip_string_literal('"""a\\"b"""', 0, is_kotlin=False), 10)
        self.assertEqual(skip_string_literal('"unterminated', 0, is_kotlin=False), 13)
        self.assertEqual(skip_balanced("(`a)` )", 0, "(", ")", is_kotlin=True), 7)
        self.assertEqual(skip_balanced("(unclosed", 0, "(", ")", is_kotlin=False), 9)
        self.assertEqual(skip_balanced('(`a)` "b)")', 0, "(", ")", is_kotlin=True, with_strings=True), 11)
        self.assertEqual(skip_balanced("(unclosed", 0, "(", ")", is_kotlin=False, with_strings=True), 9)

        java_abs = "abstract void f();"
        self.assertEqual(extract_method_body(java_abs, java_abs, java_abs.index("("), is_kotlin=False), "")
        kt_expr = 'fun f() = arr[0] + "hi"\n@Test\nfun g() = 1'
        self.assertIn('arr[0] + "hi"', extract_method_body(kt_expr, kt_expr, kt_expr.index("("), is_kotlin=True))
        self.assertEqual(extract_method_body("no_parens", "no_parens", 0, is_kotlin=False), "")

        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self._write(root, "library/build/generated/GenTest.java", "class GenTest {}")
            self._write(root, "library/src/main/java/Prod.java", "class Prod {}")
            self._write(root, "library/other/OtherTest.java", "class OtherTest {}")
            self._write(root, "library/src/Loose.java", "class Loose {}")
            self._write(
                root,
                "compose/src/test/java/demo/ParenHeaderTest.kt",
                "package demo\n"
                "import org.junit.Test\n"
                "class ParenHeaderTest(val `a b`: Int = 0) {\n"
                "    @Test val notAMethod = 1\n"
                "    @Test fun ok() = assertEquals(1, 1)\n"
                "}\n",
            )
            self.assertEqual(
                [d.relpath for d in discover_test_files(root)],
                ["compose/src/test/java/demo/ParenHeaderTest.kt"],
            )
            self.assertEqual(load_classes_from_dirs((root / "missing_dir",)), {})

            synth = _SyntheticClassBuilder("demo/SynthTest", access_flags=ACC_PUBLIC | ACC_SYNTHETIC | ACC_SUPER)
            synth.add_method(ACC_PRIVATE, "unused", "()V", code=bytes([0xB1]))
            k3 = _SyntheticClassBuilder("demo/LambdaK3")
            k3.add_kotlin_metadata(3, [], [])
            k3.add_method(ACC_PRIVATE, "unused", "()V", code=bytes([0xB1]))
            kt_non_acc = _SyntheticClassBuilder("demo/NonAcc")
            kt_non_acc.add_kotlin_metadata(1, [], [])
            kt_non_acc.add_method(
                ACC_PRIVATE,
                "getComputed",
                "()I",
                code=struct.pack(">BH", 0xB8, kt_non_acc.methodref("demo/Other", "calc", "()I")) + bytes([0xAC]),
            )
            parsed_non_acc = _parsed(kt_non_acc)
            self.assertFalse(_is_kotlin_test_backing_field_accessor(parsed_non_acc, parsed_non_acc.methods[0], set()))

            rep = analyze_test_hygiene(
                root,
                test_classes={
                    "demo/SynthTest": _parsed(synth),
                    "demo/LambdaK3": _parsed(k3),
                    "demo/NonAcc": parsed_non_acc,
                },
            )
            self.assertEqual(rep.dead_test_helpers, ("method demo/NonAcc.getComputed:()I",))

            bad_schema = root / "bad_schema.json"
            bad_schema.write_text('{"schema_version": 2}', encoding="utf-8")
            with self.assertRaises(ValueError):
                load_ledger(bad_schema)


if __name__ == "__main__":
    unittest.main()
