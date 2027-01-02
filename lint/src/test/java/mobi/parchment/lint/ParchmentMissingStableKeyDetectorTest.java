// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import static com.android.tools.lint.checks.infrastructure.TestFiles.java;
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

    @Test
    public void missingStableKeyResolvesStaticKtFacadeExtensionsAndIgnoresUnrelatedReceivers() {
        // Regression test for Bug #2: non-null non-matching receiverType (e.g. *Kt file facade
        // for static top-level extension ParchmentPatternScope.items) must fall through to the
        // resolved extension params[0] check, without false-positiving on unrelated receivers.
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.COMPOSE_STUBS,
                                LintTestStubs.UI_STUBS,
                                LintTestStubs.LAYOUT_STUBS,
                                LintTestStubs.PARCHMENT_NATIVE_STUBS,
                                kotlin(
                                        "@file:JvmName(\"ParchmentExtFacadeKt\")\n"
                                                + "package mobi.parchment.compose.lazy\n"
                                                + "fun <T> ParchmentPatternScope.items(\n"
                                                + "    items: List<T>,\n"
                                                + "    key: ((T) -> Long)?,\n"
                                                + "    itemContent: (T) -> Unit,\n"
                                                + ") {}\n"
                                                + "class UnrelatedScope {\n"
                                                + "    fun items(count: Int, itemContent: (Int) ->"
                                                + " Unit) {}\n"
                                                + "}\n"
                                                + "class UnrelatedHolder {\n"
                                                + "    fun items(scope: ParchmentPatternScope,"
                                                + " itemContent: () -> Unit) {}\n"
                                                + "}\n"
                                                + "class TypedWithoutItems\n"),
                                java(
                                        "package sample;\n"
                                                + "import java.util.List;\n"
                                                + "import kotlin.Unit;\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentExtFacadeKt;\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentPatternScope;\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".UnrelatedHolder;\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".UnrelatedScope;\n"
                                                + "public final class FacadeExtensionCalls {\n"
                                                + "    private void animateItem() {}\n"
                                                + "    public void invoke(\n"
                                                + "            final ParchmentPatternScope scope,\n"
                                                + "            final List<Long> entries,\n"
                                                + "            final UnrelatedScope other,\n"
                                                + "            final UnrelatedHolder holder) {\n"
                                                + "        ParchmentExtFacadeKt.items(\n"
                                                + "                scope, entries, null, x -> {\n"
                                                + "                    animateItem();\n"
                                                + "                    return Unit.INSTANCE;\n"
                                                + "                });\n"
                                                + "        ParchmentExtFacadeKt.items(\n"
                                                + "                scope, entries, x -> x, x -> {\n"
                                                + "                    animateItem();\n"
                                                + "                    return Unit.INSTANCE;\n"
                                                + "                });\n"
                                                + "        other.items(5, i -> {\n"
                                                + "            animateItem();\n"
                                                + "            return Unit.INSTANCE;\n"
                                                + "        });\n"
                                                + "        holder.items(scope, () -> {\n"
                                                + "            animateItem();\n"
                                                + "            return Unit.INSTANCE;\n"
                                                + "        });\n"
                                                + "    }\n"
                                                + "}\n"),
                                kotlin(
                                        "package sample\n"
                                                + "import androidx.compose.foundation.layout.Box\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "import androidx.compose.ui.Modifier\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".LazyParchmentList\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentState\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".TypedWithoutItems\n"
                                                + "@Composable\n"
                                                + "fun UnrelatedTypedReceiverInsideHost(\n"
                                                + "    state: ParchmentState,\n"
                                                + "    other: TypedWithoutItems,\n"
                                                + ") {\n"
                                                + "    LazyParchmentList(state = state) {\n"
                                                + "        other.items(5) { _ ->\n"
                                                + "            Box(Modifier.animateItem())\n"
                                                + "        }\n"
                                                + "    }\n"
                                                + "}\n"))
                        .issues(ParchmentMissingStableKeyDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectWarningCount(1));
    }

    @Test
    public void missingStableKeyHandlesUnresolvedFallbackParenthesizedNullAndNamedContent() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.COMPOSE_STUBS,
                                kotlin(
                                        "package sample\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "@Composable\n"
                                                + "fun UnresolvedFallbackCases(entries:"
                                                + " List<Long>) {\n"
                                                + "    LazyParchmentList {\n"
                                                + "        items(10) { Box(Modifier.animateItem())"
                                                + " }\n"
                                                + "        items(10, { it.toLong() }) {"
                                                + " Box(Modifier.animateItem()) }\n"
                                                + "        items(10, (null)) {"
                                                + " Box(Modifier.animateItem()) }\n"
                                                + "        items(count = 10, key = (null)) {"
                                                + " Box(Modifier.animateItem()) }\n"
                                                + "        items(10, contentType = { \"row\" }) {"
                                                + " Box(Modifier.animateItem()) }\n"
                                                + "        items(count = 10, itemContent = {"
                                                + " Box(Modifier.animateItem()) })\n"
                                                + "        items(count = 10, content = {"
                                                + " Box(Modifier.animateItem()) })\n"
                                                + "        items(10)\n"
                                                + "    }\n"
                                                + "    UnknownLazyHost {\n"
                                                + "        items(10) { Box(Modifier.animateItem())"
                                                + " }\n"
                                                + "    }\n"
                                                + "    val detached = {\n"
                                                + "        items(10) { Box(Modifier.animateItem())"
                                                + " }\n"
                                                + "    }\n"
                                                + "    items(10) { Box(Modifier.animateItem()) }\n"
                                                + "}\n"))
                        .issues(ParchmentMissingStableKeyDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectWarningCount(6));
    }

    @Test
    public void missingStableKeyHandlesCompiledStaticKtFacadeExtensionAndParenthesizedKey() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.COMPILED_LAZY_SCOPE_JAR,
                                java(
                                        "package sample;\n"
                                                + "import java.util.List;\n"
                                                + "import kotlin.Unit;\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentPatternScope;\n"
                                                + "import mobi.parchment.compose.lazy.StubKt;\n"
                                                + "public final class CompiledFacadeCaller {\n"
                                                + "    public void run(\n"
                                                + "            final ParchmentPatternScope scope,\n"
                                                + "            final List<Long> entries) {\n"
                                                + "        StubKt.items(\n"
                                                + "                scope,\n"
                                                + "                entries,\n"
                                                + "                null,\n"
                                                + "                x -> null,\n"
                                                + "                (itemScope, item) -> {\n"
                                                + "                    itemScope.animateItem("
                                                + "Unit.INSTANCE);\n"
                                                + "                    return Unit.INSTANCE;\n"
                                                + "                });\n"
                                                + "        StubKt.items(\n"
                                                + "                scope,\n"
                                                + "                entries,\n"
                                                + "                x -> x,\n"
                                                + "                x -> null,\n"
                                                + "                (itemScope, item) -> {\n"
                                                + "                    itemScope.animateItem("
                                                + "Unit.INSTANCE);\n"
                                                + "                    return Unit.INSTANCE;\n"
                                                + "                });\n"
                                                + "    }\n"
                                                + "}\n"),
                                kotlin(
                                        "package sample\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".LazyParchmentList\n"
                                                + "fun parenthesizedNamedKey() {\n"
                                                + "    LazyParchmentList {\n"
                                                + "        items(count = 5, key = (({"
                                                + " it.toLong() }))) { _ ->\n"
                                                + "            Unit.animateItem()\n"
                                                + "        }\n"
                                                + "        items(count = 5, key = null) { _ ->\n"
                                                + "            Unit.hashCode()\n"
                                                + "        }\n"
                                                + "    }\n"
                                                + "}\n"))
                        .issues(ParchmentMissingStableKeyDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectWarningCount(1));
    }
}
