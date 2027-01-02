// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import com.intellij.psi.PsiCompiledElement;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiParameterList;
import com.intellij.psi.PsiTypes;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import mobi.parchment.lint.UastCallAndSetterResolver.PropertySetterMatch;
import org.jetbrains.uast.UBinaryExpression;
import org.jetbrains.uast.UCallExpression;
import org.jetbrains.uast.UExpression;
import org.jetbrains.uast.ULiteralExpression;
import org.jetbrains.uast.UNamedExpression;
import org.jetbrains.uast.UReferenceExpression;
import org.jetbrains.uast.UastBinaryOperator;
import org.jetbrains.uast.UastCallKind;
import org.junit.Test;

/**
 * Pure-JVM unit tests for {@link UastCallAndSetterResolver} property-assignment matching, setter
 * call arity guards, and {@code findParameterForArgument} fallback resolution.
 */
public final class UastPropertySetterResolverTest {

    private static PsiParameter proxyParam(final String name) {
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
                                if ("getType".equals(m)) {
                                    return PsiTypes.intType();
                                }
                                if ("isVarArgs".equals(m)) {
                                    return Boolean.FALSE;
                                }
                                return null;
                            }
                        });
    }

    private static PsiMethod proxyMethod(final String name, final PsiParameter... params) {
        final PsiParameterList list =
                (PsiParameterList)
                        Proxy.newProxyInstance(
                                PsiParameterList.class.getClassLoader(),
                                new Class<?>[] {PsiParameterList.class},
                                new InvocationHandler() {
                                    @Override
                                    public Object invoke(
                                            final Object proxy,
                                            final Method method,
                                            final Object[] args) {
                                        if ("getParameters".equals(method.getName())) {
                                            return params;
                                        }
                                        if ("getParametersCount".equals(method.getName())) {
                                            return params.length;
                                        }
                                        return null;
                                    }
                                });
        return (PsiMethod)
                Proxy.newProxyInstance(
                        PsiMethod.class.getClassLoader(),
                        new Class<?>[] {PsiMethod.class},
                        new InvocationHandler() {
                            @Override
                            public Object invoke(
                                    final Object proxy, final Method method, final Object[] args) {
                                final String m = method.getName();
                                if ("getName".equals(m)) {
                                    return name;
                                }
                                if ("getParameterList".equals(m)) {
                                    return list;
                                }
                                if ("isVarArgs".equals(m)) {
                                    return Boolean.FALSE;
                                }
                                return null;
                            }
                        });
    }

    private static PsiField proxyField(final String name) {
        return (PsiField)
                Proxy.newProxyInstance(
                        PsiField.class.getClassLoader(),
                        new Class<?>[] {PsiField.class},
                        new InvocationHandler() {
                            @Override
                            public Object invoke(
                                    final Object proxy, final Method method, final Object[] args) {
                                return "getName".equals(method.getName()) ? name : null;
                            }
                        });
    }

    private static UExpression proxyExpr() {
        return (UExpression)
                Proxy.newProxyInstance(
                        UExpression.class.getClassLoader(),
                        new Class<?>[] {UExpression.class},
                        new InvocationHandler() {
                            @Override
                            public Object invoke(
                                    final Object proxy, final Method method, final Object[] args) {
                                if ("equals".equals(method.getName())) {
                                    return proxy == args[0];
                                }
                                return null;
                            }
                        });
    }

    private static UNamedExpression proxyNamed(final String name, final UExpression inner) {
        return (UNamedExpression)
                Proxy.newProxyInstance(
                        UNamedExpression.class.getClassLoader(),
                        new Class<?>[] {UNamedExpression.class},
                        new InvocationHandler() {
                            @Override
                            public Object invoke(
                                    final Object proxy, final Method method, final Object[] args) {
                                final String m = method.getName();
                                if ("getName".equals(m)) {
                                    return name;
                                }
                                if ("getExpression".equals(m)) {
                                    return inner;
                                }
                                if ("equals".equals(m)) {
                                    return proxy == args[0];
                                }
                                return null;
                            }
                        });
    }

    private static UReferenceExpression proxyRef(
            final String resolvedName, final PsiElement resolved, final String source) {
        return (UReferenceExpression)
                Proxy.newProxyInstance(
                        UReferenceExpression.class.getClassLoader(),
                        new Class<?>[] {UReferenceExpression.class},
                        new InvocationHandler() {
                            @Override
                            public Object invoke(
                                    final Object proxy, final Method method, final Object[] args) {
                                final String m = method.getName();
                                if ("getResolvedName".equals(m)) {
                                    return resolvedName;
                                }
                                if ("resolve".equals(m)) {
                                    return resolved;
                                }
                                if ("asSourceString".equals(m)) {
                                    return source;
                                }
                                return null;
                            }
                        });
    }

    private static UBinaryExpression proxyAssign(
            final UastBinaryOperator op,
            final UExpression lhs,
            final UExpression rhs,
            final PsiElement sourcePsi) {
        return (UBinaryExpression)
                Proxy.newProxyInstance(
                        UBinaryExpression.class.getClassLoader(),
                        new Class<?>[] {UBinaryExpression.class},
                        new InvocationHandler() {
                            @Override
                            public Object invoke(
                                    final Object proxy, final Method method, final Object[] args) {
                                final String m = method.getName();
                                if ("getOperator".equals(m)) {
                                    return op;
                                }
                                if ("getLeftOperand".equals(m)) {
                                    return lhs;
                                }
                                if ("getRightOperand".equals(m)) {
                                    return rhs;
                                }
                                if ("getSourcePsi".equals(m)) {
                                    return sourcePsi;
                                }
                                return null;
                            }
                        });
    }

    private static UCallExpression proxyCall(
            final String name,
            final PsiMethod resolved,
            final List<UExpression> args,
            final UExpression[] mappedByParam) {
        return (UCallExpression)
                Proxy.newProxyInstance(
                        UCallExpression.class.getClassLoader(),
                        new Class<?>[] {UCallExpression.class},
                        new InvocationHandler() {
                            @Override
                            public Object invoke(
                                    final Object proxy, final Method method, final Object[] args0) {
                                final String m = method.getName();
                                if ("getMethodName".equals(m)) {
                                    return name;
                                }
                                if ("getKind".equals(m)) {
                                    return UastCallKind.METHOD_CALL;
                                }
                                if ("resolve".equals(m)) {
                                    return resolved;
                                }
                                if ("getValueArguments".equals(m)) {
                                    return args;
                                }
                                if ("getArgumentForParameter".equals(m) && mappedByParam != null) {
                                    final int idx = ((Integer) args0[0]).intValue();
                                    return idx >= 0 && idx < mappedByParam.length
                                            ? mappedByParam[idx]
                                            : null;
                                }
                                return null;
                            }
                        });
    }

    @Test
    public void matchPropertyAssignmentAndSetterCallCoverMethodFieldSourceAndArityFallbacks() {
        final UExpression rhs = proxyExpr();
        final PsiElement compiledPsi =
                (PsiElement)
                        Proxy.newProxyInstance(
                                PsiElement.class.getClassLoader(),
                                new Class<?>[] {PsiElement.class, PsiCompiledElement.class},
                                new InvocationHandler() {
                                    @Override
                                    public Object invoke(
                                            final Object proxy,
                                            final Method method,
                                            final Object[] args) {
                                        return null;
                                    }
                                });

        // Non-ASSIGN binary op rejected.
        assertNull(
                UastCallAndSetterResolver.matchPropertyAssignment(
                        proxyAssign(
                                UastBinaryOperator.EQUALS,
                                proxyRef("prop", null, "prop"),
                                rhs,
                                null),
                        "prop",
                        "setProp"));

        // Non-reference LHS rejected.
        final ULiteralExpression literalLhs =
                (ULiteralExpression)
                        Proxy.newProxyInstance(
                                ULiteralExpression.class.getClassLoader(),
                                new Class<?>[] {ULiteralExpression.class},
                                new InvocationHandler() {
                                    @Override
                                    public Object invoke(
                                            final Object proxy,
                                            final Method method,
                                            final Object[] args) {
                                        return null;
                                    }
                                });
        assertNull(
                UastCallAndSetterResolver.matchPropertyAssignment(
                        proxyAssign(UastBinaryOperator.ASSIGN, literalLhs, rhs, null),
                        "prop",
                        "setProp"));

        // Match via resolved PsiMethod setter & property name (with resolvedName == null).
        final PropertySetterMatch bySetterMethod =
                UastCallAndSetterResolver.matchPropertyAssignment(
                        proxyAssign(
                                UastBinaryOperator.ASSIGN,
                                proxyRef(null, proxyMethod("setProp"), "x"),
                                rhs,
                                compiledPsi),
                        "prop",
                        "setProp");
        assertNotNull(bySetterMethod);
        assertSame(compiledPsi, bySetterMethod.dedupeAnchor);

        assertNotNull(
                UastCallAndSetterResolver.matchPropertyAssignment(
                        proxyAssign(
                                UastBinaryOperator.ASSIGN,
                                proxyRef(null, proxyMethod("prop"), "x"),
                                rhs,
                                null),
                        "prop",
                        "setProp"));
        assertNull(
                UastCallAndSetterResolver.matchPropertyAssignment(
                        proxyAssign(
                                UastBinaryOperator.ASSIGN,
                                proxyRef(null, proxyMethod("other"), "x"),
                                rhs,
                                null),
                        "prop",
                        "setProp"));

        // Match via resolved PsiField (matching vs non-matching).
        assertNotNull(
                UastCallAndSetterResolver.matchPropertyAssignment(
                        proxyAssign(
                                UastBinaryOperator.ASSIGN,
                                proxyRef(null, proxyField("prop"), "x"),
                                rhs,
                                null),
                        "prop",
                        "setProp"));
        assertNull(
                UastCallAndSetterResolver.matchPropertyAssignment(
                        proxyAssign(
                                UastBinaryOperator.ASSIGN,
                                proxyRef(null, proxyField("other"), "x"),
                                rhs,
                                null),
                        "prop",
                        "setProp"));

        // Unresolved fallback via source string.
        assertNotNull(
                UastCallAndSetterResolver.matchPropertyAssignment(
                        proxyAssign(
                                UastBinaryOperator.ASSIGN, proxyRef(null, null, "prop"), rhs, null),
                        "prop",
                        "setProp"));
        assertNull(
                UastCallAndSetterResolver.matchPropertyAssignment(
                        proxyAssign(
                                UastBinaryOperator.ASSIGN,
                                proxyRef(null, null, "other"),
                                rhs,
                                null),
                        "prop",
                        "setProp"));

        // matchSetterCall rejects wrong arity (0 or 2 args).
        assertNull(
                UastCallAndSetterResolver.matchSetterCall(
                        proxyCall("setProp", null, Collections.<UExpression>emptyList(), null),
                        "setProp"));
        assertNull(
                UastCallAndSetterResolver.matchSetterCall(
                        proxyCall("setProp", null, Arrays.asList(rhs, rhs), null), "setProp"));
    }

    @Test
    public void findParameterForArgumentFallbackCoversNamedWrappedAndUnresolvedPaths() {
        final PsiParameter first = proxyParam("first");
        final PsiParameter second = proxyParam("second");
        final PsiMethod method = proxyMethod("target", first, second);

        final UExpression innerA = proxyExpr();
        final UExpression innerB = proxyExpr();
        final UNamedExpression namedSecond = proxyNamed("second", innerB);
        final UNamedExpression namedUnknown = proxyNamed("missing", innerA);
        final UNamedExpression namedNull = proxyNamed(null, innerA);
        final UNamedExpression mappedWrappedA = proxyNamed("first", innerA);

        // Empty getValueArguments forces UastUtils.getParameterForArgument to return null so the
        // fallback loops in findParameterForArgument execute directly.
        final UCallExpression call =
                proxyCall(
                        "target",
                        method,
                        Collections.<UExpression>emptyList(),
                        new UExpression[] {mappedWrappedA, innerB});

        assertSame(second, UastCallAndSetterResolver.findParameterForArgument(call, namedSecond));
        assertSame(first, UastCallAndSetterResolver.findParameterForArgument(call, namedUnknown));
        assertSame(first, UastCallAndSetterResolver.findParameterForArgument(call, namedNull));
        assertSame(first, UastCallAndSetterResolver.findParameterForArgument(call, innerA));
        assertSame(
                second,
                UastCallAndSetterResolver.findParameterForArgument(
                        call, proxyNamed("alias", innerB)));
        assertNull(UastCallAndSetterResolver.findParameterForArgument(call, proxyExpr()));

        // Unresolved call returns null immediately.
        final UCallExpression unresolved =
                proxyCall("target", null, Collections.<UExpression>emptyList(), null);
        assertNull(UastCallAndSetterResolver.findParameterForArgument(unresolved, innerA));
        assertEquals("target", UastCallAndSetterResolver.callName(unresolved));
    }
}
