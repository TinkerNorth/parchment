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
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiType;
import com.intellij.psi.util.PsiTreeUtil;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import mobi.parchment.lint.UastComposeAndSymbolSupport.BranchOperations;
import org.jetbrains.uast.UBlockExpression;
import org.jetbrains.uast.UCallExpression;
import org.jetbrains.uast.UClass;
import org.jetbrains.uast.UDoWhileExpression;
import org.jetbrains.uast.UElement;
import org.jetbrains.uast.UExpression;
import org.jetbrains.uast.UExpressionList;
import org.jetbrains.uast.UForEachExpression;
import org.jetbrains.uast.UForExpression;
import org.jetbrains.uast.UIfExpression;
import org.jetbrains.uast.ULambdaExpression;
import org.jetbrains.uast.ULocalVariable;
import org.jetbrains.uast.ULoopExpression;
import org.jetbrains.uast.UMethod;
import org.jetbrains.uast.UQualifiedReferenceExpression;
import org.jetbrains.uast.UReferenceExpression;
import org.jetbrains.uast.USwitchExpression;
import org.jetbrains.uast.UThisExpression;
import org.jetbrains.uast.UVariable;
import org.jetbrains.uast.UWhileExpression;
import org.jetbrains.uast.visitor.AbstractUastVisitor;
import org.jetbrains.uast.visitor.UastVisitor;

/**
 * Flags passing the same single-owner Parchment controller, {@code ParchmentState}, or {@code
 * ParchmentCardDeckState} instance to two sibling {@code Parchment*} / {@code LazyParchment*} hosts
 * in the same non-exclusive composition scope, or reusing a single-owner controller/state hoisted
 * outside a {@code for}/{@code while} loop across loop iterations.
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
        final UExpression value = UastCallAndSetterResolver.unwrapArgument(rawArg);
        final PsiType type = value.getExpressionType();
        if (type != null) {
            if (UastComposeAndSymbolSupport.isTypeAssignableTo(
                    type, ParchmentSymbolCatalog.SHELF_STORE_TYPES)) {
                return false;
            }
            if (UastComposeAndSymbolSupport.isTypeAssignableTo(
                    type, ParchmentSymbolCatalog.SINGLE_OWNER_CONTROLLER_TYPES)) {
                return true;
            }
        }
        final String paramName = UastCallAndSetterResolver.parameterNameForArgument(call, rawArg);
        if ("controller".equals(paramName)) {
            return true;
        }
        if ("state".equals(paramName)) {
            final String hostName = UastCallAndSetterResolver.callName(call);
            if (hostName != null
                    && (ParchmentSymbolCatalog.NATIVE_LAZY_HOSTS.contains(hostName)
                            || ParchmentSymbolCatalog.simpleNameOf(
                                            ParchmentSymbolCatalog.PARCHMENT_PARALLAX_STAGE_FQCN)
                                    .equals(hostName))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isRepeatingLambda(final ULambdaExpression lambda) {
        final UCallExpression enclosing = UastCallAndSetterResolver.enclosingCallForLambda(lambda);
        return UastComposeAndSymbolSupport.isRepeatingLambdaCall(enclosing);
    }

    private static boolean isDescendableLambda(final ULambdaExpression lambda) {
        if (isRepeatingLambda(lambda)) {
            return false;
        }
        return UastComposeAndSymbolSupport.isComposableLambda(lambda)
                || UastComposeAndSymbolSupport.isTransparentInlineLambda(lambda);
    }

    private static UReferenceExpression rootReferenceExpression(final UExpression rawExpr) {
        UExpression current = UastCallAndSetterResolver.unwrapReceiver(rawExpr);
        while (current instanceof UQualifiedReferenceExpression) {
            final UQualifiedReferenceExpression qualified = (UQualifiedReferenceExpression) current;
            final UExpression rec =
                    UastCallAndSetterResolver.unwrapReceiver(qualified.getReceiver());
            if (rec instanceof UThisExpression) {
                current = qualified.getSelector();
                break;
            }
            current = rec;
        }
        return current instanceof UReferenceExpression ? (UReferenceExpression) current : null;
    }

    private static boolean isHoistedOutsideLoop(
            final UExpression value,
            final ULoopExpression loop,
            final Set<String> loopLocalDeclaredKeys) {
        final UReferenceExpression rootRef = rootReferenceExpression(value);
        if (rootRef == null) {
            return false;
        }
        final String rootKey = UastComposeAndSymbolSupport.resolveVariableKey(rootRef);
        if (rootKey != null && loopLocalDeclaredKeys.contains(rootKey)) {
            return false;
        }
        final PsiElement resolved = rootRef.resolve();
        if (resolved != null) {
            final PsiElement canonical = UastComposeAndSymbolSupport.canonicalPsiElement(resolved);
            final PsiElement loopSourcePsi = loop.getSourcePsi();
            if (canonical != null
                    && loopSourcePsi != null
                    && PsiTreeUtil.isAncestor(loopSourcePsi, canonical, false)) {
                return false;
            }
            final PsiElement loopJavaPsi = loop.getJavaPsi();
            if (canonical != null
                    && loopJavaPsi != null
                    && PsiTreeUtil.isAncestor(loopJavaPsi, canonical, false)) {
                return false;
            }
        }
        return true;
    }

    private static boolean enclosingBlockExitsLoop(
            final UCallExpression hostCall, final ULoopExpression loop) {
        UElement current = hostCall.getUastParent();
        while (current != null && current != loop) {
            if (current instanceof UBlockExpression || current instanceof UExpressionList) {
                if (UastComposeAndSymbolSupport.endsWithReturnThrowOrBreak((UExpression) current)) {
                    return true;
                }
            }
            current = current.getUastParent();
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
            if (!UastComposeAndSymbolSupport.hasComposableAnnotation(node.getUAnnotations())) {
                return;
            }
            final UExpression body = node.getUastBody();
            if (body == null) {
                return;
            }
            body.accept(
                    new ComposableHostScanner(
                            mContext,
                            new HashMap<String, UCallExpression>(),
                            new ArrayList<ULoopExpression>(),
                            new ArrayList<Set<String>>()));
        }

        @Override
        public void visitLambdaExpression(final ULambdaExpression node) {
            if (!UastComposeAndSymbolSupport.isComposableLambda(node)) {
                return;
            }
            // Only scan top-level composable lambdas (such as setContent { ... }) or repeating
            // item lambdas (items { ... }) that outer scanners do not descend into.
            if (UastComposeAndSymbolSupport.isInsideComposable(node) && !isRepeatingLambda(node)) {
                return;
            }
            final UExpression body = node.getBody();
            if (body == null) {
                return;
            }
            body.accept(
                    new ComposableHostScanner(
                            mContext,
                            new HashMap<String, UCallExpression>(),
                            new ArrayList<ULoopExpression>(),
                            new ArrayList<Set<String>>()));
        }
    }

    private static final class ComposableHostScanner extends AbstractUastVisitor
            implements BranchOperations<Map<String, UCallExpression>> {
        private final JavaContext mContext;
        private final Map<String, UCallExpression> mSeenByOwner;
        private final List<ULoopExpression> mEnclosingLoops;
        private final List<Set<String>> mLoopDeclaredKeys;

        ComposableHostScanner(
                final JavaContext context,
                final Map<String, UCallExpression> seenByOwner,
                final List<ULoopExpression> enclosingLoops,
                final List<Set<String>> loopDeclaredKeys) {
            mContext = context;
            mSeenByOwner = seenByOwner;
            mEnclosingLoops = enclosingLoops;
            mLoopDeclaredKeys = loopDeclaredKeys;
        }

        @Override
        public Map<String, UCallExpression> copyState(final Map<String, UCallExpression> state) {
            return new HashMap<String, UCallExpression>(state);
        }

        @Override
        public UastVisitor createBranchVisitor(final Map<String, UCallExpression> branchState) {
            return new ComposableHostScanner(
                    mContext, branchState, mEnclosingLoops, mLoopDeclaredKeys);
        }

        @Override
        public void mergeInto(
                final Map<String, UCallExpression> target,
                final List<Map<String, UCallExpression>> survivingBranchStates,
                final boolean hasDefaultBranch) {
            for (int i = 0; i < survivingBranchStates.size(); i++) {
                target.putAll(survivingBranchStates.get(i));
            }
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
        public boolean visitLocalVariable(final ULocalVariable node) {
            if (!mLoopDeclaredKeys.isEmpty()) {
                final String key = UastComposeAndSymbolSupport.resolveDeclaredVariableKey(node);
                if (key != null) {
                    mLoopDeclaredKeys.get(mLoopDeclaredKeys.size() - 1).add(key);
                }
            }
            return false;
        }

        @Override
        public boolean visitIfExpression(final UIfExpression node) {
            UastComposeAndSymbolSupport.visitIfBranches(node, this, mSeenByOwner, this);
            return true;
        }

        @Override
        public boolean visitSwitchExpression(final USwitchExpression node) {
            UastComposeAndSymbolSupport.visitSwitchBranches(node, this, mSeenByOwner, this);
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
            if (node instanceof UForEachExpression) {
                final UExpression iterated = ((UForEachExpression) node).getIteratedValue();
                if (iterated != null) {
                    iterated.accept(this);
                }
            } else if (node instanceof UForExpression) {
                final UForExpression forExpr = (UForExpression) node;
                if (forExpr.getDeclaration() != null) {
                    forExpr.getDeclaration().accept(this);
                }
                if (forExpr.getCondition() != null) {
                    forExpr.getCondition().accept(this);
                }
                if (forExpr.getUpdate() != null) {
                    forExpr.getUpdate().accept(this);
                }
            } else if (node instanceof UWhileExpression) {
                final UExpression condition = ((UWhileExpression) node).getCondition();
                if (condition != null) {
                    condition.accept(this);
                }
            } else if (node instanceof UDoWhileExpression) {
                final UExpression condition = ((UDoWhileExpression) node).getCondition();
                if (condition != null) {
                    condition.accept(this);
                }
            }
            final UExpression body = node.getBody();
            if (body != null) {
                final Map<String, UCallExpression> loopSeen =
                        new HashMap<String, UCallExpression>(mSeenByOwner);
                final List<ULoopExpression> nestedLoops =
                        new ArrayList<ULoopExpression>(mEnclosingLoops);
                final List<Set<String>> nestedKeys = new ArrayList<Set<String>>(mLoopDeclaredKeys);
                final Set<String> keys = new HashSet<String>();
                if (node instanceof UForEachExpression) {
                    final UVariable variable = ((UForEachExpression) node).getParameter();
                    final String key =
                            UastComposeAndSymbolSupport.resolveDeclaredVariableKey(variable);
                    if (key != null) {
                        keys.add(key);
                    }
                }
                nestedLoops.add(node);
                nestedKeys.add(keys);
                body.accept(new ComposableHostScanner(mContext, loopSeen, nestedLoops, nestedKeys));
                mSeenByOwner.putAll(loopSeen);
            }
            return true;
        }

        @Override
        public boolean visitLambdaExpression(final ULambdaExpression node) {
            return !isDescendableLambda(node);
        }

        @Override
        public boolean visitCallExpression(final UCallExpression node) {
            final String hostName = UastCallAndSetterResolver.callName(node);
            if (hostName == null || !ParchmentSymbolCatalog.ALL_COMPOSE_HOSTS.contains(hostName)) {
                return false;
            }
            final List<UExpression> args = node.getValueArguments();
            for (int i = 0; i < args.size(); i++) {
                final UExpression rawArg = args.get(i);
                if (!isSingleOwnerControllerArg(node, rawArg)) {
                    continue;
                }
                final UExpression value = UastCallAndSetterResolver.unwrapArgument(rawArg);
                final String key = UastComposeAndSymbolSupport.resolveVariableKey(value);
                if (key == null) {
                    continue;
                }
                final UCallExpression previous = mSeenByOwner.get(key);
                if (previous != null && previous != node) {
                    final String displayName =
                            UastComposeAndSymbolSupport.simpleReferenceName(value);
                    mContext.report(
                            ISSUE,
                            value,
                            mContext.getLocation(value),
                            "Controller or state '"
                                    + (displayName != null ? displayName : key)
                                    + "' is already attached to a sibling Parchment host in this"
                                    + " block.");
                    continue;
                }
                if (isHoistedReusedInLoop(node, value)) {
                    final String displayName =
                            UastComposeAndSymbolSupport.simpleReferenceName(value);
                    mContext.report(
                            ISSUE,
                            value,
                            mContext.getLocation(value),
                            "Controller or state '"
                                    + (displayName != null ? displayName : key)
                                    + "' is hoisted outside a loop and reused across loop"
                                    + " iterations; create a dedicated controller or state per"
                                    + " host.");
                }
                mSeenByOwner.put(key, node);
            }
            return false;
        }

        private boolean isHoistedReusedInLoop(
                final UCallExpression hostCall, final UExpression value) {
            for (int i = mEnclosingLoops.size() - 1; i >= 0; i--) {
                final ULoopExpression loop = mEnclosingLoops.get(i);
                if (enclosingBlockExitsLoop(hostCall, loop)) {
                    continue;
                }
                if (isHoistedOutsideLoop(value, loop, mLoopDeclaredKeys.get(i))) {
                    return true;
                }
            }
            return false;
        }
    }
}
