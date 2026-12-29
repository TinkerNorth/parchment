// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import com.android.tools.lint.client.api.UElementHandler;
import com.android.tools.lint.detector.api.Category;
import com.android.tools.lint.detector.api.ConstantEvaluator;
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
import org.jetbrains.uast.ULambdaExpression;
import org.jetbrains.uast.ULiteralExpression;
import org.jetbrains.uast.ULoopExpression;
import org.jetbrains.uast.UMethod;
import org.jetbrains.uast.UUnaryExpression;

/**
 * Flags constant literal host IDs ({@code shelfId}, {@code listId}, {@code gridId}, {@code
 * carouselId}, {@code pairId}) passed to {@code Parchment*} hosts inside loops, repeating {@code
 * items { ... }} / pager lambdas, or {@code ShelfStateStore.bind(...)} inside {@code getView} /
 * {@code onBindViewHolder}, which collide in {@code ShelfStateStore}.
 */
public final class ParchmentConstantShelfIdDetector extends Detector implements SourceCodeScanner {

    public static final Issue ISSUE =
            Issue.create(
                    "ParchmentConstantShelfId",
                    "Constant Parchment host ID used inside a loop, pager, or adapter bind method",
                    "Passing a constant literal shelfId, listId, gridId, carouselId, pairId, or"
                            + " ShelfStateStore.bind key inside a loop, items { ... } / pager"
                            + " lambda, getView, or onBindViewHolder causes every sibling host to"
                            + " overwrite the same ShelfStateStore slot. Pass a stable per-item"
                            + " ID instead.",
                    Category.CORRECTNESS,
                    8,
                    Severity.ERROR,
                    new Implementation(
                            ParchmentConstantShelfIdDetector.class, Scope.JAVA_FILE_SCOPE));

    @Override
    public List<Class<? extends UElement>> getApplicableUastTypes() {
        return Collections.<Class<? extends UElement>>singletonList(UCallExpression.class);
    }

    @Override
    public UElementHandler createUastHandler(final JavaContext context) {
        return new ConstantShelfIdHandler(context);
    }

    private static boolean isInsideLoopOrRepeatingLambda(final UElement node) {
        UElement current = node.getUastParent();
        while (current != null) {
            if (current instanceof ULoopExpression) {
                return true;
            }
            if (current instanceof ULambdaExpression) {
                final UCallExpression enclosingCall =
                        UastCallAndSetterResolver.enclosingCallForLambda(
                                (ULambdaExpression) current);
                if (UastComposeAndSymbolSupport.isRepeatingLambdaCall(enclosingCall)) {
                    return true;
                }
            }
            current = current.getUastParent();
        }
        return false;
    }

    private static boolean isInsideAdapterBindMethod(final UElement node) {
        final UMethod enclosing = UastComposeAndSymbolSupport.enclosingMethod(node);
        return enclosing != null
                && ParchmentSymbolCatalog.ADAPTER_BIND_METHODS.contains(enclosing.getName());
    }

    private static boolean isShelfStateStoreBindCall(final UCallExpression call) {
        if (!"bind".equals(UastCallAndSetterResolver.callName(call))) {
            return false;
        }
        final PsiMethod resolved = call.resolve();
        if (resolved != null) {
            final PsiClass owner = resolved.getContainingClass();
            if (owner != null) {
                final String qualified = owner.getQualifiedName();
                final String simple = owner.getName();
                return ParchmentSymbolCatalog.SHELF_STORE_TYPES.contains(qualified)
                        || ParchmentSymbolCatalog.SHELF_STORE_TYPES.contains(simple);
            }
        }
        final PsiType receiverType = call.getReceiverType();
        if (receiverType != null
                && UastComposeAndSymbolSupport.isTypeAssignableTo(
                        receiverType, ParchmentSymbolCatalog.SHELF_STORE_TYPES)) {
            return true;
        }
        final UExpression receiver = UastCallAndSetterResolver.explicitReceiver(call);
        if (receiver != null) {
            final PsiType exprType = receiver.getExpressionType();
            return exprType != null
                    && UastComposeAndSymbolSupport.isTypeAssignableTo(
                            exprType, ParchmentSymbolCatalog.SHELF_STORE_TYPES);
        }
        return false;
    }

    private static UExpression findComposeHostIdArgument(final UCallExpression call) {
        // Parchment bridge hosts take a leading Long host ID in positional slot 0. Resolving via
        // positional prefix handles mixed positional+named calls against compiled Kotlin AARs
        // (e.g., ParchmentShelf(1L, adapter, state, modifier = Modifier)) whose JVM param 0 is p0.
        return UastCallAndSetterResolver.findNamedOrPositionalArgument(
                call, ParchmentSymbolCatalog.ID_PARAMETER_NAMES, 0, true, 1);
    }

    private static UExpression findShelfBindKeyArgument(final UCallExpression call) {
        // ShelfStateStore.bind(long key, AbstractAdapterView shelf, A adapter[, boolean])
        return UastCallAndSetterResolver.findNamedOrPositionalArgument(
                call, ParchmentSymbolCatalog.SHELF_BIND_KEY_PARAMETER_NAMES, 0, true, 3);
    }

    private static boolean isConstantNumericLiteral(
            final JavaContext context, final UExpression expression) {
        final UExpression unwrapped = UastCallAndSetterResolver.unwrapArgument(expression);
        if (unwrapped instanceof ULiteralExpression) {
            return ((ULiteralExpression) unwrapped).getValue() instanceof Number;
        }
        if (unwrapped instanceof UUnaryExpression) {
            final UExpression operand =
                    UastCallAndSetterResolver.unwrapArgument(
                            ((UUnaryExpression) unwrapped).getOperand());
            if (operand instanceof ULiteralExpression) {
                return ((ULiteralExpression) operand).getValue() instanceof Number;
            }
        }
        final Object evaluated = ConstantEvaluator.evaluate(context, unwrapped);
        return evaluated instanceof Number;
    }

    private static final class ConstantShelfIdHandler extends UElementHandler {
        private final JavaContext mContext;

        ConstantShelfIdHandler(final JavaContext context) {
            mContext = context;
        }

        @Override
        public void visitCallExpression(final UCallExpression node) {
            final String name = UastCallAndSetterResolver.callName(node);
            if (name == null) {
                return;
            }
            if (ParchmentSymbolCatalog.COMPOSE_BRIDGE_HOSTS.contains(name)) {
                if (!isInsideLoopOrRepeatingLambda(node)) {
                    return;
                }
                final UExpression idArg = findComposeHostIdArgument(node);
                if (idArg != null && isConstantNumericLiteral(mContext, idArg)) {
                    mContext.report(
                            ISSUE,
                            idArg,
                            mContext.getLocation(idArg),
                            "Do not pass a constant ID to "
                                    + name
                                    + " inside a loop, pager, or repeating items lambda; use a"
                                    + " unique stable ID per instance.");
                }
                return;
            }
            if (isShelfStateStoreBindCall(node)) {
                if (!isInsideAdapterBindMethod(node) && !isInsideLoopOrRepeatingLambda(node)) {
                    return;
                }
                final UExpression keyArg = findShelfBindKeyArgument(node);
                if (keyArg != null && isConstantNumericLiteral(mContext, keyArg)) {
                    mContext.report(
                            ISSUE,
                            keyArg,
                            mContext.getLocation(keyArg),
                            "Do not pass a constant key to ShelfStateStore.bind(...) inside"
                                    + " getView, onBindViewHolder, or a loop; pass a stable"
                                    + " per-item key instead.");
                }
            }
        }
    }
}
