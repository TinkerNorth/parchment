// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import static com.android.tools.lint.checks.infrastructure.TestFiles.java;
import static com.android.tools.lint.checks.infrastructure.TestFiles.kotlin;

import org.junit.Test;

/**
 * Detector tests for {@link ParchmentMutatedPatternDefinitionDetector} across Kotlin 1.9 and 2.0.
 */
public final class ParchmentMutatedPatternDefinitionDetectorTest {

    @Test
    public void mutatedPatternDefinitionHandlesCompiledClasspathFieldAssignments() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.PATTERN_ITEM_STUB,
                                LintTestStubs.PATTERN_STUBS,
                                LintTestStubs.PATTERN_VIEW_STUBS,
                                java(
                                        "package sample;\n"
                                                + "import java.io.StreamTokenizer;\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".gridpatternview"
                                                + ".GridPatternGroupDefinition;\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".gridpatternview"
                                                + ".GridPatternItemDefinition;\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".gridpatternview.GridPatternView;\n"
                                                + "public final class CompiledFieldAssignment"
                                                + " {\n"
                                                + "    public void configure(\n"
                                                + "            final GridPatternView view,\n"
                                                + "            final StreamTokenizer"
                                                + " tokenizer) {\n"
                                                + "        tokenizer.nval = 1.0;\n"
                                                + "        final GridPatternItemDefinition"
                                                + " item = new GridPatternItemDefinition(0, 0,"
                                                + " 1, 1);\n"
                                                + "        final GridPatternGroupDefinition"
                                                + " group = new GridPatternGroupDefinition();\n"
                                                + "        group.addGridPatternItemDefinition("
                                                + "item);\n"
                                                + "        view.addGridPatternGroupDefinition("
                                                + "group);\n"
                                                + "        tokenizer.nval = 2.0;\n"
                                                + "        tokenizer.sval = \"ok\";\n"
                                                + "    }\n"
                                                + "}\n"))
                        .issues(ParchmentMutatedPatternDefinitionDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectClean());
    }

    @Test
    public void mutatedPatternDefinitionFlagsRealMutatorAfterAllRegistrationSites() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.PATTERN_ITEM_STUB,
                                LintTestStubs.PATTERN_STUBS,
                                LintTestStubs.PATTERN_VIEW_STUBS,
                                LintTestStubs.PATTERN_LAYOUT_MANAGER_STUBS,
                                LintTestStubs.RV_PATTERN_LAYOUT_MANAGER_STUB,
                                LintTestStubs.SECTION_LAYOUT_STUBS,
                                java(
                                        "package sample;\n"
                                                + "import java.util.Arrays;\n"
                                                + "import java.util.Collections;\n"
                                                + "import java.util.List;\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".gridpatternview"
                                                + ".GridPatternGroupDefinition;\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".gridpatternview"
                                                + ".GridPatternItemDefinition;\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".gridpatternview"
                                                + ".GridPatternLayoutManager;\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".gridpatternview.GridPatternView;\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".gridpatternview.PatternLayoutManager;\n"
                                                + "public final class BadJavaPattern {\n"
                                                + "    public void configure(\n"
                                                + "            final GridPatternView view,\n"
                                                + "            final GridPatternLayoutManager"
                                                + " lm,\n"
                                                + "            final boolean flag) {\n"
                                                + "        final GridPatternItemDefinition"
                                                + " item = new GridPatternItemDefinition(0, 0,"
                                                + " 1, 1);\n"
                                                + "        final GridPatternGroupDefinition g1"
                                                + " = new GridPatternGroupDefinition();\n"
                                                + "        g1.addGridPatternItemDefinition("
                                                + "item);\n"
                                                + "        view.addGridPatternGroupDefinition("
                                                + "g1);\n"
                                                + "        g1.addGridPatternItemDefinition("
                                                + "item);\n"
                                                + "        final GridPatternGroupDefinition g2"
                                                + " = new GridPatternGroupDefinition();\n"
                                                + "        lm.addGridPatternGroupDefinition("
                                                + "g2);\n"
                                                + "        if (flag) {\n"
                                                + "            g2.addGridPatternItemDefinition("
                                                + "item);\n"
                                                + "        }\n"
                                                + "        final GridPatternGroupDefinition g3"
                                                + " = new GridPatternGroupDefinition();\n"
                                                + "        new PatternLayoutManager(1, 0, 1f,"
                                                + " Collections.singletonList(g3));\n"
                                                + "        g3.addGridPatternItemDefinition("
                                                + "item);\n"
                                                + "        final GridPatternGroupDefinition g4"
                                                + " = new GridPatternGroupDefinition();\n"
                                                + "        new PatternLayoutManager(1, 0, 1f,"
                                                + " Arrays.asList(g4));\n"
                                                + "        g4.addGridPatternItemDefinition("
                                                + "item);\n"
                                                + "        final GridPatternGroupDefinition g5"
                                                + " = new GridPatternGroupDefinition();\n"
                                                + "        new PatternLayoutManager(1, 0, 1f,"
                                                + " List.of(g5));\n"
                                                + "        g5.addGridPatternItemDefinition("
                                                + "item);\n"
                                                + "    }\n"
                                                + "}\n"),
                                kotlin(
                                        "package sample\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".gridpatternview"
                                                + ".GridPatternGroupDefinition\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".gridpatternview"
                                                + ".GridPatternItemDefinition\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".gridpatternview.PatternLayoutManager\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".gridpatternview.SectionLayout\n"
                                                + "fun badKotlinPattern() {\n"
                                                + "    val item = GridPatternItemDefinition(0,"
                                                + " 0, 1, 1)\n"
                                                + "    val g1 = GridPatternGroupDefinition()\n"
                                                + "    SectionLayout.mosaic(g1)\n"
                                                + "    g1.addGridPatternItemDefinition(item)\n"
                                                + "    val g2 = GridPatternGroupDefinition()\n"
                                                + "    PatternLayoutManager(1, 0, 1f,"
                                                + " listOf(g2))\n"
                                                + "    g2.addGridPatternItemDefinition(item)\n"
                                                + "    val g3 = GridPatternGroupDefinition()\n"
                                                + "    PatternLayoutManager(1, 0, 1f,"
                                                + " mutableListOf(g3))\n"
                                                + "    g3.addGridPatternItemDefinition(item)\n"
                                                + "}\n"))
                        .issues(ParchmentMutatedPatternDefinitionDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectWarningCount(8));
    }

    @Test
    public void mutatedPatternDefinitionAllowsBeforeRegistrationReassignmentAndExclusiveBranches() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.PATTERN_ITEM_STUB,
                                LintTestStubs.PATTERN_STUBS,
                                LintTestStubs.PATTERN_VIEW_STUBS,
                                LintTestStubs.SECTION_LAYOUT_STUBS,
                                java(
                                        "package sample;\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".gridpatternview"
                                                + ".GridPatternGroupDefinition;\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".gridpatternview"
                                                + ".GridPatternItemDefinition;\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".gridpatternview.GridPatternView;\n"
                                                + "public final class GoodJavaPattern {\n"
                                                + "    public void configure(final"
                                                + " GridPatternView view, final boolean flag)"
                                                + " {\n"
                                                + "        final GridPatternItemDefinition"
                                                + " item = new GridPatternItemDefinition(0, 0,"
                                                + " 1, 1);\n"
                                                + "        GridPatternGroupDefinition group ="
                                                + " new GridPatternGroupDefinition();\n"
                                                + "        group.addGridPatternItemDefinition("
                                                + "item);\n"
                                                + "        view.addGridPatternGroupDefinition("
                                                + "group);\n"
                                                + "        group = new"
                                                + " GridPatternGroupDefinition();\n"
                                                + "        group.addGridPatternItemDefinition("
                                                + "item);\n"
                                                + "        final GridPatternGroupDefinition"
                                                + " branched = new"
                                                + " GridPatternGroupDefinition();\n"
                                                + "        if (flag) {\n"
                                                + "            view"
                                                + ".addGridPatternGroupDefinition(branched);\n"
                                                + "        } else {\n"
                                                + "            branched"
                                                + ".addGridPatternItemDefinition(item);\n"
                                                + "        }\n"
                                                + "    }\n"
                                                + "}\n"),
                                kotlin(
                                        "package sample\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".gridpatternview"
                                                + ".GridPatternGroupDefinition\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".gridpatternview"
                                                + ".GridPatternItemDefinition\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".gridpatternview.SectionLayout\n"
                                                + "fun goodWhenBranches(mode: Int) {\n"
                                                + "    val item = GridPatternItemDefinition(0,"
                                                + " 0, 1, 1)\n"
                                                + "    val group ="
                                                + " GridPatternGroupDefinition()\n"
                                                + "    when (mode) {\n"
                                                + "        0 -> SectionLayout.mosaic(group)\n"
                                                + "        else ->"
                                                + " group.addGridPatternItemDefinition(item)\n"
                                                + "    }\n"
                                                + "}\n"
                                                + "class UnrelatedBuilder {\n"
                                                + "    fun addGridPatternItemDefinition(x:"
                                                + " Any) {}\n"
                                                + "}\n"
                                                + "fun registerOther(x: Any) {}\n"
                                                + "fun addGridPatternGroupDefinition(x: Any)"
                                                + " {}\n"
                                                + "fun goodUnrelatedReceiver() {\n"
                                                + "    val other = UnrelatedBuilder()\n"
                                                + "    addGridPatternGroupDefinition(other)\n"
                                                + "    other.addGridPatternItemDefinition("
                                                + "Unit)\n"
                                                + "}\n"))
                        .issues(ParchmentMutatedPatternDefinitionDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectClean());
    }

    @Test
    public void mutatedPatternDefinitionMergesWhenBranchesAndPreservesReassignment() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.PATTERN_ITEM_STUB,
                                LintTestStubs.PATTERN_STUBS,
                                LintTestStubs.PATTERN_VIEW_STUBS,
                                LintTestStubs.SECTION_LAYOUT_STUBS,
                                kotlin(
                                        "package sample\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".gridpatternview"
                                                + ".GridPatternGroupDefinition\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".gridpatternview"
                                                + ".GridPatternItemDefinition\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".gridpatternview.GridPatternView\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".gridpatternview.SectionLayout\n"
                                                + "fun badWhenRegisteredOnAllPaths(\n"
                                                + "    mode: Int,\n"
                                                + "    view: GridPatternView,\n"
                                                + ") {\n"
                                                + "    val item = GridPatternItemDefinition(0,"
                                                + " 0, 1, 1)\n"
                                                + "    val g1 = GridPatternGroupDefinition()\n"
                                                + "    when (mode) {\n"
                                                + "        0 -> SectionLayout.mosaic(g1)\n"
                                                + "        else ->"
                                                + " view.addGridPatternGroupDefinition(g1)\n"
                                                + "    }\n"
                                                + "    g1.addGridPatternItemDefinition(item)\n"
                                                + "    val g2 = GridPatternGroupDefinition()\n"
                                                + "    when (mode) {\n"
                                                + "        0 -> return\n"
                                                + "        else -> SectionLayout.mosaic(g2)\n"
                                                + "    }\n"
                                                + "    g2.addGridPatternItemDefinition(item)\n"
                                                + "}\n"
                                                + "fun goodWhenReassignedOnAllPaths(mode: Int)"
                                                + " {\n"
                                                + "    val item = GridPatternItemDefinition(0,"
                                                + " 0, 1, 1)\n"
                                                + "    var g = GridPatternGroupDefinition()\n"
                                                + "    SectionLayout.mosaic(g)\n"
                                                + "    when (mode) {\n"
                                                + "        0 -> g ="
                                                + " GridPatternGroupDefinition()\n"
                                                + "        else -> g ="
                                                + " GridPatternGroupDefinition()\n"
                                                + "    }\n"
                                                + "    g.addGridPatternItemDefinition(item)\n"
                                                + "}\n"))
                        .issues(ParchmentMutatedPatternDefinitionDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectWarningCount(2));
    }

    @Test
    public void mutatedPatternDefinitionCoversArraysConstructorsJavaSwitchAndUnresolvedFactories() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.PATTERN_ITEM_STUB,
                                LintTestStubs.PATTERN_STUBS,
                                LintTestStubs.PATTERN_VIEW_STUBS,
                                LintTestStubs.SECTION_LAYOUT_STUBS,
                                LintTestStubs.COMPOSE_STUBS,
                                LintTestStubs.UI_STUBS,
                                LintTestStubs.PARCHMENT_NATIVE_STUBS,
                                java(
                                        "package sample;\n"
                                                + "import java.util.List;\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".gridpatternview"
                                                + ".GridPatternGroupDefinition;\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".gridpatternview"
                                                + ".GridPatternItemDefinition;\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".gridpatternview.GridPatternView;\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".gridpatternview.SectionLayout;\n"
                                                + "public abstract class SwitchAndArrayPattern {\n"
                                                + "    public abstract void abstractNoBody();\n"
                                                + "    public void run(\n"
                                                + "            final GridPatternView view,\n"
                                                + "            final int mode,\n"
                                                + "            final boolean flag) {\n"
                                                + "        final GridPatternItemDefinition item ="
                                                + " new GridPatternItemDefinition(0, 0, 1, 1);\n"
                                                + "        final GridPatternGroupDefinition g1 ="
                                                + " new GridPatternGroupDefinition();\n"
                                                + "        final GridPatternGroupDefinition g2 ="
                                                + " new GridPatternGroupDefinition();\n"
                                                + "        SectionLayout.mosaic(new"
                                                + " GridPatternGroupDefinition[] { g1, g2 });\n"
                                                + "        g1.addGridPatternItemDefinition(item);\n"
                                                + "        g2.addGridPatternItemDefinition(item);\n"
                                                + "        final GridPatternGroupDefinition g3 ="
                                                + " new GridPatternGroupDefinition();\n"
                                                + "        switch (mode) {\n"
                                                + "            case 0:\n"
                                                + "            case 1:\n"
                                                + "                SectionLayout.mosaic(g3);\n"
                                                + "                break;\n"
                                                + "            default:\n"
                                                + "                view"
                                                + ".addGridPatternGroupDefinition(g3);\n"
                                                + "                break;\n"
                                                + "        }\n"
                                                + "        g3.addGridPatternItemDefinition(item);\n"
                                                + "        final GridPatternGroupDefinition g4 ="
                                                + " new GridPatternGroupDefinition();\n"
                                                + "        if (flag) {\n"
                                                + "            SectionLayout.mosaic(g4);\n"
                                                + "        }\n"
                                                + "        // Registered on only one branch ->"
                                                + " clean\n"
                                                + "        g4.addGridPatternItemDefinition(item);\n"
                                                + "        if (flag) { return; } else { return;"
                                                + " }\n"
                                                + "    }\n"
                                                + "}\n"),
                                kotlin(
                                        "package sample\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentPattern\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".gridpatternview"
                                                + ".GridPatternGroupDefinition\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".gridpatternview"
                                                + ".GridPatternItemDefinition\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".gridpatternview.SectionLayout\n"
                                                + "object FakeList {\n"
                                                + "    fun of(x: Any): List<Any> = emptyList()\n"
                                                + "    fun asList(x: Any): List<Any> ="
                                                + " emptyList()\n"
                                                + "    fun singletonList(x: Any): List<Any> ="
                                                + " emptyList()\n"
                                                + "}\n"
                                                + "fun constructorAndUnresolvedListFactories("
                                                + "mode: Int) {\n"
                                                + "    val item = GridPatternItemDefinition(0, 0,"
                                                + " 1, 1)\n"
                                                + "    val g1 = GridPatternGroupDefinition()\n"
                                                + "    ParchmentPattern(listOf(g1))\n"
                                                + "    g1.addGridPatternItemDefinition(item)\n"
                                                + "    // Unresolved List.of / Arrays.asList /"
                                                + " Collections.singletonList fallback:\n"
                                                + "    val g2 = GridPatternGroupDefinition()\n"
                                                + "    ParchmentPattern(List.of(g2))\n"
                                                + "    g2.addGridPatternItemDefinition(item)\n"
                                                + "    val g3 = GridPatternGroupDefinition()\n"
                                                + "    ParchmentPattern(Arrays.asList(g3))\n"
                                                + "    g3.addGridPatternItemDefinition(item)\n"
                                                + "    val g4 = GridPatternGroupDefinition()\n"
                                                + "    ParchmentPattern("
                                                + "Collections.singletonList(g4))\n"
                                                + "    g4.addGridPatternItemDefinition(item)\n"
                                                + "    // Unrelated factories must NOT mark as"
                                                + " registered:\n"
                                                + "    val g5 = GridPatternGroupDefinition()\n"
                                                + "    ParchmentPattern(FakeList.of(g5))\n"
                                                + "    ParchmentPattern(FakeList.asList(g5))\n"
                                                + "    ParchmentPattern("
                                                + "FakeList.singletonList(g5))\n"
                                                + "    g5.addGridPatternItemDefinition(item)\n"
                                                + "    // Subjectless when with non-exhaustive"
                                                + " branch:\n"
                                                + "    val g6 = GridPatternGroupDefinition()\n"
                                                + "    when {\n"
                                                + "        mode == 0 -> SectionLayout.mosaic(g6)\n"
                                                + "    }\n"
                                                + "    g6.addGridPatternItemDefinition(item)\n"
                                                + "}\n"))
                        .issues(ParchmentMutatedPatternDefinitionDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectWarningCount(7));
    }
}
