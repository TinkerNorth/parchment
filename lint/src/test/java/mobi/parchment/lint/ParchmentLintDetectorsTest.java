// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import static com.android.tools.lint.checks.infrastructure.TestFiles.kotlin;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.android.tools.lint.checks.infrastructure.TestFile;
import com.android.tools.lint.checks.infrastructure.TestLintTask;
import com.android.tools.lint.client.api.LintClient;
import com.android.tools.lint.detector.api.ApiKt;
import com.android.tools.lint.detector.api.Issue;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiCompiledElement;
import com.intellij.psi.PsiField;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

/**
 * Registry, compiled-PSI safety, and cross-detector TV-container integration tests parameterized
 * across Kotlin 1.9 (K1 language semantics) and Kotlin 2.0 (K2 language semantics).
 *
 * <p>Single-detector suites live in dedicated {@code *DetectorTest} classes sharing {@link
 * LintTestStubs}.
 */
@RunWith(Parameterized.class)
public final class ParchmentLintDetectorsTest {

    @Parameterized.Parameters(name = "kotlin={0}")
    public static Collection<Object[]> kotlinLanguageModes() {
        return Arrays.asList(new Object[][] {{"1.9"}, {"2.0"}});
    }

    private final String mKotlinLanguageLevel;

    public ParchmentLintDetectorsTest(final String kotlinLanguageLevel) {
        mKotlinLanguageLevel = kotlinLanguageLevel;
    }

    private TestLintTask lint() {
        return TestLintTask.lint().kotlinLanguageLevel(mKotlinLanguageLevel);
    }

    @Test
    public void registryExposesAllEightIssuesAndVendorMetadata() {
        LintClient.setClientName(LintClient.CLIENT_UNIT_TESTS);
        final ParchmentIssueRegistry registry = new ParchmentIssueRegistry();
        assertEquals(8, registry.getIssues().size());
        final Set<String> ids = new HashSet<String>();
        for (final Issue issue : registry.getIssues()) {
            ids.add(issue.getId());
        }
        assertTrue(ids.contains("ParchmentUnrememberedAdapter"));
        assertTrue(ids.contains("ParchmentUnrememberedState"));
        assertTrue(ids.contains("ParchmentConstantShelfId"));
        assertTrue(ids.contains("ParchmentMutatedPatternDefinition"));
        assertTrue(ids.contains("ParchmentUnclosedAdpfSink"));
        assertTrue(ids.contains("ParchmentDuplicateHostController"));
        assertTrue(ids.contains("ParchmentMissingStableKey"));
        assertTrue(ids.contains("ParchmentTvBlocksDescendants"));
        assertEquals(ApiKt.CURRENT_API, registry.getApi());
        assertNotNull(registry.getVendor());
        assertEquals("Parchment", registry.getVendor().getVendorName());
    }

    @Test
    public void compiledPsiElementsNeverInvokeTextOffsetOrNavigation() {
        final PsiClass owner =
                (PsiClass)
                        Proxy.newProxyInstance(
                                PsiClass.class.getClassLoader(),
                                new Class<?>[] {PsiClass.class, PsiCompiledElement.class},
                                new InvocationHandler() {
                                    @Override
                                    public Object invoke(
                                            final Object proxy,
                                            final Method method,
                                            final Object[] args) {
                                        final String name = method.getName();
                                        if ("getQualifiedName".equals(name)) {
                                            return "androidx.recyclerview.widget.RecyclerView.State";
                                        }
                                        if ("getName".equals(name)) {
                                            return "State";
                                        }
                                        if ("getTextOffset".equals(name)
                                                || "getTextRange".equals(name)
                                                || "getText".equals(name)
                                                || "getNavigationElement".equals(name)) {
                                            throw new AssertionError(
                                                    "Must not decompile compiled PSI via " + name);
                                        }
                                        return null;
                                    }
                                });
        final PsiField compiledField =
                (PsiField)
                        Proxy.newProxyInstance(
                                PsiField.class.getClassLoader(),
                                new Class<?>[] {PsiField.class, PsiCompiledElement.class},
                                new InvocationHandler() {
                                    @Override
                                    public Object invoke(
                                            final Object proxy,
                                            final Method method,
                                            final Object[] args) {
                                        final String name = method.getName();
                                        if ("getName".equals(name)) {
                                            return "mTargetPosition";
                                        }
                                        if ("getContainingClass".equals(name)) {
                                            return owner;
                                        }
                                        if ("getTextOffset".equals(name)
                                                || "getTextRange".equals(name)
                                                || "getText".equals(name)
                                                || "getNavigationElement".equals(name)) {
                                            throw new AssertionError(
                                                    "Must not decompile compiled PSI via " + name);
                                        }
                                        return null;
                                    }
                                });
        assertTrue(UastComposeAndSymbolSupport.isCompiledPsi(compiledField));
        assertEquals(-1, UastComposeAndSymbolSupport.elementOffset(compiledField));
        assertEquals(
                "compiled:androidx.recyclerview.widget.RecyclerView.State#mTargetPosition",
                UastComposeAndSymbolSupport.psiElementKey(compiledField, "mTargetPosition"));
    }

    @Test
    public void tvComposeContainersRecognizedForUnrememberedStateAndMissingStableKey() {
        final TestFile tvContainersStub =
                kotlin(
                        "package androidx.tv.foundation.lazy.list\n"
                                + "import androidx.compose.runtime.Composable\n"
                                + "import androidx.compose.ui.Modifier\n"
                                + "@Composable fun TvLazyColumn(content: () -> Unit) {}\n"
                                + "@Composable fun TvLazyRow(content: () -> Unit) {}\n"
                                + "@Composable fun TvLazyVerticalGrid(content: () -> Unit) {}\n"
                                + "@Composable fun TvLazyHorizontalGrid(content: () -> Unit) {}\n"
                                + "@Composable fun NavigationDrawer(content: @Composable () ->"
                                + " Unit) { content() }\n"
                                + "@Composable fun ModalNavigationDrawer(content: @Composable ()"
                                + " -> Unit) { content() }\n"
                                + "@Composable fun ImmersiveList(content: @Composable () -> Unit)"
                                + " { content() }\n");

        // Unremembered state inside TV containers is flagged (unresolved container fallback
        // covered too).
        lint().files(
                        LintTestStubs.COMPOSE_STUBS,
                        LintTestStubs.UI_STUBS,
                        LintTestStubs.LAYOUT_STUBS,
                        LintTestStubs.PARCHMENT_NATIVE_STUBS,
                        tvContainersStub,
                        kotlin(
                                "package sample\n"
                                    + "import androidx.compose.runtime.Composable\n"
                                    + "import androidx.tv.foundation.lazy.list.ImmersiveList\n"
                                    + "import"
                                    + " androidx.tv.foundation.lazy.list.ModalNavigationDrawer\n"
                                    + "import androidx.tv.foundation.lazy.list.NavigationDrawer\n"
                                    + "import mobi.parchment.compose.lazy.ParchmentState\n"
                                    + "@Composable\n"
                                    + "fun TvScreen() {\n"
                                    + "    NavigationDrawer {\n"
                                    + "        val s1 = ParchmentState()\n"
                                    + "        ModalNavigationDrawer {\n"
                                    + "            val s2 = ParchmentState()\n"
                                    + "            ImmersiveList {\n"
                                    + "                val s3 = ParchmentState()\n"
                                    + "            }\n"
                                    + "        }\n"
                                    + "    }\n"
                                    + "}\n"))
                .issues(ParchmentUnrememberedStateDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectWarningCount(3);

        // Nested TV lazy containers act as boundaries for ParchmentMissingStableKey so inner
        // animateItem() calls do not falsely trigger on an outer unkeyed LazyParchmentList.
        lint().files(
                        LintTestStubs.COMPOSE_STUBS,
                        LintTestStubs.UI_STUBS,
                        LintTestStubs.LAYOUT_STUBS,
                        LintTestStubs.PARCHMENT_NATIVE_STUBS,
                        tvContainersStub,
                        kotlin(
                                "package sample\n"
                                        + "import androidx.compose.foundation.layout.Box\n"
                                        + "import androidx.compose.runtime.Composable\n"
                                        + "import androidx.compose.ui.Modifier\n"
                                        + "import"
                                        + " androidx.tv.foundation.lazy.list.TvLazyColumn\n"
                                        + "import androidx.tv.foundation.lazy.list.TvLazyRow\n"
                                        + "import"
                                        + " androidx.tv.foundation.lazy.list.TvLazyVerticalGrid\n"
                                        + "import"
                                        + " androidx.tv.foundation.lazy.list"
                                        + ".TvLazyHorizontalGrid\n"
                                        + "import mobi.parchment.compose.lazy.LazyParchmentList\n"
                                        + "import mobi.parchment.compose.lazy.ParchmentState\n"
                                        + "@Composable\n"
                                        + "fun NestedTvLazyBoundaries(state: ParchmentState) {\n"
                                        + "    LazyParchmentList(state = state) {\n"
                                        + "        items(5) { _ ->\n"
                                        + "            TvLazyRow { Box(Modifier.animateItem()) }\n"
                                        + "            TvLazyColumn {"
                                        + " Box(Modifier.animateItem()) }\n"
                                        + "            TvLazyVerticalGrid {"
                                        + " Box(Modifier.animateItem()) }\n"
                                        + "            TvLazyHorizontalGrid {"
                                        + " Box(Modifier.animateItem()) }\n"
                                        + "        }\n"
                                        + "    }\n"
                                        + "}\n"))
                .issues(ParchmentMissingStableKeyDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectClean();
    }
}
