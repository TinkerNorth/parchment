// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import com.intellij.psi.PsiElement;
import com.intellij.psi.util.PsiTreeUtil;
import java.util.List;
import mobi.parchment.lint.SinkOriginResolver.UastMemberTarget;
import org.jetbrains.uast.UBinaryExpression;
import org.jetbrains.uast.UCallExpression;
import org.jetbrains.uast.UElement;
import org.jetbrains.uast.UExpression;
import org.jetbrains.uast.ULambdaExpression;
import org.jetbrains.uast.UParameter;
import org.jetbrains.uast.UQualifiedReferenceExpression;
import org.jetbrains.uast.UReferenceExpression;
import org.jetbrains.uast.UThisExpression;
import org.jetbrains.uast.UastBinaryOperator;

/**
 * UAST expression, null-guard, lambda-parameter, and tree-identity helpers shared by {@link
 * SinkLifecycleVisitor} and {@link SinkLifecycleAnalyzer}.
 */
final class SinkExpressionSupport {

    private SinkExpressionSupport() {}

    static boolean isTrackedExpression(final UExpression rawExpr, final SinkAnalysisState state) {
        if (rawExpr == null) {
            return false;
        }
        final UExpression expr = UastCallAndSetterResolver.unwrapReceiver(rawExpr);
        if (expr == null) {
            return false;
        }
        if (expr instanceof UThisExpression) {
            return state.isCurrentImplicitReceiverTracked();
        }
        if (expr instanceof UReferenceExpression
                && state.isActiveLambdaParamName(
                        UastComposeAndSymbolSupport.simpleReferenceName(expr))) {
            return true;
        }
        return state.matchesAnyTracked(SinkOriginResolver.resolveExpressionTarget(expr));
    }

    static boolean isPreservingTrackedExpression(
            final UExpression rawExpr, final SinkAnalysisState state) {
        if (isTrackedExpression(rawExpr, state)) {
            return true;
        }
        final UExpression unwrapped = UastCallAndSetterResolver.unwrapReceiver(rawExpr);
        if (unwrapped instanceof UQualifiedReferenceExpression) {
            final UQualifiedReferenceExpression qualified =
                    (UQualifiedReferenceExpression) unwrapped;
            if (SinkOriginResolver.isReceiverPreservingScopeCall(qualified.getSelector())) {
                return isPreservingTrackedExpression(qualified.getReceiver(), state);
            }
        }
        if (unwrapped instanceof UCallExpression
                && SinkOriginResolver.isReceiverPreservingScopeCall(unwrapped)) {
            return isPreservingTrackedExpression(
                    UastCallAndSetterResolver.explicitReceiver((UCallExpression) unwrapped), state);
        }
        return false;
    }

    static int classifyNullGuard(final UExpression rawCondition, final SinkAnalysisState state) {
        if (rawCondition == null || state.flow != SinkAnalysisState.FLOW_OPEN) {
            return SinkAnalysisState.GUARD_NONE;
        }
        final UExpression cond = UastCallAndSetterResolver.unwrapParentheses(rawCondition);
        if (!(cond instanceof UBinaryExpression)) {
            return SinkAnalysisState.GUARD_NONE;
        }
        final UBinaryExpression binary = (UBinaryExpression) cond;
        final UastBinaryOperator op = binary.getOperator();
        final boolean isNotEq =
                UastBinaryOperator.NOT_EQUALS.equals(op)
                        || UastBinaryOperator.IDENTITY_NOT_EQUALS.equals(op);
        final boolean isEq =
                UastBinaryOperator.EQUALS.equals(op)
                        || UastBinaryOperator.IDENTITY_EQUALS.equals(op);
        if (!isNotEq && !isEq) {
            return SinkAnalysisState.GUARD_NONE;
        }
        final UExpression left =
                UastCallAndSetterResolver.unwrapParentheses(binary.getLeftOperand());
        final UExpression right =
                UastCallAndSetterResolver.unwrapParentheses(binary.getRightOperand());
        final boolean targetMatches =
                (UastCallAndSetterResolver.isNullLiteral(left) && isTrackedExpression(right, state))
                        || (UastCallAndSetterResolver.isNullLiteral(right)
                                && isTrackedExpression(left, state));
        if (!targetMatches) {
            return SinkAnalysisState.GUARD_NONE;
        }
        return isNotEq
                ? SinkAnalysisState.GUARD_NON_NULL_IN_THEN
                : SinkAnalysisState.GUARD_NULL_IN_THEN;
    }

    static boolean sameUastElement(final UElement a, final UElement b) {
        if (a == b) {
            return true;
        }
        if (a == null || b == null) {
            return false;
        }
        final PsiElement aSrc = a.getSourcePsi();
        if (aSrc != null && aSrc == b.getSourcePsi()) {
            return true;
        }
        final PsiElement aJava = a.getJavaPsi();
        return aJava != null && aJava == b.getJavaPsi();
    }

    static boolean containsElement(final UElement subtree, final UElement target) {
        if (subtree == null || target == null) {
            return false;
        }
        if (subtree.getSourcePsi() != null
                && target.getSourcePsi() != null
                && PsiTreeUtil.isAncestor(subtree.getSourcePsi(), target.getSourcePsi(), false)) {
            return true;
        }
        if (subtree.getJavaPsi() != null
                && target.getJavaPsi() != null
                && PsiTreeUtil.isAncestor(subtree.getJavaPsi(), target.getJavaPsi(), false)) {
            return true;
        }
        UElement current = target;
        while (current != null) {
            if (sameUastElement(current, subtree)) {
                return true;
            }
            current = current.getUastParent();
        }
        return false;
    }

    static ULambdaExpression findLambdaArg(final UCallExpression call) {
        final List<UExpression> args = call.getValueArguments();
        for (int i = args.size() - 1; i >= 0; i--) {
            final UExpression unwrapped = UastCallAndSetterResolver.unwrapArgument(args.get(i));
            if (unwrapped instanceof ULambdaExpression) {
                return (ULambdaExpression) unwrapped;
            }
        }
        return null;
    }

    static String singleLambdaParamName(final ULambdaExpression lambda) {
        final List<UParameter> params = lambda.getValueParameters();
        if (params.isEmpty()) {
            return "it";
        }
        if (params.size() == 1) {
            final String name = params.get(0).getName();
            return name != null ? name : "";
        }
        return "";
    }

    static UastMemberTarget explicitSingleLambdaParamTarget(final ULambdaExpression lambda) {
        final List<UParameter> params = lambda.getValueParameters();
        return params.size() == 1
                ? SinkOriginResolver.resolveVariableTarget(params.get(0))
                : UastMemberTarget.NONE;
    }
}
