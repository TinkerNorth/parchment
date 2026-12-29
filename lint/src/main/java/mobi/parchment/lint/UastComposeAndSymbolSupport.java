// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMember;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiNamedElement;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiType;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.jetbrains.kotlin.name.Name;
import org.jetbrains.kotlin.psi.KtAnnotationEntry;
import org.jetbrains.kotlin.psi.KtParameter;
import org.jetbrains.kotlin.psi.KtProperty;
import org.jetbrains.kotlin.psi.KtPropertyAccessor;
import org.jetbrains.kotlin.psi.KtTypeReference;
import org.jetbrains.kotlin.psi.KtWhenEntry;
import org.jetbrains.uast.UAnnotation;
import org.jetbrains.uast.UBlockExpression;
import org.jetbrains.uast.UBreakExpression;
import org.jetbrains.uast.UCallExpression;
import org.jetbrains.uast.UClass;
import org.jetbrains.uast.UElement;
import org.jetbrains.uast.UExpression;
import org.jetbrains.uast.UExpressionList;
import org.jetbrains.uast.UFile;
import org.jetbrains.uast.UIfExpression;
import org.jetbrains.uast.UImportStatement;
import org.jetbrains.uast.ULambdaExpression;
import org.jetbrains.uast.UMethod;
import org.jetbrains.uast.UNamedExpression;
import org.jetbrains.uast.UObjectLiteralExpression;
import org.jetbrains.uast.UParameter;
import org.jetbrains.uast.UParenthesizedExpression;
import org.jetbrains.uast.UQualifiedReferenceExpression;
import org.jetbrains.uast.UReferenceExpression;
import org.jetbrains.uast.UReturnExpression;
import org.jetbrains.uast.USwitchClauseExpression;
import org.jetbrains.uast.USwitchClauseExpressionWithBody;
import org.jetbrains.uast.USwitchExpression;
import org.jetbrains.uast.UThisExpression;
import org.jetbrains.uast.UThrowExpression;
import org.jetbrains.uast.UVariable;
import org.jetbrains.uast.UYieldExpression;
import org.jetbrains.uast.UastCallKind;
import org.jetbrains.uast.UastFacade;
import org.jetbrains.uast.UastUtils;
import org.jetbrains.uast.kotlin.psi.UastKotlinPsiVariable;
import org.jetbrains.uast.visitor.UastVisitor;

/**
 * Shared UAST Compose context analysis ({@code @Composable}, {@code remember}, repeating-lambda
 * detection), PSI type-hierarchy checks, canonical PSI identity and variable-key serialization, and
 * generic {@code if}/{@code when} branch-traversal helpers.
 */
final class UastComposeAndSymbolSupport {

    /** Strategy for cloning, visiting, and merging branch-local analysis state. */
    interface BranchOperations<S> {
        S copyState(S state);

        UastVisitor createBranchVisitor(S branchState);

        void mergeInto(S target, List<S> survivingBranchStates, boolean hasDefaultBranch);
    }

    private UastComposeAndSymbolSupport() {}

    static boolean isCompiledPsi(final PsiElement element) {
        return UastCallAndSetterResolver.isCompiledPsi(element);
    }

    private static UExpression lambdaArgumentForCall(
            final ULambdaExpression lambda, final UCallExpression call) {
        UElement current = lambda;
        while (current != null && current.getUastParent() != call) {
            final UElement parent = current.getUastParent();
            if (parent instanceof UParenthesizedExpression || parent instanceof UNamedExpression) {
                current = parent;
            } else {
                return null;
            }
        }
        return current instanceof UExpression ? (UExpression) current : null;
    }

    static boolean isComposableLambda(final ULambdaExpression lambda) {
        final UCallExpression enclosingCall =
                UastCallAndSetterResolver.enclosingCallForLambda(lambda);
        if (enclosingCall != null) {
            final String enclosingName = UastCallAndSetterResolver.callName(enclosingCall);
            if (enclosingName != null
                    && ParchmentSymbolCatalog.NON_COMPOSABLE_EFFECT_OR_REMEMBER_FUNCTIONS.contains(
                            enclosingName)) {
                return false;
            }
        }
        if (hasComposableAnnotation(lambda.getUAnnotations())
                || hasComposableTypeAnnotation(lambda.getFunctionalInterfaceType())
                || hasComposableTypeAnnotation(lambda.getExpressionType())) {
            return true;
        }
        if (enclosingCall != null) {
            final UExpression arg = lambdaArgumentForCall(lambda, enclosingCall);
            if (arg != null) {
                final PsiParameter param =
                        UastCallAndSetterResolver.findParameterForArgument(enclosingCall, arg);
                if (param != null) {
                    return hasComposableParameterAnnotation(param);
                }
                if (arg instanceof UNamedExpression) {
                    final String argName = ((UNamedExpression) arg).getName();
                    if (isLikelyEventCallbackParam(argName)) {
                        return false;
                    }
                }
            }
            final String callName = UastCallAndSetterResolver.callName(enclosingCall);
            return (callName != null
                            && ParchmentSymbolCatalog.KNOWN_COMPOSABLE_CONTAINERS.contains(
                                    callName))
                    || isTvMaterial3CarouselCall(enclosingCall);
        }
        UElement parent = lambda.getUastParent();
        while (parent instanceof UParenthesizedExpression) {
            parent = parent.getUastParent();
        }
        if (parent instanceof UVariable) {
            final UVariable variable = (UVariable) parent;
            return hasComposableAnnotation(variable.getUAnnotations())
                    || hasComposableTypeAnnotation(variable.getType())
                    || hasComposableKotlinPsi(variable.getSourcePsi());
        }
        return false;
    }

    private static boolean isLikelyEventCallbackParam(final String paramName) {
        if (paramName == null || paramName.isEmpty()) {
            return false;
        }
        if ("key".equals(paramName)
                || "contentType".equals(paramName)
                || "predicate".equals(paramName)) {
            return true;
        }
        return paramName.startsWith("on")
                && paramName.length() > 2
                && Character.isUpperCase(paramName.charAt(2));
    }

    static boolean isTransparentInlineLambda(final ULambdaExpression lambda) {
        final UCallExpression enclosingCall =
                UastCallAndSetterResolver.enclosingCallForLambda(lambda);
        if (enclosingCall == null) {
            return false;
        }
        final String name = UastCallAndSetterResolver.callName(enclosingCall);
        return name != null && ParchmentSymbolCatalog.TRANSPARENT_INLINE_FUNCTIONS.contains(name);
    }

    static boolean isNonComposableLambdaBoundary(final ULambdaExpression lambda) {
        final UCallExpression enclosingCall =
                UastCallAndSetterResolver.enclosingCallForLambda(lambda);
        if (enclosingCall != null) {
            final String name = UastCallAndSetterResolver.callName(enclosingCall);
            if (name != null
                    && ParchmentSymbolCatalog.NON_COMPOSABLE_EFFECT_OR_REMEMBER_FUNCTIONS.contains(
                            name)) {
                return true;
            }
        }
        if (isComposableLambda(lambda)) {
            return false;
        }
        return !isTransparentInlineLambda(lambda);
    }

    static boolean isInsideComposable(final UElement element) {
        UElement current = element != null ? element.getUastParent() : null;
        while (current != null) {
            if (current instanceof ULambdaExpression) {
                final ULambdaExpression lambda = (ULambdaExpression) current;
                final UCallExpression enclosingCall =
                        UastCallAndSetterResolver.enclosingCallForLambda(lambda);
                if (enclosingCall != null) {
                    final String name = UastCallAndSetterResolver.callName(enclosingCall);
                    if (name != null
                            && ParchmentSymbolCatalog.NON_COMPOSABLE_EFFECT_OR_REMEMBER_FUNCTIONS
                                    .contains(name)) {
                        return false;
                    }
                }
                if (isComposableLambda(lambda)) {
                    return true;
                }
                if (!isTransparentInlineLambda(lambda)) {
                    return false;
                }
            } else if (current instanceof UMethod) {
                return hasComposableAnnotation(((UMethod) current).getUAnnotations());
            } else if (current instanceof UClass) {
                return false;
            }
            current = current.getUastParent();
        }
        return false;
    }

    static boolean hasComposableAnnotation(final List<UAnnotation> annotations) {
        for (int i = 0; i < annotations.size(); i++) {
            final UAnnotation annotation = annotations.get(i);
            final String qualified = annotation.getQualifiedName();
            if (ParchmentSymbolCatalog.COMPOSABLE_ANNOTATION.equals(qualified)
                    || "Composable".equals(qualified)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasComposablePsiAnnotations(final PsiAnnotation[] annotations) {
        if (annotations == null) {
            return false;
        }
        for (int i = 0; i < annotations.length; i++) {
            final String qualified = annotations[i].getQualifiedName();
            if (ParchmentSymbolCatalog.COMPOSABLE_ANNOTATION.equals(qualified)
                    || "Composable".equals(qualified)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasComposableTypeAnnotation(final PsiType type) {
        if (type == null) {
            return false;
        }
        if (hasComposablePsiAnnotations(type.getAnnotations())) {
            return true;
        }
        final String annotatedText = type.getCanonicalText(true);
        if (annotatedText.contains(ParchmentSymbolCatalog.COMPOSABLE_ANNOTATION)
                || annotatedText.contains("@Composable")) {
            return true;
        }
        if (type instanceof PsiClassType) {
            final PsiType[] typeArgs = ((PsiClassType) type).getParameters();
            for (int i = 0; i < typeArgs.length; i++) {
                final String argText = typeArgs[i].getCanonicalText();
                if (argText.contains(ParchmentSymbolCatalog.COMPOSER_FQCN)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean hasComposableParameterAnnotation(final PsiParameter param) {
        if (hasComposablePsiAnnotations(param.getAnnotations())
                || hasComposableTypeAnnotation(param.getType())) {
            return true;
        }
        if (hasComposableKotlinPsi(param)
                || (!isCompiledPsi(param)
                        && hasComposableKotlinPsi(param.getNavigationElement()))) {
            return true;
        }
        if (isCompiledPsi(param)) {
            return false;
        }
        final UElement uElement = UastFacade.INSTANCE.convertElement(param, null, UParameter.class);
        if (uElement instanceof UParameter) {
            final UParameter uParam = (UParameter) uElement;
            if (hasComposableAnnotation(uParam.getUAnnotations())
                    || hasComposableTypeAnnotation(uParam.getType())
                    || hasComposableKotlinPsi(uParam.getSourcePsi())) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasComposableKotlinPsi(final PsiElement element) {
        if (element instanceof KtParameter) {
            final KtParameter ktParam = (KtParameter) element;
            if (hasComposableKtAnnotations(ktParam.getAnnotationEntries())) {
                return true;
            }
            return hasComposableKtTypeRef(ktParam.getTypeReference());
        }
        if (element instanceof KtProperty) {
            final KtProperty ktProp = (KtProperty) element;
            if (hasComposableKtAnnotations(ktProp.getAnnotationEntries())) {
                return true;
            }
            return hasComposableKtTypeRef(ktProp.getTypeReference());
        }
        return false;
    }

    private static boolean hasComposableKtTypeRef(final KtTypeReference typeRef) {
        return typeRef != null && hasComposableKtAnnotations(typeRef.getAnnotationEntries());
    }

    private static boolean hasComposableKtAnnotations(final List<KtAnnotationEntry> entries) {
        if (entries == null) {
            return false;
        }
        for (int i = 0; i < entries.size(); i++) {
            final Name shortName = entries.get(i).getShortName();
            if (shortName != null && "Composable".equals(shortName.asString())) {
                return true;
            }
        }
        return false;
    }

    static boolean isAllocationExpression(final UExpression expression) {
        final UExpression unwrapped = UastCallAndSetterResolver.unwrapCallExpression(expression);
        if (unwrapped instanceof UObjectLiteralExpression) {
            return true;
        }
        if (unwrapped instanceof UCallExpression) {
            final UCallExpression call = (UCallExpression) unwrapped;
            final UastCallKind kind = call.getKind();
            if (UastCallKind.CONSTRUCTOR_CALL.equals(kind)
                    || UastCallKind.NEW_ARRAY_WITH_DIMENSIONS.equals(kind)) {
                return true;
            }
            final String name = UastCallAndSetterResolver.callName(call);
            return name != null && !name.isEmpty() && Character.isUpperCase(name.charAt(0));
        }
        return false;
    }

    static boolean isRememberCall(final UExpression expression) {
        final UExpression unwrapped = UastCallAndSetterResolver.unwrapCallExpression(expression);
        if (unwrapped instanceof UCallExpression) {
            final String name = UastCallAndSetterResolver.callName((UCallExpression) unwrapped);
            return name != null && ParchmentSymbolCatalog.REMEMBER_FUNCTIONS.contains(name);
        }
        return false;
    }

    static boolean isRepeatingLambdaCall(final UCallExpression call) {
        if (call == null) {
            return false;
        }
        final String name = UastCallAndSetterResolver.callName(call);
        if (name == null) {
            return false;
        }
        if (ParchmentSymbolCatalog.REPEATING_LAMBDA_METHODS.contains(name)) {
            return true;
        }
        return "Carousel".equals(name) && isTvMaterial3CarouselCall(call);
    }

    static boolean isTvMaterial3CarouselCall(final UCallExpression call) {
        if (call == null || !"Carousel".equals(UastCallAndSetterResolver.callName(call))) {
            return false;
        }
        final PsiMethod resolved = call.resolve();
        if (resolved != null) {
            final PsiClass owner = resolved.getContainingClass();
            final String ownerFqn = owner != null ? owner.getQualifiedName() : null;
            return ownerFqn != null
                    && ownerFqn.startsWith(ParchmentSymbolCatalog.TV_MATERIAL3_PACKAGE_PREFIX);
        }
        final UExpression receiver = UastCallAndSetterResolver.explicitReceiver(call);
        if (receiver != null) {
            return ParchmentSymbolCatalog.TV_MATERIAL3_PACKAGE.equals(receiver.asSourceString());
        }
        final UFile file = UastUtils.getParentOfType(call, UFile.class, false);
        if (file == null) {
            return false;
        }
        final List<UImportStatement> imports = file.getImports();
        for (int i = 0; i < imports.size(); i++) {
            final UImportStatement imp = imports.get(i);
            final UElement ref = imp.getImportReference();
            if (ref == null) {
                continue;
            }
            final String text = ref.asSourceString();
            if (ParchmentSymbolCatalog.TV_MATERIAL3_CAROUSEL_IMPORT.equals(text)
                    || (imp.isOnDemand()
                            && (ParchmentSymbolCatalog.TV_MATERIAL3_PACKAGE.equals(text)
                                    || (ParchmentSymbolCatalog.TV_MATERIAL3_PACKAGE_PREFIX + "*")
                                            .equals(text)))) {
                return true;
            }
        }
        return false;
    }

    static boolean isClassOrSuperInSet(final PsiClass psiClass, final Set<String> targetNames) {
        return psiClass != null
                && isClassOrSuperInSet(psiClass, targetNames, new HashSet<String>());
    }

    static boolean isTypeAssignableTo(final PsiType type, final Set<String> targetNames) {
        if (!(type instanceof PsiClassType)) {
            return false;
        }
        final PsiClass resolved = ((PsiClassType) type).resolve();
        if (resolved != null) {
            return isClassOrSuperInSet(resolved, targetNames, new HashSet<String>());
        }
        final String className = ((PsiClassType) type).getClassName();
        return className != null && targetNames.contains(className);
    }

    private static boolean isClassOrSuperInSet(
            final PsiClass psiClass, final Set<String> targetNames, final Set<String> visited) {
        final String qualified = psiClass.getQualifiedName();
        final String simple = psiClass.getName();
        final String key = qualified != null ? qualified : simple;
        if (key != null && !visited.add(key)) {
            return false;
        }
        if ((qualified != null && targetNames.contains(qualified))
                || (simple != null && targetNames.contains(simple))) {
            return true;
        }
        final PsiClass[] supers = psiClass.getSupers();
        for (int i = 0; i < supers.length; i++) {
            if (isClassOrSuperInSet(supers[i], targetNames, visited)) {
                return true;
            }
        }
        return false;
    }

    static PsiElement canonicalPsiElement(final PsiElement element) {
        if (element == null) {
            return null;
        }
        if (element instanceof UastKotlinPsiVariable) {
            final PsiElement ktElement = ((UastKotlinPsiVariable) element).getKtElement();
            if (ktElement != null) {
                return ktElement;
            }
        }
        if (isCompiledPsi(element)) {
            return element;
        }
        PsiElement canonical = element.getNavigationElement();
        if (canonical == null) {
            canonical = element;
        }
        if (canonical instanceof UastKotlinPsiVariable) {
            final PsiElement ktElement = ((UastKotlinPsiVariable) canonical).getKtElement();
            if (ktElement != null) {
                return ktElement;
            }
        }
        if (canonical instanceof KtPropertyAccessor) {
            final KtProperty property = ((KtPropertyAccessor) canonical).getProperty();
            if (property != null) {
                return property;
            }
        }
        return canonical;
    }

    static int elementOffset(final PsiElement element) {
        if (element == null || isCompiledPsi(element)) {
            return -1;
        }
        final int offset = element.getTextOffset();
        if (offset >= 0) {
            return offset;
        }
        final TextRange range = element.getTextRange();
        return range != null ? range.getStartOffset() : -1;
    }

    static String psiElementKey(final PsiElement element, final String fallbackName) {
        final PsiElement canonical = canonicalPsiElement(element);
        final String resolvedName =
                canonical instanceof PsiNamedElement
                        ? ((PsiNamedElement) canonical).getName()
                        : null;
        final String name = resolvedName != null ? resolvedName : fallbackName;
        if (name == null) {
            return null;
        }
        if (canonical == null) {
            return name;
        }
        if (isCompiledPsi(canonical)) {
            if (canonical instanceof PsiMember) {
                final PsiClass owner = ((PsiMember) canonical).getContainingClass();
                final String ownerFqn =
                        owner != null
                                ? (owner.getQualifiedName() != null
                                        ? owner.getQualifiedName()
                                        : owner.getName())
                                : null;
                if (ownerFqn != null) {
                    return "compiled:" + ownerFqn + "#" + name;
                }
            }
            return "compiled:" + name + "@" + System.identityHashCode(canonical);
        }
        final int offset = elementOffset(canonical);
        return offset >= 0 ? name + "@" + offset : name;
    }

    static String resolveDeclaredVariableKey(final UVariable variable) {
        if (variable == null) {
            return null;
        }
        final String name = variable.getName();
        if (name == null) {
            return null;
        }
        PsiElement psi = variable.getSourcePsi();
        if (psi == null) {
            psi = variable.getJavaPsi();
        }
        return psiElementKey(psi, name);
    }

    static String resolveVariableKey(final UExpression expression) {
        final UExpression unwrapped = UastCallAndSetterResolver.unwrapArgument(expression);
        if (unwrapped instanceof UQualifiedReferenceExpression) {
            final UQualifiedReferenceExpression qualified =
                    (UQualifiedReferenceExpression) unwrapped;
            final UExpression receiverExpr =
                    UastCallAndSetterResolver.unwrapParentheses(qualified.getReceiver());
            if (receiverExpr instanceof UThisExpression) {
                return resolveVariableKey(qualified.getSelector());
            }
            final String receiver = resolveVariableKey(receiverExpr);
            final String selector = resolveVariableKey(qualified.getSelector());
            if (receiver != null && selector != null) {
                return receiver + "." + selector;
            }
        }
        if (unwrapped instanceof UReferenceExpression) {
            final UReferenceExpression ref = (UReferenceExpression) unwrapped;
            final PsiElement resolved = ref.resolve();
            if (resolved != null) {
                final String key = psiElementKey(resolved, ref.getResolvedName());
                if (key != null) {
                    return key;
                }
            }
            return ref.getResolvedName() != null ? ref.getResolvedName() : ref.asSourceString();
        }
        return null;
    }

    static String simpleReferenceName(final UExpression expression) {
        final UExpression unwrapped = UastCallAndSetterResolver.unwrapArgument(expression);
        if (unwrapped instanceof UQualifiedReferenceExpression) {
            final UQualifiedReferenceExpression qualified =
                    (UQualifiedReferenceExpression) unwrapped;
            if (UastCallAndSetterResolver.unwrapParentheses(qualified.getReceiver())
                    instanceof UThisExpression) {
                return simpleReferenceName(qualified.getSelector());
            }
        }
        if (unwrapped instanceof UReferenceExpression) {
            final UReferenceExpression ref = (UReferenceExpression) unwrapped;
            final String resolvedName = ref.getResolvedName();
            if (resolvedName != null) {
                return resolvedName;
            }
            return ref.asSourceString();
        }
        return null;
    }

    static UMethod enclosingMethod(final UElement element) {
        return UastUtils.getParentOfType(element, UMethod.class, false);
    }

    static boolean endsWithReturnOrThrow(final UExpression expr) {
        return endsWithAbruptExit(expr, false);
    }

    static boolean endsWithReturnThrowOrBreak(final UExpression expr) {
        return endsWithAbruptExit(expr, true);
    }

    private static boolean endsWithAbruptExit(final UExpression expr, final boolean includeBreak) {
        if (expr == null) {
            return false;
        }
        UExpression unwrapped = UastCallAndSetterResolver.unwrapParentheses(expr);
        while (unwrapped instanceof UYieldExpression) {
            unwrapped =
                    UastCallAndSetterResolver.unwrapParentheses(
                            ((UYieldExpression) unwrapped).getExpression());
        }
        if (unwrapped instanceof UReturnExpression || unwrapped instanceof UThrowExpression) {
            return true;
        }
        if (includeBreak
                && unwrapped instanceof UBreakExpression
                && unwrapped.getSourcePsi() != null) {
            return true;
        }
        if (unwrapped instanceof UBlockExpression) {
            final List<UExpression> statements = ((UBlockExpression) unwrapped).getExpressions();
            for (int i = 0; i < statements.size(); i++) {
                if (endsWithAbruptExit(statements.get(i), includeBreak)) {
                    return true;
                }
            }
            return false;
        }
        if (unwrapped instanceof UExpressionList) {
            final List<UExpression> statements = ((UExpressionList) unwrapped).getExpressions();
            for (int i = 0; i < statements.size(); i++) {
                if (endsWithAbruptExit(statements.get(i), includeBreak)) {
                    return true;
                }
            }
            return false;
        }
        return false;
    }

    static boolean isDefaultSwitchClause(final USwitchClauseExpression clause) {
        final PsiElement src = clause.getSourcePsi();
        if (src instanceof KtWhenEntry) {
            return ((KtWhenEntry) src).isElse();
        }
        return clause.getCaseValues().isEmpty();
    }

    /**
     * Shared {@code if}/{@code else} branch traversal that visits the condition on {@code
     * outerVisitor}, runs each branch with a cloned state, and merges surviving branches via {@code
     * ops}.
     */
    static <S> void visitIfBranches(
            final UIfExpression node,
            final UastVisitor outerVisitor,
            final S currentState,
            final BranchOperations<S> ops) {
        final UExpression condition = node.getCondition();
        if (condition != null) {
            condition.accept(outerVisitor);
        }
        final List<S> surviving = new ArrayList<S>(2);
        final UExpression thenExpr = node.getThenExpression();
        if (thenExpr != null) {
            final S thenState = ops.copyState(currentState);
            thenExpr.accept(ops.createBranchVisitor(thenState));
            if (!endsWithReturnOrThrow(thenExpr)) {
                surviving.add(thenState);
            }
        }
        final UExpression elseExpr = node.getElseExpression();
        if (elseExpr != null) {
            final S elseState = ops.copyState(currentState);
            elseExpr.accept(ops.createBranchVisitor(elseState));
            if (!endsWithReturnOrThrow(elseExpr)) {
                surviving.add(elseState);
            }
        }
        ops.mergeInto(currentState, surviving, elseExpr != null);
    }

    /**
     * Shared {@code when}/{@code switch} branch traversal that visits the subject, case
     * expressions, and guards on {@code outerVisitor}, runs each clause body with a cloned state,
     * and merges surviving clauses via {@code ops}.
     */
    static <S> void visitSwitchBranches(
            final USwitchExpression node,
            final UastVisitor outerVisitor,
            final S currentState,
            final BranchOperations<S> ops) {
        final UExpression expr = node.getExpression();
        if (expr != null) {
            expr.accept(outerVisitor);
        }
        final UExpressionList body = node.getBody();
        if (body == null) {
            return;
        }
        final List<S> surviving = new ArrayList<S>();
        boolean hasDefault = false;
        final List<UExpression> clauses = body.getExpressions();
        for (int i = 0; i < clauses.size(); i++) {
            final UExpression clause = clauses.get(i);
            if (clause instanceof USwitchClauseExpressionWithBody) {
                final USwitchClauseExpressionWithBody withBody =
                        (USwitchClauseExpressionWithBody) clause;
                if (isDefaultSwitchClause(withBody)) {
                    hasDefault = true;
                }
                final List<UExpression> caseValues = withBody.getCaseValues();
                for (int j = 0; j < caseValues.size(); j++) {
                    caseValues.get(j).accept(outerVisitor);
                }
                final UExpression guard = withBody.getGuard();
                if (guard != null) {
                    guard.accept(outerVisitor);
                }
                final UExpressionList clauseBody = withBody.getBody();
                if (clauseBody != null) {
                    final S branchState = ops.copyState(currentState);
                    clauseBody.accept(ops.createBranchVisitor(branchState));
                    if (!endsWithReturnOrThrow(clauseBody)) {
                        surviving.add(branchState);
                    }
                }
            } else if (clause instanceof USwitchClauseExpression) {
                final USwitchClauseExpression switchClause = (USwitchClauseExpression) clause;
                if (isDefaultSwitchClause(switchClause)) {
                    hasDefault = true;
                }
                final List<UExpression> caseValues = switchClause.getCaseValues();
                for (int j = 0; j < caseValues.size(); j++) {
                    caseValues.get(j).accept(outerVisitor);
                }
            } else {
                final S branchState = ops.copyState(currentState);
                clause.accept(ops.createBranchVisitor(branchState));
                if (!endsWithReturnOrThrow(clause)) {
                    surviving.add(branchState);
                }
            }
        }
        ops.mergeInto(currentState, surviving, hasDefault);
    }
}
