// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import static com.android.tools.lint.checks.infrastructure.TestFiles.java;
import static com.android.tools.lint.checks.infrastructure.TestFiles.kotlin;
import static com.android.tools.lint.checks.infrastructure.TestFiles.manifest;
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

    @Test
    public void tvBlocksDescendantsHandlesHexConstantsUnresolvedScopesAndManifestEdgeCases() {
        final TestFile edgeXml =
                xml(
                        "res/layout/tv_edge.xml",
                        "<LinearLayout"
                                + " xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                                + "    xmlns:app=\"http://schemas.android.com/apk/res-auto\"\n"
                                + "    android:layout_width=\"match_parent\"\n"
                                + "    android:layout_height=\"match_parent\">\n"
                                + "    <mobi.parchment.widget.adapterview.listview.ListView\n"
                                + "        android:layout_width=\"match_parent\"\n"
                                + "        android:layout_height=\"wrap_content\"\n"
                                + "        app:descendantFocusability=\"blocksDescendants\" />\n"
                                + "</LinearLayout>\n");
        final TestFile edgeKotlin =
                kotlin(
                        "package sample\n"
                                + "import android.view.ViewGroup\n"
                                + "import mobi.parchment.widget.adapterview.listview.ListView\n"
                                + "const val BLOCK_HEX = 0x60000\n"
                                + "object OtherConsts {\n"
                                + "    const val FOCUS_BLOCK_DESCENDANTS = 7\n"
                                + "}\n"
                                + "class SubList : ListView() {\n"
                                + "    var otherProp: Int = 0\n"
                                + "    fun configureLabeled(other: Any) {\n"
                                + "        otherProp = 1\n"
                                + "        other.apply(0) {\n"
                                + "            this@SubList.descendantFocusability = 0x60000\n"
                                + "        }\n"
                                + "    }\n"
                                + "}\n"
                                + "fun edgeScopes(\n"
                                + "    lv: ListView?,\n"
                                + "    other: Any,\n"
                                + "    dynamicVal: Int,\n"
                                + ") {\n"
                                + "    ((lv))!!.setDescendantFocusability(0x60000)\n"
                                + "    lv!!.descendantFocusability = BLOCK_HEX\n"
                                + "    lv.descendantFocusability ="
                                + " OtherConsts.FOCUS_BLOCK_DESCENDANTS\n"
                                + "    lv.descendantFocusability = dynamicVal\n"
                                + "    // Unresolved scope overloads force"
                                + " resolveParameterScopeLambdaReceiver &\n"
                                + "    // resolveImplicitScopeOrClass fallback traversal:\n"
                                + "    lv.also(0) {\n"
                                + "        it.descendantFocusability ="
                                + " ViewGroup.FOCUS_BLOCK_DESCENDANTS\n"
                                + "    }\n"
                                + "    lv.let(0) { v ->\n"
                                + "        v.descendantFocusability ="
                                + " ViewGroup.FOCUS_BLOCK_DESCENDANTS\n"
                                + "        other.descendantFocusability ="
                                + " ViewGroup.FOCUS_BLOCK_DESCENDANTS\n"
                                + "    }\n"
                                + "    lv.let(0) { a, _ ->\n"
                                + "        a.descendantFocusability ="
                                + " ViewGroup.FOCUS_BLOCK_DESCENDANTS\n"
                                + "    }\n"
                                + "    lv.also(0) {\n"
                                + "        unknownCall().descendantFocusability ="
                                + " ViewGroup.FOCUS_BLOCK_DESCENDANTS\n"
                                + "        object : Any() {\n"
                                + "            fun nested() {\n"
                                + "                it.descendantFocusability ="
                                + " ViewGroup.FOCUS_BLOCK_DESCENDANTS\n"
                                + "            }\n"
                                + "        }\n"
                                + "    }\n"
                                + "    lv.apply(0) {\n"
                                + "        this@apply.descendantFocusability ="
                                + " ViewGroup.FOCUS_BLOCK_DESCENDANTS\n"
                                + "    }\n"
                                + "    with(lv, 0) {\n"
                                + "        this.descendantFocusability ="
                                + " ViewGroup.FOCUS_BLOCK_DESCENDANTS\n"
                                + "    }\n"
                                + "}\n");
        final TestFile javaFieldHost =
                java(
                        "package sample;\n"
                                + "import mobi.parchment.widget.adapterview.listview.ListView;\n"
                                + "public final class FieldHost extends ListView {\n"
                                + "    public int descendantFocusability;\n"
                                + "    public int otherField;\n"
                                + "    public void setBoth() {\n"
                                + "        this.otherField = 0x60000;\n"
                                + "        this.descendantFocusability = 0x60000;\n"
                                + "    }\n"
                                + "}\n");

        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.TV_LEANBACK_MANIFEST,
                                LintTestStubs.VIEW_GROUP_STUB,
                                LintTestStubs.ABSTRACT_ADAPTER_VIEW_STUB,
                                LintTestStubs.PARCHMENT_LIST_STUB,
                                edgeXml,
                                edgeKotlin,
                                javaFieldHost)
                        .issues(ParchmentTvBlocksDescendantsDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectErrorCount(8));

        // Missing manifest completely -> clean; unresolved ViewGroup constant with Leanback ->
        // still flags via simpleReferenceName fallback.
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.VIEW_GROUP_STUB,
                                LintTestStubs.ABSTRACT_ADAPTER_VIEW_STUB,
                                LintTestStubs.PARCHMENT_LIST_STUB,
                                edgeKotlin)
                        .issues(ParchmentTvBlocksDescendantsDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectClean());

        final TestFile multiFeatureManifest =
                manifest(
                        "<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                                + "    package=\"sample.tv.multi\">\n"
                                + "    <!-- hybrid features -->\n"
                                + "    <uses-feature android:name=\"android.hardware.touchscreen\""
                                + " android:required=\"false\" />\n"
                                + "    <uses-feature android:name=\"android.software.leanback\""
                                + " android:required=\"false\" />\n"
                                + "</manifest>\n");
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                multiFeatureManifest,
                                LintTestStubs.ABSTRACT_ADAPTER_VIEW_STUB,
                                LintTestStubs.PARCHMENT_LIST_STUB,
                                xml(
                                        "res/values/strings.xml",
                                        "<resources><string name=\"a\">b</string></resources>\n"),
                                java(
                                        "package sample;\n"
                                                + "public final class NonFinalConsts {\n"
                                                + "    public static int FOCUS_BLOCK_DESCENDANTS ="
                                                + " 7;\n"
                                                + "    public static int FOCUS_OTHER = 9;\n"
                                                + "}\n"),
                                kotlin(
                                        "package sample\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".listview.ListView\n"
                                                + "fun unresolvedConstAndScopes(\n"
                                                + "    lv: ListView,\n"
                                                + "    other: Any,\n"
                                                + ") {\n"
                                                + "    lv.setDescendantFocusability("
                                                + "ViewGroup.FOCUS_BLOCK_DESCENDANTS)\n"
                                                + "    lv.setDescendantFocusability("
                                                + "NonFinalConsts.FOCUS_BLOCK_DESCENDANTS)\n"
                                                + "    lv.setDescendantFocusability("
                                                + "NonFinalConsts.FOCUS_OTHER)\n"
                                                + "    lv.run(0) {\n"
                                                + "        this.descendantFocusability = 0x60000\n"
                                                + "    }\n"
                                                + "    with {\n"
                                                + "        descendantFocusability = 0x60000\n"
                                                + "    }\n"
                                                + "    other.apply(0) {\n"
                                                + "        this@missingLabel"
                                                + ".descendantFocusability = 0x60000\n"
                                                + "    }\n"
                                                + "}\n"))
                        .issues(ParchmentTvBlocksDescendantsDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectErrorCount(2));
    }
}
