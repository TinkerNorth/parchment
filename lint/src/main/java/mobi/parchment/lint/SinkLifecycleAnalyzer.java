// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import mobi.parchment.lint.SinkOriginResolver.SinkCreation;
import mobi.parchment.lint.SinkOriginResolver.UastMemberTarget;
import org.jetbrains.uast.UCallExpression;
import org.jetbrains.uast.UClass;
import org.jetbrains.uast.UElement;
import org.jetbrains.uast.UFile;
import org.jetbrains.uast.ULambdaExpression;
import org.jetbrains.uast.UMethod;
import org.jetbrains.uast.UastUtils;

/**
 * Forward, flow-sensitive, branch-aware, and scope-function-aware ownership analyzer for {@code
 * AdpfWorkloadHintSink} instances.
 *
 * <p>Orchestrates scope resolution, local forward dataflow traversal via {@link
 * SinkLifecycleVisitor} and {@link SinkAnalysisState}, and sibling-method / holder-class teardown
 * lookup for field-backed sinks.
 */
final class SinkLifecycleAnalyzer {

    private SinkLifecycleAnalyzer() {}

    static boolean isProperlyHandled(final SinkCreation creation) {
        if (creation.returnedDirectly || creation.closedByResourceSyntax) {
            return true;
        }
        final UMethod enclosingMethod =
                UastComposeAndSymbolSupport.enclosingMethod(creation.createCall);
        final UElement localScope = findAnalysisScope(creation, enclosingMethod);
        if (localScope != null) {
            final SinkAnalysisState state =
                    new SinkAnalysisState(SinkAnalysisState.FLOW_BEFORE_CREATE);
            localScope.accept(new SinkLifecycleVisitor(creation, state, false));
            if (state.flow == SinkAnalysisState.FLOW_LEAKED || state.leakedOnEarlyExit) {
                return false;
            }
            if (state.flow == SinkAnalysisState.FLOW_CLOSED
                    || state.flow == SinkAnalysisState.FLOW_ESCAPED) {
                return true;
            }
            if (state.flow == SinkAnalysisState.FLOW_OPEN && state.hasFieldLikeHandle()) {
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
        while (current != null
                && !SinkExpressionSupport.sameUastElement(current, enclosingMethod)) {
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
                                && !SinkExpressionSupport.sameUastElement(candidate, enclosingClass)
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
        if (ownerFqn.equals(name)) {
            return candidate;
        }
        if (name != null && ownerFqn.startsWith(name + ".")) {
            for (final UClass nested : candidate.getInnerClasses()) {
                final UClass match = findOwner(nested, ownerFqn);
                if (match != null) {
                    return match;
                }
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
            if (SinkExpressionSupport.sameUastElement(method, excludingMethod)
                    || method.getUastBody() == null) {
                continue;
            }
            if (SinkLifecycleVisitor.teardownBodyClosesTargets(
                    method.getUastBody(), fieldTargets)) {
                return true;
            }
        }
        return false;
    }
}
