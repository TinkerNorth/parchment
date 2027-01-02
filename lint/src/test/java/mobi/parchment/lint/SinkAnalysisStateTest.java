// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import mobi.parchment.lint.SinkOriginResolver.UastMemberTarget;
import org.junit.Test;

/**
 * Pure-JVM unit tests for {@link SinkAnalysisState} dataflow lattice merging, branch-edge target
 * tracking, and scope stacks.
 */
public final class SinkAnalysisStateTest {

    private static final int[] ALL_FLOWS = {
        SinkAnalysisState.FLOW_BEFORE_CREATE,
        SinkAnalysisState.FLOW_OPEN,
        SinkAnalysisState.FLOW_CLOSED,
        SinkAnalysisState.FLOW_ESCAPED,
        SinkAnalysisState.FLOW_LEAKED,
    };

    private static SinkAnalysisState stateWith(
            final int flow, final boolean earlyLeak, final UastMemberTarget... targets) {
        final SinkAnalysisState state = new SinkAnalysisState(flow);
        state.leakedOnEarlyExit = earlyLeak;
        for (int i = 0; i < targets.length; i++) {
            state.trackedTargets.add(targets[i]);
        }
        return state;
    }

    @Test
    public void mergeFlowsRespectsLatticePrecedenceCommutativityAndIdempotence() {
        for (int i = 0; i < ALL_FLOWS.length; i++) {
            final int a = ALL_FLOWS[i];
            assertEquals("Idempotence for flow " + a, a, SinkAnalysisState.mergeFlows(a, a));
            assertEquals(
                    "BEFORE_CREATE left identity for " + a,
                    a,
                    SinkAnalysisState.mergeFlows(SinkAnalysisState.FLOW_BEFORE_CREATE, a));
            assertEquals(
                    "BEFORE_CREATE right identity for " + a,
                    a,
                    SinkAnalysisState.mergeFlows(a, SinkAnalysisState.FLOW_BEFORE_CREATE));
            assertEquals(
                    "LEAKED dominates " + a,
                    SinkAnalysisState.FLOW_LEAKED,
                    SinkAnalysisState.mergeFlows(SinkAnalysisState.FLOW_LEAKED, a));
            for (int j = 0; j < ALL_FLOWS.length; j++) {
                final int b = ALL_FLOWS[j];
                assertEquals(
                        "Commutativity for (" + a + ", " + b + ")",
                        SinkAnalysisState.mergeFlows(a, b),
                        SinkAnalysisState.mergeFlows(b, a));
            }
        }
        assertEquals(
                SinkAnalysisState.FLOW_OPEN,
                SinkAnalysisState.mergeFlows(
                        SinkAnalysisState.FLOW_OPEN, SinkAnalysisState.FLOW_CLOSED));
        assertEquals(
                SinkAnalysisState.FLOW_OPEN,
                SinkAnalysisState.mergeFlows(
                        SinkAnalysisState.FLOW_OPEN, SinkAnalysisState.FLOW_ESCAPED));
        assertEquals(
                SinkAnalysisState.FLOW_ESCAPED,
                SinkAnalysisState.mergeFlows(
                        SinkAnalysisState.FLOW_CLOSED, SinkAnalysisState.FLOW_ESCAPED));
        assertEquals(
                SinkAnalysisState.FLOW_CLOSED,
                SinkAnalysisState.mergeFlows(
                        SinkAnalysisState.FLOW_CLOSED, SinkAnalysisState.FLOW_CLOSED));
    }

    @Test
    public void mergeSurvivingBranchesHandlesEmptySurvivingListWithFallbackAndEarlyLeak() {
        final SinkAnalysisState beforeCreate =
                SinkAnalysisState.mergeSurvivingBranches(
                        Collections.<SinkAnalysisState>emptyList(),
                        false,
                        SinkAnalysisState.FLOW_BEFORE_CREATE);
        assertEquals(SinkAnalysisState.FLOW_BEFORE_CREATE, beforeCreate.flow);
        assertFalse(beforeCreate.leakedOnEarlyExit);

        final SinkAnalysisState allAbruptClean =
                SinkAnalysisState.mergeSurvivingBranches(
                        Collections.<SinkAnalysisState>emptyList(),
                        false,
                        SinkAnalysisState.FLOW_OPEN);
        assertEquals(SinkAnalysisState.FLOW_CLOSED, allAbruptClean.flow);
        assertFalse(allAbruptClean.leakedOnEarlyExit);

        final SinkAnalysisState allAbruptWithEarlyLeak =
                SinkAnalysisState.mergeSurvivingBranches(
                        Collections.<SinkAnalysisState>emptyList(),
                        true,
                        SinkAnalysisState.FLOW_OPEN);
        assertEquals(SinkAnalysisState.FLOW_CLOSED, allAbruptWithEarlyLeak.flow);
        assertTrue(allAbruptWithEarlyLeak.leakedOnEarlyExit);
    }

    @Test
    public void mergeSurvivingBranchesIntersectsTargetsWhenAllOpenBranchesSurvive() {
        final UastMemberTarget shared = UastMemberTarget.local("shared", "shared@10");
        final UastMemberTarget leftOnly = UastMemberTarget.local("left", "left@20");
        final UastMemberTarget rightOnly = UastMemberTarget.local("right", "right@30");

        final SinkAnalysisState left =
                stateWith(SinkAnalysisState.FLOW_OPEN, false, shared, leftOnly);
        final SinkAnalysisState right =
                stateWith(SinkAnalysisState.FLOW_OPEN, false, shared, rightOnly);

        final SinkAnalysisState merged =
                SinkAnalysisState.mergeSurvivingBranches(
                        Arrays.asList(left, right), false, SinkAnalysisState.FLOW_OPEN);
        assertEquals(SinkAnalysisState.FLOW_OPEN, merged.flow);
        assertEquals(Collections.singleton(shared), merged.trackedTargets);
        assertFalse(merged.leakedOnEarlyExit);
    }

    @Test
    public void mergeSurvivingBranchesRetainsOpenTargetsOverClosedOrBeforeCreateBranches() {
        final UastMemberTarget closedAlias = UastMemberTarget.local("closed", "closed@1");
        final UastMemberTarget openAlias = UastMemberTarget.local("open", "open@2");

        // CLOSED first, OPEN second -> adopts OPEN's targets.
        final SinkAnalysisState closedThenOpen =
                SinkAnalysisState.mergeSurvivingBranches(
                        Arrays.asList(
                                stateWith(SinkAnalysisState.FLOW_CLOSED, false, closedAlias),
                                stateWith(SinkAnalysisState.FLOW_OPEN, false, openAlias)),
                        false,
                        SinkAnalysisState.FLOW_OPEN);
        assertEquals(SinkAnalysisState.FLOW_OPEN, closedThenOpen.flow);
        assertEquals(Collections.singleton(openAlias), closedThenOpen.trackedTargets);

        // OPEN first, CLOSED second -> preserves OPEN's targets.
        final SinkAnalysisState openThenClosed =
                SinkAnalysisState.mergeSurvivingBranches(
                        Arrays.asList(
                                stateWith(SinkAnalysisState.FLOW_OPEN, false, openAlias),
                                stateWith(SinkAnalysisState.FLOW_CLOSED, false, closedAlias)),
                        false,
                        SinkAnalysisState.FLOW_OPEN);
        assertEquals(SinkAnalysisState.FLOW_OPEN, openThenClosed.flow);
        assertEquals(Collections.singleton(openAlias), openThenClosed.trackedTargets);

        // BEFORE_CREATE first, OPEN second -> adopts OPEN's targets.
        final SinkAnalysisState beforeThenOpen =
                SinkAnalysisState.mergeSurvivingBranches(
                        Arrays.asList(
                                stateWith(SinkAnalysisState.FLOW_BEFORE_CREATE, false),
                                stateWith(SinkAnalysisState.FLOW_OPEN, false, openAlias)),
                        false,
                        SinkAnalysisState.FLOW_BEFORE_CREATE);
        assertEquals(SinkAnalysisState.FLOW_OPEN, beforeThenOpen.flow);
        assertEquals(Collections.singleton(openAlias), beforeThenOpen.trackedTargets);

        // OPEN first, BEFORE_CREATE second -> preserves OPEN's targets.
        final SinkAnalysisState openThenBefore =
                SinkAnalysisState.mergeSurvivingBranches(
                        Arrays.asList(
                                stateWith(SinkAnalysisState.FLOW_OPEN, false, openAlias),
                                stateWith(SinkAnalysisState.FLOW_BEFORE_CREATE, false)),
                        false,
                        SinkAnalysisState.FLOW_BEFORE_CREATE);
        assertEquals(SinkAnalysisState.FLOW_OPEN, openThenBefore.flow);
        assertEquals(Collections.singleton(openAlias), openThenBefore.trackedTargets);
    }

    @Test
    public void mergeSurvivingBranchesPropagatesLeakedFlowAndEarlyExitFlags() {
        final SinkAnalysisState closed = stateWith(SinkAnalysisState.FLOW_CLOSED, false);
        final SinkAnalysisState leaked = stateWith(SinkAnalysisState.FLOW_LEAKED, false);
        final SinkAnalysisState closedWithEarlyLeak =
                stateWith(SinkAnalysisState.FLOW_CLOSED, true);
        final SinkAnalysisState escaped = stateWith(SinkAnalysisState.FLOW_ESCAPED, false);

        assertEquals(
                SinkAnalysisState.FLOW_LEAKED,
                SinkAnalysisState.mergeSurvivingBranches(
                                Arrays.asList(closed, leaked), false, SinkAnalysisState.FLOW_OPEN)
                        .flow);

        final SinkAnalysisState branchEarlyLeak =
                SinkAnalysisState.mergeSurvivingBranches(
                        Arrays.asList(closed, closedWithEarlyLeak),
                        false,
                        SinkAnalysisState.FLOW_OPEN);
        assertEquals(SinkAnalysisState.FLOW_CLOSED, branchEarlyLeak.flow);
        assertTrue(branchEarlyLeak.leakedOnEarlyExit);

        final SinkAnalysisState inheritedLeak =
                SinkAnalysisState.mergeSurvivingBranches(
                        Arrays.asList(closed, escaped), true, SinkAnalysisState.FLOW_OPEN);
        assertEquals(SinkAnalysisState.FLOW_ESCAPED, inheritedLeak.flow);
        assertTrue(inheritedLeak.leakedOnEarlyExit);
    }

    @Test
    public void copyAdoptTargetMatchingAndScopeStacksBehaveIndependently() {
        final UastMemberTarget local = UastMemberTarget.local("sink", "sink@5");
        final UastMemberTarget field = UastMemberTarget.field("mSink", "mSink@12", "sample.Host");

        final SinkAnalysisState original = stateWith(SinkAnalysisState.FLOW_OPEN, false, local);
        original.receiverScopeStack.push(Boolean.TRUE);
        original.lambdaParamNameStack.push("it");

        assertTrue(original.isOpen());
        assertFalse(original.isBeforeCreate());
        assertFalse(original.hasFieldLikeHandle());
        assertTrue(original.matchesAnyTracked(local));
        assertFalse(original.matchesAnyTracked(null));
        assertFalse(original.matchesAnyTracked(UastMemberTarget.NONE));
        assertTrue(original.isCurrentImplicitReceiverTracked());
        assertTrue(original.isActiveLambdaParamName("it"));
        assertFalse(original.isActiveLambdaParamName(""));
        assertFalse(original.isActiveLambdaParamName(null));
        assertFalse(original.isActiveLambdaParamName("other"));

        final SinkAnalysisState clone = original.copy();
        clone.trackedTargets.add(field);
        clone.receiverScopeStack.push(Boolean.FALSE);
        clone.lambdaParamNameStack.push("s");
        clone.flow = SinkAnalysisState.FLOW_CLOSED;
        clone.leakedOnEarlyExit = true;

        // Mutating clone must not affect original.
        assertEquals(SinkAnalysisState.FLOW_OPEN, original.flow);
        assertFalse(original.hasFieldLikeHandle());
        assertTrue(original.isCurrentImplicitReceiverTracked());
        assertTrue(original.isActiveLambdaParamName("it"));
        assertTrue(clone.hasFieldLikeHandle());
        assertFalse(clone.isCurrentImplicitReceiverTracked());
        assertTrue(clone.isActiveLambdaParamName("s"));

        // Adopting clone copies flow, targets, and early-leak flag.
        original.adopt(clone);
        assertEquals(SinkAnalysisState.FLOW_CLOSED, original.flow);
        assertTrue(original.leakedOnEarlyExit);
        assertTrue(original.hasFieldLikeHandle());
        assertTrue(original.removeMatching(local));
        assertFalse(original.removeMatching(local));
        assertFalse(original.removeMatching(UastMemberTarget.NONE));
        assertTrue(original.matchesAnyTracked(field));
    }
}
