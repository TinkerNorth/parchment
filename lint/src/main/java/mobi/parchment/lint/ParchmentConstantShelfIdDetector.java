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
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiType;
import com.intellij.psi.PsiTypes;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.jetbrains.uast.UCallExpression;
import org.jetbrains.uast.UElement;
import org.jetbrains.uast.UExpression;
import org.jetbrains.uast.ULambdaExpression;
import org.jetbrains.uast.ULiteralExpression;
import org.jetbrains.uast.ULoopExpression;
import org.jetbrains.uast.UMethod;
import org.jetbrains.uast.UNamedExpression;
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

    private static final Set<String> SHELF_STORE_TYPES =
            Collections.unmodifiableSet(
                    new HashSet<String>(
                            Arrays.asList(
                                    "mobi.parchment.widget.adapterview.ShelfStateStore",
                                    "ShelfStateStore")));

    private static final Set<String> ADAPTER_BIND_METHODS =
            Collections.unmodifiableSet(
                    new HashSet<String>(Arrays.asList("getView", "onBindViewHolder")));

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
                        ParchmentLintSupport.enclosingCallForLambda((ULambdaExpression) current);
                if (enclosingCall != null) {
                    final String enclosingName = ParchmentLintSupport.callName(enclosingCall);
                    if (enclosingName != null
                            && ParchmentLintSupport.REPEATING_LAMBDA_METHODS.contains(
                                    enclosingName)) {
                        return true;
                    }
                }
            }
            current = current.getUastParent();
        }
        return false;
    }

    private static boolean isInsideAdapterBindMethod(final UElement node) {
        final UMethod enclosing = ParchmentLintSupport.enclosingMethod(node);
        return enclosing != null && ADAPTER_BIND_METHODS.contains(enclosing.getName());
    }

    private static boolean isShelfStateStoreBindCall(final UCallExpression call) {
        if (!"bind".equals(ParchmentLintSupport.callName(call))) {
            return false;
        }
        final PsiMethod resolved = call.resolve();
        if (resolved != null) {
            final PsiClass owner = resolved.getContainingClass();
            if (owner != null) {
                final String qualified = owner.getQualifiedName();
                final String simple = owner.getName();
                return SHELF_STORE_TYPES.contains(qualified) || SHELF_STORE_TYPES.contains(simple);
            }
        }
        final PsiType receiverType = call.getReceiverType();
        if (receiverType != null
                && ParchmentLintSupport.isTypeAssignableTo(receiverType, SHELF_STORE_TYPES)) {
            return true;
        }
        final UExpression receiver = call.getReceiver();
        if (receiver != null) {
            final PsiType exprType = receiver.getExpressionType();
            return exprType != null
                    && ParchmentLintSupport.isTypeAssignableTo(exprType, SHELF_STORE_TYPES);
        }
        return false;
    }

    private static UExpression findComposeHostIdArgument(final UCallExpression call) {
        final List<UExpression> args = call.getValueArguments();
        boolean sawNamedArg = false;
        for (int i = 0; i < args.size(); i++) {
            final UExpression arg = args.get(i);
            if (arg instanceof UNamedExpression
                    || ParchmentLintSupport.kotlinArgumentName(call, arg) != null) {
                sawNamedArg = true;
            }
            final String paramName = ParchmentLintSupport.parameterNameForArgument(call, arg);
            if (paramName != null && ParchmentLintSupport.ID_PARAMETER_NAMES.contains(paramName)) {
                return ParchmentLintSupport.unwrapArgument(arg);
            }
        }
        if (sawNamedArg || args.isEmpty()) {
            return null;
        }
        final PsiMethod resolved = call.resolve();
        if (resolved != null) {
            // Compiled Kotlin AARs omit source parameter names in JVM bytecode (p0, p1, ...);
            // Parchment bridge hosts take a leading Long host ID in slot 0.
            if (ParchmentLintSupport.isCompiledPsi(resolved)) {
                final PsiParameter[] params = resolved.getParameterList().getParameters();
                if (params.length > 0 && isLongType(params[0].getType())) {
                    return ParchmentLintSupport.unwrapArgument(args.get(0));
                }
            }
            return null;
        }
        return ParchmentLintSupport.unwrapArgument(args.get(0));
    }

    private static boolean isLongType(final PsiType type) {
        return PsiTypes.longType().equals(type) || "java.lang.Long".equals(type.getCanonicalText());
    }

    private static UExpression findShelfBindKeyArgument(final UCallExpression call) {
        final List<UExpression> args = call.getValueArguments();
        boolean sawNamedArg = false;
        for (int i = 0; i < args.size(); i++) {
            final UExpression arg = args.get(i);
            if (arg instanceof UNamedExpression
                    || ParchmentLintSupport.kotlinArgumentName(call, arg) != null) {
                sawNamedArg = true;
            }
            final String paramName = ParchmentLintSupport.parameterNameForArgument(call, arg);
            if ("key".equals(paramName)
                    || (paramName != null
                            && ParchmentLintSupport.ID_PARAMETER_NAMES.contains(paramName))) {
                return ParchmentLintSupport.unwrapArgument(arg);
            }
        }
        if (sawNamedArg || args.size() < 3) {
            return null;
        }
        // ShelfStateStore.bind(long key, AbstractAdapterView shelf, A adapter[, boolean])
        return ParchmentLintSupport.unwrapArgument(args.get(0));
    }

    private static boolean isConstantNumericLiteral(
            final JavaContext context, final UExpression expression) {
        final UExpression unwrapped = ParchmentLintSupport.unwrapArgument(expression);
        if (unwrapped instanceof ULiteralExpression) {
            return ((ULiteralExpression) unwrapped).getValue() instanceof Number;
        }
        if (unwrapped instanceof UUnaryExpression) {
            final UExpression operand =
                    ParchmentLintSupport.unwrapArgument(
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
            if (name == null) {
                return;
            }
            if (ParchmentLintSupport.COMPOSE_BRIDGE_HOSTS.contains(name)) {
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
