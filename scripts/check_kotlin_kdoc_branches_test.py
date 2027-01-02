# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Comprehensive lexer, parser, rules, and in-process CLI branch tests for check_kotlin_kdoc."""

from __future__ import annotations

import io
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parent))

import check_kotlin_kdoc as kdoc
from check_kotlin_kdoc import (
    KDocViolation,
    check_source_roots,
    format_markdown_api_reference,
    parse_kotlin_file,
)


class KotlinKDocBranchesTest(unittest.TestCase):
    def setUp(self) -> None:
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.root = Path(scratch.name)

    def _write_kt(self, rel: str, content: str) -> Path:
        path = self.root / rel
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content, encoding="utf-8")
        return path

    def test_lexer_handles_raw_strings_escapes_backticks_numbers_and_two_char_punct(self) -> None:
        src = (
            '/** Summary */\n'
            'public val raw: String = """line1\n'
            'line2""""\n'
            '/** Escaped */\n'
            "public val escaped: String = \"a\\\"b\\\n"
            "c\"\n"
            '/** Char */\n'
            "public val ch: Char = '\\n'\n"
            '/** Backtick */\n'
            'public fun `weird name`(\n'
            '    @Ann<List<Int>>(1, 2) `arg`: (Map<String, Array<Int>>) -> Int = ::helper,\n'
            '    block: () -> Unit = { val x = [1]; x },\n'
            '): Int = 123_456\n'
        )
        tokens = kdoc._tokenize(src)
        kinds = {tok.kind for tok in tokens}
        self.assertTrue({"KDOC", "IDENT", "STRING", "NUMBER", "PUNCT"}.issubset(kinds))
        self.assertIn("->", [tok.text for tok in tokens])
        self.assertIn("::", [tok.text for tok in tokens])
        self.assertIn("`weird name`", [tok.text for tok in tokens])

        # Unterminated backtick & balanced-skip miss branches
        self.assertTrue(kdoc._tokenize("`unterminated\nident"))
        self.assertEqual(kdoc._skip_balanced(tokens, 0, "(", ")"), 0)
        unclosed = kdoc._tokenize("(a + (b")
        self.assertEqual(kdoc._skip_balanced(unclosed, 0, "(", ")"), len(unclosed))
        self.assertEqual(kdoc._skip_annotation(tokens, 0), (0, False))
        self.assertEqual(kdoc._format_tokens([]), "")

    def test_annotations_type_params_supertypes_where_and_companion_branches(self) -> None:
        kt = self._write_kt(
            "src/Complex.kt",
            """/** File-level doc discarded by @file annotation */
@file:Suppress("UNUSED")
@file:JvmName("ComplexKt")
package mobi.parchment.complex;

import kotlin.collections.List;

@Deprecated("keep")
/**
 * Generic holder with variance, annotations, primary constructor, and where clause.
 * @param T Element type.
 * @param items Initial items.
 * @property items Stored items.
 */
public open class Holder<@TargetAnn out T, in U, reified V> @Inject public constructor(
    @Suppress("X") public val items: List<Map<String, Array<Int>>> = emptyList(),
) : Base<T>(1), InterfaceA<U> where T : CharSequence, U : Comparable<U> {
    /** Named companion member. */
    public companion object Factory : BaseFactory<Int>() where Int : Any {
        /** Constant value. */
        public const val TAG: String = "holder"
    }

    private companion object Secret {
        public val hidden: Int = 1
    }

    /** Inline generic function with where clause and expression body.
     * @param R Result type.
     * @param value Input value.
     * @return Computed result.
     */
    public inline fun <reified R> compute(value: R): R where R : Any = value

    /** Multiline property with generic receiver and type parameters.
     * @param E Element type.
     */
    public val <E> List<E>.firstLabel: String
        get() = ""

    /** Generic typealias with multiline function type RHS.
     * @param A Input type.
     * @param B Output type.
     */
    public typealias Mapper<A, B> = (
        input: List<A>,
    ) -> Map<String, B>;

    /** Next declaration after multiline typealias. */
    public lateinit var state: String

    // Expression-only anonymous object without body braces and non-declaration tokens
    private val ref = object : Runnable
    @JvmField
    val ignoredExpr = (1 + 2);
}

/** Top-level unbraced anonymous object and non-public class. */
private class PrivateBox {
    public val invisible: Int = 0
}

/** Top-level function with no KDoc for markdown fallback testing. */
public fun undocumentedTopLevel(): Unit {}
""",
        )
        decls = parse_kotlin_file(kt)
        names = [d.name for d in decls]
        self.assertIn("Holder", names)
        self.assertIn("TAG", names)
        self.assertNotIn("hidden", names)
        self.assertNotIn("invisible", names)
        self.assertIn("compute", names)
        self.assertIn("firstLabel", names)
        self.assertIn("Mapper", names)
        self.assertIn("state", names)

        holder = next(d for d in decls if d.name == "Holder")
        self.assertEqual(holder.type_params, ("T", "U", "V"))
        self.assertEqual(holder.params, ("items",))
        tag = next(d for d in decls if d.name == "TAG")
        self.assertEqual(tag.owner, "Holder.Factory")
        self.assertIn("const val TAG: String", tag.signature)

        # Malformed / truncated declaration headers should skip gracefully without crashing
        malformed = self._write_kt(
            "src/Malformed.kt",
            "public class ;\npublic fun ;\npublic val ;\npublic typealias ;\n}\n@Ann\n",
        )
        self.assertEqual(parse_kotlin_file(malformed), ())

    def test_kdoc_rules_validation_and_markdown_edge_cases(self) -> None:
        # Exercise KDocViolation.format when display_root is unrelated vs None vs parent
        v = KDocViolation(self.root / "A.kt", 10, "pkg.A", "msg")
        self.assertEqual(v.format(None), f"{self.root / 'A.kt'}:10: pkg.A: msg")
        self.assertEqual(v.format(Path("/nonexistent-other-root")), f"{self.root / 'A.kt'}:10: pkg.A: msg")
        self.assertEqual(v.format(self.root), "A.kt:10: pkg.A: msg")

        # Exercise _clean_kdoc_lines without /** or */ and _split_named_tag with [name] / `name` / empty
        self.assertEqual(kdoc._clean_kdoc_lines("plain line"), ["plain line"])
        self.assertEqual(kdoc._split_named_tag("   "), ("", ""))
        self.assertEqual(kdoc._split_named_tag("[foo] bar"), ("foo", "bar"))
        self.assertEqual(kdoc._split_named_tag("`bar`"), ("bar", ""))

        # Exercise single-file .kt root, non-.kt file error, empty dir error, and duplicate/blank @property
        kt = self._write_kt(
            "single/Api.kt",
            """/**
 * Box doc.
 * @property
 * @property x
 * @property x dup
 * @property stale desc
 * @see Other
 */
public class Box(public val x: Int) {
    public fun missingMemberDoc(): Int = 1
}

public fun topMissingDoc(): Unit {}

/**
 * Multi-line summary.
 *
 * Second paragraph.
 * @param a First arg.
 * @return Result value.
 */
public fun topFullDoc(a: Int): Int = a
""",
        )
        result = check_source_roots([kt], display_root=self.root, require_tags=True)
        msgs = [viol.message for viol in result.violations]
        self.assertTrue(any("Blank @property tag without property name" in m for m in msgs))
        self.assertTrue(any("Blank @property 'x' description" in m for m in msgs))
        self.assertTrue(any("Duplicate @property 'x'" in m for m in msgs))
        self.assertTrue(any("Stale @property 'stale'" in m for m in msgs))
        self.assertTrue(any("Missing KDoc block on public fun" in m for m in msgs))

        # Markdown formatting includes _No KDoc._ for undocumented members and top-level callables,
        # and emits blank lines inside multi-paragraph summaries and tag bullets.
        md = format_markdown_api_reference(result)
        self.assertIn("_No KDoc._", md)
        self.assertIn("- `@param` a First arg.", md)
        self.assertIn("- `@return` Result value.", md)
        self.assertIn("## Package `<root>`", md)

        not_kt = self.root / "readme.txt"
        not_kt.write_text("hi", encoding="utf-8")
        with self.assertRaisesRegex(ValueError, r"Expected a \.kt file"):
            check_source_roots([not_kt])

        empty_dir = self.root / "empty"
        empty_dir.mkdir()
        with self.assertRaisesRegex(ValueError, r"No \.kt source files"):
            check_source_roots([empty_dir])

    def test_in_process_main_strict_report_emit_md_and_error_paths(self) -> None:
        good_kt = self._write_kt(
            "repo/coroutines/src/main/Good.kt",
            """package mobi.parchment.good
/**
 * Computes sum.
 * @param a First operand.
 * @return Sum result.
 */
public fun add(a: Int): Int = a
""",
        )
        md_out = self.root / "out/api.md"
        stdout = io.StringIO()
        with patch("sys.stdout", stdout):
            code = kdoc.main(
                ["--repo", str(self.root / "repo"), "--source-root", str(good_kt), "--strict", "--require-tags", "--emit-md", str(md_out)]
            )
        self.assertEqual(code, 0)
        self.assertIn("0 violations", stdout.getvalue())
        self.assertTrue(md_out.is_file())

        bad_kt = self._write_kt("repo/bad/Bad.kt", "package mobi.parchment.bad\npublic fun broken(): Int = 1\n")
        stderr = io.StringIO()
        with patch("sys.stderr", stderr):
            fail_code = kdoc.main(["--repo", str(self.root / "repo"), "--source-root", str(bad_kt), "--strict"])
        self.assertEqual(fail_code, 1)
        self.assertIn("Missing KDoc block", stderr.getvalue())

        rep_out = io.StringIO()
        with patch("sys.stdout", rep_out):
            report_code = kdoc.main(["--repo", str(self.root / "repo"), "--source-root", str(bad_kt), "--report"])
        self.assertEqual(report_code, 0)
        self.assertIn("Found 1 Kotlin KDoc violation(s)", rep_out.getvalue())

        err_out = io.StringIO()
        with patch("sys.stderr", err_out):
            err_code = kdoc.main(["--repo", str(self.root / "missing-repo")])
        self.assertEqual(err_code, 1)
        self.assertIn("Kotlin KDoc gate error", err_out.getvalue())
