// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Generates deterministic, zero-warning, API 21+ safe {@code TypedViewFactory} Java source code
 * from a parsed {@link XmlElement} tree.
 */
public final class LayoutJavaGenerator {
    static final String ANDROID_NS = "http://schemas.android.com/apk/res/android";
    static final String TOOLS_NS = "http://schemas.android.com/tools";
    private static final String TYPED_VIEW_FACTORY_PACKAGE = "mobi.parchment.widget.adapterview";
    private static final String TYPED_VIEW_FACTORY_FQCN =
            TYPED_VIEW_FACTORY_PACKAGE + ".TypedViewFactory";

    private static final Pattern DIMENSION_PATTERN =
            Pattern.compile("^([+-]?(?:\\d+(?:\\.\\d+)?|\\.\\d+))(dp|dip|sp|px)$");
    private static final Pattern INTEGER_PATTERN = Pattern.compile("^[+-]?\\d+$");

    private static final float MAX_ABS_DIMENSION = 1_000_000f;

    private static final Map<String, String> GRAVITY_FLAGS = createGravityFlags();
    private static final Map<String, String> SCALE_TYPES = createScaleTypes();
    private static final Map<String, String> ELLIPSIZE_MODES = createEllipsizeModes();
    private static final Map<String, String> RELATIVE_ANCHOR_RULES = createRelativeAnchorRules();
    private static final Map<String, String> RELATIVE_BOOLEAN_RULES = createRelativeBooleanRules();
    private static final Set<String> LAYOUT_MARGIN_ATTRS =
            Set.of(
                    "layout_margin",
                    "layout_marginLeft",
                    "layout_marginRight",
                    "layout_marginTop",
                    "layout_marginBottom",
                    "layout_marginStart",
                    "layout_marginEnd",
                    "layout_marginHorizontal",
                    "layout_marginVertical");
    private static final Set<String> PADDING_ATTRS =
            Set.of(
                    "padding",
                    "paddingLeft",
                    "paddingRight",
                    "paddingTop",
                    "paddingBottom",
                    "paddingStart",
                    "paddingEnd",
                    "paddingHorizontal",
                    "paddingVertical");
    private static final Set<String> COMMON_VIEW_ATTRS =
            Set.of(
                    "id",
                    "background",
                    "visibility",
                    "contentDescription",
                    "importantForAccessibility",
                    "alpha",
                    "elevation",
                    "minWidth",
                    "minHeight",
                    "clickable",
                    "enabled",
                    "focusable");
    private static final Set<String> LINEAR_LAYOUT_ATTRS =
            Set.of("orientation", "weightSum", "baselineAligned");
    private static final Set<String> IMAGE_VIEW_ATTRS =
            Set.of("scaleType", "src", "adjustViewBounds", "maxWidth", "maxHeight");
    private static final Set<String> TEXT_VIEW_ATTRS =
            Set.of(
                    "text",
                    "hint",
                    "textAppearance",
                    "textColor",
                    "textSize",
                    "maxLines",
                    "minLines",
                    "lines",
                    "singleLine",
                    "ellipsize",
                    "textAllCaps",
                    "includeFontPadding",
                    "textStyle",
                    "fontFamily",
                    "lineSpacingExtra",
                    "lineSpacingMultiplier",
                    "maxWidth",
                    "maxHeight");

    private LayoutJavaGenerator() {}

    public static String generate(
            final XmlElement root,
            final String layoutName,
            final String outputPackage,
            final String className,
            final String rPackage) {
        Identifiers.requireValidLayoutName(layoutName);
        return generate(root, layoutName + ".xml", layoutName, outputPackage, className, rPackage);
    }

    static String generate(
            final XmlElement root,
            final String sourceName,
            final String layoutName,
            final String outputPackage,
            final String className,
            final String rPackage) {
        Objects.requireNonNull(root, "root");
        Identifiers.requireValidLayoutName(layoutName);
        Identifiers.requireValidPackageName(outputPackage, "outputPackage");
        Identifiers.requireValidClassName(className);
        Identifiers.requireValidPackageName(rPackage, "rPackage");
        final String safeSourceName =
                sourceName == null || sourceName.isEmpty() ? layoutName + ".xml" : sourceName;
        final GenerationContext ctx =
                new GenerationContext(
                        safeSourceName, layoutName, outputPackage, className, rPackage);
        ctx.emitElement(root, null, null);
        return ctx.renderSource();
    }

    public static String generateInflaterFallback(
            final String layoutName,
            final String outputPackage,
            final String className,
            final String rPackage) {
        Identifiers.requireValidLayoutName(layoutName);
        Identifiers.requireValidPackageName(outputPackage, "outputPackage");
        Identifiers.requireValidClassName(className);
        Identifiers.requireValidPackageName(rPackage, "rPackage");
        final TreeSet<String> imports = new TreeSet<>();
        imports.add("android.content.Context");
        imports.add("android.view.LayoutInflater");
        imports.add("android.view.View");
        imports.add("android.view.ViewGroup");
        imports.add("java.util.Objects");
        if (!outputPackage.equals(rPackage)) {
            imports.add(rPackage + ".R");
        }
        if (!outputPackage.equals(TYPED_VIEW_FACTORY_PACKAGE)) {
            imports.add(TYPED_VIEW_FACTORY_FQCN);
        }

        final StringBuilder out = new StringBuilder(512);
        appendHeader(out, outputPackage, imports);
        out.append("/** Generated {@link TypedViewFactory} fallback for {@code ")
                .append(layoutName)
                .append(".xml}. */\n");
        out.append("public final class ")
                .append(className)
                .append(" implements TypedViewFactory {\n");
        out.append("    public static final ")
                .append(className)
                .append(" INSTANCE = new ")
                .append(className)
                .append("();\n\n");
        out.append("    public ").append(className).append("() {}\n\n");
        out.append("    @Override\n");
        out.append("    public View createView(\n");
        out.append(
                "            final Context context, final ViewGroup parent, final int viewType)"
                        + " {\n");
        out.append("        Objects.requireNonNull(context, \"context\");\n");
        out.append("        return LayoutInflater.from(context).inflate(R.layout.")
                .append(layoutName)
                .append(", parent, false);\n");
        out.append("    }\n");
        out.append("}\n");
        return out.toString();
    }

    private static void appendHeader(
            final StringBuilder out, final String outputPackage, final TreeSet<String> imports) {
        out.append("// SPDX-License-Identifier: Apache-2.0\n");
        out.append("// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.\n\n");
        out.append("package ").append(outputPackage).append(";\n\n");
        for (final String imp : imports) {
            out.append("import ").append(imp).append(";\n");
        }
        out.append('\n');
    }

    private enum HelperKind {
        NONE,
        DP_TO_PX,
        SP_TO_PX,
        DP_TO_PX_FLOAT,
        SP_TO_PX_FLOAT
    }

    private enum SignKind {
        NON_NEGATIVE_LITERAL,
        NEGATIVE_LITERAL,
        RUNTIME_DIMEN
    }

    private static final class DimExpr {
        final String code;
        final HelperKind helper;
        final boolean usesAppR;
        final SignKind sign;

        private DimExpr(
                final String code,
                final HelperKind helper,
                final boolean usesAppR,
                final SignKind sign) {
            this.code = code;
            this.helper = helper;
            this.usesAppR = usesAppR;
            this.sign = sign;
        }
    }

    private static final class ResourceRef {
        final String code;
        final boolean usesAppR;

        private ResourceRef(final String code, final boolean usesAppR) {
            this.code = code;
            this.usesAppR = usesAppR;
        }
    }

    private enum ViewKind {
        VIEW("View", "android.view.View", false),
        LINEAR_LAYOUT("LinearLayout", "android.widget.LinearLayout", true),
        FRAME_LAYOUT("FrameLayout", "android.widget.FrameLayout", true),
        RELATIVE_LAYOUT("RelativeLayout", "android.widget.RelativeLayout", true),
        TEXT_VIEW("TextView", "android.widget.TextView", false),
        IMAGE_VIEW("ImageView", "android.widget.ImageView", false),
        SPACE("Space", "android.widget.Space", false),
        CUSTOM(null, null, true);

        final String simpleName;
        final String importFqcn;
        final boolean allowsChildren;

        ViewKind(final String simpleName, final String importFqcn, final boolean allowsChildren) {
            this.simpleName = simpleName;
            this.importFqcn = importFqcn;
            this.allowsChildren = allowsChildren;
        }
    }

    private static final class GenerationContext {
        private final String sourceName;
        private final String layoutName;
        private final String outputPackage;
        private final String className;
        private final String rPackage;
        private final TreeSet<String> imports = new TreeSet<>();
        private final StringBuilder body = new StringBuilder(1024);

        private int nextViewIndex;
        private boolean rootNeedsMargins;
        private boolean needsChildLayoutParams;
        private boolean needsCreateStyledTextView;
        private boolean needsApplyStyleGravityAndWeight;
        private boolean needsApplyStyleLayoutParams;
        private boolean needsDpToPx;
        private boolean needsSpToPx;
        private boolean needsDpToPxFloat;
        private boolean needsSpToPxFloat;
        private boolean needsApplyTextColor;
        private boolean needsApplyTextAppearance;

        private GenerationContext(
                final String sourceName,
                final String layoutName,
                final String outputPackage,
                final String className,
                final String rPackage) {
            this.sourceName = sourceName;
            this.layoutName = layoutName;
            this.outputPackage = outputPackage;
            this.className = className;
            this.rPackage = rPackage;
            imports.add("android.content.Context");
            imports.add("android.view.View");
            imports.add("android.view.ViewGroup");
            imports.add("android.widget.FrameLayout");
            imports.add("android.widget.LinearLayout");
            imports.add("android.widget.RelativeLayout");
            imports.add("java.util.Objects");
            if (!outputPackage.equals(TYPED_VIEW_FACTORY_PACKAGE)) {
                imports.add(TYPED_VIEW_FACTORY_FQCN);
            }
        }

        private void useAppR() {
            if (!outputPackage.equals(rPackage)) {
                imports.add(rPackage + ".R");
            }
        }

        private void emitElement(
                final XmlElement element, final String parentVar, final ViewKind parentKind) {
            final int line = element.getLineNumber();
            final String tag = element.getTag();
            final ViewKind kind = resolveViewKind(tag, line);
            final boolean isRoot = parentVar == null;

            if (!kind.allowsChildren && !element.getChildren().isEmpty()) {
                throw LayoutCompilationException.unsupported(
                        sourceName, line, "View <" + tag + "> does not support child elements.");
            }

            final Map<String, XmlAttribute> androidAttrs = new LinkedHashMap<>();
            XmlAttribute styleAttr = null;
            for (final XmlAttribute attr : element.getAttributes()) {
                final String ns = attr.getNamespaceUri();
                if (TOOLS_NS.equals(ns)) {
                    continue;
                }
                if (ns.isEmpty()) {
                    if ("style".equals(attr.getLocalName())) {
                        if (kind == ViewKind.CUSTOM) {
                            throw LayoutCompilationException.unsupported(
                                    sourceName,
                                    line,
                                    "Unsupported attribute 'style' on custom view <" + tag + ">.");
                        }
                        styleAttr = attr;
                        continue;
                    }
                    throw LayoutCompilationException.unsupported(
                            sourceName,
                            line,
                            "Unsupported attribute '"
                                    + attr.getQualifiedName()
                                    + "' on <"
                                    + tag
                                    + ">.");
                }
                if (!ANDROID_NS.equals(ns)) {
                    throw LayoutCompilationException.unsupported(
                            sourceName,
                            line,
                            "Unsupported attribute '"
                                    + attr.getQualifiedName()
                                    + "' on <"
                                    + tag
                                    + ">.");
                }
                validateAndroidAttributeAllowed(attr, kind, parentKind, tag, line);
                androidAttrs.put(attr.getLocalName(), attr);
            }

            final XmlAttribute widthAttr = androidAttrs.get("layout_width");
            final XmlAttribute heightAttr = androidAttrs.get("layout_height");
            if (widthAttr == null || heightAttr == null) {
                throw LayoutCompilationException.unsupported(
                        sourceName,
                        line,
                        "Missing required android:layout_width or android:layout_height on <"
                                + tag
                                + ">.");
            }

            final String varName = isRoot ? "root" : "v" + (++nextViewIndex);
            if (!isRoot) {
                body.append('\n');
            }

            final String typeName;
            if (kind == ViewKind.CUSTOM) {
                typeName = tag;
            } else {
                imports.add(kind.importFqcn);
                typeName = kind.simpleName;
            }

            final String styleExpr =
                    styleAttr != null ? parseStyleRef(styleAttr.getValue(), "style", line) : null;
            emitConstructor(varName, typeName, kind, styleExpr);

            final String widthExpr = parseLayoutSize(widthAttr.getValue(), "layout_width", line);
            final String heightExpr = parseLayoutSize(heightAttr.getValue(), "layout_height", line);

            if (isRoot) {
                emitRootLayoutParams(varName, widthExpr, heightExpr, styleExpr, androidAttrs, line);
            }

            emitViewAttributes(varName, kind, styleExpr != null, androidAttrs, line);

            if (!isRoot) {
                emitChildAttachment(
                        varName,
                        parentVar,
                        parentKind,
                        widthExpr,
                        heightExpr,
                        styleExpr,
                        androidAttrs,
                        line);
            }

            for (final XmlElement child : element.getChildren()) {
                emitElement(child, varName, kind);
            }
        }

        private ViewKind resolveViewKind(final String tag, final int line) {
            switch (tag) {
                case "View":
                    return ViewKind.VIEW;
                case "LinearLayout":
                    return ViewKind.LINEAR_LAYOUT;
                case "FrameLayout":
                    return ViewKind.FRAME_LAYOUT;
                case "RelativeLayout":
                    return ViewKind.RELATIVE_LAYOUT;
                case "TextView":
                    return ViewKind.TEXT_VIEW;
                case "ImageView":
                    return ViewKind.IMAGE_VIEW;
                case "Space":
                    return ViewKind.SPACE;
                case "ViewGroup":
                case "merge":
                case "include":
                case "fragment":
                    throw LayoutCompilationException.unsupported(
                            sourceName, line, "Unsupported layout element <" + tag + ">.");
                default:
                    if (tag.contains(".")) {
                        if (!Identifiers.isValidFqcn(tag)) {
                            throw LayoutCompilationException.unsupported(
                                    sourceName,
                                    line,
                                    "Invalid custom view class name '" + tag + "'.");
                        }
                        return ViewKind.CUSTOM;
                    }
                    throw LayoutCompilationException.unsupported(
                            sourceName, line, "Unsupported view element <" + tag + ">.");
            }
        }

        private void validateAndroidAttributeAllowed(
                final XmlAttribute attr,
                final ViewKind kind,
                final ViewKind parentKind,
                final String tag,
                final int line) {
            final String name = attr.getLocalName();
            if ("layout_width".equals(name)
                    || "layout_height".equals(name)
                    || LAYOUT_MARGIN_ATTRS.contains(name)) {
                return;
            }
            if ("layout_gravity".equals(name)) {
                if (parentKind == null
                        || parentKind == ViewKind.LINEAR_LAYOUT
                        || parentKind == ViewKind.FRAME_LAYOUT
                        || parentKind == ViewKind.CUSTOM) {
                    return;
                }
                throw unsupportedAttr(attr, tag, line);
            }
            if ("layout_weight".equals(name)) {
                if (parentKind == null
                        || parentKind == ViewKind.LINEAR_LAYOUT
                        || parentKind == ViewKind.CUSTOM) {
                    return;
                }
                throw unsupportedAttr(attr, tag, line);
            }
            if (RELATIVE_ANCHOR_RULES.containsKey(name)
                    || RELATIVE_BOOLEAN_RULES.containsKey(name)
                    || "layout_alignWithParentIfMissing".equals(name)) {
                if (parentKind == null
                        || parentKind == ViewKind.RELATIVE_LAYOUT
                        || parentKind == ViewKind.CUSTOM) {
                    return;
                }
                throw unsupportedAttr(attr, tag, line);
            }
            if (COMMON_VIEW_ATTRS.contains(name) || PADDING_ATTRS.contains(name)) {
                return;
            }
            if ("gravity".equals(name)) {
                if (kind == ViewKind.LINEAR_LAYOUT
                        || kind == ViewKind.RELATIVE_LAYOUT
                        || kind == ViewKind.TEXT_VIEW
                        || kind == ViewKind.CUSTOM) {
                    return;
                }
                throw unsupportedAttr(attr, tag, line);
            }
            if (LINEAR_LAYOUT_ATTRS.contains(name)) {
                if (kind == ViewKind.LINEAR_LAYOUT || kind == ViewKind.CUSTOM) {
                    return;
                }
                throw unsupportedAttr(attr, tag, line);
            }
            if (IMAGE_VIEW_ATTRS.contains(name)
                    && (kind == ViewKind.IMAGE_VIEW || kind == ViewKind.CUSTOM)) {
                return;
            }
            if (TEXT_VIEW_ATTRS.contains(name)
                    && (kind == ViewKind.TEXT_VIEW || kind == ViewKind.CUSTOM)) {
                return;
            }
            throw unsupportedAttr(attr, tag, line);
        }

        private LayoutCompilationException unsupportedAttr(
                final XmlAttribute attr, final String tag, final int line) {
            return LayoutCompilationException.unsupported(
                    sourceName,
                    line,
                    "Unsupported attribute '" + attr.getQualifiedName() + "' on <" + tag + ">.");
        }

        private void emitConstructor(
                final String varName,
                final String typeName,
                final ViewKind kind,
                final String styleExpr) {
            body.append("        final ")
                    .append(typeName)
                    .append(' ')
                    .append(varName)
                    .append(" = ");
            if (kind == ViewKind.CUSTOM) {
                body.append("new ").append(typeName).append("(context, null);\n");
            } else if (styleExpr != null && kind == ViewKind.TEXT_VIEW) {
                needsCreateStyledTextView = true;
                imports.add("android.util.TypedValue");
                imports.add("android.view.ContextThemeWrapper");
                body.append("createStyledTextView(context, ").append(styleExpr).append(");\n");
            } else if (styleExpr != null) {
                body.append("new ")
                        .append(typeName)
                        .append("(context, null, 0, ")
                        .append(styleExpr)
                        .append(");\n");
            } else {
                body.append("new ").append(typeName).append("(context);\n");
            }
        }

        private String emitDim(final DimExpr dim) {
            if (dim.usesAppR) {
                useAppR();
            }
            switch (dim.helper) {
                case DP_TO_PX:
                    imports.add("android.util.TypedValue");
                    needsDpToPx = true;
                    break;
                case SP_TO_PX:
                    imports.add("android.util.TypedValue");
                    needsSpToPx = true;
                    break;
                case DP_TO_PX_FLOAT:
                    imports.add("android.util.TypedValue");
                    needsDpToPxFloat = true;
                    break;
                case SP_TO_PX_FLOAT:
                    imports.add("android.util.TypedValue");
                    needsSpToPxFloat = true;
                    break;
                case NONE:
                default:
                    break;
            }
            return dim.code;
        }

        private void markNeedsApplyStyleGravityAndWeight() {
            needsApplyStyleGravityAndWeight = true;
            imports.add("android.content.res.TypedArray");
        }

        private void markNeedsApplyStyleLayoutParams() {
            needsApplyStyleLayoutParams = true;
            imports.add("android.content.res.TypedArray");
            imports.add("android.os.Build");
        }

        private void emitRootLayoutParams(
                final String varName,
                final String widthExpr,
                final String heightExpr,
                final String styleExpr,
                final Map<String, XmlAttribute> attrs,
                final int line) {
            final Map<String, DimExpr> marginDims = parseAllMarginDims(attrs, line);
            final boolean hasMargins = hasEffectiveMargins(marginDims);
            final boolean hasGravity = attrs.containsKey("layout_gravity");
            final boolean hasWeight = attrs.containsKey("layout_weight");
            final boolean hasRelativeRules = validateAndHasEffectiveRelativeRules(attrs, line);
            final boolean hasStyle = styleExpr != null;
            if (hasMargins || hasStyle) {
                rootNeedsMargins = true;
            }

            if (!hasMargins && !hasGravity && !hasWeight && !hasRelativeRules && !hasStyle) {
                body.append("        ")
                        .append(varName)
                        .append(".setLayoutParams(createRootLayoutParams(parent, ")
                        .append(widthExpr)
                        .append(", ")
                        .append(heightExpr)
                        .append("));\n");
                return;
            }

            final String lpType =
                    (hasMargins || hasStyle)
                            ? "ViewGroup.MarginLayoutParams"
                            : "ViewGroup.LayoutParams";
            final String lpVar = varName + "Lp";
            body.append("        final ")
                    .append(lpType)
                    .append(' ')
                    .append(lpVar)
                    .append(" = createRootLayoutParams(parent, ")
                    .append(widthExpr)
                    .append(", ")
                    .append(heightExpr)
                    .append(");\n");
            if (hasStyle || hasMargins) {
                emitStyleAndMargins(lpVar, styleExpr, marginDims);
            }
            emitDynamicParentLayoutParams(lpVar, varName, attrs, hasRelativeRules, line);
            body.append("        ")
                    .append(varName)
                    .append(".setLayoutParams(")
                    .append(lpVar)
                    .append(");\n");
        }

        private void emitChildAttachment(
                final String varName,
                final String parentVar,
                final ViewKind parentKind,
                final String widthExpr,
                final String heightExpr,
                final String styleExpr,
                final Map<String, XmlAttribute> attrs,
                final int line) {
            final Map<String, DimExpr> marginDims = parseAllMarginDims(attrs, line);
            final boolean hasMargins = hasEffectiveMargins(marginDims);
            final boolean hasGravity = attrs.containsKey("layout_gravity");
            final boolean hasWeight = attrs.containsKey("layout_weight");
            final boolean hasRelativeRules = validateAndHasEffectiveRelativeRules(attrs, line);
            final boolean hasStyle = styleExpr != null;
            final boolean needsMutations =
                    hasMargins || hasGravity || hasWeight || hasRelativeRules || hasStyle;

            if (parentKind == ViewKind.CUSTOM) {
                needsChildLayoutParams = true;
                if (!needsMutations) {
                    body.append("        ")
                            .append(parentVar)
                            .append(".addView(")
                            .append(varName)
                            .append(", createChildLayoutParams(")
                            .append(parentVar)
                            .append(", ")
                            .append(widthExpr)
                            .append(", ")
                            .append(heightExpr)
                            .append("));\n");
                    return;
                }
                final String lpVar = varName + "Lp";
                body.append("        final ViewGroup.MarginLayoutParams ")
                        .append(lpVar)
                        .append(" = createChildLayoutParams(")
                        .append(parentVar)
                        .append(", ")
                        .append(widthExpr)
                        .append(", ")
                        .append(heightExpr)
                        .append(");\n");
                if (hasStyle || hasMargins) {
                    emitStyleAndMargins(lpVar, styleExpr, marginDims);
                }
                emitDynamicParentLayoutParams(lpVar, varName, attrs, hasRelativeRules, line);
                body.append("        ")
                        .append(parentVar)
                        .append(".addView(")
                        .append(varName)
                        .append(", ")
                        .append(lpVar)
                        .append(");\n");
                return;
            }

            final String lpClass;
            if (parentKind == ViewKind.LINEAR_LAYOUT) {
                lpClass = "LinearLayout.LayoutParams";
            } else if (parentKind == ViewKind.FRAME_LAYOUT) {
                lpClass = "FrameLayout.LayoutParams";
            } else {
                lpClass = "RelativeLayout.LayoutParams";
            }

            if (!needsMutations) {
                body.append("        ")
                        .append(parentVar)
                        .append(".addView(")
                        .append(varName)
                        .append(", new ")
                        .append(lpClass)
                        .append('(')
                        .append(widthExpr)
                        .append(", ")
                        .append(heightExpr)
                        .append("));\n");
                return;
            }

            final String lpVar = varName + "Lp";
            body.append("        final ")
                    .append(lpClass)
                    .append(' ')
                    .append(lpVar)
                    .append(" = new ")
                    .append(lpClass)
                    .append('(')
                    .append(widthExpr)
                    .append(", ")
                    .append(heightExpr)
                    .append(");\n");
            if (hasStyle || hasMargins) {
                emitStyleAndMargins(lpVar, styleExpr, marginDims);
            }
            if (hasGravity) {
                final String gravityExpr =
                        parseGravity(
                                attrs.get("layout_gravity").getValue(), "layout_gravity", line);
                body.append("        ")
                        .append(lpVar)
                        .append(".gravity = ")
                        .append(gravityExpr)
                        .append(";\n");
            }
            if (hasWeight) {
                final String weightExpr =
                        parseFloatLiteral(
                                attrs.get("layout_weight").getValue(), "layout_weight", line);
                body.append("        ")
                        .append(lpVar)
                        .append(".weight = ")
                        .append(weightExpr)
                        .append(";\n");
            }
            if (hasRelativeRules) {
                emitRelativeRules(lpVar, attrs, line);
            }
            body.append("        ")
                    .append(parentVar)
                    .append(".addView(")
                    .append(varName)
                    .append(", ")
                    .append(lpVar)
                    .append(");\n");
        }

        private void emitDynamicParentLayoutParams(
                final String lpVar,
                final String varName,
                final Map<String, XmlAttribute> attrs,
                final boolean hasRelativeRules,
                final int line) {
            if (attrs.containsKey("layout_gravity")) {
                final String gravityExpr =
                        parseGravity(
                                attrs.get("layout_gravity").getValue(), "layout_gravity", line);
                body.append("        if (")
                        .append(lpVar)
                        .append(" instanceof LinearLayout.LayoutParams) {\n");
                body.append("            ((LinearLayout.LayoutParams) ")
                        .append(lpVar)
                        .append(").gravity = ")
                        .append(gravityExpr)
                        .append(";\n");
                body.append("        } else if (")
                        .append(lpVar)
                        .append(" instanceof FrameLayout.LayoutParams) {\n");
                body.append("            ((FrameLayout.LayoutParams) ")
                        .append(lpVar)
                        .append(").gravity = ")
                        .append(gravityExpr)
                        .append(";\n");
                body.append("        }\n");
            }
            if (attrs.containsKey("layout_weight")) {
                final String weightExpr =
                        parseFloatLiteral(
                                attrs.get("layout_weight").getValue(), "layout_weight", line);
                body.append("        if (")
                        .append(lpVar)
                        .append(" instanceof LinearLayout.LayoutParams) {\n");
                body.append("            ((LinearLayout.LayoutParams) ")
                        .append(lpVar)
                        .append(").weight = ")
                        .append(weightExpr)
                        .append(";\n");
                body.append("        }\n");
            }
            if (hasRelativeRules) {
                final String rlVar = varName + "RelativeLp";
                body.append("        if (")
                        .append(lpVar)
                        .append(" instanceof RelativeLayout.LayoutParams) {\n");
                body.append("            final RelativeLayout.LayoutParams ")
                        .append(rlVar)
                        .append(" = (RelativeLayout.LayoutParams) ")
                        .append(lpVar)
                        .append(";\n");
                emitRelativeRulesIndented(rlVar, attrs, line, "            ");
                body.append("        }\n");
            }
        }

        private Map<String, DimExpr> parseAllMarginDims(
                final Map<String, XmlAttribute> attrs, final int line) {
            final Map<String, DimExpr> parsed = new LinkedHashMap<>();
            for (final String key : LAYOUT_MARGIN_ATTRS) {
                final XmlAttribute attr = attrs.get(key);
                if (attr != null) {
                    parsed.put(key, parseDimPx(attr.getValue(), key, true, line));
                }
            }
            return parsed;
        }

        private boolean hasEffectiveMargins(final Map<String, DimExpr> dims) {
            if (dims.isEmpty()) {
                return false;
            }
            final DimExpr all = dims.get("layout_margin");
            if (all != null && all.sign != SignKind.NEGATIVE_LITERAL) {
                return true;
            }
            return hasEffectiveNonAllMargins(dims);
        }

        private boolean hasEffectiveNonAllMargins(final Map<String, DimExpr> dims) {
            final DimExpr horiz = dims.get("layout_marginHorizontal");
            final DimExpr vert = dims.get("layout_marginVertical");
            return (horiz != null && horiz.sign != SignKind.NEGATIVE_LITERAL)
                    || (vert != null && vert.sign != SignKind.NEGATIVE_LITERAL)
                    || dims.containsKey("layout_marginLeft")
                    || dims.containsKey("layout_marginTop")
                    || dims.containsKey("layout_marginRight")
                    || dims.containsKey("layout_marginBottom")
                    || dims.containsKey("layout_marginStart")
                    || dims.containsKey("layout_marginEnd");
        }

        /**
         * Emits style layout params and margins matching exact AOSP {@code
         * ViewGroup.MarginLayoutParams(Context, AttributeSet)} precedence: {@code layout_margin >=
         * 0} overrides ALL other margin attributes (including style {@code
         * layout_marginStart}/{@code layout_marginEnd}, axis, physical, and start/end) while still
         * applying style {@code layout_gravity}/{@code layout_weight}; otherwise full style layout
         * params run before non-all XML margin overrides. Negative aggregate margins are ignored
         * identically to AOSP.
         */
        private void emitStyleAndMargins(
                final String lpVar, final String styleExpr, final Map<String, DimExpr> dims) {
            final DimExpr all = dims.get("layout_margin");
            if (all != null && all.sign == SignKind.NON_NEGATIVE_LITERAL) {
                if (styleExpr != null) {
                    markNeedsApplyStyleGravityAndWeight();
                    body.append("        applyStyleGravityAndWeight(context, ")
                            .append(styleExpr)
                            .append(", ")
                            .append(lpVar)
                            .append(");\n");
                }
                final String expr = emitDim(all);
                final String val =
                        isNonTrivialExpr(expr)
                                ? emitLocalIntIndented("        ", lpVar + "Margin", expr)
                                : expr;
                body.append("        ")
                        .append(lpVar)
                        .append(".setMargins(")
                        .append(val)
                        .append(", ")
                        .append(val)
                        .append(", ")
                        .append(val)
                        .append(", ")
                        .append(val)
                        .append(");\n");
                return;
            }
            if (all != null && all.sign == SignKind.RUNTIME_DIMEN) {
                final String val = emitLocalIntIndented("        ", lpVar + "Margin", emitDim(all));
                body.append("        if (").append(val).append(" >= 0) {\n");
                if (styleExpr != null) {
                    markNeedsApplyStyleGravityAndWeight();
                    body.append("            applyStyleGravityAndWeight(context, ")
                            .append(styleExpr)
                            .append(", ")
                            .append(lpVar)
                            .append(");\n");
                }
                body.append("            ")
                        .append(lpVar)
                        .append(".setMargins(")
                        .append(val)
                        .append(", ")
                        .append(val)
                        .append(", ")
                        .append(val)
                        .append(", ")
                        .append(val)
                        .append(");\n");
                if (styleExpr != null || hasEffectiveNonAllMargins(dims)) {
                    body.append("        } else {\n");
                    if (styleExpr != null) {
                        markNeedsApplyStyleLayoutParams();
                        body.append("            applyStyleLayoutParams(context, ")
                                .append(styleExpr)
                                .append(", ")
                                .append(lpVar)
                                .append(");\n");
                    }
                    if (hasEffectiveNonAllMargins(dims)) {
                        emitNonAllMargins(lpVar, dims, "            ");
                    }
                }
                body.append("        }\n");
                return;
            }
            if (styleExpr != null) {
                markNeedsApplyStyleLayoutParams();
                body.append("        applyStyleLayoutParams(context, ")
                        .append(styleExpr)
                        .append(", ")
                        .append(lpVar)
                        .append(");\n");
            }
            if (hasEffectiveNonAllMargins(dims)) {
                emitNonAllMargins(lpVar, dims, "        ");
            }
        }

        private void emitNonAllMargins(
                final String lpVar, final Map<String, DimExpr> dims, final String indent) {
            final DimExpr horiz = dims.get("layout_marginHorizontal");
            final DimExpr vert = dims.get("layout_marginVertical");
            final DimExpr left = dims.get("layout_marginLeft");
            final DimExpr top = dims.get("layout_marginTop");
            final DimExpr right = dims.get("layout_marginRight");
            final DimExpr bottom = dims.get("layout_marginBottom");
            final DimExpr start = dims.get("layout_marginStart");
            final DimExpr end = dims.get("layout_marginEnd");

            final boolean horizIsRuntime = horiz != null && horiz.sign == SignKind.RUNTIME_DIMEN;
            final boolean vertIsRuntime = vert != null && vert.sign == SignKind.RUNTIME_DIMEN;

            if (!horizIsRuntime && !vertIsRuntime) {
                final String baseHoriz;
                if (horiz != null && horiz.sign == SignKind.NON_NEGATIVE_LITERAL) {
                    final String expr = emitDim(horiz);
                    baseHoriz =
                            isNonTrivialExpr(expr)
                                    ? emitLocalIntIndented(indent, lpVar + "MarginHorizontal", expr)
                                    : expr;
                } else {
                    baseHoriz = null;
                }
                final String baseVert;
                if (vert != null && vert.sign == SignKind.NON_NEGATIVE_LITERAL) {
                    final String expr = emitDim(vert);
                    baseVert =
                            isNonTrivialExpr(expr)
                                    ? emitLocalIntIndented(indent, lpVar + "MarginVertical", expr)
                                    : expr;
                } else {
                    baseVert = null;
                }

                final String leftExpr =
                        baseHoriz != null ? baseHoriz : (left != null ? emitDim(left) : null);
                final String rightExpr =
                        baseHoriz != null ? baseHoriz : (right != null ? emitDim(right) : null);
                final String topExpr =
                        baseVert != null ? baseVert : (top != null ? emitDim(top) : null);
                final String bottomExpr =
                        baseVert != null ? baseVert : (bottom != null ? emitDim(bottom) : null);

                if (leftExpr != null
                        && topExpr != null
                        && rightExpr != null
                        && bottomExpr != null) {
                    body.append(indent)
                            .append(lpVar)
                            .append(".setMargins(")
                            .append(leftExpr)
                            .append(", ")
                            .append(topExpr)
                            .append(", ")
                            .append(rightExpr)
                            .append(", ")
                            .append(bottomExpr)
                            .append(");\n");
                } else {
                    if (leftExpr != null) {
                        body.append(indent)
                                .append(lpVar)
                                .append(".leftMargin = ")
                                .append(leftExpr)
                                .append(";\n");
                    }
                    if (topExpr != null) {
                        body.append(indent)
                                .append(lpVar)
                                .append(".topMargin = ")
                                .append(topExpr)
                                .append(";\n");
                    }
                    if (rightExpr != null) {
                        body.append(indent)
                                .append(lpVar)
                                .append(".rightMargin = ")
                                .append(rightExpr)
                                .append(";\n");
                    }
                    if (bottomExpr != null) {
                        body.append(indent)
                                .append(lpVar)
                                .append(".bottomMargin = ")
                                .append(bottomExpr)
                                .append(";\n");
                    }
                }
            } else {
                // Horizontal axis (runtime @dimen or static)
                if (horizIsRuntime) {
                    final String val =
                            emitLocalIntIndented(
                                    indent, lpVar + "MarginHorizontal", emitDim(horiz));
                    body.append(indent).append("if (").append(val).append(" >= 0) {\n");
                    body.append(indent)
                            .append("    ")
                            .append(lpVar)
                            .append(".leftMargin = ")
                            .append(val)
                            .append(";\n");
                    body.append(indent)
                            .append("    ")
                            .append(lpVar)
                            .append(".rightMargin = ")
                            .append(val)
                            .append(";\n");
                    if (left != null || right != null) {
                        body.append(indent).append("} else {\n");
                        if (left != null) {
                            body.append(indent)
                                    .append("    ")
                                    .append(lpVar)
                                    .append(".leftMargin = ")
                                    .append(emitDim(left))
                                    .append(";\n");
                        }
                        if (right != null) {
                            body.append(indent)
                                    .append("    ")
                                    .append(lpVar)
                                    .append(".rightMargin = ")
                                    .append(emitDim(right))
                                    .append(";\n");
                        }
                    }
                    body.append(indent).append("}\n");
                } else if (horiz != null && horiz.sign == SignKind.NON_NEGATIVE_LITERAL) {
                    final String expr = emitDim(horiz);
                    final String val =
                            isNonTrivialExpr(expr)
                                    ? emitLocalIntIndented(indent, lpVar + "MarginHorizontal", expr)
                                    : expr;
                    body.append(indent)
                            .append(lpVar)
                            .append(".leftMargin = ")
                            .append(val)
                            .append(";\n");
                    body.append(indent)
                            .append(lpVar)
                            .append(".rightMargin = ")
                            .append(val)
                            .append(";\n");
                } else {
                    if (left != null) {
                        body.append(indent)
                                .append(lpVar)
                                .append(".leftMargin = ")
                                .append(emitDim(left))
                                .append(";\n");
                    }
                    if (right != null) {
                        body.append(indent)
                                .append(lpVar)
                                .append(".rightMargin = ")
                                .append(emitDim(right))
                                .append(";\n");
                    }
                }

                // Vertical axis (runtime @dimen or static)
                if (vertIsRuntime) {
                    final String val =
                            emitLocalIntIndented(indent, lpVar + "MarginVertical", emitDim(vert));
                    body.append(indent).append("if (").append(val).append(" >= 0) {\n");
                    body.append(indent)
                            .append("    ")
                            .append(lpVar)
                            .append(".topMargin = ")
                            .append(val)
                            .append(";\n");
                    body.append(indent)
                            .append("    ")
                            .append(lpVar)
                            .append(".bottomMargin = ")
                            .append(val)
                            .append(";\n");
                    if (top != null || bottom != null) {
                        body.append(indent).append("} else {\n");
                        if (top != null) {
                            body.append(indent)
                                    .append("    ")
                                    .append(lpVar)
                                    .append(".topMargin = ")
                                    .append(emitDim(top))
                                    .append(";\n");
                        }
                        if (bottom != null) {
                            body.append(indent)
                                    .append("    ")
                                    .append(lpVar)
                                    .append(".bottomMargin = ")
                                    .append(emitDim(bottom))
                                    .append(";\n");
                        }
                    }
                    body.append(indent).append("}\n");
                } else if (vert != null && vert.sign == SignKind.NON_NEGATIVE_LITERAL) {
                    final String expr = emitDim(vert);
                    final String val =
                            isNonTrivialExpr(expr)
                                    ? emitLocalIntIndented(indent, lpVar + "MarginVertical", expr)
                                    : expr;
                    body.append(indent)
                            .append(lpVar)
                            .append(".topMargin = ")
                            .append(val)
                            .append(";\n");
                    body.append(indent)
                            .append(lpVar)
                            .append(".bottomMargin = ")
                            .append(val)
                            .append(";\n");
                } else {
                    if (top != null) {
                        body.append(indent)
                                .append(lpVar)
                                .append(".topMargin = ")
                                .append(emitDim(top))
                                .append(";\n");
                    }
                    if (bottom != null) {
                        body.append(indent)
                                .append(lpVar)
                                .append(".bottomMargin = ")
                                .append(emitDim(bottom))
                                .append(";\n");
                    }
                }
            }

            if (start != null) {
                body.append(indent)
                        .append(lpVar)
                        .append(".setMarginStart(")
                        .append(emitDim(start))
                        .append(");\n");
            }
            if (end != null) {
                body.append(indent)
                        .append(lpVar)
                        .append(".setMarginEnd(")
                        .append(emitDim(end))
                        .append(");\n");
            }
        }

        private void emitRelativeRules(
                final String lpVar, final Map<String, XmlAttribute> attrs, final int line) {
            emitRelativeRulesIndented(lpVar, attrs, line, "        ");
        }

        private void emitRelativeRulesIndented(
                final String lpVar,
                final Map<String, XmlAttribute> attrs,
                final int line,
                final String indent) {
            for (final Map.Entry<String, String> entry : RELATIVE_ANCHOR_RULES.entrySet()) {
                final XmlAttribute attr = attrs.get(entry.getKey());
                if (attr != null) {
                    final String idExpr = parseIdRef(attr.getValue(), entry.getKey(), line);
                    body.append(indent)
                            .append(lpVar)
                            .append(".addRule(RelativeLayout.")
                            .append(entry.getValue())
                            .append(", ")
                            .append(idExpr)
                            .append(");\n");
                }
            }
            for (final Map.Entry<String, String> entry : RELATIVE_BOOLEAN_RULES.entrySet()) {
                final XmlAttribute attr = attrs.get(entry.getKey());
                if (attr != null) {
                    if (parseBoolean(attr.getValue(), entry.getKey(), line)) {
                        body.append(indent)
                                .append(lpVar)
                                .append(".addRule(RelativeLayout.")
                                .append(entry.getValue())
                                .append(");\n");
                    }
                }
            }
            final XmlAttribute alignWithParent = attrs.get("layout_alignWithParentIfMissing");
            if (alignWithParent != null) {
                final boolean value =
                        parseBoolean(
                                alignWithParent.getValue(),
                                "layout_alignWithParentIfMissing",
                                line);
                body.append(indent)
                        .append(lpVar)
                        .append(".alignWithParent = ")
                        .append(value)
                        .append(";\n");
            }
        }

        private void emitViewAttributes(
                final String varName,
                final ViewKind kind,
                final boolean hasStyle,
                final Map<String, XmlAttribute> attrs,
                final int line) {
            // 1. android:id
            if (attrs.containsKey("id")) {
                final String idExpr = parseIdRef(attrs.get("id").getValue(), "id", line);
                body.append("        ")
                        .append(varName)
                        .append(".setId(")
                        .append(idExpr)
                        .append(");\n");
            }

            // 2. LinearLayout / gravity attributes
            if (attrs.containsKey("orientation")) {
                final String val = attrs.get("orientation").getValue();
                final String orientationExpr;
                if ("horizontal".equals(val)) {
                    orientationExpr = "LinearLayout.HORIZONTAL";
                } else if ("vertical".equals(val)) {
                    orientationExpr = "LinearLayout.VERTICAL";
                } else {
                    throw invalidValue("android:orientation", val, line);
                }
                body.append("        ")
                        .append(varName)
                        .append(".setOrientation(")
                        .append(orientationExpr)
                        .append(");\n");
            }
            if (attrs.containsKey("gravity")) {
                final String gravityExpr =
                        parseGravity(attrs.get("gravity").getValue(), "gravity", line);
                body.append("        ")
                        .append(varName)
                        .append(".setGravity(")
                        .append(gravityExpr)
                        .append(");\n");
            }
            if (attrs.containsKey("weightSum")) {
                final String weightSum =
                        parseFloatLiteral(attrs.get("weightSum").getValue(), "weightSum", line);
                body.append("        ")
                        .append(varName)
                        .append(".setWeightSum(")
                        .append(weightSum)
                        .append(");\n");
            }
            if (attrs.containsKey("baselineAligned")) {
                final boolean aligned =
                        parseBoolean(
                                attrs.get("baselineAligned").getValue(), "baselineAligned", line);
                body.append("        ")
                        .append(varName)
                        .append(".setBaselineAligned(")
                        .append(aligned)
                        .append(");\n");
            }

            // 3. android:background (ALWAYS emitted BEFORE padding so drawable padding never
            // clobbers explicit XML padding)
            if (attrs.containsKey("background")) {
                emitBackground(varName, attrs.get("background").getValue(), line);
            }

            // 4. android:padding* (all 9, exact AOSP precedence & RTL preservation)
            if (hasAny(attrs, PADDING_ATTRS)) {
                emitPadding(varName, kind, hasStyle, attrs, line);
            }

            // 5. Common View attributes
            if (attrs.containsKey("visibility")) {
                final String val = attrs.get("visibility").getValue();
                final String visExpr;
                if ("visible".equals(val)) {
                    visExpr = "View.VISIBLE";
                } else if ("invisible".equals(val)) {
                    visExpr = "View.INVISIBLE";
                } else if ("gone".equals(val)) {
                    visExpr = "View.GONE";
                } else {
                    throw invalidValue("android:visibility", val, line);
                }
                body.append("        ")
                        .append(varName)
                        .append(".setVisibility(")
                        .append(visExpr)
                        .append(");\n");
            }
            if (attrs.containsKey("contentDescription")) {
                final String expr =
                        parseCharSequenceExpr(
                                attrs.get("contentDescription").getValue(),
                                "contentDescription",
                                line);
                body.append("        ")
                        .append(varName)
                        .append(".setContentDescription(")
                        .append(expr)
                        .append(");\n");
            }
            if (attrs.containsKey("importantForAccessibility")) {
                final String val = attrs.get("importantForAccessibility").getValue();
                final String a11yExpr;
                if ("auto".equals(val)) {
                    a11yExpr = "View.IMPORTANT_FOR_ACCESSIBILITY_AUTO";
                } else if ("yes".equals(val)) {
                    a11yExpr = "View.IMPORTANT_FOR_ACCESSIBILITY_YES";
                } else if ("no".equals(val)) {
                    a11yExpr = "View.IMPORTANT_FOR_ACCESSIBILITY_NO";
                } else if ("noHideDescendants".equals(val)) {
                    a11yExpr = "View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS";
                } else {
                    throw invalidValue("android:importantForAccessibility", val, line);
                }
                body.append("        ")
                        .append(varName)
                        .append(".setImportantForAccessibility(")
                        .append(a11yExpr)
                        .append(");\n");
            }
            if (attrs.containsKey("alpha")) {
                final String alphaExpr =
                        parseFloatLiteral(attrs.get("alpha").getValue(), "alpha", line);
                body.append("        ")
                        .append(varName)
                        .append(".setAlpha(")
                        .append(alphaExpr)
                        .append(");\n");
            }
            if (attrs.containsKey("elevation")) {
                final String elevExpr =
                        parseDimensionFloat(
                                attrs.get("elevation").getValue(), "elevation", false, line);
                body.append("        ")
                        .append(varName)
                        .append(".setElevation(")
                        .append(elevExpr)
                        .append(");\n");
            }
            if (attrs.containsKey("minWidth")) {
                final String minW =
                        parseDimensionPx(attrs.get("minWidth").getValue(), "minWidth", false, line);
                body.append("        ")
                        .append(varName)
                        .append(".setMinimumWidth(")
                        .append(minW)
                        .append(");\n");
            }
            if (attrs.containsKey("minHeight")) {
                final String minH =
                        parseDimensionPx(
                                attrs.get("minHeight").getValue(), "minHeight", false, line);
                body.append("        ")
                        .append(varName)
                        .append(".setMinimumHeight(")
                        .append(minH)
                        .append(");\n");
            }
            if (attrs.containsKey("clickable")) {
                final boolean clickable =
                        parseBoolean(attrs.get("clickable").getValue(), "clickable", line);
                body.append("        ")
                        .append(varName)
                        .append(".setClickable(")
                        .append(clickable)
                        .append(");\n");
            }
            if (attrs.containsKey("enabled")) {
                final boolean enabled =
                        parseBoolean(attrs.get("enabled").getValue(), "enabled", line);
                body.append("        ")
                        .append(varName)
                        .append(".setEnabled(")
                        .append(enabled)
                        .append(");\n");
            }
            if (attrs.containsKey("focusable")) {
                final String val = attrs.get("focusable").getValue();
                if ("auto".equals(val)) {
                    throw LayoutCompilationException.unsupported(
                            sourceName,
                            line,
                            "Unsupported android:focusable value 'auto' (requires API 26+).");
                }
                final boolean focusable = parseBoolean(val, "focusable", line);
                body.append("        ")
                        .append(varName)
                        .append(".setFocusable(")
                        .append(focusable)
                        .append(");\n");
            }

            // 6. ImageView attributes
            if (kind == ViewKind.IMAGE_VIEW || kind == ViewKind.CUSTOM) {
                if (attrs.containsKey("scaleType")) {
                    final String val = attrs.get("scaleType").getValue();
                    final String enumName = SCALE_TYPES.get(val);
                    if (enumName == null) {
                        throw invalidValue("android:scaleType", val, line);
                    }
                    imports.add("android.widget.ImageView");
                    body.append("        ")
                            .append(varName)
                            .append(".setScaleType(ImageView.ScaleType.")
                            .append(enumName)
                            .append(");\n");
                }
                if (attrs.containsKey("src")) {
                    emitImageSrc(varName, attrs.get("src").getValue(), line);
                }
                if (attrs.containsKey("adjustViewBounds")) {
                    final boolean adjust =
                            parseBoolean(
                                    attrs.get("adjustViewBounds").getValue(),
                                    "adjustViewBounds",
                                    line);
                    body.append("        ")
                            .append(varName)
                            .append(".setAdjustViewBounds(")
                            .append(adjust)
                            .append(");\n");
                }
            }

            // 7. maxWidth / maxHeight (valid on ImageView, TextView, and custom views)
            if (kind == ViewKind.IMAGE_VIEW
                    || kind == ViewKind.TEXT_VIEW
                    || kind == ViewKind.CUSTOM) {
                if (attrs.containsKey("maxWidth")) {
                    final String maxW =
                            parseDimensionPx(
                                    attrs.get("maxWidth").getValue(), "maxWidth", false, line);
                    body.append("        ")
                            .append(varName)
                            .append(".setMaxWidth(")
                            .append(maxW)
                            .append(");\n");
                }
                if (attrs.containsKey("maxHeight")) {
                    final String maxH =
                            parseDimensionPx(
                                    attrs.get("maxHeight").getValue(), "maxHeight", false, line);
                    body.append("        ")
                            .append(varName)
                            .append(".setMaxHeight(")
                            .append(maxH)
                            .append(");\n");
                }
            }

            // 8. TextView attributes in exact AOSP TextView constructor order:
            // textAppearance -> textColor/textSize/typeface/metrics -> allCaps(false) ->
            // singleLine(false) -> maxLines/minLines/lines -> singleLine(true) -> ellipsize ->
            // allCaps(true) -> text/hint.
            if (kind == ViewKind.TEXT_VIEW || kind == ViewKind.CUSTOM) {
                if (attrs.containsKey("textAppearance")) {
                    final String styleExpr =
                            parseStyleRef(
                                    attrs.get("textAppearance").getValue(), "textAppearance", line);
                    needsApplyTextAppearance = true;
                    imports.add("android.content.res.ColorStateList");
                    imports.add("android.content.res.TypedArray");
                    imports.add("android.graphics.Typeface");
                    imports.add("android.os.Build");
                    imports.add("android.util.TypedValue");
                    imports.add("android.widget.TextView");
                    body.append("        applyTextAppearance(")
                            .append(varName)
                            .append(", context, ")
                            .append(styleExpr)
                            .append(");\n");
                }
                if (attrs.containsKey("textColor")) {
                    emitTextColor(varName, attrs.get("textColor").getValue(), line);
                }
                if (attrs.containsKey("textSize")) {
                    emitTextSize(varName, attrs.get("textSize").getValue(), line);
                }
                if (attrs.containsKey("fontFamily") || attrs.containsKey("textStyle")) {
                    emitTypeface(varName, attrs.get("fontFamily"), attrs.get("textStyle"), line);
                }
                if (attrs.containsKey("includeFontPadding")) {
                    final boolean include =
                            parseBoolean(
                                    attrs.get("includeFontPadding").getValue(),
                                    "includeFontPadding",
                                    line);
                    body.append("        ")
                            .append(varName)
                            .append(".setIncludeFontPadding(")
                            .append(include)
                            .append(");\n");
                }
                if (attrs.containsKey("lineSpacingExtra")
                        || attrs.containsKey("lineSpacingMultiplier")) {
                    final String extraExpr =
                            attrs.containsKey("lineSpacingExtra")
                                    ? parseDimensionFloat(
                                            attrs.get("lineSpacingExtra").getValue(),
                                            "lineSpacingExtra",
                                            true,
                                            line)
                                    : varName + ".getLineSpacingExtra()";
                    final String multExpr =
                            attrs.containsKey("lineSpacingMultiplier")
                                    ? parseFloatLiteral(
                                            attrs.get("lineSpacingMultiplier").getValue(),
                                            "lineSpacingMultiplier",
                                            line)
                                    : varName + ".getLineSpacingMultiplier()";
                    body.append("        ")
                            .append(varName)
                            .append(".setLineSpacing(")
                            .append(extraExpr)
                            .append(", ")
                            .append(multExpr)
                            .append(");\n");
                }

                final Boolean allCaps =
                        attrs.containsKey("textAllCaps")
                                ? parseBoolean(
                                        attrs.get("textAllCaps").getValue(), "textAllCaps", line)
                                : null;
                if (Boolean.FALSE.equals(allCaps)) {
                    body.append("        ").append(varName).append(".setAllCaps(false);\n");
                }

                final Boolean singleLine =
                        attrs.containsKey("singleLine")
                                ? parseBoolean(
                                        attrs.get("singleLine").getValue(), "singleLine", line)
                                : null;
                if (Boolean.FALSE.equals(singleLine)) {
                    body.append("        ").append(varName).append(".setSingleLine(false);\n");
                }

                if (attrs.containsKey("maxLines")) {
                    final String intExpr =
                            parseNonNegativeIntExpr(
                                    attrs.get("maxLines").getValue(), "maxLines", line);
                    body.append("        ")
                            .append(varName)
                            .append(".setMaxLines(")
                            .append(intExpr)
                            .append(");\n");
                }
                if (attrs.containsKey("minLines")) {
                    final String intExpr =
                            parseNonNegativeIntExpr(
                                    attrs.get("minLines").getValue(), "minLines", line);
                    body.append("        ")
                            .append(varName)
                            .append(".setMinLines(")
                            .append(intExpr)
                            .append(");\n");
                }
                if (attrs.containsKey("lines")) {
                    final String intExpr =
                            parseNonNegativeIntExpr(attrs.get("lines").getValue(), "lines", line);
                    body.append("        ")
                            .append(varName)
                            .append(".setLines(")
                            .append(intExpr)
                            .append(");\n");
                }

                if (Boolean.TRUE.equals(singleLine)) {
                    body.append("        ").append(varName).append(".setSingleLine(true);\n");
                }

                if (attrs.containsKey("ellipsize")) {
                    final String val = attrs.get("ellipsize").getValue();
                    if ("none".equals(val)) {
                        body.append("        ").append(varName).append(".setEllipsize(null);\n");
                    } else {
                        final String mode = ELLIPSIZE_MODES.get(val);
                        if (mode == null) {
                            throw invalidValue("android:ellipsize", val, line);
                        }
                        imports.add("android.text.TextUtils");
                        body.append("        ")
                                .append(varName)
                                .append(".setEllipsize(TextUtils.TruncateAt.")
                                .append(mode)
                                .append(");\n");
                    }
                } else if (Boolean.TRUE.equals(singleLine)) {
                    imports.add("android.text.TextUtils");
                    body.append("        ")
                            .append(varName)
                            .append(".setEllipsize(TextUtils.TruncateAt.END);\n");
                }

                if (Boolean.TRUE.equals(allCaps)) {
                    body.append("        ").append(varName).append(".setAllCaps(true);\n");
                }

                if (attrs.containsKey("text")) {
                    emitTextOrHint(varName, "setText", attrs.get("text").getValue(), "text", line);
                }
                if (attrs.containsKey("hint")) {
                    emitTextOrHint(varName, "setHint", attrs.get("hint").getValue(), "hint", line);
                }
            }
        }

        private void emitBackground(final String varName, final String value, final int line) {
            if ("@null".equals(value)) {
                body.append("        ").append(varName).append(".setBackground(null);\n");
                return;
            }
            if (value.startsWith("#")) {
                final String hex = parseHexColor(value, "android:background", line);
                body.append("        ")
                        .append(varName)
                        .append(".setBackgroundColor(")
                        .append(hex)
                        .append(");\n");
                return;
            }
            final String drawableRef = parseResourceRef(value, "drawable", "color", null);
            if (drawableRef != null) {
                body.append("        ")
                        .append(varName)
                        .append(".setBackgroundResource(")
                        .append(drawableRef)
                        .append(");\n");
                return;
            }
            throw invalidValue("android:background", value, line);
        }

        private void emitImageSrc(final String varName, final String value, final int line) {
            if ("@null".equals(value)) {
                body.append("        ").append(varName).append(".setImageDrawable(null);\n");
                return;
            }
            if (value.startsWith("#")) {
                final String hex = parseHexColor(value, "android:src", line);
                imports.add("android.graphics.drawable.ColorDrawable");
                body.append("        ")
                        .append(varName)
                        .append(".setImageDrawable(new ColorDrawable(")
                        .append(hex)
                        .append("));\n");
                return;
            }
            final String resRef = parseResourceRef(value, "drawable", "color", "mipmap");
            if (resRef != null) {
                body.append("        ")
                        .append(varName)
                        .append(".setImageResource(")
                        .append(resRef)
                        .append(");\n");
                return;
            }
            throw invalidValue("android:src", value, line);
        }

        /**
         * Emits padding matching exact AOSP {@code View(Context, AttributeSet)} + {@code
         * View.resolvePadding()} semantics: {@code padding} beats {@code paddingHorizontal}, {@code
         * paddingVertical}, and {@code Left/Top/Right/Bottom}; {@code paddingHorizontal} beats
         * {@code Left/Right}; {@code paddingVertical} beats {@code Top/Bottom}; {@code
         * paddingStart}/{@code paddingEnd} override the respective relative edge and ignore {@code
         * Left/Right}; vertical-only padding on styled/custom views preserves RTL relative padding
         * via {@code isPaddingRelative()}.
         */
        private void emitPadding(
                final String varName,
                final ViewKind kind,
                final boolean hasStyle,
                final Map<String, XmlAttribute> attrs,
                final int line) {
            // Validate every specified padding attribute up front even when overridden.
            final Map<String, DimExpr> dims = new LinkedHashMap<>();
            for (final String key : PADDING_ATTRS) {
                final XmlAttribute attr = attrs.get(key);
                if (attr != null) {
                    dims.put(key, parseDimPx(attr.getValue(), key, false, line));
                }
            }

            final DimExpr all = dims.get("padding");
            final DimExpr horiz = dims.get("paddingHorizontal");
            final DimExpr vert = dims.get("paddingVertical");
            final DimExpr left = dims.get("paddingLeft");
            final DimExpr top = dims.get("paddingTop");
            final DimExpr right = dims.get("paddingRight");
            final DimExpr bottom = dims.get("paddingBottom");
            final DimExpr start = dims.get("paddingStart");
            final DimExpr end = dims.get("paddingEnd");

            final boolean relative = start != null || end != null;
            final boolean verticalOnly =
                    !relative && all == null && horiz == null && left == null && right == null;

            if (relative) {
                final int allUses =
                        (all != null ? 1 : 0)
                                * ((start == null ? 1 : 0) + (end == null ? 1 : 0) + 2);
                final int horizUses =
                        (all == null && horiz != null)
                                ? (start == null ? 1 : 0) + (end == null ? 1 : 0)
                                : 0;
                final int vertUses = (all == null && vert != null) ? 2 : 0;

                final String baseAll = emitSharedLocal(all, allUses, varName + "Padding");
                final String baseHoriz =
                        emitSharedLocal(horiz, horizUses, varName + "PaddingHorizontal");
                final String baseVert =
                        emitSharedLocal(vert, vertUses, varName + "PaddingVertical");

                final String startExpr =
                        start != null
                                ? emitDim(start)
                                : (baseAll != null
                                        ? baseAll
                                        : (baseHoriz != null
                                                ? baseHoriz
                                                : varName + ".getPaddingStart()"));
                final String endExpr =
                        end != null
                                ? emitDim(end)
                                : (baseAll != null
                                        ? baseAll
                                        : (baseHoriz != null
                                                ? baseHoriz
                                                : varName + ".getPaddingEnd()"));
                final String topExpr =
                        baseAll != null
                                ? baseAll
                                : (baseVert != null
                                        ? baseVert
                                        : (top != null
                                                ? emitDim(top)
                                                : varName + ".getPaddingTop()"));
                final String bottomExpr =
                        baseAll != null
                                ? baseAll
                                : (baseVert != null
                                        ? baseVert
                                        : (bottom != null
                                                ? emitDim(bottom)
                                                : varName + ".getPaddingBottom()"));

                body.append("        ")
                        .append(varName)
                        .append(".setPaddingRelative(")
                        .append(startExpr)
                        .append(", ")
                        .append(topExpr)
                        .append(", ")
                        .append(endExpr)
                        .append(", ")
                        .append(bottomExpr)
                        .append(");\n");
                return;
            }

            if (verticalOnly) {
                final boolean preserveRelative = hasStyle || kind == ViewKind.CUSTOM;
                final String baseVert =
                        emitSharedLocal(vert, vert != null ? 2 : 0, varName + "PaddingVertical");
                String topExpr =
                        baseVert != null
                                ? baseVert
                                : (top != null ? emitDim(top) : varName + ".getPaddingTop()");
                String bottomExpr =
                        baseVert != null
                                ? baseVert
                                : (bottom != null
                                        ? emitDim(bottom)
                                        : varName + ".getPaddingBottom()");
                if (preserveRelative) {
                    if (baseVert == null && top != null && isNonTrivialExpr(topExpr)) {
                        topExpr = emitLocalIntIndented("        ", varName + "PaddingTop", topExpr);
                    }
                    if (baseVert == null && bottom != null && isNonTrivialExpr(bottomExpr)) {
                        bottomExpr =
                                emitLocalIntIndented(
                                        "        ", varName + "PaddingBottom", bottomExpr);
                    }
                    body.append("        if (").append(varName).append(".isPaddingRelative()) {\n");
                    body.append("            ")
                            .append(varName)
                            .append(".setPaddingRelative(")
                            .append(varName)
                            .append(".getPaddingStart(), ")
                            .append(topExpr)
                            .append(", ")
                            .append(varName)
                            .append(".getPaddingEnd(), ")
                            .append(bottomExpr)
                            .append(");\n");
                    body.append("        } else {\n");
                    body.append("            ")
                            .append(varName)
                            .append(".setPadding(")
                            .append(varName)
                            .append(".getPaddingLeft(), ")
                            .append(topExpr)
                            .append(", ")
                            .append(varName)
                            .append(".getPaddingRight(), ")
                            .append(bottomExpr)
                            .append(");\n");
                    body.append("        }\n");
                } else {
                    body.append("        ")
                            .append(varName)
                            .append(".setPadding(")
                            .append(varName)
                            .append(".getPaddingLeft(), ")
                            .append(topExpr)
                            .append(", ")
                            .append(varName)
                            .append(".getPaddingRight(), ")
                            .append(bottomExpr)
                            .append(");\n");
                }
                return;
            }

            // Physical horizontal padding (padding > paddingHorizontal > paddingLeft/Right)
            if (all != null) {
                final String p = emitSharedLocal(all, 4, varName + "Padding");
                body.append("        ")
                        .append(varName)
                        .append(".setPadding(")
                        .append(p)
                        .append(", ")
                        .append(p)
                        .append(", ")
                        .append(p)
                        .append(", ")
                        .append(p)
                        .append(");\n");
                return;
            }

            final String baseHoriz =
                    emitSharedLocal(horiz, horiz != null ? 2 : 0, varName + "PaddingHorizontal");
            final String baseVert =
                    emitSharedLocal(vert, vert != null ? 2 : 0, varName + "PaddingVertical");

            final String leftExpr =
                    baseHoriz != null
                            ? baseHoriz
                            : (left != null ? emitDim(left) : varName + ".getPaddingLeft()");
            final String rightExpr =
                    baseHoriz != null
                            ? baseHoriz
                            : (right != null ? emitDim(right) : varName + ".getPaddingRight()");
            final String topExpr =
                    baseVert != null
                            ? baseVert
                            : (top != null ? emitDim(top) : varName + ".getPaddingTop()");
            final String bottomExpr =
                    baseVert != null
                            ? baseVert
                            : (bottom != null ? emitDim(bottom) : varName + ".getPaddingBottom()");

            body.append("        ")
                    .append(varName)
                    .append(".setPadding(")
                    .append(leftExpr)
                    .append(", ")
                    .append(topExpr)
                    .append(", ")
                    .append(rightExpr)
                    .append(", ")
                    .append(bottomExpr)
                    .append(");\n");
        }

        private String emitSharedLocal(final DimExpr dim, final int uses, final String localName) {
            if (dim == null || uses <= 0) {
                return null;
            }
            final String expr = emitDim(dim);
            if (uses > 1 && isNonTrivialExpr(expr)) {
                return emitLocalIntIndented("        ", localName, expr);
            }
            return expr;
        }

        private void emitTextOrHint(
                final String varName,
                final String setter,
                final String value,
                final String attrName,
                final int line) {
            if ("@null".equals(value)) {
                body.append("        ")
                        .append(varName)
                        .append('.')
                        .append(setter)
                        .append("(null);\n");
                return;
            }
            if (value.startsWith("?")) {
                throw invalidValue("android:" + attrName, value, line);
            }
            if (value.startsWith("@")) {
                final String strRef = parseResourceRef(value, "string", null, null);
                if (strRef == null) {
                    throw invalidValue("android:" + attrName, value, line);
                }
                body.append("        ")
                        .append(varName)
                        .append('.')
                        .append(setter)
                        .append('(')
                        .append(strRef)
                        .append(");\n");
                return;
            }
            body.append("        ")
                    .append(varName)
                    .append('.')
                    .append(setter)
                    .append('(')
                    .append(toJavaStringLiteral(unescapeAndroidString(value)))
                    .append(");\n");
        }

        private void emitTextColor(final String varName, final String value, final int line) {
            if (value.startsWith("#")) {
                final String hex = parseHexColor(value, "android:textColor", line);
                body.append("        ")
                        .append(varName)
                        .append(".setTextColor(")
                        .append(hex)
                        .append(");\n");
                return;
            }
            final String colorRef = parseResourceRef(value, "color", null, null);
            if (colorRef != null) {
                needsApplyTextColor = true;
                imports.add("android.content.res.ColorStateList");
                imports.add("android.content.res.TypedArray");
                imports.add("android.content.res.XmlResourceParser");
                imports.add("android.graphics.Color");
                imports.add("android.os.Build");
                imports.add("android.util.AttributeSet");
                imports.add("android.util.StateSet");
                imports.add("android.util.TypedValue");
                imports.add("android.util.Xml");
                imports.add("android.widget.TextView");
                imports.add("java.io.IOException");
                imports.add("java.util.ArrayList");
                imports.add("java.util.List");
                imports.add("org.xmlpull.v1.XmlPullParser");
                imports.add("org.xmlpull.v1.XmlPullParserException");
                body.append("        applyTextColor(")
                        .append(varName)
                        .append(", context, ")
                        .append(colorRef)
                        .append(");\n");
                return;
            }
            throw invalidValue("android:textColor", value, line);
        }

        private void emitTextSize(final String varName, final String rawValue, final int line) {
            final String value = rawValue.trim();
            final String dimenRef = parseResourceRef(value, "dimen", null, null);
            if (dimenRef != null) {
                imports.add("android.util.TypedValue");
                body.append("        ")
                        .append(varName)
                        .append(
                                ".setTextSize(TypedValue.COMPLEX_UNIT_PX, context.getResources()"
                                        + ".getDimension(")
                        .append(dimenRef)
                        .append("));\n");
                return;
            }
            final Matcher matcher = DIMENSION_PATTERN.matcher(value);
            if (!matcher.matches()) {
                throw invalidValue("android:textSize", rawValue, line);
            }
            final float amount =
                    parseDimensionAmount(matcher.group(1), "android:textSize", false, line);
            final String unit = matcher.group(2);
            final String unitConst;
            if ("sp".equals(unit)) {
                unitConst = "TypedValue.COMPLEX_UNIT_SP";
            } else if ("dp".equals(unit) || "dip".equals(unit)) {
                unitConst = "TypedValue.COMPLEX_UNIT_DIP";
            } else {
                unitConst = "TypedValue.COMPLEX_UNIT_PX";
            }
            imports.add("android.util.TypedValue");
            body.append("        ")
                    .append(varName)
                    .append(".setTextSize(")
                    .append(unitConst)
                    .append(", ")
                    .append(formatFloat(amount))
                    .append(");\n");
        }

        private void emitTypeface(
                final String varName,
                final XmlAttribute fontFamilyAttr,
                final XmlAttribute textStyleAttr,
                final int line) {
            imports.add("android.graphics.Typeface");
            final String styleConst =
                    textStyleAttr != null ? parseTextStyle(textStyleAttr.getValue(), line) : null;

            if (fontFamilyAttr != null) {
                final String familyVal = fontFamilyAttr.getValue().trim();
                if (familyVal.startsWith("@font/") || familyVal.startsWith("@android:font/")) {
                    throw LayoutCompilationException.unsupported(
                            sourceName,
                            line,
                            "Unsupported android:fontFamily '"
                                    + familyVal
                                    + "' (font resources require API 26+).");
                }
                if (familyVal.isEmpty() || familyVal.startsWith("?")) {
                    throw invalidValue("android:fontFamily", fontFamilyAttr.getValue(), line);
                }
                final String familyExpr;
                if (familyVal.startsWith("@")) {
                    final String strRef = parseResourceRef(familyVal, "string", null, null);
                    if (strRef == null) {
                        throw invalidValue("android:fontFamily", fontFamilyAttr.getValue(), line);
                    }
                    familyExpr = "context.getString(" + strRef + ")";
                } else {
                    familyExpr = toJavaStringLiteral(unescapeAndroidString(familyVal));
                }

                if (styleConst == null) {
                    body.append("        ")
                            .append(varName)
                            .append(".setTypeface(Typeface.create(")
                            .append(familyExpr)
                            .append(", Typeface.NORMAL));\n");
                } else {
                    body.append("        ")
                            .append(varName)
                            .append(".setTypeface(Typeface.create(")
                            .append(familyExpr)
                            .append(", Typeface.NORMAL), ")
                            .append(styleConst)
                            .append(");\n");
                }
            } else if ("Typeface.NORMAL".equals(styleConst)) {
                body.append("        ")
                        .append(varName)
                        .append(".setTypeface(Typeface.create(")
                        .append(varName)
                        .append(".getTypeface(), Typeface.NORMAL), Typeface.NORMAL);\n");
            } else {
                body.append("        ")
                        .append(varName)
                        .append(".setTypeface(")
                        .append(varName)
                        .append(".getTypeface(), ")
                        .append(styleConst)
                        .append(");\n");
            }
        }

        private String emitLocalIntIndented(
                final String indent, final String localName, final String expr) {
            body.append(indent)
                    .append("final int ")
                    .append(localName)
                    .append(" = ")
                    .append(expr)
                    .append(";\n");
            return localName;
        }

        private String parseLayoutSize(
                final String rawValue, final String attrName, final int line) {
            final String value = rawValue.trim();
            if ("match_parent".equals(value) || "fill_parent".equals(value)) {
                return "ViewGroup.LayoutParams.MATCH_PARENT";
            }
            if ("wrap_content".equals(value)) {
                return "ViewGroup.LayoutParams.WRAP_CONTENT";
            }
            return parseDimensionPx(value, attrName, false, line);
        }

        private String parseDimensionPx(
                final String rawValue,
                final String attrName,
                final boolean allowNegative,
                final int line) {
            return emitDim(parseDimPx(rawValue, attrName, allowNegative, line));
        }

        private DimExpr parseDimPx(
                final String rawValue,
                final String attrName,
                final boolean allowNegative,
                final int line) {
            final String value = rawValue.trim();
            final ResourceRef dimenRef = parseResourceRefPure(value, "dimen", null, null);
            if (dimenRef != null) {
                return new DimExpr(
                        "context.getResources().getDimensionPixelSize(" + dimenRef.code + ")",
                        HelperKind.NONE,
                        dimenRef.usesAppR,
                        SignKind.RUNTIME_DIMEN);
            }
            final Matcher matcher = DIMENSION_PATTERN.matcher(value);
            if (!matcher.matches()) {
                throw invalidValue("android:" + attrName, rawValue, line);
            }
            final float amount =
                    parseDimensionAmount(
                            matcher.group(1), "android:" + attrName, allowNegative, line);
            final String unit = matcher.group(2);
            final SignKind sign =
                    amount < 0f ? SignKind.NEGATIVE_LITERAL : SignKind.NON_NEGATIVE_LITERAL;
            if (amount == 0f) {
                return new DimExpr("0", HelperKind.NONE, false, SignKind.NON_NEGATIVE_LITERAL);
            }
            if ("px".equals(unit)) {
                int rounded = (int) (amount >= 0f ? amount + 0.5f : amount - 0.5f);
                if (rounded == 0) {
                    rounded = amount > 0f ? 1 : -1;
                }
                return new DimExpr(Integer.toString(rounded), HelperKind.NONE, false, sign);
            }
            if ("dp".equals(unit) || "dip".equals(unit)) {
                return new DimExpr(
                        "dpToPx(context, " + formatFloat(amount) + ")",
                        HelperKind.DP_TO_PX,
                        false,
                        sign);
            }
            return new DimExpr(
                    "spToPx(context, " + formatFloat(amount) + ")",
                    HelperKind.SP_TO_PX,
                    false,
                    sign);
        }

        private String parseDimensionFloat(
                final String rawValue,
                final String attrName,
                final boolean allowNegative,
                final int line) {
            final String value = rawValue.trim();
            final String dimenRef = parseResourceRef(value, "dimen", null, null);
            if (dimenRef != null) {
                return "context.getResources().getDimension(" + dimenRef + ")";
            }
            final Matcher matcher = DIMENSION_PATTERN.matcher(value);
            if (!matcher.matches()) {
                throw invalidValue("android:" + attrName, rawValue, line);
            }
            final float amount =
                    parseDimensionAmount(
                            matcher.group(1), "android:" + attrName, allowNegative, line);
            final String unit = matcher.group(2);
            final SignKind sign =
                    amount < 0f ? SignKind.NEGATIVE_LITERAL : SignKind.NON_NEGATIVE_LITERAL;
            if (amount == 0f) {
                return "0f";
            }
            if ("px".equals(unit)) {
                return formatFloat(amount);
            }
            if ("dp".equals(unit) || "dip".equals(unit)) {
                return emitDim(
                        new DimExpr(
                                "dpToPxFloat(context, " + formatFloat(amount) + ")",
                                HelperKind.DP_TO_PX_FLOAT,
                                false,
                                sign));
            }
            return emitDim(
                    new DimExpr(
                            "spToPxFloat(context, " + formatFloat(amount) + ")",
                            HelperKind.SP_TO_PX_FLOAT,
                            false,
                            sign));
        }

        private float parseDimensionAmount(
                final String numberStr,
                final String fullAttrName,
                final boolean allowNegative,
                final int line) {
            final float amount;
            try {
                amount = Float.parseFloat(numberStr);
            } catch (final NumberFormatException ex) {
                throw invalidValue(fullAttrName, numberStr, line);
            }
            if (!Float.isFinite(amount) || Math.abs(amount) > MAX_ABS_DIMENSION) {
                throw invalidValue(fullAttrName, numberStr, line);
            }
            if (!allowNegative && amount < 0f) {
                throw invalidValue(fullAttrName, numberStr, line);
            }
            return amount == 0f ? 0f : amount;
        }

        private String parseIdRef(final String rawValue, final String attrName, final int line) {
            final String value = rawValue.trim();
            if (value.startsWith("@+id/")) {
                final String name = value.substring(5);
                if (!Identifiers.isValidResourceName(name)) {
                    throw invalidValue("android:" + attrName, rawValue, line);
                }
                useAppR();
                return "R.id." + name;
            }
            if (value.startsWith("@id/")) {
                final String name = value.substring(4);
                if (!Identifiers.isValidResourceName(name)) {
                    throw invalidValue("android:" + attrName, rawValue, line);
                }
                useAppR();
                return "R.id." + name;
            }
            if (value.startsWith("@android:id/")) {
                final String name = value.substring(12);
                if (!Identifiers.isValidResourceName(name)) {
                    throw invalidValue("android:" + attrName, rawValue, line);
                }
                return "android.R.id." + name;
            }
            throw invalidValue("android:" + attrName, rawValue, line);
        }

        private String parseStyleRef(final String rawValue, final String attrName, final int line) {
            final String value = rawValue.trim();
            if (value.startsWith("@style/")) {
                final String normalized = Identifiers.normalizeStyleName(value.substring(7));
                if (normalized == null) {
                    throw invalidValue(attrName, rawValue, line);
                }
                useAppR();
                return "R.style." + normalized;
            }
            if (value.startsWith("@android:style/")) {
                final String normalized = Identifiers.normalizeStyleName(value.substring(15));
                if (normalized == null) {
                    throw invalidValue(attrName, rawValue, line);
                }
                return "android.R.style." + normalized;
            }
            throw invalidValue(attrName, rawValue, line);
        }

        private String parseResourceRef(
                final String value, final String type1, final String type2, final String type3) {
            final ResourceRef ref = parseResourceRefPure(value, type1, type2, type3);
            if (ref == null) {
                return null;
            }
            if (ref.usesAppR) {
                useAppR();
            }
            return ref.code;
        }

        private ResourceRef parseResourceRefPure(
                final String value, final String type1, final String type2, final String type3) {
            final String trimmed = value.trim();
            if (!trimmed.startsWith("@")) {
                return null;
            }
            final boolean isAndroid = trimmed.startsWith("@android:");
            final String rest = isAndroid ? trimmed.substring(9) : trimmed.substring(1);
            final int slash = rest.indexOf('/');
            if (slash <= 0 || slash == rest.length() - 1) {
                return null;
            }
            final String resType = rest.substring(0, slash);
            final String resName = rest.substring(slash + 1);
            if (!resType.equals(type1) && !resType.equals(type2) && !resType.equals(type3)) {
                return null;
            }
            if (!Identifiers.isValidResourceName(resName)) {
                return null;
            }
            if (isAndroid) {
                return new ResourceRef("android.R." + resType + "." + resName, false);
            }
            return new ResourceRef("R." + resType + "." + resName, true);
        }

        private String parseCharSequenceExpr(
                final String value, final String attrName, final int line) {
            if ("@null".equals(value)) {
                return "null";
            }
            if (value.startsWith("?")) {
                throw invalidValue("android:" + attrName, value, line);
            }
            if (value.startsWith("@")) {
                final String strRef = parseResourceRef(value, "string", null, null);
                if (strRef == null) {
                    throw invalidValue("android:" + attrName, value, line);
                }
                return "context.getText(" + strRef + ")";
            }
            return toJavaStringLiteral(unescapeAndroidString(value));
        }

        private String parseGravity(final String rawValue, final String attrName, final int line) {
            final String trimmed = rawValue.trim();
            if (trimmed.isEmpty()) {
                throw invalidValue("android:" + attrName, rawValue, line);
            }
            final String[] parts = trimmed.split("\\|", -1);
            final Set<String> flags = new LinkedHashSet<>();
            for (final String part : parts) {
                final String token = part.trim();
                final String constant = GRAVITY_FLAGS.get(token);
                if (constant == null) {
                    throw invalidValue("android:" + attrName, rawValue, line);
                }
                flags.add(constant);
            }
            imports.add("android.view.Gravity");
            return String.join(" | ", flags);
        }

        private String parseTextStyle(final String rawValue, final int line) {
            final String trimmed = rawValue.trim();
            if (trimmed.isEmpty()) {
                throw invalidValue("android:textStyle", rawValue, line);
            }
            boolean bold = false;
            boolean italic = false;
            boolean normal = false;
            for (final String part : trimmed.split("\\|", -1)) {
                final String token = part.trim();
                if ("normal".equals(token)) {
                    normal = true;
                } else if ("bold".equals(token)) {
                    bold = true;
                } else if ("italic".equals(token)) {
                    italic = true;
                } else {
                    throw invalidValue("android:textStyle", rawValue, line);
                }
            }
            if (bold && italic) {
                return "Typeface.BOLD_ITALIC";
            }
            if (bold) {
                return "Typeface.BOLD";
            }
            if (italic) {
                return "Typeface.ITALIC";
            }
            if (normal) {
                return "Typeface.NORMAL";
            }
            throw invalidValue("android:textStyle", rawValue, line);
        }

        private boolean parseBoolean(final String rawValue, final String attrName, final int line) {
            if ("true".equals(rawValue)) {
                return true;
            }
            if ("false".equals(rawValue)) {
                return false;
            }
            throw invalidValue("android:" + attrName, rawValue, line);
        }

        private String parseFloatLiteral(
                final String rawValue, final String attrName, final int line) {
            final String trimmed = rawValue.trim();
            if (trimmed.isEmpty()
                    || trimmed.endsWith("f")
                    || trimmed.endsWith("F")
                    || trimmed.endsWith("d")
                    || trimmed.endsWith("D")) {
                throw invalidValue("android:" + attrName, rawValue, line);
            }
            final float parsed;
            try {
                parsed = Float.parseFloat(trimmed);
            } catch (final NumberFormatException ex) {
                throw invalidValue("android:" + attrName, rawValue, line);
            }
            if (!Float.isFinite(parsed)) {
                throw invalidValue("android:" + attrName, rawValue, line);
            }
            return formatFloat(parsed == 0f ? 0f : parsed);
        }

        private String parseNonNegativeIntExpr(
                final String rawValue, final String attrName, final int line) {
            final String trimmed = rawValue.trim();
            final String intRef = parseResourceRef(trimmed, "integer", null, null);
            if (intRef != null) {
                return "context.getResources().getInteger(" + intRef + ")";
            }
            if (!INTEGER_PATTERN.matcher(trimmed).matches()) {
                throw invalidValue("android:" + attrName, rawValue, line);
            }
            final int parsed;
            try {
                parsed = Integer.parseInt(trimmed);
            } catch (final NumberFormatException ex) {
                throw invalidValue("android:" + attrName, rawValue, line);
            }
            if (parsed < 0) {
                throw invalidValue("android:" + attrName, rawValue, line);
            }
            return Integer.toString(parsed);
        }

        private String parseHexColor(
                final String rawValue, final String fullAttrName, final int line) {
            final String trimmed = rawValue.trim();
            if (!trimmed.startsWith("#")) {
                throw invalidValue(fullAttrName, rawValue, line);
            }
            final String hex = trimmed.substring(1);
            final int len = hex.length();
            if (len != 3 && len != 4 && len != 6 && len != 8) {
                throw invalidValue(fullAttrName, rawValue, line);
            }
            int value = 0;
            for (int i = 0; i < len; i++) {
                final int digit = hexDigit(hex.charAt(i));
                if (digit < 0) {
                    throw invalidValue(fullAttrName, rawValue, line);
                }
                value = (value << 4) | digit;
            }
            final int argb;
            if (len == 3) {
                final int r = ((value >> 8) & 0xF) * 17;
                final int g = ((value >> 4) & 0xF) * 17;
                final int b = (value & 0xF) * 17;
                argb = 0xFF000000 | (r << 16) | (g << 8) | b;
            } else if (len == 4) {
                final int a = ((value >> 12) & 0xF) * 17;
                final int r = ((value >> 8) & 0xF) * 17;
                final int g = ((value >> 4) & 0xF) * 17;
                final int b = (value & 0xF) * 17;
                argb = (a << 24) | (r << 16) | (g << 8) | b;
            } else if (len == 6) {
                argb = 0xFF000000 | value;
            } else {
                argb = value;
            }
            return String.format(Locale.ROOT, "0x%08X", argb);
        }

        private static int hexDigit(final char ch) {
            if (ch >= '0' && ch <= '9') {
                return ch - '0';
            }
            if (ch >= 'a' && ch <= 'f') {
                return 10 + (ch - 'a');
            }
            if (ch >= 'A' && ch <= 'F') {
                return 10 + (ch - 'A');
            }
            return -1;
        }

        private LayoutCompilationException invalidValue(
                final String fullAttrName, final String value, final int line) {
            return LayoutCompilationException.unsupported(
                    sourceName,
                    line,
                    "Unsupported value '" + value + "' for " + fullAttrName + ".");
        }

        private boolean validateAndHasEffectiveRelativeRules(
                final Map<String, XmlAttribute> attrs, final int line) {
            boolean effective = false;
            for (final String key : RELATIVE_ANCHOR_RULES.keySet()) {
                if (attrs.containsKey(key)) {
                    effective = true;
                }
            }
            for (final String key : RELATIVE_BOOLEAN_RULES.keySet()) {
                final XmlAttribute attr = attrs.get(key);
                if (attr != null && parseBoolean(attr.getValue(), key, line)) {
                    effective = true;
                }
            }
            if (attrs.containsKey("layout_alignWithParentIfMissing")) {
                parseBoolean(
                        attrs.get("layout_alignWithParentIfMissing").getValue(),
                        "layout_alignWithParentIfMissing",
                        line);
                effective = true;
            }
            return effective;
        }

        private String renderSource() {
            final StringBuilder out = new StringBuilder(body.length() + 2048);
            appendHeader(out, outputPackage, imports);
            out.append("/** Generated {@link TypedViewFactory} for {@code ")
                    .append(layoutName)
                    .append(".xml}. */\n");
            out.append("public final class ")
                    .append(className)
                    .append(" implements TypedViewFactory {\n");
            out.append("    public static final ")
                    .append(className)
                    .append(" INSTANCE = new ")
                    .append(className)
                    .append("();\n\n");
            out.append("    public ").append(className).append("() {}\n\n");
            out.append("    @Override\n");
            out.append("    public View createView(\n");
            out.append(
                    "            final Context context, final ViewGroup parent, final int"
                            + " viewType) {\n");
            out.append("        Objects.requireNonNull(context, \"context\");\n");
            out.append(body);
            out.append("\n        return root;\n");
            out.append("    }\n");

            appendRootLayoutParamsHelper(out);
            if (needsChildLayoutParams) {
                appendChildLayoutParamsHelper(out);
            }
            if (needsCreateStyledTextView) {
                appendCreateStyledTextViewHelper(out);
            }
            if (needsApplyStyleGravityAndWeight) {
                appendApplyStyleGravityAndWeightHelper(out);
            }
            if (needsApplyStyleLayoutParams) {
                appendApplyStyleLayoutParamsHelper(out);
            }
            if (needsDpToPx) {
                appendDimensionPxHelper(out, "dpToPx", "dp", "TypedValue.COMPLEX_UNIT_DIP");
            }
            if (needsSpToPx) {
                appendDimensionPxHelper(out, "spToPx", "sp", "TypedValue.COMPLEX_UNIT_SP");
            }
            if (needsDpToPxFloat) {
                appendDimensionFloatHelper(out, "dpToPxFloat", "dp", "TypedValue.COMPLEX_UNIT_DIP");
            }
            if (needsSpToPxFloat) {
                appendDimensionFloatHelper(out, "spToPxFloat", "sp", "TypedValue.COMPLEX_UNIT_SP");
            }
            if (needsApplyTextColor) {
                appendApplyTextColorHelper(out);
            }
            if (needsApplyTextAppearance) {
                appendApplyTextAppearanceHelper(out);
            }
            out.append("}\n");
            return out.toString();
        }

        private void appendRootLayoutParamsHelper(final StringBuilder out) {
            final String returnType =
                    rootNeedsMargins ? "ViewGroup.MarginLayoutParams" : "ViewGroup.LayoutParams";
            out.append("\n    private static ")
                    .append(returnType)
                    .append(" createRootLayoutParams(\n");
            out.append(
                    "            final ViewGroup parent, final int width, final int height) {\n");
            out.append("        if (parent instanceof LinearLayout) {\n");
            out.append("            return new LinearLayout.LayoutParams(width, height);\n");
            out.append("        }\n");
            out.append("        if (parent instanceof FrameLayout) {\n");
            out.append("            return new FrameLayout.LayoutParams(width, height);\n");
            out.append("        }\n");
            out.append("        if (parent instanceof RelativeLayout) {\n");
            out.append("            return new RelativeLayout.LayoutParams(width, height);\n");
            out.append("        }\n");
            out.append("        return new ").append(returnType).append("(width, height);\n");
            out.append("    }\n");
        }

        private void appendChildLayoutParamsHelper(final StringBuilder out) {
            out.append(
                    "\n    private static ViewGroup.MarginLayoutParams createChildLayoutParams(\n");
            out.append(
                    "            final ViewGroup parent, final int width, final int height) {\n");
            out.append("        if (parent instanceof LinearLayout) {\n");
            out.append("            return new LinearLayout.LayoutParams(width, height);\n");
            out.append("        }\n");
            out.append("        if (parent instanceof FrameLayout) {\n");
            out.append("            return new FrameLayout.LayoutParams(width, height);\n");
            out.append("        }\n");
            out.append("        if (parent instanceof RelativeLayout) {\n");
            out.append("            return new RelativeLayout.LayoutParams(width, height);\n");
            out.append("        }\n");
            out.append("        return new ViewGroup.MarginLayoutParams(width, height);\n");
            out.append("    }\n");
        }

        private void appendCreateStyledTextViewHelper(final StringBuilder out) {
            out.append("\n    private static TextView createStyledTextView(\n");
            out.append("            final Context context, final int styleResId) {\n");
            out.append("        final TypedValue tv = new TypedValue();\n");
            out.append("        if (context.getTheme() != null\n");
            out.append(
                    "                &&"
                            + " context.getTheme().resolveAttribute(android.R.attr.textViewStyle,"
                            + " tv, true)\n");
            out.append("                && tv.resourceId != 0) {\n");
            out.append(
                    "            final ContextThemeWrapper themed = new"
                            + " ContextThemeWrapper(context, tv.resourceId);\n");
            out.append("            return new TextView(themed, null, 0, styleResId);\n");
            out.append("        }\n");
            out.append("        return new TextView(context, null, 0, styleResId);\n");
            out.append("    }\n");
        }

        private void appendApplyStyleGravityAndWeightHelper(final StringBuilder out) {
            out.append("\n    private static void applyStyleGravityAndWeight(\n");
            out.append(
                    "            final Context context, final int styleResId, final"
                            + " ViewGroup.LayoutParams lp) {\n");
            out.append("        final int[] attrs = {\n");
            out.append("            android.R.attr.layout_gravity,\n");
            out.append("            android.R.attr.layout_weight,\n");
            out.append("        };\n");
            out.append(
                    "        final TypedArray ta = context.obtainStyledAttributes(styleResId,"
                            + " attrs);\n");
            out.append("        try {\n");
            out.append("            if (ta.hasValue(0)) {\n");
            out.append("                final int gravity = ta.getInt(0, -1);\n");
            out.append("                if (lp instanceof LinearLayout.LayoutParams) {\n");
            out.append("                    ((LinearLayout.LayoutParams) lp).gravity = gravity;\n");
            out.append("                } else if (lp instanceof FrameLayout.LayoutParams) {\n");
            out.append("                    ((FrameLayout.LayoutParams) lp).gravity = gravity;\n");
            out.append("                }\n");
            out.append("            }\n");
            out.append(
                    "            if (ta.hasValue(1) && lp instanceof LinearLayout.LayoutParams)"
                            + " {\n");
            out.append(
                    "                ((LinearLayout.LayoutParams) lp).weight = ta.getFloat(1,"
                            + " 0f);\n");
            out.append("            }\n");
            out.append("        } finally {\n");
            out.append("            ta.recycle();\n");
            out.append("        }\n");
            out.append("    }\n");
        }

        private void appendApplyStyleLayoutParamsHelper(final StringBuilder out) {
            out.append("\n    private static void applyStyleLayoutParams(\n");
            out.append(
                    "            final Context context, final int styleResId, final"
                            + " ViewGroup.LayoutParams lp) {\n");
            out.append("        final int[] attrs;\n");
            out.append("        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {\n");
            out.append("            attrs =\n");
            out.append("                    new int[] {\n");
            out.append("                        android.R.attr.layout_gravity,\n");
            out.append("                        android.R.attr.layout_margin,\n");
            out.append("                        android.R.attr.layout_marginLeft,\n");
            out.append("                        android.R.attr.layout_marginTop,\n");
            out.append("                        android.R.attr.layout_marginRight,\n");
            out.append("                        android.R.attr.layout_marginBottom,\n");
            out.append("                        android.R.attr.layout_weight,\n");
            out.append("                        android.R.attr.layout_marginStart,\n");
            out.append("                        android.R.attr.layout_marginEnd,\n");
            out.append("                        android.R.attr.layout_marginHorizontal,\n");
            out.append("                        android.R.attr.layout_marginVertical,\n");
            out.append("                    };\n");
            out.append("        } else {\n");
            out.append("            attrs =\n");
            out.append("                    new int[] {\n");
            out.append("                        android.R.attr.layout_gravity,\n");
            out.append("                        android.R.attr.layout_margin,\n");
            out.append("                        android.R.attr.layout_marginLeft,\n");
            out.append("                        android.R.attr.layout_marginTop,\n");
            out.append("                        android.R.attr.layout_marginRight,\n");
            out.append("                        android.R.attr.layout_marginBottom,\n");
            out.append("                        android.R.attr.layout_weight,\n");
            out.append("                        android.R.attr.layout_marginStart,\n");
            out.append("                        android.R.attr.layout_marginEnd,\n");
            out.append("                    };\n");
            out.append("        }\n");
            out.append(
                    "        final TypedArray ta = context.obtainStyledAttributes(styleResId,"
                            + " attrs);\n");
            out.append("        try {\n");
            out.append("            if (ta.hasValue(0)) {\n");
            out.append("                final int gravity = ta.getInt(0, -1);\n");
            out.append("                if (lp instanceof LinearLayout.LayoutParams) {\n");
            out.append("                    ((LinearLayout.LayoutParams) lp).gravity = gravity;\n");
            out.append("                } else if (lp instanceof FrameLayout.LayoutParams) {\n");
            out.append("                    ((FrameLayout.LayoutParams) lp).gravity = gravity;\n");
            out.append("                }\n");
            out.append("            }\n");
            out.append(
                    "            if (ta.hasValue(6) && lp instanceof LinearLayout.LayoutParams)"
                            + " {\n");
            out.append(
                    "                ((LinearLayout.LayoutParams) lp).weight = ta.getFloat(6,"
                            + " 0f);\n");
            out.append("            }\n");
            out.append("            if (lp instanceof ViewGroup.MarginLayoutParams) {\n");
            out.append(
                    "                final ViewGroup.MarginLayoutParams mlp ="
                            + " (ViewGroup.MarginLayoutParams) lp;\n");
            out.append("                final int margin = ta.getDimensionPixelSize(1, -1);\n");
            out.append("                if (margin >= 0) {\n");
            out.append("                    mlp.setMargins(margin, margin, margin, margin);\n");
            out.append("                } else {\n");
            out.append(
                    "                    final int horiz =\n"
                            + "                            attrs.length > 9 ?"
                            + " ta.getDimensionPixelSize(9, -1) : -1;\n");
            out.append(
                    "                    final int vert =\n"
                            + "                            attrs.length > 10 ?"
                            + " ta.getDimensionPixelSize(10, -1) : -1;\n");
            out.append("                    if (horiz >= 0) {\n");
            out.append("                        mlp.leftMargin = horiz;\n");
            out.append("                        mlp.rightMargin = horiz;\n");
            out.append("                    } else {\n");
            out.append("                        if (ta.hasValue(2)) {\n");
            out.append(
                    "                            mlp.leftMargin = ta.getDimensionPixelSize(2,"
                            + " 0);\n");
            out.append("                        }\n");
            out.append("                        if (ta.hasValue(4)) {\n");
            out.append(
                    "                            mlp.rightMargin = ta.getDimensionPixelSize(4,"
                            + " 0);\n");
            out.append("                        }\n");
            out.append("                    }\n");
            out.append("                    if (vert >= 0) {\n");
            out.append("                        mlp.topMargin = vert;\n");
            out.append("                        mlp.bottomMargin = vert;\n");
            out.append("                    } else {\n");
            out.append("                        if (ta.hasValue(3)) {\n");
            out.append(
                    "                            mlp.topMargin = ta.getDimensionPixelSize(3,"
                            + " 0);\n");
            out.append("                        }\n");
            out.append("                        if (ta.hasValue(5)) {\n");
            out.append(
                    "                            mlp.bottomMargin = ta.getDimensionPixelSize(5,"
                            + " 0);\n");
            out.append("                        }\n");
            out.append("                    }\n");
            out.append("                    if (ta.hasValue(7)) {\n");
            out.append(
                    "                        mlp.setMarginStart(ta.getDimensionPixelSize(7,"
                            + " 0));\n");
            out.append("                    }\n");
            out.append("                    if (ta.hasValue(8)) {\n");
            out.append(
                    "                        mlp.setMarginEnd(ta.getDimensionPixelSize(8, 0));\n");
            out.append("                    }\n");
            out.append("                }\n");
            out.append("            }\n");
            out.append("        } finally {\n");
            out.append("            ta.recycle();\n");
            out.append("        }\n");
            out.append("    }\n");
        }

        private void appendDimensionPxHelper(
                final StringBuilder out,
                final String methodName,
                final String paramName,
                final String unitConstant) {
            out.append("\n    private static int ")
                    .append(methodName)
                    .append("(final Context context, final float ")
                    .append(paramName)
                    .append(") {\n");
            out.append("        final float px =\n");
            out.append("                TypedValue.applyDimension(\n");
            out.append("                        ").append(unitConstant).append(",\n");
            out.append("                        ").append(paramName).append(",\n");
            out.append("                        context.getResources().getDisplayMetrics());\n");
            out.append("        final int res = (int) (px >= 0f ? px + 0.5f : px - 0.5f);\n");
            out.append("        if (res != 0) {\n");
            out.append("            return res;\n");
            out.append("        }\n");
            out.append("        return ").append(paramName).append(" > 0f ? 1 : -1;\n");
            out.append("    }\n");
        }

        private void appendDimensionFloatHelper(
                final StringBuilder out,
                final String methodName,
                final String paramName,
                final String unitConstant) {
            out.append("\n    private static float ")
                    .append(methodName)
                    .append("(final Context context, final float ")
                    .append(paramName)
                    .append(") {\n");
            out.append("        return TypedValue.applyDimension(\n");
            out.append("                ")
                    .append(unitConstant)
                    .append(", ")
                    .append(paramName)
                    .append(", context.getResources().getDisplayMetrics());\n");
            out.append("    }\n");
        }

        private void appendApplyTextColorHelper(final StringBuilder out) {
            out.append("\n    private static void applyTextColor(\n");
            out.append(
                    "            final TextView view, final Context context, final int"
                            + " colorResId) {\n");
            out.append("        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {\n");
            out.append("            view.setTextColor(context.getColorStateList(colorResId));\n");
            out.append("            return;\n");
            out.append("        }\n");
            out.append("        final TypedValue value = new TypedValue();\n");
            out.append("        context.getResources().getValue(colorResId, value, true);\n");
            out.append("        if (value.type >= TypedValue.TYPE_FIRST_COLOR_INT\n");
            out.append("                && value.type <= TypedValue.TYPE_LAST_COLOR_INT) {\n");
            out.append("            view.setTextColor(value.data);\n");
            out.append("            return;\n");
            out.append("        }\n");
            out.append("        if (value.type == TypedValue.TYPE_STRING) {\n");
            out.append(
                    "            final ColorStateList selector = parseColorStateListXml(context,"
                            + " colorResId);\n");
            out.append("            if (selector != null) {\n");
            out.append("                view.setTextColor(selector);\n");
            out.append("            }\n");
            out.append("        }\n");
            out.append("    }\n");
            out.append("\n    private static ColorStateList parseColorStateListXml(\n");
            out.append("            final Context context, final int colorResId) {\n");
            out.append(
                    "        final XmlResourceParser parser ="
                            + " context.getResources().getXml(colorResId);\n");
            out.append("        try {\n");
            out.append("            int eventType = parser.next();\n");
            out.append("            while (eventType != XmlPullParser.START_TAG\n");
            out.append("                    && eventType != XmlPullParser.END_DOCUMENT) {\n");
            out.append("                eventType = parser.next();\n");
            out.append("            }\n");
            out.append(
                    "            if (eventType != XmlPullParser.START_TAG ||"
                            + " !\"selector\".equals(parser.getName())) {\n");
            out.append("                return null;\n");
            out.append("            }\n");
            out.append("            final int innerDepth = parser.getDepth() + 1;\n");
            out.append(
                    "            final int[] itemAttrs = {android.R.attr.color,"
                            + " android.R.attr.alpha};\n");
            out.append("            final List<int[]> stateList = new ArrayList<>();\n");
            out.append("            final List<Integer> colorList = new ArrayList<>();\n");
            out.append("            final AttributeSet attrs = Xml.asAttributeSet(parser);\n");
            out.append(
                    "            while ((eventType = parser.next()) !="
                            + " XmlPullParser.END_DOCUMENT) {\n");
            out.append("                final int depth = parser.getDepth();\n");
            out.append(
                    "                if (depth < innerDepth && eventType =="
                            + " XmlPullParser.END_TAG) {\n");
            out.append("                    break;\n");
            out.append("                }\n");
            out.append("                if (eventType != XmlPullParser.START_TAG\n");
            out.append("                        || depth > innerDepth\n");
            out.append("                        || !\"item\".equals(parser.getName())) {\n");
            out.append("                    continue;\n");
            out.append("                }\n");
            out.append("                final int baseColor;\n");
            out.append("                final float alphaMod;\n");
            out.append(
                    "                final TypedArray ta = context.obtainStyledAttributes(attrs,"
                            + " itemAttrs);\n");
            out.append("                try {\n");
            out.append("                    baseColor = ta.getColor(0, Color.MAGENTA);\n");
            out.append("                    alphaMod = ta.getFloat(1, 1.0f);\n");
            out.append("                } finally {\n");
            out.append("                    ta.recycle();\n");
            out.append("                }\n");
            out.append("                final int modulatedAlpha =\n");
            out.append(
                    "                        Math.max(0, Math.min(255,"
                            + " Math.round(Color.alpha(baseColor) * alphaMod)));\n");
            out.append(
                    "                final int color = (baseColor & 0x00FFFFFF) | (modulatedAlpha"
                            + " << 24);\n");
            out.append("                final int attrCount = attrs.getAttributeCount();\n");
            out.append("                final int[] stateSpec = new int[attrCount];\n");
            out.append("                int specIndex = 0;\n");
            out.append("                for (int i = 0; i < attrCount; i++) {\n");
            out.append(
                    "                    final int attrNameRes ="
                            + " attrs.getAttributeNameResource(i);\n");
            out.append("                    if (attrNameRes == 0\n");
            out.append("                            || attrNameRes == android.R.attr.color\n");
            out.append("                            || attrNameRes == android.R.attr.alpha) {\n");
            out.append("                        continue;\n");
            out.append("                    }\n");
            out.append("                    stateSpec[specIndex++] =\n");
            out.append(
                    "                            attrs.getAttributeBooleanValue(i, false) ?"
                            + " attrNameRes : -attrNameRes;\n");
            out.append("                }\n");
            out.append(
                    "                stateList.add(StateSet.trimStateSet(stateSpec,"
                            + " specIndex));\n");
            out.append("                colorList.add(color);\n");
            out.append("            }\n");
            out.append("            if (colorList.isEmpty()) {\n");
            out.append("                return null;\n");
            out.append("            }\n");
            out.append("            final int size = colorList.size();\n");
            out.append("            final int[][] states = new int[size][];\n");
            out.append("            final int[] colors = new int[size];\n");
            out.append("            for (int i = 0; i < size; i++) {\n");
            out.append("                states[i] = stateList.get(i);\n");
            out.append("                colors[i] = colorList.get(i);\n");
            out.append("            }\n");
            out.append("            return new ColorStateList(states, colors);\n");
            out.append("        } catch (final IOException | XmlPullParserException ex) {\n");
            out.append("            throw new IllegalStateException(\n");
            out.append(
                    "                    \"Failed to inflate ColorStateList resource 0x\"\n"
                            + "                            + Integer.toHexString(colorResId),\n");
            out.append("                    ex);\n");
            out.append("        } finally {\n");
            out.append("            parser.close();\n");
            out.append("        }\n");
            out.append("    }\n");
        }

        private void appendApplyTextAppearanceHelper(final StringBuilder out) {
            out.append("\n    private static void applyTextAppearance(\n");
            out.append(
                    "            final TextView view, final Context context, final int"
                            + " styleResId) {\n");
            out.append("        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {\n");
            out.append("            view.setTextAppearance(styleResId);\n");
            out.append("            return;\n");
            out.append("        }\n");
            out.append("        final int[] attrs = {\n");
            out.append("            android.R.attr.textSize,\n");
            out.append("            android.R.attr.typeface,\n");
            out.append("            android.R.attr.textStyle,\n");
            out.append("            android.R.attr.textColor,\n");
            out.append("            android.R.attr.textColorHighlight,\n");
            out.append("            android.R.attr.textColorHint,\n");
            out.append("            android.R.attr.textColorLink,\n");
            out.append("            android.R.attr.shadowColor,\n");
            out.append("            android.R.attr.shadowDx,\n");
            out.append("            android.R.attr.shadowDy,\n");
            out.append("            android.R.attr.shadowRadius,\n");
            out.append("            android.R.attr.textAllCaps,\n");
            out.append("            android.R.attr.fontFamily,\n");
            out.append("            android.R.attr.elegantTextHeight,\n");
            out.append("            android.R.attr.letterSpacing,\n");
            out.append("            android.R.attr.fontFeatureSettings,\n");
            out.append("        };\n");
            out.append(
                    "        final TypedArray ta = context.obtainStyledAttributes(styleResId,"
                            + " attrs);\n");
            out.append("        try {\n");
            out.append("            final int textSize = ta.getDimensionPixelSize(0, -1);\n");
            out.append("            if (textSize > 0) {\n");
            out.append("                view.setTextSize(TypedValue.COMPLEX_UNIT_PX, textSize);\n");
            out.append("            }\n");
            out.append("            final int typefaceIndex = ta.getInt(1, -1);\n");
            out.append("            final int styleIndex = ta.getInt(2, -1);\n");
            out.append("            final String fontFamily = ta.getString(12);\n");
            out.append("            if (fontFamily != null) {\n");
            out.append(
                    "                final int resolvedStyle = styleIndex >= 0 ? styleIndex :"
                            + " Typeface.NORMAL;\n");
            out.append(
                    "                view.setTypeface(Typeface.create(fontFamily,"
                            + " Typeface.NORMAL), resolvedStyle);\n");
            out.append("            } else if (typefaceIndex >= 0 || styleIndex >= 0) {\n");
            out.append("                final Typeface base;\n");
            out.append("                if (typefaceIndex == 1) {\n");
            out.append("                    base = Typeface.SANS_SERIF;\n");
            out.append("                } else if (typefaceIndex == 2) {\n");
            out.append("                    base = Typeface.SERIF;\n");
            out.append("                } else if (typefaceIndex == 3) {\n");
            out.append("                    base = Typeface.MONOSPACE;\n");
            out.append("                } else {\n");
            out.append("                    base = null;\n");
            out.append("                }\n");
            out.append("                if (styleIndex >= 0) {\n");
            out.append("                    view.setTypeface(base, styleIndex);\n");
            out.append("                } else {\n");
            out.append("                    view.setTypeface(base);\n");
            out.append("                }\n");
            out.append("            }\n");
            out.append("            final ColorStateList textColor = ta.getColorStateList(3);\n");
            out.append("            if (textColor != null) {\n");
            out.append("                view.setTextColor(textColor);\n");
            out.append("            }\n");
            out.append("            if (ta.hasValue(4)) {\n");
            out.append("                view.setHighlightColor(ta.getColor(4, 0));\n");
            out.append("            }\n");
            out.append("            final ColorStateList hintColor = ta.getColorStateList(5);\n");
            out.append("            if (hintColor != null) {\n");
            out.append("                view.setHintTextColor(hintColor);\n");
            out.append("            }\n");
            out.append("            final ColorStateList linkColor = ta.getColorStateList(6);\n");
            out.append("            if (linkColor != null) {\n");
            out.append("                view.setLinkTextColor(linkColor);\n");
            out.append("            }\n");
            out.append("            final int shadowColor = ta.getColor(7, 0);\n");
            out.append("            if (shadowColor != 0) {\n");
            out.append(
                    "                view.setShadowLayer(\n"
                            + "                        ta.getFloat(10, 0f),\n"
                            + "                        ta.getFloat(8, 0f),\n"
                            + "                        ta.getFloat(9, 0f),\n"
                            + "                        shadowColor);\n");
            out.append("            }\n");
            out.append("            if (ta.hasValue(11)) {\n");
            out.append("                view.setAllCaps(ta.getBoolean(11, false));\n");
            out.append("            }\n");
            out.append("            if (ta.hasValue(13)) {\n");
            out.append("                view.setElegantTextHeight(ta.getBoolean(13, false));\n");
            out.append("            }\n");
            out.append("            if (ta.hasValue(14)) {\n");
            out.append("                view.setLetterSpacing(ta.getFloat(14, 0f));\n");
            out.append("            }\n");
            out.append("            final String fontFeatureSettings = ta.getString(15);\n");
            out.append("            if (fontFeatureSettings != null) {\n");
            out.append("                view.setFontFeatureSettings(fontFeatureSettings);\n");
            out.append("            }\n");
            out.append("        } finally {\n");
            out.append("            ta.recycle();\n");
            out.append("        }\n");
            out.append("    }\n");
        }
    }

    private static boolean hasAny(final Map<String, XmlAttribute> attrs, final Set<String> keys) {
        for (final String key : keys) {
            if (attrs.containsKey(key)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isNonTrivialExpr(final String expr) {
        return expr.contains("(");
    }

    private static String formatFloat(final float value) {
        if (value == 0f) {
            return "0f";
        }
        if (value == (int) value) {
            return Integer.toString((int) value) + "f";
        }
        return Float.toString(value) + "f";
    }

    private static String unescapeAndroidString(final String value) {
        if (value.indexOf('\\') < 0) {
            return value;
        }
        final StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            final char c = value.charAt(i);
            if (c == '\\' && i + 1 < value.length()) {
                final char next = value.charAt(i + 1);
                if (next == 'n') {
                    out.append('\n');
                    i++;
                    continue;
                }
                if (next == 't') {
                    out.append('\t');
                    i++;
                    continue;
                }
                if (next == '\\' || next == '\'' || next == '"' || next == '@' || next == '?') {
                    out.append(next);
                    i++;
                    continue;
                }
            }
            out.append(c);
        }
        return out.toString();
    }

    private static String toJavaStringLiteral(final String text) {
        final StringBuilder out = new StringBuilder(text.length() + 2);
        out.append('"');
        for (int i = 0; i < text.length(); i++) {
            final char c = text.charAt(i);
            switch (c) {
                case '\\':
                    out.append("\\\\");
                    break;
                case '"':
                    out.append("\\\"");
                    break;
                case '\n':
                    out.append("\\n");
                    break;
                case '\r':
                    out.append("\\r");
                    break;
                case '\t':
                    out.append("\\t");
                    break;
                case '\b':
                    out.append("\\b");
                    break;
                case '\f':
                    out.append("\\f");
                    break;
                default:
                    if (c < 0x20 || c == 0x7F) {
                        out.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                    break;
            }
        }
        out.append('"');
        return out.toString();
    }

    private static Map<String, String> createGravityFlags() {
        final Map<String, String> map = new LinkedHashMap<>();
        map.put("top", "Gravity.TOP");
        map.put("bottom", "Gravity.BOTTOM");
        map.put("left", "Gravity.LEFT");
        map.put("right", "Gravity.RIGHT");
        map.put("start", "Gravity.START");
        map.put("end", "Gravity.END");
        map.put("center", "Gravity.CENTER");
        map.put("center_vertical", "Gravity.CENTER_VERTICAL");
        map.put("center_horizontal", "Gravity.CENTER_HORIZONTAL");
        map.put("fill", "Gravity.FILL");
        map.put("fill_vertical", "Gravity.FILL_VERTICAL");
        map.put("fill_horizontal", "Gravity.FILL_HORIZONTAL");
        map.put("clip_vertical", "Gravity.CLIP_VERTICAL");
        map.put("clip_horizontal", "Gravity.CLIP_HORIZONTAL");
        return map;
    }

    private static Map<String, String> createScaleTypes() {
        final Map<String, String> map = new LinkedHashMap<>();
        map.put("matrix", "MATRIX");
        map.put("fitXY", "FIT_XY");
        map.put("fitStart", "FIT_START");
        map.put("fitCenter", "FIT_CENTER");
        map.put("fitEnd", "FIT_END");
        map.put("center", "CENTER");
        map.put("centerCrop", "CENTER_CROP");
        map.put("centerInside", "CENTER_INSIDE");
        return map;
    }

    private static Map<String, String> createEllipsizeModes() {
        final Map<String, String> map = new LinkedHashMap<>();
        map.put("start", "START");
        map.put("middle", "MIDDLE");
        map.put("end", "END");
        map.put("marquee", "MARQUEE");
        return map;
    }

    private static Map<String, String> createRelativeAnchorRules() {
        final Map<String, String> map = new LinkedHashMap<>();
        map.put("layout_above", "ABOVE");
        map.put("layout_below", "BELOW");
        map.put("layout_toStartOf", "START_OF");
        map.put("layout_toEndOf", "END_OF");
        map.put("layout_toLeftOf", "LEFT_OF");
        map.put("layout_toRightOf", "RIGHT_OF");
        map.put("layout_alignStart", "ALIGN_START");
        map.put("layout_alignEnd", "ALIGN_END");
        map.put("layout_alignLeft", "ALIGN_LEFT");
        map.put("layout_alignTop", "ALIGN_TOP");
        map.put("layout_alignRight", "ALIGN_RIGHT");
        map.put("layout_alignBottom", "ALIGN_BOTTOM");
        map.put("layout_alignBaseline", "ALIGN_BASELINE");
        return map;
    }

    private static Map<String, String> createRelativeBooleanRules() {
        final Map<String, String> map = new LinkedHashMap<>();
        map.put("layout_alignParentStart", "ALIGN_PARENT_START");
        map.put("layout_alignParentEnd", "ALIGN_PARENT_END");
        map.put("layout_alignParentLeft", "ALIGN_PARENT_LEFT");
        map.put("layout_alignParentTop", "ALIGN_PARENT_TOP");
        map.put("layout_alignParentRight", "ALIGN_PARENT_RIGHT");
        map.put("layout_alignParentBottom", "ALIGN_PARENT_BOTTOM");
        map.put("layout_centerInParent", "CENTER_IN_PARENT");
        map.put("layout_centerHorizontal", "CENTER_HORIZONTAL");
        map.put("layout_centerVertical", "CENTER_VERTICAL");
        return map;
    }
}
