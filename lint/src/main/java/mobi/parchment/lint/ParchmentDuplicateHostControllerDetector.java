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
import org.jetbrains.uast.UBlockExpression;
import org.jetbrains.uast.UCallExpression;
import org.jetbrains.uast.UClass;
import org.jetbrains.uast.UElement;
import org.jetbrains.uast.UExpression;
import org.jetbrains.uast.UExpressionList;
import org.jetbrains.uast.UIfExpression;
import org.jetbrains.uast.ULambdaExpression;
import org.jetbrains.uast.UMethod;
import org.jetbrains.uast.UReturnExpression;
import org.jetbrains.uast.USwitchClauseExpression;
import org.jetbrains.uast.USwitchClauseExpressionWithBody;
import org.jetbrains.uast.USwitchExpression;
import org.jetbrains.uast.UThrowExpression;
import org.jetbrains.uast.visitor.AbstractUastVisitor;

/**
 * Flags passing the same single-owner Parchment controller, {@code ParchmentState}, or {@code
 * ParchmentCardDeckState} instance to two sibling {@code Parchment*} / {@code LazyParchment*} hosts
 * in the same non-exclusive composition scope.
 *
 * <p>Mutually exclusive branches ({@code if}/{@code else}, {@code when}) and multi-host {@code
 * ShelfStateStore} instances are intentionally allowed.
 */
public final class ParchmentDuplicateHostControllerDetector extends Detector
        implements SourceCodeScanner {

    public static final Issue ISSUE =
            Issue.create(
                    "ParchmentDuplicateHostController",
                    "Single-owner Parchment controller or state shared by sibling hosts",
                    "ParchmentHostController subclasses, ParchmentState, and"
                            + " ParchmentCardDeckState enforce strict single-owner attachment and"
                            + " throw IllegalStateException or corrupt shared gestures when"
                            + " attached to two active hosts simultaneously. Create a dedicated"
                            + " controller or state per sibling host.",
                    Category.CORRECTNESS,
                    9,
                    Severity.ERROR,
                    new Implementation(
                            ParchmentDuplicateHostControllerDetector.class, Scope.JAVA_FILE_SCOPE));

    private static final Set<String> SHARED_STATE_STORE_TYPES =
            Collections.unmodifiableSet(
                    new HashSet<String>(
                            Arrays.asList(
                                    "mobi.parchment.widget.adapterview.ShelfStateStore",
                                    "ShelfStateStore")));

    @Override
    public List<Class<? extends UElement>> getApplicableUastTypes() {
        return Arrays.<Class<? extends UElement>>asList(UMethod.class, ULambdaExpression.class);
    }

    @Override
    public UElementHandler createUastHandler(final JavaContext context) {
        return new DuplicateControllerHandler(context);
    }

    private static boolean isSingleOwnerControllerArg(
            final UCallExpression call, final UExpression rawArg) {
        final UExpression value = ParchmentLintSupport.unwrapArgument(rawArg);
        final PsiType type = value.getExpressionType();
        if (type != null) {
            if (ParchmentLintSupport.isTypeAssignableTo(type, SHARED_STATE_STORE_TYPES)) {
                return false;
            }
            if (ParchmentLintSupport.isTypeAssignableTo(
                    type, ParchmentLintSupport.SINGLE_OWNER_CONTROLLER_TYPES)) {
                return true;
            }
        }
        final String paramName = ParchmentLintSupport.parameterNameForArgument(call, rawArg);
        if ("controller".equals(paramName)) {
            return true;
        }
        if ("state".equals(paramName)) {
            final String hostName = ParchmentLintSupport.callName(call);
            if (hostName != null
                    && (hostName.startsWith("LazyParchment")
                            || hostName.startsWith("LazyHorizontalParchment")
                            || "ParchmentParallaxStage".equals(hostName))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isRepeatingLambda(final ULambdaExpression lambda) {
        final UCallExpression enclosing = ParchmentLintSupport.enclosingCallForLambda(lambda);
        if (enclosing == null) {
            return false;
        }
        final String name = ParchmentLintSupport.callName(enclosing);
        return name != null && ParchmentLintSupport.REPEATING_LAMBDA_METHODS.contains(name);
    }

    private static boolean isDescendableLambda(final ULambdaExpression lambda) {
        if (isRepeatingLambda(lambda)) {
            return false;
        }
        return ParchmentLintSupport.isComposableLambda(lambda)
                || ParchmentLintSupport.isTransparentInlineLambda(lambda);
    }

    private static boolean endsWithReturnOrThrow(final UExpression expr) {
        if (expr == null) {
            return false;
        }
        final UExpression unwrapped = ParchmentLintSupport.unwrapParentheses(expr);
        if (unwrapped instanceof UReturnExpression || unwrapped instanceof UThrowExpression) {
            return true;
        }
        if (unwrapped instanceof UBlockExpression) {
            final List<UExpression> statements = ((UBlockExpression) unwrapped).getExpressions();
            return !statements.isEmpty()
                    && endsWithReturnOrThrow(statements.get(statements.size() - 1));
        }
        if (unwrapped instanceof UExpressionList) {
            final List<UExpression> statements = ((UExpressionList) unwrapped).getExpressions();
            return !statements.isEmpty()
                    && endsWithReturnOrThrow(statements.get(statements.size() - 1));
        }
        return false;
    }

    private static final class DuplicateControllerHandler extends UElementHandler {
        private final JavaContext mContext;

        DuplicateControllerHandler(final JavaContext context) {
            mContext = context;
        }

        @Override
        public void visitMethod(final UMethod node) {
            if (!ParchmentLintSupport.hasComposableAnnotation(node.getUAnnotations())) {
                return;
            }
            final UExpression body = node.getUastBody();
            if (body == null) {
                return;
            }
            body.accept(
                    new ComposableHostScanner(mContext, new HashMap<String, UCallExpression>()));
        }

        @Override
        public void visitLambdaExpression(final ULambdaExpression node) {
            if (!ParchmentLintSupport.isComposableLambda(node)) {
                return;
            }
            // Only scan top-level composable lambdas (such as setContent { ... }) or repeating
            // item lambdas (items { ... }) that outer scanners do not descend into.
            if (ParchmentLintSupport.isInsideComposable(node) && !isRepeatingLambda(node)) {
                return;
            }
            final UExpression body = node.getBody();
            if (body == null) {
                return;
            }
            body.accept(
                    new ComposableHostScanner(mContext, new HashMap<String, UCallExpression>()));
        }
    }

    private static final class ComposableHostScanner extends AbstractUastVisitor {
        private final JavaContext mContext;
        private final Map<String, UCallExpression> mSeenByOwner;

        ComposableHostScanner(
                final JavaContext context, final Map<String, UCallExpression> seenByOwner) {
            mContext = context;
            mSeenByOwner = seenByOwner;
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
        public boolean visitIfExpression(final UIfExpression node) {
            final UExpression condition = node.getCondition();
            if (condition != null) {
                condition.accept(this);
            }
            final UExpression thenExpr = node.getThenExpression();
            final Map<String, UCallExpression> thenMap =
                    new HashMap<String, UCallExpression>(mSeenByOwner);
            if (thenExpr != null) {
                thenExpr.accept(new ComposableHostScanner(mContext, thenMap));
            }
            final UExpression elseExpr = node.getElseExpression();
            final Map<String, UCallExpression> elseMap =
                    new HashMap<String, UCallExpression>(mSeenByOwner);
            if (elseExpr != null) {
                elseExpr.accept(new ComposableHostScanner(mContext, elseMap));
            }
            if (thenExpr != null && !endsWithReturnOrThrow(thenExpr)) {
                mSeenByOwner.putAll(thenMap);
            }
            if (elseExpr != null && !endsWithReturnOrThrow(elseExpr)) {
                mSeenByOwner.putAll(elseMap);
            }
            return true;
        }

        @Override
        public boolean visitSwitchExpression(final USwitchExpression node) {
            final UExpression expr = node.getExpression();
            if (expr != null) {
                expr.accept(this);
            }
            final UExpressionList body = node.getBody();
            if (body != null) {
                final Map<String, UCallExpression> merged =
                        new HashMap<String, UCallExpression>(mSeenByOwner);
                final List<UExpression> clauses = body.getExpressions();
                for (int i = 0; i < clauses.size(); i++) {
                    final UExpression clause = clauses.get(i);
                    if (clause instanceof USwitchClauseExpressionWithBody) {
                        final USwitchClauseExpressionWithBody withBody =
                                (USwitchClauseExpressionWithBody) clause;
                        final List<UExpression> caseValues = withBody.getCaseValues();
                        for (int j = 0; j < caseValues.size(); j++) {
                            caseValues.get(j).accept(this);
                        }
                        final UExpression guard = withBody.getGuard();
                        if (guard != null) {
                            guard.accept(this);
                        }
                        final UExpressionList clauseBody = withBody.getBody();
                        if (clauseBody != null) {
                            final Map<String, UCallExpression> branchMap =
                                    new HashMap<String, UCallExpression>(mSeenByOwner);
                            clauseBody.accept(new ComposableHostScanner(mContext, branchMap));
                            if (!endsWithReturnOrThrow(clauseBody)) {
                                merged.putAll(branchMap);
                            }
                        }
                    } else if (clause instanceof USwitchClauseExpression) {
                        final List<UExpression> caseValues =
                                ((USwitchClauseExpression) clause).getCaseValues();
                        for (int j = 0; j < caseValues.size(); j++) {
                            caseValues.get(j).accept(this);
                        }
                    } else {
                        final Map<String, UCallExpression> branchMap =
                                new HashMap<String, UCallExpression>(mSeenByOwner);
                        clause.accept(new ComposableHostScanner(mContext, branchMap));
                        if (!endsWithReturnOrThrow(clause)) {
                            merged.putAll(branchMap);
                        }
                    }
                }
                mSeenByOwner.putAll(merged);
            }
            return true;
        }

        @Override
        public boolean visitLambdaExpression(final ULambdaExpression node) {
            return !isDescendableLambda(node);
        }

        @Override
        public boolean visitCallExpression(final UCallExpression node) {
            final String hostName = ParchmentLintSupport.callName(node);
            if (hostName == null || !ParchmentLintSupport.ALL_COMPOSE_HOSTS.contains(hostName)) {
                return false;
            }
            final List<UExpression> args = node.getValueArguments();
            for (int i = 0; i < args.size(); i++) {
                final UExpression rawArg = args.get(i);
                if (!isSingleOwnerControllerArg(node, rawArg)) {
                    continue;
                }
                final UExpression value = ParchmentLintSupport.unwrapArgument(rawArg);
                final String key = ParchmentLintSupport.resolveVariableKey(value);
                if (key == null) {
                    continue;
                }
                final UCallExpression previous = mSeenByOwner.get(key);
                if (previous != null && previous != node) {
                    final String displayName = ParchmentLintSupport.simpleReferenceName(value);
                    mContext.report(
                            ISSUE,
                            value,
                            mContext.getLocation(value),
                            "Controller or state '"
                                    + (displayName != null ? displayName : key)
                                    + "' is already attached to a sibling Parchment host in this"
                                    + " block.");
                } else {
                    mSeenByOwner.put(key, node);
                }
            }
            return false;
        }
    }
}
