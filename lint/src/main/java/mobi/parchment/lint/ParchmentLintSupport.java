// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiNamedElement;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiType;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.jetbrains.uast.UAnnotation;
import org.jetbrains.uast.UCallExpression;
import org.jetbrains.uast.UElement;
import org.jetbrains.uast.UExpression;
import org.jetbrains.uast.UIdentifier;
import org.jetbrains.uast.ULambdaExpression;
import org.jetbrains.uast.UMethod;
import org.jetbrains.uast.UNamedExpression;
import org.jetbrains.uast.UObjectLiteralExpression;
import org.jetbrains.uast.UParenthesizedExpression;
import org.jetbrains.uast.UQualifiedReferenceExpression;
import org.jetbrains.uast.UReferenceExpression;
import org.jetbrains.uast.UastCallKind;
import org.jetbrains.uast.UastUtils;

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
                                    "ParchmentParallaxStage")));

    static final Set<String> SINGLE_OWNER_CONTROLLER_TYPES =
            Collections.unmodifiableSet(
                    new HashSet<String>(
                            Arrays.asList(
                                    "ParchmentHostController",
                                    "ParchmentListController",
                                    "ParchmentShelfController",
                                    "ParchmentGridController",
                                    "ParchmentPatternGridController",
                                    "ParchmentMasonryGridController",
                                    "ParchmentJustifiedGridController",
                                    "ParchmentCarouselController",
                                    "ParchmentParallaxController",
                                    "ParchmentState")));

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
                                    "repeat")));

    static final Set<String> REMEMBER_FUNCTIONS =
            Collections.unmodifiableSet(
                    new HashSet<String>(
                            Arrays.asList("remember", "rememberSaveable", "rememberUpdatedState")));

    private static final String COMPOSABLE_ANNOTATION = "androidx.compose.runtime.Composable";

    private ParchmentLintSupport() {}

    static String callName(final UCallExpression call) {
        final String methodName = call.getMethodName();
        if (methodName != null) {
            return methodName;
        }
        final UIdentifier identifier = call.getMethodIdentifier();
        return identifier != null ? identifier.getName() : null;
    }

    static String parameterNameForArgument(final UCallExpression call, final UExpression arg) {
        if (arg instanceof UNamedExpression) {
            return ((UNamedExpression) arg).getName();
        }
        final PsiMethod resolved = call.resolve();
        if (resolved == null) {
            return null;
        }
        final PsiParameter[] params = resolved.getParameterList().getParameters();
        for (int i = 0; i < params.length; i++) {
            if (call.getArgumentForParameter(i) == arg) {
                return params[i].getName();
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

    static boolean isInsideComposable(final UElement element) {
        UElement current = element;
        while (current != null) {
            if (current instanceof UMethod) {
                if (hasComposableAnnotation(((UMethod) current).getUAnnotations())) {
                    return true;
                }
            }
            if (current instanceof ULambdaExpression) {
                final UElement parent = current.getUastParent();
                if (parent instanceof UCallExpression) {
                    final String name = callName((UCallExpression) parent);
                    if (ALL_COMPOSE_HOSTS.contains(name)
                            || "setContent".equals(name)
                            || "Column".equals(name)
                            || "Row".equals(name)
                            || "Box".equals(name)) {
                        return true;
                    }
                }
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

    static UExpression unwrapCallExpression(final UExpression expression) {
        final UExpression unwrapped = unwrapParentheses(expression);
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

    static String resolveVariableKey(final UExpression expression) {
        final UExpression unwrapped = unwrapParentheses(expression);
        if (unwrapped instanceof UQualifiedReferenceExpression) {
            final UQualifiedReferenceExpression qualified =
                    (UQualifiedReferenceExpression) unwrapped;
            final String receiver = resolveVariableKey(qualified.getReceiver());
            final String selector = resolveVariableKey(qualified.getSelector());
            if (receiver != null && selector != null) {
                return receiver + "." + selector;
            }
        }
        if (unwrapped instanceof UReferenceExpression) {
            final UReferenceExpression ref = (UReferenceExpression) unwrapped;
            final PsiElement resolved = ref.resolve();
            if (resolved instanceof PsiNamedElement) {
                final String name = ((PsiNamedElement) resolved).getName();
                if (name != null) {
                    return name + "@" + resolved.getTextOffset();
                }
            }
            return ref.getResolvedName() != null ? ref.getResolvedName() : ref.asSourceString();
        }
        return null;
    }

    static String simpleReferenceName(final UExpression expression) {
        final UExpression unwrapped = unwrapParentheses(expression);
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
