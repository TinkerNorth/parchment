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
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiMethod;
import java.util.Collections;
import java.util.List;
import org.jetbrains.uast.UBinaryExpression;
import org.jetbrains.uast.UCallExpression;
import org.jetbrains.uast.UClass;
import org.jetbrains.uast.UElement;
import org.jetbrains.uast.UExpression;
import org.jetbrains.uast.ULambdaExpression;
import org.jetbrains.uast.ULocalVariable;
import org.jetbrains.uast.UMethod;
import org.jetbrains.uast.UReferenceExpression;
import org.jetbrains.uast.UReturnExpression;
import org.jetbrains.uast.UTryExpression;
import org.jetbrains.uast.UastBinaryOperator;
import org.jetbrains.uast.UastUtils;
import org.jetbrains.uast.visitor.AbstractUastVisitor;

/**
 * Warns when {@code AdpfWorkloadHintSink.create(...)} is invoked without closing the sink in the
 * enclosing method, class lifecycle, {@code try}-with-resources / {@code use}, or {@code
 * DisposableEffect}.
 */
public final class ParchmentUnclosedAdpfSinkDetector extends Detector implements SourceCodeScanner {

    public static final Issue ISSUE =
            Issue.create(
                    "ParchmentUnclosedAdpfSink",
                    "AdpfWorkloadHintSink created without close()",
                    "AdpfWorkloadHintSink holds native ADPF PerformanceHint resources and must be"
                            + " closed via close() when the host view or screen is torn down (for"
                            + " example in onDestroy(), onDetachedFromWindow(), try-with-resources,"
                            + " Kotlin use { }, or DisposableEffect.onDispose).",
                    Category.CORRECTNESS,
                    7,
                    Severity.WARNING,
                    new Implementation(
                            ParchmentUnclosedAdpfSinkDetector.class, Scope.JAVA_FILE_SCOPE));

    private static final String ADPF_SINK_FQCN = "mobi.parchment.adpf.AdpfWorkloadHintSink";
    private static final String ADPF_SINK_SIMPLE = "AdpfWorkloadHintSink";

    @Override
    public List<Class<? extends UElement>> getApplicableUastTypes() {
        return Collections.<Class<? extends UElement>>singletonList(UCallExpression.class);
    }

    @Override
    public UElementHandler createUastHandler(final JavaContext context) {
        return new UnclosedAdpfSinkHandler(context);
    }

    private static boolean isAdpfCreateCall(final UCallExpression call) {
        if (!"create".equals(ParchmentLintSupport.callName(call))) {
            return false;
        }
        final PsiMethod resolved = call.resolve();
        if (resolved != null) {
            final PsiClass owner = resolved.getContainingClass();
            if (owner != null) {
                final String qualified = owner.getQualifiedName();
                final String simple = owner.getName();
                return ADPF_SINK_FQCN.equals(qualified) || ADPF_SINK_SIMPLE.equals(simple);
            }
        }
        final UExpression receiver = call.getReceiver();
        if (receiver != null) {
            final String text = receiver.asSourceString();
            return ADPF_SINK_SIMPLE.equals(text) || ADPF_SINK_FQCN.equals(text);
        }
        return false;
    }

    private static boolean isReturnedToCaller(final UCallExpression call) {
        final UElement parent = call.getUastParent();
        if (parent instanceof UReturnExpression) {
            return isMethodReturn((UReturnExpression) parent);
        }
        if (parent instanceof UExpression && parent.getUastParent() instanceof UReturnExpression) {
            return isMethodReturn((UReturnExpression) parent.getUastParent());
        }
        return false;
    }

    private static boolean isMethodReturn(final UReturnExpression returnExpr) {
        final UElement target = returnExpr.getJumpTarget();
        if (target instanceof ULambdaExpression) {
            return false;
        }
        if (target instanceof UMethod) {
            return true;
        }
        return UastUtils.getParentOfType(returnExpr, ULambdaExpression.class, true) == null;
    }

    private static boolean isInsideUseOrTryWithResources(final UCallExpression call) {
        UElement current = call.getUastParent();
        while (current != null && !(current instanceof UMethod)) {
            if (current instanceof UCallExpression) {
                if ("use".equals(ParchmentLintSupport.callName((UCallExpression) current))) {
                    return true;
                }
            }
            if (current instanceof UTryExpression && ((UTryExpression) current).getHasResources()) {
                return true;
            }
            current = current.getUastParent();
        }
        return false;
    }

    private static boolean hasCloseInScope(final UElement scope, final String targetName) {
        if (scope == null) {
            return false;
        }
        final CloseCallFinder finder = new CloseCallFinder(targetName);
        scope.accept(finder);
        return finder.isClosed();
    }

    private static boolean hasDisposableEffectClose(final UElement scope, final String targetName) {
        if (scope == null) {
            return false;
        }
        final DisposableEffectCloseFinder finder = new DisposableEffectCloseFinder(targetName);
        scope.accept(finder);
        return finder.isClosed();
    }

    private static String assignedTargetName(final UCallExpression call) {
        UElement current = call.getUastParent();
        while (current != null && !(current instanceof UMethod)) {
            if (current instanceof ULocalVariable) {
                return ((ULocalVariable) current).getName();
            }
            if (current instanceof UBinaryExpression) {
                final UBinaryExpression binary = (UBinaryExpression) current;
                if (UastBinaryOperator.ASSIGN.equals(binary.getOperator())) {
                    return ParchmentLintSupport.simpleReferenceName(binary.getLeftOperand());
                }
            }
            current = current.getUastParent();
        }
        return null;
    }

    private static boolean isAssignedToField(final UCallExpression call) {
        UElement current = call.getUastParent();
        while (current != null && !(current instanceof UMethod)) {
            if (current instanceof UBinaryExpression) {
                final UBinaryExpression binary = (UBinaryExpression) current;
                if (UastBinaryOperator.ASSIGN.equals(binary.getOperator())) {
                    final UExpression left = binary.getLeftOperand();
                    if (left instanceof UReferenceExpression) {
                        return ((UReferenceExpression) left).resolve() instanceof PsiField;
                    }
                    final String text = left.asSourceString();
                    return text.startsWith("this.") || text.startsWith("m");
                }
            }
            current = current.getUastParent();
        }
        return false;
    }

    private static final class CloseCallFinder extends AbstractUastVisitor {
        private final String mTargetName;
        private boolean mClosed;

        CloseCallFinder(final String targetName) {
            mTargetName = targetName;
        }

        boolean isClosed() {
            return mClosed;
        }

        @Override
        public boolean visitCallExpression(final UCallExpression node) {
            if (mClosed) {
                return true;
            }
            if ("close".equals(ParchmentLintSupport.callName(node))) {
                if (mTargetName == null) {
                    mClosed = true;
                    return true;
                }
                final UExpression receiver = node.getReceiver();
                final String receiverName =
                        receiver != null
                                ? ParchmentLintSupport.simpleReferenceName(receiver)
                                : null;
                if (mTargetName.equals(receiverName)
                        || (receiver != null && receiver.asSourceString().endsWith(mTargetName))) {
                    mClosed = true;
                    return true;
                }
            }
            return false;
        }
    }

    private static final class DisposableEffectCloseFinder extends AbstractUastVisitor {
        private final String mTargetName;
        private boolean mClosed;

        DisposableEffectCloseFinder(final String targetName) {
            mTargetName = targetName;
        }

        boolean isClosed() {
            return mClosed;
        }

        @Override
        public boolean visitCallExpression(final UCallExpression node) {
            if (mClosed) {
                return true;
            }
            if ("DisposableEffect".equals(ParchmentLintSupport.callName(node))) {
                if (hasCloseInScope(node, mTargetName)) {
                    mClosed = true;
                    return true;
                }
            }
            return false;
        }
    }

    private static final class UnclosedAdpfSinkHandler extends UElementHandler {
        private final JavaContext mContext;

        UnclosedAdpfSinkHandler(final JavaContext context) {
            mContext = context;
        }

        @Override
        public void visitCallExpression(final UCallExpression node) {
            if (!isAdpfCreateCall(node)) {
                return;
            }
            if (isReturnedToCaller(node) || isInsideUseOrTryWithResources(node)) {
                return;
            }
            final String targetName = assignedTargetName(node);
            final UMethod enclosingMethod = ParchmentLintSupport.enclosingMethod(node);
            if (hasCloseInScope(enclosingMethod, targetName)
                    || hasDisposableEffectClose(enclosingMethod, targetName)) {
                return;
            }
            if (isAssignedToField(node)) {
                final UClass enclosingClass = UastUtils.getParentOfType(node, UClass.class, false);
                if (hasCloseInScope(enclosingClass, targetName)) {
                    return;
                }
            }
            mContext.report(
                    ISSUE,
                    node,
                    mContext.getLocation(node),
                    "AdpfWorkloadHintSink.create(...) should be paired with close() in the"
                            + " enclosing lifecycle or DisposableEffect.");
        }
    }
}
