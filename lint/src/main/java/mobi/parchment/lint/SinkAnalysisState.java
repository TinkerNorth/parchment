// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import mobi.parchment.lint.SinkOriginResolver.UastMemberTarget;

/**
 * Mutable forward dataflow state and branch-merge lattice for {@link SinkLifecycleAnalyzer}.
 *
 * <p>Tracks the lifecycle state ({@code BEFORE_CREATE -> OPEN -> CLOSED | ESCAPED | LEAKED}), the
 * set of live variable/field aliases holding the sink, active Kotlin receiver/parameter scope
 * stacks, and whether any abrupt exit leaked the sink before reaching a merge point.
 */
final class SinkAnalysisState {

    static final int FLOW_BEFORE_CREATE = 0;
    static final int FLOW_OPEN = 1;
    static final int FLOW_CLOSED = 2;
    static final int FLOW_ESCAPED = 3;
    static final int FLOW_LEAKED = 4;

    static final int GUARD_NONE = 0;
    static final int GUARD_NON_NULL_IN_THEN = 1;
    static final int GUARD_NULL_IN_THEN = 2;

    int flow;
    final Set<UastMemberTarget> trackedTargets = new HashSet<UastMemberTarget>();
    final Deque<Boolean> receiverScopeStack = new ArrayDeque<Boolean>();
    final Deque<String> lambdaParamNameStack = new ArrayDeque<String>();
    boolean leakedOnEarlyExit;

    SinkAnalysisState(final int flow) {
        this.flow = flow;
    }

    boolean isBeforeCreate() {
        return flow == FLOW_BEFORE_CREATE;
    }

    boolean isOpen() {
        return flow == FLOW_OPEN;
    }

    SinkAnalysisState copy() {
        final SinkAnalysisState clone = new SinkAnalysisState(flow);
        clone.trackedTargets.addAll(trackedTargets);
        clone.receiverScopeStack.addAll(receiverScopeStack);
        clone.lambdaParamNameStack.addAll(lambdaParamNameStack);
        clone.leakedOnEarlyExit = leakedOnEarlyExit;
        return clone;
    }

    void adopt(final SinkAnalysisState other) {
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

    static int mergeFlows(final int a, final int b) {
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

    static SinkAnalysisState mergeSurvivingBranches(
            final List<SinkAnalysisState> branches,
            final boolean inheritedEarlyLeak,
            final int fallbackFlow) {
        if (branches.isEmpty()) {
            final SinkAnalysisState unreachable =
                    new SinkAnalysisState(
                            fallbackFlow == FLOW_BEFORE_CREATE ? FLOW_BEFORE_CREATE : FLOW_CLOSED);
            unreachable.leakedOnEarlyExit = inheritedEarlyLeak;
            return unreachable;
        }
        final SinkAnalysisState merged = branches.get(0).copy();
        merged.leakedOnEarlyExit = inheritedEarlyLeak || merged.leakedOnEarlyExit;
        for (int i = 1; i < branches.size(); i++) {
            final SinkAnalysisState branch = branches.get(i);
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
}
