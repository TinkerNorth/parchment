// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.intellij.pom.java.LanguageLevel;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiCompiledElement;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiParameterList;
import com.intellij.psi.PsiType;
import com.intellij.psi.PsiTypes;
import com.intellij.psi.search.GlobalSearchScope;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import org.jetbrains.uast.UCallExpression;
import org.jetbrains.uast.UExpression;
import org.jetbrains.uast.ULambdaExpression;
import org.jetbrains.uast.UNamedExpression;
import org.jetbrains.uast.UParameter;
import org.jetbrains.uast.UReferenceExpression;
import org.jetbrains.uast.UastCallKind;
import org.junit.Test;

/**
 * Pure-JVM unit tests for {@link UastCallAndSetterResolver} covering synthetic JVM parameter names,
 * primitive/boxed Long checks, constructor {@code callName} fallbacks, named/positional argument
 * lookup against compiled bytecode, and single-lambda parameter matching.
 */
public final class UastCallAndSetterResolverTest {

    private static final class StubClassType extends PsiClassType {
        private final String mCanonical;
        private final String mSimple;

        StubClassType(final String canonical, final String simple) {
            super(LanguageLevel.JDK_11);
            mCanonical = canonical;
            mSimple = simple;
        }

        @Override
        public PsiClass resolve() {
            return null;
        }

        @Override
        public String getClassName() {
            return mSimple;
        }

        @Override
        public PsiType[] getParameters() {
            return PsiType.EMPTY_ARRAY;
        }

        @Override
        public ClassResolveResult resolveGenerics() {
            return ClassResolveResult.EMPTY;
        }

        @Override
        public PsiClassType rawType() {
            return this;
        }

        @Override
        public GlobalSearchScope getResolveScope() {
            return GlobalSearchScope.EMPTY_SCOPE;
        }

        @Override
        public LanguageLevel getLanguageLevel() {
            return LanguageLevel.JDK_11;
        }

        @Override
        public PsiClassType setLanguageLevel(final LanguageLevel languageLevel) {
            return this;
        }

        @Override
        public String getPresentableText() {
            return mSimple;
        }

        @Override
        public String getCanonicalText() {
            return mCanonical;
        }

        @Override
        public boolean isValid() {
            return true;
        }

        @Override
        public boolean equalsToText(final String text) {
            return mCanonical.equals(text);
        }
    }

    private static PsiClassType proxyClassType(final String canonical, final String simple) {
        return new StubClassType(canonical, simple);
    }

    private static PsiParameter proxyPsiParam(final String name, final PsiType type) {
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
                                    return type;
                                }
                                if ("isVarArgs".equals(m)) {
                                    return Boolean.FALSE;
                                }
                                return null;
                            }
                        });
    }

    private static PsiMethod proxyCompiledMethod(final String name, final PsiParameter... params) {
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
                        new Class<?>[] {PsiMethod.class, PsiCompiledElement.class},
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

    private static UNamedExpression proxyNamedExpr(final String name, final UExpression inner) {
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

    private static UCallExpression proxyCall(
            final UastCallKind kind,
            final UReferenceExpression classRef,
            final PsiMethod resolved,
            final PsiType returnType,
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
                                if ("getKind".equals(m)) {
                                    return kind;
                                }
                                if ("getClassReference".equals(m)) {
                                    return classRef;
                                }
                                if ("resolve".equals(m)) {
                                    return resolved;
                                }
                                if ("getReturnType".equals(m)) {
                                    return returnType;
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
    public void syntheticJvmParamNamesAndLongTypeChecksCoverAllFormats() {
        assertFalse(UastCallAndSetterResolver.isSyntheticJvmParameterName(null));
        assertFalse(UastCallAndSetterResolver.isSyntheticJvmParameterName("p"));
        assertTrue(UastCallAndSetterResolver.isSyntheticJvmParameterName("p0"));
        assertTrue(UastCallAndSetterResolver.isSyntheticJvmParameterName("p12"));
        assertFalse(UastCallAndSetterResolver.isSyntheticJvmParameterName("p1a"));
        assertTrue(UastCallAndSetterResolver.isSyntheticJvmParameterName("arg0"));
        assertTrue(UastCallAndSetterResolver.isSyntheticJvmParameterName("arg99"));
        assertFalse(UastCallAndSetterResolver.isSyntheticJvmParameterName("arg"));
        assertFalse(UastCallAndSetterResolver.isSyntheticJvmParameterName("argX"));
        assertFalse(UastCallAndSetterResolver.isSyntheticJvmParameterName("shelfId"));

        assertFalse(UastCallAndSetterResolver.isLongType(null));
        assertTrue(UastCallAndSetterResolver.isLongType(PsiTypes.longType()));
        assertTrue(UastCallAndSetterResolver.isLongType(proxyClassType("java.lang.Long", "Long")));
        assertFalse(UastCallAndSetterResolver.isLongType(PsiTypes.intType()));
        assertFalse(
                UastCallAndSetterResolver.isLongType(proxyClassType("java.lang.String", "String")));
    }

    @Test
    public void callNameAndNullDefensesCoverConstructorFallbacks() {
        assertNull(UastCallAndSetterResolver.callName(null));
        assertNull(UastCallAndSetterResolver.explicitReceiver(null));
        assertNull(UastCallAndSetterResolver.kotlinCallExpression(null));
        assertNull(UastCallAndSetterResolver.findKotlinNamedArgumentExpression(null, "key"));
        assertNull(UastCallAndSetterResolver.kotlinArgumentName(null, null));
        assertNull(UastCallAndSetterResolver.dedupeAnchorForPropertyWrite(null));
        assertNull(UastCallAndSetterResolver.matchSetterCall(null, "setX"));
        assertNull(UastCallAndSetterResolver.matchPropertyAssignment(null, "x", "setX"));
        assertFalse(UastCallAndSetterResolver.isCompiledPsi(null));
        assertFalse(UastCallAndSetterResolver.isKotlinNullLiteral(null));

        // Constructor call with unresolved qualified classReference source string.
        final UReferenceExpression qualifiedRef =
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
                                        if ("asSourceString".equals(method.getName())) {
                                            return "mobi.parchment.Foo";
                                        }
                                        return null;
                                    }
                                });
        final UCallExpression ctorFromSource =
                proxyCall(
                        UastCallKind.CONSTRUCTOR_CALL,
                        qualifiedRef,
                        null,
                        null,
                        Collections.<UExpression>emptyList(),
                        null);
        assertEquals("Foo", UastCallAndSetterResolver.callName(ctorFromSource));

        // Constructor call falling back to resolved PsiMethod name.
        final PsiMethod ctorMethod = proxyCompiledMethod("Bar");
        final UCallExpression ctorFromMethod =
                proxyCall(
                        UastCallKind.CONSTRUCTOR_CALL,
                        null,
                        ctorMethod,
                        null,
                        Collections.<UExpression>emptyList(),
                        null);
        assertEquals("Bar", UastCallAndSetterResolver.callName(ctorFromMethod));

        // Constructor call falling back to PsiClassType returnType class name.
        final UCallExpression ctorFromReturn =
                proxyCall(
                        UastCallKind.CONSTRUCTOR_CALL,
                        null,
                        null,
                        proxyClassType("pkg.Baz", "Baz"),
                        Collections.<UExpression>emptyList(),
                        null);
        assertEquals("Baz", UastCallAndSetterResolver.callName(ctorFromReturn));
    }

    @Test
    public void findParameterAndCompiledPositionalLookupHandleSyntheticAndNamedArgs() {
        final PsiParameter p0Long = proxyPsiParam("p0", PsiTypes.longType());
        final PsiParameter p1Obj =
                proxyPsiParam("p1", proxyClassType("java.lang.Object", "Object"));
        final PsiParameter namedReal = proxyPsiParam("other", PsiTypes.longType());
        final PsiParameter p0Int = proxyPsiParam("arg0", PsiTypes.intType());

        final UExpression arg0 = proxyExpr();
        final UExpression arg1 = proxyExpr();
        final UNamedExpression namedArg = proxyNamedExpr("other", arg1);

        // Compiled method with synthetic p0 (long) + trailing named arg.
        final PsiMethod compiledLong = proxyCompiledMethod("ParchmentShelf", p0Long, namedReal);
        final UCallExpression callLong =
                proxyCall(
                        UastCallKind.METHOD_CALL,
                        null,
                        compiledLong,
                        null,
                        Arrays.<UExpression>asList(arg0, namedArg),
                        new UExpression[] {arg0, namedArg});

        final Set<String> idNames = Collections.singleton("shelfId");
        assertSame(
                arg0,
                UastCallAndSetterResolver.findNamedOrPositionalArgument(
                        callLong, idNames, 0, true, 1));
        assertSame(
                namedReal, UastCallAndSetterResolver.findParameterForArgument(callLong, namedArg));
        assertSame(p0Long, UastCallAndSetterResolver.findParameterForArgument(callLong, arg0));
        assertNull(UastCallAndSetterResolver.findParameterForArgument(callLong, proxyExpr()));

        // Compiled method with synthetic arg0 (int) rejected when requireLongOnCompiledAar = true.
        final PsiMethod compiledInt = proxyCompiledMethod("ParchmentShelf", p0Int, p1Obj);
        final UCallExpression callInt =
                proxyCall(
                        UastCallKind.METHOD_CALL,
                        null,
                        compiledInt,
                        null,
                        Arrays.<UExpression>asList(arg0, arg1),
                        new UExpression[] {arg0, arg1});
        assertNull(
                UastCallAndSetterResolver.findNamedOrPositionalArgument(
                        callInt, idNames, 0, true, 1));
        assertSame(
                arg0,
                UastCallAndSetterResolver.findNamedOrPositionalArgument(
                        callInt, idNames, 0, false, 1));

        // Compiled method with non-synthetic mismatching parameter name is rejected.
        final PsiMethod compiledNamedMismatch = proxyCompiledMethod("ParchmentShelf", namedReal);
        final UCallExpression callMismatch =
                proxyCall(
                        UastCallKind.METHOD_CALL,
                        null,
                        compiledNamedMismatch,
                        null,
                        Collections.<UExpression>singletonList(arg0),
                        new UExpression[] {arg0});
        assertNull(
                UastCallAndSetterResolver.findNamedOrPositionalArgument(
                        callMismatch, idNames, 0, true, 1));
    }

    @Test
    public void matchesSingleLambdaParamHandlesImplicitItSingleAndMultiParamLambdas() {
        final UParameter pA =
                (UParameter)
                        Proxy.newProxyInstance(
                                UParameter.class.getClassLoader(),
                                new Class<?>[] {UParameter.class},
                                new InvocationHandler() {
                                    @Override
                                    public Object invoke(
                                            final Object proxy,
                                            final Method method,
                                            final Object[] args) {
                                        return "getName".equals(method.getName()) ? "view" : null;
                                    }
                                });
        final ULambdaExpression emptyLambda = proxyLambda(Collections.<UParameter>emptyList());
        final ULambdaExpression singleLambda = proxyLambda(Collections.singletonList(pA));
        final ULambdaExpression twoParamLambda = proxyLambda(Arrays.asList(pA, pA));

        assertTrue(UastCallAndSetterResolver.matchesSingleLambdaParam(emptyLambda, "it"));
        assertFalse(UastCallAndSetterResolver.matchesSingleLambdaParam(emptyLambda, "other"));
        assertTrue(UastCallAndSetterResolver.matchesSingleLambdaParam(singleLambda, "view"));
        assertFalse(UastCallAndSetterResolver.matchesSingleLambdaParam(singleLambda, "it"));
        assertFalse(UastCallAndSetterResolver.matchesSingleLambdaParam(twoParamLambda, "view"));
    }

    private static ULambdaExpression proxyLambda(final List<UParameter> params) {
        return (ULambdaExpression)
                Proxy.newProxyInstance(
                        ULambdaExpression.class.getClassLoader(),
                        new Class<?>[] {ULambdaExpression.class},
                        new InvocationHandler() {
                            @Override
                            public Object invoke(
                                    final Object proxy, final Method method, final Object[] args) {
                                return "getValueParameters".equals(method.getName())
                                        ? params
                                        : null;
                            }
                        });
    }
}
