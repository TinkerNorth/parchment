// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import static com.android.tools.lint.checks.infrastructure.TestFiles.java;
import static com.android.tools.lint.checks.infrastructure.TestFiles.kotlin;

import com.android.tools.lint.checks.infrastructure.TestFile;
import org.junit.Test;

/** Detector tests for {@link ParchmentConstantShelfIdDetector} across Kotlin 1.9 and 2.0. */
public final class ParchmentConstantShelfIdDetectorTest {

    @Test
    public void constantShelfIdFlagsLoopItemsPagersAndAdapterBindMethods() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.ADAPTER_STUBS,
                                LintTestStubs.COMPOSE_STUBS,
                                LintTestStubs.UI_STUBS,
                                LintTestStubs.LAYOUT_STUBS,
                                LintTestStubs.SHELF_STORE_STUB,
                                LintTestStubs.PARCHMENT_COMPOSE_STUBS,
                                LintTestStubs.PARCHMENT_NATIVE_STUBS,
                                kotlin(
                                        "package sample\n"
                                                + "import android.widget.Adapter\n"
                                                + "import androidx.compose.foundation.layout"
                                                + ".HorizontalPager\n"
                                                + "import androidx.compose.foundation.layout"
                                                + ".VerticalPager\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "import mobi.parchment.compose"
                                                + ".ParchmentList\n"
                                                + "import mobi.parchment.compose"
                                                + ".ParchmentShelf\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".LazyParchmentPager\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentState\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".ShelfStateStore\n"
                                                + "fun items(count: Int, body: (Int) -> Unit)"
                                                + " {}\n"
                                                + "@Composable\n"
                                                + "fun BadLoops(adapter: Adapter, store:"
                                                + " ShelfStateStore, pagerState:"
                                                + " ParchmentState) {\n"
                                                + "    for (i in 0..3) {\n"
                                                + "        ParchmentShelf(42L, adapter, store)\n"
                                                + "    }\n"
                                                + "    items(4) { _ ->\n"
                                                + "        ParchmentList(listId = 7L, adapter ="
                                                + " adapter, state = store)\n"
                                                + "    }\n"
                                                + "    HorizontalPager(3) { _ ->\n"
                                                + "        ParchmentShelf(9L, adapter, store)\n"
                                                + "    }\n"
                                                + "    VerticalPager(3) { _ ->\n"
                                                + "        ParchmentList(listId = 10L, adapter"
                                                + " = adapter, state = store)\n"
                                                + "    }\n"
                                                + "    LazyParchmentPager(pagerState) {\n"
                                                + "        items(3) { _ ->\n"
                                                + "            ParchmentShelf(11L, adapter,"
                                                + " store)\n"
                                                + "        }\n"
                                                + "    }\n"
                                                + "}\n"),
                                java(
                                        "package sample;\n"
                                                + "import android.widget.Adapter;\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".ShelfStateStore;\n"
                                                + "public final class BadViewBind {\n"
                                                + "    private final ShelfStateStore mStore ="
                                                + " new ShelfStateStore();\n"
                                                + "    public Object getView(int pos, Object"
                                                + " shelf, Adapter rowAdapter) {\n"
                                                + "        mStore.bind(1L, shelf,"
                                                + " rowAdapter);\n"
                                                + "        return shelf;\n"
                                                + "    }\n"
                                                + "    public void onBindViewHolder(Object"
                                                + " shelf, Adapter rowAdapter, int pos) {\n"
                                                + "        mStore.bind(2L, shelf,"
                                                + " rowAdapter);\n"
                                                + "    }\n"
                                                + "}\n"))
                        .issues(ParchmentConstantShelfIdDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectErrorCount(7));
    }

    @Test
    public void constantShelfIdAllowsDynamicIdsTopLevelLiteralsAndNonIdOverloads() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.ADAPTER_STUBS,
                                LintTestStubs.COMPOSE_STUBS,
                                LintTestStubs.UI_STUBS,
                                LintTestStubs.LAYOUT_STUBS,
                                LintTestStubs.SHELF_STORE_STUB,
                                LintTestStubs.PARCHMENT_COMPOSE_STUBS,
                                kotlin(
                                        "package sample\n"
                                                + "import android.widget.Adapter\n"
                                                + "import androidx.compose.foundation.layout"
                                                + ".HorizontalPager\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "import mobi.parchment.compose"
                                                + ".ParchmentList\n"
                                                + "import mobi.parchment.compose"
                                                + ".ParchmentShelf\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".ShelfStateStore\n"
                                                + "fun items(count: Int, body: (Int) -> Unit)"
                                                + " {}\n"
                                                + "@Composable\n"
                                                + "fun GoodLoops(adapter: Adapter, store:"
                                                + " ShelfStateStore) {\n"
                                                + "    ParchmentList(1L, adapter, store)\n"
                                                + "    for (i in 0..3) {\n"
                                                + "        ParchmentShelf(i.toLong(), adapter,"
                                                + " store)\n"
                                                + "    }\n"
                                                + "    items(4) { index ->\n"
                                                + "        ParchmentList(listId ="
                                                + " index.toLong(), adapter = adapter, state ="
                                                + " store)\n"
                                                + "    }\n"
                                                + "    HorizontalPager(4) { page ->\n"
                                                + "        ParchmentShelf(page.toLong(),"
                                                + " adapter, store)\n"
                                                + "        ParchmentList(adapter = adapter,"
                                                + " listId = page.toLong(), state = store)\n"
                                                + "    }\n"
                                                + "}\n"
                                                + "@Composable fun ParchmentShelf(maxItems:"
                                                + " Int, adapter: Adapter) {}\n"
                                                + "@Composable\n"
                                                + "fun GoodNonIdOverload(adapter: Adapter) {\n"
                                                + "    for (i in 0..3) {\n"
                                                + "        ParchmentShelf(42, adapter)\n"
                                                + "        ParchmentShelf(maxItems = 42,"
                                                + " adapter = adapter)\n"
                                                + "    }\n"
                                                + "}\n"),
                                java(
                                        "package sample;\n"
                                                + "import android.widget.Adapter;\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".ShelfStateStore;\n"
                                                + "public final class GoodViewBind {\n"
                                                + "    private final ShelfStateStore mStore ="
                                                + " new ShelfStateStore();\n"
                                                + "    public void setupOnce(Object shelf,"
                                                + " Adapter adapter) {\n"
                                                + "        mStore.bind(1L, shelf, adapter);\n"
                                                + "    }\n"
                                                + "    public Object getView(int pos, Object"
                                                + " shelf, Adapter rowAdapter) {\n"
                                                + "        mStore.bind(pos, shelf,"
                                                + " rowAdapter);\n"
                                                + "        return shelf;\n"
                                                + "    }\n"
                                                + "    public void onBindViewHolder(Object"
                                                + " shelf, Adapter rowAdapter, long itemId) {\n"
                                                + "        mStore.bind(itemId, shelf,"
                                                + " rowAdapter);\n"
                                                + "    }\n"
                                                + "}\n"))
                        .issues(ParchmentConstantShelfIdDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectClean());
    }

    @Test
    public void constantShelfIdFlagsOnBindRowViewHolderAndTvMaterial3CarouselOnly() {
        final TestFile tvMaterial3Stubs =
                kotlin(
                        "package androidx.tv.material3\n"
                                + "import androidx.compose.runtime.Composable\n"
                                + "@Composable fun Carousel(\n"
                                + "    itemCount: Int,\n"
                                + "    content: @Composable (Int) -> Unit,\n"
                                + ") {}\n");
        final TestFile customCarouselStub =
                kotlin(
                        "package com.example.ui\n"
                                + "import androidx.compose.runtime.Composable\n"
                                + "@Composable fun Carousel(content: @Composable () -> Unit) {"
                                + " content() }\n");

        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.ADAPTER_STUBS,
                                LintTestStubs.COMPOSE_STUBS,
                                LintTestStubs.SHELF_STORE_STUB,
                                LintTestStubs.PARCHMENT_COMPOSE_STUBS,
                                tvMaterial3Stubs,
                                customCarouselStub,
                                java(
                                        "package sample;\n"
                                                + "import android.widget.Adapter;\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".ShelfStateStore;\n"
                                                + "public final class LeanbackRowPresenter {\n"
                                                + "    private final ShelfStateStore mStore ="
                                                + " new ShelfStateStore();\n"
                                                + "    public void onBindRowViewHolder(\n"
                                                + "            final Object holder,\n"
                                                + "            final Object shelf,\n"
                                                + "            final Adapter adapter,\n"
                                                + "            final long rowId) {\n"
                                                + "        mStore.bind(42L, shelf, adapter);\n"
                                                + "        mStore.bind(rowId, shelf,"
                                                + " adapter);\n"
                                                + "    }\n"
                                                + "}\n"),
                                kotlin(
                                        "package sample\n"
                                                + "import android.widget.Adapter\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "import mobi.parchment.compose"
                                                + ".ParchmentShelf\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".ShelfStateStore\n"
                                                + "@Composable\n"
                                                + "fun TvHeroCarousel(\n"
                                                + "    adapter: Adapter,\n"
                                                + "    store: ShelfStateStore,\n"
                                                + ") {\n"
                                                + "    androidx.tv.material3.Carousel("
                                                + "itemCount = 5) { idx ->\n"
                                                + "        ParchmentShelf(shelfId = 100L,"
                                                + " adapter = adapter, state = store)\n"
                                                + "        ParchmentShelf(shelfId ="
                                                + " idx.toLong(), adapter = adapter, state ="
                                                + " store)\n"
                                                + "    }\n"
                                                + "    com.example.ui.Carousel {\n"
                                                + "        ParchmentShelf(shelfId = 200L,"
                                                + " adapter = adapter, state = store)\n"
                                                + "    }\n"
                                                + "}\n"))
                        .issues(ParchmentConstantShelfIdDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectErrorCount(2));
    }

    @Test
    public void constantShelfIdHandlesCompiledAarMixedPositionalAndNamedArgs() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.COMPILED_COMPOSE_HOST_JAR,
                                kotlin(
                                        "package sample\n"
                                                + "import mobi.parchment.compose"
                                                + ".CompiledAdapter\n"
                                                + "import mobi.parchment.compose"
                                                + ".CompiledModifier\n"
                                                + "import mobi.parchment.compose"
                                                + ".CompiledShelfStore\n"
                                                + "import mobi.parchment.compose"
                                                + ".ParchmentShelf\n"
                                                + "fun mixedCompiledCalls(\n"
                                                + "    adapter: CompiledAdapter,\n"
                                                + "    store: CompiledShelfStore,\n"
                                                + ") {\n"
                                                + "    for (i in 0..3) {\n"
                                                + "        // Mixed positional ID + trailing"
                                                + " named arg: MUST flag!\n"
                                                + "        ParchmentShelf(1L, adapter, store,"
                                                + " modifier = CompiledModifier)\n"
                                                + "        // All named with constant ID: MUST"
                                                + " flag!\n"
                                                + "        ParchmentShelf(\n"
                                                + "            shelfId = 2L,\n"
                                                + "            adapter = adapter,\n"
                                                + "            state = store,\n"
                                                + "            modifier = CompiledModifier,\n"
                                                + "        )\n"
                                                + "        // Mixed positional dynamic ID +"
                                                + " named arg: CLEAN\n"
                                                + "        ParchmentShelf(i.toLong(), adapter,"
                                                + " store, modifier = CompiledModifier)\n"
                                                + "        // Compiled non-ID Int overload"
                                                + " with named arg: CLEAN\n"
                                                + "        ParchmentShelf(42, adapter,"
                                                + " modifier = CompiledModifier)\n"
                                                + "    }\n"
                                                + "}\n"))
                        .issues(ParchmentConstantShelfIdDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectErrorCount(2));
    }

    @Test
    public void constantShelfIdCoversNegativeConstantsLoopsUnresolvedBindAndCarouselImports() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.ADAPTER_STUBS,
                                LintTestStubs.COMPOSE_STUBS,
                                LintTestStubs.SHELF_STORE_STUB,
                                LintTestStubs.PARCHMENT_COMPOSE_STUBS,
                                kotlin(
                                        "package sample\n"
                                                + "import android.widget.Adapter\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "import mobi.parchment.compose.ParchmentShelf\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".ShelfStateStore\n"
                                                + "const val FIXED_ID = 77L\n"
                                                + "class FakeStore {\n"
                                                + "    fun bind(key: Long, s: Any, a: Adapter)"
                                                + " {}\n"
                                                + "}\n"
                                                + "@Composable\n"
                                                + "fun EdgeCases(\n"
                                                + "    adapter: Adapter,\n"
                                                + "    store: ShelfStateStore,\n"
                                                + "    fake: FakeStore,\n"
                                                + "    shelf: Any,\n"
                                                + ") {\n"
                                                + "    repeat(3) {\n"
                                                + "        ParchmentShelf(-1L, adapter, store)\n"
                                                + "        ParchmentShelf(FIXED_ID, adapter,"
                                                + " store)\n"
                                                + "        store.bind(10L, shelf, adapter)\n"
                                                + "        fake.bind(10L, shelf, adapter)\n"
                                                + "        // Unresolved bind overload on typed"
                                                + " ShelfStateStore receiver:\n"
                                                + "        store.bind(12L, shelf, adapter, true)\n"
                                                + "    }\n"
                                                + "}\n"),
                                // Unresolved androidx.tv.material3.Carousel via FQN qualifier,
                                // explicit import, star import, and unrelated imports.
                                kotlin(
                                        "package sample.tvfqn\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "@Composable\n"
                                                + "fun FqnCarousel(a: Any, s: Any) {\n"
                                                + "    androidx.tv.material3.Carousel(3) {\n"
                                                + "        ParchmentShelf(1L, a, s)\n"
                                                + "    }\n"
                                                + "    com.example.Carousel(3) {\n"
                                                + "        ParchmentShelf(2L, a, s)\n"
                                                + "    }\n"
                                                + "}\n"),
                                kotlin(
                                        "package sample.tvexplicit\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "import androidx.tv.material3.Carousel\n"
                                                + "@Composable\n"
                                                + "fun ExplicitImportCarousel(a: Any, s: Any) {\n"
                                                + "    Carousel(3) {\n"
                                                + "        ParchmentShelf(3L, a, s)\n"
                                                + "    }\n"
                                                + "}\n"),
                                kotlin(
                                        "package sample.tvstar\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "import androidx.tv.material3.*\n"
                                                + "@Composable\n"
                                                + "fun StarImportCarousel(a: Any, s: Any) {\n"
                                                + "    Carousel(3) {\n"
                                                + "        ParchmentShelf(4L, a, s)\n"
                                                + "    }\n"
                                                + "}\n"),
                                kotlin(
                                        "package sample.tvother\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "import com.example.other.*\n"
                                                + "@Composable\n"
                                                + "fun UnrelatedStarCarousel(a: Any, s: Any) {\n"
                                                + "    Carousel(3) {\n"
                                                + "        ParchmentShelf(5L, a, s)\n"
                                                + "    }\n"
                                                + "}\n"))
                        .issues(ParchmentConstantShelfIdDetector.ISSUE)
                        .allowMissingSdk()
                        .allowCompilationErrors()
                        .run()
                        .expectErrorCount(7));
    }

    @Test
    public void
            constantShelfIdHandlesUnresolvedBindReceiverFallbackQualifiedCallsAndUnaryDynamic() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.ADAPTER_STUBS,
                                LintTestStubs.COMPOSE_STUBS,
                                LintTestStubs.PARCHMENT_COMPOSE_STUBS,
                                java(
                                        "package mobi.parchment.widget.adapterview;\n"
                                                + "public final class ShelfStateStore {}\n"),
                                kotlin(
                                        "package sample\n"
                                                + "import android.widget.Adapter\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".ShelfStateStore\n"
                                                + "class OtherStore\n"
                                                + "@Composable\n"
                                                + "fun UnresolvedBindAndQualifiedCalls(\n"
                                                + "    adapter: Adapter,\n"
                                                + "    store: ShelfStateStore,\n"
                                                + "    other: OtherStore,\n"
                                                + "    shelf: Any,\n"
                                                + "    dynamicId: Long,\n"
                                                + ") {\n"
                                                + "    // Top-level bind outside loop/adapter"
                                                + " method -> clean\n"
                                                + "    store.bind(1L, shelf, adapter)\n"
                                                + "    repeat(2) {\n"
                                                + "        // Unresolved bind on typed"
                                                + " ShelfStateStore -> MUST flag\n"
                                                + "        store.bind(1L, shelf, adapter)\n"
                                                + "        // Unresolved bind on unrelated"
                                                + " receiver / no receiver -> clean\n"
                                                + "        other.bind(1L, shelf, adapter)\n"
                                                + "        bind(1L, shelf, adapter)\n"
                                                + "        unknownStore.bind(1L, shelf,"
                                                + " adapter)\n"
                                                + "        // Qualified Kotlin call +"
                                                + " parenthesized named arg -> MUST flag\n"
                                                + "        mobi.parchment.compose"
                                                + ".ParchmentShelf(\n"
                                                + "            shelfId = ((5L)),\n"
                                                + "            adapter = adapter,\n"
                                                + "            state = store,\n"
                                                + "        )\n"
                                                + "        // Dynamic unary expression -> clean\n"
                                                + "        mobi.parchment.compose"
                                                + ".ParchmentShelf(\n"
                                                + "            shelfId = -dynamicId,\n"
                                                + "            adapter = adapter,\n"
                                                + "            state = store,\n"
                                                + "        )\n"
                                                + "    }\n"
                                                + "}\n"))
                        .issues(ParchmentConstantShelfIdDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectErrorCount(2));
    }
}
