# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Tests for the offline Kotlin KDoc completeness gate and Markdown API generator."""

from __future__ import annotations

from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parent))

from check_kotlin_kdoc import (
    KDocViolation,
    PublicDeclaration,
    check_source_roots,
    format_markdown_api_reference,
    main,
    parse_kotlin_file,
    validate_declarations,
)


REPO_ROOT = Path(__file__).resolve().parents[1]


class KotlinKDocGateTest(unittest.TestCase):
    def setUp(self) -> None:
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.root = Path(scratch.name)

    def _write_kt(self, rel: str, content: str) -> Path:
        path = self.root / rel
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content, encoding="utf-8")
        return path

    def test_well_documented_public_apis_pass_all_declaration_kinds(self) -> None:
        self._write_kt(
            "src/mobi/parchment/sample/Api.kt",
            """// SPDX-License-Identifier: Apache-2.0
package mobi.parchment.sample

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable

/**
 * Immutable style configuration for sample carousels.
 *
 * @param widthPx Preferred card width in pixels.
 * @property rounded Whether corners are rounded.
 */
@Immutable
public data class SampleStyle(
    public val widthPx: Int,
    public val rounded: Boolean = true,
) {
    /**
     * Scales the width by [factor].
     *
     * @param factor Positive scale multiplier.
     * @return Scaled width in pixels.
     */
    public fun scaled(factor: Float): Int = (widthPx * factor).toInt()

    /** Default style constant. */
    public val isDefault: Boolean
        get() = widthPx == 120

    override fun toString(): String = "SampleStyle($widthPx)"

    internal fun internalHelper(): Int = widthPx

    private fun secretHelper(): Int = 0

    public companion object {
        /**
         * Creates a default [SampleStyle] for [widthPx].
         *
         * @param widthPx Initial width in pixels.
         * @return A new style instance.
         */
        public fun create(widthPx: Int): SampleStyle = SampleStyle(widthPx)
    }
}

/**
 * Sealed result hierarchy for sample operations.
 *
 * @param T Payload type.
 */
public sealed interface SampleResult<out T> {
    /** Current payload value. */
    public val value: T
}

/**
 * Top-level composable host for [items].
 *
 * @param T Item element type.
 * @param items Items to render.
 * @param onSelect Callback invoked with the selected index and label.
 */
@Composable
public fun <T> SampleHost(
    items: List<T>,
    onSelect: (Int, String) -> Unit = { _, _ -> },
) {
    val localOnly = items.size
    if (localOnly > 0) {
        onSelect(0, "")
    }
}

/**
 * Receiver extension helper.
 *
 * @param count Repeat count.
 * @return Repeated string.
 */
public suspend fun List<String>.joinRepeated(count: Int): String = joinToString()

/** Alias for callback handlers. */
public typealias IndexHandler = (Int) -> Unit

/** Sample enum modes. */
public enum class SampleMode {
    COMPACT,
    EXPANDED;

    /** Whether this mode expands cards. */
    public fun isExpanded(): Boolean = this == EXPANDED
}

/** Inline pixel wrapper. */
@JvmInline
public value class PixelSpan(public val value: Int)

/** Singleton marker object. */
public object SampleDefaults {
    /** Minimum span in pixels. */
    public const val MIN_SPAN: Int = 16
}

internal class HiddenInternalClass {
    fun undocumentedInternal(): Int = 1
}

private fun hiddenPrivateFunction() {}
""",
        )

        result = check_source_roots((self.root / "src",), display_root=self.root)
        self.assertEqual(result.violations, (), f"Unexpected violations: {result.violations}")
        names = {d.qualified_name for d in result.declarations}
        self.assertIn("mobi.parchment.sample.SampleStyle", names)
        self.assertIn("mobi.parchment.sample.SampleStyle.scaled", names)
        self.assertIn("mobi.parchment.sample.SampleStyle.isDefault", names)
        self.assertIn("mobi.parchment.sample.SampleStyle.Companion.create", names)
        self.assertIn("mobi.parchment.sample.SampleResult", names)
        self.assertIn("mobi.parchment.sample.SampleResult.value", names)
        self.assertIn("mobi.parchment.sample.SampleHost", names)
        self.assertIn("mobi.parchment.sample.joinRepeated", names)
        self.assertIn("mobi.parchment.sample.IndexHandler", names)
        self.assertIn("mobi.parchment.sample.SampleMode", names)
        self.assertIn("mobi.parchment.sample.SampleMode.isExpanded", names)
        self.assertIn("mobi.parchment.sample.PixelSpan", names)
        self.assertIn("mobi.parchment.sample.SampleDefaults", names)
        self.assertIn("mobi.parchment.sample.SampleDefaults.MIN_SPAN", names)
        # Private, internal, override, and local variables are excluded.
        self.assertFalse(any("HiddenInternalClass" in n for n in names))
        self.assertFalse(any("hiddenPrivateFunction" in n for n in names))
        self.assertFalse(any("toString" in n for n in names))
        self.assertFalse(any("internalHelper" in n for n in names))
        self.assertFalse(any("secretHelper" in n for n in names))

    def test_missing_kdoc_and_blank_kdoc_fail(self) -> None:
        self._write_kt(
            "src/pkg/Missing.kt",
            """/** File license header should NOT satisfy the declaration below. */
package pkg

public fun undocumentedTopLevel(x: Int): Int = x

/**   */
public val blankDocProperty: Int = 1

/**
 * Documented class with an undocumented public member.
 */
public class Container {
    public fun missingMemberDoc(): Unit = Unit

    public override fun hashCode(): Int = 0
}
""",
        )
        result = check_source_roots((self.root / "src",), display_root=self.root)
        by_symbol = {v.qualified_name: v for v in result.violations}
        self.assertIn("pkg.undocumentedTopLevel", by_symbol)
        self.assertIn("pkg.blankDocProperty", by_symbol)
        self.assertIn("pkg.Container.missingMemberDoc", by_symbol)
        # override is exempt even with explicit `public override`
        self.assertNotIn("pkg.Container.hashCode", by_symbol)

    def test_stale_duplicate_and_blank_tags_fail(self) -> None:
        self._write_kt(
            "src/pkg/Tags.kt",
            """package pkg

/**
 * Computes a value.
 *
 * @param oldName Removed parameter name.
 * @param value First description.
 * @param value Duplicate description.
 * @param blankParam
 * @return
 * @return Duplicate return.
 */
public fun compute(value: Int, blankParam: String): Int = value + blankParam.length
""",
        )
        result = check_source_roots((self.root / "src",), display_root=self.root)
        messages = [v.message for v in result.violations]
        self.assertTrue(any("oldName" in m and "Stale" in m for m in messages), messages)
        self.assertTrue(any("Duplicate @param 'value'" in m for m in messages), messages)
        self.assertTrue(any("Blank @param 'blankParam'" in m for m in messages), messages)
        self.assertTrue(any("Blank @return" in m for m in messages), messages)
        self.assertTrue(any("Duplicate @return" in m for m in messages), messages)

    def test_emit_markdown_is_deterministic_and_grouped_by_package_and_type(self) -> None:
        self._write_kt(
            "src/pkg/B.kt",
            """package pkg.b

/**
 * Beta function.
 *
 * @param count Number of iterations.
 * @return Total count.
 */
public fun betaRun(count: Int): Int = count
""",
        )
        self._write_kt(
            "src/pkg/A.kt",
            """package pkg.a

/** Alpha type summary. */
public class Alpha {
    /** Performs alpha work. */
    public fun work(): Unit = Unit
}
""",
        )
        res1 = check_source_roots((self.root / "src",), display_root=self.root)
        res2 = check_source_roots((self.root / "src",), display_root=self.root)
        self.assertEqual(res1.violations, ())
        md1 = format_markdown_api_reference(res1)
        md2 = format_markdown_api_reference(res2)
        self.assertEqual(md1, md2)
        self.assertIn("## Package `pkg.a`", md1)
        self.assertIn("## Package `pkg.b`", md1)
        self.assertLess(md1.index("## Package `pkg.a`"), md1.index("## Package `pkg.b`"))
        self.assertIn("### `class Alpha`", md1)
        self.assertIn("`fun work(): Unit`", md1)
        self.assertIn("`fun betaRun(count: Int): Int`", md1)
        self.assertIn("Beta function.", md1)

    def test_real_coroutines_main_tree_is_clean(self) -> None:
        coroutines_root = REPO_ROOT / "coroutines/src/main"
        result = check_source_roots((coroutines_root,), display_root=REPO_ROOT)
        self.assertEqual(result.violations, (), f"Coroutines KDoc violations: {result.violations}")
        names = {d.qualified_name for d in result.declarations}
        self.assertIn("mobi.parchment.coroutines.awaitSmoothScrollToPosition", names)
        self.assertIn("mobi.parchment.coroutines.viewportStates", names)

    def test_isolated_cli_strict_vs_report_and_emit_md(self) -> None:
        self._write_kt(
            "good/pkg/Good.kt",
            """package pkg

/**
 * Greets [name].
 *
 * @param name Recipient name.
 * @return Greeting message.
 */
public fun greet(name: String): String = "Hello $name"
""",
        )
        self._write_kt(
            "bad/pkg/Bad.kt",
            """package pkg

public fun missingDoc(): Int = 42
""",
        )
        script = REPO_ROOT / "scripts/check_kotlin_kdoc.py"
        md_out = self.root / "api.md"

        # Passing --strict with --emit-md under python3 -I -B.
        ok_proc = subprocess.run(
            [
                sys.executable,
                "-I",
                "-B",
                str(script),
                "--source-root",
                str(self.root / "good"),
                "--repo",
                str(self.root),
                "--emit-md",
                str(md_out),
            ],
            capture_output=True,
            text=True,
            timeout=30,
        )
        self.assertEqual(0, ok_proc.returncode, ok_proc.stderr)
        self.assertTrue(md_out.is_file())
        self.assertIn("greet", md_out.read_text(encoding="utf-8"))

        # Failing --strict returns exit 1.
        bad_strict = subprocess.run(
            [
                sys.executable,
                "-I",
                "-B",
                str(script),
                "--source-root",
                str(self.root / "bad"),
                "--repo",
                str(self.root),
                "--strict",
            ],
            capture_output=True,
            text=True,
            timeout=30,
        )
        self.assertEqual(1, bad_strict.returncode, bad_strict.stdout)
        self.assertIn("pkg.missingDoc", bad_strict.stderr)

        # --report mode returns exit 0 while still listing the KDoc gaps.
        bad_report = subprocess.run(
            [
                sys.executable,
                "-I",
                "-B",
                str(script),
                "--source-root",
                str(self.root / "bad"),
                "--repo",
                str(self.root),
                "--report",
            ],
            capture_output=True,
            text=True,
            timeout=30,
        )
        self.assertEqual(0, bad_report.returncode, bad_report.stderr)
        self.assertIn("pkg.missingDoc", bad_report.stdout)

        # Empty source root fails closed!
        empty_dir = self.root / "empty"
        empty_dir.mkdir()
        empty_proc = subprocess.run(
            [
                sys.executable,
                "-I",
                "-B",
                str(script),
                "--source-root",
                str(empty_dir),
            ],
            capture_output=True,
            text=True,
            timeout=30,
        )
        self.assertEqual(1, empty_proc.returncode)

    def test_nested_comments_raw_strings_anonymous_objects_and_stale_property(self) -> None:
        self._write_kt(
            "src/pkg/Edge.kt",
            '''package pkg

/* outer comment /* nested comment */ public fun fakeInComment() */

/**
 * Sample constant containing Kotlin code inside a raw string.
 */
public val template: String = """
    public fun fakeInRawString(x: Int): Int = x
"""

/**
 * Holder returning an anonymous object expression.
 */
public val runner: Runnable = object : Runnable {
    override fun run() {
        val inner = 1
    }
}

/**
 * Data holder with a stale property tag.
 *
 * @property renamedProp No longer exists.
 */
public data class Holder(public val currentProp: Int)
''',
        )
        result = check_source_roots((self.root / "src",), display_root=self.root)
        names = {d.qualified_name for d in result.declarations}
        self.assertEqual(names, {"pkg.template", "pkg.runner", "pkg.Holder"})
        self.assertEqual(len(result.violations), 1)
        self.assertIn("Stale @property 'renamedProp'", result.violations[0].message)

    def test_repository_default_source_roots_pass_strict_gate(self) -> None:
        script = REPO_ROOT / "scripts/check_kotlin_kdoc.py"
        proc = subprocess.run(
            [
                sys.executable,
                "-I",
                "-B",
                str(script),
                "--repo",
                str(REPO_ROOT),
                "--strict",
            ],
            capture_output=True,
            text=True,
            timeout=30,
        )
        self.assertEqual(0, proc.returncode, proc.stderr or proc.stdout)
        self.assertIn("0 violations", proc.stdout)

    def test_missing_default_source_root_fails_unless_overridden(self) -> None:
        script = REPO_ROOT / "scripts/check_kotlin_kdoc.py"
        # Populate only 2 of the 3 default roots: compose-native/src/main is missing.
        for rel in ("coroutines/src/main/Sample.kt", "compose/src/main/Sample.kt"):
            target = self.root / rel
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text("/** Doc. */\npublic class Sample\n", encoding="utf-8")

        missing_proc = subprocess.run(
            [
                sys.executable,
                "-I",
                "-B",
                str(script),
                "--repo",
                str(self.root),
                "--strict",
            ],
            capture_output=True,
            text=True,
            timeout=30,
        )
        self.assertNotEqual(0, missing_proc.returncode)
        self.assertIn("compose-native/src/main", missing_proc.stderr)

        # Explicit --source-root overrides bypass the missing third default root.
        override_proc = subprocess.run(
            [
                sys.executable,
                "-I",
                "-B",
                str(script),
                "--repo",
                str(self.root),
                "--source-root",
                str(self.root / "coroutines/src/main"),
                "--strict",
            ],
            capture_output=True,
            text=True,
            timeout=30,
        )
        self.assertEqual(0, override_proc.returncode, override_proc.stderr or override_proc.stdout)

    def test_require_tags_opt_in_enforces_param_and_return_without_changing_strict_default(self) -> None:
        self._write_kt(
            "tags/pkg/Partial.kt",
            """package pkg

/** Computes a sum without tag annotations. */
public fun <T> combine(first: Int, second: T): String = "$first:$second"

/** Performs a side-effect returning Unit implicitly. */
public fun noop(flag: Boolean) {}

/**
 * Fully tagged function.
 *
 * @param x Input value.
 * @return Doubled value.
 */
public fun doubled(x: Int): Int = x * 2
""",
        )
        # Default strict mode allows summary-only KDocs.
        default_res = check_source_roots((self.root / "tags",), display_root=self.root)
        self.assertEqual(default_res.violations, ())

        # Opt-in --require-tags flags missing @param, type @param, and non-Unit @return.
        tagged_res = check_source_roots(
            (self.root / "tags",),
            display_root=self.root,
            require_tags=True,
        )
        messages = [f"{v.qualified_name}: {v.message}" for v in tagged_res.violations]
        self.assertTrue(any("pkg.combine" in m and "'T'" in m for m in messages), messages)
        self.assertTrue(any("pkg.combine" in m and "'first'" in m for m in messages), messages)
        self.assertTrue(any("pkg.combine" in m and "'second'" in m for m in messages), messages)
        self.assertTrue(any("pkg.combine" in m and "@return" in m for m in messages), messages)
        self.assertTrue(any("pkg.noop" in m and "'flag'" in m for m in messages), messages)
        self.assertFalse(any("pkg.noop" in m and "@return" in m for m in messages), messages)
        self.assertFalse(any("pkg.doubled" in m for m in messages), messages)

        script = REPO_ROOT / "scripts/check_kotlin_kdoc.py"
        cli_proc = subprocess.run(
            [
                sys.executable,
                "-I",
                "-B",
                str(script),
                "--repo",
                str(self.root),
                "--source-root",
                str(self.root / "tags"),
                "--strict",
                "--require-tags",
            ],
            capture_output=True,
            text=True,
            timeout=30,
        )
        self.assertEqual(1, cli_proc.returncode, cli_proc.stdout)
        self.assertIn("Missing @return", cli_proc.stderr)


if __name__ == "__main__":
    unittest.main()
