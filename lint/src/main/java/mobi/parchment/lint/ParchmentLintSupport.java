// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiCompiledElement;
import com.intellij.psi.PsiCompiledFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMember;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiNamedElement;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiType;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.jetbrains.kotlin.name.Name;
import org.jetbrains.kotlin.psi.KtAnnotationEntry;
import org.jetbrains.kotlin.psi.KtCallExpression;
import org.jetbrains.kotlin.psi.KtConstantExpression;
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression;
import org.jetbrains.kotlin.psi.KtExpression;
import org.jetbrains.kotlin.psi.KtParameter;
import org.jetbrains.kotlin.psi.KtParenthesizedExpression;
import org.jetbrains.kotlin.psi.KtProperty;
import org.jetbrains.kotlin.psi.KtPropertyAccessor;
import org.jetbrains.kotlin.psi.KtTypeReference;
import org.jetbrains.kotlin.psi.KtValueArgument;
import org.jetbrains.kotlin.psi.KtValueArgumentName;
import org.jetbrains.uast.UAnnotation;
import org.jetbrains.uast.UCallExpression;
import org.jetbrains.uast.UClass;
import org.jetbrains.uast.UElement;
import org.jetbrains.uast.UExpression;
import org.jetbrains.uast.UFile;
import org.jetbrains.uast.UIdentifier;
import org.jetbrains.uast.UImportStatement;
import org.jetbrains.uast.ULambdaExpression;
import org.jetbrains.uast.UMethod;
import org.jetbrains.uast.UNamedExpression;
import org.jetbrains.uast.UObjectLiteralExpression;
import org.jetbrains.uast.UParameter;
import org.jetbrains.uast.UParenthesizedExpression;
import org.jetbrains.uast.UQualifiedReferenceExpression;
import org.jetbrains.uast.UReferenceExpression;
import org.jetbrains.uast.UThisExpression;
import org.jetbrains.uast.UVariable;
import org.jetbrains.uast.UastCallKind;
import org.jetbrains.uast.UastFacade;
import org.jetbrains.uast.UastUtils;
import org.jetbrains.uast.kotlin.psi.UastKotlinPsiVariable;

final class ParchmentLintSupport {
    static final Set<String> COMPOSE_BRIDGE_HOSTS =
            Collections.unmodifiableSet(
                    new HashSet<String>(
                            Arrays.asList(
                                    "ParchmentShelf",
                                    "ParchmentList",
                                    "ParchmentGrid",
                                    "ParchmentPatternGrid",
                                    "ParchmentMasonryGrid",
                                    "ParchmentJustifiedGrid",
                                    "ParchmentCarousel",
                                    "ParchmentParallax")));

    static final Set<String> NATIVE_LAZY_HOSTS =
            Collections.unmodifiableSet(
                    new HashSet<String>(
                            Arrays.asList(
                                    "LazyParchmentPattern",
                                    "LazyHorizontalParchmentPattern",
                                    "LazyParchmentList",
                                    "LazyParchmentShelf",
                                    "LazyParchmentGrid",
                                    "LazyParchmentMasonryGrid",
                                    "LazyParchmentJustifiedGrid",
                                    "LazyParchmentCarousel",
                                    "LazyParchmentPager",
                                    "LazyParchmentCardDeck")));

    static final Set<String> ALL_COMPOSE_HOSTS =
            Collections.unmodifiableSet(
                    new HashSet<String>(
                            Arrays.asList(
                                    "ParchmentShelf",
                                    "ParchmentList",
                                    "ParchmentGrid",
                                    "ParchmentPatternGrid",
                                    "ParchmentMasonryGrid",
                                    "ParchmentJustifiedGrid",
                                    "ParchmentCarousel",
                                    "ParchmentParallax",
                                    "LazyParchmentPattern",
                                    "LazyHorizontalParchmentPattern",
                                    "LazyParchmentList",
                                    "LazyParchmentShelf",
                                    "LazyParchmentGrid",
                                    "LazyParchmentMasonryGrid",
                                    "LazyParchmentJustifiedGrid",
                                    "LazyParchmentCarousel",
                                    "LazyParchmentPager",
                                    "LazyParchmentCardDeck",
                                    "ParchmentParallaxStage")));

    static final Set<String> SINGLE_OWNER_CONTROLLER_TYPES =
            Collections.unmodifiableSet(
                    new HashSet<String>(
                            Arrays.asList(
                                    "mobi.parchment.compose.ParchmentHostController",
                                    "mobi.parchment.compose.ParchmentListController",
                                    "mobi.parchment.compose.ParchmentShelfController",
                                    "mobi.parchment.compose.ParchmentGridController",
                                    "mobi.parchment.compose.ParchmentPatternGridController",
                                    "mobi.parchment.compose.ParchmentMasonryGridController",
                                    "mobi.parchment.compose.ParchmentJustifiedGridController",
                                    "mobi.parchment.compose.ParchmentCarouselController",
                                    "mobi.parchment.compose.ParchmentParallaxController",
                                    "mobi.parchment.compose.lazy.ParchmentState",
                                    "mobi.parchment.compose.lazy.ParchmentCardDeckState",
                                    "ParchmentHostController",
                                    "ParchmentListController",
                                    "ParchmentShelfController",
                                    "ParchmentGridController",
                                    "ParchmentPatternGridController",
                                    "ParchmentMasonryGridController",
                                    "ParchmentJustifiedGridController",
                                    "ParchmentCarouselController",
                                    "ParchmentParallaxController",
                                    "ParchmentState",
                                    "ParchmentCardDeckState")));

    static final Set<String> ID_PARAMETER_NAMES =
            Collections.unmodifiableSet(
                    new HashSet<String>(
                            Arrays.asList(
                                    "shelfId", "listId", "gridId", "carouselId", "pairId", "id")));

    static final Set<String> REPEATING_LAMBDA_METHODS =
            Collections.unmodifiableSet(
                    new HashSet<String>(
                            Arrays.asList(
                                    "items",
                                    "itemsIndexed",
                                    "forEach",
                                    "forEachIndexed",
                                    "repeat",
                                    "HorizontalPager",
                                    "VerticalPager",
                                    "LazyParchmentPager")));

    static final Set<String> REMEMBER_FUNCTIONS =
            Collections.unmodifiableSet(
                    new HashSet<String>(
                            Arrays.asList("remember", "rememberSaveable", "rememberUpdatedState")));

    static final Set<String> NON_COMPOSABLE_EFFECT_OR_REMEMBER_FUNCTIONS =
            Collections.unmodifiableSet(
                    new HashSet<String>(
                            Arrays.asList(
                                    "remember",
                                    "rememberSaveable",
                                    "rememberUpdatedState",
                                    "derivedStateOf",
                                    "LaunchedEffect",
                                    "DisposableEffect",
                                    "SideEffect",
                                    "produceState",
                                    "onDispose")));

    private static final Set<String> TRANSPARENT_INLINE_FUNCTIONS =
            Collections.unmodifiableSet(
                    new HashSet<String>(
                            Arrays.asList(
                                    "forEach",
                                    "forEachIndexed",
                                    "repeat",
                                    "with",
                                    "let",
                                    "run",
                                    "apply",
                                    "also")));

    private static final Set<String> KNOWN_COMPOSABLE_CONTAINERS =
            Collections.unmodifiableSet(
                    new HashSet<String>(
                            Arrays.asList(
                                    "ParchmentShelf",
                                    "ParchmentList",
                                    "ParchmentGrid",
                                    "ParchmentPatternGrid",
                                    "ParchmentMasonryGrid",
                                    "ParchmentJustifiedGrid",
                                    "ParchmentCarousel",
                                    "ParchmentParallax",
                                    "LazyParchmentPattern",
                                    "LazyHorizontalParchmentPattern",
                                    "LazyParchmentList",
                                    "LazyParchmentShelf",
                                    "LazyParchmentGrid",
                                    "LazyParchmentMasonryGrid",
                                    "LazyParchmentJustifiedGrid",
                                    "LazyParchmentCarousel",
                                    "LazyParchmentPager",
                                    "LazyParchmentCardDeck",
                                    "ParchmentParallaxStage",
                                    "ParchmentMorphContainer",
                                    "ParchmentDepthBackdrop",
                                    "ParchmentDragHost",
                                    "setContent",
                                    "Column",
                                    "Row",
                                    "Box",
                                    "Surface",
                                    "Card",
                                    "Scaffold",
                                    "ConstraintLayout",
                                    "CompositionLocalProvider",
                                    "BoxWithConstraints",
                                    "LazyColumn",
                                    "LazyRow",
                                    "LazyVerticalGrid",
                                    "LazyHorizontalGrid",
                                    "TvLazyColumn",
                                    "TvLazyRow",
                                    "TvLazyVerticalGrid",
                                    "TvLazyHorizontalGrid",
                                    "NavigationDrawer",
                                    "ModalNavigationDrawer",
                                    "ImmersiveList",
                                    "HorizontalPager",
                                    "VerticalPager")));

    private static final String TV_MATERIAL3_PACKAGE_PREFIX = "androidx.tv.material3.";
    private static final String TV_MATERIAL3_PACKAGE = "androidx.tv.material3";
    private static final String TV_MATERIAL3_CAROUSEL_IMPORT = "androidx.tv.material3.Carousel";

    private static final String COMPOSABLE_ANNOTATION = "androidx.compose.runtime.Composable";
    private static final String COMPOSER_FQCN = "androidx.compose.runtime.Composer";

    private ParchmentLintSupport() {}

    static String callName(final UCallExpression call) {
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

    static UCallExpression enclosingCallForLambda(final ULambdaExpression lambda) {
        UElement current = lambda.getUastParent();
        while (current instanceof UParenthesizedExpression || current instanceof UNamedExpression) {
            current = current.getUastParent();
        }
        return current instanceof UCallExpression ? (UCallExpression) current : null;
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
        final UCallExpression enclosingCall = enclosingCallForLambda(lambda);
        if (enclosingCall != null) {
            final String enclosingName = callName(enclosingCall);
            if (enclosingName != null
                    && NON_COMPOSABLE_EFFECT_OR_REMEMBER_FUNCTIONS.contains(enclosingName)) {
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
                final PsiParameter param = findParameterForArgument(enclosingCall, arg);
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
            final String callName = callName(enclosingCall);
            if ((callName != null && KNOWN_COMPOSABLE_CONTAINERS.contains(callName))
                    || isTvMaterial3CarouselCall(enclosingCall)) {
                return true;
            }
            return false;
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
        final UCallExpression enclosingCall = enclosingCallForLambda(lambda);
        if (enclosingCall == null) {
            return false;
        }
        final String name = callName(enclosingCall);
        return name != null && TRANSPARENT_INLINE_FUNCTIONS.contains(name);
    }

    static boolean isNonComposableLambdaBoundary(final ULambdaExpression lambda) {
        final UCallExpression enclosingCall = enclosingCallForLambda(lambda);
        if (enclosingCall != null) {
            final String name = callName(enclosingCall);
            if (name != null && NON_COMPOSABLE_EFFECT_OR_REMEMBER_FUNCTIONS.contains(name)) {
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
                final UCallExpression enclosingCall = enclosingCallForLambda(lambda);
                if (enclosingCall != null) {
                    final String name = callName(enclosingCall);
                    if (name != null
                            && NON_COMPOSABLE_EFFECT_OR_REMEMBER_FUNCTIONS.contains(name)) {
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
            if (COMPOSABLE_ANNOTATION.equals(qualified) || "Composable".equals(qualified)) {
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
            if (COMPOSABLE_ANNOTATION.equals(qualified) || "Composable".equals(qualified)) {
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
        if (annotatedText.contains(COMPOSABLE_ANNOTATION)
                || annotatedText.contains("@Composable")) {
            return true;
        }
        if (type instanceof PsiClassType) {
            final PsiType[] typeArgs = ((PsiClassType) type).getParameters();
            for (int i = 0; i < typeArgs.length; i++) {
                final String argText = typeArgs[i].getCanonicalText();
                if (argText.contains(COMPOSER_FQCN)) {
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

    static boolean isAllocationExpression(final UExpression expression) {
        final UExpression unwrapped = unwrapCallExpression(expression);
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
            final String name = callName(call);
            return name != null && !name.isEmpty() && Character.isUpperCase(name.charAt(0));
        }
        return false;
    }

    static boolean isRememberCall(final UExpression expression) {
        final UExpression unwrapped = unwrapCallExpression(expression);
        if (unwrapped instanceof UCallExpression) {
            final String name = callName((UCallExpression) unwrapped);
            return name != null && REMEMBER_FUNCTIONS.contains(name);
        }
        return false;
    }

    static boolean isRepeatingLambdaCall(final UCallExpression call) {
        if (call == null) {
            return false;
        }
        final String name = callName(call);
        if (name == null) {
            return false;
        }
        if (REPEATING_LAMBDA_METHODS.contains(name)) {
            return true;
        }
        return "Carousel".equals(name) && isTvMaterial3CarouselCall(call);
    }

    static boolean isTvMaterial3CarouselCall(final UCallExpression call) {
        if (call == null || !"Carousel".equals(callName(call))) {
            return false;
        }
        final PsiMethod resolved = call.resolve();
        if (resolved != null) {
            final PsiClass owner = resolved.getContainingClass();
            final String ownerFqn = owner != null ? owner.getQualifiedName() : null;
            return ownerFqn != null && ownerFqn.startsWith(TV_MATERIAL3_PACKAGE_PREFIX);
        }
        UExpression receiver = call.getReceiver();
        if (receiver == null && call.getUastParent() instanceof UQualifiedReferenceExpression) {
            final UQualifiedReferenceExpression parent =
                    (UQualifiedReferenceExpression) call.getUastParent();
            if (parent.getSelector() == call) {
                receiver = parent.getReceiver();
            }
        }
        if (receiver != null) {
            final String receiverText = receiver.asSourceString();
            return TV_MATERIAL3_PACKAGE.equals(receiverText);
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
            if (TV_MATERIAL3_CAROUSEL_IMPORT.equals(text)
                    || (imp.isOnDemand()
                            && (TV_MATERIAL3_PACKAGE.equals(text)
                                    || (TV_MATERIAL3_PACKAGE_PREFIX + "*").equals(text)))) {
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
        final UExpression unwrapped = unwrapArgument(expression);
        if (unwrapped instanceof UQualifiedReferenceExpression) {
            final UQualifiedReferenceExpression qualified =
                    (UQualifiedReferenceExpression) unwrapped;
            final UExpression receiverExpr = unwrapParentheses(qualified.getReceiver());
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
        final UExpression unwrapped = unwrapArgument(expression);
        if (unwrapped instanceof UQualifiedReferenceExpression) {
            final UQualifiedReferenceExpression qualified =
                    (UQualifiedReferenceExpression) unwrapped;
            if (unwrapParentheses(qualified.getReceiver()) instanceof UThisExpression) {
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
}
