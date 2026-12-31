// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiMember;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiNamedElement;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiType;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.jetbrains.kotlin.name.FqName;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtParameter;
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
import org.jetbrains.uast.ULambdaExpression;
import org.jetbrains.uast.ULocalVariable;
import org.jetbrains.uast.UMethod;
import org.jetbrains.uast.UParameter;
import org.jetbrains.uast.UParenthesizedExpression;
import org.jetbrains.uast.UQualifiedReferenceExpression;
import org.jetbrains.uast.UReferenceExpression;
import org.jetbrains.uast.UReturnExpression;
import org.jetbrains.uast.UThisExpression;
import org.jetbrains.uast.UTryExpression;
import org.jetbrains.uast.UVariable;
import org.jetbrains.uast.UastBinaryOperator;
import org.jetbrains.uast.UastUtils;

/**
 * Resolves {@code AdpfWorkloadHintSink.create()} sites, unwraps {@code remember}/{@code lazy}/
 * {@code also}/{@code apply} chains, and provides a single canonical {@link UastMemberTarget}
 * representation shared across assignment targets, aliases, and {@code close()} receivers.
 */
final class SinkOriginResolver {

    static final int KIND_NONE = 0;
    static final int KIND_LOCAL = 1;
    static final int KIND_FIELD = 2;
    static final int KIND_QUALIFIED_FIELD = 3;

    private static final String DELEGATE_FIELD_SUFFIX = "$delegate";

    /** Canonical identity of a local variable, class field/property, or holder-qualified field. */
    static final class UastMemberTarget {
        static final UastMemberTarget NONE = new UastMemberTarget(KIND_NONE, null, null, null);

        final int kind;
        final String memberName;
        final String key;
        final String ownerFqn;
        private final PsiElement receiverParameter;

        private UastMemberTarget(
                final int kind, final String memberName, final String key, final String ownerFqn) {
            this(kind, memberName, key, ownerFqn, null);
        }

        private UastMemberTarget(
                final int kind,
                final String memberName,
                final String key,
                final String ownerFqn,
                final PsiElement receiverParameter) {
            this.kind = kind;
            this.memberName = memberName;
            this.key = key;
            this.ownerFqn = ownerFqn;
            this.receiverParameter = receiverParameter;
        }

        static UastMemberTarget local(final String name, final String key) {
            return name == null || key == null
                    ? NONE
                    : new UastMemberTarget(KIND_LOCAL, name, key, null);
        }

        static UastMemberTarget field(final String name, final String key, final String ownerFqn) {
            return name == null ? NONE : new UastMemberTarget(KIND_FIELD, name, key, ownerFqn);
        }

        static UastMemberTarget qualifiedField(
                final String name,
                final String key,
                final String ownerFqn,
                final UExpression receiver) {
            if (name == null) return NONE;
            final PsiElement declaration =
                    receiver instanceof UReferenceExpression
                            ? UastComposeAndSymbolSupport.canonicalPsiElement(
                                    ((UReferenceExpression) receiver).resolve())
                            : null;
            final PsiElement parameter =
                    declaration instanceof PsiParameter || declaration instanceof KtParameter
                            ? declaration
                            : null;
            return new UastMemberTarget(KIND_QUALIFIED_FIELD, name, key, ownerFqn, parameter);
        }

        boolean isNone() {
            return kind == KIND_NONE;
        }

        boolean isFieldLike() {
            return kind == KIND_FIELD || kind == KIND_QUALIFIED_FIELD;
        }

        boolean matches(final UastMemberTarget other) {
            if (other == null || isNone() || other.isNone()) {
                return false;
            }
            if (kind == KIND_LOCAL) {
                return other.kind == KIND_LOCAL && key != null && key.equals(other.key);
            }
            if (other.kind == KIND_LOCAL
                    || memberName == null
                    || !memberName.equals(other.memberName)) {
                return false;
            }
            if (kind != other.kind) {
                return ownerFqn != null && ownerFqn.equals(other.ownerFqn);
            }
            // Two holder parameters of one callback are distinct receivers. Across separate
            // bind and recycle callbacks the parameter declarations necessarily differ.
            if (receiverParameter != null
                    && other.receiverParameter != null
                    && receiverParameter != other.receiverParameter
                    && receiverParameter.getParent() == other.receiverParameter.getParent()) {
                return false;
            }
            if (key != null && other.key != null && key.equals(other.key)) {
                return true;
            }
            return ownerFqn == null || other.ownerFqn == null || ownerFqn.equals(other.ownerFqn);
        }

        @Override
        public boolean equals(final Object obj) {
            if (this == obj) {
                return true;
            }
            if (!(obj instanceof UastMemberTarget)) {
                return false;
            }
            final UastMemberTarget other = (UastMemberTarget) obj;
            return kind == other.kind
                    && Objects.equals(memberName, other.memberName)
                    && Objects.equals(key, other.key)
                    && Objects.equals(receiverParameter, other.receiverParameter)
                    && Objects.equals(ownerFqn, other.ownerFqn);
        }

        @Override
        public int hashCode() {
            return Objects.hash(kind, memberName, key, ownerFqn, receiverParameter);
        }
    }

    /** Resolved origin metadata for a single {@code AdpfWorkloadHintSink.create()} call site. */
    static final class SinkCreation {
        final UCallExpression createCall;
        final UElement outermostCreateExpr;
        final UElement bindingSite;
        final UastMemberTarget target;
        final boolean returnedDirectly;
        final boolean closedByResourceSyntax;

        SinkCreation(
                final UCallExpression createCall,
                final UElement outermostCreateExpr,
                final UElement bindingSite,
                final UastMemberTarget target,
                final boolean returnedDirectly,
                final boolean closedByResourceSyntax) {
            this.createCall = createCall;
            this.outermostCreateExpr = outermostCreateExpr;
            this.bindingSite = bindingSite;
            this.target = target;
            this.returnedDirectly = returnedDirectly;
            this.closedByResourceSyntax = closedByResourceSyntax;
        }
    }

    private SinkOriginResolver() {}

    static boolean isAdpfCreateCall(final UCallExpression call) {
        if (!"create".equals(UastCallAndSetterResolver.callName(call))) {
            return false;
        }
        final PsiMethod resolved = call.resolve();
        if (resolved != null) {
            final PsiClass owner = resolved.getContainingClass();
            if (owner != null) {
                return ParchmentSymbolCatalog.ADPF_SINK_TYPES.contains(owner.getQualifiedName())
                        || ParchmentSymbolCatalog.ADPF_SINK_TYPES.contains(owner.getName());
            }
        }
        final UExpression receiver = UastCallAndSetterResolver.explicitReceiver(call);
        return receiver != null
                && ParchmentSymbolCatalog.ADPF_SINK_TYPES.contains(receiver.asSourceString());
    }

    static SinkCreation resolveCreation(final UCallExpression call) {
        final UElement outermost = outermostCreateExpression(call);
        final UElement parent = outermost != null ? outermost.getUastParent() : null;
        final boolean directReturn =
                parent instanceof UReturnExpression && isMethodReturn((UReturnExpression) parent);
        final boolean resourceSyntax = isInsideUseOrTryWithResources(outermost);
        UElement bindingSite = null;
        UastMemberTarget target = UastMemberTarget.NONE;
        UElement current = outermost;
        while (current != null) {
            final UElement p = current.getUastParent();
            if (p instanceof UParenthesizedExpression
                    || (p instanceof UQualifiedReferenceExpression
                            && ((UQualifiedReferenceExpression) p).getSelector() == current)) {
                current = p;
                continue;
            }
            final UElement scopeParent = unwrapReceiverPreservingScopeParent(current, p);
            if (scopeParent != null) {
                current = scopeParent;
                continue;
            }
            final UCallExpression rememberWrapper = unwrapRememberWrapperParent(p);
            if (rememberWrapper != null) {
                current = rememberWrapper;
                continue;
            }
            if (p instanceof UVariable) {
                target = resolveVariableTarget((UVariable) p);
                if (!target.isNone()) {
                    bindingSite = p;
                }
            } else if (p instanceof UBinaryExpression) {
                final UBinaryExpression binary = (UBinaryExpression) p;
                if (UastBinaryOperator.ASSIGN.equals(binary.getOperator())
                        && isSameOrChild(binary.getRightOperand(), current)) {
                    target = resolveExpressionTarget(binary.getLeftOperand());
                    if (!target.isNone()) {
                        bindingSite = binary;
                    }
                }
            }
            break;
        }
        return new SinkCreation(call, outermost, bindingSite, target, directReturn, resourceSyntax);
    }

    private static UCallExpression unwrapRememberWrapperParent(final UElement parent) {
        if (parent instanceof UReturnExpression) {
            final UReturnExpression ret = (UReturnExpression) parent;
            final UElement jumpTarget = ret.getJumpTarget();
            if (jumpTarget instanceof ULambdaExpression
                    && isRememberWrapperLambda((ULambdaExpression) jumpTarget)) {
                return UastCallAndSetterResolver.enclosingCallForLambda(
                        (ULambdaExpression) jumpTarget);
            }
            final UElement retParent = ret.getUastParent();
            if (retParent instanceof UBlockExpression
                    && retParent.getUastParent() instanceof ULambdaExpression
                    && isRememberWrapperLambda((ULambdaExpression) retParent.getUastParent())) {
                return UastCallAndSetterResolver.enclosingCallForLambda(
                        (ULambdaExpression) retParent.getUastParent());
            }
        } else if (parent instanceof UBlockExpression) {
            final UElement blockParent = parent.getUastParent();
            if (blockParent instanceof ULambdaExpression
                    && isRememberWrapperLambda((ULambdaExpression) blockParent)) {
                return UastCallAndSetterResolver.enclosingCallForLambda(
                        (ULambdaExpression) blockParent);
            }
        } else if (parent instanceof ULambdaExpression
                && isRememberWrapperLambda((ULambdaExpression) parent)) {
            return UastCallAndSetterResolver.enclosingCallForLambda((ULambdaExpression) parent);
        }
        return null;
    }

    static boolean isMethodReturn(final UReturnExpression returnExpr) {
        final UElement target = returnExpr.getJumpTarget();
        if (target instanceof ULambdaExpression) {
            return false;
        }
        if (target instanceof UMethod) {
            return true;
        }
        return UastUtils.getParentOfType(returnExpr, ULambdaExpression.class, true) == null;
    }

    static boolean isRememberWrapperLambda(final ULambdaExpression lambda) {
        final UCallExpression enclosing = UastCallAndSetterResolver.enclosingCallForLambda(lambda);
        final String name =
                enclosing != null ? UastCallAndSetterResolver.callName(enclosing) : null;
        return name != null && ParchmentSymbolCatalog.REMEMBER_WRAPPER_LAMBDAS.contains(name);
    }

    static boolean isReceiverPreservingScopeCall(final UElement element) {
        if (!(element instanceof UCallExpression)) {
            return false;
        }
        final String name = UastCallAndSetterResolver.callName((UCallExpression) element);
        return name != null
                && ParchmentSymbolCatalog.RECEIVER_PRESERVING_SCOPE_FUNCTIONS.contains(name);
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

    private static UElement outermostCreateExpression(final UCallExpression call) {
        UElement current = call;
        while (current != null) {
            final UElement parent = current.getUastParent();
            if (parent instanceof UParenthesizedExpression
                    || (parent instanceof UQualifiedReferenceExpression
                            && ((UQualifiedReferenceExpression) parent).getSelector() == current)) {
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

    private static boolean isInsideUseOrTryWithResources(final UElement expr) {
        if (expr == null) {
            return false;
        }
        final UElement parent = expr.getUastParent();
        if (parent instanceof UQualifiedReferenceExpression) {
            final UQualifiedReferenceExpression qualified = (UQualifiedReferenceExpression) parent;
            if (qualified.getReceiver() == expr
                    && qualified.getSelector() instanceof UCallExpression
                    && "use"
                            .equals(
                                    UastCallAndSetterResolver.callName(
                                            (UCallExpression) qualified.getSelector()))) {
                return true;
            }
        }
        if (parent instanceof UCallExpression
                && "use".equals(UastCallAndSetterResolver.callName((UCallExpression) parent))
                && ((UCallExpression) parent).getReceiver() == expr) {
            return true;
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
            if (resource == candidate
                    || (resource instanceof UDeclarationsExpression
                            && ((UDeclarationsExpression) resource)
                                    .getDeclarations()
                                    .contains(candidate))) {
                return true;
            }
        }
        return false;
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

    static UastMemberTarget resolveVariableTarget(final UVariable variable) {
        if (variable == null) {
            return UastMemberTarget.NONE;
        }
        final String name = normalizeDelegateName(variable.getName());
        if (name == null) {
            return UastMemberTarget.NONE;
        }
        final PsiElement psi =
                variable.getSourcePsi() != null ? variable.getSourcePsi() : variable.getJavaPsi();
        final String key = UastComposeAndSymbolSupport.psiElementKey(psi, name);
        if (variable instanceof UField) {
            final UClass ownerClass = UastUtils.getParentOfType(variable, UClass.class, true);
            return UastMemberTarget.field(
                    name, key, ownerClass != null ? ownerClass.getQualifiedName() : null);
        }
        if (variable instanceof ULocalVariable || variable instanceof UParameter) {
            return UastMemberTarget.local(name, key);
        }
        return UastMemberTarget.NONE;
    }

    /**
     * Unified canonical target resolver for assignment LHS expressions, alias initializers, and
     * {@code close()}/{@code use()}/scope-function receiver expressions.
     */
    static UastMemberTarget resolveExpressionTarget(final UExpression rawExpr) {
        if (rawExpr == null) {
            return UastMemberTarget.NONE;
        }
        final UExpression expr = UastCallAndSetterResolver.unwrapReceiver(rawExpr);
        boolean explicitThis = false;
        boolean qualifiedMember = false;
        UExpression qualifiedReceiver = null;
        UExpression leaf = expr;
        if (expr instanceof UQualifiedReferenceExpression) {
            final UQualifiedReferenceExpression qualified = (UQualifiedReferenceExpression) expr;
            final UExpression rec =
                    UastCallAndSetterResolver.unwrapReceiver(qualified.getReceiver());
            if (rec instanceof UThisExpression) {
                explicitThis = true;
            } else {
                qualifiedMember = true;
                qualifiedReceiver = rec;
            }
            leaf = qualified.getSelector();
        }
        if (!(leaf instanceof UReferenceExpression)) {
            return UastMemberTarget.NONE;
        }
        final UReferenceExpression ref = (UReferenceExpression) leaf;
        final PsiElement rawResolved = ref.resolve();
        final PsiElement canonical = UastComposeAndSymbolSupport.canonicalPsiElement(rawResolved);

        if (canonical instanceof KtProperty) {
            final KtProperty ktProperty = (KtProperty) canonical;
            final String name = ktProperty.getName();
            if (name == null) {
                return UastMemberTarget.NONE;
            }
            final String key = UastComposeAndSymbolSupport.psiElementKey(ktProperty, name);
            if (ktProperty.isLocal() && !qualifiedMember) {
                return UastMemberTarget.local(name, key);
            }
            final String ownerFqn =
                    resolveKtPropertyOwnerFqn(
                            ktProperty, rawResolved, rawExpr, qualifiedMember, qualifiedReceiver);
            return qualifiedMember
                    ? UastMemberTarget.qualifiedField(name, key, ownerFqn, qualifiedReceiver)
                    : UastMemberTarget.field(name, key, ownerFqn);
        }

        if (canonical instanceof PsiField) {
            final PsiField field = (PsiField) canonical;
            final String name = field.getName();
            final String key = UastComposeAndSymbolSupport.psiElementKey(field, name);
            final String ownerFqn =
                    ownerFqnOf(
                            field.getContainingClass(),
                            rawExpr,
                            qualifiedMember,
                            qualifiedReceiver);
            return qualifiedMember
                    ? UastMemberTarget.qualifiedField(name, key, ownerFqn, qualifiedReceiver)
                    : UastMemberTarget.field(name, key, ownerFqn);
        }

        if (rawResolved instanceof PsiMethod) {
            final PsiMethod method = (PsiMethod) rawResolved;
            final String propName = propertyNameFromAccessor(method);
            if (propName != null) {
                final PsiClass owner = method.getContainingClass();
                final String ownerFqn =
                        ownerFqnOf(owner, rawExpr, qualifiedMember, qualifiedReceiver);
                final PsiField backingField =
                        owner != null ? owner.findFieldByName(propName, true) : null;
                final String key =
                        backingField != null
                                ? UastComposeAndSymbolSupport.psiElementKey(backingField, propName)
                                : (ownerFqn != null ? ownerFqn + "#" + propName : propName);
                return qualifiedMember
                        ? UastMemberTarget.qualifiedField(
                                propName, key, ownerFqn, qualifiedReceiver)
                        : UastMemberTarget.field(propName, key, ownerFqn);
            }
        }

        if (canonical instanceof PsiNamedElement) {
            if (qualifiedMember) {
                return UastMemberTarget.NONE;
            }
            final String name = ((PsiNamedElement) canonical).getName();
            return UastMemberTarget.local(
                    name, UastComposeAndSymbolSupport.psiElementKey(canonical, name));
        }

        final String simpleName = UastComposeAndSymbolSupport.simpleReferenceName(leaf);
        if (simpleName == null) {
            return UastMemberTarget.NONE;
        }
        if (qualifiedMember) {
            return UastMemberTarget.qualifiedField(
                    simpleName,
                    null,
                    receiverTypeQualifiedName(qualifiedReceiver),
                    qualifiedReceiver);
        }
        if (explicitThis) {
            return UastMemberTarget.field(simpleName, null, enclosingClassFqn(rawExpr));
        }
        return UastMemberTarget.local(
                simpleName, UastComposeAndSymbolSupport.resolveVariableKey(leaf));
    }

    private static String ownerFqnOf(
            final PsiClass owner,
            final UElement contextSite,
            final boolean qualifiedMember,
            final UExpression qualifiedReceiver) {
        if (owner != null && owner.getQualifiedName() != null) {
            return owner.getQualifiedName();
        }
        return qualifiedMember
                ? receiverTypeQualifiedName(qualifiedReceiver)
                : enclosingClassFqn(contextSite);
    }

    private static String resolveKtPropertyOwnerFqn(
            final KtProperty ktProperty,
            final PsiElement rawResolved,
            final UElement contextSite,
            final boolean qualifiedMember,
            final UExpression qualifiedReceiver) {
        if (rawResolved instanceof PsiMember) {
            final PsiClass owner = ((PsiMember) rawResolved).getContainingClass();
            if (owner != null && owner.getQualifiedName() != null) {
                return owner.getQualifiedName();
            }
        }
        final String ktOwner = ktPropertyOwnerFqn(ktProperty);
        if (ktOwner != null) {
            return ktOwner;
        }
        return qualifiedMember
                ? receiverTypeQualifiedName(qualifiedReceiver)
                : enclosingClassFqn(contextSite);
    }

    private static String enclosingClassFqn(final UElement element) {
        final UClass owner = UastUtils.getParentOfType(element, UClass.class, false);
        return owner != null ? owner.getQualifiedName() : null;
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

    private static String normalizeDelegateName(final String rawName) {
        if (rawName != null
                && rawName.endsWith(DELEGATE_FIELD_SUFFIX)
                && rawName.length() > DELEGATE_FIELD_SUFFIX.length()) {
            return rawName.substring(0, rawName.length() - DELEGATE_FIELD_SUFFIX.length());
        }
        return rawName;
    }

    private static String propertyNameFromAccessor(final PsiMethod method) {
        final String methodName = method.getName();
        final int params = method.getParameterList().getParametersCount();
        if (((methodName.startsWith("set") && params == 1)
                        || (methodName.startsWith("get") && params == 0))
                && methodName.length() > 3
                && Character.isUpperCase(methodName.charAt(3))) {
            final String suffix = methodName.substring(3);
            return suffix.substring(0, 1).toLowerCase(Locale.ROOT) + suffix.substring(1);
        }
        return null;
    }
}
