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
import com.intellij.psi.PsiType;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.jetbrains.uast.UCallExpression;
import org.jetbrains.uast.UElement;
import org.jetbrains.uast.UExpression;
import org.jetbrains.uast.UastCallKind;

/**
 * Warns when {@code ParchmentState}, {@code ShelfStateStore}, {@code ParchmentSelectionState},
 * {@code ParchmentPattern}, {@code ParchmentViewabilityTracker}, a {@code Parchment*State}, or a
 * {@code Parchment*Controller} is constructed directly inside a {@code @Composable} function
 * outside {@code remember} / {@code rememberSaveable}.
 */
public final class ParchmentUnrememberedStateDetector extends Detector
        implements SourceCodeScanner {

    public static final Issue ISSUE =
            Issue.create(
                    "ParchmentUnrememberedState",
                    "Parchment state, pattern, tracker, or controller allocated without remember in"
                            + " Composable",
                    "Constructing ParchmentState, ShelfStateStore, ParchmentSelectionState,"
                            + " ParchmentPattern, ParchmentCardDeckState, ParchmentAccordionState,"
                            + " ParchmentBackReturnState, ParchmentChromeScrollState,"
                            + " ParchmentCrossCollectionDragState, ParchmentItemGestureState,"
                            + " ParchmentPinchZoomState, ParchmentPlaybackFocusState,"
                            + " ParchmentViewabilityTracker, or a Parchment*Controller directly"
                            + " inside a @Composable function resets scroll, deck, gesture,"
                            + " zoom, viewability, or selection state or rebuilds pattern geometry"
                            + " on every recomposition. Use the matching rememberParchment*()"
                            + " helper, rememberShelfStateStore(), or wrap the allocation in"
                            + " remember { ... } / rememberSaveable { ... }.",
                    Category.PERFORMANCE,
                    7,
                    Severity.WARNING,
                    new Implementation(
                            ParchmentUnrememberedStateDetector.class, Scope.JAVA_FILE_SCOPE));

    private static final Set<String> TRACKED_STATE_TYPES =
            Collections.unmodifiableSet(
                    new HashSet<String>(
                            Arrays.asList(
                                    "mobi.parchment.compose.lazy.ParchmentState",
                                    "mobi.parchment.widget.adapterview.ShelfStateStore",
                                    "mobi.parchment.compose.lazy.ParchmentSelectionState",
                                    "mobi.parchment.compose.lazy.ParchmentPattern",
                                    "mobi.parchment.compose.lazy.ParchmentCardDeckState",
                                    "mobi.parchment.compose.lazy.ParchmentAccordionState",
                                    "mobi.parchment.compose.lazy.ParchmentBackReturnState",
                                    "mobi.parchment.compose.lazy.ParchmentChromeScrollState",
                                    "mobi.parchment.compose.lazy.ParchmentCrossCollectionDragState",
                                    "mobi.parchment.compose.lazy.ParchmentItemGestureState",
                                    "mobi.parchment.compose.lazy.ParchmentPinchZoomState",
                                    "mobi.parchment.compose.lazy.ParchmentPlaybackFocusState",
                                    "mobi.parchment.compose.lazy.ParchmentViewabilityTracker",
                                    "mobi.parchment.compose.lazy.ParchmentAutoPlayController",
                                    "mobi.parchment.compose.lazy.ParchmentHapticDetentController",
                                    "mobi.parchment.compose.ParchmentHostController",
                                    "mobi.parchment.compose.ParchmentListController",
                                    "mobi.parchment.compose.ParchmentShelfController",
                                    "mobi.parchment.compose.ParchmentGridController",
                                    "mobi.parchment.compose.ParchmentPatternGridController",
                                    "mobi.parchment.compose.ParchmentMasonryGridController",
                                    "mobi.parchment.compose.ParchmentJustifiedGridController",
                                    "mobi.parchment.compose.ParchmentCarouselController",
                                    "mobi.parchment.compose.ParchmentParallaxController",
                                    "ParchmentState",
                                    "ShelfStateStore",
                                    "ParchmentSelectionState",
                                    "ParchmentPattern",
                                    "ParchmentCardDeckState",
                                    "ParchmentAccordionState",
                                    "ParchmentBackReturnState",
                                    "ParchmentChromeScrollState",
                                    "ParchmentCrossCollectionDragState",
                                    "ParchmentItemGestureState",
                                    "ParchmentPinchZoomState",
                                    "ParchmentPlaybackFocusState",
                                    "ParchmentViewabilityTracker",
                                    "ParchmentAutoPlayController",
                                    "ParchmentHapticDetentController",
                                    "ParchmentHostController",
                                    "ParchmentListController",
                                    "ParchmentShelfController",
                                    "ParchmentGridController",
                                    "ParchmentPatternGridController",
                                    "ParchmentMasonryGridController",
                                    "ParchmentJustifiedGridController",
                                    "ParchmentCarouselController",
                                    "ParchmentParallaxController")));

    private static final Set<String> PATTERN_FACTORY_METHODS =
            Collections.unmodifiableSet(
                    new HashSet<String>(Arrays.asList("vertical", "horizontal", "groups")));

    private static final Set<String> PATTERN_TYPES =
            Collections.unmodifiableSet(
                    new HashSet<String>(
                            Arrays.asList(
                                    "mobi.parchment.compose.lazy.ParchmentPattern",
                                    "ParchmentPattern")));

    @Override
    public List<Class<? extends UElement>> getApplicableUastTypes() {
        return Collections.<Class<? extends UElement>>singletonList(UCallExpression.class);
    }

    @Override
    public UElementHandler createUastHandler(final JavaContext context) {
        return new UnrememberedStateHandler(context);
    }

    private static String matchedAllocationName(final UCallExpression call) {
        final String name = ParchmentLintSupport.callName(call);
        if (name == null || "super".equals(name) || "this".equals(name)) {
            return null;
        }
        if ("parchmentPattern".equals(name)) {
            final PsiType returnType = call.getReturnType();
            if (returnType == null
                    || ParchmentLintSupport.isTypeAssignableTo(returnType, PATTERN_TYPES)) {
                return "ParchmentPattern";
            }
            return null;
        }
        if (PATTERN_FACTORY_METHODS.contains(name) && isParchmentPatternFactory(call)) {
            return "ParchmentPattern";
        }
        if (!isConstructorOrFactoryAllocation(call, name)) {
            return null;
        }
        final PsiType returnType = call.getReturnType();
        if (returnType != null
                && ParchmentLintSupport.isTypeAssignableTo(returnType, TRACKED_STATE_TYPES)) {
            return name;
        }
        if (TRACKED_STATE_TYPES.contains(name) || isParchmentControllerName(name)) {
            return name;
        }
        return null;
    }

    private static boolean isConstructorOrFactoryAllocation(
            final UCallExpression call, final String name) {
        if (UastCallKind.CONSTRUCTOR_CALL.equals(call.getKind())) {
            return true;
        }
        final PsiMethod resolved = call.resolve();
        if (resolved != null) {
            return resolved.isConstructor();
        }
        return !name.isEmpty() && Character.isUpperCase(name.charAt(0));
    }

    private static boolean isParchmentControllerName(final String name) {
        return name.startsWith("Parchment") && name.endsWith("Controller");
    }

    private static boolean isParchmentPatternFactory(final UCallExpression call) {
        final PsiType returnType = call.getReturnType();
        if (returnType != null
                && ParchmentLintSupport.isTypeAssignableTo(returnType, PATTERN_TYPES)) {
            return true;
        }
        final PsiMethod resolved = call.resolve();
        if (resolved != null) {
            final PsiClass owner = resolved.getContainingClass();
            if (owner != null) {
                final String qualified = owner.getQualifiedName();
                if (qualified != null && qualified.contains("ParchmentPattern")) {
                    return true;
                }
            }
        }
        final UExpression receiver = call.getReceiver();
        if (receiver != null) {
            final String text = receiver.asSourceString();
            return "ParchmentPattern".equals(text)
                    || "mobi.parchment.compose.lazy.ParchmentPattern".equals(text);
        }
        return false;
    }

    private static final class UnrememberedStateHandler extends UElementHandler {
        private final JavaContext mContext;

        UnrememberedStateHandler(final JavaContext context) {
            mContext = context;
        }

        @Override
        public void visitCallExpression(final UCallExpression node) {
            final String allocated = matchedAllocationName(node);
            if (allocated == null) {
                return;
            }
            if (!ParchmentLintSupport.isInsideComposable(node)) {
                return;
            }
            mContext.report(
                    ISSUE,
                    node,
                    mContext.getLocation(node),
                    "Do not construct "
                            + allocated
                            + " directly inside a @Composable without remember /"
                            + " rememberSaveable.");
        }
    }
}
