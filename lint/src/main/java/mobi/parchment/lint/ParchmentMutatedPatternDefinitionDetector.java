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
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.jetbrains.uast.UCallExpression;
import org.jetbrains.uast.UElement;
import org.jetbrains.uast.UExpression;
import org.jetbrains.uast.UExpressionList;
import org.jetbrains.uast.UMethod;
import org.jetbrains.uast.UNamedExpression;
import org.jetbrains.uast.UastCallKind;
import org.jetbrains.uast.visitor.AbstractUastVisitor;

/**
 * Warns when {@code GridPatternGroupDefinition.add(...)} is invoked after the definition has
 * already been registered with {@code addGridPatternGroupDefinition}, {@code SectionLayout.mosaic},
 * or {@code ParchmentPattern}.
 */
public final class ParchmentMutatedPatternDefinitionDetector extends Detector
        implements SourceCodeScanner {

    public static final Issue ISSUE =
            Issue.create(
                    "ParchmentMutatedPatternDefinition",
                    "GridPatternGroupDefinition mutated after registration",
                    "GridPatternGroupDefinition must be treated as immutable once registered with"
                            + " addGridPatternGroupDefinition, SectionLayout.mosaic, or"
                            + " ParchmentPattern. Mutating it afterwards can desynchronize cached"
                            + " pattern geometry and cell lookup tables.",
                    Category.CORRECTNESS,
                    7,
                    Severity.WARNING,
                    new Implementation(
                            ParchmentMutatedPatternDefinitionDetector.class,
                            Scope.JAVA_FILE_SCOPE));

    private static final Set<String> REGISTRATION_METHODS =
            Collections.unmodifiableSet(
                    new HashSet<String>(
                            Arrays.asList(
                                    "addGridPatternGroupDefinition",
                                    "mosaic",
                                    "ParchmentPattern")));

    private static final Set<String> DEFINITION_TYPES =
            Collections.unmodifiableSet(
                    new HashSet<String>(
                            Arrays.asList(
                                    "mobi.parchment.widget.adapterview.gridpatternview"
                                            + ".GridPatternGroupDefinition",
                                    "GridPatternGroupDefinition")));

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
        if (type != null) {
            return ParchmentLintSupport.isTypeAssignableTo(type, DEFINITION_TYPES);
        }
        return true;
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
            body.accept(new RegistrationMutationVisitor(mContext));
        }
    }

    private static final class RegistrationMutationVisitor extends AbstractUastVisitor {
        private final JavaContext mContext;
        private final Set<String> mRegisteredDefinitions = new HashSet<String>();

        RegistrationMutationVisitor(final JavaContext context) {
            mContext = context;
        }

        @Override
        public boolean visitCallExpression(final UCallExpression node) {
            final String name = ParchmentLintSupport.callName(node);
            if (name == null) {
                return false;
            }
            if (REGISTRATION_METHODS.contains(name)) {
                final List<UExpression> args = node.getValueArguments();
                for (int i = 0; i < args.size(); i++) {
                    recordRegisteredArg(args.get(i));
                }
                return false;
            }
            if ("add".equals(name)) {
                final UExpression receiver = node.getReceiver();
                final String key =
                        receiver != null ? ParchmentLintSupport.resolveVariableKey(receiver) : null;
                if (key != null
                        && mRegisteredDefinitions.contains(key)
                        && isPatternDefinitionReceiver(receiver)) {
                    mContext.report(
                            ISSUE,
                            node,
                            mContext.getLocation(node),
                            "Do not call add(...) on a GridPatternGroupDefinition after"
                                    + " registering it with addGridPatternGroupDefinition or"
                                    + " SectionLayout.mosaic.");
                }
            }
            return false;
        }

        private void recordRegisteredArg(final UExpression rawArg) {
            final UExpression arg =
                    rawArg instanceof UNamedExpression
                            ? ((UNamedExpression) rawArg).getExpression()
                            : ParchmentLintSupport.unwrapParentheses(rawArg);
            if (arg instanceof UExpressionList) {
                final List<UExpression> items = ((UExpressionList) arg).getExpressions();
                for (int i = 0; i < items.size(); i++) {
                    recordRegisteredArg(items.get(i));
                }
                return;
            }
            if (arg instanceof UCallExpression) {
                final UCallExpression call = (UCallExpression) arg;
                if (UastCallKind.NEW_ARRAY_WITH_INITIALIZER.equals(call.getKind())) {
                    final List<UExpression> items = call.getValueArguments();
                    for (int i = 0; i < items.size(); i++) {
                        recordRegisteredArg(items.get(i));
                    }
                    return;
                }
            }
            if (isPatternDefinitionReceiver(arg)) {
                final String key = ParchmentLintSupport.resolveVariableKey(arg);
                if (key != null) {
                    mRegisteredDefinitions.add(key);
                }
            }
        }
    }
}
