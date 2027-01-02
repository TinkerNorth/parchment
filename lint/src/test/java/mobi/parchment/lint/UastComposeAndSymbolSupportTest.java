// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import static com.android.tools.lint.checks.infrastructure.TestFiles.java;
import static com.android.tools.lint.checks.infrastructure.TestFiles.kotlin;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.intellij.openapi.util.TextRange;
import com.intellij.pom.java.LanguageLevel;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiCompiledElement;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiNamedElement;
import com.intellij.psi.PsiType;
import com.intellij.psi.search.GlobalSearchScope;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import mobi.parchment.lint.UastComposeAndSymbolSupport.BranchOperations;
import org.jetbrains.uast.UCallExpression;
import org.jetbrains.uast.UExpression;
import org.jetbrains.uast.UExpressionList;
import org.jetbrains.uast.UObjectLiteralExpression;
import org.jetbrains.uast.UReturnExpression;
import org.jetbrains.uast.USwitchClauseExpression;
import org.jetbrains.uast.USwitchClauseExpressionWithBody;
import org.jetbrains.uast.USwitchExpression;
import org.jetbrains.uast.UastCallKind;
import org.jetbrains.uast.visitor.AbstractUastVisitor;
import org.jetbrains.uast.visitor.UastVisitor;
import org.junit.Test;

/**
 * Behavioral and unit tests for {@link UastComposeAndSymbolSupport} covering variable-assigned
 * composable lambdas, transparent inline scopes, type-hierarchy cycles, and canonical PSI keys.
 */
public final class UastComposeAndSymbolSupportTest {

    private static <T> T proxy(final Class<T> iface, final InvocationHandler handler) {
        return iface.cast(
                Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[] {iface}, handler));
    }

    private static PsiClass cyclicClass(
            final String fqn, final String simple, final PsiClass[] supersHolder) {
        return proxy(
                PsiClass.class,
                (p, method, args) -> {
                    final String m = method.getName();
                    if ("getQualifiedName".equals(m)) {
                        return fqn;
                    }
                    if ("getName".equals(m)) {
                        return simple;
                    }
                    return "getSupers".equals(m) ? supersHolder : null;
                });
    }

    @Test
    public void composableVariableLambdasTransparentInlinesAndLocalClassesHandledAccurately() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.COMPOSE_STUBS,
                                LintTestStubs.UI_STUBS,
                                LintTestStubs.PARCHMENT_NATIVE_STUBS,
                                kotlin(
                                        "package sample\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentState\n"
                                                + "val composableVar: @Composable () -> Unit = {\n"
                                                + "    val s1 = ParchmentState()\n"
                                                + "}\n"
                                                + "val parenthesizedVar: @Composable () -> Unit ="
                                                + " ({\n"
                                                + "    val s2 = ParchmentState()\n"
                                                + "})\n"
                                                + "val plainVar: () -> Unit = {\n"
                                                + "    val ok1 = ParchmentState()\n"
                                                + "}\n"
                                                + "val annotatedLambda = @Composable {\n"
                                                + "    val s3 = ParchmentState()\n"
                                                + "}\n"
                                                + "@Composable\n"
                                                + "fun TransparentInlineAndLocalClass(items:"
                                                + " List<Int>) {\n"
                                                + "    items.forEach {\n"
                                                + "        val s4 = ParchmentState()\n"
                                                + "    }\n"
                                                + "    repeat(2) {\n"
                                                + "        val s5 = ParchmentState()\n"
                                                + "    }\n"
                                                + "    with(items) {\n"
                                                + "        val s6 = ParchmentState()\n"
                                                + "    }\n"
                                                + "    items.let {\n"
                                                + "        val s7 = ParchmentState()\n"
                                                + "    }\n"
                                                + "    // Local class breaks composable scope:\n"
                                                + "    class Helper {\n"
                                                + "        fun create() = ParchmentState()\n"
                                                + "    }\n"
                                                + "    // Non-composable effect / remember"
                                                + " wrappers:\n"
                                                + "    SideEffect { ParchmentState() }\n"
                                                + "    derivedStateOf { ParchmentState() }\n"
                                                + "}\n"
                                                + "@Deprecated(\"test\")\n"
                                                + "val deprecatedPlain: () -> Unit = {\n"
                                                + "    ParchmentState()\n"
                                                + "}\n"
                                                + "fun runPlain(@Deprecated(\"p\") block: () ->"
                                                + " Unit) { block() }\n"
                                                + "@Composable\n"
                                                + "fun ParenthesizedAndAnnotatedLambdaArgs(flag:"
                                                + " Boolean) {\n"
                                                + "    runPlain { ParchmentState() }\n"
                                                + "    Box(({ ParchmentState() }))\n"
                                                + "    Box(onClick = ({ ParchmentState() }))\n"
                                                + "    Box(if (flag) { ParchmentState() } else {"
                                                + " ParchmentState() })\n"
                                                + "}\n"))
                        .issues(ParchmentUnrememberedStateDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectWarningCount(10));

        // Compiled JAR non-@Composable lambda parameter safely returns false without decompiling
        // compiled PSI, while a JVM Function2<Composer, Integer, Unit> parameter is recognized as
        // @Composable via its Composer type argument.
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.COMPILED_LAZY_SCOPE_JAR,
                                LintTestStubs.COMPOSE_STUBS,
                                LintTestStubs.UI_STUBS,
                                java(
                                        "package androidx.compose.runtime;\n"
                                                + "public interface Composer {}\n"),
                                java(
                                        "package sample.compiled;\n"
                                                + "import androidx.compose.runtime.Composer;\n"
                                                + "import kotlin.Unit;\n"
                                                + "import kotlin.jvm.functions.Function2;\n"
                                                + "public final class ComposerHost {\n"
                                                + "    public static void render(\n"
                                                + "            Function2<Composer, Integer, Unit>"
                                                + " content) {}\n"
                                                + "}\n"),
                                kotlin(
                                        "package sample\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".LazyParchmentList\n"
                                                + "import sample.compiled.ComposerHost\n"
                                                + "@Composable\n"
                                                + "fun CompiledLambdaParam() {\n"
                                                + "    LazyParchmentList {\n"
                                                + "        items(5) { _ ->\n"
                                                + "            val ok = ParchmentState()\n"
                                                + "        }\n"
                                                + "    }\n"
                                                + "    ComposerHost.render { _, _ ->\n"
                                                + "        val bad = ParchmentState()\n"
                                                + "        Unit\n"
                                                + "    }\n"
                                                + "}\n"))
                        .issues(ParchmentUnrememberedStateDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectWarningCount(1));
    }

    @Test
    public void canonicalPsiElementOffsetKeysAndTypeHierarchyCyclesAreSafe() {
        assertNull(UastComposeAndSymbolSupport.canonicalPsiElement(null));
        assertEquals(-1, UastComposeAndSymbolSupport.elementOffset(null));
        assertNull(UastComposeAndSymbolSupport.psiElementKey(null, null));
        assertEquals("fallback", UastComposeAndSymbolSupport.psiElementKey(null, "fallback"));
        assertNull(UastComposeAndSymbolSupport.resolveDeclaredVariableKey(null));
        assertFalse(UastComposeAndSymbolSupport.isRepeatingLambdaCall(null));
        assertFalse(UastComposeAndSymbolSupport.isTvMaterial3CarouselCall(null));
        assertFalse(UastComposeAndSymbolSupport.isClassOrSuperInSet(null, Collections.emptySet()));
        assertFalse(UastComposeAndSymbolSupport.isTypeAssignableTo(null, Collections.emptySet()));
        assertFalse(UastComposeAndSymbolSupport.endsWithReturnOrThrow(null));

        // Source element with negative textOffset falls back to TextRange.getStartOffset().
        final PsiNamedElement sourceWithRange =
                proxy(
                        PsiNamedElement.class,
                        (p, method, args) -> {
                            final String m = method.getName();
                            if ("getNavigationElement".equals(m)) {
                                return null;
                            }
                            if ("getName".equals(m)) {
                                return "alpha";
                            }
                            if ("getTextOffset".equals(m)) {
                                return -1;
                            }
                            return "getTextRange".equals(m) ? new TextRange(42, 47) : null;
                        });
        assertEquals(42, UastComposeAndSymbolSupport.elementOffset(sourceWithRange));
        assertEquals("alpha@42", UastComposeAndSymbolSupport.psiElementKey(sourceWithRange, "x"));

        // Compiled PSI without owner class falls back to identity hash key.
        final PsiField ownerlessCompiled =
                (PsiField)
                        Proxy.newProxyInstance(
                                PsiField.class.getClassLoader(),
                                new Class<?>[] {PsiField.class, PsiCompiledElement.class},
                                (p, m, a) -> "getName".equals(m.getName()) ? "orphan" : null);
        assertTrue(
                UastComposeAndSymbolSupport.psiElementKey(ownerlessCompiled, "fallback")
                        .startsWith("compiled:orphan@"));

        // Compiled PSI whose owner has only simple name (null qualifiedName).
        final PsiClass simpleOwner = cyclicClass(null, "SimpleOwner", new PsiClass[0]);
        final PsiField simpleCompiled =
                (PsiField)
                        Proxy.newProxyInstance(
                                PsiField.class.getClassLoader(),
                                new Class<?>[] {PsiField.class, PsiCompiledElement.class},
                                (p, method, a) -> {
                                    final String m = method.getName();
                                    if ("getName".equals(m)) {
                                        return "field";
                                    }
                                    return "getContainingClass".equals(m) ? simpleOwner : null;
                                });
        assertEquals(
                "compiled:SimpleOwner#field",
                UastComposeAndSymbolSupport.psiElementKey(simpleCompiled, "fallback"));

        // Cyclic super-type graph must terminate cleanly without StackOverflowError.
        final PsiClass[] aSupers = new PsiClass[1];
        final PsiClass[] bSupers = new PsiClass[1];
        final PsiClass classA = cyclicClass("pkg.A", "A", aSupers);
        final PsiClass classB = cyclicClass("pkg.B", "B", bSupers);
        aSupers[0] = classB;
        bSupers[0] = classA;

        final Set<String> target = Collections.singleton("pkg.Target");
        assertFalse(UastComposeAndSymbolSupport.isClassOrSuperInSet(classA, target));
        assertTrue(
                UastComposeAndSymbolSupport.isClassOrSuperInSet(
                        classA, Collections.singleton("B")));
        assertEquals("plain", ParchmentSymbolCatalog.simpleNameOf("plain"));

        // Unresolved PsiClassType falls back to simple class name lookup.
        final PsiClassType unresolvedMatching = new UnresolvedClassType("ParchmentState");
        final PsiClassType unresolvedOther = new UnresolvedClassType("UnrelatedType");
        assertTrue(
                UastComposeAndSymbolSupport.isTypeAssignableTo(
                        unresolvedMatching, ParchmentSymbolCatalog.TRACKED_STATE_TYPES));
        assertFalse(
                UastComposeAndSymbolSupport.isTypeAssignableTo(
                        unresolvedOther, ParchmentSymbolCatalog.TRACKED_STATE_TYPES));

        // Allocation expression checks for object literal, array dimensions, and non-alloc calls.
        final UObjectLiteralExpression objLit =
                proxy(UObjectLiteralExpression.class, (p, m, a) -> null);
        final UCallExpression arrayAlloc =
                proxy(
                        UCallExpression.class,
                        (p, m, a) ->
                                "getKind".equals(m.getName())
                                        ? UastCallKind.NEW_ARRAY_WITH_DIMENSIONS
                                        : null);
        assertTrue(UastComposeAndSymbolSupport.isAllocationExpression(objLit));
        assertTrue(UastComposeAndSymbolSupport.isAllocationExpression(arrayAlloc));
        assertFalse(UastComposeAndSymbolSupport.isAllocationExpression(null));
        assertNull(UastComposeAndSymbolSupport.resolveVariableKey(null));
        assertNull(UastComposeAndSymbolSupport.simpleReferenceName(null));
    }

    @Test
    public void visitSwitchBranchesHandlesGuardsPlainClausesNullBodyAndAbruptReturns() {
        final List<String> log = new ArrayList<String>();
        final UastVisitor recorder = new AbstractUastVisitor() {};
        final BranchOperations<List<String>> ops =
                new BranchOperations<List<String>>() {
                    @Override
                    public List<String> copyState(final List<String> state) {
                        return new ArrayList<String>(state);
                    }

                    @Override
                    public UastVisitor createBranchVisitor(final List<String> branchState) {
                        branchState.add("visited");
                        return recorder;
                    }

                    @Override
                    public void mergeInto(
                            final List<String> target,
                            final List<List<String>> survivingBranchStates,
                            final boolean hasDefaultBranch) {
                        target.add("surviving=" + survivingBranchStates.size());
                        target.add("default=" + hasDefaultBranch);
                    }
                };

        // Null body switch exits without invoking mergeInto.
        final USwitchExpression nullBodySwitch = proxy(USwitchExpression.class, (p, m, a) -> null);
        UastComposeAndSymbolSupport.visitSwitchBranches(nullBodySwitch, recorder, log, ops);
        assertTrue(log.isEmpty());

        // Switch with: (1) guarded clause with body, (2) label-only non-default & default clauses,
        // (3) plain expression clause, and (4) abrupt UReturnExpression clause.
        final UExpression caseVal = proxy(UExpression.class, (p, m, a) -> null);
        final UExpression guardExpr = proxy(UExpression.class, (p, m, a) -> null);
        final UExpressionList clauseBody =
                proxy(
                        UExpressionList.class,
                        (p, m, a) ->
                                "getExpressions".equals(m.getName())
                                        ? Collections.singletonList(caseVal)
                                        : null);
        final USwitchClauseExpressionWithBody guardedClause =
                proxy(
                        USwitchClauseExpressionWithBody.class,
                        (p, method, a) -> {
                            final String m = method.getName();
                            if ("getCaseValues".equals(m)) {
                                return Collections.singletonList(caseVal);
                            }
                            if ("getGuard".equals(m)) {
                                return guardExpr;
                            }
                            return "getBody".equals(m) ? clauseBody : null;
                        });
        final USwitchClauseExpression labelOnlyNonDefault =
                proxy(
                        USwitchClauseExpression.class,
                        (p, m, a) ->
                                "getCaseValues".equals(m.getName())
                                        ? Collections.singletonList(caseVal)
                                        : null);
        final USwitchClauseExpression labelOnlyDefault =
                proxy(
                        USwitchClauseExpression.class,
                        (p, m, a) ->
                                "getCaseValues".equals(m.getName())
                                        ? Collections.<UExpression>emptyList()
                                        : null);
        final UReturnExpression abruptClause = proxy(UReturnExpression.class, (p, m, a) -> null);
        final List<UExpression> clauses =
                Arrays.<UExpression>asList(
                        guardedClause,
                        labelOnlyNonDefault,
                        labelOnlyDefault,
                        caseVal,
                        abruptClause);
        final UExpressionList switchBody =
                proxy(
                        UExpressionList.class,
                        (p, m, a) -> "getExpressions".equals(m.getName()) ? clauses : null);
        final USwitchExpression switchNode =
                proxy(
                        USwitchExpression.class,
                        (p, method, a) -> {
                            final String m = method.getName();
                            if ("getExpression".equals(m)) {
                                return caseVal;
                            }
                            return "getBody".equals(m) ? switchBody : null;
                        });
        UastComposeAndSymbolSupport.visitSwitchBranches(switchNode, recorder, log, ops);
        assertTrue(log.contains("surviving=2"));
        assertTrue(log.contains("default=true"));
    }

    private static final class UnresolvedClassType extends PsiClassType {
        private final String mSimple;

        UnresolvedClassType(final String simple) {
            super(LanguageLevel.JDK_11);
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
            return mSimple;
        }

        @Override
        public boolean isValid() {
            return true;
        }

        @Override
        public boolean equalsToText(final String text) {
            return mSimple.equals(text);
        }
    }
}
