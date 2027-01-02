// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import static com.android.tools.lint.checks.infrastructure.TestFiles.java;
import static com.android.tools.lint.checks.infrastructure.TestFiles.kotlin;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiParameter;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import mobi.parchment.lint.SinkOriginResolver.UastMemberTarget;
import org.jetbrains.uast.UElement;
import org.jetbrains.uast.ULambdaExpression;
import org.jetbrains.uast.UParameter;
import org.jetbrains.uast.UReferenceExpression;
import org.jetbrains.uast.UReturnExpression;
import org.jetbrains.uast.UVariable;
import org.junit.Test;

/**
 * Behavioral and unit tests for {@link SinkOriginResolver} and {@link UastMemberTarget} covering
 * target identity/equality, wrapper unwrapping, multi-resource try-with-resources, and unresolved
 * receiver resolution.
 */
public final class SinkOriginResolverTest {

    private static PsiParameter proxyParam(final String name, final PsiElement parent) {
        return (PsiParameter)
                Proxy.newProxyInstance(
                        PsiParameter.class.getClassLoader(),
                        new Class<?>[] {PsiParameter.class},
                        new InvocationHandler() {
                            @Override
                            public Object invoke(
                                    final Object proxy, final Method method, final Object[] args) {
                                final String m = method.getName();
                                if ("getName".equals(m)) {
                                    return name;
                                }
                                if ("getParent".equals(m)) {
                                    return parent;
                                }
                                if ("getNavigationElement".equals(m)) {
                                    return proxy;
                                }
                                if ("equals".equals(m)) {
                                    return proxy == args[0];
                                }
                                if ("hashCode".equals(m)) {
                                    return System.identityHashCode(proxy);
                                }
                                return null;
                            }
                        });
    }

    private static UReferenceExpression proxyRef(final PsiElement resolved) {
        return (UReferenceExpression)
                Proxy.newProxyInstance(
                        UReferenceExpression.class.getClassLoader(),
                        new Class<?>[] {UReferenceExpression.class},
                        new InvocationHandler() {
                            @Override
                            public Object invoke(
                                    final Object proxy, final Method method, final Object[] args) {
                                if ("resolve".equals(method.getName())) {
                                    return resolved;
                                }
                                return null;
                            }
                        });
    }

    @Test
    public void memberTargetFactoryMatchesEqualsAndHashCodeCoverAllKinds() {
        assertTrue(UastMemberTarget.NONE.isNone());
        assertFalse(UastMemberTarget.NONE.isFieldLike());
        assertTrue(UastMemberTarget.local(null, "k").isNone());
        assertTrue(UastMemberTarget.local("x", null).isNone());
        assertTrue(UastMemberTarget.field(null, "k", "pkg.A").isNone());
        assertTrue(UastMemberTarget.qualifiedField(null, "k", "pkg.A", null).isNone());

        final UastMemberTarget localA = UastMemberTarget.local("sink", "sink@1");
        final UastMemberTarget localA2 = UastMemberTarget.local("sink", "sink@1");
        final UastMemberTarget localB = UastMemberTarget.local("sink", "sink@2");
        final UastMemberTarget fieldA = UastMemberTarget.field("sink", "sink@10", "pkg.Holder");
        final UastMemberTarget fieldNoKey = UastMemberTarget.field("sink", null, "pkg.Holder");
        final UastMemberTarget fieldOtherOwner =
                UastMemberTarget.field("sink", "sink@20", "pkg.Other");
        final UastMemberTarget fieldOtherName =
                UastMemberTarget.field("other", "other@10", "pkg.Holder");

        assertFalse(localA.isFieldLike());
        assertTrue(fieldA.isFieldLike());
        assertTrue(localA.matches(localA2));
        assertFalse(localA.matches(localB));
        assertFalse(localA.matches(fieldA));
        assertFalse(localA.matches(null));
        assertFalse(localA.matches(UastMemberTarget.NONE));
        assertFalse(UastMemberTarget.NONE.matches(localA));

        assertFalse(fieldA.matches(localA));
        assertFalse(fieldA.matches(fieldOtherName));
        assertTrue(fieldA.matches(fieldNoKey));
        assertFalse(fieldA.matches(fieldOtherOwner));

        // Same owner, different kinds (field vs qualifiedField): matches when ownerFqn matches.
        final PsiElement sharedParent = proxyParam("parent", null);
        final PsiElement otherParent = proxyParam("otherParent", null);
        final PsiParameter param1 = proxyParam("h1", sharedParent);
        final PsiParameter param2 = proxyParam("h2", sharedParent);
        final PsiParameter paramOtherCallback = proxyParam("h3", otherParent);

        final UastMemberTarget qf1 =
                UastMemberTarget.qualifiedField("sink", "sink@10", "pkg.Holder", proxyRef(param1));
        final UastMemberTarget qf2 =
                UastMemberTarget.qualifiedField("sink", "sink@10", "pkg.Holder", proxyRef(param2));
        final UastMemberTarget qfOtherCb =
                UastMemberTarget.qualifiedField(
                        "sink", "sink@10", "pkg.Holder", proxyRef(paramOtherCallback));
        final UastMemberTarget qfNoOwner =
                UastMemberTarget.qualifiedField("sink", null, null, null);

        assertTrue(fieldA.matches(qf1));
        assertFalse(fieldOtherOwner.matches(qf1));
        assertFalse(qfNoOwner.matches(fieldA));
        assertFalse(qf1.matches(qf2));
        assertTrue(qf1.matches(qfOtherCb));
        assertTrue(qf1.matches(qfNoOwner));

        // equals & hashCode matrix
        assertEquals(localA, localA);
        assertEquals(localA, localA2);
        assertEquals(localA.hashCode(), localA2.hashCode());
        assertNotEquals(localA, "not-a-target");
        assertNotEquals(localA, localB);
        assertNotEquals(localA, fieldA);
        assertNotEquals(fieldA, fieldOtherName);
        assertNotEquals(fieldA, fieldOtherOwner);
        assertNotEquals(qf1, qf2);
    }

    @Test
    public void sinkOriginResolverCoversRememberWrappersMultiResourceTryAndUnresolvedReceivers() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.ADPF_STUBS,
                                LintTestStubs.COMPOSE_STUBS,
                                java(
                                        "package sample;\n"
                                                + "import mobi.parchment.adpf"
                                                + ".AdpfWorkloadHintSink;\n"
                                                + "public final class MultiResourceAndAccessors {\n"
                                                + "    private AdpfWorkloadHintSink mSink;\n"
                                                + "    public AdpfWorkloadHintSink getSink() {"
                                                + " return mSink; }\n"
                                                + "    public void setSink(final"
                                                + " AdpfWorkloadHintSink s) { mSink = s; }\n"
                                                + "    public void multiTry(final AutoCloseable a)"
                                                + " throws Exception {\n"
                                                + "        try (AutoCloseable first = a;\n"
                                                + "                AdpfWorkloadHintSink s ="
                                                + " AdpfWorkloadHintSink.create()) {\n"
                                                + "            s.hashCode();\n"
                                                + "        }\n"
                                                + "    }\n"
                                                + "    public void explicitThisAssign() {\n"
                                                + "        this.mSink ="
                                                + " (AdpfWorkloadHintSink.create());\n"
                                                + "    }\n"
                                                + "    public void explicitThisClose() {\n"
                                                + "        if (this.mSink != null) {"
                                                + " this.mSink.close(); }\n"
                                                + "    }\n"
                                                + "}\n"),
                                kotlin(
                                        "package sample\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "import androidx.compose.runtime"
                                                + ".DisposableEffect\n"
                                                + "import androidx.compose.runtime.remember\n"
                                                + "import androidx.compose.runtime"
                                                + ".rememberSaveable\n"
                                                + "import mobi.parchment.adpf"
                                                + ".AdpfWorkloadHintSink\n"
                                                + "class MultiStatementLazy {\n"
                                                + "    private val sink by lazy {\n"
                                                + "        val marker = 1\n"
                                                + "        marker.hashCode()\n"
                                                + "        AdpfWorkloadHintSink.create()\n"
                                                + "    }\n"
                                                + "    fun onDestroy() { sink.close() }\n"
                                                + "}\n"
                                                + "class JavaAccessorCaller {\n"
                                                + "    fun bind(host: MultiResourceAndAccessors)"
                                                + " {\n"
                                                + "        host.sink ="
                                                + " AdpfWorkloadHintSink.create()\n"
                                                + "    }\n"
                                                + "    fun unbind(host:"
                                                + " MultiResourceAndAccessors) {\n"
                                                + "        host.sink?.close()\n"
                                                + "    }\n"
                                                + "}\n"
                                                + "@Composable\n"
                                                + "fun RememberMultiStmtAndSaveable() {\n"
                                                + "    val s1 = remember {\n"
                                                + "        val x = 1\n"
                                                + "        x.hashCode()\n"
                                                + "        return@remember"
                                                + " AdpfWorkloadHintSink.create()\n"
                                                + "    }\n"
                                                + "    val s2 = rememberSaveable {\n"
                                                + "        AdpfWorkloadHintSink.create()\n"
                                                + "    }\n"
                                                + "    DisposableEffect(s1, s2) {\n"
                                                + "        onDispose { s1.close(); s2.close() }\n"
                                                + "    }\n"
                                                + "}\n"
                                                + "fun parenthesizedUse() {\n"
                                                + "    (AdpfWorkloadHintSink.create()).use {"
                                                + " it.hashCode() }\n"
                                                + "}\n"))
                        .issues(ParchmentUnclosedAdpfSinkDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectClean());

        // Unresolved AdpfWorkloadHintSink.create() + unresolved this.sink / holder.sink paths.
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                kotlin(
                                        "package sample\n"
                                                + "class UnresolvedHolder\n"
                                                + "class UnresolvedOwner {\n"
                                                + "    fun bind(\n"
                                                + "        holder: UnresolvedHolder,\n"
                                                + "        ghost: UnknownHolder,\n"
                                                + "        num: Int,\n"
                                                + "    ) {\n"
                                                + "        this.missingField ="
                                                + " AdpfWorkloadHintSink.create()\n"
                                                + "        holder.missingField ="
                                                + " AdpfWorkloadHintSink.create()\n"
                                                + "        ghost.missingField ="
                                                + " AdpfWorkloadHintSink.create()\n"
                                                + "        num.missingField ="
                                                + " AdpfWorkloadHintSink.create()\n"
                                                + "        unknownLocal ="
                                                + " AdpfWorkloadHintSink.create()\n"
                                                + "        OtherFactory.create()\n"
                                                + "        create()\n"
                                                + "    }\n"
                                                + "    fun teardown(\n"
                                                + "        holder: UnresolvedHolder,\n"
                                                + "        ghost: UnknownHolder,\n"
                                                + "        num: Int,\n"
                                                + "    ) {\n"
                                                + "        this.missingField.close()\n"
                                                + "        holder.missingField.close()\n"
                                                + "        ghost.missingField.close()\n"
                                                + "        num.missingField.close()\n"
                                                + "    }\n"
                                                + "}\n"))
                        .issues(ParchmentUnclosedAdpfSinkDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectWarningCount(1));
    }

    @Test
    public void sinkOriginResolverTracksKotlinCustomAccessorsTransparentScopesAndBlockWrappers() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.ADPF_STUBS,
                                LintTestStubs.COMPOSE_STUBS,
                                LintTestStubs.UI_STUBS,
                                LintTestStubs.LAYOUT_STUBS,
                                kotlin(
                                        "package sample\n"
                                                + "import androidx.compose.foundation.layout"
                                                + ".Column\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "import androidx.compose.runtime"
                                                + ".DisposableEffect\n"
                                                + "import androidx.compose.runtime.remember\n"
                                                + "import mobi.parchment.adpf"
                                                + ".AdpfWorkloadHintSink\n"
                                                + "var topLevelSink: AdpfWorkloadHintSink? = null\n"
                                                + "    get() = field\n"
                                                + "    set(v) { field = v }\n"
                                                + "class CustomAccessorOwner {\n"
                                                + "    private var backing: AdpfWorkloadHintSink?"
                                                + " = null\n"
                                                + "    private var sink: AdpfWorkloadHintSink?\n"
                                                + "        get() = backing\n"
                                                + "        set(value) { backing = value }\n"
                                                + "    fun attach() { sink ="
                                                + " AdpfWorkloadHintSink.create() }\n"
                                                + "    fun onDestroy() { sink?.close() }\n"
                                                + "}\n"
                                                + "interface SinkHolderInterface {\n"
                                                + "    var sink: AdpfWorkloadHintSink?\n"
                                                + "}\n"
                                                + "fun interfaceHolder(h: SinkHolderInterface,"
                                                + " arr: Array<AdpfWorkloadHintSink?>) {\n"
                                                + "    h.sink = AdpfWorkloadHintSink.create()\n"
                                                + "    h.sink?.close()\n"
                                                + "    if (h.sink =="
                                                + " AdpfWorkloadHintSink.create()) {}\n"
                                                + "    arr[0] = AdpfWorkloadHintSink.create()\n"
                                                + "    run {\n"
                                                + "        AdpfWorkloadHintSink.create()\n"
                                                + "        Unit\n"
                                                + "    }\n"
                                                + "}\n"
                                                + "class DetachView {\n"
                                                + "    fun doOnDetach(block: () -> Unit) {}\n"
                                                + "    fun setOnClickListener(block: () -> Unit)"
                                                + " {}\n"
                                                + "}\n"
                                                + "fun transparentScopesAndAccessors(v:"
                                                + " DetachView) {\n"
                                                + "    val anon = object {\n"
                                                + "        var held: AdpfWorkloadHintSink? ="
                                                + " null\n"
                                                + "            get() = field\n"
                                                + "            set(x) { field = x }\n"
                                                + "        fun release() { held?.close() }\n"
                                                + "    }\n"
                                                + "    anon.held = AdpfWorkloadHintSink.create()\n"
                                                + "    anon.held?.close()\n"
                                                + "    topLevelSink ="
                                                + " AdpfWorkloadHintSink.create()\n"
                                                + "    topLevelSink?.close()\n"
                                                + "    val r1 = v.run {\n"
                                                + "        val s ="
                                                + " AdpfWorkloadHintSink.create()\n"
                                                + "        s.close()\n"
                                                + "    }\n"
                                                + "    val r2 = v.let {\n"
                                                + "        val s ="
                                                + " AdpfWorkloadHintSink.create()\n"
                                                + "        s.close()\n"
                                                + "    }\n"
                                                + "    with(v) {\n"
                                                + "        val s ="
                                                + " AdpfWorkloadHintSink.create()\n"
                                                + "        s.close()\n"
                                                + "    }\n"
                                                + "    v.doOnDetach {\n"
                                                + "        val s ="
                                                + " AdpfWorkloadHintSink.create()\n"
                                                + "        s.close()\n"
                                                + "    }\n"
                                                + "    v.setOnClickListener {\n"
                                                + "        val s ="
                                                + " AdpfWorkloadHintSink.create()\n"
                                                + "        s.close()\n"
                                                + "    }\n"
                                                + "    val nested = AdpfWorkloadHintSink.create()\n"
                                                + "    nested.apply {\n"
                                                + "        val inner = this.also { it.hashCode()"
                                                + " }\n"
                                                + "        inner.close()\n"
                                                + "    }\n"
                                                + "    AdpfWorkloadHintSink.create()?.use {"
                                                + " it.hashCode() }\n"
                                                + "}\n"
                                                + "@Composable\n"
                                                + "fun ComposableTransparentCreation() {\n"
                                                + "    Column {\n"
                                                + "        val s = remember {"
                                                + " AdpfWorkloadHintSink.create() }\n"
                                                + "        DisposableEffect(s) { onDispose {"
                                                + " s.close() } }\n"
                                                + "    }\n"
                                                + "    DisposableEffect(Unit) {\n"
                                                + "        val s ="
                                                + " AdpfWorkloadHintSink.create()\n"
                                                + "        onDispose { s.close() }\n"
                                                + "    }\n"
                                                + "}\n"
                                                + "@Composable\n"
                                                + "fun UnclosedBlockInRemember() {\n"
                                                + "    val ignored = remember {\n"
                                                + "        AdpfWorkloadHintSink.create()\n"
                                                + "        Unit\n"
                                                + "    }\n"
                                                + "}\n"))
                        .issues(ParchmentUnclosedAdpfSinkDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectWarningCount(4));
    }

    private static UElement proxyUElement(final UElement parent) {
        return (UElement)
                Proxy.newProxyInstance(
                        UElement.class.getClassLoader(),
                        new Class<?>[] {UElement.class},
                        new InvocationHandler() {
                            @Override
                            public Object invoke(
                                    final Object proxy, final Method method, final Object[] args) {
                                final String m = method.getName();
                                if ("getUastParent".equals(m)) {
                                    return parent;
                                }
                                if ("equals".equals(m)) {
                                    return proxy == args[0];
                                }
                                return null;
                            }
                        });
    }

    private static <T> T proxy(final Class<T> iface, final InvocationHandler handler) {
        return iface.cast(
                Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[] {iface}, handler));
    }

    private static ULambdaExpression proxyLambdaWithParams(final List<UParameter> params) {
        return proxy(
                ULambdaExpression.class,
                (p, m, a) -> "getValueParameters".equals(m.getName()) ? params : null);
    }

    @Test
    public void sinkExpressionSupportHandlesNullsParentWalkAndLambdaParamShapes() {
        final SinkAnalysisState open = new SinkAnalysisState(SinkAnalysisState.FLOW_OPEN);
        assertFalse(SinkExpressionSupport.isTrackedExpression(null, open));
        assertEquals(
                SinkAnalysisState.GUARD_NONE, SinkExpressionSupport.classifyNullGuard(null, open));

        final UElement root = proxyUElement(null);
        final UElement child = proxyUElement(root);
        final UElement unrelated = proxyUElement(null);

        assertFalse(SinkExpressionSupport.sameUastElement(root, null));
        assertFalse(SinkExpressionSupport.sameUastElement(null, root));
        assertFalse(SinkExpressionSupport.containsElement(null, child));
        assertFalse(SinkExpressionSupport.containsElement(root, null));
        assertTrue(SinkExpressionSupport.containsElement(root, child));
        assertFalse(SinkExpressionSupport.containsElement(root, unrelated));

        final UParameter unnamedParam = proxy(UParameter.class, (p, m, a) -> null);
        assertEquals(
                "",
                SinkExpressionSupport.singleLambdaParamName(
                        proxyLambdaWithParams(Collections.singletonList(unnamedParam))));
        assertEquals(
                "",
                SinkExpressionSupport.singleLambdaParamName(
                        proxyLambdaWithParams(Arrays.asList(unnamedParam, unnamedParam))));
        assertTrue(
                SinkExpressionSupport.explicitSingleLambdaParamTarget(
                                proxyLambdaWithParams(Collections.<UParameter>emptyList()))
                        .isNone());

        // SinkOriginResolver null / non-standard UVariable / UReturnExpression edge cases.
        assertTrue(SinkOriginResolver.resolveVariableTarget(null).isNone());
        assertTrue(SinkOriginResolver.resolveExpressionTarget(null).isNone());
        final UVariable plainVar =
                proxy(
                        UVariable.class,
                        (p, m, a) -> "getName".equals(m.getName()) ? "$delegate" : null);
        final UVariable unnamedVar = proxy(UVariable.class, (p, m, a) -> null);
        assertTrue(SinkOriginResolver.resolveVariableTarget(plainVar).isNone());
        assertTrue(SinkOriginResolver.resolveVariableTarget(unnamedVar).isNone());
        final UReturnExpression nullJumpReturn = proxy(UReturnExpression.class, (p, m, a) -> null);
        assertTrue(SinkOriginResolver.isMethodReturn(nullJumpReturn));
    }
}
