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
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.uast.UBlockExpression;
import org.jetbrains.uast.UCallExpression;
import org.jetbrains.uast.UElement;
import org.jetbrains.uast.UExpression;
import org.jetbrains.uast.UIfExpression;
import org.jetbrains.uast.ULambdaExpression;
import org.jetbrains.uast.UNamedExpression;
import org.jetbrains.uast.USwitchExpression;
import org.jetbrains.uast.visitor.AbstractUastVisitor;

/**
 * Flags passing the same single-owner Parchment controller or {@code ParchmentState} instance to
 * two sibling {@code Parchment*} / {@code LazyParchment*} hosts in the same non-exclusive block.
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
                    "ParchmentHostController subclasses and ParchmentState enforce strict"
                            + " single-owner attachment and throw IllegalStateException when"
                            + " attached to two active hosts simultaneously. Create a dedicated"
                            + " controller or state per sibling host.",
                    Category.CORRECTNESS,
                    9,
                    Severity.ERROR,
                    new Implementation(
                            ParchmentDuplicateHostControllerDetector.class, Scope.JAVA_FILE_SCOPE));

    private static final String SHARED_STATE_STORE_SIMPLE = "ShelfStateStore";
    private static final String SHARED_STATE_STORE_FQCN =
            "mobi.parchment.widget.adapterview.ShelfStateStore";

    @Override
    public List<Class<? extends UElement>> getApplicableUastTypes() {
        return Collections.<Class<? extends UElement>>singletonList(UBlockExpression.class);
    }

    @Override
    public UElementHandler createUastHandler(final JavaContext context) {
        return new DuplicateControllerBlockHandler(context);
    }

    private static boolean isSingleOwnerControllerArg(
            final UCallExpression call, final UExpression rawArg) {
        final UExpression value =
                rawArg instanceof UNamedExpression
                        ? ((UNamedExpression) rawArg).getExpression()
                        : rawArg;
        final PsiType type = value.getExpressionType();
        if (type != null) {
            final String canonical = type.getCanonicalText();
            if (SHARED_STATE_STORE_FQCN.equals(canonical)
                    || SHARED_STATE_STORE_SIMPLE.equals(canonical)) {
                return false;
            }
            if (ParchmentLintSupport.isTypeAssignableTo(
                    type, ParchmentLintSupport.SINGLE_OWNER_CONTROLLER_TYPES)) {
                return true;
            }
            if (canonical.endsWith("Controller") || canonical.endsWith(".ParchmentState")) {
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

    private static boolean isLayoutContainerLambda(final UElement element) {
        if (!(element instanceof ULambdaExpression)) {
            return false;
        }
        final UElement parent = element.getUastParent();
        if (!(parent instanceof UCallExpression)) {
            return false;
        }
        final String name = ParchmentLintSupport.callName((UCallExpression) parent);
        return "Column".equals(name) || "Row".equals(name) || "Box".equals(name);
    }

    private static final class DuplicateControllerBlockHandler extends UElementHandler {
        private final JavaContext mContext;

        DuplicateControllerBlockHandler(final JavaContext context) {
            mContext = context;
        }

        @Override
        public void visitBlockExpression(final UBlockExpression node) {
            if (isLayoutContainerLambda(node.getUastParent())) {
                return;
            }
            final Map<String, UCallExpression> seenByOwner = new HashMap<String, UCallExpression>();
            final List<UExpression> expressions = node.getExpressions();
            for (int i = 0; i < expressions.size(); i++) {
                expressions.get(i).accept(new NonBranchingHostScanner(mContext, seenByOwner));
            }
        }
    }

    private static final class NonBranchingHostScanner extends AbstractUastVisitor {
        private final JavaContext mContext;
        private final Map<String, UCallExpression> mSeenByOwner;

        NonBranchingHostScanner(
                final JavaContext context, final Map<String, UCallExpression> seenByOwner) {
            mContext = context;
            mSeenByOwner = seenByOwner;
        }

        @Override
        public boolean visitIfExpression(final UIfExpression node) {
            return true;
        }

        @Override
        public boolean visitSwitchExpression(final USwitchExpression node) {
            return true;
        }

        @Override
        public boolean visitLambdaExpression(final ULambdaExpression node) {
            return !isLayoutContainerLambda(node);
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
                final UExpression value =
                        rawArg instanceof UNamedExpression
                                ? ((UNamedExpression) rawArg).getExpression()
                                : rawArg;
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
