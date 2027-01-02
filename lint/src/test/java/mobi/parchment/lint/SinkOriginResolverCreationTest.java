// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import static com.android.tools.lint.checks.infrastructure.TestFiles.kotlin;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.List;
import mobi.parchment.lint.SinkOriginResolver.SinkCreation;
import org.jetbrains.uast.UAnnotated;
import org.jetbrains.uast.UBinaryExpression;
import org.jetbrains.uast.UBlockExpression;
import org.jetbrains.uast.UCallExpression;
import org.jetbrains.uast.UDeclaration;
import org.jetbrains.uast.UDeclarationsExpression;
import org.jetbrains.uast.UElement;
import org.jetbrains.uast.UExpression;
import org.jetbrains.uast.ULambdaExpression;
import org.jetbrains.uast.ULocalVariable;
import org.jetbrains.uast.UParenthesizedExpression;
import org.jetbrains.uast.UReferenceExpression;
import org.jetbrains.uast.UReturnExpression;
import org.jetbrains.uast.UTryExpression;
import org.jetbrains.uast.UastBinaryOperator;
import org.junit.Test;

/**
 * Behavioral and unit tests for {@link SinkOriginResolver#resolveCreation} covering direct {@code
 * use()}/{@code try}-with-resources AST shapes, {@code remember}/{@code also} wrapper unwrapping,
 * parenthesized assignment right-hand sides, and local-class Kotlin properties.
 */
public final class SinkOriginResolverCreationTest {

    private static final class Holder<T> {
        T value;
    }

    private static UCallExpression proxyCall(
            final String name, final Holder<UElement> parent, final UExpression receiver) {
        return (UCallExpression)
                Proxy.newProxyInstance(
                        UCallExpression.class.getClassLoader(),
                        new Class<?>[] {UCallExpression.class},
                        new InvocationHandler() {
                            @Override
                            public Object invoke(
                                    final Object proxy, final Method method, final Object[] args) {
                                final String m = method.getName();
                                if ("getMethodName".equals(m)) {
                                    return name;
                                }
                                if ("getUastParent".equals(m)) {
                                    return parent != null ? parent.value : null;
                                }
                                if ("getReceiver".equals(m)) {
                                    return receiver;
                                }
                                if ("equals".equals(m)) {
                                    return proxy == args[0];
                                }
                                return null;
                            }
                        });
    }

    private static ULocalVariable proxyLocalVar(final String name, final Holder<UElement> parent) {
        return (ULocalVariable)
                Proxy.newProxyInstance(
                        ULocalVariable.class.getClassLoader(),
                        new Class<?>[] {ULocalVariable.class},
                        new InvocationHandler() {
                            @Override
                            public Object invoke(
                                    final Object proxy, final Method method, final Object[] args) {
                                final String m = method.getName();
                                if ("getName".equals(m)) {
                                    return name;
                                }
                                if ("getUastParent".equals(m)) {
                                    return parent != null ? parent.value : null;
                                }
                                if ("equals".equals(m)) {
                                    return proxy == args[0];
                                }
                                return null;
                            }
                        });
    }

    private static UTryExpression proxyTry(final List<UAnnotated> resources) {
        return (UTryExpression)
                Proxy.newProxyInstance(
                        UTryExpression.class.getClassLoader(),
                        new Class<?>[] {UTryExpression.class},
                        new InvocationHandler() {
                            @Override
                            public Object invoke(
                                    final Object proxy, final Method method, final Object[] args) {
                                final String m = method.getName();
                                if ("getResources".equals(m)) {
                                    return resources;
                                }
                                if ("equals".equals(m)) {
                                    return proxy == args[0];
                                }
                                return null;
                            }
                        });
    }

    private static ULambdaExpression proxyLambda(final Holder<UElement> parent) {
        return (ULambdaExpression)
                Proxy.newProxyInstance(
                        ULambdaExpression.class.getClassLoader(),
                        new Class<?>[] {ULambdaExpression.class},
                        new InvocationHandler() {
                            @Override
                            public Object invoke(
                                    final Object proxy, final Method method, final Object[] args) {
                                final String m = method.getName();
                                if ("getUastParent".equals(m)) {
                                    return parent != null ? parent.value : null;
                                }
                                if ("equals".equals(m)) {
                                    return proxy == args[0];
                                }
                                return null;
                            }
                        });
    }

    @Test
    public void resolveCreationRecognizesDirectUseTryResourcesAndDeclarationsResources() {
        // 1. Direct UCallExpression receiver for `.use { ... }`.
        final Holder<UElement> useParent = new Holder<UElement>();
        final UCallExpression createForUse = proxyCall("create", useParent, null);
        useParent.value = proxyCall("use", null, createForUse);
        assertTrue(SinkOriginResolver.resolveCreation(createForUse).closedByResourceSyntax);

        // 2. Direct resource inside UTryExpression.
        final Holder<UElement> tryParent = new Holder<UElement>();
        final UCallExpression createForTry = proxyCall("create", tryParent, null);
        tryParent.value = proxyTry(Collections.<UAnnotated>singletonList(createForTry));
        assertTrue(SinkOriginResolver.resolveCreation(createForTry).closedByResourceSyntax);

        // 3. Variable wrapped in UDeclarationsExpression inside UTryExpression (matching vs not).
        final Holder<UElement> varParent = new Holder<UElement>();
        final Holder<UElement> declParent = new Holder<UElement>();
        final ULocalVariable resVar = proxyLocalVar("sink", varParent);
        final UDeclarationsExpression declExpr =
                (UDeclarationsExpression)
                        Proxy.newProxyInstance(
                                UDeclarationsExpression.class.getClassLoader(),
                                new Class<?>[] {UDeclarationsExpression.class},
                                new InvocationHandler() {
                                    @Override
                                    public Object invoke(
                                            final Object proxy,
                                            final Method method,
                                            final Object[] args) {
                                        final String m = method.getName();
                                        if ("getDeclarations".equals(m)) {
                                            return Collections.<UDeclaration>singletonList(resVar);
                                        }
                                        if ("getUastParent".equals(m)) {
                                            return declParent.value;
                                        }
                                        if ("equals".equals(m)) {
                                            return proxy == args[0];
                                        }
                                        return null;
                                    }
                                });
        varParent.value = declExpr;
        declParent.value = proxyTry(Collections.<UAnnotated>singletonList(declExpr));
        final Holder<UElement> createParent = new Holder<UElement>();
        createParent.value = resVar;
        final UCallExpression createInDeclTry = proxyCall("create", createParent, null);
        assertTrue(SinkOriginResolver.resolveCreation(createInDeclTry).closedByResourceSyntax);

        // Non-matching try resource list -> closedByResourceSyntax is false.
        declParent.value = proxyTry(Collections.<UAnnotated>emptyList());
        assertFalse(SinkOriginResolver.resolveCreation(createInDeclTry).closedByResourceSyntax);
    }

    @Test
    public void resolveCreationUnwrapsDirectAlsoRememberLambdaReturnBlockAndParenAssign() {
        // 1. Direct UCallExpression receiver for `.also { ... }` + direct ULambdaExpression inside
        // `remember(...)` assigned to a ULocalVariable.
        final Holder<UElement> createParent = new Holder<UElement>();
        final Holder<UElement> alsoParent = new Holder<UElement>();
        final Holder<UElement> lambdaParent = new Holder<UElement>();
        final Holder<UElement> rememberParent = new Holder<UElement>();

        final UCallExpression create = proxyCall("create", createParent, null);
        final UCallExpression alsoCall = proxyCall("also", alsoParent, create);
        final ULambdaExpression rememberLambda = proxyLambda(lambdaParent);
        final UCallExpression rememberCall = proxyCall("remember", rememberParent, null);
        final ULocalVariable boundVar = proxyLocalVar("sink", null);

        createParent.value = alsoCall;
        alsoParent.value = rememberLambda;
        lambdaParent.value = rememberCall;
        rememberParent.value = boundVar;

        final SinkCreation lambdaCreation = SinkOriginResolver.resolveCreation(create);
        assertNotNull(lambdaCreation.bindingSite);
        assertFalse(lambdaCreation.target.isNone());

        // 2. UReturnExpression (with null jumpTarget) inside UBlockExpression inside
        // rememberLambda.
        final Holder<UElement> blockParent = new Holder<UElement>();
        blockParent.value = rememberLambda;
        final UBlockExpression block =
                (UBlockExpression)
                        Proxy.newProxyInstance(
                                UBlockExpression.class.getClassLoader(),
                                new Class<?>[] {UBlockExpression.class},
                                new InvocationHandler() {
                                    @Override
                                    public Object invoke(
                                            final Object proxy,
                                            final Method method,
                                            final Object[] args) {
                                        if ("getUastParent".equals(method.getName())) {
                                            return blockParent.value;
                                        }
                                        return null;
                                    }
                                });
        final UReturnExpression retWithNullJump =
                (UReturnExpression)
                        Proxy.newProxyInstance(
                                UReturnExpression.class.getClassLoader(),
                                new Class<?>[] {UReturnExpression.class},
                                new InvocationHandler() {
                                    @Override
                                    public Object invoke(
                                            final Object proxy,
                                            final Method method,
                                            final Object[] args) {
                                        if ("getUastParent".equals(method.getName())) {
                                            return block;
                                        }
                                        return null;
                                    }
                                });
        alsoParent.value = retWithNullJump;
        final SinkCreation retCreation = SinkOriginResolver.resolveCreation(create);
        assertNotNull(retCreation.bindingSite);

        // 3. Assignment where rightOperand wraps create in a UParenthesizedExpression
        // (isSameOrChild
        // loop) vs unrelated rightOperand (returns null bindingSite).
        final Holder<UElement> assignCreateParent = new Holder<UElement>();
        final UCallExpression assignCreate = proxyCall("create", assignCreateParent, null);
        final Holder<UElement> parenParent = new Holder<UElement>();
        final UParenthesizedExpression paren =
                (UParenthesizedExpression)
                        Proxy.newProxyInstance(
                                UParenthesizedExpression.class.getClassLoader(),
                                new Class<?>[] {UParenthesizedExpression.class},
                                new InvocationHandler() {
                                    @Override
                                    public Object invoke(
                                            final Object proxy,
                                            final Method method,
                                            final Object[] args) {
                                        final String m = method.getName();
                                        if ("getExpression".equals(m)) {
                                            return assignCreate;
                                        }
                                        if ("getUastParent".equals(m)) {
                                            return parenParent.value;
                                        }
                                        if ("equals".equals(m)) {
                                            return proxy == args[0];
                                        }
                                        return null;
                                    }
                                });
        final UReferenceExpression lhsRef =
                (UReferenceExpression)
                        Proxy.newProxyInstance(
                                UReferenceExpression.class.getClassLoader(),
                                new Class<?>[] {UReferenceExpression.class},
                                new InvocationHandler() {
                                    @Override
                                    public Object invoke(
                                            final Object proxy,
                                            final Method method,
                                            final Object[] args) {
                                        final String m = method.getName();
                                        if ("getResolvedName".equals(m)
                                                || "asSourceString".equals(m)) {
                                            return "targetSink";
                                        }
                                        return null;
                                    }
                                });
        final UBinaryExpression assign =
                (UBinaryExpression)
                        Proxy.newProxyInstance(
                                UBinaryExpression.class.getClassLoader(),
                                new Class<?>[] {UBinaryExpression.class},
                                new InvocationHandler() {
                                    @Override
                                    public Object invoke(
                                            final Object proxy,
                                            final Method method,
                                            final Object[] args) {
                                        final String m = method.getName();
                                        if ("getOperator".equals(m)) {
                                            return UastBinaryOperator.ASSIGN;
                                        }
                                        if ("getLeftOperand".equals(m)) {
                                            return lhsRef;
                                        }
                                        if ("getRightOperand".equals(m)) {
                                            return paren;
                                        }
                                        return null;
                                    }
                                });
        assignCreateParent.value = assign;
        assertNull(SinkOriginResolver.resolveCreation(assignCreate).bindingSite);

        assignCreateParent.value = paren;
        parenParent.value = assign;
        assertNotNull(SinkOriginResolver.resolveCreation(assignCreate).bindingSite);
    }

    @Test
    public void localClassPropertyInKotlinClosesProperly() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.ADPF_STUBS,
                                kotlin(
                                        "package sample\n"
                                                + "import mobi.parchment.adpf"
                                                + ".AdpfWorkloadHintSink\n"
                                                + "fun withLocalClassHolder() {\n"
                                                + "    class LocalHolder {\n"
                                                + "        var sink: AdpfWorkloadHintSink? = null\n"
                                                + "        fun attach() { sink ="
                                                + " AdpfWorkloadHintSink.create() }\n"
                                                + "        fun detach() { sink?.close() }\n"
                                                + "    }\n"
                                                + "    val h = LocalHolder()\n"
                                                + "    h.attach()\n"
                                                + "    h.detach()\n"
                                                + "}\n"))
                        .issues(ParchmentUnclosedAdpfSinkDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectClean());
    }
}
