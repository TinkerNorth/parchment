// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import static com.android.tools.lint.checks.infrastructure.TestFiles.java;
import static com.android.tools.lint.checks.infrastructure.TestFiles.kotlin;
import static com.android.tools.lint.checks.infrastructure.TestFiles.xml;

import com.android.tools.lint.checks.infrastructure.TestFile;
import org.junit.Test;

/** Detector tests for {@link ParchmentTvBlocksDescendantsDetector} across Kotlin 1.9 and 2.0. */
public final class ParchmentTvBlocksDescendantsDetectorTest {

    @Test
    public void tvBlocksDescendantsFlagsLeanbackAppAndIsSilentOnPhoneOnlyApp() {
        final TestFile badXml =
                xml(
                        "res/layout/tv_browse.xml",
                        "<LinearLayout"
                            + " xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                            + "    android:layout_width=\"match_parent\"\n"
                            + "    android:layout_height=\"match_parent\"\n"
                            + "    android:descendantFocusability=\"blocksDescendants\">\n"
                            + "    <ListView\n"
                            + "        android:layout_width=\"match_parent\"\n"
                            + "        android:layout_height=\"wrap_content\"\n"
                            + "        android:descendantFocusability=\"blocksDescendants\" />\n"
                            + "    <mobi.parchment.widget.adapterview.listview.ListView\n"
                            + "        android:layout_width=\"match_parent\"\n"
                            + "        android:layout_height=\"wrap_content\"\n"
                            + "        android:descendantFocusability=\"blocksDescendants\" />\n"
                            + "    <mobi.parchment.widget.adapterview.gridview.GridView\n"
                            + "        android:layout_width=\"match_parent\"\n"
                            + "        android:layout_height=\"wrap_content\"\n"
                            + "        android:descendantFocusability=\"blocksDescendants\" />\n"
                            + "    <mobi.parchment.widget.adapterview.gridpatternview.GridPatternView\n"
                            + "        android:layout_width=\"match_parent\"\n"
                            + "        android:layout_height=\"wrap_content\"\n"
                            + "        android:descendantFocusability=\"blocksDescendants\" />\n"
                            + "    <mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView\n"
                            + "        android:layout_width=\"match_parent\"\n"
                            + "        android:layout_height=\"wrap_content\"\n"
                            + "        android:descendantFocusability=\"blocksDescendants\" />\n"
                            + "    <mobi.parchment.widget.adapterview.justifiedgridview.JustifiedGridView\n"
                            + "        android:layout_width=\"match_parent\"\n"
                            + "        android:layout_height=\"wrap_content\"\n"
                            + "        android:descendantFocusability=\"blocksDescendants\" />\n"
                            + "    <mobi.parchment.widget.adapterview.MaskedCarouselView\n"
                            + "        android:layout_width=\"match_parent\"\n"
                            + "        android:layout_height=\"wrap_content\"\n"
                            + "        android:descendantFocusability=\"blocksDescendants\" />\n"
                            + "    <mobi.parchment.widget.adapterview.listview.ListView\n"
                            + "        android:layout_width=\"match_parent\"\n"
                            + "        android:layout_height=\"wrap_content\"\n"
                            + "        android:descendantFocusability=\"afterDescendants\" />\n"
                            + "</LinearLayout>\n");
        final TestFile badJava =
                java(
                        "package sample;\n"
                                + "import android.view.ViewGroup;\n"
                                + "import mobi.parchment.widget.adapterview.AbstractAdapterView;\n"
                                + "import mobi.parchment.widget.adapterview.MaskedCarouselView;\n"
                                + "import mobi.parchment.widget.adapterview.gridview.GridView;\n"
                                + "import mobi.parchment.widget.adapterview.listview.ListView;\n"
                                + "public final class TvSetup {\n"
                                + "    public void configure(\n"
                                + "            final ListView parchmentList,\n"
                                + "            final GridView parchmentGrid,\n"
                                + "            final MaskedCarouselView carousel,\n"
                                + "            final AbstractAdapterView base,\n"
                                + "            final android.widget.ListView androidList) {\n"
                                + "        parchmentList.setDescendantFocusability("
                                + "ViewGroup.FOCUS_BLOCK_DESCENDANTS);\n"
                                + "        parchmentGrid.setDescendantFocusability("
                                + "ViewGroup.FOCUS_AFTER_DESCENDANTS);\n"
                                + "        carousel.setDescendantFocusability("
                                + "ViewGroup.FOCUS_BLOCK_DESCENDANTS);\n"
                                + "        base.setDescendantFocusability("
                                + "ViewGroup.FOCUS_BLOCK_DESCENDANTS);\n"
                                + "        androidList.setDescendantFocusability("
                                + "ViewGroup.FOCUS_BLOCK_DESCENDANTS);\n"
                                + "    }\n"
                                + "}\n");
        final TestFile badKotlin =
                kotlin(
                        "package sample\n"
                                + "import android.view.ViewGroup\n"
                                + "import mobi.parchment.widget.adapterview.gridpatternview"
                                + ".GridPatternView\n"
                                + "fun configureTv(grid: GridPatternView) {\n"
                                + "    grid.descendantFocusability ="
                                + " ViewGroup.FOCUS_BLOCK_DESCENDANTS\n"
                                + "    grid.descendantFocusability ="
                                + " ViewGroup.FOCUS_BEFORE_DESCENDANTS\n"
                                + "}\n");

        // 1. Leanback / hybrid TV app: flags all 6 bad XML Parchment collections + 3 Java calls
        // + 1 Kotlin property assignment = 10 errors (and ignores android.widget.ListView,
        // LinearLayout, and afterDescendants/beforeDescendants).
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.TV_LEANBACK_MANIFEST,
                                LintTestStubs.VIEW_GROUP_STUB,
                                LintTestStubs.FRAMEWORK_LIST_STUB,
                                LintTestStubs.ABSTRACT_ADAPTER_VIEW_STUB,
                                LintTestStubs.PARCHMENT_LIST_STUB,
                                LintTestStubs.PARCHMENT_GRID_STUB,
                                LintTestStubs.PARCHMENT_PATTERN_STUB,
                                LintTestStubs.PARCHMENT_CAROUSEL_STUB,
                                badXml,
                                badJava,
                                badKotlin)
                        .issues(ParchmentTvBlocksDescendantsDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectErrorCount(10));

        // 2. Phone-only app (no android.software.leanback in manifest): strictly 0 warnings/errors.
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.PHONE_ONLY_MANIFEST,
                                LintTestStubs.VIEW_GROUP_STUB,
                                LintTestStubs.FRAMEWORK_LIST_STUB,
                                LintTestStubs.ABSTRACT_ADAPTER_VIEW_STUB,
                                LintTestStubs.PARCHMENT_LIST_STUB,
                                LintTestStubs.PARCHMENT_GRID_STUB,
                                LintTestStubs.PARCHMENT_PATTERN_STUB,
                                LintTestStubs.PARCHMENT_CAROUSEL_STUB,
                                badXml,
                                badJava,
                                badKotlin)
                        .issues(ParchmentTvBlocksDescendantsDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectClean());
    }

    @Test
    public void tvBlocksDescendantsCoversParallaxViewsScopeFunctionsAndKotlinPropertyAssignment() {
        final TestFile parallaxXml =
                xml(
                        "res/layout/tv_parallax.xml",
                        "<LinearLayout"
                            + " xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                            + "    android:layout_width=\"match_parent\"\n"
                            + "    android:layout_height=\"match_parent\">\n"
                            + "    <mobi.parchment.widget.adapterview.ParallaxView\n"
                            + "        android:layout_width=\"match_parent\"\n"
                            + "        android:layout_height=\"match_parent\"\n"
                            + "        android:descendantFocusability=\"blocksDescendants\" />\n"
                            + "    <mobi.parchment.widget.adapterview.RecyclerParallaxView\n"
                            + "        android:layout_width=\"match_parent\"\n"
                            + "        android:layout_height=\"match_parent\"\n"
                            + "        android:descendantFocusability=\"blocksDescendants\" />\n"
                            + "    <mobi.parchment.widget.adapterview.ParallaxView\n"
                            + "        android:layout_width=\"match_parent\"\n"
                            + "        android:layout_height=\"match_parent\"\n"
                            + "        android:descendantFocusability=\"afterDescendants\" />\n"
                            + "</LinearLayout>\n");
        final TestFile kotlinScopes =
                kotlin(
                        "package sample\n"
                                + "import android.view.ViewGroup\n"
                                + "import mobi.parchment.widget.adapterview.ParallaxView\n"
                                + "import mobi.parchment.widget.adapterview.RecyclerParallaxView\n"
                                + "import mobi.parchment.widget.adapterview.listview.ListView\n"
                                + "class KotlinCustomList : ListView() {\n"
                                + "    var customProp: Int = 0\n"
                                + "    fun configureSelf() {\n"
                                + "        descendantFocusability ="
                                + " ViewGroup.FOCUS_BLOCK_DESCENDANTS\n"
                                + "    }\n"
                                + "}\n"
                                + "fun configureScopes(\n"
                                + "    listView: ListView,\n"
                                + "    parallax: ParallaxView,\n"
                                + "    recyclerParallax: RecyclerParallaxView,\n"
                                + "    androidList: android.widget.ListView,\n"
                                + ") {\n"
                                + "    listView.apply {\n"
                                + "        descendantFocusability ="
                                + " ViewGroup.FOCUS_BLOCK_DESCENDANTS\n"
                                + "    }\n"
                                + "    with(listView) {\n"
                                + "        descendantFocusability ="
                                + " ViewGroup.FOCUS_BLOCK_DESCENDANTS\n"
                                + "    }\n"
                                + "    listView.run {\n"
                                + "        descendantFocusability ="
                                + " ViewGroup.FOCUS_BLOCK_DESCENDANTS\n"
                                + "    }\n"
                                + "    parallax.apply {\n"
                                + "        setDescendantFocusability("
                                + "ViewGroup.FOCUS_BLOCK_DESCENDANTS)\n"
                                + "    }\n"
                                + "    with(recyclerParallax) {\n"
                                + "        descendantFocusability ="
                                + " ViewGroup.FOCUS_BLOCK_DESCENDANTS\n"
                                + "    }\n"
                                + "    listView.also {\n"
                                + "        it.descendantFocusability ="
                                + " ViewGroup.FOCUS_BLOCK_DESCENDANTS\n"
                                + "    }\n"
                                + "    listView.let { v ->\n"
                                + "        v.descendantFocusability ="
                                + " ViewGroup.FOCUS_BLOCK_DESCENDANTS\n"
                                + "    }\n"
                                + "    // Inner non-Parchment scope MUST NOT false-positive!\n"
                                + "    listView.apply {\n"
                                + "        androidList.apply {\n"
                                + "            descendantFocusability ="
                                + " ViewGroup.FOCUS_BLOCK_DESCENDANTS\n"
                                + "        }\n"
                                + "    }\n"
                                + "    // Safe mode in scope MUST NOT false-positive!\n"
                                + "    parallax.apply {\n"
                                + "        descendantFocusability ="
                                + " ViewGroup.FOCUS_AFTER_DESCENDANTS\n"
                                + "    }\n"
                                + "}\n");

        // 2 XML (ParallaxView + RecyclerParallaxView) + 1 subclass implicit + 7 scope functions =
        // 10 errors (never double-reported across UCallExpression / UBinaryExpression).
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.TV_LEANBACK_MANIFEST,
                                LintTestStubs.VIEW_GROUP_STUB,
                                LintTestStubs.FRAMEWORK_LIST_STUB,
                                LintTestStubs.ABSTRACT_ADAPTER_VIEW_STUB,
                                LintTestStubs.PARCHMENT_LIST_STUB,
                                LintTestStubs.PARALLAX_VIEW_STUB,
                                LintTestStubs.RECYCLER_PARALLAX_VIEW_STUB,
                                parallaxXml,
                                kotlinScopes)
                        .issues(ParchmentTvBlocksDescendantsDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectErrorCount(10));

        // Pure Kotlin property assignment (UBinaryExpression(ASSIGN) in K2 UAST without Java
        // synthetic setter lowering) across direct write and apply/with/run scope blocks.
        final TestFile kotlinPropertyHostStub =
                kotlin(
                        "package mobi.parchment.widget.adapterview\n"
                                + "open class ParallaxView {\n"
                                + "    var descendantFocusability: Int = 0\n"
                                + "}\n");
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.TV_LEANBACK_MANIFEST,
                                LintTestStubs.VIEW_GROUP_STUB,
                                kotlinPropertyHostStub,
                                kotlin(
                                        "package sample\n"
                                                + "import android.view.ViewGroup\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".ParallaxView\n"
                                                + "fun configureKotlinProperty(pv:"
                                                + " ParallaxView) {\n"
                                                + "    pv.descendantFocusability ="
                                                + " ViewGroup.FOCUS_BLOCK_DESCENDANTS\n"
                                                + "    pv.apply {\n"
                                                + "        descendantFocusability ="
                                                + " ViewGroup.FOCUS_BLOCK_DESCENDANTS\n"
                                                + "    }\n"
                                                + "    with(pv) {\n"
                                                + "        descendantFocusability ="
                                                + " ViewGroup.FOCUS_BLOCK_DESCENDANTS\n"
                                                + "    }\n"
                                                + "    pv.run {\n"
                                                + "        descendantFocusability ="
                                                + " ViewGroup.FOCUS_AFTER_DESCENDANTS\n"
                                                + "    }\n"
                                                + "}\n"))
                        .issues(ParchmentTvBlocksDescendantsDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectErrorCount(3));
    }
}
