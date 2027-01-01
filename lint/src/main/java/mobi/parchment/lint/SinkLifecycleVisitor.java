// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import java.util.ArrayList;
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
import org.jetbrains.uast.UExpression;
import org.jetbrains.uast.UExpressionList;
import org.jetbrains.uast.UForEachExpression;
import org.jetbrains.uast.UForExpression;
import org.jetbrains.uast.UIfExpression;
import org.jetbrains.uast.ULambdaExpression;
import org.jetbrains.uast.ULocalVariable;
import org.jetbrains.uast.ULoopExpression;
import org.jetbrains.uast.UMethod;
import org.jetbrains.uast.UObjectLiteralExpression;
import org.jetbrains.uast.UQualifiedReferenceExpression;
import org.jetbrains.uast.UReturnExpression;
import org.jetbrains.uast.USwitchClauseExpression;
import org.jetbrains.uast.USwitchClauseExpressionWithBody;
import org.jetbrains.uast.USwitchExpression;
import org.jetbrains.uast.UTryExpression;
import org.jetbrains.uast.UWhileExpression;
import org.jetbrains.uast.UastBinaryOperator;
import org.jetbrains.uast.visitor.AbstractUastVisitor;

/**
 * Unified forward lifecycle UAST visitor supporting both strict forward path analysis ({@code
 * teardownSearchMode = false}) and sibling-method / teardown-body close search ({@code
 * teardownSearchMode = true}).
 */
final class SinkLifecycleVisitor extends AbstractUastVisitor {

    private final SinkCreation mCreation;
    private final SinkAnalysisState mState;
    private final boolean mTeardownSearchMode;

    SinkLifecycleVisitor(
            final SinkCreation creation,
            final SinkAnalysisState state,
            final boolean teardownSearchMode) {
        mCreation = creation;
        mState = state;
        mTeardownSearchMode = teardownSearchMode;
    }

    static boolean teardownBodyClosesTargets(
            final UExpression body, final Set<UastMemberTarget> targets) {
        final SinkAnalysisState state = new SinkAnalysisState(SinkAnalysisState.FLOW_OPEN);
        state.trackedTargets.addAll(targets);
        body.accept(new SinkLifecycleVisitor(null, state, true));
        return state.flow == SinkAnalysisState.FLOW_CLOSED;
    }

    private boolean done() {
        return mTeardownSearchMode && mState.flow == SinkAnalysisState.FLOW_CLOSED;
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
        if (mState.flow == SinkAnalysisState.FLOW_BEFORE_CREATE
                && mCreation != null
                && SinkExpressionSupport.containsElement(node, mCreation.createCall)) {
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
                        && SinkExpressionSupport.isPreservingTrackedExpression(init, mState))) {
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
            if (SinkExpressionSupport.isPreservingTrackedExpression(rhs, mState)) {
                mState.trackedTargets.add(lhsTarget);
            } else if (mState.removeMatching(lhsTarget) && mState.trackedTargets.isEmpty()) {
                mState.flow = SinkAnalysisState.FLOW_LEAKED;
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
        if (SinkOriginResolver.isMethodReturn(node) && mState.flow == SinkAnalysisState.FLOW_OPEN) {
            if (retExpr != null
                    && SinkExpressionSupport.isPreservingTrackedExpression(retExpr, mState)) {
                mState.flow = SinkAnalysisState.FLOW_ESCAPED;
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
        final int nullGuard = SinkExpressionSupport.classifyNullGuard(condition, mState);
        final UExpression thenExpr = node.getThenExpression();
        final UExpression elseExpr = node.getElseExpression();

        final SinkAnalysisState thenState = mState.copy();
        if (nullGuard == SinkAnalysisState.GUARD_NULL_IN_THEN) {
            thenState.flow = SinkAnalysisState.FLOW_CLOSED;
        }
        if (thenExpr != null) {
            thenExpr.accept(new SinkLifecycleVisitor(mCreation, thenState, false));
        }
        final boolean thenAbrupt = UastComposeAndSymbolSupport.endsWithReturnOrThrow(thenExpr);

        final SinkAnalysisState elseState = mState.copy();
        if (nullGuard == SinkAnalysisState.GUARD_NON_NULL_IN_THEN) {
            elseState.flow = SinkAnalysisState.FLOW_CLOSED;
        }
        if (elseExpr != null) {
            elseExpr.accept(new SinkLifecycleVisitor(mCreation, elseState, false));
        }
        final boolean elseAbrupt = UastComposeAndSymbolSupport.endsWithReturnOrThrow(elseExpr);

        final boolean earlyLeak =
                mState.leakedOnEarlyExit
                        || thenState.leakedOnEarlyExit
                        || elseState.leakedOnEarlyExit
                        || (thenAbrupt && thenState.flow == SinkAnalysisState.FLOW_LEAKED)
                        || (elseAbrupt && elseState.flow == SinkAnalysisState.FLOW_LEAKED);
        final List<SinkAnalysisState> surviving = new ArrayList<SinkAnalysisState>(2);
        if (!thenAbrupt) {
            surviving.add(thenState);
        }
        if (!elseAbrupt) {
            surviving.add(elseState);
        }
        mState.adopt(SinkAnalysisState.mergeSurvivingBranches(surviving, earlyLeak, mState.flow));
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
        final List<SinkAnalysisState> surviving = new ArrayList<SinkAnalysisState>();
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
                int clauseGuard = SinkAnalysisState.GUARD_NONE;
                for (int j = 0; j < caseValues.size(); j++) {
                    caseValues.get(j).accept(this);
                }
                if (subject == null && caseValues.size() == 1) {
                    clauseGuard =
                            SinkExpressionSupport.classifyNullGuard(caseValues.get(0), mState);
                    if (clauseGuard == SinkAnalysisState.GUARD_NON_NULL_IN_THEN) {
                        implicitElseIsNullTarget = true;
                    }
                }
                if (withBody.getGuard() != null) {
                    withBody.getGuard().accept(this);
                }
                final UExpressionList clauseBody = withBody.getBody();
                final SinkAnalysisState branchState = mState.copy();
                if (clauseGuard == SinkAnalysisState.GUARD_NULL_IN_THEN) {
                    branchState.flow = SinkAnalysisState.FLOW_CLOSED;
                }
                if (clauseBody != null) {
                    clauseBody.accept(new SinkLifecycleVisitor(mCreation, branchState, false));
                }
                final boolean abrupt =
                        UastComposeAndSymbolSupport.endsWithReturnOrThrow(clauseBody);
                earlyLeak =
                        earlyLeak
                                || branchState.leakedOnEarlyExit
                                || (abrupt && branchState.flow == SinkAnalysisState.FLOW_LEAKED);
                if (!abrupt) {
                    surviving.add(branchState);
                }
            } else if (clause instanceof USwitchClauseExpression) {
                if (UastComposeAndSymbolSupport.isDefaultSwitchClause(
                        (USwitchClauseExpression) clause)) {
                    hasDefault = true;
                }
            } else {
                final SinkAnalysisState branchState = mState.copy();
                clause.accept(new SinkLifecycleVisitor(mCreation, branchState, false));
                final boolean abrupt = UastComposeAndSymbolSupport.endsWithReturnOrThrow(clause);
                earlyLeak =
                        earlyLeak
                                || branchState.leakedOnEarlyExit
                                || (abrupt && branchState.flow == SinkAnalysisState.FLOW_LEAKED);
                if (!abrupt) {
                    surviving.add(branchState);
                }
            }
        }
        if (!hasDefault) {
            final SinkAnalysisState fallthrough = mState.copy();
            if (implicitElseIsNullTarget) {
                fallthrough.flow = SinkAnalysisState.FLOW_CLOSED;
            }
            surviving.add(fallthrough);
        }
        mState.adopt(SinkAnalysisState.mergeSurvivingBranches(surviving, earlyLeak, mState.flow));
        return true;
    }

    @Override
    public boolean visitTryExpression(final UTryExpression node) {
        if (done()) {
            return true;
        }
        if (mState.flow == SinkAnalysisState.FLOW_OPEN && node.getHasResources()) {
            final List<UAnnotated> resources = node.getResources();
            for (int i = 0; i < resources.size(); i++) {
                final UAnnotated resource = resources.get(i);
                if (resource instanceof UExpression
                        && SinkExpressionSupport.isTrackedExpression(
                                (UExpression) resource, mState)) {
                    mState.flow = SinkAnalysisState.FLOW_CLOSED;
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
        final SinkAnalysisState preTryState = mState.copy();
        final SinkAnalysisState tryState = mState.copy();
        tryState.leakedOnEarlyExit = false;
        final UExpression tryClause = node.getTryClause();
        if (tryClause != null) {
            tryClause.accept(new SinkLifecycleVisitor(mCreation, tryState, false));
        }
        final List<SinkAnalysisState> surviving = new ArrayList<SinkAnalysisState>();
        boolean insideTryEarlyLeak = tryState.leakedOnEarlyExit;
        if (!UastComposeAndSymbolSupport.endsWithReturnOrThrow(tryClause)) {
            surviving.add(tryState);
        }
        final List<UCatchClause> catches = node.getCatchClauses();
        for (int i = 0; i < catches.size(); i++) {
            final UExpression catchBody = catches.get(i).getBody();
            final SinkAnalysisState catchState =
                    preTryState.flow == SinkAnalysisState.FLOW_BEFORE_CREATE
                                    && tryState.flow != SinkAnalysisState.FLOW_BEFORE_CREATE
                            ? tryState.copy()
                            : preTryState.copy();
            catchState.leakedOnEarlyExit = false;
            if (catchBody != null) {
                catchBody.accept(new SinkLifecycleVisitor(mCreation, catchState, false));
            }
            insideTryEarlyLeak = insideTryEarlyLeak || catchState.leakedOnEarlyExit;
            if (!UastComposeAndSymbolSupport.endsWithReturnOrThrow(catchBody)) {
                surviving.add(catchState);
            }
        }
        final UExpression finallyClause = node.getFinallyClause();
        if (finallyClause != null) {
            if (insideTryEarlyLeak && preTryState.flow == SinkAnalysisState.FLOW_OPEN) {
                final SinkAnalysisState probe = preTryState.copy();
                probe.leakedOnEarlyExit = false;
                finallyClause.accept(new SinkLifecycleVisitor(mCreation, probe, false));
                if (probe.flow == SinkAnalysisState.FLOW_CLOSED && !probe.leakedOnEarlyExit) {
                    insideTryEarlyLeak = false;
                }
            }
            final SinkAnalysisState mergedBeforeFinally =
                    SinkAnalysisState.mergeSurvivingBranches(
                            surviving, preTryEarlyLeak || insideTryEarlyLeak, preTryState.flow);
            if (surviving.isEmpty() && preTryState.flow == SinkAnalysisState.FLOW_OPEN) {
                final SinkAnalysisState finalRun = preTryState.copy();
                finalRun.leakedOnEarlyExit = preTryEarlyLeak || insideTryEarlyLeak;
                finallyClause.accept(new SinkLifecycleVisitor(mCreation, finalRun, false));
                mState.adopt(finalRun);
            } else {
                finallyClause.accept(
                        new SinkLifecycleVisitor(mCreation, mergedBeforeFinally, false));
                mState.adopt(mergedBeforeFinally);
            }
        } else {
            mState.adopt(
                    SinkAnalysisState.mergeSurvivingBranches(
                            surviving, preTryEarlyLeak || insideTryEarlyLeak, preTryState.flow));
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
                    && SinkExpressionSupport.containsElement(body, mCreation.createCall)) {
                body.accept(this);
            }
            return true;
        }
        if (body != null && mState.isOpen()) {
            final SinkAnalysisState loopState = mState.copy();
            body.accept(new SinkLifecycleVisitor(mCreation, loopState, false));
            if (loopState.flow == SinkAnalysisState.FLOW_LEAKED || loopState.leakedOnEarlyExit) {
                mState.flow = SinkAnalysisState.FLOW_LEAKED;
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
                && SinkExpressionSupport.sameUastElement(node, mCreation.createCall)) {
            if (mState.flow == SinkAnalysisState.FLOW_BEFORE_CREATE) {
                mState.flow = SinkAnalysisState.FLOW_OPEN;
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
            final ULambdaExpression lambda = SinkExpressionSupport.findLambdaArg(node);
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
            return !(mState.flow == SinkAnalysisState.FLOW_BEFORE_CREATE
                    && mCreation != null
                    && SinkExpressionSupport.containsElement(node, mCreation.createCall));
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
                ? SinkExpressionSupport.isPreservingTrackedExpression(subject, mState)
                : mState.isCurrentImplicitReceiverTracked();
    }

    private boolean handleReceiverScopeCall(final UCallExpression call) {
        return runWithReceiverScope(
                call, evaluateAndCheckTracked(UastCallAndSetterResolver.explicitReceiver(call)));
    }

    private boolean handleWithScopeCall(final UCallExpression call) {
        final List<UExpression> args = call.getValueArguments();
        if (args.isEmpty()) {
            return true;
        }
        final UExpression targetArg = UastCallAndSetterResolver.unwrapArgument(args.get(0));
        return runWithReceiverScope(call, targetArg != null && evaluateAndCheckTracked(targetArg));
    }

    private boolean runWithReceiverScope(
            final UCallExpression call, final boolean receiverIsTracked) {
        final ULambdaExpression lambda = SinkExpressionSupport.findLambdaArg(call);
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
        final ULambdaExpression lambda = SinkExpressionSupport.findLambdaArg(call);
        if (lambda != null && lambda.getBody() != null) {
            final UastMemberTarget paramTarget =
                    receiverIsTracked
                            ? SinkExpressionSupport.explicitSingleLambdaParamTarget(lambda)
                            : UastMemberTarget.NONE;
            final boolean addedParam =
                    !paramTarget.isNone() && mState.trackedTargets.add(paramTarget);
            mState.lambdaParamNameStack.push(
                    receiverIsTracked ? SinkExpressionSupport.singleLambdaParamName(lambda) : "");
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
            mState.flow = SinkAnalysisState.FLOW_CLOSED;
        }
        return true;
    }

    private boolean handleTeardownRegistrationCall(
            final UCallExpression call, final String callName) {
        final boolean isEventListenerRegistration =
                "addObserver".equals(callName) || "addOnAttachStateChangeListener".equals(callName);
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
            } else if (isEventListenerRegistration && unwrappedCall instanceof UCallExpression) {
                final ULambdaExpression samLambda =
                        SinkExpressionSupport.findLambdaArg((UCallExpression) unwrappedCall);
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
        if (mState.flow == SinkAnalysisState.FLOW_OPEN
                && teardownBodyClosesTargets(body, mState.trackedTargets)) {
            mState.flow = SinkAnalysisState.FLOW_CLOSED;
        }
    }
}
