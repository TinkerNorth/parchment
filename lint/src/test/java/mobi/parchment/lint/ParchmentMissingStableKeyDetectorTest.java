// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import static com.android.tools.lint.checks.infrastructure.TestFiles.kotlin;

import org.junit.Test;

/** Detector tests for {@link ParchmentMissingStableKeyDetector} across Kotlin 1.9 and 2.0. */
public final class ParchmentMissingStableKeyDetectorTest {

    @Test
    public void missingStableKeyFlagsAnimateItemWithoutKeyInLazyParchmentScopes() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.COMPOSE_STUBS,
                                LintTestStubs.UI_STUBS,
                                LintTestStubs.LAYOUT_STUBS,
                                LintTestStubs.PARCHMENT_NATIVE_STUBS,
                                kotlin(
                                        "package sample\n"
                                                + "import androidx.compose.foundation.layout"
                                                + ".Box\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "import androidx.compose.ui.Modifier\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".LazyParchmentGrid\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".LazyParchmentList\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".LazyParchmentPattern\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentPattern\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentState\n"
                                                + "import mobi.parchment.compose.lazy.items\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".itemsIndexed\n"
                                                + "@Composable\n"
                                                + "fun BadAnimatedLists(\n"
                                                + "    s1: ParchmentState,\n"
                                                + "    s2: ParchmentState,\n"
                                                + "    s3: ParchmentState,\n"
                                                + "    s4: ParchmentState,\n"
                                                + "    pattern: ParchmentPattern,\n"
                                                + "    entries: List<Long>,\n"
                                                + ") {\n"
                                                + "    LazyParchmentList(state = s1) {\n"
                                                + "        items(10) { _ ->\n"
                                                + "            Box(Modifier.animateItem())\n"
                                                + "        }\n"
                                                + "    }\n"
                                                + "    LazyParchmentPattern(pattern = pattern,"
                                                + " state = s2) {\n"
                                                + "        items(entries) { _ ->\n"
                                                + "            Box(Modifier.animateItem())\n"
                                                + "        }\n"
                                                + "    }\n"
                                                + "    LazyParchmentGrid(state = s3) {\n"
                                                + "        itemsIndexed(entries) { _, _ ->\n"
                                                + "            Box(Modifier.animateItem())\n"
                                                + "        }\n"
                                                + "    }\n"
                                                + "    LazyParchmentList(state = s4) {\n"
                                                + "        items(count = 10, key = null) { _ ->\n"
                                                + "            Box(Modifier.animateItem())\n"
                                                + "        }\n"
                                                + "    }\n"
                                                + "}\n"))
                        .issues(ParchmentMissingStableKeyDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectWarningCount(4));
    }

    @Test
    public void missingStableKeyAllowsKeyedItemsStaticItemsAndNestedKeyedChildren() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.COMPOSE_STUBS,
                                LintTestStubs.UI_STUBS,
                                LintTestStubs.LAYOUT_STUBS,
                                LintTestStubs.PARCHMENT_NATIVE_STUBS,
                                kotlin(
                                        "package sample\n"
                                                + "import androidx.compose.foundation.layout"
                                                + ".Box\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "import androidx.compose.ui.Modifier\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".LazyParchmentGrid\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".LazyParchmentList\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".LazyParchmentPattern\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".LazyParchmentShelf\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentPattern\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentState\n"
                                                + "import mobi.parchment.compose.lazy.items\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".itemsIndexed\n"
                                                + "@Composable\n"
                                                + "fun GoodAnimatedLists(\n"
                                                + "    s1: ParchmentState,\n"
                                                + "    s2: ParchmentState,\n"
                                                + "    s3: ParchmentState,\n"
                                                + "    s4: ParchmentState,\n"
                                                + "    nested: ParchmentState,\n"
                                                + "    pattern: ParchmentPattern,\n"
                                                + "    entries: List<Long>,\n"
                                                + ") {\n"
                                                + "    LazyParchmentList(state = s1) {\n"
                                                + "        items(count = 10, key = {"
                                                + " it.toLong() }) { _ ->\n"
                                                + "            Box(Modifier.animateItem())\n"
                                                + "        }\n"
                                                + "    }\n"
                                                + "    LazyParchmentPattern(pattern = pattern,"
                                                + " state = s2) {\n"
                                                + "        items(entries, key = { it }) { _ ->\n"
                                                + "            Box(Modifier.animateItem())\n"
                                                + "        }\n"
                                                + "    }\n"
                                                + "    LazyParchmentGrid(state = s3) {\n"
                                                + "        itemsIndexed(entries, key = { _, id"
                                                + " -> id }) { _, _ ->\n"
                                                + "            Box(Modifier.animateItem())\n"
                                                + "        }\n"
                                                + "    }\n"
                                                + "    LazyParchmentList(state = s4) {\n"
                                                + "        items(10) { _ ->\n"
                                                + "            Box(Modifier)\n"
                                                + "            LazyParchmentShelf(state ="
                                                + " nested) {\n"
                                                + "                items(entries, key = { it })"
                                                + " { _ ->\n"
                                                + "                    Box(Modifier"
                                                + ".animateItem())\n"
                                                + "                }\n"
                                                + "            }\n"
                                                + "        }\n"
                                                + "    }\n"
                                                + "}\n"))
                        .issues(ParchmentMissingStableKeyDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectClean());
    }

    @Test
    public void missingStableKeyHandlesCompiledKotlinJarNamedAndPositionalKeys() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.COMPILED_LAZY_SCOPE_JAR,
                                kotlin(
                                        "package sample\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".LazyParchmentList\n"
                                                + "import mobi.parchment.compose.lazy.items\n"
                                                + "fun compiledJarUsage(entries: List<Long>) {\n"
                                                + "    LazyParchmentList {\n"
                                                + "        items(count = entries.size, key = {"
                                                + " entries[it] }) { _ ->\n"
                                                + "            Unit.animateItem()\n"
                                                + "        }\n"
                                                + "        items(entries, key = { it }) { _ ->\n"
                                                + "            Unit.animateItem()\n"
                                                + "        }\n"
                                                + "        items(entries.size, { entries[it] })"
                                                + " { _ ->\n"
                                                + "            Unit.animateItem()\n"
                                                + "        }\n"
                                                + "        items(entries, { it }) { _ ->\n"
                                                + "            Unit.animateItem()\n"
                                                + "        }\n"
                                                + "        items(count = entries.size) { _ ->\n"
                                                + "            Unit.animateItem()\n"
                                                + "        }\n"
                                                + "        items(count = entries.size, key ="
                                                + " null) { _ ->\n"
                                                + "            Unit.animateItem()\n"
                                                + "        }\n"
                                                + "        items(entries) { _ ->\n"
                                                + "            Unit.animateItem()\n"
                                                + "        }\n"
                                                + "        items(count = entries.size,"
                                                + " contentType = { \"card\" }) { _ ->\n"
                                                + "            Unit.animateItem()\n"
                                                + "        }\n"
                                                + "    }\n"
                                                + "}\n"))
                        .issues(ParchmentMissingStableKeyDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectWarningCount(4));
    }

    @Test
    public void missingStableKeyRespectsLazyParchmentCardDeckBoundary() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.COMPOSE_STUBS,
                                LintTestStubs.UI_STUBS,
                                LintTestStubs.LAYOUT_STUBS,
                                LintTestStubs.PARCHMENT_NATIVE_STUBS,
                                kotlin(
                                        "package sample\n"
                                                + "import androidx.compose.foundation.layout"
                                                + ".Box\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "import androidx.compose.ui.Modifier\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".LazyParchmentCardDeck\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".LazyParchmentList\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentCardDeckState\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentState\n"
                                                + "@Composable\n"
                                                + "fun NestedCardDeckBoundary(\n"
                                                + "    listState: ParchmentState,\n"
                                                + "    deckState: ParchmentCardDeckState,\n"
                                                + ") {\n"
                                                + "    LazyParchmentList(state = listState) {\n"
                                                + "        items(5) { _ ->\n"
                                                + "            LazyParchmentCardDeck(state ="
                                                + " deckState) {\n"
                                                + "                items(count = 3, key = {"
                                                + " it.toLong() }) { _ ->\n"
                                                + "                    Box(Modifier"
                                                + ".animateItem())\n"
                                                + "                }\n"
                                                + "            }\n"
                                                + "        }\n"
                                                + "    }\n"
                                                + "}\n"))
                        .issues(ParchmentMissingStableKeyDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectClean());
    }

    @Test
    public void missingStableKeyCoversRealParchmentCardDeckScope() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.COMPOSE_STUBS,
                                LintTestStubs.UI_STUBS,
                                LintTestStubs.LAYOUT_STUBS,
                                LintTestStubs.PARCHMENT_NATIVE_STUBS,
                                kotlin(
                                        "package sample\n"
                                                + "import androidx.compose.foundation.layout"
                                                + ".Box\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "import androidx.compose.ui.Modifier\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".LazyParchmentCardDeck\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentCardDeckState\n"
                                                + "import mobi.parchment.compose.lazy.items\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".itemsIndexed\n"
                                                + "@Composable\n"
                                                + "fun BadDeck(deck: ParchmentCardDeckState,"
                                                + " cards: List<Long>) {\n"
                                                + "    LazyParchmentCardDeck(state = deck) {\n"
                                                + "        items(5) { _ ->\n"
                                                + "            Box(Modifier.animateItem())\n"
                                                + "        }\n"
                                                + "        items(cards) { _ ->\n"
                                                + "            Box(Modifier.animateItem())\n"
                                                + "        }\n"
                                                + "        itemsIndexed(cards) { _, _ ->\n"
                                                + "            Box(Modifier.animateItem())\n"
                                                + "        }\n"
                                                + "    }\n"
                                                + "}\n"
                                                + "@Composable\n"
                                                + "fun GoodDeck(deck: ParchmentCardDeckState,"
                                                + " cards: List<Long>) {\n"
                                                + "    LazyParchmentCardDeck(state = deck) {\n"
                                                + "        items(5, key = { it.toLong() }) { _"
                                                + " ->\n"
                                                + "            Box(Modifier.animateItem())\n"
                                                + "        }\n"
                                                + "        items(cards, key = { it }) { _ ->\n"
                                                + "            Box(Modifier.animateItem())\n"
                                                + "        }\n"
                                                + "        itemsIndexed(cards, key = { _, id ->"
                                                + " id }) { _, _ ->\n"
                                                + "            Box(Modifier.animateItem())\n"
                                                + "        }\n"
                                                + "    }\n"
                                                + "}\n"))
                        .issues(ParchmentMissingStableKeyDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectWarningCount(3));
    }
}
