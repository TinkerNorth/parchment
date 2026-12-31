// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import com.intellij.psi.PsiElement;
import com.intellij.psi.util.PsiTreeUtil;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import mobi.parchment.lint.SinkOriginResolver.SinkCreation;
import mobi.parchment.lint.SinkOriginResolver.UastMemberTarget;
import org.jetbrains.uast.UAnnotated;
import org.jetbrains.uast.UBinaryExpression;
import org.jetbrains.uast.UCallExpression;
import org.jetbrains.uast.UCatchClause;
import org.jetbrains.uast.UClass;
import org.jetbrains.uast.UDoWhileExpression;
import org.jetbrains.uast.UElement;
import org.jetbrains.uast.UExpression;
import org.jetbrains.uast.UExpressionList;
import org.jetbrains.uast.UFile;
import org.jetbrains.uast.UForEachExpression;
import org.jetbrains.uast.UForExpression;
import org.jetbrains.uast.UIfExpression;
import org.jetbrains.uast.ULambdaExpression;
import org.jetbrains.uast.ULocalVariable;
import org.jetbrains.uast.ULoopExpression;
import org.jetbrains.uast.UMethod;
import org.jetbrains.uast.UObjectLiteralExpression;
import org.jetbrains.uast.UParameter;
import org.jetbrains.uast.UQualifiedReferenceExpression;
import org.jetbrains.uast.UReferenceExpression;
import org.jetbrains.uast.UReturnExpression;
import org.jetbrains.uast.USwitchClauseExpression;
import org.jetbrains.uast.USwitchClauseExpressionWithBody;
import org.jetbrains.uast.USwitchExpression;
import org.jetbrains.uast.UThisExpression;
import org.jetbrains.uast.UTryExpression;
import org.jetbrains.uast.UWhileExpression;
import org.jetbrains.uast.UastBinaryOperator;
import org.jetbrains.uast.UastUtils;
import org.jetbrains.uast.visitor.AbstractUastVisitor;

/**
 * Forward, flow-sensitive, branch-aware, and scope-function-aware ownership analyzer for {@code
 * AdpfWorkloadHintSink} instances.
 */
final class SinkLifecycleAnalyzer {

    private static final int FLOW_BEFORE_CREATE = 0;
    private static final int FLOW_OPEN = 1;
    private static final int FLOW_CLOSED = 2;
    private static final int FLOW_ESCAPED = 3;
    private static final int FLOW_LEAKED = 4;

    private static final int GUARD_NONE = 0;
    private static final int GUARD_NON_NULL_IN_THEN = 1;
    private static final int GUARD_NULL_IN_THEN = 2;

    static final class AnalysisState {
        int flow;
        final Set<UastMemberTarget> trackedTargets = new HashSet<UastMemberTarget>();
        final Deque<Boolean> receiverScopeStack = new ArrayDeque<Boolean>();
        final Deque<String> lambdaParamNameStack = new ArrayDeque<String>();
        boolean leakedOnEarlyExit;

        AnalysisState(final int flow) {
            this.flow = flow;
        }

        boolean isBeforeCreate() {
            return flow == FLOW_BEFORE_CREATE;
        }

        boolean isOpen() {
            return flow == FLOW_OPEN;
        }

        AnalysisState copy() {
            final AnalysisState clone = new AnalysisState(flow);
            clone.trackedTargets.addAll(trackedTargets);
            clone.receiverScopeStack.addAll(receiverScopeStack);
            clone.lambdaParamNameStack.addAll(lambdaParamNameStack);
            clone.leakedOnEarlyExit = leakedOnEarlyExit;
            return clone;
        }

        void adopt(final AnalysisState other) {
            flow = other.flow;
            trackedTargets.clear();
            trackedTargets.addAll(other.trackedTargets);
            leakedOnEarlyExit = other.leakedOnEarlyExit;
        }

        boolean matchesAnyTracked(final UastMemberTarget candidate) {
            if (candidate == null || candidate.isNone()) {
                return false;
            }
            for (final UastMemberTarget tracked : trackedTargets) {
                if (tracked.matches(candidate)) {
                    return true;
                }
            }
            return false;
        }

        boolean removeMatching(final UastMemberTarget candidate) {
            if (candidate == null || candidate.isNone()) {
                return false;
            }
            boolean removed = false;
            final List<UastMemberTarget> toRemove = new ArrayList<UastMemberTarget>();
            for (final UastMemberTarget tracked : trackedTargets) {
                if (tracked.matches(candidate)) {
                    toRemove.add(tracked);
                    removed = true;
                }
            }
            trackedTargets.removeAll(toRemove);
            return removed;
        }

        boolean hasFieldLikeHandle() {
            for (final UastMemberTarget tracked : trackedTargets) {
                if (tracked.isFieldLike()) {
                    return true;
                }
            }
            return false;
        }

        boolean isCurrentImplicitReceiverTracked() {
            return !receiverScopeStack.isEmpty() && Boolean.TRUE.equals(receiverScopeStack.peek());
        }

        boolean isActiveLambdaParamName(final String name) {
            return name != null
                    && !name.isEmpty()
                    && !lambdaParamNameStack.isEmpty()
                    && name.equals(lambdaParamNameStack.peek());
        }
    }

    private SinkLifecycleAnalyzer() {}

    static boolean isProperlyHandled(final SinkCreation creation) {
        if (creation.returnedDirectly || creation.closedByResourceSyntax) {
            return true;
        }
        final UMethod enclosingMethod =
                UastComposeAndSymbolSupport.enclosingMethod(creation.createCall);
        final UElement localScope = findAnalysisScope(creation, enclosingMethod);
        if (localScope != null) {
            final AnalysisState state = new AnalysisState(FLOW_BEFORE_CREATE);
            localScope.accept(new LifecycleVisitor(creation, state, false));
            if (state.flow == FLOW_LEAKED || state.leakedOnEarlyExit) {
                return false;
            }
            if (state.flow == FLOW_CLOSED || state.flow == FLOW_ESCAPED) {
                return true;
            }
            if (state.flow == FLOW_OPEN && state.hasFieldLikeHandle()) {
                return hasValidClassTeardownClose(
                        creation.createCall, state.trackedTargets, enclosingMethod);
            }
            return false;
        }
        if (creation.target.isFieldLike()) {
            final Set<UastMemberTarget> fieldTargets = new HashSet<UastMemberTarget>();
            fieldTargets.add(creation.target);
            return hasValidClassTeardownClose(creation.createCall, fieldTargets, null);
        }
        return false;
    }

    private static UElement findAnalysisScope(
            final SinkCreation creation, final UMethod enclosingMethod) {
        final UElement anchor =
                creation.bindingSite != null ? creation.bindingSite : creation.outermostCreateExpr;
        UElement current = anchor != null ? anchor.getUastParent() : null;
        while (current != null && !sameUastElement(current, enclosingMethod)) {
            if (current instanceof ULambdaExpression) {
                final ULambdaExpression lambda = (ULambdaExpression) current;
                if (!SinkOriginResolver.isRememberWrapperLambda(lambda)
                        && !isTransparentFlowLambda(lambda)) {
                    return lambda.getBody();
                }
            } else if (current instanceof UClass) {
                return null;
            }
            current = current.getUastParent();
        }
        return enclosingMethod != null ? enclosingMethod.getUastBody() : null;
    }

    private static boolean isTransparentFlowLambda(final ULambdaExpression lambda) {
        final UCallExpression enclosing = UastCallAndSetterResolver.enclosingCallForLambda(lambda);
        final String name =
                enclosing != null ? UastCallAndSetterResolver.callName(enclosing) : null;
        return name != null
                && (ParchmentSymbolCatalog.RECEIVER_SCOPE_FUNCTIONS.contains(name)
                        || ParchmentSymbolCatalog.PARAMETER_SCOPE_FUNCTIONS.contains(name)
                        || "with".equals(name)
                        || ParchmentSymbolCatalog.TEARDOWN_CALLBACK_CALLS.contains(name)
                        || ParchmentSymbolCatalog.TEARDOWN_CALLBACK_REGISTRATIONS.contains(name)
                        || ParchmentSymbolCatalog.KNOWN_COMPOSABLE_CONTAINERS.contains(name)
                        || UastComposeAndSymbolSupport.isComposableLambda(lambda));
    }

    private static boolean hasValidClassTeardownClose(
            final UElement originSite,
            final Set<UastMemberTarget> fieldTargets,
            final UMethod excludingMethod) {
        final UClass enclosingClass = UastUtils.getParentOfType(originSite, UClass.class, false);
        if (enclosingClass != null
                && classHasTeardownClose(enclosingClass, fieldTargets, excludingMethod)) {
            return true;
        }
        for (final UastMemberTarget target : fieldTargets) {
            if (target.kind == SinkOriginResolver.KIND_QUALIFIED_FIELD && target.ownerFqn != null) {
                final UFile file = UastUtils.getParentOfType(originSite, UFile.class, false);
                if (file != null) {
                    final List<UClass> classes = file.getClasses();
                    for (int i = 0; i < classes.size(); i++) {
                        final UClass candidate = findOwner(classes.get(i), target.ownerFqn);
                        if (candidate != null
                                && !sameUastElement(candidate, enclosingClass)
                                && classHasTeardownClose(candidate, fieldTargets, null)) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private static UClass findOwner(final UClass candidate, final String ownerFqn) {
        final String name = candidate.getQualifiedName();
        if (ownerFqn.equals(name)) return candidate;
        if (name != null && ownerFqn.startsWith(name + ".")) {
            for (final UClass nested : candidate.getInnerClasses()) {
                final UClass match = findOwner(nested, ownerFqn);
                if (match != null) return match;
            }
        }
        return null;
    }

    private static boolean classHasTeardownClose(
            final UClass uClass,
            final Set<UastMemberTarget> fieldTargets,
            final UMethod excludingMethod) {
        final UMethod[] methods = uClass.getMethods();
        for (int i = 0; i < methods.length; i++) {
            final UMethod method = methods[i];
            if (sameUastElement(method, excludingMethod) || method.getUastBody() == null) {
                continue;
            }
            if (teardownBodyClosesTargets(method.getUastBody(), fieldTargets)) {
                return true;
            }
        }
        return false;
    }

    static boolean teardownBodyClosesTargets(
            final UExpression body, final Set<UastMemberTarget> targets) {
        final AnalysisState state = new AnalysisState(FLOW_OPEN);
        state.trackedTargets.addAll(targets);
        body.accept(new LifecycleVisitor(null, state, true));
        return state.flow == FLOW_CLOSED;
    }

    static boolean isTrackedExpression(final UExpression rawExpr, final AnalysisState state) {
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
            final UExpression rawExpr, final AnalysisState state) {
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

    static int classifyNullGuard(final UExpression rawCondition, final AnalysisState state) {
        if (rawCondition == null || state.flow != FLOW_OPEN) {
            return GUARD_NONE;
        }
        final UExpression cond = UastCallAndSetterResolver.unwrapParentheses(rawCondition);
        if (!(cond instanceof UBinaryExpression)) {
            return GUARD_NONE;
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
            return GUARD_NONE;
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
            return GUARD_NONE;
        }
        return isNotEq ? GUARD_NON_NULL_IN_THEN : GUARD_NULL_IN_THEN;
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

    private static int mergeFlows(final int a, final int b) {
        if (a == FLOW_BEFORE_CREATE) {
            return b;
        }
        if (b == FLOW_BEFORE_CREATE) {
            return a;
        }
        if (a == FLOW_LEAKED || b == FLOW_LEAKED) {
            return FLOW_LEAKED;
        }
        if (a == FLOW_OPEN || b == FLOW_OPEN) {
            return FLOW_OPEN;
        }
        return (a == FLOW_ESCAPED || b == FLOW_ESCAPED) ? FLOW_ESCAPED : FLOW_CLOSED;
    }

    static AnalysisState mergeSurvivingBranches(
            final List<AnalysisState> branches,
            final boolean inheritedEarlyLeak,
            final int fallbackFlow) {
        if (branches.isEmpty()) {
            final AnalysisState unreachable =
                    new AnalysisState(
                            fallbackFlow == FLOW_BEFORE_CREATE ? FLOW_BEFORE_CREATE : FLOW_CLOSED);
            unreachable.leakedOnEarlyExit = inheritedEarlyLeak;
            return unreachable;
        }
        final AnalysisState merged = branches.get(0).copy();
        merged.leakedOnEarlyExit = inheritedEarlyLeak || merged.leakedOnEarlyExit;
        for (int i = 1; i < branches.size(); i++) {
            final AnalysisState branch = branches.get(i);
            final int prevFlow = merged.flow;
            merged.flow = mergeFlows(prevFlow, branch.flow);
            merged.leakedOnEarlyExit = merged.leakedOnEarlyExit || branch.leakedOnEarlyExit;
            if (prevFlow == FLOW_BEFORE_CREATE) {
                merged.trackedTargets.clear();
                merged.trackedTargets.addAll(branch.trackedTargets);
            } else if (branch.flow != FLOW_BEFORE_CREATE) {
                if (prevFlow == FLOW_OPEN && branch.flow == FLOW_OPEN) {
                    merged.trackedTargets.retainAll(branch.trackedTargets);
                } else if (branch.flow == FLOW_OPEN) {
                    merged.trackedTargets.clear();
                    merged.trackedTargets.addAll(branch.trackedTargets);
                }
            }
        }
        return merged;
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

    /**
     * Unified forward lifecycle visitor supporting both strict forward path analysis ({@code
     * teardownSearchMode = false}) and sibling-method / teardown-body close search ({@code
     * teardownSearchMode = true}).
     */
    private static final class LifecycleVisitor extends AbstractUastVisitor {
        private final SinkCreation mCreation;
        private final AnalysisState mState;
        private final boolean mTeardownSearchMode;

        LifecycleVisitor(
                final SinkCreation creation,
                final AnalysisState state,
                final boolean teardownSearchMode) {
            mCreation = creation;
            mState = state;
            mTeardownSearchMode = teardownSearchMode;
        }

        private boolean done() {
            return mTeardownSearchMode && mState.flow == FLOW_CLOSED;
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
            if (mTeardownSearchMode) {
                return true;
            }
            if (mState.flow == FLOW_BEFORE_CREATE
                    && mCreation != null
                    && containsElement(node, mCreation.createCall)) {
                return false;
            }
            return !UastComposeAndSymbolSupport.isComposableLambda(node);
        }

        @Override
        public boolean visitLocalVariable(final ULocalVariable node) {
            if (done()) {
                return true;
            }
            final UExpression init = node.getUastInitializer();
            final boolean createdDuringInit = acceptAndDetectCreation(init);
            if (createdDuringInit
                    || (mState.isOpen()
                            && init != null
                            && isPreservingTrackedExpression(init, mState))) {
                final UastMemberTarget target = SinkOriginResolver.resolveVariableTarget(node);
                if (!target.isNone()) {
                    mState.trackedTargets.add(target);
                }
            }
            return true;
        }

        @Override
        public boolean visitBinaryExpression(final UBinaryExpression node) {
            if (done()) {
                return true;
            }
            if (mTeardownSearchMode || !UastBinaryOperator.ASSIGN.equals(node.getOperator())) {
                return false;
            }
            final UExpression rhs = node.getRightOperand();
            final boolean createdDuringRhs = acceptAndDetectCreation(rhs);
            final UastMemberTarget lhsTarget =
                    SinkOriginResolver.resolveExpressionTarget(node.getLeftOperand());
            if (createdDuringRhs) {
                if (!lhsTarget.isNone()) {
                    mState.trackedTargets.add(lhsTarget);
                }
                return true;
            }
            if (mState.isOpen() && !lhsTarget.isNone()) {
                if (isPreservingTrackedExpression(rhs, mState)) {
                    mState.trackedTargets.add(lhsTarget);
                } else if (mState.removeMatching(lhsTarget) && mState.trackedTargets.isEmpty()) {
                    mState.flow = FLOW_LEAKED;
                }
            }
            return true;
        }

        @Override
        public boolean visitReturnExpression(final UReturnExpression node) {
            if (done()) {
                return true;
            }
            if (mTeardownSearchMode) {
                return false;
            }
            final UExpression retExpr = node.getReturnExpression();
            if (retExpr != null) {
                retExpr.accept(this);
            }
            if (SinkOriginResolver.isMethodReturn(node) && mState.flow == FLOW_OPEN) {
                if (retExpr != null && isPreservingTrackedExpression(retExpr, mState)) {
                    mState.flow = FLOW_ESCAPED;
                } else if (!mState.hasFieldLikeHandle()) {
                    mState.leakedOnEarlyExit = true;
                }
            }
            return true;
        }

        @Override
        public boolean visitIfExpression(final UIfExpression node) {
            if (done()) {
                return true;
            }
            if (mTeardownSearchMode) {
                return false;
            }
            final UExpression condition = node.getCondition();
            if (condition != null) {
                condition.accept(this);
            }
            final int nullGuard = classifyNullGuard(condition, mState);
            final UExpression thenExpr = node.getThenExpression();
            final UExpression elseExpr = node.getElseExpression();

            final AnalysisState thenState = mState.copy();
            if (nullGuard == GUARD_NULL_IN_THEN) {
                thenState.flow = FLOW_CLOSED;
            }
            if (thenExpr != null) {
                thenExpr.accept(new LifecycleVisitor(mCreation, thenState, false));
            }
            final boolean thenAbrupt = UastComposeAndSymbolSupport.endsWithReturnOrThrow(thenExpr);

            final AnalysisState elseState = mState.copy();
            if (nullGuard == GUARD_NON_NULL_IN_THEN) {
                elseState.flow = FLOW_CLOSED;
            }
            if (elseExpr != null) {
                elseExpr.accept(new LifecycleVisitor(mCreation, elseState, false));
            }
            final boolean elseAbrupt = UastComposeAndSymbolSupport.endsWithReturnOrThrow(elseExpr);

            final boolean earlyLeak =
                    mState.leakedOnEarlyExit
                            || thenState.leakedOnEarlyExit
                            || elseState.leakedOnEarlyExit
                            || (thenAbrupt && thenState.flow == FLOW_LEAKED)
                            || (elseAbrupt && elseState.flow == FLOW_LEAKED);
            final List<AnalysisState> surviving = new ArrayList<AnalysisState>(2);
            if (!thenAbrupt) {
                surviving.add(thenState);
            }
            if (!elseAbrupt) {
                surviving.add(elseState);
            }
            mState.adopt(mergeSurvivingBranches(surviving, earlyLeak, mState.flow));
            return true;
        }

        @Override
        public boolean visitSwitchExpression(final USwitchExpression node) {
            if (done()) {
                return true;
            }
            if (mTeardownSearchMode) {
                return false;
            }
            final UExpression subject = node.getExpression();
            if (subject != null) {
                subject.accept(this);
            }
            final UExpressionList body = node.getBody();
            if (body == null) {
                return true;
            }
            final List<AnalysisState> surviving = new ArrayList<AnalysisState>();
            boolean hasDefault = false;
            boolean implicitElseIsNullTarget = false;
            boolean earlyLeak = mState.leakedOnEarlyExit;
            final List<UExpression> clauses = body.getExpressions();
            for (int i = 0; i < clauses.size(); i++) {
                final UExpression clause = clauses.get(i);
                if (clause instanceof USwitchClauseExpressionWithBody) {
                    final USwitchClauseExpressionWithBody withBody =
                            (USwitchClauseExpressionWithBody) clause;
                    if (UastComposeAndSymbolSupport.isDefaultSwitchClause(withBody)) {
                        hasDefault = true;
                    }
                    final List<UExpression> caseValues = withBody.getCaseValues();
                    int clauseGuard = GUARD_NONE;
                    for (int j = 0; j < caseValues.size(); j++) {
                        caseValues.get(j).accept(this);
                    }
                    if (subject == null && caseValues.size() == 1) {
                        clauseGuard = classifyNullGuard(caseValues.get(0), mState);
                        if (clauseGuard == GUARD_NON_NULL_IN_THEN) {
                            implicitElseIsNullTarget = true;
                        }
                    }
                    if (withBody.getGuard() != null) {
                        withBody.getGuard().accept(this);
                    }
                    final UExpressionList clauseBody = withBody.getBody();
                    final AnalysisState branchState = mState.copy();
                    if (clauseGuard == GUARD_NULL_IN_THEN) {
                        branchState.flow = FLOW_CLOSED;
                    }
                    if (clauseBody != null) {
                        clauseBody.accept(new LifecycleVisitor(mCreation, branchState, false));
                    }
                    final boolean abrupt =
                            UastComposeAndSymbolSupport.endsWithReturnOrThrow(clauseBody);
                    earlyLeak =
                            earlyLeak
                                    || branchState.leakedOnEarlyExit
                                    || (abrupt && branchState.flow == FLOW_LEAKED);
                    if (!abrupt) {
                        surviving.add(branchState);
                    }
                } else if (clause instanceof USwitchClauseExpression) {
                    if (UastComposeAndSymbolSupport.isDefaultSwitchClause(
                            (USwitchClauseExpression) clause)) {
                        hasDefault = true;
                    }
                } else {
                    final AnalysisState branchState = mState.copy();
                    clause.accept(new LifecycleVisitor(mCreation, branchState, false));
                    final boolean abrupt =
                            UastComposeAndSymbolSupport.endsWithReturnOrThrow(clause);
                    earlyLeak =
                            earlyLeak
                                    || branchState.leakedOnEarlyExit
                                    || (abrupt && branchState.flow == FLOW_LEAKED);
                    if (!abrupt) {
                        surviving.add(branchState);
                    }
                }
            }
            if (!hasDefault) {
                final AnalysisState fallthrough = mState.copy();
                if (implicitElseIsNullTarget) {
                    fallthrough.flow = FLOW_CLOSED;
                }
                surviving.add(fallthrough);
            }
            mState.adopt(mergeSurvivingBranches(surviving, earlyLeak, mState.flow));
            return true;
        }

        @Override
        public boolean visitTryExpression(final UTryExpression node) {
            if (done()) {
                return true;
            }
            if (mState.flow == FLOW_OPEN && node.getHasResources()) {
                final List<UAnnotated> resources = node.getResources();
                for (int i = 0; i < resources.size(); i++) {
                    final UAnnotated resource = resources.get(i);
                    if (resource instanceof UExpression
                            && isTrackedExpression((UExpression) resource, mState)) {
                        mState.flow = FLOW_CLOSED;
                        if (mTeardownSearchMode) {
                            return true;
                        }
                        break;
                    }
                }
            }
            if (mTeardownSearchMode) {
                return false;
            }
            final boolean preTryEarlyLeak = mState.leakedOnEarlyExit;
            final AnalysisState preTryState = mState.copy();
            final AnalysisState tryState = mState.copy();
            tryState.leakedOnEarlyExit = false;
            final UExpression tryClause = node.getTryClause();
            if (tryClause != null) {
                tryClause.accept(new LifecycleVisitor(mCreation, tryState, false));
            }
            final List<AnalysisState> surviving = new ArrayList<AnalysisState>();
            boolean insideTryEarlyLeak = tryState.leakedOnEarlyExit;
            if (!UastComposeAndSymbolSupport.endsWithReturnOrThrow(tryClause)) {
                surviving.add(tryState);
            }
            final List<UCatchClause> catches = node.getCatchClauses();
            for (int i = 0; i < catches.size(); i++) {
                final UExpression catchBody = catches.get(i).getBody();
                final AnalysisState catchState =
                        preTryState.flow == FLOW_BEFORE_CREATE
                                        && tryState.flow != FLOW_BEFORE_CREATE
                                ? tryState.copy()
                                : preTryState.copy();
                catchState.leakedOnEarlyExit = false;
                if (catchBody != null) {
                    catchBody.accept(new LifecycleVisitor(mCreation, catchState, false));
                }
                insideTryEarlyLeak = insideTryEarlyLeak || catchState.leakedOnEarlyExit;
                if (!UastComposeAndSymbolSupport.endsWithReturnOrThrow(catchBody)) {
                    surviving.add(catchState);
                }
            }
            final UExpression finallyClause = node.getFinallyClause();
            if (finallyClause != null) {
                if (insideTryEarlyLeak && preTryState.flow == FLOW_OPEN) {
                    final AnalysisState probe = preTryState.copy();
                    probe.leakedOnEarlyExit = false;
                    finallyClause.accept(new LifecycleVisitor(mCreation, probe, false));
                    if (probe.flow == FLOW_CLOSED && !probe.leakedOnEarlyExit) {
                        insideTryEarlyLeak = false;
                    }
                }
                final AnalysisState mergedBeforeFinally =
                        mergeSurvivingBranches(
                                surviving, preTryEarlyLeak || insideTryEarlyLeak, preTryState.flow);
                if (surviving.isEmpty() && preTryState.flow == FLOW_OPEN) {
                    final AnalysisState finalRun = preTryState.copy();
                    finalRun.leakedOnEarlyExit = preTryEarlyLeak || insideTryEarlyLeak;
                    finallyClause.accept(new LifecycleVisitor(mCreation, finalRun, false));
                    mState.adopt(finalRun);
                } else {
                    finallyClause.accept(
                            new LifecycleVisitor(mCreation, mergedBeforeFinally, false));
                    mState.adopt(mergedBeforeFinally);
                }
            } else {
                mState.adopt(
                        mergeSurvivingBranches(
                                surviving,
                                preTryEarlyLeak || insideTryEarlyLeak,
                                preTryState.flow));
            }
            return true;
        }

        @Override
        public boolean visitForEachExpression(final UForEachExpression node) {
            return visitLoop(node);
        }

        @Override
        public boolean visitForExpression(final UForExpression node) {
            return visitLoop(node);
        }

        @Override
        public boolean visitWhileExpression(final UWhileExpression node) {
            return visitLoop(node);
        }

        @Override
        public boolean visitDoWhileExpression(final UDoWhileExpression node) {
            return visitLoop(node);
        }

        private boolean visitLoop(final ULoopExpression node) {
            if (done()) {
                return true;
            }
            if (mTeardownSearchMode) {
                return false;
            }
            final UExpression body = node.getBody();
            if (mState.isBeforeCreate()) {
                if (body != null
                        && mCreation != null
                        && containsElement(body, mCreation.createCall)) {
                    body.accept(this);
                }
                return true;
            }
            if (body != null && mState.isOpen()) {
                final AnalysisState loopState = mState.copy();
                body.accept(new LifecycleVisitor(mCreation, loopState, false));
                if (loopState.flow == FLOW_LEAKED || loopState.leakedOnEarlyExit) {
                    mState.flow = FLOW_LEAKED;
                }
            }
            return true;
        }

        @Override
        public boolean visitQualifiedReferenceExpression(final UQualifiedReferenceExpression node) {
            if (done()) {
                return true;
            }
            final UExpression selector = node.getSelector();
            if (selector instanceof UCallExpression) {
                final String name = UastCallAndSetterResolver.callName((UCallExpression) selector);
                if (name != null
                        && (ParchmentSymbolCatalog.RECEIVER_SCOPE_FUNCTIONS.contains(name)
                                || ParchmentSymbolCatalog.PARAMETER_SCOPE_FUNCTIONS.contains(name)
                                || "close".equals(name)
                                || "use".equals(name))) {
                    selector.accept(this);
                    return true;
                }
            }
            return false;
        }

        @Override
        public boolean visitCallExpression(final UCallExpression node) {
            if (done()) {
                return true;
            }
            if (!mTeardownSearchMode
                    && mCreation != null
                    && sameUastElement(node, mCreation.createCall)) {
                if (mState.flow == FLOW_BEFORE_CREATE) {
                    mState.flow = FLOW_OPEN;
                }
                return true;
            }
            final String name = UastCallAndSetterResolver.callName(node);
            if (name == null) {
                return false;
            }
            if (ParchmentSymbolCatalog.RECEIVER_SCOPE_FUNCTIONS.contains(name)) {
                return handleReceiverScopeCall(node);
            }
            if ("with".equals(name)) {
                return handleWithScopeCall(node);
            }
            if (ParchmentSymbolCatalog.PARAMETER_SCOPE_FUNCTIONS.contains(name)) {
                return handleParameterScopeCall(node);
            }
            if ("close".equals(name) || "use".equals(name)) {
                return handleCloseOrUseCall(node);
            }
            if (ParchmentSymbolCatalog.TEARDOWN_CALLBACK_CALLS.contains(name)) {
                final ULambdaExpression lambda = findLambdaArg(node);
                if (lambda != null && lambda.getBody() != null) {
                    lambda.getBody().accept(this);
                }
                return true;
            }
            if (ParchmentSymbolCatalog.TEARDOWN_CALLBACK_REGISTRATIONS.contains(name)) {
                return handleTeardownRegistrationCall(node, name);
            }
            if (!mTeardownSearchMode
                    && ParchmentSymbolCatalog.REMEMBER_WRAPPER_LAMBDAS.contains(name)) {
                return !(mState.flow == FLOW_BEFORE_CREATE
                        && mCreation != null
                        && containsElement(node, mCreation.createCall));
            }
            return false;
        }

        private boolean acceptAndDetectCreation(final UExpression expr) {
            if (expr == null) {
                return false;
            }
            final boolean wasBeforeCreate = mState.isBeforeCreate();
            expr.accept(this);
            return wasBeforeCreate && mState.isOpen();
        }

        private boolean evaluateAndCheckTracked(final UExpression subject) {
            if (acceptAndDetectCreation(subject)) {
                return true;
            }
            if (!mState.isOpen()) {
                return false;
            }
            return subject != null
                    ? isPreservingTrackedExpression(subject, mState)
                    : mState.isCurrentImplicitReceiverTracked();
        }

        private boolean handleReceiverScopeCall(final UCallExpression call) {
            return runWithReceiverScope(
                    call,
                    evaluateAndCheckTracked(UastCallAndSetterResolver.explicitReceiver(call)));
        }

        private boolean handleWithScopeCall(final UCallExpression call) {
            final List<UExpression> args = call.getValueArguments();
            if (args.isEmpty()) {
                return true;
            }
            final UExpression targetArg = UastCallAndSetterResolver.unwrapArgument(args.get(0));
            return runWithReceiverScope(
                    call, targetArg != null && evaluateAndCheckTracked(targetArg));
        }

        private boolean runWithReceiverScope(
                final UCallExpression call, final boolean receiverIsTracked) {
            final ULambdaExpression lambda = findLambdaArg(call);
            if (lambda != null && lambda.getBody() != null) {
                mState.receiverScopeStack.push(Boolean.valueOf(receiverIsTracked));
                try {
                    lambda.getBody().accept(this);
                } finally {
                    mState.receiverScopeStack.pop();
                }
            }
            return true;
        }

        private boolean handleParameterScopeCall(final UCallExpression call) {
            final boolean receiverIsTracked =
                    evaluateAndCheckTracked(UastCallAndSetterResolver.explicitReceiver(call));
            final ULambdaExpression lambda = findLambdaArg(call);
            if (lambda != null && lambda.getBody() != null) {
                final UastMemberTarget paramTarget =
                        receiverIsTracked
                                ? explicitSingleLambdaParamTarget(lambda)
                                : UastMemberTarget.NONE;
                final boolean addedParam =
                        !paramTarget.isNone() && mState.trackedTargets.add(paramTarget);
                mState.lambdaParamNameStack.push(
                        receiverIsTracked ? singleLambdaParamName(lambda) : "");
                try {
                    lambda.getBody().accept(this);
                } finally {
                    mState.lambdaParamNameStack.pop();
                    if (addedParam) {
                        mState.trackedTargets.remove(paramTarget);
                    }
                }
            }
            return true;
        }

        private boolean handleCloseOrUseCall(final UCallExpression call) {
            if (evaluateAndCheckTracked(UastCallAndSetterResolver.explicitReceiver(call))) {
                mState.flow = FLOW_CLOSED;
            }
            return true;
        }

        private boolean handleTeardownRegistrationCall(
                final UCallExpression call, final String callName) {
            final boolean isEventListenerRegistration =
                    "addObserver".equals(callName)
                            || "addOnAttachStateChangeListener".equals(callName);
            final List<UExpression> args = call.getValueArguments();
            for (int i = 0; i < args.size(); i++) {
                final UExpression unwrapped = UastCallAndSetterResolver.unwrapArgument(args.get(i));
                final UExpression unwrappedCall =
                        UastCallAndSetterResolver.unwrapCallExpression(args.get(i));
                if (unwrapped instanceof ULambdaExpression) {
                    final UExpression body = ((ULambdaExpression) unwrapped).getBody();
                    if (body != null) {
                        if (isEventListenerRegistration && !mTeardownSearchMode) {
                            closeIfTeardownBodyCloses(body);
                        } else {
                            body.accept(this);
                        }
                    }
                } else if (unwrapped instanceof UObjectLiteralExpression) {
                    final UMethod[] methods =
                            ((UObjectLiteralExpression) unwrapped).getDeclaration().getMethods();
                    for (int m = 0; m < methods.length; m++) {
                        if (ParchmentSymbolCatalog.TEARDOWN_LIFECYCLE_METHODS.contains(
                                        methods[m].getName())
                                && methods[m].getUastBody() != null) {
                            if (mTeardownSearchMode) {
                                methods[m].getUastBody().accept(this);
                            } else {
                                closeIfTeardownBodyCloses(methods[m].getUastBody());
                            }
                        }
                    }
                } else if (isEventListenerRegistration
                        && unwrappedCall instanceof UCallExpression) {
                    final ULambdaExpression samLambda =
                            findLambdaArg((UCallExpression) unwrappedCall);
                    if (samLambda != null && samLambda.getBody() != null) {
                        if (mTeardownSearchMode) {
                            samLambda.getBody().accept(this);
                        } else {
                            closeIfTeardownBodyCloses(samLambda.getBody());
                        }
                    } else if (unwrapped != null) {
                        unwrapped.accept(this);
                    }
                } else if (unwrapped != null) {
                    unwrapped.accept(this);
                }
            }
            return true;
        }

        private void closeIfTeardownBodyCloses(final UExpression body) {
            if (mState.flow == FLOW_OPEN
                    && teardownBodyClosesTargets(body, mState.trackedTargets)) {
                mState.flow = FLOW_CLOSED;
            }
        }
    }
}
