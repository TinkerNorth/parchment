// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import static com.android.tools.lint.checks.infrastructure.TestFiles.java;
import static com.android.tools.lint.checks.infrastructure.TestFiles.kotlin;

import com.android.tools.lint.checks.infrastructure.TestFile;
import org.junit.Test;

/**
 * Control-flow, scope-function, delegate, null-guard, try/finally, and teardown-callback detector
 * tests for {@link ParchmentUnclosedAdpfSinkDetector} across Kotlin 1.9 and 2.0.
 */
public final class ParchmentUnclosedAdpfSinkControlFlowTest {

    @Test
    public void unclosedAdpfSinkHandlesByLazyDelegatesAndAlsoApplyScopeCalls() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.ADPF_STUBS,
                                LintTestStubs.COMPOSE_STUBS,
                                kotlin(
                                        "package sample\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "import androidx.compose.runtime"
                                                + ".DisposableEffect\n"
                                                + "import androidx.compose.runtime.remember\n"
                                                + "import mobi.parchment.adpf"
                                                + ".AdpfWorkloadHintSink\n"
                                                + "class GoodLazyDelegateOwner {\n"
                                                + "    private val sink by lazy {"
                                                + " AdpfWorkloadHintSink.create() }\n"
                                                + "    private val configured by lazy {\n"
                                                + "        AdpfWorkloadHintSink.create().also {"
                                                + " it.hashCode() }\n"
                                                + "    }\n"
                                                + "    fun onDestroy() {\n"
                                                + "        sink.close()\n"
                                                + "        configured.close()\n"
                                                + "    }\n"
                                                + "}\n"
                                                + "class GoodScopeCallOwner {\n"
                                                + "    private val sinkField ="
                                                + " AdpfWorkloadHintSink.create().apply {"
                                                + " hashCode() }\n"
                                                + "    private var assignedField:"
                                                + " AdpfWorkloadHintSink? = null\n"
                                                + "    fun attach() {\n"
                                                + "        assignedField ="
                                                + " AdpfWorkloadHintSink.create().also {"
                                                + " it.hashCode() }.apply { hashCode() }\n"
                                                + "    }\n"
                                                + "    fun detach() {\n"
                                                + "        sinkField.close()\n"
                                                + "        assignedField?.close()\n"
                                                + "    }\n"
                                                + "}\n"
                                                + "fun goodLocalAndReturnAndUse():"
                                                + " AdpfWorkloadHintSink {\n"
                                                + "    val localAlso ="
                                                + " AdpfWorkloadHintSink.create().also {"
                                                + " it.hashCode() }\n"
                                                + "    localAlso.close()\n"
                                                + "    val localApply ="
                                                + " AdpfWorkloadHintSink.create().apply {"
                                                + " hashCode() }\n"
                                                + "    localApply.close()\n"
                                                + "    AdpfWorkloadHintSink.create().also {"
                                                + " it.hashCode() }.use { it.hashCode() }\n"
                                                + "    return"
                                                + " AdpfWorkloadHintSink.create().apply {"
                                                + " hashCode() }\n"
                                                + "}\n"
                                                + "@Composable\n"
                                                + "fun GoodRememberedAlsoApply() {\n"
                                                + "    val sink = remember {\n"
                                                + "        AdpfWorkloadHintSink.create().also {"
                                                + " it.hashCode() }\n"
                                                + "    }\n"
                                                + "    DisposableEffect(sink) { onDispose {"
                                                + " sink.close() } }\n"
                                                + "}\n"))
                        .issues(ParchmentUnclosedAdpfSinkDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectClean());

        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.ADPF_STUBS,
                                kotlin(
                                        "package sample\n"
                                                + "import mobi.parchment.adpf"
                                                + ".AdpfWorkloadHintSink\n"
                                                + "class BadLazyDelegateOwner {\n"
                                                + "    private val sink by lazy {"
                                                + " AdpfWorkloadHintSink.create() }\n"
                                                + "    private val other by lazy {"
                                                + " AdpfWorkloadHintSink.create() }\n"
                                                + "    fun onDestroy() {\n"
                                                + "        other.close()\n"
                                                + "    }\n"
                                                + "}\n"
                                                + "fun badScopeCalls() {\n"
                                                + "    val unclosedAlso ="
                                                + " AdpfWorkloadHintSink.create().also {"
                                                + " it.hashCode() }\n"
                                                + "    unclosedAlso.hashCode()\n"
                                                + "    AdpfWorkloadHintSink.create().apply {"
                                                + " hashCode() }\n"
                                                + "    val letResult ="
                                                + " AdpfWorkloadHintSink.create().let {"
                                                + " it.hashCode() }\n"
                                                + "    letResult.hashCode()\n"
                                                + "    val runResult ="
                                                + " AdpfWorkloadHintSink.create().run {"
                                                + " hashCode() }\n"
                                                + "    runResult.hashCode()\n"
                                                + "}\n"))
                        .issues(ParchmentUnclosedAdpfSinkDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectWarningCount(5));
    }

    @Test
    public void unclosedAdpfSinkFlagsCloseBeforeCreateSingleBranchDeadCallbackAndVarReassignment() {
        final TestFile buttonStub =
                java(
                        "package sample.ui;\n"
                                + "public final class FakeButton {\n"
                                + "    public interface OnClickListener { void onClick(); }\n"
                                + "    public void setOnClickListener(OnClickListener l) {}\n"
                                + "}\n");
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.ADPF_STUBS,
                                buttonStub,
                                kotlin(
                                        "package sample\n"
                                                + "import mobi.parchment.adpf"
                                                + ".AdpfWorkloadHintSink\n"
                                                + "import sample.ui.FakeButton\n"
                                                + "// FN #1: close-before-create (local and"
                                                + " field without teardown)\n"
                                                + "fun fn1CloseBeforeCreateLocal(\n"
                                                + "    existing: AdpfWorkloadHintSink?,\n"
                                                + ") {\n"
                                                + "    var sink = existing\n"
                                                + "    sink?.close()\n"
                                                + "    sink = AdpfWorkloadHintSink.create()\n"
                                                + "}\n"
                                                + "class Fn1CloseBeforeCreateField {\n"
                                                + "    private var sink: AdpfWorkloadHintSink?"
                                                + " = null\n"
                                                + "    fun start() {\n"
                                                + "        sink?.close()\n"
                                                + "        sink ="
                                                + " AdpfWorkloadHintSink.create()\n"
                                                + "    }\n"
                                                + "}\n"
                                                + "// FN #2: single-branch close (if and when)\n"
                                                + "fun fn2SingleBranchIf(flag: Boolean) {\n"
                                                + "    val s = AdpfWorkloadHintSink.create()\n"
                                                + "    if (flag) s.close()\n"
                                                + "}\n"
                                                + "fun fn2SingleBranchWhen(mode: Int) {\n"
                                                + "    val s = AdpfWorkloadHintSink.create()\n"
                                                + "    when (mode) {\n"
                                                + "        0 -> s.close()\n"
                                                + "        else -> Unit\n"
                                                + "    }\n"
                                                + "}\n"
                                                + "// FN #3: dead user-triggered callback\n"
                                                + "fun fn3DeadCallback(button: FakeButton) {\n"
                                                + "    val s = AdpfWorkloadHintSink.create()\n"
                                                + "    button.setOnClickListener { s.close()"
                                                + " }\n"
                                                + "}\n"
                                                + "class Fn3DeadCallbackField(private val"
                                                + " button: FakeButton) {\n"
                                                + "    private var sink: AdpfWorkloadHintSink?"
                                                + " = null\n"
                                                + "    fun start() {\n"
                                                + "        sink ="
                                                + " AdpfWorkloadHintSink.create()\n"
                                                + "    }\n"
                                                + "    fun wireUi() {\n"
                                                + "        button.setOnClickListener {"
                                                + " sink?.close() }\n"
                                                + "    }\n"
                                                + "}\n"
                                                + "// FN #4: var & field reassignment before"
                                                + " close\n"
                                                + "fun fn4VarReassignment(other:"
                                                + " AdpfWorkloadHintSink) {\n"
                                                + "    var s = AdpfWorkloadHintSink.create()\n"
                                                + "    s = other\n"
                                                + "    s.close()\n"
                                                + "}\n"
                                                + "fun fn4DoubleCreateReassignment() {\n"
                                                + "    var s = AdpfWorkloadHintSink.create()\n"
                                                + "    s = AdpfWorkloadHintSink.create()\n"
                                                + "    s.close()\n"
                                                + "}\n"
                                                + "class Fn4FieldOverwriteWithDestroy {\n"
                                                + "    private var sink: AdpfWorkloadHintSink?"
                                                + " = null\n"
                                                + "    fun start(other: AdpfWorkloadHintSink)"
                                                + " {\n"
                                                + "        sink ="
                                                + " AdpfWorkloadHintSink.create()\n"
                                                + "        sink = other\n"
                                                + "    }\n"
                                                + "    fun onDestroy() {\n"
                                                + "        sink?.close()\n"
                                                + "    }\n"
                                                + "}\n"
                                                + "// Nested scope closing unrelated sink MUST"
                                                + " flag!\n"
                                                + "fun nestedUnrelatedScope(other:"
                                                + " AdpfWorkloadHintSink) {\n"
                                                + "    val s = AdpfWorkloadHintSink.create()\n"
                                                + "    s.apply {\n"
                                                + "        other.apply { close() }\n"
                                                + "    }\n"
                                                + "}\n"))
                        .issues(ParchmentUnclosedAdpfSinkDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectWarningCount(10));
    }

    @Test
    public void
            unclosedAdpfSinkAllowsScopeFunctionsNullGuardsTryFinallyAndLifecycleTeardownCallbacks() {
        final TestFile lifecycleStubs =
                kotlin(
                        "package sample.lifecycle\n"
                                + "interface OnAttachStateChangeListener {\n"
                                + "    fun onViewAttachedToWindow()\n"
                                + "    fun onViewDetachedFromWindow()\n"
                                + "}\n"
                                + "fun interface LifecycleEventObserver {\n"
                                + "    fun onStateChanged(event: String)\n"
                                + "}\n"
                                + "class FakeView {\n"
                                + "    fun doOnDetach(block: () -> Unit) {}\n"
                                + "    fun addOnAttachStateChangeListener("
                                + "l: OnAttachStateChangeListener) {}\n"
                                + "}\n"
                                + "class FakeLifecycle {\n"
                                + "    fun addObserver(observer: LifecycleEventObserver) {}\n"
                                + "}\n");
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.ADPF_STUBS,
                                LintTestStubs.COMPOSE_STUBS,
                                lifecycleStubs,
                                kotlin(
                                        "package sample\n"
                                                + "import mobi.parchment.adpf"
                                                + ".AdpfWorkloadHintSink\n"
                                                + "import sample.lifecycle.FakeLifecycle\n"
                                                + "import sample.lifecycle.FakeView\n"
                                                + "import sample.lifecycle"
                                                + ".LifecycleEventObserver\n"
                                                + "import sample.lifecycle"
                                                + ".OnAttachStateChangeListener\n"
                                                + "// FP #1: Kotlin scope functions\n"
                                                + "fun fp1ScopeFunctions() {\n"
                                                + "    val s1 = AdpfWorkloadHintSink.create()\n"
                                                + "    s1.apply { close() }\n"
                                                + "    val s2 = AdpfWorkloadHintSink.create()\n"
                                                + "    with(s2) { close() }\n"
                                                + "    val s3 = AdpfWorkloadHintSink.create()\n"
                                                + "    s3.run { close() }\n"
                                                + "    val s4 = AdpfWorkloadHintSink.create()\n"
                                                + "    s4.also { it.close() }\n"
                                                + "    val s5 = AdpfWorkloadHintSink.create()\n"
                                                + "    s5.let { it.close() }\n"
                                                + "    val s6 = AdpfWorkloadHintSink.create()\n"
                                                + "    s6.let { sink -> sink.close() }\n"
                                                + "    AdpfWorkloadHintSink.create().apply {"
                                                + " close() }\n"
                                                + "    with(AdpfWorkloadHintSink.create()) {"
                                                + " close() }\n"
                                                + "}\n"
                                                + "// Null-guards, both-branch close, alias"
                                                + " before overwrite, and try/finally\n"
                                                + "fun safeControlFlow(\n"
                                                + "    flag: Boolean,\n"
                                                + "    other: AdpfWorkloadHintSink,\n"
                                                + "): Int {\n"
                                                + "    val nullable: AdpfWorkloadHintSink? ="
                                                + " AdpfWorkloadHintSink.create()\n"
                                                + "    if (nullable != null) {\n"
                                                + "        nullable.close()\n"
                                                + "    }\n"
                                                + "    val branched ="
                                                + " AdpfWorkloadHintSink.create()\n"
                                                + "    if (flag) {\n"
                                                + "        branched.close()\n"
                                                + "    } else {\n"
                                                + "        branched.close()\n"
                                                + "    }\n"
                                                + "    var aliased ="
                                                + " AdpfWorkloadHintSink.create()\n"
                                                + "    val keep = aliased\n"
                                                + "    aliased = other\n"
                                                + "    keep.close()\n"
                                                + "    val guarded ="
                                                + " AdpfWorkloadHintSink.create()\n"
                                                + "    try {\n"
                                                + "        return guarded.hashCode()\n"
                                                + "    } finally {\n"
                                                + "        guarded.close()\n"
                                                + "    }\n"
                                                + "}\n"
                                                + "// Legitimate lifecycle teardown callbacks\n"
                                                + "fun safeLifecycleTeardown(\n"
                                                + "    view: FakeView,\n"
                                                + "    lifecycle: FakeLifecycle,\n"
                                                + ") {\n"
                                                + "    val s1 = AdpfWorkloadHintSink.create()\n"
                                                + "    view.doOnDetach { s1.close() }\n"
                                                + "    val s2 = AdpfWorkloadHintSink.create()\n"
                                                + "    view.addOnAttachStateChangeListener(\n"
                                                + "        object :"
                                                + " OnAttachStateChangeListener {\n"
                                                + "            override fun"
                                                + " onViewAttachedToWindow() {}\n"
                                                + "            override fun"
                                                + " onViewDetachedFromWindow() {\n"
                                                + "                s2.close()\n"
                                                + "            }\n"
                                                + "        }\n"
                                                + "    )\n"
                                                + "    val s3 = AdpfWorkloadHintSink.create()\n"
                                                + "    lifecycle.addObserver(\n"
                                                + "        LifecycleEventObserver { event ->\n"
                                                + "            if (event == \"ON_DESTROY\")"
                                                + " s3.close()\n"
                                                + "        }\n"
                                                + "    )\n"
                                                + "}\n"
                                                + "// Idempotent field re-attach with"
                                                + " onDestroy teardown\n"
                                                + "class SafeFieldReattach {\n"
                                                + "    private var sink: AdpfWorkloadHintSink?"
                                                + " = null\n"
                                                + "    fun start() {\n"
                                                + "        sink?.close()\n"
                                                + "        sink ="
                                                + " AdpfWorkloadHintSink.create()\n"
                                                + "    }\n"
                                                + "    fun onDestroy() {\n"
                                                + "        sink?.close()\n"
                                                + "        sink = null\n"
                                                + "    }\n"
                                                + "}\n"))
                        .issues(ParchmentUnclosedAdpfSinkDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectClean());
    }
}
