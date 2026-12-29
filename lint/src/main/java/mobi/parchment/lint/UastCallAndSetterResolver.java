// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiCompiledElement;
import com.intellij.psi.PsiCompiledFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiType;
import com.intellij.psi.PsiTypes;
import java.util.List;
import java.util.Set;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.name.Name;
import org.jetbrains.kotlin.psi.KtBinaryExpression;
import org.jetbrains.kotlin.psi.KtCallExpression;
import org.jetbrains.kotlin.psi.KtConstantExpression;
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression;
import org.jetbrains.kotlin.psi.KtExpression;
import org.jetbrains.kotlin.psi.KtParenthesizedExpression;
import org.jetbrains.kotlin.psi.KtProperty;
import org.jetbrains.kotlin.psi.KtSimpleNameExpression;
import org.jetbrains.kotlin.psi.KtValueArgument;
import org.jetbrains.kotlin.psi.KtValueArgumentName;
import org.jetbrains.uast.UBinaryExpression;
import org.jetbrains.uast.UCallExpression;
import org.jetbrains.uast.UClass;
import org.jetbrains.uast.UElement;
import org.jetbrains.uast.UExpression;
import org.jetbrains.uast.UIdentifier;
import org.jetbrains.uast.ULambdaExpression;
import org.jetbrains.uast.ULiteralExpression;
import org.jetbrains.uast.UNamedExpression;
import org.jetbrains.uast.UParameter;
import org.jetbrains.uast.UParenthesizedExpression;
import org.jetbrains.uast.UPostfixExpression;
import org.jetbrains.uast.UQualifiedReferenceExpression;
import org.jetbrains.uast.UReferenceExpression;
import org.jetbrains.uast.UThisExpression;
import org.jetbrains.uast.UastBinaryOperator;
import org.jetbrains.uast.UastCallKind;
import org.jetbrains.uast.UastUtils;

/**
 * UAST &amp; Kotlin-PSI helper for call/argument matching (including mixed positional+named calls
 * against compiled Kotlin AARs), K1/K2 Kotlin property-assignment setter matching with
 * canonical-PSI deduplication, and Kotlin scope-function ({@code apply}/{@code with}/{@code run}/
 * {@code also}/{@code let}) implicit receiver resolution.
 */
final class UastCallAndSetterResolver {

    static final class PropertySetterMatch {
        final UElement reportNode;
        final PsiElement dedupeAnchor;
        final UExpression valueExpression;
        final PsiType receiverType;
        final PsiClass fallbackClass;

        PropertySetterMatch(
                final UElement reportNode,
                final PsiElement dedupeAnchor,
                final UExpression valueExpression,
                final PsiType receiverType,
                final PsiClass fallbackClass) {
            this.reportNode = reportNode;
            this.dedupeAnchor = dedupeAnchor;
            this.valueExpression = valueExpression;
            this.receiverType = receiverType;
            this.fallbackClass = fallbackClass;
        }
    }

    private UastCallAndSetterResolver() {}

    static boolean isCompiledPsi(final PsiElement element) {
        if (element == null) {
            return false;
        }
        if (element instanceof PsiCompiledElement) {
            return true;
        }
        final PsiFile file = element.getContainingFile();
        return file instanceof PsiCompiledFile;
    }

    static String callName(final UCallExpression call) {
        if (call == null) {
            return null;
        }
        final String methodName = call.getMethodName();
        if (methodName != null) {
            return methodName;
        }
        final UIdentifier identifier = call.getMethodIdentifier();
        if (identifier != null) {
            return identifier.getName();
        }
        if (UastCallKind.CONSTRUCTOR_CALL.equals(call.getKind())) {
            final UReferenceExpression classRef = call.getClassReference();
            if (classRef != null) {
                final String resolvedName = classRef.getResolvedName();
                if (resolvedName != null) {
                    return resolvedName;
                }
                final String source = classRef.asSourceString();
                if (source != null) {
                    final int dot = source.lastIndexOf('.');
                    return dot >= 0 ? source.substring(dot + 1) : source;
                }
            }
            final PsiMethod resolved = call.resolve();
            if (resolved != null) {
                return resolved.getName();
            }
            final PsiType returnType = call.getReturnType();
            if (returnType instanceof PsiClassType) {
                return ((PsiClassType) returnType).getClassName();
            }
        }
        return null;
    }

    static UExpression unwrapParentheses(final UExpression expression) {
        UExpression current = expression;
        while (current instanceof UParenthesizedExpression) {
            current = ((UParenthesizedExpression) current).getExpression();
        }
        return current;
    }

    static UExpression unwrapArgument(final UExpression expression) {
        UExpression current = expression;
        while (current instanceof UNamedExpression || current instanceof UParenthesizedExpression) {
            if (current instanceof UNamedExpression) {
                current = ((UNamedExpression) current).getExpression();
            } else {
                current = ((UParenthesizedExpression) current).getExpression();
            }
        }
        return current;
    }

    static UExpression unwrapCallExpression(final UExpression expression) {
        final UExpression unwrapped = unwrapArgument(expression);
        if (unwrapped instanceof UQualifiedReferenceExpression) {
            final UExpression selector = ((UQualifiedReferenceExpression) unwrapped).getSelector();
            if (selector instanceof UCallExpression) {
                return selector;
            }
        }
        return unwrapped;
    }

    static UExpression unwrapReceiver(final UExpression raw) {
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

    static UExpression explicitReceiver(final UCallExpression call) {
        if (call == null) {
            return null;
        }
        final UExpression direct = call.getReceiver();
        if (direct != null) {
            return direct;
        }
        final UElement parent = call.getUastParent();
        if (parent instanceof UQualifiedReferenceExpression) {
            final UQualifiedReferenceExpression qualified = (UQualifiedReferenceExpression) parent;
            if (qualified.getSelector() == call) {
                return qualified.getReceiver();
            }
        }
        return null;
    }

    static UCallExpression enclosingCallForLambda(final ULambdaExpression lambda) {
        UElement current = lambda.getUastParent();
        while (current instanceof UParenthesizedExpression || current instanceof UNamedExpression) {
            current = current.getUastParent();
        }
        return current instanceof UCallExpression ? (UCallExpression) current : null;
    }

    static PsiParameter findParameterForArgument(
            final UCallExpression call, final UExpression rawArg) {
        final PsiParameter direct = UastUtils.getParameterForArgument(call, rawArg);
        if (direct != null) {
            return direct;
        }
        final PsiMethod resolved = call.resolve();
        if (resolved == null) {
            return null;
        }
        final PsiParameter[] params = resolved.getParameterList().getParameters();
        if (rawArg instanceof UNamedExpression) {
            final String name = ((UNamedExpression) rawArg).getName();
            if (name != null) {
                for (int i = 0; i < params.length; i++) {
                    if (name.equals(params[i].getName())) {
                        return params[i];
                    }
                }
            }
        }
        final UExpression unwrapped = unwrapArgument(rawArg);
        for (int i = 0; i < params.length; i++) {
            final UExpression mapped = call.getArgumentForParameter(i);
            if (mapped == rawArg
                    || mapped == unwrapped
                    || (mapped != null && unwrapArgument(mapped) == unwrapped)) {
                return params[i];
            }
        }
        return null;
    }

    static KtCallExpression kotlinCallExpression(final UCallExpression call) {
        if (call == null) {
            return null;
        }
        final PsiElement sourcePsi = call.getSourcePsi();
        if (sourcePsi == null || isCompiledPsi(sourcePsi)) {
            return null;
        }
        if (sourcePsi instanceof KtCallExpression) {
            return (KtCallExpression) sourcePsi;
        }
        if (sourcePsi instanceof KtDotQualifiedExpression) {
            final KtExpression selector =
                    ((KtDotQualifiedExpression) sourcePsi).getSelectorExpression();
            if (selector instanceof KtCallExpression) {
                return (KtCallExpression) selector;
            }
        }
        return null;
    }

    static KtExpression findKotlinNamedArgumentExpression(
            final UCallExpression call, final String targetName) {
        if (targetName == null) {
            return null;
        }
        final KtCallExpression ktCall = kotlinCallExpression(call);
        if (ktCall == null) {
            return null;
        }
        final List<KtValueArgument> ktArgs = ktCall.getValueArguments();
        for (int i = 0; i < ktArgs.size(); i++) {
            final KtValueArgument ktArg = ktArgs.get(i);
            final KtValueArgumentName argName = ktArg.getArgumentName();
            if (argName != null) {
                final Name asName = argName.getAsName();
                if (asName != null && targetName.equals(asName.asString())) {
                    return ktArg.getArgumentExpression();
                }
            }
        }
        return null;
    }

    static boolean isKotlinNullLiteral(final KtExpression expression) {
        KtExpression current = expression;
        while (current instanceof KtParenthesizedExpression) {
            current = ((KtParenthesizedExpression) current).getExpression();
        }
        if (current == null || isCompiledPsi(current)) {
            return false;
        }
        return current instanceof KtConstantExpression && "null".equals(current.getText());
    }

    static boolean isNullLiteral(final UExpression expr) {
        return expr instanceof ULiteralExpression && ((ULiteralExpression) expr).isNull();
    }

    static String kotlinArgumentName(final UCallExpression call, final UExpression arg) {
        if (arg == null) {
            return null;
        }
        final KtCallExpression ktCall = kotlinCallExpression(call);
        if (ktCall == null) {
            return null;
        }
        final PsiElement argPsi = arg.getSourcePsi();
        final PsiElement unwrappedPsi = unwrapArgument(arg).getSourcePsi();
        if (argPsi == null && unwrappedPsi == null) {
            return null;
        }
        final List<KtValueArgument> ktArgs = ktCall.getValueArguments();
        for (int i = 0; i < ktArgs.size(); i++) {
            final KtValueArgument ktArg = ktArgs.get(i);
            final KtValueArgumentName argName = ktArg.getArgumentName();
            if (argName == null) {
                continue;
            }
            final KtExpression ktExpr = ktArg.getArgumentExpression();
            if (argPsi == ktArg
                    || argPsi == ktExpr
                    || unwrappedPsi == ktArg
                    || unwrappedPsi == ktExpr
                    || isPsiInside(argPsi, ktArg)
                    || isPsiInside(unwrappedPsi, ktArg)) {
                final Name asName = argName.getAsName();
                return asName != null ? asName.asString() : null;
            }
        }
        return null;
    }

    private static boolean isPsiInside(final PsiElement child, final PsiElement ancestor) {
        if (child == null || ancestor == null) {
            return false;
        }
        PsiElement current = child;
        int depth = 0;
        while (current != null && depth < 8) {
            if (current == ancestor) {
                return true;
            }
            if (current instanceof KtCallExpression) {
                return false;
            }
            current = current.getParent();
            depth++;
        }
        return false;
    }

    static boolean isNamedArgument(final UCallExpression call, final UExpression arg) {
        return arg instanceof UNamedExpression || kotlinArgumentName(call, arg) != null;
    }

    static String parameterNameForArgument(final UCallExpression call, final UExpression arg) {
        if (arg instanceof UNamedExpression) {
            return ((UNamedExpression) arg).getName();
        }
        final String ktName = kotlinArgumentName(call, arg);
        if (ktName != null) {
            return ktName;
        }
        final PsiParameter param = findParameterForArgument(call, arg);
        return param != null ? param.getName() : null;
    }

    static boolean isSyntheticJvmParameterName(final String name) {
        if (name == null || name.length() < 2) {
            return false;
        }
        if (name.charAt(0) == 'p') {
            return isAllDigits(name, 1);
        }
        if (name.startsWith("arg") && name.length() > 3) {
            return isAllDigits(name, 3);
        }
        return false;
    }

    private static boolean isAllDigits(final String value, final int start) {
        for (int i = start; i < value.length(); i++) {
            final char c = value.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    static boolean isLongType(final PsiType type) {
        return type != null
                && (PsiTypes.longType().equals(type)
                        || "java.lang.Long".equals(type.getCanonicalText()));
    }

    /**
     * Resolves an argument either by matching an explicit named/resolved parameter in {@code
     * targetParamNames}, or by falling back to {@code positionalSlot} within the positional prefix
     * (all arguments before the first named argument).
     *
     * <p>Crucially, mixed calls against compiled Kotlin AARs such as {@code ParchmentShelf(1L,
     * adapter, state, modifier = Modifier)} keep positional argument {@code 0} in the positional
     * prefix even though a later argument is named and compiled JVM parameter 0 is named {@code
     * p0}.
     */
    static UExpression findNamedOrPositionalArgument(
            final UCallExpression call,
            final Set<String> targetParamNames,
            final int positionalSlot,
            final boolean requireLongOnCompiledAar,
            final int minArgsForUnresolved) {
        final List<UExpression> args = call.getValueArguments();
        // 1. Direct match by explicit Kotlin/UAST argument name or resolved parameter name.
        for (int i = 0; i < args.size(); i++) {
            final UExpression arg = args.get(i);
            final String paramName = parameterNameForArgument(call, arg);
            if (paramName != null && targetParamNames.contains(paramName)) {
                return unwrapArgument(arg);
            }
        }

        // 2. Count positional prefix arguments before the first named argument.
        int positionalPrefixLength = 0;
        while (positionalPrefixLength < args.size()
                && !isNamedArgument(call, args.get(positionalPrefixLength))) {
            positionalPrefixLength++;
        }
        if (positionalSlot < 0 || positionalSlot >= positionalPrefixLength) {
            return null;
        }

        final PsiMethod resolved = call.resolve();
        if (resolved != null) {
            if (!isCompiledPsi(resolved)) {
                // Source PSI preserves real parameter names; if positionalSlot matched, step 1
                // already returned it, so a mismatch here is a different overload (e.g., maxItems).
                return null;
            }
            final PsiParameter[] params = resolved.getParameterList().getParameters();
            if (positionalSlot >= params.length) {
                return null;
            }
            final String compiledParamName = params[positionalSlot].getName();
            if (compiledParamName != null
                    && !isSyntheticJvmParameterName(compiledParamName)
                    && !targetParamNames.contains(compiledParamName)) {
                return null;
            }
            if (requireLongOnCompiledAar && !isLongType(params[positionalSlot].getType())) {
                return null;
            }
            return unwrapArgument(args.get(positionalSlot));
        }

        if (args.size() < minArgsForUnresolved) {
            return null;
        }
        return unwrapArgument(args.get(positionalSlot));
    }

    /**
     * Matches a 1-argument Java/Kotlin setter call (including K1/K2 synthetic property setter calls
     * like {@code view.descendantFocusability = ...} when lowered to {@code UCallExpression}).
     */
    static PropertySetterMatch matchSetterCall(
            final UCallExpression call, final String setterMethodName) {
        if (call == null || !setterMethodName.equals(callName(call))) {
            return null;
        }
        final List<UExpression> args = call.getValueArguments();
        if (args.size() != 1) {
            return null;
        }
        return buildSetterMatch(call, args.get(0), explicitReceiver(call), call.getReceiverType());
    }

    /**
     * Matches a Kotlin property assignment {@code receiver.propertyName = value} or implicit {@code
     * propertyName = value} under K1/K2 UAST {@code UBinaryExpression(ASSIGN)}.
     */
    static PropertySetterMatch matchPropertyAssignment(
            final UBinaryExpression binary,
            final String propertyName,
            final String setterMethodName) {
        if (binary == null || !UastBinaryOperator.ASSIGN.equals(binary.getOperator())) {
            return null;
        }
        final UExpression left = unwrapParentheses(binary.getLeftOperand());
        UExpression explicitRec = null;
        UExpression leaf = left;
        if (left instanceof UQualifiedReferenceExpression) {
            final UQualifiedReferenceExpression qualified = (UQualifiedReferenceExpression) left;
            explicitRec = qualified.getReceiver();
            leaf = qualified.getSelector();
        }
        if (!(leaf instanceof UReferenceExpression)
                || !matchesPropertyReference(
                        (UReferenceExpression) leaf, propertyName, setterMethodName)) {
            return null;
        }
        return buildSetterMatch(
                binary,
                binary.getRightOperand(),
                explicitRec,
                explicitRec != null ? explicitRec.getExpressionType() : null);
    }

    private static PropertySetterMatch buildSetterMatch(
            final UElement node,
            final UExpression valueExpr,
            final UExpression explicitRec,
            final PsiType explicitRecType) {
        final Object resolved = resolveEffectiveReceiver(explicitRec, explicitRecType, node, 0);
        return new PropertySetterMatch(
                node,
                dedupeAnchorForPropertyWrite(node),
                valueExpr,
                resolved instanceof PsiType ? (PsiType) resolved : null,
                resolved instanceof PsiClass ? (PsiClass) resolved : null);
    }

    private static boolean matchesPropertyReference(
            final UReferenceExpression ref,
            final String propertyName,
            final String setterMethodName) {
        final String resolvedName = ref.getResolvedName();
        if (propertyName.equals(resolvedName) || setterMethodName.equals(resolvedName)) {
            return true;
        }
        final PsiElement resolved = ref.resolve();
        if (resolved instanceof PsiMethod) {
            final String name = ((PsiMethod) resolved).getName();
            if (setterMethodName.equals(name) || propertyName.equals(name)) {
                return true;
            }
        } else if (resolved instanceof PsiField) {
            if (propertyName.equals(((PsiField) resolved).getName())) {
                return true;
            }
        } else if (resolved instanceof KtProperty) {
            if (propertyName.equals(((KtProperty) resolved).getName())) {
                return true;
            }
        }
        final String source = ref.asSourceString();
        return propertyName.equals(source);
    }

    /**
     * Normalizes the canonical source-PSI anchor for a Kotlin property assignment or setter call so
     * K1 and K2 UAST never double-report when both {@code UBinaryExpression} and synthetic {@code
     * UCallExpression} visit the same Kotlin assignment expression.
     */
    static PsiElement dedupeAnchorForPropertyWrite(final UElement node) {
        if (node == null) {
            return null;
        }
        PsiElement src = node.getSourcePsi();
        if (src == null) {
            return null;
        }
        if (!isCompiledPsi(src)) {
            PsiElement current = src;
            for (int depth = 0; depth < 4 && current != null; depth++) {
                if (current instanceof KtBinaryExpression
                        && ((KtBinaryExpression) current).getOperationToken() == KtTokens.EQ) {
                    return current;
                }
                final PsiElement parent = current.getParent();
                if (parent instanceof KtBinaryExpression
                        && ((KtBinaryExpression) parent).getOperationToken() == KtTokens.EQ
                        && ((KtBinaryExpression) parent).getLeft() == current) {
                    return parent;
                }
                if (current instanceof KtSimpleNameExpression
                        && parent instanceof KtDotQualifiedExpression
                        && ((KtDotQualifiedExpression) parent).getSelectorExpression() == current) {
                    current = parent;
                    continue;
                }
                break;
            }
        }
        return src;
    }

    /**
     * Resolves the effective receiver ({@link PsiType} or enclosing {@link PsiClass}) of a method
     * call or property assignment, unwinding explicit {@code this}, {@code apply}/{@code run}/
     * {@code with} implicit scope receivers, {@code also}/{@code let} lambda parameters, and
     * finally the enclosing {@code UClass}.
     */
    private static Object resolveEffectiveReceiver(
            final UExpression explicitReceiver,
            final PsiType explicitReceiverType,
            final UElement site,
            final int depth) {
        if (depth > 8) {
            return null;
        }
        if (explicitReceiverType != null) {
            return explicitReceiverType;
        }
        if (explicitReceiver != null) {
            final UExpression unwrapped = unwrapReceiver(explicitReceiver);
            if (unwrapped instanceof UThisExpression) {
                final PsiType thisType = unwrapped.getExpressionType();
                return thisType != null
                        ? thisType
                        : resolveImplicitScopeOrClass(
                                site, ((UThisExpression) unwrapped).getLabel(), depth + 1);
            }
            if (unwrapped != null) {
                final PsiType exprType = unwrapped.getExpressionType();
                return exprType != null
                        ? exprType
                        : resolveParameterScopeLambdaReceiver(unwrapped, site, depth + 1);
            }
            return null;
        }
        return resolveImplicitScopeOrClass(site, null, depth + 1);
    }

    private static Object resolveImplicitScopeOrClass(
            final UElement site, final String targetLabel, final int depth) {
        UElement current = site != null ? site.getUastParent() : null;
        while (current != null) {
            if (current instanceof ULambdaExpression) {
                final UCallExpression scopeCall =
                        enclosingCallForLambda((ULambdaExpression) current);
                final String scopeName = scopeCall != null ? callName(scopeCall) : null;
                if (scopeName != null && (targetLabel == null || targetLabel.equals(scopeName))) {
                    if (ParchmentSymbolCatalog.RECEIVER_SCOPE_FUNCTIONS.contains(scopeName)) {
                        return resolveEffectiveReceiver(
                                explicitReceiver(scopeCall),
                                scopeCall.getReceiverType(),
                                scopeCall,
                                depth + 1);
                    }
                    if ("with".equals(scopeName)) {
                        final List<UExpression> args = scopeCall.getValueArguments();
                        if (!args.isEmpty()) {
                            final UExpression withTarget = unwrapArgument(args.get(0));
                            return resolveEffectiveReceiver(
                                    withTarget,
                                    withTarget != null ? withTarget.getExpressionType() : null,
                                    scopeCall,
                                    depth + 1);
                        }
                    }
                }
            } else if (current instanceof UClass) {
                final UClass uClass = (UClass) current;
                if (targetLabel == null || targetLabel.equals(uClass.getName())) {
                    return uClass.getJavaPsi();
                }
            }
            current = current.getUastParent();
        }
        return null;
    }

    private static Object resolveParameterScopeLambdaReceiver(
            final UExpression receiverExpr, final UElement site, final int depth) {
        if (!(receiverExpr instanceof UReferenceExpression)) {
            return null;
        }
        final UReferenceExpression ref = (UReferenceExpression) receiverExpr;
        final String refName =
                ref.getResolvedName() != null ? ref.getResolvedName() : ref.asSourceString();
        if (refName == null) {
            return null;
        }
        UElement current = site != null ? site.getUastParent() : null;
        while (current != null) {
            if (current instanceof ULambdaExpression) {
                final ULambdaExpression lambda = (ULambdaExpression) current;
                final UCallExpression scopeCall = enclosingCallForLambda(lambda);
                final String scopeName = scopeCall != null ? callName(scopeCall) : null;
                if (scopeName != null
                        && ParchmentSymbolCatalog.PARAMETER_SCOPE_FUNCTIONS.contains(scopeName)
                        && matchesSingleLambdaParam(lambda, refName)) {
                    return resolveEffectiveReceiver(
                            explicitReceiver(scopeCall),
                            scopeCall.getReceiverType(),
                            scopeCall,
                            depth + 1);
                }
            } else if (current instanceof UClass) {
                break;
            }
            current = current.getUastParent();
        }
        return null;
    }

    static boolean matchesSingleLambdaParam(final ULambdaExpression lambda, final String refName) {
        final List<UParameter> params = lambda.getValueParameters();
        if (params.isEmpty()) {
            return "it".equals(refName);
        }
        if (params.size() == 1) {
            final String pName = params.get(0).getName();
            return refName.equals(pName);
        }
        return false;
    }
}
