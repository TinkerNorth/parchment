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
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiType;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.jetbrains.kotlin.psi.KtExpression;
import org.jetbrains.uast.UCallExpression;
import org.jetbrains.uast.UElement;
import org.jetbrains.uast.UExpression;
import org.jetbrains.uast.ULambdaExpression;
import org.jetbrains.uast.ULiteralExpression;
import org.jetbrains.uast.UNamedExpression;
import org.jetbrains.uast.visitor.AbstractUastVisitor;

/**
 * Warns when {@code items(...)} or {@code itemsIndexed(...)} inside a {@code LazyParchment*} scope
 * omits a stable {@code key} provider while calling {@code animateItem(...)} inside the item
 * content lambda.
 */
public final class ParchmentMissingStableKeyDetector extends Detector implements SourceCodeScanner {

    public static final Issue ISSUE =
            Issue.create(
                    "ParchmentMissingStableKey",
                    "animateItem() used in items/itemsIndexed without a stable key",
                    "Modifier.animateItem(...) requires stable item keys to track insertions,"
                            + " removals, and reorders across data mutations. Supply a non-null"
                            + " key = { ... } lambda to items(...) or itemsIndexed(...).",
                    Category.CORRECTNESS,
                    7,
                    Severity.WARNING,
                    new Implementation(
                            ParchmentMissingStableKeyDetector.class, Scope.JAVA_FILE_SCOPE));

    private static final Set<String> PARCHMENT_SCOPE_TYPES =
            Collections.unmodifiableSet(
                    new HashSet<String>(
                            Arrays.asList(
                                    "mobi.parchment.compose.lazy.ParchmentPatternScope",
                                    "mobi.parchment.compose.lazy.ParchmentListScope",
                                    "mobi.parchment.compose.lazy.ParchmentGridScope",
                                    "mobi.parchment.compose.lazy.ParchmentSpatialScope",
                                    "mobi.parchment.compose.lazy.ParchmentCarouselScope",
                                    "mobi.parchment.compose.lazy.ParchmentPagerScope",
                                    "ParchmentPatternScope",
                                    "ParchmentListScope",
                                    "ParchmentGridScope",
                                    "ParchmentSpatialScope",
                                    "ParchmentCarouselScope",
                                    "ParchmentPagerScope")));

    private static final Set<String> NESTED_LAZY_BOUNDARIES =
            Collections.unmodifiableSet(
                    new HashSet<String>(
                            Arrays.asList(
                                    "items",
                                    "itemsIndexed",
                                    "item",
                                    "snapshot",
                                    "LazyParchmentPattern",
                                    "LazyHorizontalParchmentPattern",
                                    "LazyParchmentList",
                                    "LazyParchmentShelf",
                                    "LazyParchmentGrid",
                                    "LazyParchmentMasonryGrid",
                                    "LazyParchmentJustifiedGrid",
                                    "LazyParchmentCarousel",
                                    "LazyParchmentPager",
                                    "LazyParchmentCardDeck",
                                    "LazyColumn",
                                    "LazyRow",
                                    "LazyVerticalGrid",
                                    "LazyHorizontalGrid",
                                    "TvLazyColumn",
                                    "TvLazyRow",
                                    "TvLazyVerticalGrid",
                                    "TvLazyHorizontalGrid",
                                    "NavigationDrawer",
                                    "ModalNavigationDrawer",
                                    "ImmersiveList")));

    @Override
    public List<Class<? extends UElement>> getApplicableUastTypes() {
        return Collections.<Class<? extends UElement>>singletonList(UCallExpression.class);
    }

    @Override
    public UElementHandler createUastHandler(final JavaContext context) {
        return new MissingStableKeyHandler(context);
    }

    private static boolean isParchmentLazyItemsCall(final UCallExpression call) {
        final String name = ParchmentLintSupport.callName(call);
        if (!"items".equals(name) && !"itemsIndexed".equals(name)) {
            return false;
        }
        final PsiType receiverType = call.getReceiverType();
        if (receiverType != null) {
            return ParchmentLintSupport.isTypeAssignableTo(receiverType, PARCHMENT_SCOPE_TYPES);
        }
        final UExpression receiver = call.getReceiver();
        if (receiver != null && receiver.getExpressionType() != null) {
            return ParchmentLintSupport.isTypeAssignableTo(
                    receiver.getExpressionType(), PARCHMENT_SCOPE_TYPES);
        }
        final PsiMethod resolved = call.resolve();
        if (resolved != null) {
            final PsiClass owner = resolved.getContainingClass();
            if (owner != null) {
                final String qualified = owner.getQualifiedName();
                final String simple = owner.getName();
                if (PARCHMENT_SCOPE_TYPES.contains(qualified)
                        || PARCHMENT_SCOPE_TYPES.contains(simple)) {
                    return true;
                }
            }
            // Kotlin extension functions (e.g., ParchmentPatternScope.items / itemsIndexed) pass
            // the receiver scope as the first JVM parameter.
            final PsiParameter[] params = resolved.getParameterList().getParameters();
            if (params.length > 0) {
                return ParchmentLintSupport.isTypeAssignableTo(
                        params[0].getType(), PARCHMENT_SCOPE_TYPES);
            }
            return false;
        }
        // Unresolved fallback: check whether the immediate enclosing lambda belongs to a
        // LazyParchment* host.
        UElement current = call.getUastParent();
        while (current != null) {
            if (current instanceof ULambdaExpression) {
                final UCallExpression enclosingCall =
                        ParchmentLintSupport.enclosingCallForLambda((ULambdaExpression) current);
                if (enclosingCall != null) {
                    final String hostName = ParchmentLintSupport.callName(enclosingCall);
                    return hostName != null
                            && ParchmentLintSupport.NATIVE_LAZY_HOSTS.contains(hostName);
                }
                return false;
            }
            current = current.getUastParent();
        }
        return false;
    }

    private static boolean hasNonNullKeyArgument(final UCallExpression call) {
        // 1. Inspect Kotlin caller source PSI named arguments directly (survives K2 UAST
        // unwrapping and compiled .class dependencies with synthetic p0/p1 parameter names).
        final KtExpression ktKey =
                ParchmentLintSupport.findKotlinNamedArgumentExpression(call, "key");
        if (ktKey != null) {
            return !ParchmentLintSupport.isKotlinNullLiteral(ktKey);
        }

        // 2. Inspect UAST UNamedExpression wrappers when present.
        final List<UExpression> args = call.getValueArguments();
        for (int i = 0; i < args.size(); i++) {
            final UExpression arg = args.get(i);
            if (arg instanceof UNamedExpression
                    && "key".equals(((UNamedExpression) arg).getName())) {
                return !isNullLiteral(ParchmentLintSupport.unwrapArgument(arg));
            }
        }

        // 3. Inspect resolved method parameters (by source name, or by compiled JVM slot).
        final PsiMethod resolved = call.resolve();
        if (resolved != null) {
            final PsiParameter[] params = resolved.getParameterList().getParameters();
            for (int i = 0; i < params.length; i++) {
                if ("key".equals(params[i].getName())) {
                    final UExpression mapped = call.getArgumentForParameter(i);
                    return mapped != null
                            && !isNullLiteral(ParchmentLintSupport.unwrapArgument(mapped));
                }
            }
            if (ParchmentLintSupport.isCompiledPsi(resolved)) {
                final int keySlot = compiledKeyParameterSlot(params);
                if (keySlot >= 0) {
                    final UExpression mapped = call.getArgumentForParameter(keySlot);
                    return mapped != null
                            && !isNullLiteral(ParchmentLintSupport.unwrapArgument(mapped));
                }
            }
            return false;
        }

        // 4. Unresolved positional fallback: items(countOrList, key, itemContent) has >= 3 args.
        if (args.size() >= 3
                && !(args.get(1) instanceof UNamedExpression)
                && ParchmentLintSupport.kotlinArgumentName(call, args.get(1)) == null) {
            return !isNullLiteral(ParchmentLintSupport.unwrapArgument(args.get(1)));
        }
        return false;
    }

    private static int compiledKeyParameterSlot(final PsiParameter[] params) {
        // Member items(count, key, contentType, itemContent) -> slot 1.
        // Static extension items($this$scope, list, key, contentType, itemContent) -> slot 2.
        final boolean isExtension =
                params.length >= 4
                        && ParchmentLintSupport.isTypeAssignableTo(
                                params[0].getType(), PARCHMENT_SCOPE_TYPES);
        final int slot = isExtension ? 2 : 1;
        if (slot >= params.length - 1) {
            return -1;
        }
        final String canonicalType = params[slot].getType().getCanonicalText();
        return canonicalType.startsWith("kotlin.jvm.functions.Function") ? slot : -1;
    }

    private static boolean isNullLiteral(final UExpression expr) {
        return expr instanceof ULiteralExpression && ((ULiteralExpression) expr).isNull();
    }

    private static ULambdaExpression findItemContentLambda(final UCallExpression call) {
        final List<UExpression> args = call.getValueArguments();
        for (int i = 0; i < args.size(); i++) {
            final UExpression arg = args.get(i);
            final String paramName = ParchmentLintSupport.parameterNameForArgument(call, arg);
            if ("itemContent".equals(paramName) || "content".equals(paramName)) {
                final UExpression unwrapped = ParchmentLintSupport.unwrapArgument(arg);
                if (unwrapped instanceof ULambdaExpression) {
                    return (ULambdaExpression) unwrapped;
                }
            }
        }
        for (int i = args.size() - 1; i >= 0; i--) {
            final UExpression unwrapped = ParchmentLintSupport.unwrapArgument(args.get(i));
            if (unwrapped instanceof ULambdaExpression) {
                return (ULambdaExpression) unwrapped;
            }
        }
        return null;
    }

    private static final class AnimateItemFinder extends AbstractUastVisitor {
        private boolean mFound;

        boolean isFound() {
            return mFound;
        }

        @Override
        public boolean visitCallExpression(final UCallExpression node) {
            if (mFound) {
                return true;
            }
            final String name = ParchmentLintSupport.callName(node);
            if ("animateItem".equals(name)) {
                mFound = true;
                return true;
            }
            if (name != null && NESTED_LAZY_BOUNDARIES.contains(name)) {
                return true;
            }
            return false;
        }
    }

    private static final class MissingStableKeyHandler extends UElementHandler {
        private final JavaContext mContext;

        MissingStableKeyHandler(final JavaContext context) {
            mContext = context;
        }

        @Override
        public void visitCallExpression(final UCallExpression node) {
            if (!isParchmentLazyItemsCall(node)) {
                return;
            }
            if (hasNonNullKeyArgument(node)) {
                return;
            }
            final ULambdaExpression contentLambda = findItemContentLambda(node);
            if (contentLambda == null || contentLambda.getBody() == null) {
                return;
            }
            final AnimateItemFinder finder = new AnimateItemFinder();
            contentLambda.getBody().accept(finder);
            if (finder.isFound()) {
                final String name = ParchmentLintSupport.callName(node);
                mContext.report(
                        ISSUE,
                        node,
                        mContext.getLocation(node),
                        "Pass a stable key = { ... } to "
                                + name
                                + "(...) when using Modifier.animateItem(...) inside the item"
                                + " content lambda.");
            }
        }
    }
}
