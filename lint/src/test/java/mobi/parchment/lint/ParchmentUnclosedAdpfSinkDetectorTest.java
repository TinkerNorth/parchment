// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import static com.android.tools.lint.checks.infrastructure.TestFiles.java;
import static com.android.tools.lint.checks.infrastructure.TestFiles.kotlin;

import org.junit.Test;

/**
 * Core lifecycle and holder/owner field ownership detector tests for {@link
 * ParchmentUnclosedAdpfSinkDetector} across Kotlin 1.9 and 2.0.
 */
public final class ParchmentUnclosedAdpfSinkDetectorTest {

    @Test
    public void unclosedAdpfSinkFlagsLeaksAcrossFieldsInlineCallsUnrelatedTryAndSuffixNames() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.ADPF_STUBS,
                                LintTestStubs.COMPOSE_STUBS,
                                java(
                                        "package sample;\n"
                                                + "import mobi.parchment.adpf"
                                                + ".AdpfWorkloadHintSink;\n"
                                                + "public final class BadAdpfJava {\n"
                                                + "    private AdpfWorkloadHintSink mSink;\n"
                                                + "    public void attach() {\n"
                                                + "        mSink ="
                                                + " AdpfWorkloadHintSink.create();\n"
                                                + "    }\n"
                                                + "    public void inlineLeak(final"
                                                + " AutoCloseable other) {\n"
                                                + "        consume(AdpfWorkloadHintSink"
                                                + ".create());\n"
                                                + "        try { other.close(); } catch"
                                                + " (Exception e) {}\n"
                                                + "    }\n"
                                                + "    public void unrelatedTry(final"
                                                + " AutoCloseable other) throws Exception {\n"
                                                + "        try (AutoCloseable res = other) {\n"
                                                + "            final AdpfWorkloadHintSink"
                                                + " leaked = AdpfWorkloadHintSink.create();\n"
                                                + "            consume(leaked);\n"
                                                + "        }\n"
                                                + "    }\n"
                                                + "    public void suffixNameTrap(final"
                                                + " AdpfWorkloadHintSink mySink) {\n"
                                                + "        final AdpfWorkloadHintSink sink ="
                                                + " AdpfWorkloadHintSink.create();\n"
                                                + "        mySink.close();\n"
                                                + "        consume(sink);\n"
                                                + "    }\n"
                                                + "    private void consume(final Object obj)"
                                                + " {}\n"
                                                + "}\n"),
                                kotlin(
                                        "package sample\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "import androidx.compose.runtime.remember\n"
                                                + "import mobi.parchment.adpf"
                                                + ".AdpfWorkloadHintSink\n"
                                                + "class UnclosedProperty {\n"
                                                + "    private val sink ="
                                                + " AdpfWorkloadHintSink.create()\n"
                                                + "}\n"
                                                + "@Composable\n"
                                                + "fun BadAdpfKotlin() {\n"
                                                + "    val sink = remember {"
                                                + " AdpfWorkloadHintSink.create() }\n"
                                                + "}\n"
                                                + "fun unrelatedUse(other: AutoCloseable) {\n"
                                                + "    other.use {\n"
                                                + "        val leaked ="
                                                + " AdpfWorkloadHintSink.create()\n"
                                                + "        leaked.hashCode()\n"
                                                + "    }\n"
                                                + "}\n"))
                        .issues(ParchmentUnclosedAdpfSinkDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectWarningCount(7)
                        .expectContains(
                                "AdpfWorkloadHintSink.create() should be paired with"
                                        + " close()"));
    }

    @Test
    public void unclosedAdpfSinkAllowsProperLifecyclePropertiesUseReturnsAndDisposableEffect() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.ADPF_STUBS,
                                LintTestStubs.COMPOSE_STUBS,
                                java(
                                        "package sample;\n"
                                                + "import mobi.parchment.adpf"
                                                + ".AdpfWorkloadHintSink;\n"
                                                + "public final class GoodAdpfJava {\n"
                                                + "    private final AdpfWorkloadHintSink"
                                                + " mInitSink ="
                                                + " AdpfWorkloadHintSink.create();\n"
                                                + "    private AdpfWorkloadHintSink mSink;\n"
                                                + "    public void attach() {\n"
                                                + "        mSink ="
                                                + " AdpfWorkloadHintSink.create();\n"
                                                + "    }\n"
                                                + "    public void detach() {\n"
                                                + "        mInitSink.close();\n"
                                                + "        if (mSink != null) { mSink.close();"
                                                + " }\n"
                                                + "    }\n"
                                                + "    public void scoped() {\n"
                                                + "        try (AdpfWorkloadHintSink temp ="
                                                + " AdpfWorkloadHintSink.create()) {}\n"
                                                + "    }\n"
                                                + "    public AdpfWorkloadHintSink"
                                                + " createDirect() {\n"
                                                + "        return"
                                                + " AdpfWorkloadHintSink.create();\n"
                                                + "    }\n"
                                                + "    public AdpfWorkloadHintSink"
                                                + " createViaLocal() {\n"
                                                + "        final AdpfWorkloadHintSink sink ="
                                                + " AdpfWorkloadHintSink.create();\n"
                                                + "        return sink;\n"
                                                + "    }\n"
                                                + "}\n"),
                                kotlin(
                                        "package sample\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "import androidx.compose.runtime"
                                                + ".DisposableEffect\n"
                                                + "import androidx.compose.runtime.remember\n"
                                                + "import mobi.parchment.adpf"
                                                + ".AdpfWorkloadHintSink\n"
                                                + "class PropertyInitOwner {\n"
                                                + "    private val sink ="
                                                + " AdpfWorkloadHintSink.create()\n"
                                                + "    fun onDestroy() {\n"
                                                + "        sink.close()\n"
                                                + "    }\n"
                                                + "}\n"
                                                + "class VarPropertyOwner {\n"
                                                + "    private var sink: AdpfWorkloadHintSink?"
                                                + " = null\n"
                                                + "    fun onStart() {\n"
                                                + "        sink ="
                                                + " AdpfWorkloadHintSink.create()\n"
                                                + "    }\n"
                                                + "    fun onStop() {\n"
                                                + "        sink?.close()\n"
                                                + "    }\n"
                                                + "}\n"
                                                + "fun makeLocalReturn(): AdpfWorkloadHintSink"
                                                + " {\n"
                                                + "    val sink ="
                                                + " AdpfWorkloadHintSink.create()\n"
                                                + "    return sink\n"
                                                + "}\n"
                                                + "fun directUse() {\n"
                                                + "    AdpfWorkloadHintSink.create().use {"
                                                + " it.hashCode() }\n"
                                                + "    val local ="
                                                + " AdpfWorkloadHintSink.create()\n"
                                                + "    local.use { it.hashCode() }\n"
                                                + "}\n"
                                                + "@Composable\n"
                                                + "fun GoodAdpfKotlin() {\n"
                                                + "    val sink = remember {"
                                                + " AdpfWorkloadHintSink.create() }\n"
                                                + "    DisposableEffect(sink) { onDispose {"
                                                + " sink.close() } }\n"
                                                + "}\n"))
                        .issues(ParchmentUnclosedAdpfSinkDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectClean());
    }

    @Test
    public void unclosedAdpfSinkDistinguishesSameNamedFieldsInNestedOwners() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.ADPF_STUBS,
                                java(
                                        "package sample;\n"
                                                + "import mobi.parchment.adpf"
                                                + ".AdpfWorkloadHintSink;\n"
                                                + "public final class Presenter {\n"
                                                + "    static final class Card {"
                                                + " AdpfWorkloadHintSink sink; }\n"
                                                + "    static final class Banner {"
                                                + " AdpfWorkloadHintSink sink; }\n"
                                                + "    void bind(Card card, Banner banner) {\n"
                                                + "        card.sink ="
                                                + " AdpfWorkloadHintSink.create();\n"
                                                + "        banner.sink ="
                                                + " AdpfWorkloadHintSink.create();\n"
                                                + "    }\n"
                                                + "    void unbind(Card card) {"
                                                + " card.sink.close(); }\n"
                                                + "}\n"),
                                kotlin(
                                        "package sample\n"
                                                + "import mobi.parchment.adpf"
                                                + ".AdpfWorkloadHintSink\n"
                                                + "class Screen {\n"
                                                + "    class Tile { var sink:"
                                                + " AdpfWorkloadHintSink? = null }\n"
                                                + "    class Rail { var sink:"
                                                + " AdpfWorkloadHintSink? = null }\n"
                                                + "    fun bind(tile: Tile, rail: Rail) {\n"
                                                + "        tile.sink ="
                                                + " AdpfWorkloadHintSink.create()\n"
                                                + "        rail.sink ="
                                                + " AdpfWorkloadHintSink.create()\n"
                                                + "    }\n"
                                                + "    fun unbind(rail: Rail) { rail.sink?.let"
                                                + " { it.close() } }\n"
                                                + "}\n"))
                        .issues(ParchmentUnclosedAdpfSinkDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectWarningCount(2)
                        .expectContains("banner.sink = AdpfWorkloadHintSink.create()")
                        .expectContains("tile.sink = AdpfWorkloadHintSink.create()"));
    }

    @Test
    public void unclosedAdpfSinkDoesNotAcceptClosingAnotherHolderOfTheSameType() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.ADPF_STUBS,
                                java(
                                        "package sample;\n"
                                                + "import mobi.parchment.adpf"
                                                + ".AdpfWorkloadHintSink;\n"
                                                + "public final class Presenter {\n"
                                                + "    static final class Card {"
                                                + " AdpfWorkloadHintSink sink; }\n"
                                                + "    void bind(Card first, Card second) {\n"
                                                + "        first.sink ="
                                                + " AdpfWorkloadHintSink.create();\n"
                                                + "        second.sink.close();\n"
                                                + "    }\n"
                                                + "}\n"),
                                kotlin(
                                        "package sample\n"
                                                + "import mobi.parchment.adpf"
                                                + ".AdpfWorkloadHintSink\n"
                                                + "class Screen {\n"
                                                + "    class Tile { var sink:"
                                                + " AdpfWorkloadHintSink? = null }\n"
                                                + "    fun bind(old: Tile, next: Tile) {\n"
                                                + "        next.sink ="
                                                + " AdpfWorkloadHintSink.create()\n"
                                                + "        old.sink?.apply { close() }\n"
                                                + "    }\n"
                                                + "}\n"))
                        .issues(ParchmentUnclosedAdpfSinkDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectWarningCount(2)
                        .expectContains("first.sink = AdpfWorkloadHintSink.create()")
                        .expectContains("next.sink = AdpfWorkloadHintSink.create()"));
    }

    @Test
    public void unclosedAdpfSinkAllowsNestedHolderToReleaseItsOwnField() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.ADPF_STUBS,
                                java(
                                        "package sample;\n"
                                                + "import mobi.parchment.adpf"
                                                + ".AdpfWorkloadHintSink;\n"
                                                + "public final class Presenter {\n"
                                                + "    static final class Card implements"
                                                + " AutoCloseable {\n"
                                                + "        AdpfWorkloadHintSink sink;\n"
                                                + "        @Override public void close() {"
                                                + " sink.close(); }\n"
                                                + "    }\n"
                                                + "    void bind(Card card) { card.sink ="
                                                + " AdpfWorkloadHintSink.create(); }\n"
                                                + "}\n"),
                                kotlin(
                                        "package sample\n"
                                                + "import mobi.parchment.adpf"
                                                + ".AdpfWorkloadHintSink\n"
                                                + "class Screen {\n"
                                                + "    class Tile : AutoCloseable {\n"
                                                + "        var sink: AdpfWorkloadHintSink? ="
                                                + " null\n"
                                                + "        override fun close() { sink?.let {"
                                                + " it.close() } }\n"
                                                + "    }\n"
                                                + "    fun bind(tile: Tile) { tile.sink ="
                                                + " AdpfWorkloadHintSink.create() }\n"
                                                + "}\n"))
                        .issues(ParchmentUnclosedAdpfSinkDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectClean());
    }

    @Test
    public void unclosedAdpfSinkAllowsQualifiedHolderFieldClosedInPresenterOrAdapter() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.ADPF_STUBS,
                                java(
                                        "package sample;\n"
                                                + "import mobi.parchment.adpf"
                                                + ".AdpfWorkloadHintSink;\n"
                                                + "public final class LeanbackRowPresenter {\n"
                                                + "    static final class RowHolder {\n"
                                                + "        AdpfWorkloadHintSink sink;\n"
                                                + "    }\n"
                                                + "    public void onBindViewHolder(final"
                                                + " RowHolder holder) {\n"
                                                + "        holder.sink ="
                                                + " AdpfWorkloadHintSink.create();\n"
                                                + "    }\n"
                                                + "    public void onUnbindViewHolder(final"
                                                + " RowHolder holder) {\n"
                                                + "        if (holder.sink != null) {\n"
                                                + "            holder.sink.close();\n"
                                                + "            holder.sink = null;\n"
                                                + "        }\n"
                                                + "    }\n"
                                                + "}\n"),
                                java(
                                        "package sample;\n"
                                                + "import mobi.parchment.adpf"
                                                + ".AdpfWorkloadHintSink;\n"
                                                + "public final class LocalAliasAdapter {\n"
                                                + "    static final class ItemHolder {\n"
                                                + "        AdpfWorkloadHintSink adpf;\n"
                                                + "    }\n"
                                                + "    public void onBindViewHolder(final"
                                                + " ItemHolder holder) {\n"
                                                + "        holder.adpf ="
                                                + " AdpfWorkloadHintSink.create();\n"
                                                + "    }\n"
                                                + "    public void onViewRecycled(final"
                                                + " ItemHolder holder) {\n"
                                                + "        final AdpfWorkloadHintSink sink ="
                                                + " holder.adpf;\n"
                                                + "        if (sink != null) {\n"
                                                + "            sink.close();\n"
                                                + "            holder.adpf = null;\n"
                                                + "        }\n"
                                                + "    }\n"
                                                + "}\n"),
                                kotlin(
                                        "package sample\n"
                                                + "import mobi.parchment.adpf"
                                                + ".AdpfWorkloadHintSink\n"
                                                + "class KotlinRowHolder {\n"
                                                + "    var sink: AdpfWorkloadHintSink? = null\n"
                                                + "}\n"
                                                + "class KotlinRowAdapter {\n"
                                                + "    fun onBindViewHolder(holder:"
                                                + " KotlinRowHolder) {\n"
                                                + "        holder.sink ="
                                                + " AdpfWorkloadHintSink.create()\n"
                                                + "    }\n"
                                                + "    fun onViewRecycled(holder:"
                                                + " KotlinRowHolder) {\n"
                                                + "        holder.sink?.close()\n"
                                                + "        holder.sink = null\n"
                                                + "    }\n"
                                                + "}\n"))
                        .issues(ParchmentUnclosedAdpfSinkDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectClean());

        // Qualified holder assignment WITHOUT close() must still report a warning.
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.ADPF_STUBS,
                                java(
                                        "package sample;\n"
                                                + "import mobi.parchment.adpf"
                                                + ".AdpfWorkloadHintSink;\n"
                                                + "public final class LeakingPresenter {\n"
                                                + "    static final class Holder {\n"
                                                + "        AdpfWorkloadHintSink sink;\n"
                                                + "    }\n"
                                                + "    public void onBindViewHolder(final"
                                                + " Holder holder) {\n"
                                                + "        holder.sink ="
                                                + " AdpfWorkloadHintSink.create();\n"
                                                + "    }\n"
                                                + "}\n"))
                        .issues(ParchmentUnclosedAdpfSinkDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectWarningCount(1));
    }
}
