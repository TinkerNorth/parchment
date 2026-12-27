// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import com.android.tools.lint.client.api.UElementHandler;
import com.android.tools.lint.detector.api.Category;
import com.android.tools.lint.detector.api.Detector;
import com.android.tools.lint.detector.api.Implementation;
import com.android.tools.lint.detector.api.Issue;
import com.android.tools.lint.detector.api.JavaContext;
import com.android.tools.lint.detector.api.Scope;
import com.android.tools.lint.detector.api.Severity;
import com.android.tools.lint.detector.api.SourceCodeScanner;
import com.intellij.psi.PsiType;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jetbrains.uast.UCallExpression;
import org.jetbrains.uast.UClass;
import org.jetbrains.uast.UElement;
import org.jetbrains.uast.UExpression;
import org.jetbrains.uast.ULambdaExpression;
import org.jetbrains.uast.ULocalVariable;
import org.jetbrains.uast.UMethod;
import org.jetbrains.uast.visitor.AbstractUastVisitor;

/**
 * Warns when an {@code Adapter}, {@code BaseAdapter}, or {@code ParallaxLayers} is allocated inline
 * inside a {@code @Composable} function and passed to a {@code Parchment*} host without {@code
 * remember}.
 */
public final class ParchmentUnrememberedAdapterDetector extends Detector
        implements SourceCodeScanner {

    public static final Issue ISSUE =
            Issue.create(
                    "ParchmentUnrememberedAdapter",
                    "Adapter or ParallaxLayers allocated without remember in Composable",
                    "Allocating an Adapter, BaseAdapter, or ParallaxLayers directly inside a"
                            + " @Composable function forces Parchment hosts to rebind and discard"
                            + " recycled views on every recomposition. Wrap the instance in"
                            + " remember { ... } or hoist it outside composition.",
                    Category.PERFORMANCE,
                    7,
                    Severity.WARNING,
                    new Implementation(
                            ParchmentUnrememberedAdapterDetector.class, Scope.JAVA_FILE_SCOPE));

    private static final Set<String> TRACKED_TYPES =
            Collections.unmodifiableSet(
                    new HashSet<String>(
                            Arrays.asList(
                                    "android.widget.Adapter",
                                    "android.widget.BaseAdapter",
                                    "android.widget.ListAdapter",
                                    "mobi.parchment.compose.ParallaxLayers",
                                    "Adapter",
                                    "BaseAdapter",
                                    "ListAdapter",
                                    "ParallaxLayers")));

    @Override
    public List<Class<? extends UElement>> getApplicableUastTypes() {
        return Collections.<Class<? extends UElement>>singletonList(UCallExpression.class);
    }

    @Override
    public UElementHandler createUastHandler(final JavaContext context) {
        return new UnrememberedAdapterHandler(context);
    }

    private static boolean isTrackedAdapterExpression(final UExpression expression) {
        final UExpression unwrapped = ParchmentLintSupport.unwrapCallExpression(expression);
        final PsiType type = unwrapped.getExpressionType();
        if (type != null && ParchmentLintSupport.isTypeAssignableTo(type, TRACKED_TYPES)) {
            return true;
        }
        if (unwrapped instanceof UCallExpression) {
            final String name = ParchmentLintSupport.callName((UCallExpression) unwrapped);
            return name != null && (name.endsWith("Adapter") || "ParallaxLayers".equals(name));
        }
        return false;
    }

    private static Map<String, UExpression> collectUnrememberedLocals(final UMethod method) {
        final Map<String, UExpression> result = new HashMap<String, UExpression>();
        if (method == null) {
            return result;
        }
        final UExpression body = method.getUastBody();
        if (body == null) {
            return result;
        }
        body.accept(new UnrememberedLocalCollector(result));
        return result;
    }

    private static final class UnrememberedLocalCollector extends AbstractUastVisitor {
        private final Map<String, UExpression> mUnremembered;

        UnrememberedLocalCollector(final Map<String, UExpression> unremembered) {
            mUnremembered = unremembered;
        }

        @Override
        public boolean visitClass(final UClass node) {
            return true;
        }

        @Override
        public boolean visitMethod(final UMethod node) {
            return true;
        }

        @Override
        public boolean visitLambdaExpression(final ULambdaExpression node) {
            return ParchmentLintSupport.isNonComposableLambdaBoundary(node);
        }

        @Override
        public boolean visitLocalVariable(final ULocalVariable node) {
            final UExpression init = node.getUastInitializer();
            final String key = ParchmentLintSupport.resolveDeclaredVariableKey(node);
            if (init != null
                    && key != null
                    && ParchmentLintSupport.isInsideComposable(node)
                    && !ParchmentLintSupport.isRememberCall(init)
                    && ParchmentLintSupport.isAllocationExpression(init)
                    && isTrackedAdapterExpression(init)) {
                mUnremembered.put(key, init);
            }
            return false;
        }
    }

    private static final class UnrememberedAdapterHandler extends UElementHandler {
        private final JavaContext mContext;

        UnrememberedAdapterHandler(final JavaContext context) {
            mContext = context;
        }

        @Override
        public void visitCallExpression(final UCallExpression node) {
            final String name = ParchmentLintSupport.callName(node);
            if (name == null || !ParchmentLintSupport.COMPOSE_BRIDGE_HOSTS.contains(name)) {
                return;
            }
            if (!ParchmentLintSupport.isInsideComposable(node)) {
                return;
            }
            final UMethod enclosing = ParchmentLintSupport.enclosingMethod(node);
            final Map<String, UExpression> unrememberedLocals =
                    collectUnrememberedLocals(enclosing);
            final List<UExpression> args = node.getValueArguments();
            for (int i = 0; i < args.size(); i++) {
                final UExpression arg = ParchmentLintSupport.unwrapArgument(args.get(i));
                if (ParchmentLintSupport.isRememberCall(arg)) {
                    continue;
                }
                if (ParchmentLintSupport.isAllocationExpression(arg)
                        && isTrackedAdapterExpression(arg)) {
                    mContext.report(
                            ISSUE,
                            arg,
                            mContext.getLocation(arg),
                            "Wrap Adapter or ParallaxLayers allocations in remember { ... } before"
                                    + " passing them to "
                                    + name
                                    + ".");
                } else {
                    final String key = ParchmentLintSupport.resolveVariableKey(arg);
                    if (key != null && unrememberedLocals.containsKey(key)) {
                        final String refName = ParchmentLintSupport.simpleReferenceName(arg);
                        mContext.report(
                                ISSUE,
                                arg,
                                mContext.getLocation(arg),
                                "Local '"
                                        + (refName != null ? refName : key)
                                        + "' allocates an Adapter or ParallaxLayers without"
                                        + " remember before passing it to "
                                        + name
                                        + ".");
                    }
                }
            }
        }
    }
}
