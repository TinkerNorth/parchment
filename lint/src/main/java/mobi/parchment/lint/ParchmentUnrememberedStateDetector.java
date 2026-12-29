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
import java.util.Collections;
import java.util.List;
import org.jetbrains.uast.UCallExpression;
import org.jetbrains.uast.UElement;
import org.jetbrains.uast.UExpression;
import org.jetbrains.uast.UastCallKind;

/**
 * Warns when {@code ParchmentState}, {@code ShelfStateStore}, {@code ParchmentSelectionState},
 * {@code ParchmentPattern}, {@code StickyHeaderState}, {@code ParchmentViewabilityTracker}, a
 * {@code Parchment*State}, or a {@code Parchment*Controller} is constructed directly inside a
 * {@code @Composable} function outside {@code remember} / {@code rememberSaveable}.
 */
public final class ParchmentUnrememberedStateDetector extends Detector
        implements SourceCodeScanner {

    public static final Issue ISSUE =
            Issue.create(
                    "ParchmentUnrememberedState",
                    "Parchment state, pattern, tracker, or controller allocated without remember in"
                            + " Composable",
                    "Constructing ParchmentState, ShelfStateStore, ParchmentSelectionState,"
                            + " ParchmentPattern, StickyHeaderState, ParchmentSlotDecorationState,"
                            + " ParchmentCardDeckState, ParchmentAccordionState,"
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

    private static final String PATTERN_SIMPLE_NAME =
            ParchmentSymbolCatalog.simpleNameOf(ParchmentSymbolCatalog.PARCHMENT_PATTERN_FQCN);

    @Override
    public List<Class<? extends UElement>> getApplicableUastTypes() {
        return Collections.<Class<? extends UElement>>singletonList(UCallExpression.class);
    }

    @Override
    public UElementHandler createUastHandler(final JavaContext context) {
        return new UnrememberedStateHandler(context);
    }

    private static String matchedAllocationName(final UCallExpression call) {
        final String name = UastCallAndSetterResolver.callName(call);
        if (name == null || "super".equals(name) || "this".equals(name)) {
            return null;
        }
        if ("parchmentPattern".equals(name)) {
            final PsiType returnType = call.getReturnType();
            if (returnType == null
                    || UastComposeAndSymbolSupport.isTypeAssignableTo(
                            returnType, ParchmentSymbolCatalog.PATTERN_TYPES)) {
                return PATTERN_SIMPLE_NAME;
            }
            return null;
        }
        if (ParchmentSymbolCatalog.PATTERN_FACTORY_METHODS.contains(name)
                && isParchmentPatternFactory(call)) {
            return PATTERN_SIMPLE_NAME;
        }
        if (!isConstructorOrFactoryAllocation(call, name)) {
            return null;
        }
        final PsiType returnType = call.getReturnType();
        if (returnType != null
                && UastComposeAndSymbolSupport.isTypeAssignableTo(
                        returnType, ParchmentSymbolCatalog.TRACKED_STATE_TYPES)) {
            return name;
        }
        if (ParchmentSymbolCatalog.TRACKED_STATE_TYPES.contains(name)
                || isParchmentControllerName(name)) {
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
                && UastComposeAndSymbolSupport.isTypeAssignableTo(
                        returnType, ParchmentSymbolCatalog.PATTERN_TYPES)) {
            return true;
        }
        final PsiMethod resolved = call.resolve();
        if (resolved != null) {
            final PsiClass owner = resolved.getContainingClass();
            if (owner != null) {
                final String qualified = owner.getQualifiedName();
                if (qualified != null && qualified.contains(PATTERN_SIMPLE_NAME)) {
                    return true;
                }
            }
        }
        final UExpression receiver = UastCallAndSetterResolver.explicitReceiver(call);
        if (receiver != null) {
            final String text = receiver.asSourceString();
            return ParchmentSymbolCatalog.PATTERN_TYPES.contains(text);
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
            if (!UastComposeAndSymbolSupport.isInsideComposable(node)) {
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
