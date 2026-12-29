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
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiType;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import mobi.parchment.lint.UastComposeAndSymbolSupport.BranchOperations;
import org.jetbrains.uast.UBinaryExpression;
import org.jetbrains.uast.UCallExpression;
import org.jetbrains.uast.UElement;
import org.jetbrains.uast.UExpression;
import org.jetbrains.uast.UExpressionList;
import org.jetbrains.uast.UIfExpression;
import org.jetbrains.uast.UMethod;
import org.jetbrains.uast.UReferenceExpression;
import org.jetbrains.uast.USwitchExpression;
import org.jetbrains.uast.UastBinaryOperator;
import org.jetbrains.uast.UastCallKind;
import org.jetbrains.uast.visitor.AbstractUastVisitor;
import org.jetbrains.uast.visitor.UastVisitor;

/**
 * Warns when {@code GridPatternGroupDefinition.addGridPatternItemDefinition(...)} is invoked after
 * the definition has already been registered with {@code addGridPatternGroupDefinition}, {@code
 * SectionLayout.mosaic}, {@code PatternLayoutManager}, or {@code ParchmentPattern}.
 */
public final class ParchmentMutatedPatternDefinitionDetector extends Detector
        implements SourceCodeScanner {

    public static final Issue ISSUE =
            Issue.create(
                    "ParchmentMutatedPatternDefinition",
                    "GridPatternGroupDefinition mutated after registration",
                    "GridPatternGroupDefinition must be treated as immutable once registered with"
                            + " addGridPatternGroupDefinition, PatternLayoutManager,"
                            + " SectionLayout.mosaic, or ParchmentPattern. Mutating it afterwards"
                            + " via addGridPatternItemDefinition(...) can desynchronize cached"
                            + " pattern geometry and cell lookup tables.",
                    Category.CORRECTNESS,
                    7,
                    Severity.WARNING,
                    new Implementation(
                            ParchmentMutatedPatternDefinitionDetector.class,
                            Scope.JAVA_FILE_SCOPE));

    private static final String MUTATOR_METHOD = "addGridPatternItemDefinition";

    @Override
    public List<Class<? extends UElement>> getApplicableUastTypes() {
        return Collections.<Class<? extends UElement>>singletonList(UMethod.class);
    }

    @Override
    public UElementHandler createUastHandler(final JavaContext context) {
        return new MutatedPatternHandler(context);
    }

    private static boolean isPatternDefinitionReceiver(final UExpression receiver) {
        if (receiver == null) {
            return false;
        }
        final PsiType type = receiver.getExpressionType();
        return type != null
                && UastComposeAndSymbolSupport.isTypeAssignableTo(
                        type, ParchmentSymbolCatalog.PATTERN_DEFINITION_TYPES);
    }

    private static boolean isRegistrationCall(final UCallExpression call, final String name) {
        if (name != null && ParchmentSymbolCatalog.PATTERN_REGISTRATION_METHODS.contains(name)) {
            return true;
        }
        if (UastCallKind.CONSTRUCTOR_CALL.equals(call.getKind())) {
            final PsiType returnType = call.getReturnType();
            return returnType != null
                    && UastComposeAndSymbolSupport.isTypeAssignableTo(
                            returnType,
                            ParchmentSymbolCatalog.PATTERN_REGISTRATION_CONSTRUCTOR_TYPES);
        }
        return false;
    }

    private static boolean isListFactoryCall(final UCallExpression call) {
        final String name = UastCallAndSetterResolver.callName(call);
        if ("listOf".equals(name) || "mutableListOf".equals(name)) {
            return true;
        }
        if ("of".equals(name)) {
            return isReceiverOrOwnerNamed(call, "java.util.List", "List");
        }
        if ("asList".equals(name)) {
            return isReceiverOrOwnerNamed(call, "java.util.Arrays", "Arrays");
        }
        if ("singletonList".equals(name)) {
            return isReceiverOrOwnerNamed(call, "java.util.Collections", "Collections");
        }
        return false;
    }

    private static boolean isReceiverOrOwnerNamed(
            final UCallExpression call, final String fqcn, final String simpleName) {
        final PsiMethod resolved = call.resolve();
        if (resolved != null) {
            final PsiClass owner = resolved.getContainingClass();
            if (owner != null) {
                return fqcn.equals(owner.getQualifiedName()) || simpleName.equals(owner.getName());
            }
        }
        final UExpression receiver = UastCallAndSetterResolver.explicitReceiver(call);
        if (receiver != null) {
            final String text = receiver.asSourceString();
            return fqcn.equals(text) || simpleName.equals(text);
        }
        return false;
    }

    private static final class MutatedPatternHandler extends UElementHandler {
        private final JavaContext mContext;

        MutatedPatternHandler(final JavaContext context) {
            mContext = context;
        }

        @Override
        public void visitMethod(final UMethod node) {
            final UExpression body = node.getUastBody();
            if (body == null) {
                return;
            }
            body.accept(new RegistrationMutationVisitor(mContext, new HashSet<String>()));
        }
    }

    private static final class RegistrationMutationVisitor extends AbstractUastVisitor
            implements BranchOperations<Set<String>> {
        private final JavaContext mContext;
        private final Set<String> mRegisteredDefinitions;

        RegistrationMutationVisitor(
                final JavaContext context, final Set<String> registeredDefinitions) {
            mContext = context;
            mRegisteredDefinitions = registeredDefinitions;
        }

        @Override
        public Set<String> copyState(final Set<String> state) {
            return new HashSet<String>(state);
        }

        @Override
        public UastVisitor createBranchVisitor(final Set<String> branchState) {
            return new RegistrationMutationVisitor(mContext, branchState);
        }

        @Override
        public void mergeInto(
                final Set<String> target,
                final List<Set<String>> survivingBranchStates,
                final boolean hasDefaultBranch) {
            if (survivingBranchStates.isEmpty()) {
                return;
            }
            final Set<String> intersection = new HashSet<String>(survivingBranchStates.get(0));
            for (int i = 1; i < survivingBranchStates.size(); i++) {
                intersection.retainAll(survivingBranchStates.get(i));
            }
            if (!hasDefaultBranch) {
                intersection.retainAll(target);
            }
            target.clear();
            target.addAll(intersection);
        }

        @Override
        public boolean visitBinaryExpression(final UBinaryExpression node) {
            if (UastBinaryOperator.ASSIGN.equals(node.getOperator())) {
                node.getRightOperand().accept(this);
                final UExpression left =
                        UastCallAndSetterResolver.unwrapParentheses(node.getLeftOperand());
                if (left instanceof UReferenceExpression && !mRegisteredDefinitions.isEmpty()) {
                    final String key = UastComposeAndSymbolSupport.resolveVariableKey(left);
                    if (key != null) {
                        mRegisteredDefinitions.remove(key);
                    }
                }
                return true;
            }
            return false;
        }

        @Override
        public boolean visitIfExpression(final UIfExpression node) {
            UastComposeAndSymbolSupport.visitIfBranches(node, this, mRegisteredDefinitions, this);
            return true;
        }

        @Override
        public boolean visitSwitchExpression(final USwitchExpression node) {
            UastComposeAndSymbolSupport.visitSwitchBranches(
                    node, this, mRegisteredDefinitions, this);
            return true;
        }

        @Override
        public boolean visitCallExpression(final UCallExpression node) {
            final String name = UastCallAndSetterResolver.callName(node);
            if (isRegistrationCall(node, name)) {
                final UExpression receiver = node.getReceiver();
                if (receiver != null) {
                    receiver.accept(this);
                }
                final List<UExpression> args = node.getValueArguments();
                for (int i = 0; i < args.size(); i++) {
                    args.get(i).accept(this);
                }
                for (int i = 0; i < args.size(); i++) {
                    recordRegisteredArg(args.get(i));
                }
                return true;
            }
            if (MUTATOR_METHOD.equals(name)) {
                final UExpression receiver = UastCallAndSetterResolver.explicitReceiver(node);
                final String key =
                        receiver != null
                                ? UastComposeAndSymbolSupport.resolveVariableKey(receiver)
                                : null;
                if (key != null
                        && mRegisteredDefinitions.contains(key)
                        && isPatternDefinitionReceiver(receiver)) {
                    mContext.report(
                            ISSUE,
                            node,
                            mContext.getLocation(node),
                            "Do not call addGridPatternItemDefinition(...) on a"
                                    + " GridPatternGroupDefinition after registering it with"
                                    + " addGridPatternGroupDefinition, PatternLayoutManager, or"
                                    + " SectionLayout.mosaic.");
                }
            }
            return false;
        }

        private void recordRegisteredArg(final UExpression rawArg) {
            final UExpression arg = UastCallAndSetterResolver.unwrapArgument(rawArg);
            if (arg instanceof UExpressionList) {
                final List<UExpression> items = ((UExpressionList) arg).getExpressions();
                for (int i = 0; i < items.size(); i++) {
                    recordRegisteredArg(items.get(i));
                }
                return;
            }
            final UExpression unwrappedCall = UastCallAndSetterResolver.unwrapCallExpression(arg);
            if (unwrappedCall instanceof UCallExpression) {
                final UCallExpression call = (UCallExpression) unwrappedCall;
                if (UastCallKind.NEW_ARRAY_WITH_INITIALIZER.equals(call.getKind())
                        || isListFactoryCall(call)) {
                    final List<UExpression> items = call.getValueArguments();
                    for (int i = 0; i < items.size(); i++) {
                        recordRegisteredArg(items.get(i));
                    }
                    return;
                }
            }
            if (isPatternDefinitionReceiver(arg)) {
                final String key = UastComposeAndSymbolSupport.resolveVariableKey(arg);
                if (key != null) {
                    mRegisteredDefinitions.add(key);
                }
            }
        }
    }
}
