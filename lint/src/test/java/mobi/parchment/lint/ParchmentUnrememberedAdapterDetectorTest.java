// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import static com.android.tools.lint.checks.infrastructure.TestFiles.kotlin;

import org.junit.Test;

/** Detector tests for {@link ParchmentUnrememberedAdapterDetector} across Kotlin 1.9 and 2.0. */
public final class ParchmentUnrememberedAdapterDetectorTest {

    @Test
    public void unrememberedAdapterFlagsPositionalAndNamedAllocationsInComposable() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.ADAPTER_STUBS,
                                LintTestStubs.BASE_ADAPTER_STUBS,
                                LintTestStubs.COMPOSE_STUBS,
                                LintTestStubs.SHELF_STORE_STUB,
                                LintTestStubs.PARCHMENT_COMPOSE_STUBS,
                                kotlin(
                                        "package sample\n"
                                                + "import android.widget.BaseAdapter\n"
                                                + "import androidx.compose.runtime"
                                                + ".Composable\n"
                                                + "import mobi.parchment.compose"
                                                + ".ParallaxLayers\n"
                                                + "import mobi.parchment.compose"
                                                + ".ParchmentList\n"
                                                + "import mobi.parchment.compose"
                                                + ".ParchmentParallax\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".ShelfStateStore\n"
                                                + "class DemoAdapter : BaseAdapter()\n"
                                                + "@Composable\n"
                                                + "fun BadScreen(store: ShelfStateStore)"
                                                + " {\n"
                                                + "    val localAdapter = DemoAdapter()\n"
                                                + "    ParchmentList(1L, DemoAdapter(),"
                                                + " store)\n"
                                                + "    ParchmentList(2L, localAdapter,"
                                                + " store)\n"
                                                + "    ParchmentList(listId = 3L, adapter ="
                                                + " DemoAdapter(), state = store)\n"
                                                + "    ParchmentList(listId = 4L, adapter ="
                                                + " localAdapter, state = store)\n"
                                                + "    ParchmentParallax(pairId = 5L,"
                                                + " layers = ParallaxLayers(localAdapter,"
                                                + " localAdapter), state = store)\n"
                                                + "}\n"))
                        .issues(ParchmentUnrememberedAdapterDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectWarningCount(5));
    }

    @Test
    public void unrememberedAdapterAllowsRememberedHoistedShadowedAndNonComposableLambdas() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.ADAPTER_STUBS,
                                LintTestStubs.BASE_ADAPTER_STUBS,
                                LintTestStubs.COMPOSE_STUBS,
                                LintTestStubs.UI_STUBS,
                                LintTestStubs.LAYOUT_STUBS,
                                LintTestStubs.SHELF_STORE_STUB,
                                LintTestStubs.PARCHMENT_COMPOSE_STUBS,
                                kotlin(
                                        "package sample\n"
                                                + "import android.widget.Adapter\n"
                                                + "import android.widget.BaseAdapter\n"
                                                + "import androidx.compose.foundation.layout"
                                                + ".Button\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "import androidx.compose.runtime"
                                                + ".DisposableEffect\n"
                                                + "import androidx.compose.runtime"
                                                + ".LaunchedEffect\n"
                                                + "import androidx.compose.runtime.remember\n"
                                                + "import androidx.compose.runtime"
                                                + ".rememberSaveable\n"
                                                + "import mobi.parchment.compose"
                                                + ".ParchmentList\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".ShelfStateStore\n"
                                                + "class DemoAdapter : BaseAdapter()\n"
                                                + "fun setContent(body: @Composable () -> Unit)"
                                                + " {}\n"
                                                + "fun mountHost(store: ShelfStateStore) {\n"
                                                + "    val hoistedOutside = DemoAdapter()\n"
                                                + "    setContent { ParchmentList(3L,"
                                                + " hoistedOutside, store) }\n"
                                                + "}\n"
                                                + "@Composable\n"
                                                + "fun GoodScreen(hoisted: Adapter, store:"
                                                + " ShelfStateStore, flag: Boolean) {\n"
                                                + "    val adapter = remember { DemoAdapter()"
                                                + " }\n"
                                                + "    val saved = rememberSaveable {"
                                                + " DemoAdapter() }\n"
                                                + "    if (flag) {\n"
                                                + "        val adapter = DemoAdapter()\n"
                                                + "        adapter.hashCode()\n"
                                                + "    }\n"
                                                + "    LaunchedEffect(Unit) {\n"
                                                + "        val adapter = DemoAdapter()\n"
                                                + "        adapter.hashCode()\n"
                                                + "    }\n"
                                                + "    DisposableEffect(Unit) {\n"
                                                + "        val adapter = DemoAdapter()\n"
                                                + "        onDispose { adapter.hashCode() }\n"
                                                + "    }\n"
                                                + "    Button(onClick = {\n"
                                                + "        val adapter = DemoAdapter()\n"
                                                + "        adapter.hashCode()\n"
                                                + "    }) {\n"
                                                + "        ParchmentList(listId = 1L, adapter ="
                                                + " adapter, state = store)\n"
                                                + "    }\n"
                                                + "    ParchmentList(2L, saved, store)\n"
                                                + "    ParchmentList(4L, hoisted, store)\n"
                                                + "}\n"))
                        .issues(ParchmentUnrememberedAdapterDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectClean());
    }

    @Test
    public void unrememberedAdapterHandlesObjectLiteralsUnresolvedAdaptersAndNonComposableSites() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.ADAPTER_STUBS,
                                LintTestStubs.BASE_ADAPTER_STUBS,
                                LintTestStubs.COMPOSE_STUBS,
                                LintTestStubs.SHELF_STORE_STUB,
                                LintTestStubs.PARCHMENT_COMPOSE_STUBS,
                                kotlin(
                                        "package sample\n"
                                                + "import android.widget.BaseAdapter\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "import androidx.compose.runtime.remember\n"
                                                + "import mobi.parchment.compose.ParchmentList\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".ShelfStateStore\n"
                                                + "class CustomAdapter : BaseAdapter()\n"
                                                + "fun outsideComposable(store: ShelfStateStore)"
                                                + " {\n"
                                                + "    ParchmentList(1L, CustomAdapter(), store)\n"
                                                + "}\n"
                                                + "@Composable\n"
                                                + "fun ObjectLiteralAndHelperCases(store:"
                                                + " ShelfStateStore) {\n"
                                                + "    val anon = object : BaseAdapter() {}\n"
                                                + "    ParchmentList(1L, object : BaseAdapter()"
                                                + " {}, store)\n"
                                                + "    ParchmentList(2L, anon, store)\n"
                                                + "    ParchmentList(3L, remember {"
                                                + " CustomAdapter() }, store)\n"
                                                + "    val notAnAdapter = StringBuilder()\n"
                                                + "    ParchmentList(4L, notAnAdapter, store)\n"
                                                + "    class LocalHelper {\n"
                                                + "        fun build(): CustomAdapter ="
                                                + " CustomAdapter()\n"
                                                + "    }\n"
                                                + "    fun localFactory(): CustomAdapter ="
                                                + " CustomAdapter()\n"
                                                + "    val built = localFactory()\n"
                                                + "    ParchmentList(5L, built, store)\n"
                                                + "}\n"))
                        .issues(ParchmentUnrememberedAdapterDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectWarningCount(2));

        // Unresolved *Adapter / ParallaxLayers fallback without stubs.
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.COMPOSE_STUBS,
                                kotlin(
                                        "package sample\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "@Composable\n"
                                                + "fun UnresolvedAdapters(store: Any) {\n"
                                                + "    val local = UnresolvedRowAdapter()\n"
                                                + "    ParchmentList(1L, UnresolvedRowAdapter(),"
                                                + " store)\n"
                                                + "    ParchmentList(2L, local, store)\n"
                                                + "    ParchmentParallax(3L,"
                                                + " ParallaxLayers(local, local), store)\n"
                                                + "    ParchmentList(4L, OtherObject(), store)\n"
                                                + "    ParchmentList(5L, makeAdapter(), store)\n"
                                                + "}\n"))
                        .issues(ParchmentUnrememberedAdapterDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectWarningCount(3));
    }
}
