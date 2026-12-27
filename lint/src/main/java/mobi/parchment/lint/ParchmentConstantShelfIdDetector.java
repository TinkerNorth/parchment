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
import java.util.Collections;
import java.util.List;
import org.jetbrains.uast.UCallExpression;
import org.jetbrains.uast.UElement;
import org.jetbrains.uast.UExpression;
import org.jetbrains.uast.ULambdaExpression;
import org.jetbrains.uast.ULiteralExpression;
import org.jetbrains.uast.ULoopExpression;
import org.jetbrains.uast.UNamedExpression;
import org.jetbrains.uast.UUnaryExpression;

/**
 * Flags constant literal host IDs ({@code shelfId}, {@code listId}, {@code gridId}, {@code
 * carouselId}, {@code pairId}) passed to {@code Parchment*} hosts inside loops or repeating {@code
 * items { ... }} lambdas, which collide in {@code ShelfStateStore}.
 */
public final class ParchmentConstantShelfIdDetector extends Detector implements SourceCodeScanner {

    public static final Issue ISSUE =
            Issue.create(
                    "ParchmentConstantShelfId",
                    "Constant Parchment host ID used inside a loop or items lambda",
                    "Passing a constant literal shelfId, listId, gridId, carouselId, or pairId"
                            + " inside a loop or items { ... } block causes every sibling host to"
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
                final UElement parent = current.getUastParent();
                if (parent instanceof UCallExpression) {
                    final String enclosingCall =
                            ParchmentLintSupport.callName((UCallExpression) parent);
                    if (enclosingCall != null
                            && ParchmentLintSupport.REPEATING_LAMBDA_METHODS.contains(
                                    enclosingCall)) {
                        return true;
                    }
                }
            }
            current = current.getUastParent();
        }
        return false;
    }

    private static UExpression findIdArgument(final UCallExpression call) {
        final List<UExpression> args = call.getValueArguments();
        for (int i = 0; i < args.size(); i++) {
            final UExpression arg = args.get(i);
            final String paramName = ParchmentLintSupport.parameterNameForArgument(call, arg);
            if (paramName != null && ParchmentLintSupport.ID_PARAMETER_NAMES.contains(paramName)) {
                return arg instanceof UNamedExpression
                        ? ((UNamedExpression) arg).getExpression()
                        : arg;
            }
        }
        return args.isEmpty() ? null : args.get(0);
    }

    private static boolean isConstantNumericLiteral(
            final JavaContext context, final UExpression expression) {
        final UExpression unwrapped = ParchmentLintSupport.unwrapParentheses(expression);
        if (unwrapped instanceof ULiteralExpression) {
            return ((ULiteralExpression) unwrapped).getValue() instanceof Number;
        }
        if (unwrapped instanceof UUnaryExpression) {
            final UExpression operand =
                    ParchmentLintSupport.unwrapParentheses(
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
            final String name = ParchmentLintSupport.callName(node);
            if (name == null || !ParchmentLintSupport.COMPOSE_BRIDGE_HOSTS.contains(name)) {
                return;
            }
            if (!isInsideLoopOrRepeatingLambda(node)) {
                return;
            }
            final UExpression idArg = findIdArgument(node);
            if (idArg != null && isConstantNumericLiteral(mContext, idArg)) {
                mContext.report(
                        ISSUE,
                        idArg,
                        mContext.getLocation(idArg),
                        "Do not pass a constant ID to "
                                + name
                                + " inside a loop or repeating items lambda; use a unique stable"
                                + " ID per instance.");
            }
        }
    }
}
