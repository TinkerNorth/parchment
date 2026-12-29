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
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiMember;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiNamedElement;
import com.intellij.psi.PsiType;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.jetbrains.kotlin.name.FqName;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtProperty;
import org.jetbrains.uast.UAnnotated;
import org.jetbrains.uast.UBinaryExpression;
import org.jetbrains.uast.UBlockExpression;
import org.jetbrains.uast.UCallExpression;
import org.jetbrains.uast.UClass;
import org.jetbrains.uast.UDeclarationsExpression;
import org.jetbrains.uast.UElement;
import org.jetbrains.uast.UExpression;
import org.jetbrains.uast.UField;
import org.jetbrains.uast.UFile;
import org.jetbrains.uast.ULambdaExpression;
import org.jetbrains.uast.ULocalVariable;
import org.jetbrains.uast.UMethod;
import org.jetbrains.uast.UParenthesizedExpression;
import org.jetbrains.uast.UPostfixExpression;
import org.jetbrains.uast.UQualifiedReferenceExpression;
import org.jetbrains.uast.UReferenceExpression;
import org.jetbrains.uast.UReturnExpression;
import org.jetbrains.uast.UThisExpression;
import org.jetbrains.uast.UTryExpression;
import org.jetbrains.uast.UVariable;
import org.jetbrains.uast.UastBinaryOperator;
import org.jetbrains.uast.UastUtils;
import org.jetbrains.uast.visitor.AbstractUastVisitor;

/**
 * Warns when {@code AdpfWorkloadHintSink.create()} is invoked without closing the sink in the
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
    private static final String DELEGATE_FIELD_SUFFIX = "$delegate";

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

    private static boolean isReceiverPreservingScopeCall(final UElement element) {
        if (!(element instanceof UCallExpression)) {
            return false;
        }
        final String name = ParchmentLintSupport.callName((UCallExpression) element);
        return "also".equals(name) || "apply".equals(name);
    }

    private static UElement unwrapReceiverPreservingScopeParent(
            final UElement current, final UElement parent) {
        if (parent instanceof UQualifiedReferenceExpression) {
            final UQualifiedReferenceExpression qualified = (UQualifiedReferenceExpression) parent;
            if (qualified.getReceiver() == current
                    && isReceiverPreservingScopeCall(qualified.getSelector())) {
                return qualified;
            }
        }
        if (parent instanceof UCallExpression
                && ((UCallExpression) parent).getReceiver() == current
                && isReceiverPreservingScopeCall(parent)) {
            return parent;
        }
        return null;
    }

    private static String normalizeDelegateName(final String rawName) {
        if (rawName != null
                && rawName.endsWith(DELEGATE_FIELD_SUFFIX)
                && rawName.length() > DELEGATE_FIELD_SUFFIX.length()) {
            return rawName.substring(0, rawName.length() - DELEGATE_FIELD_SUFFIX.length());
        }
        return rawName;
    }

    private static UElement outermostCreateExpression(final UCallExpression call) {
        UElement current = call;
        while (current != null) {
            final UElement parent = current.getUastParent();
            if (parent instanceof UParenthesizedExpression) {
                current = parent;
            } else if (parent instanceof UQualifiedReferenceExpression
                    && ((UQualifiedReferenceExpression) parent).getSelector() == current) {
                current = parent;
            } else {
                final UElement scopeParent = unwrapReceiverPreservingScopeParent(current, parent);
                if (scopeParent != null) {
                    current = scopeParent;
                } else {
                    break;
                }
            }
        }
        return current;
    }

    private static boolean isReturnedDirectly(final UCallExpression call) {
        final UElement expr = outermostCreateExpression(call);
        final UElement parent = expr.getUastParent();
        if (parent instanceof UReturnExpression) {
            return isMethodReturn((UReturnExpression) parent);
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
        final UElement expr = outermostCreateExpression(call);
        final UElement parent = expr.getUastParent();
        if (parent instanceof UQualifiedReferenceExpression) {
            final UQualifiedReferenceExpression qualified = (UQualifiedReferenceExpression) parent;
            if (qualified.getReceiver() == expr
                    && qualified.getSelector() instanceof UCallExpression
                    && "use"
                            .equals(
                                    ParchmentLintSupport.callName(
                                            (UCallExpression) qualified.getSelector()))) {
                return true;
            }
        }
        if (parent instanceof UCallExpression) {
            final UCallExpression parentCall = (UCallExpression) parent;
            if ("use".equals(ParchmentLintSupport.callName(parentCall))
                    && parentCall.getReceiver() == expr) {
                return true;
            }
        }
        if (parent instanceof UTryExpression) {
            return containsResource((UTryExpression) parent, expr);
        }
        if (parent instanceof UVariable) {
            final UElement varParent = parent.getUastParent();
            if (varParent instanceof UTryExpression) {
                return containsResource((UTryExpression) varParent, parent);
            }
            if (varParent instanceof UDeclarationsExpression
                    && varParent.getUastParent() instanceof UTryExpression) {
                final UTryExpression tryExpr = (UTryExpression) varParent.getUastParent();
                return containsResource(tryExpr, parent) || containsResource(tryExpr, varParent);
            }
        }
        return false;
    }

    private static boolean containsResource(
            final UTryExpression tryExpr, final UElement candidate) {
        final List<UAnnotated> resources = tryExpr.getResources();
        for (int i = 0; i < resources.size(); i++) {
            final UAnnotated resource = resources.get(i);
            if (resource == candidate) {
                return true;
            }
            if (resource instanceof UDeclarationsExpression) {
                final List<?> decls = ((UDeclarationsExpression) resource).getDeclarations();
                if (decls.contains(candidate)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isRememberWrapperLambda(final ULambdaExpression lambda) {
        final UCallExpression enclosing = ParchmentLintSupport.enclosingCallForLambda(lambda);
        if (enclosing == null) {
            return false;
        }
        final String name = ParchmentLintSupport.callName(enclosing);
        return "remember".equals(name) || "rememberSaveable".equals(name) || "lazy".equals(name);
    }

    private static SinkTarget resolveSinkTarget(final UCallExpression call) {
        UElement current = outermostCreateExpression(call);
        while (current != null) {
            final UElement parent = current.getUastParent();
            if (parent instanceof UParenthesizedExpression
                    || (parent instanceof UQualifiedReferenceExpression
                            && ((UQualifiedReferenceExpression) parent).getSelector() == current)) {
                current = parent;
                continue;
            }
            final UElement scopeParent = unwrapReceiverPreservingScopeParent(current, parent);
            if (scopeParent != null) {
                current = scopeParent;
                continue;
            }
            if (parent instanceof UReturnExpression) {
                final UReturnExpression ret = (UReturnExpression) parent;
                final UElement jumpTarget = ret.getJumpTarget();
                if (jumpTarget instanceof ULambdaExpression
                        && isRememberWrapperLambda((ULambdaExpression) jumpTarget)) {
                    current =
                            ParchmentLintSupport.enclosingCallForLambda(
                                    (ULambdaExpression) jumpTarget);
                    continue;
                }
                final UElement retParent = ret.getUastParent();
                if (retParent instanceof UBlockExpression
                        && retParent.getUastParent() instanceof ULambdaExpression
                        && isRememberWrapperLambda((ULambdaExpression) retParent.getUastParent())) {
                    current =
                            ParchmentLintSupport.enclosingCallForLambda(
                                    (ULambdaExpression) retParent.getUastParent());
                    continue;
                }
                return SinkTarget.NONE;
            }
            if (parent instanceof UBlockExpression) {
                final UElement blockParent = parent.getUastParent();
                if (blockParent instanceof ULambdaExpression
                        && isRememberWrapperLambda((ULambdaExpression) blockParent)) {
                    current =
                            ParchmentLintSupport.enclosingCallForLambda(
                                    (ULambdaExpression) blockParent);
                    continue;
                }
                return SinkTarget.NONE;
            }
            if (parent instanceof ULambdaExpression) {
                final ULambdaExpression lambda = (ULambdaExpression) parent;
                if (isRememberWrapperLambda(lambda)) {
                    current = ParchmentLintSupport.enclosingCallForLambda(lambda);
                    continue;
                }
                return SinkTarget.NONE;
            }
            if (parent instanceof UField) {
                final UField field = (UField) parent;
                final String name = normalizeDelegateName(field.getName());
                PsiElement psi = field.getSourcePsi();
                if (psi == null) {
                    psi = field.getJavaPsi();
                }
                final String key =
                        name != null ? ParchmentLintSupport.psiElementKey(psi, name) : null;
                final UClass ownerClass = UastUtils.getParentOfType(field, UClass.class, true);
                final String ownerFqn = ownerClass != null ? ownerClass.getQualifiedName() : null;
                return name != null ? SinkTarget.field(name, key, ownerFqn) : SinkTarget.NONE;
            }
            if (parent instanceof ULocalVariable) {
                final ULocalVariable local = (ULocalVariable) parent;
                final String name = normalizeDelegateName(local.getName());
                PsiElement psi = local.getSourcePsi();
                if (psi == null) {
                    psi = local.getJavaPsi();
                }
                final String key =
                        name != null ? ParchmentLintSupport.psiElementKey(psi, name) : null;
                return name != null && key != null ? SinkTarget.local(name, key) : SinkTarget.NONE;
            }
            if (parent instanceof UBinaryExpression) {
                final UBinaryExpression binary = (UBinaryExpression) parent;
                if (UastBinaryOperator.ASSIGN.equals(binary.getOperator())
                        && isSameOrChild(binary.getRightOperand(), current)) {
                    return resolveAssignmentTarget(binary.getLeftOperand());
                }
                return SinkTarget.NONE;
            }
            return SinkTarget.NONE;
        }
        return SinkTarget.NONE;
    }

    private static boolean isSameOrChild(final UElement ancestor, final UElement target) {
        UElement current = target;
        while (current != null) {
            if (current == ancestor) {
                return true;
            }
            if (current instanceof UParenthesizedExpression
                    || current instanceof UQualifiedReferenceExpression) {
                current = current.getUastParent();
            } else {
                return false;
            }
        }
        return false;
    }

    private static UExpression unwrapReceiver(final UExpression raw) {
        UExpression current = raw;
        while (current != null) {
            if (current instanceof UParenthesizedExpression) {
                current = ((UParenthesizedExpression) current).getExpression();
            } else if (current instanceof UPostfixExpression
                    && "!!".equals(((UPostfixExpression) current).getOperator().getText())) {
                current = ((UPostfixExpression) current).getOperand();
            } else {
                break;
            }
        }
        return current;
    }

    private static String receiverTypeQualifiedName(final UExpression receiver) {
        if (receiver == null) {
            return null;
        }
        final PsiType type = receiver.getExpressionType();
        if (type instanceof PsiClassType) {
            final PsiClass resolved = ((PsiClassType) type).resolve();
            if (resolved != null && resolved.getQualifiedName() != null) {
                return resolved.getQualifiedName();
            }
            return ((PsiClassType) type).getClassName();
        }
        return null;
    }

    private static String ktPropertyOwnerFqn(final KtProperty ktProperty) {
        PsiElement parent = ktProperty.getParent();
        while (parent != null) {
            if (parent instanceof KtClassOrObject) {
                final FqName fqName = ((KtClassOrObject) parent).getFqName();
                return fqName != null ? fqName.asString() : ((KtClassOrObject) parent).getName();
            }
            parent = parent.getParent();
        }
        return null;
    }

    private static SinkTarget resolveAssignmentTarget(final UExpression rawLeft) {
        final UExpression left = unwrapReceiver(rawLeft);
        boolean explicitThis = false;
        boolean qualifiedMember = false;
        UExpression qualifiedReceiver = null;
        UExpression leaf = left;
        if (left instanceof UQualifiedReferenceExpression) {
            final UQualifiedReferenceExpression qualified = (UQualifiedReferenceExpression) left;
            final UExpression rec = unwrapReceiver(qualified.getReceiver());
            if (rec instanceof UThisExpression) {
                explicitThis = true;
                leaf = qualified.getSelector();
            } else {
                qualifiedMember = true;
                qualifiedReceiver = rec;
                leaf = qualified.getSelector();
            }
        }
        if (!(leaf instanceof UReferenceExpression)) {
            return SinkTarget.NONE;
        }
        final UReferenceExpression ref = (UReferenceExpression) leaf;
        final PsiElement rawResolved = ref.resolve();
        final PsiElement canonical = ParchmentLintSupport.canonicalPsiElement(rawResolved);
        if (canonical instanceof KtProperty) {
            final KtProperty ktProperty = (KtProperty) canonical;
            final String name = ktProperty.getName();
            if (name == null) {
                return SinkTarget.NONE;
            }
            final String key = ParchmentLintSupport.psiElementKey(ktProperty, name);
            if (ktProperty.isLocal() && !qualifiedMember) {
                return SinkTarget.local(name, key);
            }
            String ownerFqn = null;
            if (rawResolved instanceof PsiMember) {
                final PsiClass owner = ((PsiMember) rawResolved).getContainingClass();
                ownerFqn = owner != null ? owner.getQualifiedName() : null;
            }
            if (ownerFqn == null) {
                ownerFqn = ktPropertyOwnerFqn(ktProperty);
            }
            if (ownerFqn == null && !qualifiedMember) {
                final UClass owner = UastUtils.getParentOfType(rawLeft, UClass.class, false);
                ownerFqn = owner != null ? owner.getQualifiedName() : null;
            }
            if (ownerFqn == null && qualifiedMember) {
                ownerFqn = receiverTypeQualifiedName(qualifiedReceiver);
            }
            return qualifiedMember
                    ? SinkTarget.qualifiedField(name, key, ownerFqn)
                    : SinkTarget.field(name, key, ownerFqn);
        }
        if (canonical instanceof PsiField) {
            final PsiField field = (PsiField) canonical;
            final String name = field.getName();
            final String key = ParchmentLintSupport.psiElementKey(field, name);
            final PsiClass owner = field.getContainingClass();
            final String ownerFqn =
                    owner != null
                            ? owner.getQualifiedName()
                            : (qualifiedMember
                                    ? receiverTypeQualifiedName(qualifiedReceiver)
                                    : null);
            return qualifiedMember
                    ? SinkTarget.qualifiedField(name, key, ownerFqn)
                    : SinkTarget.field(name, key, ownerFqn);
        }
        if (rawResolved instanceof PsiMethod) {
            final PsiMethod method = (PsiMethod) rawResolved;
            final String propName = propertyNameFromAccessor(method);
            if (propName != null) {
                final PsiClass owner = method.getContainingClass();
                final String ownerFqn =
                        owner != null
                                ? owner.getQualifiedName()
                                : (qualifiedMember
                                        ? receiverTypeQualifiedName(qualifiedReceiver)
                                        : null);
                final PsiField backingField =
                        owner != null ? owner.findFieldByName(propName, true) : null;
                final String key =
                        backingField != null
                                ? ParchmentLintSupport.psiElementKey(backingField, propName)
                                : (ownerFqn != null ? ownerFqn + "#" + propName : propName);
                return qualifiedMember
                        ? SinkTarget.qualifiedField(propName, key, ownerFqn)
                        : SinkTarget.field(propName, key, ownerFqn);
            }
        }
        if (qualifiedMember) {
            final String name = ParchmentLintSupport.simpleReferenceName(leaf);
            final String ownerFqn = receiverTypeQualifiedName(qualifiedReceiver);
            return name != null ? SinkTarget.qualifiedField(name, null, ownerFqn) : SinkTarget.NONE;
        }
        if (explicitThis) {
            final String name = ParchmentLintSupport.simpleReferenceName(leaf);
            final UClass owner = UastUtils.getParentOfType(rawLeft, UClass.class, false);
            return name != null
                    ? SinkTarget.field(name, null, owner != null ? owner.getQualifiedName() : null)
                    : SinkTarget.NONE;
        }
        final String key = ParchmentLintSupport.resolveVariableKey(leaf);
        final String name = ParchmentLintSupport.simpleReferenceName(leaf);
        if (name != null && key != null) {
            return SinkTarget.local(name, key);
        }
        return SinkTarget.NONE;
    }

    private static String propertyNameFromAccessor(final PsiMethod method) {
        final String methodName = method.getName();
        if (methodName.startsWith("set")
                && methodName.length() > 3
                && Character.isUpperCase(methodName.charAt(3))
                && method.getParameterList().getParametersCount() == 1) {
            return decapitalize(methodName.substring(3));
        }
        if (methodName.startsWith("get")
                && methodName.length() > 3
                && Character.isUpperCase(methodName.charAt(3))
                && method.getParameterList().getParametersCount() == 0) {
            return decapitalize(methodName.substring(3));
        }
        return null;
    }

    private static String decapitalize(final String text) {
        if (text.isEmpty()) {
            return text;
        }
        return text.substring(0, 1).toLowerCase(Locale.ROOT) + text.substring(1);
    }

    private static boolean isLocalReturnedToCaller(final UMethod method, final SinkTarget target) {
        if (method == null || target.mKind != TargetKind.LOCAL || target.mKey == null) {
            return false;
        }
        final UExpression body = method.getUastBody();
        if (body == null) {
            return false;
        }
        final LocalReturnFinder finder = new LocalReturnFinder(target.mKey);
        body.accept(finder);
        return finder.isReturned();
    }

    private static boolean hasCloseInScope(final UElement scope, final SinkTarget target) {
        if (scope == null || target.mKind == TargetKind.NONE) {
            return false;
        }
        final CloseCallFinder finder = new CloseCallFinder(target);
        scope.accept(finder);
        return finder.isClosed();
    }

    private static boolean receiverMatchesTarget(
            final UExpression rawReceiver, final SinkTarget target) {
        if (rawReceiver == null || target.mKind == TargetKind.NONE) {
            return false;
        }
        final UExpression receiver = unwrapReceiver(rawReceiver);
        if (target.mKind == TargetKind.LOCAL) {
            final String receiverKey = ParchmentLintSupport.resolveVariableKey(receiver);
            return target.mKey != null && target.mKey.equals(receiverKey);
        }
        // FIELD / QUALIFIED_FIELD matching: require exact same field/property identity.
        UExpression leaf = receiver;
        boolean explicitThis = false;
        UExpression qualifiedReceiver = null;
        if (receiver instanceof UQualifiedReferenceExpression) {
            final UQualifiedReferenceExpression qualified =
                    (UQualifiedReferenceExpression) receiver;
            final UExpression rec = unwrapReceiver(qualified.getReceiver());
            if (rec instanceof UThisExpression) {
                explicitThis = true;
                leaf = qualified.getSelector();
            } else if (target.mKind == TargetKind.QUALIFIED_FIELD) {
                qualifiedReceiver = rec;
                leaf = qualified.getSelector();
            } else {
                return false;
            }
        }
        if (!(leaf instanceof UReferenceExpression)) {
            return false;
        }
        final UReferenceExpression ref = (UReferenceExpression) leaf;
        final PsiElement rawResolved = ref.resolve();
        final PsiElement canonical = ParchmentLintSupport.canonicalPsiElement(rawResolved);
        if (canonical instanceof KtProperty) {
            final KtProperty ktProp = (KtProperty) canonical;
            if (ktProp.isLocal()) {
                return false;
            }
            final String name = ktProp.getName();
            if (name == null || !name.equals(target.mMemberName)) {
                return false;
            }
            final String key = ParchmentLintSupport.psiElementKey(ktProp, name);
            if (target.mKey != null && target.mKey.equals(key)) {
                return true;
            }
            final String propOwner = ktPropertyOwnerFqn(ktProp);
            if (target.mOwnerFqn != null && propOwner != null) {
                return target.mOwnerFqn.equals(propOwner);
            }
            return sameOwnerOrUnqualified(leaf, target.mOwnerFqn);
        }
        if (canonical instanceof PsiField) {
            final PsiField field = (PsiField) canonical;
            if (!field.getName().equals(target.mMemberName)) {
                return false;
            }
            final PsiClass owner = field.getContainingClass();
            if (target.mOwnerFqn != null && owner != null && owner.getQualifiedName() != null) {
                return target.mOwnerFqn.equals(owner.getQualifiedName());
            }
            return true;
        }
        if (rawResolved instanceof PsiMethod) {
            final PsiMethod method = (PsiMethod) rawResolved;
            final String propName = propertyNameFromAccessor(method);
            if (propName == null || !propName.equals(target.mMemberName)) {
                return false;
            }
            final PsiClass owner = method.getContainingClass();
            if (target.mOwnerFqn != null && owner != null && owner.getQualifiedName() != null) {
                return target.mOwnerFqn.equals(owner.getQualifiedName());
            }
            return true;
        }
        if (canonical instanceof PsiNamedElement) {
            // Resolved to a non-field symbol (e.g., shadowing local variable or parameter).
            return false;
        }
        // Unresolved receiver fallback: exact identifier or this.<memberName> /
        // <holder>.<memberName> only.
        final String exactName = ParchmentLintSupport.simpleReferenceName(leaf);
        if (exactName == null || !exactName.equals(target.mMemberName)) {
            return false;
        }
        if (target.mKind == TargetKind.QUALIFIED_FIELD) {
            final String recType = receiverTypeQualifiedName(qualifiedReceiver);
            return target.mOwnerFqn == null || recType == null || target.mOwnerFqn.equals(recType);
        }
        return explicitThis || sameOwnerOrUnqualified(leaf, target.mOwnerFqn);
    }

    private static boolean sameOwnerOrUnqualified(final UElement element, final String ownerFqn) {
        if (ownerFqn == null) {
            return true;
        }
        final UClass enclosing = UastUtils.getParentOfType(element, UClass.class, false);
        if (enclosing == null || enclosing.getQualifiedName() == null) {
            return true;
        }
        return ownerFqn.equals(enclosing.getQualifiedName());
    }

    private enum TargetKind {
        NONE,
        LOCAL,
        FIELD,
        QUALIFIED_FIELD
    }

    private static final class SinkTarget {
        static final SinkTarget NONE = new SinkTarget(TargetKind.NONE, null, null, null);

        final TargetKind mKind;
        final String mMemberName;
        final String mKey;
        final String mOwnerFqn;

        private SinkTarget(
                final TargetKind kind,
                final String memberName,
                final String key,
                final String ownerFqn) {
            mKind = kind;
            mMemberName = memberName;
            mKey = key;
            mOwnerFqn = ownerFqn;
        }

        static SinkTarget local(final String name, final String key) {
            return new SinkTarget(TargetKind.LOCAL, name, key, null);
        }

        static SinkTarget field(final String name, final String key, final String ownerFqn) {
            return new SinkTarget(TargetKind.FIELD, name, key, ownerFqn);
        }

        static SinkTarget qualifiedField(
                final String name, final String key, final String ownerFqn) {
            return new SinkTarget(TargetKind.QUALIFIED_FIELD, name, key, ownerFqn);
        }
    }

    private static final class LocalReturnFinder extends AbstractUastVisitor {
        private final String mTargetKey;
        private boolean mReturned;

        LocalReturnFinder(final String targetKey) {
            mTargetKey = targetKey;
        }

        boolean isReturned() {
            return mReturned;
        }

        @Override
        public boolean visitReturnExpression(final UReturnExpression node) {
            if (mReturned) {
                return true;
            }
            if (isMethodReturn(node)) {
                final UExpression expr = node.getReturnExpression();
                if (expr != null
                        && mTargetKey.equals(ParchmentLintSupport.resolveVariableKey(expr))) {
                    mReturned = true;
                    return true;
                }
            }
            return false;
        }
    }

    private static final class CloseCallFinder extends AbstractUastVisitor {
        private final SinkTarget mTarget;
        private final Set<String> mAliasKeys = new HashSet<String>();
        private boolean mClosed;

        CloseCallFinder(final SinkTarget target) {
            mTarget = target;
        }

        boolean isClosed() {
            return mClosed;
        }

        private boolean matchesTargetOrAlias(final UExpression receiver) {
            if (receiver == null) {
                return false;
            }
            if (receiverMatchesTarget(receiver, mTarget)) {
                return true;
            }
            if (!mAliasKeys.isEmpty()) {
                final String key =
                        ParchmentLintSupport.resolveVariableKey(unwrapReceiver(receiver));
                return key != null && mAliasKeys.contains(key);
            }
            return false;
        }

        @Override
        public boolean visitLocalVariable(final ULocalVariable node) {
            if (mClosed) {
                return true;
            }
            final UExpression init = node.getUastInitializer();
            if (init != null && receiverMatchesTarget(init, mTarget)) {
                final String key = ParchmentLintSupport.resolveDeclaredVariableKey(node);
                if (key != null) {
                    mAliasKeys.add(key);
                }
            }
            return false;
        }

        @Override
        public boolean visitTryExpression(final UTryExpression node) {
            if (mClosed) {
                return true;
            }
            if (node.getHasResources()) {
                final List<UAnnotated> resources = node.getResources();
                for (int i = 0; i < resources.size(); i++) {
                    final UAnnotated resource = resources.get(i);
                    if (resource instanceof UExpression
                            && matchesTargetOrAlias((UExpression) resource)) {
                        mClosed = true;
                        return true;
                    }
                }
            }
            return false;
        }

        @Override
        public boolean visitCallExpression(final UCallExpression node) {
            if (mClosed) {
                return true;
            }
            final String name = ParchmentLintSupport.callName(node);
            if ("close".equals(name) || "use".equals(name)) {
                UExpression receiver = node.getReceiver();
                if (receiver == null
                        && node.getUastParent() instanceof UQualifiedReferenceExpression) {
                    final UQualifiedReferenceExpression parent =
                            (UQualifiedReferenceExpression) node.getUastParent();
                    if (parent.getSelector() == node) {
                        receiver = parent.getReceiver();
                    }
                }
                if (matchesTargetOrAlias(receiver)) {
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
            if (isReturnedDirectly(node) || isInsideUseOrTryWithResources(node)) {
                return;
            }
            final SinkTarget target = resolveSinkTarget(node);
            final UMethod enclosingMethod = ParchmentLintSupport.enclosingMethod(node);
            if (isLocalReturnedToCaller(enclosingMethod, target)) {
                return;
            }
            if (hasCloseInScope(enclosingMethod, target)) {
                return;
            }
            if (target.mKind == TargetKind.FIELD || target.mKind == TargetKind.QUALIFIED_FIELD) {
                final UClass enclosingClass = UastUtils.getParentOfType(node, UClass.class, false);
                if (hasCloseInScope(enclosingClass, target)) {
                    return;
                }
                if (target.mKind == TargetKind.QUALIFIED_FIELD && target.mOwnerFqn != null) {
                    final UFile file = UastUtils.getParentOfType(node, UFile.class, false);
                    if (file != null) {
                        final List<UClass> classes = file.getClasses();
                        for (int i = 0; i < classes.size(); i++) {
                            final UClass candidate = classes.get(i);
                            if (candidate != enclosingClass
                                    && target.mOwnerFqn.equals(candidate.getQualifiedName())
                                    && hasCloseInScope(candidate, target)) {
                                return;
                            }
                        }
                    }
                }
            }
            mContext.report(
                    ISSUE,
                    node,
                    mContext.getLocation(node),
                    "AdpfWorkloadHintSink.create() should be paired with close() in the"
                            + " enclosing lifecycle or DisposableEffect.");
        }
    }
}
