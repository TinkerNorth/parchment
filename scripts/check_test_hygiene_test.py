#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Unit tests for all 12 test-hygiene rules in scripts/check_test_hygiene.py."""

from __future__ import annotations

from pathlib import Path
import struct
import tempfile
import unittest

from check_test_hygiene import (
    analyze_test_hygiene,
    normalize_test_body,
    scan_flat_test_directories,
    strip_comments_preserve_strings,
)
from check_unused_bytecode_test import _SyntheticClassBuilder, _parsed
from parchment_verify.classfile import (
    ACC_ABSTRACT,
    ACC_FINAL,
    ACC_PRIVATE,
    ACC_PUBLIC,
    ACC_STATIC,
    ACC_SUPER,
)


class CheckTestHygieneTest(unittest.TestCase):
    def _write(self, root: Path, rel: str, content: str) -> Path:
        path = root / rel
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content, encoding="utf-8")
        return path

    def test_strip_comments_preserves_strings_and_nested_kotlin_comments(self) -> None:
        src = 'val a = "http://keep/*x*/" /* outer /* nested */ still */ // tail\nval b = \'c\''
        cleaned = strip_comments_preserve_strings(src, is_kotlin=True)
        self.assertIn('"http://keep/*x*/"', cleaned)
        self.assertNotIn("nested", cleaned)
        self.assertNotIn("tail", cleaned)
        self.assertIn("'c'", cleaned)
        self.assertEqual(normalize_test_body("assertEquals(  1 ,\n 2 );"), "assertEquals ( 1 , 2 ) ;")

    def test_rules_1_2_3_and_themed_library_source_roots(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self._write(
                root,
                "library/src/test/layout/java/demo/AlphaTest.java",
                """package demo;
import org.junit.Ignore;
import org.junit.Test;
import org.robolectric.annotation.Config;

public class AlphaTest {
    @Ignore
    @Test
    public void skippedCase() {
        int x = 1;
        assertEquals(1, x);
    }

    @Test
    public void copyOne() {
        int total = 10 + 20;
        assertEquals("alpha", String.valueOf(total));
    }

    @Test
    public void copyTwo() {
        // different comment and whitespace
        int total = 10+20;
        assertEquals("alpha", String.valueOf(total));
    }

    @Test
    public void differentStringLiteral() {
        int total = 10 + 20;
        assertEquals("beta", String.valueOf(total));
    }

    @Test
    @Config(qualifiers = "land")
    public void configLand() {
        checkLayout();
    }

    @Test
    @Config(qualifiers = "port")
    public void configPort() {
        checkLayout();
    }

    @Test
    public void sharedAcrossLayers() {
        runUnit();
    }
}
""",
            )
            # Second file in a DIFFERENT themed Gradle source root (`motion` vs `layout`)
            # must still share module='library', layer='test' so duplicate names are caught!
            self._write(
                root,
                "library/src/test/motion/java/demo/BetaTest.java",
                """package demo;
import org.junit.Test;

public class BetaTest {
    @Test
    public void copyOne() {
        runBetaOnly();
    }

    @Test
    public void distinctTrivial() {
        runUnit();
    }
}
""",
            )
            self._write(
                root,
                "library/src/androidTest/java/demo/AlphaInstrumentedTest.java",
                """package demo;
import org.junit.Test;

public class AlphaInstrumentedTest {
    @Test
    public void sharedAcrossLayers() {
        runInstrumented();
    }
}
""",
            )

            report = analyze_test_hygiene(root)
            self.assertEqual(
                report.ignored_tests,
                ("library/src/test/layout/java/demo/AlphaTest.java:AlphaTest#skippedCase",),
            )
            self.assertEqual(
                report.duplicate_test_bodies,
                ("library:test:AlphaTest#copyOne == AlphaTest#copyTwo",),
            )
            self.assertEqual(
                report.duplicate_test_names,
                (
                    "library:cross-layer:sharedAcrossLayers [androidTest/AlphaInstrumentedTest, test/AlphaTest]",
                    "library:test:copyOne [AlphaTest, BetaTest]",
                ),
            )

    def test_rules_4_and_5_shadowed_junit_dead_helpers_and_const_field_dedup(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self._write(
                root,
                "library/src/test/adapters/java/demo/ConstTest.java",
                """package demo;
import org.junit.Test;
public class ConstTest {
    private static final int DEAD_CONST = 7;
    private static final int NON_COMPILE_CONST = Integer.valueOf(3);
    private static final int LIVE_CONST = 9;
    @Test public void checks() { assertEquals(9, LIVE_CONST); }
}
""",
            )
            self._write(
                root,
                "compose/src/test/java/demo/KtConstTest.kt",
                """package demo
import org.junit.Test
private const val DEAD_KT_CONST = 1
private const val INTERPOLATED_CONST = 2
class KtConstTest {
    @Test fun checks() = assertEquals("v=$INTERPOLATED_CONST", "v=2")
}
""",
            )

            # ConstTest bytecode has NON_COMPILE_CONST without ConstantValue (caught by bytecode)
            # so analyze_test_hygiene deduplicates it and reports only `field ...NON_COMPILE_CONST:I`.
            const_bc = _SyntheticClassBuilder("demo/ConstTest")
            const_bc.add_field(ACC_PRIVATE | ACC_STATIC | ACC_FINAL, "DEAD_CONST", "I", constant_int=7)
            const_bc.add_field(ACC_PRIVATE | ACC_STATIC | ACC_FINAL, "NON_COMPILE_CONST", "I")

            base = _SyntheticClassBuilder("demo/BaseTest", access_flags=ACC_PUBLIC | ACC_ABSTRACT | ACC_SUPER)
            base.add_method(ACC_PUBLIC, "setUp", "()V", code=bytes([0xB1]), anns=(("Lorg/junit/Before;", ()),))
            base.add_method(ACC_PUBLIC | ACC_ABSTRACT, "hook", "()V")

            sub = _SyntheticClassBuilder("demo/SubTest", super_name="demo/BaseTest")
            sub.add_field(ACC_PRIVATE, "mDeadField", "I")
            sub.add_field(ACC_PRIVATE, "mRule", "Ljava/lang/Object;", anns=(("Lorg/junit/Rule;", ()),))
            sub.add_method(ACC_PUBLIC, "setUp", "()V", code=bytes([0xB1]), anns=(("Lorg/junit/Before;", ()),))
            sub.add_method(ACC_PUBLIC, "hook", "()V", code=bytes([0xB1]))
            sub.add_method(ACC_PRIVATE, "doLayout", "()V", code=bytes([0xB1]))
            sub.add_method(
                ACC_PRIVATE,
                "loop",
                "()V",
                code=struct.pack(">BH", 0xB7, sub.methodref("demo/SubTest", "loop", "()V")) + bytes([0xB1]),
            )
            bsm_mh = sub.mh(6, sub.methodref("java/lang/invoke/LambdaMetafactory", "metafactory", "()V"))
            live_mh = sub.mh(6, sub.methodref("demo/SubTest", "lambdaUsed", "()V"))
            indy = sub.indy(bsm_mh, (live_mh,))
            sub.add_method(
                ACC_PUBLIC,
                "testOne",
                "()V",
                code=struct.pack(">BHBB", 0xBA, indy, 0, 0) + bytes([0xB1]),
                anns=(("Lorg/junit/Test;", ()),),
            )
            sub.add_method(ACC_PRIVATE, "lambdaUsed", "()V", code=bytes([0xB1]))
            sub.add_method(
                ACC_PRIVATE,
                "shadowHook",
                "()V",
                code=bytes([0xB1]),
                anns=(("Lorg/robolectric/annotation/Implementation;", ()),),
            )

            report = analyze_test_hygiene(
                root,
                test_classes={
                    "demo/ConstTest": _parsed(const_bc),
                    "demo/BaseTest": _parsed(base),
                    "demo/SubTest": _parsed(sub),
                },
            )
            self.assertEqual(report.shadowed_junit_methods, ("demo/SubTest.setUp:()V shadows demo/BaseTest",))
            self.assertEqual(
                report.dead_test_helpers,
                (
                    "const compose/src/test/java/demo/KtConstTest.kt:DEAD_KT_CONST",
                    "const library/src/test/adapters/java/demo/ConstTest.java:DEAD_CONST",
                    "field demo/ConstTest.NON_COMPILE_CONST:I",
                    "field demo/SubTest.mDeadField:I",
                    "method demo/SubTest.doLayout:()V",
                    "method demo/SubTest.loop:()V",
                ),
            )

    def test_rules_6_through_12_including_flat_test_directories(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            big_lines = [
                "package demo;",
                "import org.junit.Test;",
                "public class Stage2HardeningTest {",
                "    private static class MyViewGroup {}",
                "    private static class FakeAdapter extends BaseAdapter {}",
                '    @SuppressWarnings("unchecked")',
                "    @Test public void unguarded() throws Exception {",
                '        Object.class.getDeclaredField("x").setAccessible(true);',
                "    }",
                "    // Explained suppression is allowed",
                '    @SuppressWarnings("deprecation")',
                "    @Test public void guarded() {}",
            ]
            big_lines.extend(["    // pad"] * 800)
            big_lines.append("}")
            self._write(root, "library/src/test/layout/java/demo/Stage2HardeningTest.java", "\n".join(big_lines) + "\n")

            mid_lines = ["package demo;", "public class MidSizedTest {"] + ["    // pad"] * 610 + ["}"]
            self._write(root, "library/src/test/layout/java/demo/MidSizedTest.java", "\n".join(mid_lines) + "\n")

            self._write(
                root,
                "library/src/test/layout/java/demo/SharedTestFixtures.java",
                "package demo;\nclass SharedTestFixtures { static class MyViewGroup {} static class TestAdapter extends BaseAdapter {} }\n",
            )
            self._write(
                root,
                "compose/src/test/java/demo/MultiTopTest.kt",
                "package demo\nclass MultiTopTest {}\nclass LeakedHelper {}\nprivate class FinePrivateHelper\n",
            )
            self._write(
                root,
                "compose/src/androidTest/java/demo/PureMathTest.kt",
                """package demo
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PureMathTest {
    @Test fun adds() = assertEquals(2, 1 + 1)
}
""",
            )
            self._write(
                root,
                "compose/src/test/java/demo/TransitiveBundleTest.kt",
                """package demo
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TransitiveBundleTest {
    @Test fun codec() { CodecHelper.toBundle() }
}
""",
            )

            # Rule 12: flat directory monitoring
            # - library/src/test/java/mobi/parchment/widget/adapterview has ONLY a subpackage (0 direct files -> omitted!)
            self._write(
                root,
                "library/src/test/java/mobi/parchment/widget/adapterview/gridview/SubPkgTest.java",
                "package mobi.parchment.widget.adapterview.gridview;\npublic class SubPkgTest {}\n",
            )
            # - compose-native/src/test/java/mobi/parchment/compose/lazy has 2 direct files + 1 subpackage file
            self._write(
                root,
                "compose-native/src/test/java/mobi/parchment/compose/lazy/FlatOneTest.kt",
                "package mobi.parchment.compose.lazy\nclass FlatOneTest\n",
            )
            self._write(
                root,
                "compose-native/src/test/java/mobi/parchment/compose/lazy/FlatTwoTest.kt",
                "package mobi.parchment.compose.lazy\nclass FlatTwoTest\n",
            )
            self._write(
                root,
                "compose-native/src/test/java/mobi/parchment/compose/lazy/layout/NestedOkTest.kt",
                "package mobi.parchment.compose.lazy.layout\nclass NestedOkTest\n",
            )

            pure_bc = _SyntheticClassBuilder("demo/PureMathTest")
            pure_bc.add_class_annotations((("Landroidx/compose/runtime/internal/StabilityInferred;", ()),))
            pure_bc.add_method(ACC_PUBLIC, "adds", "()V", code=bytes([0xB1]))

            trans_bc = _SyntheticClassBuilder("demo/TransitiveBundleTest")
            trans_bc.add_method(
                ACC_PUBLIC,
                "codec",
                "()V",
                code=struct.pack(">BH", 0xB8, trans_bc.methodref("demo/CodecHelper", "toBundle", "()Landroid/os/Bundle;"))
                + bytes([0xB1]),
            )
            helper_bc = _SyntheticClassBuilder("demo/CodecHelper")
            helper_bc.add_method(ACC_PUBLIC | ACC_STATIC, "toBundle", "()Landroid/os/Bundle;", code=bytes([0x01, 0xB0]))

            report = analyze_test_hygiene(
                root,
                test_classes={"demo/PureMathTest": _parsed(pure_bc), "demo/TransitiveBundleTest": _parsed(trans_bc)},
                main_classes={"demo/CodecHelper": _parsed(helper_bc)},
            )
            self.assertEqual(report.files_over_target_loc, 1)
            self.assertEqual(
                report.oversized_test_files,
                {"library/src/test/layout/java/demo/Stage2HardeningTest.java": 813},
            )
            self.assertEqual(
                report.banned_test_filenames,
                ("library/src/test/layout/java/demo/Stage2HardeningTest.java",),
            )
            self.assertEqual(
                report.multiple_top_level_test_classes,
                ("compose/src/test/java/demo/MultiTopTest.kt (MultiTopTest, LeakedHelper)",),
            )
            self.assertEqual(
                report.duplicated_inline_test_doubles,
                {"library/src/test/layout/java/demo/Stage2HardeningTest.java": 2},
            )
            self.assertEqual(report.unnecessary_android_runner, ("compose/src/androidTest/java/demo/PureMathTest.kt",))
            self.assertEqual(
                report.unguarded_test_suppressions,
                {"library/src/test/layout/java/demo/Stage2HardeningTest.java": 1},
            )
            self.assertEqual(
                report.test_private_reflection,
                {"library/src/test/layout/java/demo/Stage2HardeningTest.java": 2},
            )
            self.assertEqual(
                report.flat_test_directories,
                {"compose-native/src/test/java/mobi/parchment/compose/lazy": 2},
            )
            self.assertEqual(
                scan_flat_test_directories(root),
                {"compose-native/src/test/java/mobi/parchment/compose/lazy": 2},
            )


if __name__ == "__main__":
    unittest.main()
