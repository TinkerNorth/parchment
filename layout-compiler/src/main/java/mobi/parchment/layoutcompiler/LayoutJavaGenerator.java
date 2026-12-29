// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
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
    static final int MAX_INCLUDE_DEPTH = 16;
    private static final String TYPED_VIEW_FACTORY_PACKAGE = "mobi.parchment.widget.adapterview";
    private static final String TYPED_VIEW_FACTORY_FQCN =
            TYPED_VIEW_FACTORY_PACKAGE + ".TypedViewFactory";

    private static final Pattern DIMENSION_PATTERN =
            Pattern.compile("^([+-]?(?:\\d+(?:\\.\\d+)?|\\.\\d+))(dp|dip|sp|px)$");
    private static final Pattern INTEGER_PATTERN = Pattern.compile("^[+-]?\\d+$");

    private static final float MAX_ABS_DIMENSION = 1_000_000f;

    private static final Map<String, String> GRAVITY_FLAGS = createGravityFlags();
    private static final Map<String, String> FOREGROUND_GRAVITY_FLAGS =
            createForegroundGravityFlags();
    private static final Map<String, String> LAYOUT_DIRECTIONS = createLayoutDirections();
    private static final Map<String, String> DESCENDANT_FOCUSABILITIES =
            createDescendantFocusabilities();
    private static final Map<String, String> TEXT_ALIGNMENTS = createTextAlignments();
    private static final Map<String, String> SCALE_TYPES = createScaleTypes();
    private static final Map<String, String> ELLIPSIZE_MODES = createEllipsizeModes();
    private static final Map<String, List<String>> INPUT_TYPE_FLAGS = createInputTypeFlags();
    private static final Map<String, String> UNSUPPORTED_INPUT_TYPE_FLAGS =
            createUnsupportedInputTypeFlags();
    private static final Map<String, String> IME_OPTIONS_FLAGS = createImeOptionsFlags();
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
                    "foreground",
                    "foregroundGravity",
                    "visibility",
                    "contentDescription",
                    "importantForAccessibility",
                    "alpha",
                    "elevation",
                    "minWidth",
                    "minHeight",
                    "clickable",
                    "longClickable",
                    "enabled",
                    "focusable",
                    "focusableInTouchMode",
                    "nextFocusLeft",
                    "nextFocusRight",
                    "nextFocusUp",
                    "nextFocusDown",
                    "nextFocusForward",
                    "stateListAnimator",
                    "scaleX",
                    "scaleY",
                    "transformPivotX",
                    "transformPivotY",
                    "duplicateParentState",
                    "tag",
                    "layoutDirection",
                    "textAlignment",
                    "labelFor");
    private static final Set<String> VIEW_GROUP_ATTRS =
            Set.of(
                    "clipToPadding",
                    "clipChildren",
                    "descendantFocusability",
                    "addStatesFromChildren");
    private static final Set<String> LINEAR_LAYOUT_ATTRS =
            Set.of("orientation", "weightSum", "baselineAligned");
    private static final Set<String> SCROLL_VIEW_ATTRS = Set.of("fillViewport");
    private static final Set<String> IMAGE_VIEW_ATTRS =
            Set.of("scaleType", "src", "adjustViewBounds", "maxWidth", "maxHeight", "tint");
    private static final Set<String> COMPOUND_DRAWABLE_ATTRS =
            Set.of(
                    "drawableStart",
                    "drawableEnd",
                    "drawableTop",
                    "drawableBottom",
                    "drawableLeft",
                    "drawableRight");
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
                    "maxHeight",
                    "drawableStart",
                    "drawableEnd",
                    "drawableTop",
                    "drawableBottom",
                    "drawableLeft",
                    "drawableRight",
                    "drawablePadding",
                    "letterSpacing",
                    "ems",
                    "minEms",
                    "maxEms");
    private static final Set<String> EDIT_TEXT_ATTRS =
            Set.of("inputType", "imeOptions", "selectAllOnFocus");
    private static final Set<String> COMPOUND_BUTTON_ATTRS = Set.of("button", "checked");
    private static final Set<String> PROGRESS_BAR_ATTRS =
            Set.of("indeterminate", "max", "progress");

    @FunctionalInterface
    interface IncludeResolver {
        ResolvedInclude resolve(String layoutName, String referrerSource, int referrerLine);
    }

    static final class ResolvedInclude {
        final String layoutName;
        final String sourceName;
        final XmlElement root;

        ResolvedInclude(final String layoutName, final String sourceName, final XmlElement root) {
            this.layoutName = layoutName;
            this.sourceName = sourceName;
            this.root = root;
        }
    }

    private LayoutJavaGenerator() {}

    /**
     * Generates a compiled Parchment {@code TypedViewFactory} Java source file for {@code root}.
     *
     * @param root parsed root {@link XmlElement} of the layout
     * @param layoutName Android layout resource name without {@code .xml}
     * @param outputPackage Java package for the generated factory class
     * @param className simple Java class name for the generated factory class
     * @param rPackage Android namespace package containing the module's {@code R} class
     * @return generated Java source code
     */
    public static String generate(
            final XmlElement root,
            final String layoutName,
            final String outputPackage,
            final String className,
            final String rPackage) {
        Identifiers.requireValidLayoutName(layoutName);
        return generate(
                root, layoutName + ".xml", layoutName, outputPackage, className, rPackage, null);
    }

    static String generate(
            final XmlElement root,
            final String sourceName,
            final String layoutName,
            final String outputPackage,
            final String className,
            final String rPackage) {
        return generate(root, sourceName, layoutName, outputPackage, className, rPackage, null);
    }

    static String generate(
            final XmlElement root,
            final String sourceName,
            final String layoutName,
            final String outputPackage,
            final String className,
            final String rPackage,
            final IncludeResolver includeResolver) {
        Objects.requireNonNull(root, "root");
        Identifiers.requireValidLayoutName(layoutName);
        Identifiers.requireValidPackageName(outputPackage, "outputPackage");
        Identifiers.requireValidClassName(className);
        Identifiers.requireValidPackageName(rPackage, "rPackage");
        final String safeSourceName =
                sourceName == null || sourceName.isEmpty() ? layoutName + ".xml" : sourceName;
        final GenerationContext ctx =
                new GenerationContext(
                        safeSourceName,
                        layoutName,
                        outputPackage,
                        className,
                        rPackage,
                        includeResolver);
        final ExpandedElement expandedRoot = ctx.expandRoot(root);
        ctx.emitElement(expandedRoot, null, null, null);
        return ctx.renderSource();
    }

    /**
     * Generates a {@code LayoutInflater}-backed fallback {@code TypedViewFactory} Java source file
     * for {@code layoutName}.
     *
     * @param layoutName Android layout resource name without {@code .xml}
     * @param outputPackage Java package for the generated factory class
     * @param className simple Java class name for the generated factory class
     * @param rPackage Android namespace package containing the module's {@code R} class
     * @return generated fallback Java source code
     */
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
        SP_TO_PX_FLOAT,
        THEME_DIMEN_PX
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

    private static final class StyleRef {
        final String code;
        final boolean isThemeAttr;

        private StyleRef(final String code, final boolean isThemeAttr) {
            this.code = code;
            this.isThemeAttr = isThemeAttr;
        }
    }

    private static final class BoolExpr {
        final String code;
        final Boolean literal;

        private BoolExpr(final String code, final Boolean literal) {
            this.code = code;
            this.literal = literal;
        }
    }

    private static final class ExpandedElement {
        final String tag;
        final int lineNumber;
        final String sourceName;
        final List<XmlAttribute> attributes;
        final boolean suppressStyleLayoutParams;
        final List<ExpandedElement> children;

        private ExpandedElement(
                final String tag,
                final int lineNumber,
                final String sourceName,
                final List<XmlAttribute> attributes,
                final boolean suppressStyleLayoutParams,
                final List<ExpandedElement> children) {
            this.tag = tag;
            this.lineNumber = lineNumber;
            this.sourceName = sourceName;
            this.attributes = attributes;
            this.suppressStyleLayoutParams = suppressStyleLayoutParams;
            this.children = children;
        }
    }

    private enum ViewKind {
        VIEW("View", "android.view.View", false, 0, null),
        LINEAR_LAYOUT("LinearLayout", "android.widget.LinearLayout", true, Integer.MAX_VALUE, null),
        FRAME_LAYOUT("FrameLayout", "android.widget.FrameLayout", true, Integer.MAX_VALUE, null),
        RELATIVE_LAYOUT(
                "RelativeLayout", "android.widget.RelativeLayout", true, Integer.MAX_VALUE, null),
        SCROLL_VIEW(
                "ScrollView",
                "android.widget.ScrollView",
                true,
                1,
                "android.R.attr.scrollViewStyle"),
        HORIZONTAL_SCROLL_VIEW(
                "HorizontalScrollView",
                "android.widget.HorizontalScrollView",
                true,
                1,
                "android.R.attr.horizontalScrollViewStyle"),
        TEXT_VIEW("TextView", "android.widget.TextView", false, 0, "android.R.attr.textViewStyle"),
        BUTTON("Button", "android.widget.Button", false, 0, "android.R.attr.buttonStyle"),
        CHECK_BOX("CheckBox", "android.widget.CheckBox", false, 0, "android.R.attr.checkboxStyle"),
        RADIO_BUTTON(
                "RadioButton",
                "android.widget.RadioButton",
                false,
                0,
                "android.R.attr.radioButtonStyle"),
        EDIT_TEXT("EditText", "android.widget.EditText", false, 0, "android.R.attr.editTextStyle"),
        IMAGE_VIEW("ImageView", "android.widget.ImageView", false, 0, null),
        IMAGE_BUTTON(
                "ImageButton",
                "android.widget.ImageButton",
                false,
                0,
                "android.R.attr.imageButtonStyle"),
        PROGRESS_BAR(
                "ProgressBar",
                "android.widget.ProgressBar",
                false,
                0,
                "android.R.attr.progressBarStyle"),
        SPACE("Space", "android.widget.Space", false, 0, null),
        CUSTOM(null, null, true, Integer.MAX_VALUE, null);

        final String simpleName;
        final String importFqcn;
        final boolean allowsChildren;
        final int maxChildren;
        final String defStyleAttr;

        ViewKind(
                final String simpleName,
                final String importFqcn,
                final boolean allowsChildren,
                final int maxChildren,
                final String defStyleAttr) {
            this.simpleName = simpleName;
            this.importFqcn = importFqcn;
            this.allowsChildren = allowsChildren;
            this.maxChildren = maxChildren;
            this.defStyleAttr = defStyleAttr;
        }

        boolean isContainer() {
            return this == LINEAR_LAYOUT
                    || this == FRAME_LAYOUT
                    || this == RELATIVE_LAYOUT
                    || this == SCROLL_VIEW
                    || this == HORIZONTAL_SCROLL_VIEW;
        }

        boolean isFrameLayout() {
            return this == FRAME_LAYOUT || this == SCROLL_VIEW || this == HORIZONTAL_SCROLL_VIEW;
        }

        boolean isScrollView() {
            return this == SCROLL_VIEW || this == HORIZONTAL_SCROLL_VIEW;
        }

        boolean isTextViewFamily() {
            return this == TEXT_VIEW
                    || this == BUTTON
                    || this == CHECK_BOX
                    || this == RADIO_BUTTON
                    || this == EDIT_TEXT;
        }

        boolean isEditableText() {
            return this == TEXT_VIEW || this == EDIT_TEXT;
        }

        boolean isCompoundButton() {
            return this == CHECK_BOX || this == RADIO_BUTTON;
        }

        boolean isImageViewFamily() {
            return this == IMAGE_VIEW || this == IMAGE_BUTTON;
        }
    }

    private static final class GenerationContext {
        private String sourceName;
        private final String layoutName;
        private final String outputPackage;
        private final String className;
        private final String rPackage;
        private final IncludeResolver includeResolver;
        private final TreeSet<String> imports = new TreeSet<>();
        private final StringBuilder body = new StringBuilder(1024);

        private int nextViewIndex;
        private boolean rootNeedsMargins;
        private boolean needsChildLayoutParams;
        private boolean needsApplyTextDefStyleFallback;
        private boolean needsStyledCompoundButton;
        private boolean needsStyledButtonAnimator;
        private boolean needsApplyImageButtonDefStyleFallback;
        private boolean needsApplyScrollViewDefStyleFallback;
        private boolean needsCreateStyledProgressBar;
        private boolean needsApplyViewStyleOverrides;
        private boolean needsSameTypedValue;
        private boolean needsHasStylePadding;
        private boolean needsExistingPaddingStart;
        private boolean needsExistingPaddingEnd;
        private boolean needsResolveThemeResId;
        private boolean needsResolveThemeDimenPx;
        private boolean needsResolveThemeDimenFloat;
        private boolean needsResolveThemeDrawable;
        private boolean needsApplyThemeBackground;
        private boolean needsApplyThemeTextColor;
        private boolean needsApplyThemeTextAppearance;
        private boolean needsApplyStyleGravityAndWeight;
        private boolean needsApplyStyleLayoutParams;
        private boolean needsDpToPx;
        private boolean needsSpToPx;
        private boolean needsDpToPxFloat;
        private boolean needsSpToPxFloat;
        private boolean needsApplyTextColor;
        private boolean needsResolveColorStateList;
        private boolean needsResolveThemeColorStateList;
        private boolean needsParseColorStateListXml;
        private boolean needsApplyTextAppearance;
        private boolean needsApplyDefaultTextSize;
        private boolean needsApplyStyleTextAppearanceOverrides;

        private GenerationContext(
                final String sourceName,
                final String layoutName,
                final String outputPackage,
                final String className,
                final String rPackage,
                final IncludeResolver includeResolver) {
            this.sourceName = sourceName;
            this.layoutName = layoutName;
            this.outputPackage = outputPackage;
            this.className = className;
            this.rPackage = rPackage;
            this.includeResolver = includeResolver;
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

        private ExpandedElement expandRoot(final XmlElement root) {
            final LinkedHashSet<String> includeStack = new LinkedHashSet<>();
            includeStack.add(layoutName);
            return expandElement(root, sourceName, null, false, includeStack);
        }

        private ExpandedElement expandElement(
                final XmlElement element,
                final String elementSource,
                final List<XmlAttribute> overrideAttributes,
                final boolean suppressStyleLayoutParams,
                final LinkedHashSet<String> includeStack) {
            final String previousSource = sourceName;
            sourceName = elementSource;
            try {
                final int line = element.getLineNumber();
                final String tag = element.getTag();
                final ViewKind kind = resolveViewKind(tag, line);
                if (!kind.allowsChildren && !element.getChildren().isEmpty()) {
                    throw LayoutCompilationException.unsupported(
                            sourceName,
                            line,
                            "View <" + tag + "> does not support child elements.");
                }
                final List<ExpandedElement> expandedChildren =
                        new ArrayList<>(element.getChildren().size());
                for (final XmlElement child : element.getChildren()) {
                    if ("include".equals(child.getTag())) {
                        expandedChildren.addAll(
                                expandInclude(child, elementSource, kind, includeStack));
                    } else {
                        expandedChildren.add(
                                expandElement(child, elementSource, null, false, includeStack));
                    }
                }
                if (expandedChildren.size() > kind.maxChildren) {
                    throw LayoutCompilationException.unsupported(
                            sourceName,
                            line,
                            "View <"
                                    + tag
                                    + "> can host at most "
                                    + kind.maxChildren
                                    + " direct child element(s), found "
                                    + expandedChildren.size()
                                    + ".");
                }
                final List<XmlAttribute> effectiveAttrs =
                        overrideAttributes != null ? overrideAttributes : element.getAttributes();
                return new ExpandedElement(
                        tag,
                        line,
                        elementSource,
                        effectiveAttrs,
                        suppressStyleLayoutParams,
                        expandedChildren);
            } finally {
                sourceName = previousSource;
            }
        }

        private List<ExpandedElement> expandInclude(
                final XmlElement includeElement,
                final String referrerSource,
                final ViewKind parentKind,
                final LinkedHashSet<String> includeStack) {
            final String previousSource = sourceName;
            sourceName = referrerSource;
            try {
                final int line = includeElement.getLineNumber();
                if (!includeElement.getChildren().isEmpty()) {
                    throw LayoutCompilationException.unsupported(
                            sourceName, line, "Element <include> must not contain child elements.");
                }
                String targetLayoutName = null;
                XmlAttribute includeId = null;
                XmlAttribute includeVisibility = null;
                final Map<String, XmlAttribute> includeLayoutAttrs = new LinkedHashMap<>();

                for (final XmlAttribute attr : includeElement.getAttributes()) {
                    final String ns = attr.getNamespaceUri();
                    final String local = attr.getLocalName();
                    if (TOOLS_NS.equals(ns)) {
                        continue;
                    }
                    if (ns.isEmpty()) {
                        if ("layout".equals(local)) {
                            targetLayoutName = parseIncludeLayoutRef(attr.getValue(), line);
                            continue;
                        }
                        throw unsupportedAttr(attr, "include", line);
                    }
                    if (!ANDROID_NS.equals(ns)) {
                        throw unsupportedAttr(attr, "include", line);
                    }
                    if ("theme".equals(local)) {
                        throw LayoutCompilationException.unsupported(
                                sourceName,
                                line,
                                "Unsupported attribute 'android:theme' on <include>.");
                    }
                    if ("id".equals(local)) {
                        includeId = attr;
                        continue;
                    }
                    if ("visibility".equals(local)) {
                        includeVisibility = attr;
                        continue;
                    }
                    if (local.startsWith("layout_")) {
                        validateIncludeLayoutAttrAllowed(attr, parentKind, line);
                        includeLayoutAttrs.put(local, attr);
                        continue;
                    }
                    throw unsupportedAttr(attr, "include", line);
                }

                if (targetLayoutName == null) {
                    throw LayoutCompilationException.unsupported(
                            sourceName,
                            line,
                            "Element <include> is missing required layout=\"@layout/...\""
                                    + " attribute.");
                }
                if (!includeLayoutAttrs.isEmpty()
                        && (!includeLayoutAttrs.containsKey("layout_width")
                                || !includeLayoutAttrs.containsKey("layout_height"))) {
                    throw LayoutCompilationException.unsupported(
                            sourceName,
                            line,
                            "Element <include> with android:layout_* overrides must specify both"
                                    + " android:layout_width and android:layout_height.");
                }

                if (includeStack.contains(targetLayoutName)) {
                    final StringBuilder chain = new StringBuilder();
                    for (final String entry : includeStack) {
                        chain.append(entry).append(" -> ");
                    }
                    chain.append(targetLayoutName);
                    throw LayoutCompilationException.xmlError(
                            sourceName, line, "Cyclic <include> detected: " + chain + ".", null);
                }
                if (includeStack.size() - 1 >= MAX_INCLUDE_DEPTH) {
                    throw LayoutCompilationException.unsupported(
                            sourceName,
                            line,
                            "Maximum <include> nesting depth ("
                                    + MAX_INCLUDE_DEPTH
                                    + ") exceeded while including '@layout/"
                                    + targetLayoutName
                                    + "'.");
                }
                if (includeResolver == null) {
                    throw LayoutCompilationException.unsupported(
                            sourceName,
                            line,
                            "Included layout '@layout/"
                                    + targetLayoutName
                                    + "' could not be resolved (no include resolver configured).");
                }
                final ResolvedInclude included =
                        includeResolver.resolve(targetLayoutName, referrerSource, line);
                if (included == null || included.root == null) {
                    throw LayoutCompilationException.unsupported(
                            sourceName,
                            line,
                            "Included layout '@layout/"
                                    + targetLayoutName
                                    + "' was not found (expected res/layout/"
                                    + targetLayoutName
                                    + ".xml).");
                }

                final XmlElement includedRoot = included.root;
                final String includedSource =
                        included.sourceName != null && !included.sourceName.isEmpty()
                                ? included.sourceName
                                : targetLayoutName + ".xml";

                includeStack.add(targetLayoutName);
                try {
                    if ("merge".equals(includedRoot.getTag())) {
                        if (includeId != null
                                || includeVisibility != null
                                || !includeLayoutAttrs.isEmpty()) {
                            throw LayoutCompilationException.unsupported(
                                    sourceName,
                                    line,
                                    "Element <include> targeting <merge> layout '"
                                            + targetLayoutName
                                            + "' must not specify android:id, android:visibility,"
                                            + " or android:layout_* attributes.");
                        }
                        for (final XmlAttribute mergeAttr : includedRoot.getAttributes()) {
                            if (!TOOLS_NS.equals(mergeAttr.getNamespaceUri())) {
                                throw LayoutCompilationException.unsupported(
                                        includedSource,
                                        includedRoot.getLineNumber(),
                                        "Unsupported attribute '"
                                                + mergeAttr.getQualifiedName()
                                                + "' on <merge>.");
                            }
                        }
                        final List<ExpandedElement> inlined =
                                new ArrayList<>(includedRoot.getChildren().size());
                        for (final XmlElement mergeChild : includedRoot.getChildren()) {
                            if ("include".equals(mergeChild.getTag())) {
                                inlined.addAll(
                                        expandInclude(
                                                mergeChild,
                                                includedSource,
                                                parentKind,
                                                includeStack));
                            } else {
                                inlined.add(
                                        expandElement(
                                                mergeChild,
                                                includedSource,
                                                null,
                                                false,
                                                includeStack));
                            }
                        }
                        return inlined;
                    }

                    if ("include".equals(includedRoot.getTag())) {
                        throw LayoutCompilationException.unsupported(
                                includedSource,
                                includedRoot.getLineNumber(),
                                "Unsupported layout element <include> at root of included layout '"
                                        + targetLayoutName
                                        + "'.");
                    }

                    final boolean overrideLayoutParams = !includeLayoutAttrs.isEmpty();
                    final List<XmlAttribute> mergedAttrs =
                            new ArrayList<>(
                                    includedRoot.getAttributes().size()
                                            + includeLayoutAttrs.size()
                                            + 2);
                    for (final XmlAttribute attr : includedRoot.getAttributes()) {
                        final String attrNs = attr.getNamespaceUri();
                        final String attrLocal = attr.getLocalName();
                        if (ANDROID_NS.equals(attrNs)) {
                            if (overrideLayoutParams && attrLocal.startsWith("layout_")) {
                                continue;
                            }
                            if (includeId != null && "id".equals(attrLocal)) {
                                continue;
                            }
                            if (includeVisibility != null && "visibility".equals(attrLocal)) {
                                continue;
                            }
                        }
                        mergedAttrs.add(attr);
                    }
                    if (includeId != null) {
                        mergedAttrs.add(includeId);
                    }
                    if (includeVisibility != null) {
                        mergedAttrs.add(includeVisibility);
                    }
                    if (overrideLayoutParams) {
                        mergedAttrs.addAll(includeLayoutAttrs.values());
                    }

                    return Collections.singletonList(
                            expandElement(
                                    includedRoot,
                                    includedSource,
                                    mergedAttrs,
                                    overrideLayoutParams,
                                    includeStack));
                } finally {
                    includeStack.remove(targetLayoutName);
                }
            } finally {
                sourceName = previousSource;
            }
        }

        private String parseIncludeLayoutRef(final String rawValue, final int line) {
            final String value = rawValue.trim();
            if (value.startsWith("@android:layout/")) {
                throw LayoutCompilationException.unsupported(
                        sourceName,
                        line,
                        "Unsupported framework layout reference '" + rawValue + "' on <include>.");
            }
            if (!value.startsWith("@layout/")) {
                throw invalidValue("layout", rawValue, line);
            }
            final String name = value.substring(8);
            if (!Identifiers.isValidLayoutName(name)) {
                throw invalidValue("layout", rawValue, line);
            }
            return name;
        }

        private void validateIncludeLayoutAttrAllowed(
                final XmlAttribute attr, final ViewKind parentKind, final int line) {
            final String name = attr.getLocalName();
            if ("layout_width".equals(name)
                    || "layout_height".equals(name)
                    || LAYOUT_MARGIN_ATTRS.contains(name)) {
                return;
            }
            if ("layout_gravity".equals(name)) {
                if (parentKind == null
                        || parentKind == ViewKind.LINEAR_LAYOUT
                        || parentKind.isFrameLayout()
                        || parentKind == ViewKind.CUSTOM) {
                    return;
                }
                throw unsupportedAttr(attr, "include", line);
            }
            if ("layout_weight".equals(name)) {
                if (parentKind == null
                        || parentKind == ViewKind.LINEAR_LAYOUT
                        || parentKind == ViewKind.CUSTOM) {
                    return;
                }
                throw unsupportedAttr(attr, "include", line);
            }
            if (RELATIVE_ANCHOR_RULES.containsKey(name)
                    || RELATIVE_BOOLEAN_RULES.containsKey(name)
                    || "layout_alignWithParentIfMissing".equals(name)) {
                if (parentKind == null
                        || parentKind == ViewKind.RELATIVE_LAYOUT
                        || parentKind == ViewKind.CUSTOM) {
                    return;
                }
                throw unsupportedAttr(attr, "include", line);
            }
            throw unsupportedAttr(attr, "include", line);
        }

        private void emitElement(
                final ExpandedElement element,
                final String parentVar,
                final ViewKind parentKind,
                final Boolean parentRtl) {
            final String previousSource = sourceName;
            sourceName = element.sourceName;
            try {
                final int line = element.lineNumber;
                final String tag = element.tag;
                final ViewKind kind = resolveViewKind(tag, line);
                final boolean isRoot = parentVar == null;

                final Map<String, XmlAttribute> androidAttrs = new LinkedHashMap<>();
                XmlAttribute styleAttr = null;
                for (final XmlAttribute attr : element.attributes) {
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
                                        "Unsupported attribute 'style' on custom view <"
                                                + tag
                                                + ">.");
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

                final StyleRef styleRef =
                        styleAttr != null
                                ? parseStyleRef(styleAttr.getValue(), "style", line)
                                : null;
                final String resolvedStyleExpr;
                final boolean styleIsDynamic;
                if (styleRef != null && styleRef.isThemeAttr) {
                    markNeedsResolveThemeResId();
                    resolvedStyleExpr = varName + "Style";
                    styleIsDynamic = true;
                    body.append("        final int ")
                            .append(resolvedStyleExpr)
                            .append(" = resolveThemeResId(context, ")
                            .append(styleRef.code)
                            .append(");\n");
                } else if (styleRef != null) {
                    resolvedStyleExpr = styleRef.code;
                    styleIsDynamic = false;
                } else {
                    resolvedStyleExpr = null;
                    styleIsDynamic = false;
                }

                emitConstructor(varName, typeName, kind, resolvedStyleExpr, styleIsDynamic);

                final String widthExpr =
                        parseLayoutSize(widthAttr.getValue(), "layout_width", line);
                final String heightExpr =
                        parseLayoutSize(heightAttr.getValue(), "layout_height", line);
                final String lpStyleExpr =
                        element.suppressStyleLayoutParams ? null : resolvedStyleExpr;
                final boolean lpStyleIsDynamic =
                        !element.suppressStyleLayoutParams && styleIsDynamic;

                if (isRoot) {
                    emitRootLayoutParams(
                            varName,
                            widthExpr,
                            heightExpr,
                            lpStyleExpr,
                            lpStyleIsDynamic,
                            androidAttrs,
                            line);
                }

                final Boolean elementRtl = resolveElementRtl(androidAttrs, parentRtl);

                emitViewAttributes(
                        varName,
                        tag,
                        kind,
                        resolvedStyleExpr,
                        styleIsDynamic,
                        elementRtl,
                        androidAttrs,
                        line);

                if (!isRoot) {
                    emitChildAttachment(
                            varName,
                            parentVar,
                            parentKind,
                            widthExpr,
                            heightExpr,
                            lpStyleExpr,
                            lpStyleIsDynamic,
                            androidAttrs,
                            line);
                }

                for (final ExpandedElement child : element.children) {
                    emitElement(child, varName, kind, elementRtl);
                }
            } finally {
                sourceName = previousSource;
            }
        }

        private static Boolean resolveElementRtl(
                final Map<String, XmlAttribute> androidAttrs, final Boolean parentRtl) {
            final XmlAttribute dirAttr = androidAttrs.get("layoutDirection");
            if (dirAttr == null) {
                return parentRtl;
            }
            final String val = dirAttr.getValue();
            if ("rtl".equals(val)) {
                return Boolean.TRUE;
            }
            if ("ltr".equals(val)) {
                return Boolean.FALSE;
            }
            if ("locale".equals(val)) {
                return null;
            }
            return parentRtl;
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
                case "ScrollView":
                    return ViewKind.SCROLL_VIEW;
                case "HorizontalScrollView":
                    return ViewKind.HORIZONTAL_SCROLL_VIEW;
                case "TextView":
                    return ViewKind.TEXT_VIEW;
                case "Button":
                    return ViewKind.BUTTON;
                case "CheckBox":
                    return ViewKind.CHECK_BOX;
                case "RadioButton":
                    return ViewKind.RADIO_BUTTON;
                case "EditText":
                    return ViewKind.EDIT_TEXT;
                case "ImageView":
                    return ViewKind.IMAGE_VIEW;
                case "ImageButton":
                    return ViewKind.IMAGE_BUTTON;
                case "ProgressBar":
                    return ViewKind.PROGRESS_BAR;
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
            if ("breakStrategy".equals(name)) {
                throw LayoutCompilationException.unsupported(
                        sourceName,
                        line,
                        "Unsupported attribute 'android:breakStrategy' (requires API 23+).");
            }
            if ("defaultFocusHighlightEnabled".equals(name)) {
                throw LayoutCompilationException.unsupported(
                        sourceName,
                        line,
                        "Unsupported attribute 'android:defaultFocusHighlightEnabled' (requires"
                                + " API 26+).");
            }
            if ("layout_width".equals(name)
                    || "layout_height".equals(name)
                    || LAYOUT_MARGIN_ATTRS.contains(name)) {
                return;
            }
            if ("layout_gravity".equals(name)) {
                if (parentKind == null
                        || parentKind == ViewKind.LINEAR_LAYOUT
                        || parentKind.isFrameLayout()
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
            if (VIEW_GROUP_ATTRS.contains(name)) {
                if (kind.isContainer() || kind == ViewKind.CUSTOM) {
                    return;
                }
                throw unsupportedAttr(attr, tag, line);
            }
            if ("gravity".equals(name)) {
                if (kind == ViewKind.LINEAR_LAYOUT
                        || kind == ViewKind.RELATIVE_LAYOUT
                        || kind.isTextViewFamily()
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
            if (SCROLL_VIEW_ATTRS.contains(name)) {
                if (kind.isScrollView() || kind == ViewKind.CUSTOM) {
                    return;
                }
                throw unsupportedAttr(attr, tag, line);
            }
            if (IMAGE_VIEW_ATTRS.contains(name)
                    && (kind.isImageViewFamily() || kind == ViewKind.CUSTOM)) {
                return;
            }
            if (TEXT_VIEW_ATTRS.contains(name)
                    && (kind.isTextViewFamily() || kind == ViewKind.CUSTOM)) {
                return;
            }
            if (EDIT_TEXT_ATTRS.contains(name)
                    && (kind.isEditableText() || kind == ViewKind.CUSTOM)) {
                return;
            }
            if (COMPOUND_BUTTON_ATTRS.contains(name)
                    && (kind.isCompoundButton() || kind == ViewKind.CUSTOM)) {
                return;
            }
            if (PROGRESS_BAR_ATTRS.contains(name)
                    && (kind == ViewKind.PROGRESS_BAR || kind == ViewKind.CUSTOM)) {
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
                final String styleExpr,
                final boolean styleIsDynamic) {
            if (kind == ViewKind.CUSTOM) {
                body.append("        final ")
                        .append(typeName)
                        .append(' ')
                        .append(varName)
                        .append(" = new ")
                        .append(typeName)
                        .append("(context, null);\n");
                return;
            }
            if (styleExpr == null) {
                body.append("        final ")
                        .append(typeName)
                        .append(' ')
                        .append(varName)
                        .append(" = new ")
                        .append(typeName)
                        .append("(context);\n");
                return;
            }
            if (kind.defStyleAttr == null) {
                body.append("        final ")
                        .append(typeName)
                        .append(' ')
                        .append(varName)
                        .append(" = ");
                if (styleIsDynamic) {
                    body.append(styleExpr)
                            .append(" != 0 ? new ")
                            .append(typeName)
                            .append("(context, null, 0, ")
                            .append(styleExpr)
                            .append(") : new ")
                            .append(typeName)
                            .append("(context);\n");
                } else {
                    body.append("new ")
                            .append(typeName)
                            .append("(context, null, 0, ")
                            .append(styleExpr)
                            .append(");\n");
                }
                return;
            }
            if (kind == ViewKind.PROGRESS_BAR) {
                markNeedsCreateStyledProgressBar();
                body.append("        final ")
                        .append(typeName)
                        .append(' ')
                        .append(varName)
                        .append(" = ");
                if (styleIsDynamic) {
                    body.append(styleExpr)
                            .append(" != 0 ? createStyledProgressBar(context, ")
                            .append(styleExpr)
                            .append(") : new ProgressBar(context);\n");
                } else {
                    body.append("createStyledProgressBar(context, ")
                            .append(styleExpr)
                            .append(");\n");
                }
                return;
            }
            final String fallbackHelper;
            if (kind.isTextViewFamily()) {
                markNeedsApplyTextDefStyleFallback(kind);
                fallbackHelper = "applyTextDefStyleFallback";
            } else if (kind == ViewKind.IMAGE_BUTTON) {
                markNeedsApplyImageButtonDefStyleFallback();
                fallbackHelper = "applyImageButtonDefStyleFallback";
            } else {
                markNeedsApplyScrollViewDefStyleFallback();
                fallbackHelper = "applyScrollViewDefStyleFallback";
            }
            if (styleIsDynamic) {
                body.append("        final ")
                        .append(typeName)
                        .append(' ')
                        .append(varName)
                        .append(";\n");
                body.append("        if (").append(styleExpr).append(" != 0) {\n");
                body.append("            ")
                        .append(varName)
                        .append(" = new ")
                        .append(typeName)
                        .append("(context, null, 0, ")
                        .append(styleExpr)
                        .append(");\n");
                body.append("            ")
                        .append(fallbackHelper)
                        .append('(')
                        .append(varName)
                        .append(", context, ")
                        .append(kind.defStyleAttr)
                        .append(", ")
                        .append(styleExpr)
                        .append(");\n");
                body.append("        } else {\n");
                body.append("            ")
                        .append(varName)
                        .append(" = new ")
                        .append(typeName)
                        .append("(context);\n");
                body.append("        }\n");
            } else {
                body.append("        final ")
                        .append(typeName)
                        .append(' ')
                        .append(varName)
                        .append(" = new ")
                        .append(typeName)
                        .append("(context, null, 0, ")
                        .append(styleExpr)
                        .append(");\n");
                body.append("        ")
                        .append(fallbackHelper)
                        .append('(')
                        .append(varName)
                        .append(", context, ")
                        .append(kind.defStyleAttr)
                        .append(", ")
                        .append(styleExpr)
                        .append(");\n");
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
                case THEME_DIMEN_PX:
                    markNeedsResolveThemeDimenPx();
                    break;
                case NONE:
                default:
                    break;
            }
            return dim.code;
        }

        private void markNeedsSameTypedValue() {
            needsSameTypedValue = true;
            imports.add("android.util.TypedValue");
        }

        private void markNeedsHasStylePadding() {
            needsHasStylePadding = true;
            imports.add("android.content.res.TypedArray");
            imports.add("android.os.Build");
        }

        private void markNeedsExistingPaddingStart() {
            needsExistingPaddingStart = true;
        }

        private void markNeedsExistingPaddingEnd() {
            needsExistingPaddingEnd = true;
        }

        private void markNeedsApplyViewStyleOverrides() {
            needsApplyViewStyleOverrides = true;
            markNeedsExistingPaddingStart();
            markNeedsExistingPaddingEnd();
            imports.add("android.content.res.TypedArray");
            imports.add("android.os.Build");
        }

        private void markNeedsCreateStyledProgressBar() {
            needsCreateStyledProgressBar = true;
            markNeedsApplyViewStyleOverrides();
            imports.add("android.content.res.TypedArray");
            imports.add("android.widget.ProgressBar");
        }

        private void markNeedsApplyTextDefStyleFallback(final ViewKind kind) {
            needsApplyTextDefStyleFallback = true;
            markNeedsSameTypedValue();
            markNeedsHasStylePadding();
            markNeedsApplyTextAppearance();
            markNeedsApplyStyleTextAppearanceOverrides();
            imports.add("android.content.res.ColorStateList");
            imports.add("android.content.res.Resources");
            imports.add("android.content.res.TypedArray");
            imports.add("android.graphics.Typeface");
            imports.add("android.os.Build");
            imports.add("android.util.TypedValue");
            imports.add("android.view.Gravity");
            imports.add("android.widget.TextView");
            if (kind.isCompoundButton()) {
                needsStyledCompoundButton = true;
                imports.add("android.widget.CompoundButton");
            }
            if (kind == ViewKind.BUTTON) {
                needsStyledButtonAnimator = true;
                imports.add("android.animation.AnimatorInflater");
            }
        }

        private void markNeedsApplyImageButtonDefStyleFallback() {
            needsApplyImageButtonDefStyleFallback = true;
            markNeedsSameTypedValue();
            markNeedsHasStylePadding();
            imports.add("android.animation.AnimatorInflater");
            imports.add("android.content.res.Resources");
            imports.add("android.content.res.TypedArray");
            imports.add("android.util.TypedValue");
            imports.add("android.widget.ImageButton");
            imports.add("android.widget.ImageView");
        }

        private void markNeedsApplyScrollViewDefStyleFallback() {
            needsApplyScrollViewDefStyleFallback = true;
            markNeedsSameTypedValue();
            markNeedsHasStylePadding();
            imports.add("android.content.res.Resources");
            imports.add("android.content.res.TypedArray");
            imports.add("android.util.TypedValue");
        }

        private void markNeedsResolveThemeResId() {
            needsResolveThemeResId = true;
            imports.add("android.util.TypedValue");
        }

        private void markNeedsResolveThemeDimenPx() {
            needsResolveThemeDimenPx = true;
            imports.add("android.util.TypedValue");
        }

        private void markNeedsResolveThemeDimenFloat() {
            needsResolveThemeDimenFloat = true;
            imports.add("android.util.TypedValue");
        }

        private void markNeedsResolveThemeDrawable() {
            needsResolveThemeDrawable = true;
            imports.add("android.graphics.drawable.ColorDrawable");
            imports.add("android.graphics.drawable.Drawable");
            imports.add("android.util.TypedValue");
        }

        private void markNeedsApplyThemeBackground() {
            needsApplyThemeBackground = true;
            imports.add("android.util.TypedValue");
        }

        private void markNeedsParseColorStateListXml() {
            needsParseColorStateListXml = true;
            imports.add("android.content.res.ColorStateList");
            imports.add("android.content.res.TypedArray");
            imports.add("android.content.res.XmlResourceParser");
            imports.add("android.graphics.Color");
            imports.add("android.util.AttributeSet");
            imports.add("android.util.StateSet");
            imports.add("android.util.Xml");
            imports.add("java.io.IOException");
            imports.add("java.util.ArrayList");
            imports.add("java.util.List");
            imports.add("org.xmlpull.v1.XmlPullParser");
            imports.add("org.xmlpull.v1.XmlPullParserException");
        }

        private void markNeedsApplyTextColor() {
            needsApplyTextColor = true;
            markNeedsParseColorStateListXml();
            imports.add("android.os.Build");
            imports.add("android.util.TypedValue");
            imports.add("android.widget.TextView");
        }

        private void markNeedsApplyThemeTextColor() {
            needsApplyThemeTextColor = true;
            markNeedsApplyTextColor();
        }

        private void markNeedsResolveColorStateList() {
            needsResolveColorStateList = true;
            markNeedsParseColorStateListXml();
            imports.add("android.os.Build");
            imports.add("android.util.TypedValue");
        }

        private void markNeedsResolveThemeColorStateList() {
            needsResolveThemeColorStateList = true;
            markNeedsResolveColorStateList();
        }

        private void markNeedsApplyTextAppearance() {
            needsApplyTextAppearance = true;
            imports.add("android.content.res.ColorStateList");
            imports.add("android.content.res.TypedArray");
            imports.add("android.graphics.Typeface");
            imports.add("android.os.Build");
            imports.add("android.util.TypedValue");
            imports.add("android.widget.TextView");
        }

        private void markNeedsApplyThemeTextAppearance() {
            needsApplyThemeTextAppearance = true;
            markNeedsResolveThemeResId();
            markNeedsApplyTextAppearance();
        }

        private void markNeedsApplyDefaultTextSize() {
            needsApplyDefaultTextSize = true;
            imports.add("android.content.res.Resources");
            imports.add("android.content.res.TypedArray");
            imports.add("android.util.TypedValue");
            imports.add("android.widget.TextView");
        }

        private void markNeedsApplyStyleTextAppearanceOverrides() {
            needsApplyStyleTextAppearanceOverrides = true;
            imports.add("android.content.res.ColorStateList");
            imports.add("android.content.res.Resources");
            imports.add("android.content.res.TypedArray");
            imports.add("android.graphics.Typeface");
            imports.add("android.os.Build");
            imports.add("android.util.TypedValue");
            imports.add("android.widget.TextView");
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
                final boolean styleIsDynamic,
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
                emitStyleAndMargins(lpVar, styleExpr, styleIsDynamic, marginDims);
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
                final boolean styleIsDynamic,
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
                    emitStyleAndMargins(lpVar, styleExpr, styleIsDynamic, marginDims);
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
            } else if (parentKind.isFrameLayout()) {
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
                emitStyleAndMargins(lpVar, styleExpr, styleIsDynamic, marginDims);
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
                    final int unresolvedThemeDefault =
                            ("layout_margin".equals(key)
                                            || "layout_marginHorizontal".equals(key)
                                            || "layout_marginVertical".equals(key))
                                    ? -1
                                    : 0;
                    parsed.put(
                            key,
                            parseDimPx(attr.getValue(), key, true, unresolvedThemeDefault, line));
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

        private void emitStyleLpCall(
                final String indent,
                final String helperName,
                final String styleExpr,
                final boolean styleIsDynamic,
                final String lpVar) {
            if (styleIsDynamic) {
                body.append(indent).append("if (").append(styleExpr).append(" != 0) {\n");
                body.append(indent)
                        .append("    ")
                        .append(helperName)
                        .append("(context, ")
                        .append(styleExpr)
                        .append(", ")
                        .append(lpVar)
                        .append(");\n");
                body.append(indent).append("}\n");
            } else {
                body.append(indent)
                        .append(helperName)
                        .append("(context, ")
                        .append(styleExpr)
                        .append(", ")
                        .append(lpVar)
                        .append(");\n");
            }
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
                final String lpVar,
                final String styleExpr,
                final boolean styleIsDynamic,
                final Map<String, DimExpr> dims) {
            final DimExpr all = dims.get("layout_margin");
            if (all != null && all.sign == SignKind.NON_NEGATIVE_LITERAL) {
                if (styleExpr != null) {
                    markNeedsApplyStyleGravityAndWeight();
                    emitStyleLpCall(
                            "        ",
                            "applyStyleGravityAndWeight",
                            styleExpr,
                            styleIsDynamic,
                            lpVar);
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
                    emitStyleLpCall(
                            "            ",
                            "applyStyleGravityAndWeight",
                            styleExpr,
                            styleIsDynamic,
                            lpVar);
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
                        emitStyleLpCall(
                                "            ",
                                "applyStyleLayoutParams",
                                styleExpr,
                                styleIsDynamic,
                                lpVar);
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
                emitStyleLpCall(
                        "        ", "applyStyleLayoutParams", styleExpr, styleIsDynamic, lpVar);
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
                    final BoolExpr boolExpr =
                            parseBooleanExpr(attr.getValue(), entry.getKey(), line);
                    if (Boolean.TRUE.equals(boolExpr.literal)) {
                        body.append(indent)
                                .append(lpVar)
                                .append(".addRule(RelativeLayout.")
                                .append(entry.getValue())
                                .append(");\n");
                    } else if (boolExpr.literal == null) {
                        body.append(indent)
                                .append("if (")
                                .append(boolExpr.code)
                                .append(") {\n")
                                .append(indent)
                                .append("    ")
                                .append(lpVar)
                                .append(".addRule(RelativeLayout.")
                                .append(entry.getValue())
                                .append(");\n")
                                .append(indent)
                                .append("}\n");
                    }
                }
            }
            final XmlAttribute alignWithParent = attrs.get("layout_alignWithParentIfMissing");
            if (alignWithParent != null) {
                final BoolExpr value =
                        parseBooleanExpr(
                                alignWithParent.getValue(),
                                "layout_alignWithParentIfMissing",
                                line);
                body.append(indent)
                        .append(lpVar)
                        .append(".alignWithParent = ")
                        .append(value.code)
                        .append(";\n");
            }
        }

        private void emitViewAttributes(
                final String varName,
                final String tag,
                final ViewKind kind,
                final String resolvedStyleExpr,
                final boolean styleIsDynamic,
                final Boolean effectiveRtl,
                final Map<String, XmlAttribute> attrs,
                final int line) {
            final boolean hasStyle = resolvedStyleExpr != null;
            // 1. android:id & android:layoutDirection (early so relative padding/drawables see it)
            if (attrs.containsKey("id")) {
                final String idExpr = parseIdRef(attrs.get("id").getValue(), "id", line);
                body.append("        ")
                        .append(varName)
                        .append(".setId(")
                        .append(idExpr)
                        .append(");\n");
            }
            if (attrs.containsKey("layoutDirection")) {
                final String val = attrs.get("layoutDirection").getValue();
                final String dirExpr = LAYOUT_DIRECTIONS.get(val);
                if (dirExpr == null) {
                    throw invalidValue("android:layoutDirection", val, line);
                }
                body.append("        ")
                        .append(varName)
                        .append(".setLayoutDirection(")
                        .append(dirExpr)
                        .append(");\n");
            }

            // 2. Container / LinearLayout / ScrollView / gravity attributes
            if (kind.isContainer() || kind == ViewKind.CUSTOM) {
                if (attrs.containsKey("clipToPadding")) {
                    final BoolExpr clip =
                            parseBooleanExpr(
                                    attrs.get("clipToPadding").getValue(), "clipToPadding", line);
                    body.append("        ")
                            .append(varName)
                            .append(".setClipToPadding(")
                            .append(clip.code)
                            .append(");\n");
                }
                if (attrs.containsKey("clipChildren")) {
                    final BoolExpr clip =
                            parseBooleanExpr(
                                    attrs.get("clipChildren").getValue(), "clipChildren", line);
                    body.append("        ")
                            .append(varName)
                            .append(".setClipChildren(")
                            .append(clip.code)
                            .append(");\n");
                }
                if (attrs.containsKey("descendantFocusability")) {
                    final String val = attrs.get("descendantFocusability").getValue();
                    final String focusabilityExpr = DESCENDANT_FOCUSABILITIES.get(val);
                    if (focusabilityExpr == null) {
                        throw invalidValue("android:descendantFocusability", val, line);
                    }
                    body.append("        ")
                            .append(varName)
                            .append(".setDescendantFocusability(")
                            .append(focusabilityExpr)
                            .append(");\n");
                }
                if (attrs.containsKey("addStatesFromChildren")) {
                    final BoolExpr addStates =
                            parseBooleanExpr(
                                    attrs.get("addStatesFromChildren").getValue(),
                                    "addStatesFromChildren",
                                    line);
                    body.append("        ")
                            .append(varName)
                            .append(".setAddStatesFromChildren(")
                            .append(addStates.code)
                            .append(");\n");
                }
            }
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
                final BoolExpr aligned =
                        parseBooleanExpr(
                                attrs.get("baselineAligned").getValue(), "baselineAligned", line);
                body.append("        ")
                        .append(varName)
                        .append(".setBaselineAligned(")
                        .append(aligned.code)
                        .append(");\n");
            }
            if (kind.isScrollView() || kind == ViewKind.CUSTOM) {
                if (attrs.containsKey("fillViewport")) {
                    final BoolExpr fill =
                            parseBooleanExpr(
                                    attrs.get("fillViewport").getValue(), "fillViewport", line);
                    body.append("        ")
                            .append(varName)
                            .append(".setFillViewport(")
                            .append(fill.code)
                            .append(");\n");
                }
            }

            // 3. android:background (ALWAYS emitted BEFORE padding so drawable padding never
            // clobbers explicit XML padding)
            if (attrs.containsKey("background")) {
                emitBackground(varName, attrs.get("background").getValue(), line);
            }

            // 4. android:padding* (all 9, exact AOSP precedence & RTL preservation)
            if (hasAny(attrs, PADDING_ATTRS)) {
                emitPadding(varName, tag, kind, hasStyle, effectiveRtl, attrs, line);
            }

            // 5. android:foreground & android:foregroundGravity (foreground ALWAYS before gravity)
            if (attrs.containsKey("foreground") || attrs.containsKey("foregroundGravity")) {
                emitForeground(
                        varName,
                        kind,
                        attrs.get("foreground"),
                        attrs.get("foregroundGravity"),
                        line);
            }

            // 6. Common View attributes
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
            if (attrs.containsKey("labelFor")) {
                final String idExpr =
                        parseIdRef(attrs.get("labelFor").getValue(), "labelFor", line);
                body.append("        ")
                        .append(varName)
                        .append(".setLabelFor(")
                        .append(idExpr)
                        .append(");\n");
            }
            if (attrs.containsKey("textAlignment")) {
                final String val = attrs.get("textAlignment").getValue();
                final String alignExpr = TEXT_ALIGNMENTS.get(val);
                if (alignExpr == null) {
                    throw invalidValue("android:textAlignment", val, line);
                }
                body.append("        ")
                        .append(varName)
                        .append(".setTextAlignment(")
                        .append(alignExpr)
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
                        parseDimensionFloat(attrs.get("elevation").getValue(), "elevation", line);
                body.append("        ")
                        .append(varName)
                        .append(".setElevation(")
                        .append(elevExpr)
                        .append(");\n");
            }
            if (attrs.containsKey("scaleX")) {
                final String scaleExpr =
                        parseFloatLiteral(attrs.get("scaleX").getValue(), "scaleX", line);
                body.append("        ")
                        .append(varName)
                        .append(".setScaleX(")
                        .append(scaleExpr)
                        .append(");\n");
            }
            if (attrs.containsKey("scaleY")) {
                final String scaleExpr =
                        parseFloatLiteral(attrs.get("scaleY").getValue(), "scaleY", line);
                body.append("        ")
                        .append(varName)
                        .append(".setScaleY(")
                        .append(scaleExpr)
                        .append(");\n");
            }
            if (attrs.containsKey("transformPivotX")) {
                final String pivotExpr =
                        parseDimensionFloat(
                                attrs.get("transformPivotX").getValue(),
                                "transformPivotX",
                                true,
                                line);
                body.append("        ")
                        .append(varName)
                        .append(".setPivotX(")
                        .append(pivotExpr)
                        .append(");\n");
            }
            if (attrs.containsKey("transformPivotY")) {
                final String pivotExpr =
                        parseDimensionFloat(
                                attrs.get("transformPivotY").getValue(),
                                "transformPivotY",
                                true,
                                line);
                body.append("        ")
                        .append(varName)
                        .append(".setPivotY(")
                        .append(pivotExpr)
                        .append(");\n");
            }
            if (attrs.containsKey("stateListAnimator")) {
                emitStateListAnimator(varName, attrs.get("stateListAnimator").getValue(), line);
            }
            if (attrs.containsKey("minWidth")) {
                emitMinDimension(varName, kind, attrs.get("minWidth").getValue(), true, line);
            }
            if (attrs.containsKey("minHeight")) {
                emitMinDimension(varName, kind, attrs.get("minHeight").getValue(), false, line);
            }
            if (attrs.containsKey("clickable")) {
                final BoolExpr clickable =
                        parseBooleanExpr(attrs.get("clickable").getValue(), "clickable", line);
                body.append("        ")
                        .append(varName)
                        .append(".setClickable(")
                        .append(clickable.code)
                        .append(");\n");
            }
            if (attrs.containsKey("longClickable")) {
                final BoolExpr longClickable =
                        parseBooleanExpr(
                                attrs.get("longClickable").getValue(), "longClickable", line);
                body.append("        ")
                        .append(varName)
                        .append(".setLongClickable(")
                        .append(longClickable.code)
                        .append(");\n");
            }
            if (attrs.containsKey("enabled")) {
                final BoolExpr enabled =
                        parseBooleanExpr(attrs.get("enabled").getValue(), "enabled", line);
                body.append("        ")
                        .append(varName)
                        .append(".setEnabled(")
                        .append(enabled.code)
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
                final BoolExpr focusable = parseBooleanExpr(val, "focusable", line);
                body.append("        ")
                        .append(varName)
                        .append(".setFocusable(")
                        .append(focusable.code)
                        .append(");\n");
            }
            if (attrs.containsKey("focusableInTouchMode")) {
                final BoolExpr focusableInTouchMode =
                        parseBooleanExpr(
                                attrs.get("focusableInTouchMode").getValue(),
                                "focusableInTouchMode",
                                line);
                body.append("        ")
                        .append(varName)
                        .append(".setFocusableInTouchMode(")
                        .append(focusableInTouchMode.code)
                        .append(");\n");
            }
            if (attrs.containsKey("nextFocusLeft")) {
                final String idExpr =
                        parseIdRef(attrs.get("nextFocusLeft").getValue(), "nextFocusLeft", line);
                body.append("        ")
                        .append(varName)
                        .append(".setNextFocusLeftId(")
                        .append(idExpr)
                        .append(");\n");
            }
            if (attrs.containsKey("nextFocusRight")) {
                final String idExpr =
                        parseIdRef(attrs.get("nextFocusRight").getValue(), "nextFocusRight", line);
                body.append("        ")
                        .append(varName)
                        .append(".setNextFocusRightId(")
                        .append(idExpr)
                        .append(");\n");
            }
            if (attrs.containsKey("nextFocusUp")) {
                final String idExpr =
                        parseIdRef(attrs.get("nextFocusUp").getValue(), "nextFocusUp", line);
                body.append("        ")
                        .append(varName)
                        .append(".setNextFocusUpId(")
                        .append(idExpr)
                        .append(");\n");
            }
            if (attrs.containsKey("nextFocusDown")) {
                final String idExpr =
                        parseIdRef(attrs.get("nextFocusDown").getValue(), "nextFocusDown", line);
                body.append("        ")
                        .append(varName)
                        .append(".setNextFocusDownId(")
                        .append(idExpr)
                        .append(");\n");
            }
            if (attrs.containsKey("nextFocusForward")) {
                final String idExpr =
                        parseIdRef(
                                attrs.get("nextFocusForward").getValue(), "nextFocusForward", line);
                body.append("        ")
                        .append(varName)
                        .append(".setNextFocusForwardId(")
                        .append(idExpr)
                        .append(");\n");
            }
            if (attrs.containsKey("duplicateParentState")) {
                final BoolExpr duplicate =
                        parseBooleanExpr(
                                attrs.get("duplicateParentState").getValue(),
                                "duplicateParentState",
                                line);
                body.append("        ")
                        .append(varName)
                        .append(".setDuplicateParentStateEnabled(")
                        .append(duplicate.code)
                        .append(");\n");
            }
            if (attrs.containsKey("tag")) {
                final String tagExpr = parseTagExpr(attrs.get("tag").getValue(), line);
                body.append("        ")
                        .append(varName)
                        .append(".setTag(")
                        .append(tagExpr)
                        .append(");\n");
            }

            // 7. ImageView / ImageButton attributes
            if (kind.isImageViewFamily() || kind == ViewKind.CUSTOM) {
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
                    final BoolExpr adjust =
                            parseBooleanExpr(
                                    attrs.get("adjustViewBounds").getValue(),
                                    "adjustViewBounds",
                                    line);
                    body.append("        ")
                            .append(varName)
                            .append(".setAdjustViewBounds(")
                            .append(adjust.code)
                            .append(");\n");
                }
                if (attrs.containsKey("tint")) {
                    emitImageTint(varName, kind, hasStyle, attrs.get("tint").getValue(), line);
                }
            }

            // 8. maxWidth / maxHeight (valid on ImageView family, TextView family, and custom
            // views)
            if (kind.isImageViewFamily() || kind.isTextViewFamily() || kind == ViewKind.CUSTOM) {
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

            // 9. ProgressBar attributes in exact AOSP order:
            // setIndeterminate(false) -> setMax -> setProgress -> setIndeterminate(true)
            if (kind == ViewKind.PROGRESS_BAR || kind == ViewKind.CUSTOM) {
                final BoolExpr indeterminate =
                        attrs.containsKey("indeterminate")
                                ? parseBooleanExpr(
                                        attrs.get("indeterminate").getValue(),
                                        "indeterminate",
                                        line)
                                : null;
                final String indeterminateVar =
                        indeterminate != null && indeterminate.literal == null
                                ? varName + "Indeterminate"
                                : null;
                if (indeterminateVar != null) {
                    body.append("        final boolean ")
                            .append(indeterminateVar)
                            .append(" = ")
                            .append(indeterminate.code)
                            .append(";\n");
                    body.append("        if (!").append(indeterminateVar).append(") {\n");
                    body.append("            ")
                            .append(varName)
                            .append(".setIndeterminate(false);\n");
                    body.append("        }\n");
                } else if (indeterminate != null && Boolean.FALSE.equals(indeterminate.literal)) {
                    body.append("        ").append(varName).append(".setIndeterminate(false);\n");
                }
                if (attrs.containsKey("max")) {
                    final String maxExpr =
                            parseNonNegativeIntExpr(attrs.get("max").getValue(), "max", line);
                    body.append("        ")
                            .append(varName)
                            .append(".setMax(")
                            .append(maxExpr)
                            .append(");\n");
                }
                if (attrs.containsKey("progress")) {
                    final String progressExpr =
                            parseNonNegativeIntExpr(
                                    attrs.get("progress").getValue(), "progress", line);
                    body.append("        ")
                            .append(varName)
                            .append(".setProgress(")
                            .append(progressExpr)
                            .append(");\n");
                }
                if (indeterminateVar != null) {
                    body.append("        if (").append(indeterminateVar).append(") {\n");
                    body.append("            ")
                            .append(varName)
                            .append(".setIndeterminate(true);\n");
                    body.append("        }\n");
                } else if (indeterminate != null && Boolean.TRUE.equals(indeterminate.literal)) {
                    body.append("        ").append(varName).append(".setIndeterminate(true);\n");
                }
            }

            // 10. CompoundButton attributes: button BEFORE checked
            if (kind.isCompoundButton() || kind == ViewKind.CUSTOM) {
                if (attrs.containsKey("button")) {
                    emitCompoundButtonDrawable(varName, attrs.get("button").getValue(), line);
                }
                if (attrs.containsKey("checked")) {
                    final BoolExpr checked =
                            parseBooleanExpr(attrs.get("checked").getValue(), "checked", line);
                    body.append("        ")
                            .append(varName)
                            .append(".setChecked(")
                            .append(checked.code)
                            .append(");\n");
                }
            }

            // 11. TextView family attributes in exact AOSP TextView constructor order:
            // textAppearance -> textColor/textSize -> inputType/imeOptions/selectAllOnFocus ->
            // typeface -> letterSpacing/includeFontPadding/lineSpacing -> maxEms/ems/minEms ->
            // compound drawables -> allCaps(false) -> singleLine(false) -> maxLines/minLines/lines
            // -> singleLine(true) -> ellipsize -> allCaps(true) -> text/hint.
            if (kind.isTextViewFamily() || kind == ViewKind.CUSTOM) {
                StyleRef textAppearanceRef = null;
                if (attrs.containsKey("textAppearance")) {
                    textAppearanceRef =
                            parseStyleRef(
                                    attrs.get("textAppearance").getValue(), "textAppearance", line);
                    final String styleTypefaceVar = hasStyle ? varName + "StyleTypeface" : null;
                    if (hasStyle) {
                        imports.add("android.graphics.Typeface");
                        body.append("        final Typeface ")
                                .append(styleTypefaceVar)
                                .append(" = ")
                                .append(varName)
                                .append(".getTypeface();\n");
                    }
                    if (textAppearanceRef.isThemeAttr) {
                        markNeedsApplyThemeTextAppearance();
                        body.append("        applyThemeTextAppearance(")
                                .append(varName)
                                .append(", context, ")
                                .append(textAppearanceRef.code)
                                .append(");\n");
                    } else {
                        markNeedsApplyTextAppearance();
                        body.append("        applyTextAppearance(")
                                .append(varName)
                                .append(", context, ")
                                .append(textAppearanceRef.code)
                                .append(");\n");
                    }
                    if (hasStyle) {
                        markNeedsApplyStyleTextAppearanceOverrides();
                        final boolean applyStyleTextSize = !attrs.containsKey("textSize");
                        if (styleIsDynamic) {
                            body.append("        if (")
                                    .append(resolvedStyleExpr)
                                    .append(" != 0) {\n");
                            body.append("            applyStyleTextAppearanceOverrides(")
                                    .append(varName)
                                    .append(", context, ")
                                    .append(resolvedStyleExpr)
                                    .append(", ")
                                    .append(styleTypefaceVar)
                                    .append(", ")
                                    .append(applyStyleTextSize)
                                    .append(");\n");
                            body.append("        }\n");
                        } else {
                            body.append("        applyStyleTextAppearanceOverrides(")
                                    .append(varName)
                                    .append(", context, ")
                                    .append(resolvedStyleExpr)
                                    .append(", ")
                                    .append(styleTypefaceVar)
                                    .append(", ")
                                    .append(applyStyleTextSize)
                                    .append(");\n");
                        }
                    }
                }
                if (attrs.containsKey("textColor")) {
                    emitTextColor(varName, attrs.get("textColor").getValue(), line);
                }
                if (attrs.containsKey("textSize")) {
                    emitTextSize(
                            varName,
                            kind,
                            resolvedStyleExpr,
                            textAppearanceRef,
                            attrs.get("textSize").getValue(),
                            line);
                }
                if (kind.isEditableText() || kind == ViewKind.CUSTOM) {
                    if (attrs.containsKey("inputType")) {
                        final String inputTypeExpr =
                                parseInputType(attrs.get("inputType").getValue(), line);
                        body.append("        ")
                                .append(varName)
                                .append(".setInputType(")
                                .append(inputTypeExpr)
                                .append(");\n");
                    }
                    if (attrs.containsKey("imeOptions")) {
                        final String imeExpr =
                                parseImeOptions(attrs.get("imeOptions").getValue(), line);
                        body.append("        ")
                                .append(varName)
                                .append(".setImeOptions(")
                                .append(imeExpr)
                                .append(");\n");
                    }
                    if (attrs.containsKey("selectAllOnFocus")) {
                        final BoolExpr selectAll =
                                parseBooleanExpr(
                                        attrs.get("selectAllOnFocus").getValue(),
                                        "selectAllOnFocus",
                                        line);
                        body.append("        ")
                                .append(varName)
                                .append(".setSelectAllOnFocus(")
                                .append(selectAll.code)
                                .append(");\n");
                    }
                }
                if (attrs.containsKey("fontFamily") || attrs.containsKey("textStyle")) {
                    emitTypeface(varName, attrs.get("fontFamily"), attrs.get("textStyle"), line);
                }
                if (attrs.containsKey("letterSpacing")) {
                    final String spacingExpr =
                            parseFloatLiteral(
                                    attrs.get("letterSpacing").getValue(), "letterSpacing", line);
                    body.append("        ")
                            .append(varName)
                            .append(".setLetterSpacing(")
                            .append(spacingExpr)
                            .append(");\n");
                }
                if (attrs.containsKey("includeFontPadding")) {
                    final BoolExpr include =
                            parseBooleanExpr(
                                    attrs.get("includeFontPadding").getValue(),
                                    "includeFontPadding",
                                    line);
                    body.append("        ")
                            .append(varName)
                            .append(".setIncludeFontPadding(")
                            .append(include.code)
                            .append(");\n");
                }
                if (attrs.containsKey("lineSpacingExtra")
                        || attrs.containsKey("lineSpacingMultiplier")) {
                    final String extraExpr =
                            attrs.containsKey("lineSpacingExtra")
                                    ? parseDimensionPx(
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

                // Exact AOSP TextView constructor order: setMaxEms -> setEms -> setMinEms
                if (attrs.containsKey("maxEms")) {
                    final String emsExpr =
                            parseNonNegativeIntExpr(attrs.get("maxEms").getValue(), "maxEms", line);
                    body.append("        ")
                            .append(varName)
                            .append(".setMaxEms(")
                            .append(emsExpr)
                            .append(");\n");
                }
                if (attrs.containsKey("ems")) {
                    final String emsExpr =
                            parseNonNegativeIntExpr(attrs.get("ems").getValue(), "ems", line);
                    body.append("        ")
                            .append(varName)
                            .append(".setEms(")
                            .append(emsExpr)
                            .append(");\n");
                }
                if (attrs.containsKey("minEms")) {
                    final String emsExpr =
                            parseNonNegativeIntExpr(attrs.get("minEms").getValue(), "minEms", line);
                    body.append("        ")
                            .append(varName)
                            .append(".setMinEms(")
                            .append(emsExpr)
                            .append(");\n");
                }

                if (hasAny(attrs, COMPOUND_DRAWABLE_ATTRS)) {
                    emitCompoundDrawables(varName, tag, kind, hasStyle, attrs, line);
                }
                if (attrs.containsKey("drawablePadding")) {
                    final String padExpr =
                            parseDimensionPx(
                                    attrs.get("drawablePadding").getValue(),
                                    "drawablePadding",
                                    true,
                                    line);
                    body.append("        ")
                            .append(varName)
                            .append(".setCompoundDrawablePadding(")
                            .append(padExpr)
                            .append(");\n");
                }

                final BoolExpr allCaps =
                        attrs.containsKey("textAllCaps")
                                ? parseBooleanExpr(
                                        attrs.get("textAllCaps").getValue(), "textAllCaps", line)
                                : null;
                final String allCapsVar =
                        allCaps != null && allCaps.literal == null ? varName + "AllCaps" : null;
                if (allCapsVar != null) {
                    body.append("        final boolean ")
                            .append(allCapsVar)
                            .append(" = ")
                            .append(allCaps.code)
                            .append(";\n");
                    body.append("        if (!").append(allCapsVar).append(") {\n");
                    body.append("            ").append(varName).append(".setAllCaps(false);\n");
                    body.append("        }\n");
                } else if (allCaps != null && Boolean.FALSE.equals(allCaps.literal)) {
                    body.append("        ").append(varName).append(".setAllCaps(false);\n");
                }

                final BoolExpr singleLine =
                        attrs.containsKey("singleLine")
                                ? parseBooleanExpr(
                                        attrs.get("singleLine").getValue(), "singleLine", line)
                                : null;
                final String singleLineVar =
                        singleLine != null && singleLine.literal == null
                                ? varName + "SingleLine"
                                : null;
                if (singleLineVar != null) {
                    body.append("        final boolean ")
                            .append(singleLineVar)
                            .append(" = ")
                            .append(singleLine.code)
                            .append(";\n");
                    body.append("        if (!").append(singleLineVar).append(") {\n");
                    body.append("            ").append(varName).append(".setSingleLine(false);\n");
                    body.append("        }\n");
                } else if (singleLine != null && Boolean.FALSE.equals(singleLine.literal)) {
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

                if (singleLineVar != null) {
                    body.append("        if (").append(singleLineVar).append(") {\n");
                    body.append("            ").append(varName).append(".setSingleLine(true);\n");
                    body.append("        }\n");
                } else if (singleLine != null && Boolean.TRUE.equals(singleLine.literal)) {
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
                } else if (singleLineVar != null && kind != ViewKind.EDIT_TEXT) {
                    imports.add("android.text.TextUtils");
                    if (kind == ViewKind.CUSTOM) {
                        imports.add("android.widget.EditText");
                        final String viewAlias = varName + "SingleLineView";
                        body.append("        final View ")
                                .append(viewAlias)
                                .append(" = ")
                                .append(varName)
                                .append(";\n");
                        body.append("        if (")
                                .append(singleLineVar)
                                .append(" && !(")
                                .append(viewAlias)
                                .append(" instanceof EditText)) {\n");
                        body.append("            ")
                                .append(varName)
                                .append(".setEllipsize(TextUtils.TruncateAt.END);\n");
                        body.append("        }\n");
                    } else {
                        body.append("        if (").append(singleLineVar).append(") {\n");
                        body.append("            ")
                                .append(varName)
                                .append(".setEllipsize(TextUtils.TruncateAt.END);\n");
                        body.append("        }\n");
                    }
                } else if (singleLine != null
                        && Boolean.TRUE.equals(singleLine.literal)
                        && kind != ViewKind.EDIT_TEXT) {
                    imports.add("android.text.TextUtils");
                    if (kind == ViewKind.CUSTOM) {
                        imports.add("android.widget.EditText");
                        final String viewAlias = varName + "SingleLineView";
                        body.append("        final View ")
                                .append(viewAlias)
                                .append(" = ")
                                .append(varName)
                                .append(";\n");
                        body.append("        if (!(")
                                .append(viewAlias)
                                .append(" instanceof EditText)) {\n");
                        body.append("            ")
                                .append(varName)
                                .append(".setEllipsize(TextUtils.TruncateAt.END);\n");
                        body.append("        }\n");
                    } else {
                        body.append("        ")
                                .append(varName)
                                .append(".setEllipsize(TextUtils.TruncateAt.END);\n");
                    }
                }

                if (allCapsVar != null) {
                    body.append("        if (").append(allCapsVar).append(") {\n");
                    body.append("            ").append(varName).append(".setAllCaps(true);\n");
                    body.append("        }\n");
                } else if (allCaps != null && Boolean.TRUE.equals(allCaps.literal)) {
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

        private void emitStateListAnimator(
                final String varName, final String rawValue, final int line) {
            final String value = rawValue.trim();
            if ("@null".equals(value)) {
                body.append("        ").append(varName).append(".setStateListAnimator(null);\n");
                return;
            }
            final String animatorRef = parseResourceRef(value, "animator", null, null);
            if (animatorRef != null) {
                imports.add("android.animation.AnimatorInflater");
                body.append("        ")
                        .append(varName)
                        .append(".setStateListAnimator(AnimatorInflater.loadStateListAnimator(")
                        .append("context, ")
                        .append(animatorRef)
                        .append("));\n");
                return;
            }
            throw invalidValue("android:stateListAnimator", rawValue, line);
        }

        private void emitMinDimension(
                final String varName,
                final ViewKind kind,
                final String rawValue,
                final boolean isWidth,
                final int line) {
            final String attrName = isWidth ? "minWidth" : "minHeight";
            if (kind == ViewKind.PROGRESS_BAR) {
                throw LayoutCompilationException.unsupported(
                        sourceName,
                        line,
                        "Unsupported attribute 'android:"
                                + attrName
                                + "' on ProgressBar (requires API 29+).");
            }
            final String viewSetter = isWidth ? "setMinimumWidth" : "setMinimumHeight";
            final String widgetSetter = isWidth ? "setMinWidth" : "setMinHeight";
            final String localSuffix = isWidth ? "MinWidth" : "MinHeight";
            final String dimExpr = parseDimensionPx(rawValue, attrName, false, line);
            if (kind.isTextViewFamily()) {
                final String val =
                        isNonTrivialExpr(dimExpr)
                                ? emitLocalIntIndented("        ", varName + localSuffix, dimExpr)
                                : dimExpr;
                body.append("        ")
                        .append(varName)
                        .append('.')
                        .append(viewSetter)
                        .append('(')
                        .append(val)
                        .append(");\n");
                body.append("        ")
                        .append(varName)
                        .append('.')
                        .append(widgetSetter)
                        .append('(')
                        .append(val)
                        .append(");\n");
            } else if (kind == ViewKind.CUSTOM) {
                final String val =
                        isNonTrivialExpr(dimExpr)
                                ? emitLocalIntIndented("        ", varName + localSuffix, dimExpr)
                                : dimExpr;
                final String viewAlias = varName + localSuffix + "View";
                imports.add("android.widget.TextView");
                body.append("        final View ")
                        .append(viewAlias)
                        .append(" = ")
                        .append(varName)
                        .append(";\n");
                body.append("        ")
                        .append(viewAlias)
                        .append('.')
                        .append(viewSetter)
                        .append('(')
                        .append(val)
                        .append(");\n");
                body.append("        if (").append(viewAlias).append(" instanceof TextView) {\n");
                body.append("            ((TextView) ")
                        .append(viewAlias)
                        .append(").")
                        .append(widgetSetter)
                        .append('(')
                        .append(val)
                        .append(");\n");
                body.append("        }\n");
            } else {
                body.append("        ")
                        .append(varName)
                        .append('.')
                        .append(viewSetter)
                        .append('(')
                        .append(dimExpr)
                        .append(");\n");
            }
        }

        private void emitForeground(
                final String varName,
                final ViewKind kind,
                final XmlAttribute fgAttr,
                final XmlAttribute fgGravAttr,
                final int line) {
            final String fgExpr =
                    fgAttr != null
                            ? parseDrawableExpr(fgAttr.getValue(), "foreground", line)
                            : null;
            final String fgGravExpr =
                    fgGravAttr != null ? parseForegroundGravity(fgGravAttr.getValue(), line) : null;

            if (kind.isFrameLayout()) {
                if (fgExpr != null) {
                    body.append("        ")
                            .append(varName)
                            .append(".setForeground(")
                            .append(fgExpr)
                            .append(");\n");
                }
                if (fgGravExpr != null) {
                    body.append("        ")
                            .append(varName)
                            .append(".setForegroundGravity(")
                            .append(fgGravExpr)
                            .append(");\n");
                }
                return;
            }

            imports.add("android.os.Build");
            if (kind == ViewKind.CUSTOM) {
                final String viewAlias = varName + "ForegroundView";
                body.append("        final View ")
                        .append(viewAlias)
                        .append(" = ")
                        .append(varName)
                        .append(";\n");
                body.append("        if (")
                        .append(viewAlias)
                        .append(" instanceof FrameLayout) {\n");
                if (fgExpr != null) {
                    body.append("            ((FrameLayout) ")
                            .append(viewAlias)
                            .append(").setForeground(")
                            .append(fgExpr)
                            .append(");\n");
                }
                if (fgGravExpr != null) {
                    body.append("            ((FrameLayout) ")
                            .append(viewAlias)
                            .append(").setForegroundGravity(")
                            .append(fgGravExpr)
                            .append(");\n");
                }
                body.append(
                        "        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {\n");
                if (fgExpr != null) {
                    body.append("            ")
                            .append(viewAlias)
                            .append(".setForeground(")
                            .append(fgExpr)
                            .append(");\n");
                }
                if (fgGravExpr != null) {
                    body.append("            ")
                            .append(viewAlias)
                            .append(".setForegroundGravity(")
                            .append(fgGravExpr)
                            .append(");\n");
                }
                body.append("        }\n");
                return;
            }

            body.append("        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {\n");
            if (fgExpr != null) {
                body.append("            ")
                        .append(varName)
                        .append(".setForeground(")
                        .append(fgExpr)
                        .append(");\n");
            }
            if (fgGravExpr != null) {
                body.append("            ")
                        .append(varName)
                        .append(".setForegroundGravity(")
                        .append(fgGravExpr)
                        .append(");\n");
            }
            body.append("        }\n");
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
            final String themeRef = parseThemeAttrRef(value);
            if (themeRef != null) {
                markNeedsApplyThemeBackground();
                body.append("        applyThemeBackground(")
                        .append(varName)
                        .append(", context, ")
                        .append(themeRef)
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
            final String themeRef = parseThemeAttrRef(value);
            if (themeRef != null) {
                markNeedsResolveThemeDrawable();
                body.append("        ")
                        .append(varName)
                        .append(".setImageDrawable(resolveThemeDrawable(context, ")
                        .append(themeRef)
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

        private void emitImageTint(
                final String varName,
                final ViewKind kind,
                final boolean hasStyle,
                final String value,
                final int line) {
            if ("@null".equals(value)) {
                body.append("        ").append(varName).append(".setImageTintList(null);\n");
                return;
            }
            if (value.startsWith("#")) {
                final String hex = parseHexColor(value, "android:tint", line);
                imports.add("android.content.res.ColorStateList");
                body.append("        ")
                        .append(varName)
                        .append(".setImageTintList(ColorStateList.valueOf(")
                        .append(hex)
                        .append("));\n");
                emitImageTintMode(varName, kind, hasStyle, "        ");
                return;
            }
            final String themeRef = parseThemeAttrRef(value);
            if (themeRef != null) {
                markNeedsResolveThemeColorStateList();
                final String tintVar = varName + "Tint";
                body.append("        final ColorStateList ")
                        .append(tintVar)
                        .append(" = resolveThemeColorStateList(context, ")
                        .append(themeRef)
                        .append(");\n");
                body.append("        if (").append(tintVar).append(" != null) {\n");
                body.append("            ")
                        .append(varName)
                        .append(".setImageTintList(")
                        .append(tintVar)
                        .append(");\n");
                emitImageTintMode(varName, kind, hasStyle, "            ");
                body.append("        }\n");
                return;
            }
            final String colorRef = parseResourceRef(value, "color", null, null);
            if (colorRef != null) {
                markNeedsResolveColorStateList();
                final String tintVar = varName + "Tint";
                body.append("        final ColorStateList ")
                        .append(tintVar)
                        .append(" = resolveColorStateList(context, ")
                        .append(colorRef)
                        .append(");\n");
                body.append("        if (").append(tintVar).append(" != null) {\n");
                body.append("            ")
                        .append(varName)
                        .append(".setImageTintList(")
                        .append(tintVar)
                        .append(");\n");
                emitImageTintMode(varName, kind, hasStyle, "            ");
                body.append("        }\n");
                return;
            }
            throw invalidValue("android:tint", value, line);
        }

        private void emitImageTintMode(
                final String varName,
                final ViewKind kind,
                final boolean hasStyle,
                final String indent) {
            imports.add("android.graphics.PorterDuff");
            if (!hasStyle && kind != ViewKind.CUSTOM) {
                body.append(indent)
                        .append(varName)
                        .append(".setImageTintMode(PorterDuff.Mode.SRC_ATOP);\n");
            } else {
                body.append(indent)
                        .append("if (")
                        .append(varName)
                        .append(".getImageTintMode() == null) {\n");
                body.append(indent)
                        .append("    ")
                        .append(varName)
                        .append(".setImageTintMode(PorterDuff.Mode.SRC_ATOP);\n");
                body.append(indent).append("}\n");
            }
        }

        private void emitCompoundButtonDrawable(
                final String varName, final String value, final int line) {
            if ("@null".equals(value)) {
                body.append("        ").append(varName).append(".setButtonDrawable(null);\n");
                return;
            }
            if (value.startsWith("#")) {
                final String hex = parseHexColor(value, "android:button", line);
                imports.add("android.graphics.drawable.ColorDrawable");
                body.append("        ")
                        .append(varName)
                        .append(".setButtonDrawable(new ColorDrawable(")
                        .append(hex)
                        .append("));\n");
                return;
            }
            final String themeRef = parseThemeAttrRef(value);
            if (themeRef != null) {
                markNeedsResolveThemeDrawable();
                body.append("        ")
                        .append(varName)
                        .append(".setButtonDrawable(resolveThemeDrawable(context, ")
                        .append(themeRef)
                        .append("));\n");
                return;
            }
            final String resRef = parseResourceRef(value, "drawable", "color", null);
            if (resRef != null) {
                body.append("        ")
                        .append(varName)
                        .append(".setButtonDrawable(")
                        .append(resRef)
                        .append(");\n");
                return;
            }
            throw invalidValue("android:button", value, line);
        }

        private void emitCompoundDrawables(
                final String varName,
                final String tag,
                final ViewKind kind,
                final boolean hasStyle,
                final Map<String, XmlAttribute> attrs,
                final int line) {
            final XmlAttribute startAttr = attrs.get("drawableStart");
            final XmlAttribute endAttr = attrs.get("drawableEnd");
            final XmlAttribute leftAttr = attrs.get("drawableLeft");
            final XmlAttribute rightAttr = attrs.get("drawableRight");
            final XmlAttribute topAttr = attrs.get("drawableTop");
            final XmlAttribute bottomAttr = attrs.get("drawableBottom");

            final boolean hasRelative = startAttr != null || endAttr != null;
            final boolean hasPhysical = leftAttr != null || rightAttr != null;
            if (hasRelative && hasPhysical) {
                throw LayoutCompilationException.unsupported(
                        sourceName,
                        line,
                        "Cannot mix relative (drawableStart/drawableEnd) and physical"
                                + " (drawableLeft/drawableRight) compound drawables on <"
                                + tag
                                + ">.");
            }

            final String startExpr =
                    startAttr != null
                            ? parseDrawableExpr(startAttr.getValue(), "drawableStart", line)
                            : null;
            final String endExpr =
                    endAttr != null
                            ? parseDrawableExpr(endAttr.getValue(), "drawableEnd", line)
                            : null;
            final String leftExpr =
                    leftAttr != null
                            ? parseDrawableExpr(leftAttr.getValue(), "drawableLeft", line)
                            : null;
            final String rightExpr =
                    rightAttr != null
                            ? parseDrawableExpr(rightAttr.getValue(), "drawableRight", line)
                            : null;
            final String topExpr =
                    topAttr != null
                            ? parseDrawableExpr(topAttr.getValue(), "drawableTop", line)
                            : null;
            final String bottomExpr =
                    bottomAttr != null
                            ? parseDrawableExpr(bottomAttr.getValue(), "drawableBottom", line)
                            : null;

            final boolean preserveExisting =
                    hasStyle || kind == ViewKind.CUSTOM || kind.defStyleAttr != null;

            if (hasRelative) {
                final boolean allSet =
                        startExpr != null
                                && topExpr != null
                                && endExpr != null
                                && bottomExpr != null;
                if (preserveExisting && !allSet) {
                    imports.add("android.graphics.drawable.Drawable");
                    final String arrVar = varName + "Drawables";
                    body.append("        final Drawable[] ")
                            .append(arrVar)
                            .append(" = ")
                            .append(varName)
                            .append(".getCompoundDrawablesRelative();\n");
                    body.append("        ")
                            .append(varName)
                            .append(".setCompoundDrawablesRelativeWithIntrinsicBounds(")
                            .append(startExpr != null ? startExpr : arrVar + "[0]")
                            .append(", ")
                            .append(topExpr != null ? topExpr : arrVar + "[1]")
                            .append(", ")
                            .append(endExpr != null ? endExpr : arrVar + "[2]")
                            .append(", ")
                            .append(bottomExpr != null ? bottomExpr : arrVar + "[3]")
                            .append(");\n");
                } else {
                    body.append("        ")
                            .append(varName)
                            .append(".setCompoundDrawablesRelativeWithIntrinsicBounds(")
                            .append(startExpr != null ? startExpr : "null")
                            .append(", ")
                            .append(topExpr != null ? topExpr : "null")
                            .append(", ")
                            .append(endExpr != null ? endExpr : "null")
                            .append(", ")
                            .append(bottomExpr != null ? bottomExpr : "null")
                            .append(");\n");
                }
                return;
            }

            if (hasPhysical) {
                final boolean allSet =
                        leftExpr != null
                                && topExpr != null
                                && rightExpr != null
                                && bottomExpr != null;
                if (preserveExisting && !allSet) {
                    imports.add("android.graphics.drawable.Drawable");
                    final String arrVar = varName + "Drawables";
                    body.append("        final Drawable[] ")
                            .append(arrVar)
                            .append(" = ")
                            .append(varName)
                            .append(".getCompoundDrawables();\n");
                    body.append("        ")
                            .append(varName)
                            .append(".setCompoundDrawablesWithIntrinsicBounds(")
                            .append(leftExpr != null ? leftExpr : arrVar + "[0]")
                            .append(", ")
                            .append(topExpr != null ? topExpr : arrVar + "[1]")
                            .append(", ")
                            .append(rightExpr != null ? rightExpr : arrVar + "[2]")
                            .append(", ")
                            .append(bottomExpr != null ? bottomExpr : arrVar + "[3]")
                            .append(");\n");
                } else {
                    body.append("        ")
                            .append(varName)
                            .append(".setCompoundDrawablesWithIntrinsicBounds(")
                            .append(leftExpr != null ? leftExpr : "null")
                            .append(", ")
                            .append(topExpr != null ? topExpr : "null")
                            .append(", ")
                            .append(rightExpr != null ? rightExpr : "null")
                            .append(", ")
                            .append(bottomExpr != null ? bottomExpr : "null")
                            .append(");\n");
                }
                return;
            }

            // Vertical-only compound drawables (drawableTop and/or drawableBottom)
            if (preserveExisting) {
                imports.add("android.graphics.drawable.Drawable");
                final String topVal;
                if (topExpr != null && isNonTrivialExpr(topExpr)) {
                    topVal = varName + "DrawableTop";
                    body.append("        final Drawable ")
                            .append(topVal)
                            .append(" = ")
                            .append(topExpr)
                            .append(";\n");
                } else {
                    topVal = topExpr;
                }
                final String bottomVal;
                if (bottomExpr != null && isNonTrivialExpr(bottomExpr)) {
                    bottomVal = varName + "DrawableBottom";
                    body.append("        final Drawable ")
                            .append(bottomVal)
                            .append(" = ")
                            .append(bottomExpr)
                            .append(";\n");
                } else {
                    bottomVal = bottomExpr;
                }
                final String relVar = varName + "RelDrawables";
                final String physVar = varName + "Drawables";
                body.append("        final Drawable[] ")
                        .append(relVar)
                        .append(" = ")
                        .append(varName)
                        .append(".getCompoundDrawablesRelative();\n");
                body.append("        if (")
                        .append(relVar)
                        .append("[0] != null || ")
                        .append(relVar)
                        .append("[2] != null) {\n");
                body.append("            ")
                        .append(varName)
                        .append(".setCompoundDrawablesRelativeWithIntrinsicBounds(")
                        .append(relVar)
                        .append("[0], ")
                        .append(topVal != null ? topVal : relVar + "[1]")
                        .append(", ")
                        .append(relVar)
                        .append("[2], ")
                        .append(bottomVal != null ? bottomVal : relVar + "[3]")
                        .append(");\n");
                body.append("        } else {\n");
                body.append("            final Drawable[] ")
                        .append(physVar)
                        .append(" = ")
                        .append(varName)
                        .append(".getCompoundDrawables();\n");
                body.append("            ")
                        .append(varName)
                        .append(".setCompoundDrawablesWithIntrinsicBounds(")
                        .append(physVar)
                        .append("[0], ")
                        .append(topVal != null ? topVal : physVar + "[1]")
                        .append(", ")
                        .append(physVar)
                        .append("[2], ")
                        .append(bottomVal != null ? bottomVal : physVar + "[3]")
                        .append(");\n");
                body.append("        }\n");
            } else {
                body.append("        ")
                        .append(varName)
                        .append(".setCompoundDrawablesWithIntrinsicBounds(null, ")
                        .append(topExpr != null ? topExpr : "null")
                        .append(", null, ")
                        .append(bottomExpr != null ? bottomExpr : "null")
                        .append(");\n");
            }
        }

        private String parseDrawableExpr(
                final String value, final String attrName, final int line) {
            if ("@null".equals(value)) {
                return "null";
            }
            if (value.startsWith("#")) {
                final String hex = parseHexColor(value, "android:" + attrName, line);
                imports.add("android.graphics.drawable.ColorDrawable");
                return "new ColorDrawable(" + hex + ")";
            }
            final String themeRef = parseThemeAttrRef(value);
            if (themeRef != null) {
                markNeedsResolveThemeDrawable();
                return "resolveThemeDrawable(context, " + themeRef + ")";
            }
            final String resRef = parseResourceRef(value, "drawable", "color", null);
            if (resRef != null) {
                return "context.getDrawable(" + resRef + ")";
            }
            throw invalidValue("android:" + attrName, value, line);
        }

        private String parseTagExpr(final String value, final int line) {
            if ("@null".equals(value)) {
                return "null";
            }
            if (value.startsWith("?")) {
                throw invalidValue("android:tag", value, line);
            }
            if (value.startsWith("@")) {
                final String strRef = parseResourceRef(value, "string", null, null);
                if (strRef == null) {
                    throw invalidValue("android:tag", value, line);
                }
                return "context.getText(" + strRef + ")";
            }
            return toJavaStringLiteral(unescapeAndroidString(value));
        }

        /**
         * Emits padding matching exact AOSP {@code View(Context, AttributeSet)} + {@code
         * View.resolvePadding()} semantics: {@code padding} beats {@code paddingHorizontal}, {@code
         * paddingVertical}, and {@code Left/Top/Right/Bottom}; {@code paddingHorizontal} beats
         * {@code Left/Right}; {@code paddingVertical} beats {@code Top/Bottom}; {@code
         * paddingStart}/{@code paddingEnd} override the respective relative edge (mixing with
         * {@code Left/Right} is rejected strictly); unresolved {@code ?attr} aggregate padding
         * preserves existing/fallback padding; and partial relative or vertical-only padding on
         * styled/background/custom views preserves RTL layout direction accurately before attach.
         */
        private void emitPadding(
                final String varName,
                final String tag,
                final ViewKind kind,
                final boolean hasStyle,
                final Boolean effectiveRtl,
                final Map<String, XmlAttribute> attrs,
                final int line) {
            // Validate every specified padding attribute up front even when overridden.
            final Map<String, DimExpr> dims = new LinkedHashMap<>();
            for (final String key : PADDING_ATTRS) {
                final XmlAttribute attr = attrs.get(key);
                if (attr != null) {
                    final int unresolvedThemeDefault =
                            ("padding".equals(key)
                                            || "paddingHorizontal".equals(key)
                                            || "paddingVertical".equals(key))
                                    ? -1
                                    : 0;
                    dims.put(
                            key,
                            parseDimPx(attr.getValue(), key, false, unresolvedThemeDefault, line));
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
            final boolean hasPhysicalHorizontal = left != null || right != null;
            if (relative && hasPhysicalHorizontal) {
                throw LayoutCompilationException.unsupported(
                        sourceName,
                        line,
                        "Cannot mix relative (paddingStart/paddingEnd) and physical"
                                + " (paddingLeft/paddingRight) padding attributes on <"
                                + tag
                                + ">.");
            }

            final boolean hasBackground =
                    attrs.containsKey("background")
                            && !"@null".equals(attrs.get("background").getValue())
                            && !attrs.get("background").getValue().startsWith("#");

            if (all != null && all.sign == SignKind.NON_NEGATIVE_LITERAL) {
                if (relative) {
                    final int allUses = (start == null ? 1 : 0) + (end == null ? 1 : 0) + 2;
                    final String baseAll =
                            emitSharedLocalIndented("        ", all, allUses, varName + "Padding");
                    final String startExpr = start != null ? emitDim(start) : baseAll;
                    final String endExpr = end != null ? emitDim(end) : baseAll;
                    body.append("        ")
                            .append(varName)
                            .append(".setPaddingRelative(")
                            .append(startExpr)
                            .append(", ")
                            .append(baseAll)
                            .append(", ")
                            .append(endExpr)
                            .append(", ")
                            .append(baseAll)
                            .append(");\n");
                } else {
                    final String p =
                            emitSharedLocalIndented("        ", all, 4, varName + "Padding");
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
                }
                return;
            }

            if (all != null && all.sign == SignKind.RUNTIME_DIMEN) {
                final String val =
                        emitLocalIntIndented("        ", varName + "Padding", emitDim(all));
                body.append("        if (").append(val).append(" >= 0) {\n");
                if (relative) {
                    final String startExpr = start != null ? emitDim(start) : val;
                    final String endExpr = end != null ? emitDim(end) : val;
                    body.append("            ")
                            .append(varName)
                            .append(".setPaddingRelative(")
                            .append(startExpr)
                            .append(", ")
                            .append(val)
                            .append(", ")
                            .append(endExpr)
                            .append(", ")
                            .append(val)
                            .append(");\n");
                } else {
                    body.append("            ")
                            .append(varName)
                            .append(".setPadding(")
                            .append(val)
                            .append(", ")
                            .append(val)
                            .append(", ")
                            .append(val)
                            .append(", ")
                            .append(val)
                            .append(");\n");
                }
                final boolean hasFallback =
                        horiz != null
                                || vert != null
                                || start != null
                                || end != null
                                || left != null
                                || top != null
                                || right != null
                                || bottom != null;
                if (hasFallback) {
                    body.append("        } else {\n");
                    emitNonAllPadding(
                            varName,
                            kind,
                            hasStyle,
                            hasBackground,
                            effectiveRtl,
                            horiz,
                            vert,
                            start,
                            end,
                            left,
                            top,
                            right,
                            bottom,
                            "            ");
                }
                body.append("        }\n");
                return;
            }

            emitNonAllPadding(
                    varName,
                    kind,
                    hasStyle,
                    hasBackground,
                    effectiveRtl,
                    horiz,
                    vert,
                    start,
                    end,
                    left,
                    top,
                    right,
                    bottom,
                    "        ");
        }

        private void emitNonAllPadding(
                final String varName,
                final ViewKind kind,
                final boolean hasStyle,
                final boolean hasBackground,
                final Boolean effectiveRtl,
                final DimExpr horiz,
                final DimExpr vert,
                final DimExpr start,
                final DimExpr end,
                final DimExpr left,
                final DimExpr top,
                final DimExpr right,
                final DimExpr bottom,
                final String indent) {
            final boolean relative = start != null || end != null;
            final boolean horizIsRuntime = horiz != null && horiz.sign == SignKind.RUNTIME_DIMEN;
            final boolean vertIsRuntime = vert != null && vert.sign == SignKind.RUNTIME_DIMEN;
            final boolean mayHaveExistingPadding =
                    hasStyle
                            || hasBackground
                            || kind == ViewKind.CUSTOM
                            || kind.defStyleAttr != null;

            if (relative) {
                final String baseHoriz;
                if (horizIsRuntime && (start == null || end == null)) {
                    baseHoriz =
                            emitLocalIntIndented(
                                    indent, varName + "PaddingHorizontal", emitDim(horiz));
                } else if (horiz != null && (start == null || end == null)) {
                    final int horizUses = (start == null ? 1 : 0) + (end == null ? 1 : 0);
                    baseHoriz =
                            emitSharedLocalIndented(
                                    indent, horiz, horizUses, varName + "PaddingHorizontal");
                } else {
                    baseHoriz = null;
                }
                final String baseVert;
                if (vertIsRuntime) {
                    baseVert =
                            emitLocalIntIndented(
                                    indent, varName + "PaddingVertical", emitDim(vert));
                } else if (vert != null) {
                    baseVert =
                            emitSharedLocalIndented(indent, vert, 2, varName + "PaddingVertical");
                } else {
                    baseVert = null;
                }

                final String startExpr;
                if (start != null) {
                    startExpr = emitDim(start);
                } else if (baseHoriz != null) {
                    if (horizIsRuntime) {
                        final String fallback =
                                existingRelativePaddingExpr(
                                        varName, true, mayHaveExistingPadding, effectiveRtl);
                        startExpr =
                                baseHoriz
                                        + " >= 0 ? "
                                        + baseHoriz
                                        + " : "
                                        + parenthesizeIfTernary(fallback);
                    } else {
                        startExpr = baseHoriz;
                    }
                } else {
                    startExpr =
                            existingRelativePaddingExpr(
                                    varName, true, mayHaveExistingPadding, effectiveRtl);
                }

                final String endExpr;
                if (end != null) {
                    endExpr = emitDim(end);
                } else if (baseHoriz != null) {
                    if (horizIsRuntime) {
                        final String fallback =
                                existingRelativePaddingExpr(
                                        varName, false, mayHaveExistingPadding, effectiveRtl);
                        endExpr =
                                baseHoriz
                                        + " >= 0 ? "
                                        + baseHoriz
                                        + " : "
                                        + parenthesizeIfTernary(fallback);
                    } else {
                        endExpr = baseHoriz;
                    }
                } else {
                    endExpr =
                            existingRelativePaddingExpr(
                                    varName, false, mayHaveExistingPadding, effectiveRtl);
                }

                final String topExpr;
                if (baseVert != null) {
                    topExpr =
                            vertIsRuntime
                                    ? baseVert
                                            + " >= 0 ? "
                                            + baseVert
                                            + " : "
                                            + (top != null
                                                    ? emitDim(top)
                                                    : varName + ".getPaddingTop()")
                                    : baseVert;
                } else {
                    topExpr = top != null ? emitDim(top) : varName + ".getPaddingTop()";
                }

                final String bottomExpr;
                if (baseVert != null) {
                    bottomExpr =
                            vertIsRuntime
                                    ? baseVert
                                            + " >= 0 ? "
                                            + baseVert
                                            + " : "
                                            + (bottom != null
                                                    ? emitDim(bottom)
                                                    : varName + ".getPaddingBottom()")
                                    : baseVert;
                } else {
                    bottomExpr = bottom != null ? emitDim(bottom) : varName + ".getPaddingBottom()";
                }

                body.append(indent)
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

            final boolean preserveRelative =
                    hasStyle || kind == ViewKind.CUSTOM || kind.defStyleAttr != null;
            final boolean verticalOnly = horiz == null && left == null && right == null;
            if (verticalOnly) {
                emitVerticalOnlyPadding(
                        varName, preserveRelative, vert, vertIsRuntime, top, bottom, indent);
                return;
            }

            if (horizIsRuntime && left == null && right == null) {
                final String hVar =
                        emitLocalIntIndented(indent, varName + "PaddingHorizontal", emitDim(horiz));
                final String vVar =
                        vertIsRuntime
                                ? emitLocalIntIndented(
                                        indent, varName + "PaddingVertical", emitDim(vert))
                                : (vert != null
                                        ? emitSharedLocalIndented(
                                                indent, vert, 2, varName + "PaddingVertical")
                                        : null);
                final boolean hasVertical = vert != null || top != null || bottom != null;
                body.append(indent).append("if (").append(hVar).append(" >= 0) {\n");
                final String topExpr =
                        vVar != null
                                ? (vertIsRuntime
                                        ? vVar
                                                + " >= 0 ? "
                                                + vVar
                                                + " : "
                                                + (top != null
                                                        ? emitDim(top)
                                                        : varName + ".getPaddingTop()")
                                        : vVar)
                                : (top != null ? emitDim(top) : varName + ".getPaddingTop()");
                final String bottomExpr =
                        vVar != null
                                ? (vertIsRuntime
                                        ? vVar
                                                + " >= 0 ? "
                                                + vVar
                                                + " : "
                                                + (bottom != null
                                                        ? emitDim(bottom)
                                                        : varName + ".getPaddingBottom()")
                                        : vVar)
                                : (bottom != null
                                        ? emitDim(bottom)
                                        : varName + ".getPaddingBottom()");
                body.append(indent)
                        .append("    ")
                        .append(varName)
                        .append(".setPadding(")
                        .append(hVar)
                        .append(", ")
                        .append(topExpr)
                        .append(", ")
                        .append(hVar)
                        .append(", ")
                        .append(bottomExpr)
                        .append(");\n");
                if (hasVertical) {
                    if (vertIsRuntime && top == null && bottom == null) {
                        body.append(indent).append("} else if (").append(vVar).append(" >= 0) {\n");
                        emitVerticalPaddingCall(
                                varName, preserveRelative, vVar, vVar, indent + "    ");
                    } else {
                        body.append(indent).append("} else {\n");
                        emitVerticalPaddingResolved(
                                varName,
                                preserveRelative,
                                vVar,
                                vertIsRuntime,
                                top,
                                bottom,
                                indent + "    ");
                    }
                }
                body.append(indent).append("}\n");
                return;
            }

            final String baseHoriz =
                    horizIsRuntime
                            ? emitLocalIntIndented(
                                    indent, varName + "PaddingHorizontal", emitDim(horiz))
                            : emitSharedLocalIndented(
                                    indent,
                                    horiz,
                                    horiz != null ? 2 : 0,
                                    varName + "PaddingHorizontal");
            final String baseVert =
                    vertIsRuntime
                            ? emitLocalIntIndented(
                                    indent, varName + "PaddingVertical", emitDim(vert))
                            : emitSharedLocalIndented(
                                    indent,
                                    vert,
                                    vert != null ? 2 : 0,
                                    varName + "PaddingVertical");

            final String leftExpr =
                    baseHoriz != null
                            ? (horizIsRuntime
                                    ? baseHoriz
                                            + " >= 0 ? "
                                            + baseHoriz
                                            + " : "
                                            + (left != null
                                                    ? emitDim(left)
                                                    : varName + ".getPaddingLeft()")
                                    : baseHoriz)
                            : (left != null ? emitDim(left) : varName + ".getPaddingLeft()");
            final String rightExpr =
                    baseHoriz != null
                            ? (horizIsRuntime
                                    ? baseHoriz
                                            + " >= 0 ? "
                                            + baseHoriz
                                            + " : "
                                            + (right != null
                                                    ? emitDim(right)
                                                    : varName + ".getPaddingRight()")
                                    : baseHoriz)
                            : (right != null ? emitDim(right) : varName + ".getPaddingRight()");
            final String topExpr =
                    baseVert != null
                            ? (vertIsRuntime
                                    ? baseVert
                                            + " >= 0 ? "
                                            + baseVert
                                            + " : "
                                            + (top != null
                                                    ? emitDim(top)
                                                    : varName + ".getPaddingTop()")
                                    : baseVert)
                            : (top != null ? emitDim(top) : varName + ".getPaddingTop()");
            final String bottomExpr =
                    baseVert != null
                            ? (vertIsRuntime
                                    ? baseVert
                                            + " >= 0 ? "
                                            + baseVert
                                            + " : "
                                            + (bottom != null
                                                    ? emitDim(bottom)
                                                    : varName + ".getPaddingBottom()")
                                    : baseVert)
                            : (bottom != null ? emitDim(bottom) : varName + ".getPaddingBottom()");

            body.append(indent)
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

        private void emitVerticalOnlyPadding(
                final String varName,
                final boolean preserveRelative,
                final DimExpr vert,
                final boolean vertIsRuntime,
                final DimExpr top,
                final DimExpr bottom,
                final String indent) {
            if (vertIsRuntime) {
                final String vVar =
                        emitLocalIntIndented(indent, varName + "PaddingVertical", emitDim(vert));
                if (top == null && bottom == null) {
                    body.append(indent).append("if (").append(vVar).append(" >= 0) {\n");
                    emitVerticalPaddingCall(varName, preserveRelative, vVar, vVar, indent + "    ");
                    body.append(indent).append("}\n");
                    return;
                }
                emitVerticalPaddingResolved(
                        varName, preserveRelative, vVar, true, top, bottom, indent);
                return;
            }
            final String baseVert =
                    emitSharedLocalIndented(
                            indent, vert, vert != null ? 2 : 0, varName + "PaddingVertical");
            emitVerticalPaddingResolved(
                    varName, preserveRelative, baseVert, false, top, bottom, indent);
        }

        private void emitVerticalPaddingResolved(
                final String varName,
                final boolean preserveRelative,
                final String baseVert,
                final boolean vertIsRuntime,
                final DimExpr top,
                final DimExpr bottom,
                final String indent) {
            String topExpr =
                    baseVert != null
                            ? (vertIsRuntime
                                    ? baseVert
                                            + " >= 0 ? "
                                            + baseVert
                                            + " : "
                                            + (top != null
                                                    ? emitDim(top)
                                                    : varName + ".getPaddingTop()")
                                    : baseVert)
                            : (top != null ? emitDim(top) : varName + ".getPaddingTop()");
            String bottomExpr =
                    baseVert != null
                            ? (vertIsRuntime
                                    ? baseVert
                                            + " >= 0 ? "
                                            + baseVert
                                            + " : "
                                            + (bottom != null
                                                    ? emitDim(bottom)
                                                    : varName + ".getPaddingBottom()")
                                    : baseVert)
                            : (bottom != null ? emitDim(bottom) : varName + ".getPaddingBottom()");
            if (preserveRelative) {
                if ((baseVert == null || vertIsRuntime)
                        && (top != null || vertIsRuntime)
                        && (isNonTrivialExpr(topExpr) || topExpr.contains("?"))) {
                    topExpr = emitLocalIntIndented(indent, varName + "PaddingTop", topExpr);
                }
                if ((baseVert == null || vertIsRuntime)
                        && (bottom != null || vertIsRuntime)
                        && (isNonTrivialExpr(bottomExpr) || bottomExpr.contains("?"))) {
                    bottomExpr =
                            emitLocalIntIndented(indent, varName + "PaddingBottom", bottomExpr);
                }
            }
            emitVerticalPaddingCall(varName, preserveRelative, topExpr, bottomExpr, indent);
        }

        private void emitVerticalPaddingCall(
                final String varName,
                final boolean preserveRelative,
                final String topExpr,
                final String bottomExpr,
                final String indent) {
            if (preserveRelative) {
                body.append(indent)
                        .append("if (")
                        .append(varName)
                        .append(".isPaddingRelative()) {\n");
                body.append(indent)
                        .append("    ")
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
                body.append(indent).append("} else {\n");
                body.append(indent)
                        .append("    ")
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
                body.append(indent).append("}\n");
            } else {
                body.append(indent)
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
        }

        private String existingRelativePaddingExpr(
                final String varName,
                final boolean isStart,
                final boolean mayHaveExistingPadding,
                final Boolean effectiveRtl) {
            if (!mayHaveExistingPadding) {
                return varName + (isStart ? ".getPaddingStart()" : ".getPaddingEnd()");
            }
            if (Boolean.TRUE.equals(effectiveRtl)) {
                return varName
                        + ".isPaddingRelative() ? "
                        + varName
                        + (isStart ? ".getPaddingStart() : " : ".getPaddingEnd() : ")
                        + varName
                        + (isStart ? ".getPaddingRight()" : ".getPaddingLeft()");
            }
            if (Boolean.FALSE.equals(effectiveRtl)) {
                return varName
                        + ".isPaddingRelative() ? "
                        + varName
                        + (isStart ? ".getPaddingStart() : " : ".getPaddingEnd() : ")
                        + varName
                        + (isStart ? ".getPaddingLeft()" : ".getPaddingRight()");
            }
            if (isStart) {
                markNeedsExistingPaddingStart();
                return "existingPaddingStart(" + varName + ", context)";
            }
            markNeedsExistingPaddingEnd();
            return "existingPaddingEnd(" + varName + ", context)";
        }

        private static String parenthesizeIfTernary(final String expr) {
            return expr.contains("?") ? "(" + expr + ")" : expr;
        }

        private String emitSharedLocalIndented(
                final String indent, final DimExpr dim, final int uses, final String localName) {
            if (dim == null || uses <= 0) {
                return null;
            }
            final String expr = emitDim(dim);
            if (uses > 1 && isNonTrivialExpr(expr)) {
                return emitLocalIntIndented(indent, localName, expr);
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
            final String themeRef = parseThemeAttrRef(value);
            if (themeRef != null) {
                markNeedsApplyThemeTextColor();
                body.append("        applyThemeTextColor(")
                        .append(varName)
                        .append(", context, ")
                        .append(themeRef)
                        .append(");\n");
                return;
            }
            final String colorRef = parseResourceRef(value, "color", null, null);
            if (colorRef != null) {
                markNeedsApplyTextColor();
                body.append("        applyTextColor(")
                        .append(varName)
                        .append(", context, ")
                        .append(colorRef)
                        .append(");\n");
                return;
            }
            throw invalidValue("android:textColor", value, line);
        }

        private void emitTextSize(
                final String varName,
                final ViewKind kind,
                final String resolvedStyleExpr,
                final StyleRef textAppearanceRef,
                final String rawValue,
                final int line) {
            final String value = rawValue.trim();
            final String themeRef = parseThemeAttrRef(value);
            if (themeRef != null) {
                markNeedsResolveThemeDimenPx();
                imports.add("android.util.TypedValue");
                final String sizeVar = varName + "TextSize";
                body.append("        final int ")
                        .append(sizeVar)
                        .append(" = resolveThemeDimenPx(context, ")
                        .append(themeRef)
                        .append(", -1);\n");
                body.append("        if (").append(sizeVar).append(" >= 0) {\n");
                body.append("            ")
                        .append(varName)
                        .append(".setTextSize(TypedValue.COMPLEX_UNIT_PX, ")
                        .append(sizeVar)
                        .append(");\n");
                if (resolvedStyleExpr != null || kind.defStyleAttr != null) {
                    markNeedsApplyDefaultTextSize();
                    final String defStyleAttr = kind.defStyleAttr != null ? kind.defStyleAttr : "0";
                    final String styleArg = resolvedStyleExpr != null ? resolvedStyleExpr : "0";
                    final String textAppearanceExpr;
                    if (textAppearanceRef == null) {
                        textAppearanceExpr = "-1";
                    } else if (textAppearanceRef.isThemeAttr) {
                        markNeedsResolveThemeResId();
                        textAppearanceExpr =
                                "resolveThemeResId(context, " + textAppearanceRef.code + ")";
                    } else {
                        textAppearanceExpr = textAppearanceRef.code;
                    }
                    body.append("        } else {\n");
                    body.append("            applyDefaultTextSize(")
                            .append(varName)
                            .append(", context, ")
                            .append(defStyleAttr)
                            .append(", ")
                            .append(styleArg)
                            .append(", ")
                            .append(textAppearanceExpr)
                            .append(");\n");
                }
                body.append("        }\n");
                return;
            }
            final String pxExpr = parseDimensionPx(rawValue, "textSize", false, line);
            imports.add("android.util.TypedValue");
            body.append("        ")
                    .append(varName)
                    .append(".setTextSize(TypedValue.COMPLEX_UNIT_PX, ")
                    .append(pxExpr)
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
            return parseDimPx(rawValue, attrName, allowNegative, 0, line);
        }

        private DimExpr parseDimPx(
                final String rawValue,
                final String attrName,
                final boolean allowNegative,
                final int unresolvedThemeDefault,
                final int line) {
            final String value = rawValue.trim();
            final ResourceRef themeRef = parseThemeAttrRefPure(value);
            if (themeRef != null) {
                return new DimExpr(
                        "resolveThemeDimenPx(context, "
                                + themeRef.code
                                + ", "
                                + unresolvedThemeDefault
                                + ")",
                        HelperKind.THEME_DIMEN_PX,
                        themeRef.usesAppR,
                        SignKind.RUNTIME_DIMEN);
            }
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
                final String rawValue, final String attrName, final int line) {
            return parseDimensionFloat(rawValue, attrName, false, line);
        }

        private String parseDimensionFloat(
                final String rawValue,
                final String attrName,
                final boolean allowNegative,
                final int line) {
            final String value = rawValue.trim();
            final String themeRef = parseThemeAttrRef(value);
            if (themeRef != null) {
                markNeedsResolveThemeDimenFloat();
                return "resolveThemeDimenFloat(context, " + themeRef + ")";
            }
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

        private StyleRef parseStyleRef(
                final String rawValue, final String attrName, final int line) {
            final String value = rawValue.trim();
            final String themeRef = parseThemeAttrRef(value);
            if (themeRef != null) {
                return new StyleRef(themeRef, true);
            }
            if (value.startsWith("@style/")) {
                final String normalized = Identifiers.normalizeStyleName(value.substring(7));
                if (normalized == null) {
                    throw invalidValue(attrName, rawValue, line);
                }
                useAppR();
                return new StyleRef("R.style." + normalized, false);
            }
            if (value.startsWith("@android:style/")) {
                final String normalized = Identifiers.normalizeStyleName(value.substring(15));
                if (normalized == null) {
                    throw invalidValue(attrName, rawValue, line);
                }
                return new StyleRef("android.R.style." + normalized, false);
            }
            throw invalidValue(attrName, rawValue, line);
        }

        private String parseThemeAttrRef(final String value) {
            final ResourceRef ref = parseThemeAttrRefPure(value);
            if (ref == null) {
                return null;
            }
            if (ref.usesAppR) {
                useAppR();
            }
            return ref.code;
        }

        private ResourceRef parseThemeAttrRefPure(final String value) {
            final String trimmed = value.trim();
            if (!trimmed.startsWith("?") || trimmed.length() < 2) {
                return null;
            }
            final String rest = trimmed.substring(1);
            final boolean isAndroid = rest.startsWith("android:");
            final String bodyPart = isAndroid ? rest.substring(8) : rest;
            final String attrName;
            final int slash = bodyPart.indexOf('/');
            if (slash >= 0) {
                if (!"attr".equals(bodyPart.substring(0, slash))) {
                    return null;
                }
                attrName = bodyPart.substring(slash + 1);
            } else {
                attrName = bodyPart;
            }
            if (!Identifiers.isValidResourceName(attrName)) {
                return null;
            }
            if (isAndroid) {
                return new ResourceRef("android.R.attr." + attrName, false);
            }
            return new ResourceRef("R.attr." + attrName, true);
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

        private String parseForegroundGravity(final String rawValue, final int line) {
            final String trimmed = rawValue.trim();
            if (trimmed.isEmpty()) {
                throw invalidValue("android:foregroundGravity", rawValue, line);
            }
            final String[] parts = trimmed.split("\\|", -1);
            final Set<String> flags = new LinkedHashSet<>();
            for (final String part : parts) {
                final String token = part.trim();
                final String constant = FOREGROUND_GRAVITY_FLAGS.get(token);
                if (constant == null) {
                    throw invalidValue("android:foregroundGravity", rawValue, line);
                }
                flags.add(constant);
            }
            imports.add("android.view.Gravity");
            return String.join(" | ", flags);
        }

        private String parseInputType(final String rawValue, final int line) {
            final String trimmed = rawValue.trim();
            if (trimmed.isEmpty()) {
                throw invalidValue("android:inputType", rawValue, line);
            }
            final String[] parts = trimmed.split("\\|", -1);
            final Set<String> constants = new LinkedHashSet<>();
            for (final String part : parts) {
                final String token = part.trim();
                final String unsupportedApi = UNSUPPORTED_INPUT_TYPE_FLAGS.get(token);
                if (unsupportedApi != null) {
                    throw LayoutCompilationException.unsupported(
                            sourceName,
                            line,
                            "Unsupported android:inputType flag '"
                                    + token
                                    + "' (requires "
                                    + unsupportedApi
                                    + ").");
                }
                final List<String> flagConsts = INPUT_TYPE_FLAGS.get(token);
                if (flagConsts == null) {
                    throw invalidValue("android:inputType", rawValue, line);
                }
                constants.addAll(flagConsts);
            }
            imports.add("android.text.InputType");
            return String.join(" | ", constants);
        }

        private String parseImeOptions(final String rawValue, final int line) {
            final String trimmed = rawValue.trim();
            if (trimmed.isEmpty()) {
                throw invalidValue("android:imeOptions", rawValue, line);
            }
            final String[] parts = trimmed.split("\\|", -1);
            final Set<String> constants = new LinkedHashSet<>();
            for (final String part : parts) {
                final String token = part.trim();
                if ("flagNoPersonalizedLearning".equals(token)) {
                    throw LayoutCompilationException.unsupported(
                            sourceName,
                            line,
                            "Unsupported android:imeOptions flag 'flagNoPersonalizedLearning'"
                                    + " (requires API 26+).");
                }
                final String constant = IME_OPTIONS_FLAGS.get(token);
                if (constant == null) {
                    throw invalidValue("android:imeOptions", rawValue, line);
                }
                constants.add(constant);
            }
            imports.add("android.view.inputmethod.EditorInfo");
            return String.join(" | ", constants);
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

        private BoolExpr parseBooleanExpr(
                final String rawValue, final String attrName, final int line) {
            if ("true".equals(rawValue)) {
                return new BoolExpr("true", Boolean.TRUE);
            }
            if ("false".equals(rawValue)) {
                return new BoolExpr("false", Boolean.FALSE);
            }
            final String boolRef = parseResourceRef(rawValue, "bool", null, null);
            if (boolRef != null) {
                return new BoolExpr("context.getResources().getBoolean(" + boolRef + ")", null);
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
                if (attr != null) {
                    final BoolExpr boolExpr = parseBooleanExpr(attr.getValue(), key, line);
                    if (boolExpr.literal == null || Boolean.TRUE.equals(boolExpr.literal)) {
                        effective = true;
                    }
                }
            }
            if (attrs.containsKey("layout_alignWithParentIfMissing")) {
                parseBooleanExpr(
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
            if (needsApplyTextDefStyleFallback) {
                appendApplyTextDefStyleFallbackHelper(out);
            }
            if (needsApplyImageButtonDefStyleFallback) {
                appendApplyImageButtonDefStyleFallbackHelper(out);
            }
            if (needsApplyScrollViewDefStyleFallback) {
                appendApplyScrollViewDefStyleFallbackHelper(out);
            }
            if (needsCreateStyledProgressBar) {
                appendCreateStyledProgressBarHelper(out);
            }
            if (needsApplyViewStyleOverrides) {
                appendApplyViewStyleOverridesHelper(out);
            }
            if (needsSameTypedValue) {
                appendSameTypedValueHelper(out);
            }
            if (needsHasStylePadding) {
                appendHasStylePaddingHelper(out);
            }
            if (needsExistingPaddingStart) {
                appendExistingPaddingStartHelper(out);
            }
            if (needsExistingPaddingEnd) {
                appendExistingPaddingEndHelper(out);
            }
            if (needsResolveThemeResId) {
                appendResolveThemeResIdHelper(out);
            }
            if (needsResolveThemeDimenPx) {
                appendResolveThemeDimenPxHelper(out);
            }
            if (needsResolveThemeDimenFloat) {
                appendResolveThemeDimenFloatHelper(out);
            }
            if (needsResolveThemeDrawable) {
                appendResolveThemeDrawableHelper(out);
            }
            if (needsApplyThemeBackground) {
                appendApplyThemeBackgroundHelper(out);
            }
            if (needsApplyThemeTextColor) {
                appendApplyThemeTextColorHelper(out);
            }
            if (needsApplyThemeTextAppearance) {
                appendApplyThemeTextAppearanceHelper(out);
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
            if (needsResolveColorStateList) {
                appendResolveColorStateListHelper(out);
            }
            if (needsResolveThemeColorStateList) {
                appendResolveThemeColorStateListHelper(out);
            }
            if (needsParseColorStateListXml) {
                appendParseColorStateListXmlHelper(out);
            }
            if (needsApplyTextAppearance) {
                appendApplyTextAppearanceHelper(out);
            }
            if (needsApplyDefaultTextSize) {
                appendApplyDefaultTextSizeHelper(out);
            }
            if (needsApplyStyleTextAppearanceOverrides) {
                appendApplyStyleTextAppearanceOverridesHelper(out);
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

        private void appendApplyTextDefStyleFallbackHelper(final StringBuilder out) {
            int nextIdx = 10;
            final int buttonIdx = needsStyledCompoundButton ? nextIdx++ : -1;
            final int minWidthIdx = nextIdx++;
            final int minHeightIdx = nextIdx++;
            final int allCapsIdx = nextIdx++;
            final int fontFamilyIdx = nextIdx++;
            final int animatorIdx = needsStyledButtonAnimator ? nextIdx++ : -1;
            final int breakStrategyIdx = nextIdx++;
            final int hyphenationIdx = nextIdx++;
            final int fontWeightIdx = nextIdx++;

            out.append("\n    private static void applyTextDefStyleFallback(\n");
            out.append("            final TextView view,\n");
            out.append("            final Context context,\n");
            out.append("            final int defStyleAttr,\n");
            out.append("            final int styleResId) {\n");
            out.append("        final Resources.Theme theme = context.getTheme();\n");
            out.append("        if (theme == null) {\n");
            out.append("            return;\n");
            out.append("        }\n");
            out.append("        final TypedValue defStyleTv = new TypedValue();\n");
            out.append(
                    "        if (!theme.resolveAttribute(defStyleAttr, defStyleTv, true)\n"
                            + "                || defStyleTv.resourceId == 0) {\n");
            out.append("            return;\n");
            out.append("        }\n");
            out.append(
                    "        final Resources.Theme scratch ="
                            + " context.getResources().newTheme();\n");
            out.append("        scratch.setTo(theme);\n");
            out.append("        scratch.applyStyle(defStyleTv.resourceId, true);\n");
            out.append("        final int[] attrs;\n");
            out.append("        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {\n");
            out.append("            attrs =\n");
            out.append("                    new int[] {\n");
            appendTextDefStyleBaseAttrs(out);
            out.append("                        android.R.attr.breakStrategy,\n");
            out.append("                        android.R.attr.hyphenationFrequency,\n");
            out.append("                        android.R.attr.textFontWeight,\n");
            out.append("                    };\n");
            out.append("        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {\n");
            out.append("            attrs =\n");
            out.append("                    new int[] {\n");
            appendTextDefStyleBaseAttrs(out);
            out.append("                        android.R.attr.breakStrategy,\n");
            out.append("                        android.R.attr.hyphenationFrequency,\n");
            out.append("                    };\n");
            out.append("        } else {\n");
            out.append("            attrs =\n");
            out.append("                    new int[] {\n");
            appendTextDefStyleBaseAttrs(out);
            out.append("                    };\n");
            out.append("        }\n");
            out.append(
                    "        final TypedArray merged = scratch.obtainStyledAttributes(null, attrs,"
                            + " 0, styleResId);\n");
            out.append("        try {\n");
            out.append(
                    "            final TypedArray base =\n"
                            + "                    context.obtainStyledAttributes(null, attrs, 0,"
                            + " styleResId);\n");
            out.append("            try {\n");
            out.append("                final TypedValue mVal = new TypedValue();\n");
            out.append("                final TypedValue bVal = new TypedValue();\n");
            out.append("                final boolean hasMBg = merged.getValue(6, mVal);\n");
            out.append("                final boolean hasBBg = base.getValue(6, bVal);\n");
            out.append("                if (!sameTypedValue(hasMBg, mVal, hasBBg, bVal)) {\n");
            out.append(
                    "                    final boolean styleHasPadding = hasStylePadding(context,"
                            + " styleResId);\n");
            out.append(
                    "                    final boolean wasRel = styleHasPadding &&"
                            + " view.isPaddingRelative();\n");
            out.append("                    final int p0 =\n");
            out.append("                            styleHasPadding\n");
            out.append(
                    "                                    ? (wasRel ? view.getPaddingStart() :"
                            + " view.getPaddingLeft())\n");
            out.append("                                    : 0;\n");
            out.append(
                    "                    final int pTop = styleHasPadding ? view.getPaddingTop()"
                            + " : 0;\n");
            out.append("                    final int p2 =\n");
            out.append("                            styleHasPadding\n");
            out.append(
                    "                                    ? (wasRel ? view.getPaddingEnd() :"
                            + " view.getPaddingRight())\n");
            out.append("                                    : 0;\n");
            out.append(
                    "                    final int pBottom = styleHasPadding ?"
                            + " view.getPaddingBottom() : 0;\n");
            out.append("                    if (hasMBg) {\n");
            out.append("                        final int bgResId = merged.getResourceId(6, 0);\n");
            out.append("                        view.setBackground(\n");
            out.append(
                    "                                bgResId != 0 ? context.getDrawable(bgResId) :"
                            + " merged.getDrawable(6));\n");
            out.append("                    } else {\n");
            out.append("                        view.setBackground(null);\n");
            out.append("                    }\n");
            out.append("                    if (styleHasPadding) {\n");
            out.append("                        if (wasRel) {\n");
            out.append(
                    "                            view.setPaddingRelative(p0, pTop, p2,"
                            + " pBottom);\n");
            out.append("                        } else {\n");
            out.append("                            view.setPadding(p0, pTop, p2, pBottom);\n");
            out.append("                        }\n");
            out.append("                    }\n");
            out.append("                }\n");
            out.append("                final boolean hasMTa = merged.getValue(0, mVal);\n");
            out.append("                final boolean hasBTa = base.getValue(0, bVal);\n");
            out.append(
                    "                if (!sameTypedValue(hasMTa, mVal, hasBTa, bVal) && hasMTa)"
                            + " {\n");
            out.append("                    final int ap = merged.getResourceId(0, 0);\n");
            out.append("                    if (ap != 0) {\n");
            out.append(
                    "                        final Typeface styleTypeface ="
                            + " view.getTypeface();\n");
            out.append("                        applyTextAppearance(view, context, ap);\n");
            out.append(
                    "                        applyStyleTextAppearanceOverrides(\n"
                            + "                                view, context, styleResId,"
                            + " styleTypeface, true);\n");
            out.append("                    }\n");
            out.append("                }\n");
            out.append("                final boolean hasMSize = merged.getValue(1, mVal);\n");
            out.append("                final boolean hasBSize = base.getValue(1, bVal);\n");
            out.append(
                    "                if (!sameTypedValue(hasMSize, mVal, hasBSize, bVal) &&"
                            + " hasMSize) {\n");
            out.append(
                    "                    final int textSize = merged.getDimensionPixelSize(1,"
                            + " -1);\n");
            out.append("                    if (textSize >= 0) {\n");
            out.append(
                    "                        view.setTextSize(TypedValue.COMPLEX_UNIT_PX,"
                            + " textSize);\n");
            out.append("                    }\n");
            out.append("                }\n");
            out.append(
                            "                final boolean fontChanged =\n"
                                    + "                        !sameTypedValue(\n"
                                    + "                                merged.getValue(")
                    .append(fontFamilyIdx)
                    .append(", mVal),\n")
                    .append("                                mVal,\n")
                    .append("                                base.getValue(")
                    .append(fontFamilyIdx)
                    .append(", bVal),\n")
                    .append("                                bVal)\n")
                    .append("                                || !sameTypedValue(\n")
                    .append("                                        merged.getValue(2, mVal),\n")
                    .append("                                        mVal,\n")
                    .append("                                        base.getValue(2, bVal),\n")
                    .append("                                        bVal)\n")
                    .append("                                || !sameTypedValue(\n")
                    .append("                                        merged.getValue(3, mVal),\n")
                    .append("                                        mVal,\n")
                    .append("                                        base.getValue(3, bVal),\n")
                    .append("                                        bVal)\n")
                    .append(
                            "                                || (Build.VERSION.SDK_INT >="
                                    + " Build.VERSION_CODES.P\n")
                    .append("                                        && attrs.length > ")
                    .append(fontWeightIdx)
                    .append("\n")
                    .append("                                        && !sameTypedValue(\n")
                    .append("                                                merged.getValue(")
                    .append(fontWeightIdx)
                    .append(", mVal),\n")
                    .append("                                                mVal,\n")
                    .append("                                                base.getValue(")
                    .append(fontWeightIdx)
                    .append(", bVal),\n")
                    .append("                                                bVal));\n");
            out.append("                if (fontChanged) {\n");
            out.append("                    final int typefaceIndex = merged.getInt(2, -1);\n");
            out.append("                    final int styleIndex = merged.getInt(3, -1);\n");
            out.append("                    final int fontWeight =\n");
            out.append(
                            "                            Build.VERSION.SDK_INT >="
                                    + " Build.VERSION_CODES.P && attrs.length > ")
                    .append(fontWeightIdx)
                    .append("\n")
                    .append("                                    ? merged.getInt(")
                    .append(fontWeightIdx)
                    .append(", -1)\n")
                    .append("                                    : -1;\n");
            out.append("                    Typeface fontTf = null;\n");
            out.append(
                            "                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O"
                                    + " && merged.hasValue(")
                    .append(fontFamilyIdx)
                    .append(")) {\n");
            out.append("                        try {\n");
            out.append("                            fontTf = merged.getFont(")
                    .append(fontFamilyIdx)
                    .append(");\n");
            out.append(
                    "                        } catch (final UnsupportedOperationException\n"
                            + "                                | Resources.NotFoundException"
                            + " ignored) {\n");
            out.append("                        }\n");
            out.append("                    }\n");
            out.append("                    final String fontFamily =\n");
            out.append("                            fontTf == null ? merged.getString(")
                    .append(fontFamilyIdx)
                    .append(") : null;\n");
            out.append("                    if (fontTf != null || fontFamily != null) {\n");
            out.append("                        final Typeface baseTf =\n");
            out.append("                                fontTf != null\n");
            out.append("                                        ? fontTf\n");
            out.append(
                    "                                        : Typeface.create(fontFamily,"
                            + " Typeface.NORMAL);\n");
            out.append("                        final int resolvedStyle =\n");
            out.append("                                styleIndex >= 0\n");
            out.append("                                        ? styleIndex\n");
            out.append("                                        : (view.getTypeface() != null\n");
            out.append(
                    "                                                ?"
                            + " view.getTypeface().getStyle()\n");
            out.append("                                                : Typeface.NORMAL);\n");
            out.append(
                    "                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P"
                            + " && fontWeight >= 0) {\n");
            out.append("                            view.setTypeface(\n");
            out.append("                                    Typeface.create(\n");
            out.append("                                            baseTf,\n");
            out.append("                                            Math.min(1000, fontWeight),\n");
            out.append(
                    "                                            (resolvedStyle &"
                            + " Typeface.ITALIC) != 0));\n");
            out.append("                        } else {\n");
            out.append("                            view.setTypeface(baseTf, resolvedStyle);\n");
            out.append("                        }\n");
            out.append(
                    "                    } else if (typefaceIndex >= 0 || styleIndex >= 0 ||"
                            + " fontWeight >= 0) {\n");
            out.append("                        final Typeface tfBase;\n");
            out.append("                        if (typefaceIndex == 0) {\n");
            out.append("                            tfBase = null;\n");
            out.append("                        } else if (typefaceIndex == 1) {\n");
            out.append("                            tfBase = Typeface.SANS_SERIF;\n");
            out.append("                        } else if (typefaceIndex == 2) {\n");
            out.append("                            tfBase = Typeface.SERIF;\n");
            out.append("                        } else if (typefaceIndex == 3) {\n");
            out.append("                            tfBase = Typeface.MONOSPACE;\n");
            out.append("                        } else {\n");
            out.append("                            tfBase = view.getTypeface();\n");
            out.append("                        }\n");
            out.append("                        final int resolvedStyle =\n");
            out.append("                                styleIndex >= 0\n");
            out.append("                                        ? styleIndex\n");
            out.append("                                        : (view.getTypeface() != null\n");
            out.append(
                    "                                                ?"
                            + " view.getTypeface().getStyle()\n");
            out.append("                                                : Typeface.NORMAL);\n");
            out.append(
                    "                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P"
                            + " && fontWeight >= 0) {\n");
            out.append("                            view.setTypeface(\n");
            out.append("                                    Typeface.create(\n");
            out.append("                                            tfBase,\n");
            out.append("                                            Math.min(1000, fontWeight),\n");
            out.append(
                    "                                            (resolvedStyle &"
                            + " Typeface.ITALIC) != 0));\n");
            out.append("                        } else if (styleIndex == Typeface.NORMAL) {\n");
            out.append("                            view.setTypeface(\n");
            out.append("                                    typefaceIndex < 0 && tfBase != null\n");
            out.append(
                    "                                            ? Typeface.create(tfBase,"
                            + " Typeface.NORMAL)\n");
            out.append("                                            : tfBase,\n");
            out.append("                                    Typeface.NORMAL);\n");
            out.append("                        } else if (styleIndex >= 0) {\n");
            out.append("                            view.setTypeface(tfBase, styleIndex);\n");
            out.append("                        } else {\n");
            out.append("                            view.setTypeface(tfBase, resolvedStyle);\n");
            out.append("                        }\n");
            out.append("                    }\n");
            out.append("                }\n");
            out.append("                final boolean hasMColor = merged.getValue(4, mVal);\n");
            out.append("                final boolean hasBColor = base.getValue(4, bVal);\n");
            out.append(
                    "                if (!sameTypedValue(hasMColor, mVal, hasBColor, bVal) &&"
                            + " hasMColor) {\n");
            out.append(
                    "                    final ColorStateList textColor ="
                            + " merged.getColorStateList(4);\n");
            out.append("                    if (textColor != null) {\n");
            out.append("                        view.setTextColor(textColor);\n");
            out.append("                    }\n");
            out.append("                }\n");
            out.append("                final boolean hasMAllCaps = merged.getValue(")
                    .append(allCapsIdx)
                    .append(", mVal);\n");
            out.append("                final boolean hasBAllCaps = base.getValue(")
                    .append(allCapsIdx)
                    .append(", bVal);\n");
            out.append(
                    "                if (!sameTypedValue(hasMAllCaps, mVal, hasBAllCaps, bVal) &&"
                            + " hasMAllCaps) {\n");
            out.append("                    view.setAllCaps(merged.getBoolean(")
                    .append(allCapsIdx)
                    .append(", false));\n");
            out.append("                }\n");
            out.append("                final boolean hasMGrav = merged.getValue(5, mVal);\n");
            out.append("                final boolean hasBGrav = base.getValue(5, bVal);\n");
            out.append(
                    "                if (!sameTypedValue(hasMGrav, mVal, hasBGrav, bVal) &&"
                            + " hasMGrav) {\n");
            out.append(
                    "                    view.setGravity(merged.getInt(5, Gravity.TOP |"
                            + " Gravity.START));\n");
            out.append("                }\n");
            out.append("                final boolean hasMFoc = merged.getValue(7, mVal);\n");
            out.append("                final boolean hasBFoc = base.getValue(7, bVal);\n");
            out.append(
                    "                if (!sameTypedValue(hasMFoc, mVal, hasBFoc, bVal) && hasMFoc)"
                            + " {\n");
            out.append("                    view.setFocusable(merged.getBoolean(7, false));\n");
            out.append("                }\n");
            out.append("                final boolean hasMFocTouch = merged.getValue(8, mVal);\n");
            out.append("                final boolean hasBFocTouch = base.getValue(8, bVal);\n");
            out.append(
                    "                if (!sameTypedValue(hasMFocTouch, mVal, hasBFocTouch, bVal)"
                            + " && hasMFocTouch) {\n");
            out.append(
                    "                    view.setFocusableInTouchMode(merged.getBoolean(8,"
                            + " false));\n");
            out.append("                }\n");
            out.append("                final boolean hasMClick = merged.getValue(9, mVal);\n");
            out.append("                final boolean hasBClick = base.getValue(9, bVal);\n");
            out.append(
                    "                if (!sameTypedValue(hasMClick, mVal, hasBClick, bVal) &&"
                            + " hasMClick) {\n");
            out.append("                    view.setClickable(merged.getBoolean(9, false));\n");
            out.append("                }\n");
            if (needsStyledCompoundButton) {
                out.append("                if (view instanceof CompoundButton) {\n");
                out.append("                    final boolean hasMBtn = merged.getValue(")
                        .append(buttonIdx)
                        .append(", mVal);\n");
                out.append("                    final boolean hasBBtn = base.getValue(")
                        .append(buttonIdx)
                        .append(", bVal);\n");
                out.append(
                        "                    if (!sameTypedValue(hasMBtn, mVal, hasBBtn, bVal))"
                                + " {\n");
                out.append("                        if (hasMBtn) {\n");
                out.append("                            final int btnResId = merged.getResourceId(")
                        .append(buttonIdx)
                        .append(", 0);\n");
                out.append(
                        "                            ((CompoundButton) view).setButtonDrawable(\n");
                out.append(
                                "                                    btnResId != 0\n"
                                        + "                                            ?"
                                        + " context.getDrawable(btnResId)\n"
                                        + "                                            :"
                                        + " merged.getDrawable(")
                        .append(buttonIdx)
                        .append("));\n");
                out.append("                        } else {\n");
                out.append(
                        "                            ((CompoundButton)"
                                + " view).setButtonDrawable(null);\n");
                out.append("                        }\n");
                out.append("                    }\n");
                out.append("                }\n");
            }
            out.append("                final boolean hasMMinW = merged.getValue(")
                    .append(minWidthIdx)
                    .append(", mVal);\n");
            out.append("                final boolean hasBMinW = base.getValue(")
                    .append(minWidthIdx)
                    .append(", bVal);\n");
            out.append(
                    "                if (!sameTypedValue(hasMMinW, mVal, hasBMinW, bVal) &&"
                            + " hasMMinW) {\n");
            out.append("                    final int minW = merged.getDimensionPixelSize(")
                    .append(minWidthIdx)
                    .append(", -1);\n");
            out.append("                    if (minW >= 0) {\n");
            out.append("                        view.setMinimumWidth(minW);\n");
            out.append("                        view.setMinWidth(minW);\n");
            out.append("                    }\n");
            out.append("                }\n");
            out.append("                final boolean hasMMinH = merged.getValue(")
                    .append(minHeightIdx)
                    .append(", mVal);\n");
            out.append("                final boolean hasBMinH = base.getValue(")
                    .append(minHeightIdx)
                    .append(", bVal);\n");
            out.append(
                    "                if (!sameTypedValue(hasMMinH, mVal, hasBMinH, bVal) &&"
                            + " hasMMinH) {\n");
            out.append("                    final int minH = merged.getDimensionPixelSize(")
                    .append(minHeightIdx)
                    .append(", -1);\n");
            out.append("                    if (minH >= 0) {\n");
            out.append("                        view.setMinimumHeight(minH);\n");
            out.append("                        view.setMinHeight(minH);\n");
            out.append("                    }\n");
            out.append("                }\n");
            if (needsStyledButtonAnimator) {
                out.append("                final boolean hasMAnim = merged.getValue(")
                        .append(animatorIdx)
                        .append(", mVal);\n");
                out.append("                final boolean hasBAnim = base.getValue(")
                        .append(animatorIdx)
                        .append(", bVal);\n");
                out.append(
                        "                if (!sameTypedValue(hasMAnim, mVal, hasBAnim, bVal))"
                                + " {\n");
                out.append(
                                "                    final int animRes = hasMAnim ?"
                                        + " merged.getResourceId(")
                        .append(animatorIdx)
                        .append(", 0) : 0;\n");
                out.append("                    view.setStateListAnimator(\n");
                out.append(
                        "                            animRes != 0\n"
                                + "                                    ?"
                                + " AnimatorInflater.loadStateListAnimator(context, animRes)\n"
                                + "                                    : null);\n");
                out.append("                }\n");
            }
            out.append(
                            "                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&"
                                    + " attrs.length > ")
                    .append(breakStrategyIdx)
                    .append(") {\n");
            out.append("                    final boolean hasMBreak = merged.getValue(")
                    .append(breakStrategyIdx)
                    .append(", mVal);\n");
            out.append("                    final boolean hasBBreak = base.getValue(")
                    .append(breakStrategyIdx)
                    .append(", bVal);\n");
            out.append(
                    "                    if (!sameTypedValue(hasMBreak, mVal, hasBBreak, bVal) &&"
                            + " hasMBreak) {\n");
            out.append("                        view.setBreakStrategy(merged.getInt(")
                    .append(breakStrategyIdx)
                    .append(", 0));\n");
            out.append("                    }\n");
            out.append("                    final boolean hasMHyphen = merged.getValue(")
                    .append(hyphenationIdx)
                    .append(", mVal);\n");
            out.append("                    final boolean hasBHyphen = base.getValue(")
                    .append(hyphenationIdx)
                    .append(", bVal);\n");
            out.append(
                    "                    if (!sameTypedValue(hasMHyphen, mVal, hasBHyphen, bVal)"
                            + " && hasMHyphen) {\n");
            out.append("                        view.setHyphenationFrequency(merged.getInt(")
                    .append(hyphenationIdx)
                    .append(", 0));\n");
            out.append("                    }\n");
            out.append("                }\n");
            out.append("            } finally {\n");
            out.append("                base.recycle();\n");
            out.append("            }\n");
            out.append("        } finally {\n");
            out.append("            merged.recycle();\n");
            out.append("        }\n");
            out.append("    }\n");
        }

        private void appendTextDefStyleBaseAttrs(final StringBuilder out) {
            out.append("                        android.R.attr.textAppearance,\n");
            out.append("                        android.R.attr.textSize,\n");
            out.append("                        android.R.attr.typeface,\n");
            out.append("                        android.R.attr.textStyle,\n");
            out.append("                        android.R.attr.textColor,\n");
            out.append("                        android.R.attr.gravity,\n");
            out.append("                        android.R.attr.background,\n");
            out.append("                        android.R.attr.focusable,\n");
            out.append("                        android.R.attr.focusableInTouchMode,\n");
            out.append("                        android.R.attr.clickable,\n");
            if (needsStyledCompoundButton) {
                out.append("                        android.R.attr.button,\n");
            }
            out.append("                        android.R.attr.minWidth,\n");
            out.append("                        android.R.attr.minHeight,\n");
            out.append("                        android.R.attr.textAllCaps,\n");
            out.append("                        android.R.attr.fontFamily,\n");
            if (needsStyledButtonAnimator) {
                out.append("                        android.R.attr.stateListAnimator,\n");
            }
        }

        private void appendApplyImageButtonDefStyleFallbackHelper(final StringBuilder out) {
            out.append("\n    private static void applyImageButtonDefStyleFallback(\n");
            out.append("            final ImageButton view,\n");
            out.append("            final Context context,\n");
            out.append("            final int defStyleAttr,\n");
            out.append("            final int styleResId) {\n");
            out.append("        final Resources.Theme theme = context.getTheme();\n");
            out.append("        if (theme == null) {\n");
            out.append("            return;\n");
            out.append("        }\n");
            out.append("        final TypedValue defStyleTv = new TypedValue();\n");
            out.append(
                    "        if (!theme.resolveAttribute(defStyleAttr, defStyleTv, true)\n"
                            + "                || defStyleTv.resourceId == 0) {\n");
            out.append("            return;\n");
            out.append("        }\n");
            out.append(
                    "        final Resources.Theme scratch ="
                            + " context.getResources().newTheme();\n");
            out.append("        scratch.setTo(theme);\n");
            out.append("        scratch.applyStyle(defStyleTv.resourceId, true);\n");
            out.append("        final int[] attrs = {\n");
            out.append("            android.R.attr.background,\n");
            out.append("            android.R.attr.focusable,\n");
            out.append("            android.R.attr.clickable,\n");
            out.append("            android.R.attr.scaleType,\n");
            out.append("            android.R.attr.minWidth,\n");
            out.append("            android.R.attr.minHeight,\n");
            out.append("            android.R.attr.stateListAnimator,\n");
            out.append("        };\n");
            out.append(
                    "        final TypedArray merged = scratch.obtainStyledAttributes(null, attrs,"
                            + " 0, styleResId);\n");
            out.append("        try {\n");
            out.append(
                    "            final TypedArray base =\n"
                            + "                    context.obtainStyledAttributes(null, attrs, 0,"
                            + " styleResId);\n");
            out.append("            try {\n");
            out.append("                final TypedValue mVal = new TypedValue();\n");
            out.append("                final TypedValue bVal = new TypedValue();\n");
            out.append("                final boolean hasMBg = merged.getValue(0, mVal);\n");
            out.append("                final boolean hasBBg = base.getValue(0, bVal);\n");
            out.append("                if (!sameTypedValue(hasMBg, mVal, hasBBg, bVal)) {\n");
            out.append(
                    "                    final boolean styleHasPadding = hasStylePadding(context,"
                            + " styleResId);\n");
            out.append(
                    "                    final boolean wasRel = styleHasPadding &&"
                            + " view.isPaddingRelative();\n");
            out.append("                    final int p0 =\n");
            out.append("                            styleHasPadding\n");
            out.append(
                    "                                    ? (wasRel ? view.getPaddingStart() :"
                            + " view.getPaddingLeft())\n");
            out.append("                                    : 0;\n");
            out.append(
                    "                    final int pTop = styleHasPadding ? view.getPaddingTop()"
                            + " : 0;\n");
            out.append("                    final int p2 =\n");
            out.append("                            styleHasPadding\n");
            out.append(
                    "                                    ? (wasRel ? view.getPaddingEnd() :"
                            + " view.getPaddingRight())\n");
            out.append("                                    : 0;\n");
            out.append(
                    "                    final int pBottom = styleHasPadding ?"
                            + " view.getPaddingBottom() : 0;\n");
            out.append("                    if (hasMBg) {\n");
            out.append("                        final int bgResId = merged.getResourceId(0, 0);\n");
            out.append("                        view.setBackground(\n");
            out.append(
                    "                                bgResId != 0 ? context.getDrawable(bgResId) :"
                            + " merged.getDrawable(0));\n");
            out.append("                    } else {\n");
            out.append("                        view.setBackground(null);\n");
            out.append("                    }\n");
            out.append("                    if (styleHasPadding) {\n");
            out.append("                        if (wasRel) {\n");
            out.append(
                    "                            view.setPaddingRelative(p0, pTop, p2,"
                            + " pBottom);\n");
            out.append("                        } else {\n");
            out.append("                            view.setPadding(p0, pTop, p2, pBottom);\n");
            out.append("                        }\n");
            out.append("                    }\n");
            out.append("                }\n");
            out.append("                final boolean hasMFoc = merged.getValue(1, mVal);\n");
            out.append("                final boolean hasBFoc = base.getValue(1, bVal);\n");
            out.append(
                    "                if (!sameTypedValue(hasMFoc, mVal, hasBFoc, bVal) && hasMFoc)"
                            + " {\n");
            out.append("                    view.setFocusable(merged.getBoolean(1, false));\n");
            out.append("                }\n");
            out.append("                final boolean hasMClick = merged.getValue(2, mVal);\n");
            out.append("                final boolean hasBClick = base.getValue(2, bVal);\n");
            out.append(
                    "                if (!sameTypedValue(hasMClick, mVal, hasBClick, bVal) &&"
                            + " hasMClick) {\n");
            out.append("                    view.setClickable(merged.getBoolean(2, false));\n");
            out.append("                }\n");
            out.append("                final boolean hasMScale = merged.getValue(3, mVal);\n");
            out.append("                final boolean hasBScale = base.getValue(3, bVal);\n");
            out.append(
                    "                if (!sameTypedValue(hasMScale, mVal, hasBScale, bVal) &&"
                            + " hasMScale) {\n");
            out.append("                    final int scaleIdx = merged.getInt(3, -1);\n");
            out.append("                    final ImageView.ScaleType[] scaleTypes = {\n");
            out.append("                        ImageView.ScaleType.MATRIX,\n");
            out.append("                        ImageView.ScaleType.FIT_XY,\n");
            out.append("                        ImageView.ScaleType.FIT_START,\n");
            out.append("                        ImageView.ScaleType.FIT_CENTER,\n");
            out.append("                        ImageView.ScaleType.FIT_END,\n");
            out.append("                        ImageView.ScaleType.CENTER,\n");
            out.append("                        ImageView.ScaleType.CENTER_CROP,\n");
            out.append("                        ImageView.ScaleType.CENTER_INSIDE,\n");
            out.append("                    };\n");
            out.append(
                    "                    if (scaleIdx >= 0 && scaleIdx < scaleTypes.length) {\n");
            out.append("                        view.setScaleType(scaleTypes[scaleIdx]);\n");
            out.append("                    }\n");
            out.append("                }\n");
            out.append("                final boolean hasMMinW = merged.getValue(4, mVal);\n");
            out.append("                final boolean hasBMinW = base.getValue(4, bVal);\n");
            out.append(
                    "                if (!sameTypedValue(hasMMinW, mVal, hasBMinW, bVal) &&"
                            + " hasMMinW) {\n");
            out.append(
                    "                    final int minW = merged.getDimensionPixelSize(4, -1);\n");
            out.append("                    if (minW >= 0) {\n");
            out.append("                        view.setMinimumWidth(minW);\n");
            out.append("                    }\n");
            out.append("                }\n");
            out.append("                final boolean hasMMinH = merged.getValue(5, mVal);\n");
            out.append("                final boolean hasBMinH = base.getValue(5, bVal);\n");
            out.append(
                    "                if (!sameTypedValue(hasMMinH, mVal, hasBMinH, bVal) &&"
                            + " hasMMinH) {\n");
            out.append(
                    "                    final int minH = merged.getDimensionPixelSize(5, -1);\n");
            out.append("                    if (minH >= 0) {\n");
            out.append("                        view.setMinimumHeight(minH);\n");
            out.append("                    }\n");
            out.append("                }\n");
            out.append("                final boolean hasMAnim = merged.getValue(6, mVal);\n");
            out.append("                final boolean hasBAnim = base.getValue(6, bVal);\n");
            out.append("                if (!sameTypedValue(hasMAnim, mVal, hasBAnim, bVal)) {\n");
            out.append(
                    "                    final int animRes = hasMAnim ? merged.getResourceId(6, 0)"
                            + " : 0;\n");
            out.append("                    view.setStateListAnimator(\n");
            out.append(
                    "                            animRes != 0\n"
                            + "                                    ?"
                            + " AnimatorInflater.loadStateListAnimator(context, animRes)\n"
                            + "                                    : null);\n");
            out.append("                }\n");
            out.append("            } finally {\n");
            out.append("                base.recycle();\n");
            out.append("            }\n");
            out.append("        } finally {\n");
            out.append("            merged.recycle();\n");
            out.append("        }\n");
            out.append("    }\n");
        }

        private void appendApplyScrollViewDefStyleFallbackHelper(final StringBuilder out) {
            out.append("\n    private static void applyScrollViewDefStyleFallback(\n");
            out.append("            final View view,\n");
            out.append("            final Context context,\n");
            out.append("            final int defStyleAttr,\n");
            out.append("            final int styleResId) {\n");
            out.append("        final Resources.Theme theme = context.getTheme();\n");
            out.append("        if (theme == null) {\n");
            out.append("            return;\n");
            out.append("        }\n");
            out.append("        final TypedValue defStyleTv = new TypedValue();\n");
            out.append(
                    "        if (!theme.resolveAttribute(defStyleAttr, defStyleTv, true)\n"
                            + "                || defStyleTv.resourceId == 0) {\n");
            out.append("            return;\n");
            out.append("        }\n");
            out.append(
                    "        final Resources.Theme scratch ="
                            + " context.getResources().newTheme();\n");
            out.append("        scratch.setTo(theme);\n");
            out.append("        scratch.applyStyle(defStyleTv.resourceId, true);\n");
            out.append("        final int[] attrs = {\n");
            out.append("            android.R.attr.background,\n");
            out.append("            android.R.attr.scrollbars,\n");
            out.append("        };\n");
            out.append(
                    "        final TypedArray merged = scratch.obtainStyledAttributes(null, attrs,"
                            + " 0, styleResId);\n");
            out.append("        try {\n");
            out.append(
                    "            final TypedArray base =\n"
                            + "                    context.obtainStyledAttributes(null, attrs, 0,"
                            + " styleResId);\n");
            out.append("            try {\n");
            out.append("                final TypedValue mVal = new TypedValue();\n");
            out.append("                final TypedValue bVal = new TypedValue();\n");
            out.append("                final boolean hasMBg = merged.getValue(0, mVal);\n");
            out.append("                final boolean hasBBg = base.getValue(0, bVal);\n");
            out.append("                if (!sameTypedValue(hasMBg, mVal, hasBBg, bVal)) {\n");
            out.append(
                    "                    final boolean styleHasPadding = hasStylePadding(context,"
                            + " styleResId);\n");
            out.append(
                    "                    final boolean wasRel = styleHasPadding &&"
                            + " view.isPaddingRelative();\n");
            out.append("                    final int p0 =\n");
            out.append("                            styleHasPadding\n");
            out.append(
                    "                                    ? (wasRel ? view.getPaddingStart() :"
                            + " view.getPaddingLeft())\n");
            out.append("                                    : 0;\n");
            out.append(
                    "                    final int pTop = styleHasPadding ? view.getPaddingTop()"
                            + " : 0;\n");
            out.append("                    final int p2 =\n");
            out.append("                            styleHasPadding\n");
            out.append(
                    "                                    ? (wasRel ? view.getPaddingEnd() :"
                            + " view.getPaddingRight())\n");
            out.append("                                    : 0;\n");
            out.append(
                    "                    final int pBottom = styleHasPadding ?"
                            + " view.getPaddingBottom() : 0;\n");
            out.append("                    if (hasMBg) {\n");
            out.append("                        final int bgResId = merged.getResourceId(0, 0);\n");
            out.append("                        view.setBackground(\n");
            out.append(
                    "                                bgResId != 0 ? context.getDrawable(bgResId) :"
                            + " merged.getDrawable(0));\n");
            out.append("                    } else {\n");
            out.append("                        view.setBackground(null);\n");
            out.append("                    }\n");
            out.append("                    if (styleHasPadding) {\n");
            out.append("                        if (wasRel) {\n");
            out.append(
                    "                            view.setPaddingRelative(p0, pTop, p2,"
                            + " pBottom);\n");
            out.append("                        } else {\n");
            out.append("                            view.setPadding(p0, pTop, p2, pBottom);\n");
            out.append("                        }\n");
            out.append("                    }\n");
            out.append("                }\n");
            out.append("                final boolean hasMBars = merged.getValue(1, mVal);\n");
            out.append("                final boolean hasBBars = base.getValue(1, bVal);\n");
            out.append(
                    "                if (!sameTypedValue(hasMBars, mVal, hasBBars, bVal) &&"
                            + " hasMBars) {\n");
            out.append("                    final int scrollbars = merged.getInt(1, 0);\n");
            out.append(
                    "                    view.setHorizontalScrollBarEnabled((scrollbars &"
                            + " 0x00000100) != 0);\n");
            out.append(
                    "                    view.setVerticalScrollBarEnabled((scrollbars &"
                            + " 0x00000200) != 0);\n");
            out.append("                }\n");
            out.append("            } finally {\n");
            out.append("                base.recycle();\n");
            out.append("            }\n");
            out.append("        } finally {\n");
            out.append("            merged.recycle();\n");
            out.append("        }\n");
            out.append("    }\n");
        }

        private void appendCreateStyledProgressBarHelper(final StringBuilder out) {
            out.append("\n    private static ProgressBar createStyledProgressBar(\n");
            out.append("            final Context context, final int styleResId) {\n");
            out.append("        final int[] coreAttrs = {\n");
            out.append("            android.R.attr.indeterminateOnly,\n");
            out.append("            android.R.attr.indeterminateDrawable,\n");
            out.append("            android.R.attr.progressDrawable,\n");
            out.append("        };\n");
            out.append("        final boolean hasCoreStyle;\n");
            out.append(
                    "        final TypedArray ta = context.obtainStyledAttributes(styleResId,"
                            + " coreAttrs);\n");
            out.append("        try {\n");
            out.append(
                    "            hasCoreStyle = ta.hasValue(0) || ta.hasValue(1) ||"
                            + " ta.hasValue(2);\n");
            out.append("        } finally {\n");
            out.append("            ta.recycle();\n");
            out.append("        }\n");
            out.append("        if (hasCoreStyle) {\n");
            out.append("            return new ProgressBar(context, null, 0, styleResId);\n");
            out.append("        }\n");
            out.append(
                    "        final ProgressBar view =\n"
                            + "                new ProgressBar(context, null,"
                            + " android.R.attr.progressBarStyle, 0);\n");
            out.append("        applyViewStyleOverrides(view, context, styleResId);\n");
            out.append("        return view;\n");
            out.append("    }\n");
        }

        private void appendApplyViewStyleOverridesHelper(final StringBuilder out) {
            out.append("\n    private static void applyViewStyleOverrides(\n");
            out.append(
                    "            final View view, final Context context, final int styleResId)"
                            + " {\n");
            out.append("        final int[] attrs;\n");
            out.append("        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {\n");
            out.append("            attrs =\n");
            out.append("                    new int[] {\n");
            out.append("                        android.R.attr.background,\n");
            out.append("                        android.R.attr.padding,\n");
            out.append("                        android.R.attr.paddingLeft,\n");
            out.append("                        android.R.attr.paddingTop,\n");
            out.append("                        android.R.attr.paddingRight,\n");
            out.append("                        android.R.attr.paddingBottom,\n");
            out.append("                        android.R.attr.paddingStart,\n");
            out.append("                        android.R.attr.paddingEnd,\n");
            out.append("                        android.R.attr.paddingHorizontal,\n");
            out.append("                        android.R.attr.paddingVertical,\n");
            out.append("                    };\n");
            out.append("        } else {\n");
            out.append("            attrs =\n");
            out.append("                    new int[] {\n");
            out.append("                        android.R.attr.background,\n");
            out.append("                        android.R.attr.padding,\n");
            out.append("                        android.R.attr.paddingLeft,\n");
            out.append("                        android.R.attr.paddingTop,\n");
            out.append("                        android.R.attr.paddingRight,\n");
            out.append("                        android.R.attr.paddingBottom,\n");
            out.append("                        android.R.attr.paddingStart,\n");
            out.append("                        android.R.attr.paddingEnd,\n");
            out.append("                    };\n");
            out.append("        }\n");
            out.append(
                    "        final TypedArray ta = context.obtainStyledAttributes(styleResId,"
                            + " attrs);\n");
            out.append("        try {\n");
            out.append("            if (ta.hasValue(0)) {\n");
            out.append("                final int bgResId = ta.getResourceId(0, 0);\n");
            out.append("                view.setBackground(\n");
            out.append(
                    "                        bgResId != 0 ? context.getDrawable(bgResId) :"
                            + " ta.getDrawable(0));\n");
            out.append("            }\n");
            out.append("            final int padding = ta.getDimensionPixelSize(1, -1);\n");
            out.append("            final int start = ta.getDimensionPixelSize(6, -1);\n");
            out.append("            final int end = ta.getDimensionPixelSize(7, -1);\n");
            out.append(
                    "            final int horiz = attrs.length > 8 ?"
                            + " ta.getDimensionPixelSize(8, -1) : -1;\n");
            out.append(
                    "            final int vert = attrs.length > 9 ?"
                            + " ta.getDimensionPixelSize(9, -1) : -1;\n");
            out.append("            final int left = ta.getDimensionPixelSize(2, -1);\n");
            out.append("            final int top = ta.getDimensionPixelSize(3, -1);\n");
            out.append("            final int right = ta.getDimensionPixelSize(4, -1);\n");
            out.append("            final int bottom = ta.getDimensionPixelSize(5, -1);\n");
            out.append("            if (start >= 0 || end >= 0) {\n");
            out.append("                final int pStart =\n");
            out.append("                        start >= 0\n");
            out.append("                                ? start\n");
            out.append("                                : (padding >= 0\n");
            out.append("                                        ? padding\n");
            out.append("                                        : (horiz >= 0\n");
            out.append("                                                ? horiz\n");
            out.append(
                    "                                                :"
                            + " existingPaddingStart(view, context)));\n");
            out.append("                final int pEnd =\n");
            out.append("                        end >= 0\n");
            out.append("                                ? end\n");
            out.append("                                : (padding >= 0\n");
            out.append("                                        ? padding\n");
            out.append("                                        : (horiz >= 0\n");
            out.append("                                                ? horiz\n");
            out.append(
                    "                                                :"
                            + " existingPaddingEnd(view, context)));\n");
            out.append("                final int pTop =\n");
            out.append("                        padding >= 0\n");
            out.append("                                ? padding\n");
            out.append("                                : (vert >= 0\n");
            out.append("                                        ? vert\n");
            out.append(
                    "                                        : (top >= 0 ? top :"
                            + " view.getPaddingTop()));\n");
            out.append("                final int pBottom =\n");
            out.append("                        padding >= 0\n");
            out.append("                                ? padding\n");
            out.append("                                : (vert >= 0\n");
            out.append("                                        ? vert\n");
            out.append(
                    "                                        : (bottom >= 0 ? bottom :"
                            + " view.getPaddingBottom()));\n");
            out.append("                view.setPaddingRelative(pStart, pTop, pEnd, pBottom);\n");
            out.append("            } else if (padding >= 0) {\n");
            out.append("                view.setPadding(padding, padding, padding, padding);\n");
            out.append(
                    "            } else if (horiz >= 0 || left >= 0 || right >= 0 || vert >= 0 ||"
                            + " top >= 0 || bottom >= 0) {\n");
            out.append(
                    "                final int pTop = vert >= 0 ? vert : (top >= 0 ? top :"
                            + " view.getPaddingTop());\n");
            out.append(
                    "                final int pBottom =\n"
                            + "                        vert >= 0 ? vert : (bottom >= 0 ? bottom :"
                            + " view.getPaddingBottom());\n");
            out.append(
                    "                if (horiz < 0 && left < 0 && right < 0 &&"
                            + " view.isPaddingRelative()) {\n");
            out.append(
                    "                    view.setPaddingRelative(\n"
                            + "                            view.getPaddingStart(), pTop,"
                            + " view.getPaddingEnd(), pBottom);\n");
            out.append("                } else {\n");
            out.append(
                    "                    final int pLeft =\n"
                            + "                            horiz >= 0 ? horiz : (left >= 0 ? left"
                            + " : view.getPaddingLeft());\n");
            out.append(
                    "                    final int pRight =\n"
                            + "                            horiz >= 0 ? horiz : (right >= 0 ?"
                            + " right : view.getPaddingRight());\n");
            out.append("                    view.setPadding(pLeft, pTop, pRight, pBottom);\n");
            out.append("                }\n");
            out.append("            }\n");
            out.append("        } finally {\n");
            out.append("            ta.recycle();\n");
            out.append("        }\n");
            out.append("    }\n");
        }

        private void appendSameTypedValueHelper(final StringBuilder out) {
            out.append("\n    private static boolean sameTypedValue(\n");
            out.append(
                    "            final boolean hasA,\n"
                            + "            final TypedValue a,\n"
                            + "            final boolean hasB,\n"
                            + "            final TypedValue b) {\n");
            out.append("        if (hasA != hasB) {\n");
            out.append("            return false;\n");
            out.append("        }\n");
            out.append("        if (!hasA) {\n");
            out.append("            return true;\n");
            out.append("        }\n");
            out.append("        if (a.type != b.type || a.resourceId != b.resourceId) {\n");
            out.append("            return false;\n");
            out.append("        }\n");
            out.append("        if (a.type == TypedValue.TYPE_STRING) {\n");
            out.append(
                    "            final String sa = a.string != null ? a.string.toString() :"
                            + " null;\n");
            out.append(
                    "            final String sb = b.string != null ? b.string.toString() :"
                            + " null;\n");
            out.append("            return Objects.equals(sa, sb);\n");
            out.append("        }\n");
            out.append("        return a.data == b.data;\n");
            out.append("    }\n");
        }

        private void appendHasStylePaddingHelper(final StringBuilder out) {
            out.append("\n    private static boolean hasStylePadding(\n");
            out.append("            final Context context, final int styleResId) {\n");
            out.append("        final int[] attrs;\n");
            out.append("        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {\n");
            out.append("            attrs =\n");
            out.append("                    new int[] {\n");
            out.append("                        android.R.attr.padding,\n");
            out.append("                        android.R.attr.paddingLeft,\n");
            out.append("                        android.R.attr.paddingTop,\n");
            out.append("                        android.R.attr.paddingRight,\n");
            out.append("                        android.R.attr.paddingBottom,\n");
            out.append("                        android.R.attr.paddingStart,\n");
            out.append("                        android.R.attr.paddingEnd,\n");
            out.append("                        android.R.attr.paddingHorizontal,\n");
            out.append("                        android.R.attr.paddingVertical,\n");
            out.append("                    };\n");
            out.append("        } else {\n");
            out.append("            attrs =\n");
            out.append("                    new int[] {\n");
            out.append("                        android.R.attr.padding,\n");
            out.append("                        android.R.attr.paddingLeft,\n");
            out.append("                        android.R.attr.paddingTop,\n");
            out.append("                        android.R.attr.paddingRight,\n");
            out.append("                        android.R.attr.paddingBottom,\n");
            out.append("                        android.R.attr.paddingStart,\n");
            out.append("                        android.R.attr.paddingEnd,\n");
            out.append("                    };\n");
            out.append("        }\n");
            out.append(
                    "        final TypedArray ta = context.obtainStyledAttributes(styleResId,"
                            + " attrs);\n");
            out.append("        try {\n");
            out.append("            for (int i = 0; i < attrs.length; i++) {\n");
            out.append("                if (ta.hasValue(i)) {\n");
            out.append("                    return true;\n");
            out.append("                }\n");
            out.append("            }\n");
            out.append("            return false;\n");
            out.append("        } finally {\n");
            out.append("            ta.recycle();\n");
            out.append("        }\n");
            out.append("    }\n");
        }

        private void appendExistingPaddingStartHelper(final StringBuilder out) {
            out.append("\n    private static int existingPaddingStart(\n");
            out.append("            final View view, final Context context) {\n");
            out.append("        if (view.isPaddingRelative()) {\n");
            out.append("            return view.getPaddingStart();\n");
            out.append("        }\n");
            out.append(
                    "        return"
                            + " context.getResources().getConfiguration().getLayoutDirection()\n"
                            + "                        == View.LAYOUT_DIRECTION_RTL\n"
                            + "                ? view.getPaddingRight()\n"
                            + "                : view.getPaddingLeft();\n");
            out.append("    }\n");
        }

        private void appendExistingPaddingEndHelper(final StringBuilder out) {
            out.append("\n    private static int existingPaddingEnd(\n");
            out.append("            final View view, final Context context) {\n");
            out.append("        if (view.isPaddingRelative()) {\n");
            out.append("            return view.getPaddingEnd();\n");
            out.append("        }\n");
            out.append(
                    "        return"
                            + " context.getResources().getConfiguration().getLayoutDirection()\n"
                            + "                        == View.LAYOUT_DIRECTION_RTL\n"
                            + "                ? view.getPaddingLeft()\n"
                            + "                : view.getPaddingRight();\n");
            out.append("    }\n");
        }

        private void appendResolveThemeResIdHelper(final StringBuilder out) {
            out.append("\n    private static int resolveThemeResId(\n");
            out.append("            final Context context, final int attrResId) {\n");
            out.append("        final TypedValue tv = new TypedValue();\n");
            out.append("        if (context.getTheme() != null\n");
            out.append(
                    "                && context.getTheme().resolveAttribute(attrResId, tv, true))"
                            + " {\n");
            out.append("            return tv.resourceId;\n");
            out.append("        }\n");
            out.append("        return 0;\n");
            out.append("    }\n");
        }

        private void appendResolveThemeDimenPxHelper(final StringBuilder out) {
            out.append("\n    private static int resolveThemeDimenPx(\n");
            out.append(
                    "            final Context context, final int attrResId, final int"
                            + " defaultValue) {\n");
            out.append("        final TypedValue tv = new TypedValue();\n");
            out.append("        if (context.getTheme() != null\n");
            out.append(
                    "                && context.getTheme().resolveAttribute(attrResId, tv,"
                            + " true)\n");
            out.append("                && tv.type == TypedValue.TYPE_DIMENSION) {\n");
            out.append("            return TypedValue.complexToDimensionPixelSize(\n");
            out.append(
                    "                    tv.data, context.getResources().getDisplayMetrics());\n");
            out.append("        }\n");
            out.append("        return defaultValue;\n");
            out.append("    }\n");
        }

        private void appendResolveThemeDimenFloatHelper(final StringBuilder out) {
            out.append("\n    private static float resolveThemeDimenFloat(\n");
            out.append("            final Context context, final int attrResId) {\n");
            out.append("        final TypedValue tv = new TypedValue();\n");
            out.append("        if (context.getTheme() != null\n");
            out.append(
                    "                && context.getTheme().resolveAttribute(attrResId, tv,"
                            + " true)\n");
            out.append("                && tv.type == TypedValue.TYPE_DIMENSION) {\n");
            out.append("            return TypedValue.complexToDimension(\n");
            out.append(
                    "                    tv.data, context.getResources().getDisplayMetrics());\n");
            out.append("        }\n");
            out.append("        return 0f;\n");
            out.append("    }\n");
        }

        private void appendResolveThemeDrawableHelper(final StringBuilder out) {
            out.append("\n    private static Drawable resolveThemeDrawable(\n");
            out.append("            final Context context, final int attrResId) {\n");
            out.append("        final TypedValue tv = new TypedValue();\n");
            out.append("        if (context.getTheme() != null\n");
            out.append(
                    "                && context.getTheme().resolveAttribute(attrResId, tv, true))"
                            + " {\n");
            out.append("            if (tv.type >= TypedValue.TYPE_FIRST_COLOR_INT\n");
            out.append("                    && tv.type <= TypedValue.TYPE_LAST_COLOR_INT) {\n");
            out.append("                return new ColorDrawable(tv.data);\n");
            out.append("            }\n");
            out.append("            if (tv.resourceId != 0) {\n");
            out.append("                return context.getDrawable(tv.resourceId);\n");
            out.append("            }\n");
            out.append("        }\n");
            out.append("        return null;\n");
            out.append("    }\n");
        }

        private void appendApplyThemeBackgroundHelper(final StringBuilder out) {
            out.append("\n    private static void applyThemeBackground(\n");
            out.append(
                    "            final View view, final Context context, final int attrResId) {\n");
            out.append("        final TypedValue tv = new TypedValue();\n");
            out.append("        if (context.getTheme() != null\n");
            out.append(
                    "                && context.getTheme().resolveAttribute(attrResId, tv, true))"
                            + " {\n");
            out.append("            if (tv.type >= TypedValue.TYPE_FIRST_COLOR_INT\n");
            out.append("                    && tv.type <= TypedValue.TYPE_LAST_COLOR_INT) {\n");
            out.append("                view.setBackgroundColor(tv.data);\n");
            out.append("            } else if (tv.resourceId != 0) {\n");
            out.append("                view.setBackgroundResource(tv.resourceId);\n");
            out.append("            } else if (tv.type == TypedValue.TYPE_NULL) {\n");
            out.append("                view.setBackground(null);\n");
            out.append("            }\n");
            out.append("        }\n");
            out.append("    }\n");
        }

        private void appendApplyThemeTextColorHelper(final StringBuilder out) {
            out.append("\n    private static void applyThemeTextColor(\n");
            out.append(
                    "            final TextView view, final Context context, final int"
                            + " attrResId) {\n");
            out.append("        final TypedValue tv = new TypedValue();\n");
            out.append("        if (context.getTheme() != null\n");
            out.append(
                    "                && context.getTheme().resolveAttribute(attrResId, tv, true))"
                            + " {\n");
            out.append("            if (tv.type >= TypedValue.TYPE_FIRST_COLOR_INT\n");
            out.append("                    && tv.type <= TypedValue.TYPE_LAST_COLOR_INT) {\n");
            out.append("                view.setTextColor(tv.data);\n");
            out.append("            } else if (tv.resourceId != 0) {\n");
            out.append("                applyTextColor(view, context, tv.resourceId);\n");
            out.append("            }\n");
            out.append("        }\n");
            out.append("    }\n");
        }

        private void appendApplyThemeTextAppearanceHelper(final StringBuilder out) {
            out.append("\n    private static void applyThemeTextAppearance(\n");
            out.append(
                    "            final TextView view, final Context context, final int"
                            + " attrResId) {\n");
            out.append("        final int styleResId = resolveThemeResId(context, attrResId);\n");
            out.append("        if (styleResId != 0) {\n");
            out.append("            applyTextAppearance(view, context, styleResId);\n");
            out.append("        }\n");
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
            out.append("        return ")
                    .append(paramName)
                    .append(" == 0f ? 0 : (")
                    .append(paramName)
                    .append(" > 0f ? 1 : -1);\n");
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
        }

        private void appendResolveColorStateListHelper(final StringBuilder out) {
            out.append("\n    private static ColorStateList resolveColorStateList(\n");
            out.append("            final Context context, final int colorResId) {\n");
            out.append("        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {\n");
            out.append("            return context.getColorStateList(colorResId);\n");
            out.append("        }\n");
            out.append("        final TypedValue value = new TypedValue();\n");
            out.append("        context.getResources().getValue(colorResId, value, true);\n");
            out.append("        if (value.type >= TypedValue.TYPE_FIRST_COLOR_INT\n");
            out.append("                && value.type <= TypedValue.TYPE_LAST_COLOR_INT) {\n");
            out.append("            return ColorStateList.valueOf(value.data);\n");
            out.append("        }\n");
            out.append("        if (value.type == TypedValue.TYPE_STRING) {\n");
            out.append("            return parseColorStateListXml(context, colorResId);\n");
            out.append("        }\n");
            out.append("        return null;\n");
            out.append("    }\n");
        }

        private void appendResolveThemeColorStateListHelper(final StringBuilder out) {
            out.append("\n    private static ColorStateList resolveThemeColorStateList(\n");
            out.append("            final Context context, final int attrResId) {\n");
            out.append("        final TypedValue tv = new TypedValue();\n");
            out.append("        if (context.getTheme() != null\n");
            out.append(
                    "                && context.getTheme().resolveAttribute(attrResId, tv, true))"
                            + " {\n");
            out.append("            if (tv.type >= TypedValue.TYPE_FIRST_COLOR_INT\n");
            out.append("                    && tv.type <= TypedValue.TYPE_LAST_COLOR_INT) {\n");
            out.append("                return ColorStateList.valueOf(tv.data);\n");
            out.append("            }\n");
            out.append("            if (tv.resourceId != 0) {\n");
            out.append("                return resolveColorStateList(context, tv.resourceId);\n");
            out.append("            }\n");
            out.append("        }\n");
            out.append("        return null;\n");
            out.append("    }\n");
        }

        private void appendParseColorStateListXmlHelper(final StringBuilder out) {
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
            out.append("            if (textSize >= 0) {\n");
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

        private void appendApplyDefaultTextSizeHelper(final StringBuilder out) {
            out.append("\n    private static void applyDefaultTextSize(\n");
            out.append("            final TextView view,\n");
            out.append("            final Context context,\n");
            out.append("            final int defStyleAttr,\n");
            out.append("            final int styleResId,\n");
            out.append("            final int textAppearanceResId) {\n");
            out.append("        final int ap;\n");
            out.append("        if (textAppearanceResId >= 0) {\n");
            out.append("            ap = textAppearanceResId > 0 ? textAppearanceResId : -1;\n");
            out.append("        } else {\n");
            out.append("            final int[] taAttr = {android.R.attr.textAppearance};\n");
            out.append("            final TypedArray sa;\n");
            out.append("            final Resources.Theme theme = context.getTheme();\n");
            out.append("            final TypedValue tv = new TypedValue();\n");
            out.append("            if (defStyleAttr != 0\n");
            out.append("                    && styleResId != 0\n");
            out.append("                    && theme != null\n");
            out.append("                    && theme.resolveAttribute(defStyleAttr, tv, true)\n");
            out.append("                    && tv.resourceId != 0) {\n");
            out.append(
                    "                final Resources.Theme scratch ="
                            + " context.getResources().newTheme();\n");
            out.append("                scratch.setTo(theme);\n");
            out.append("                scratch.applyStyle(tv.resourceId, true);\n");
            out.append(
                    "                sa = scratch.obtainStyledAttributes(null, taAttr, 0,"
                            + " styleResId);\n");
            out.append("            } else {\n");
            out.append(
                    "                sa =\n"
                            + "                        context.obtainStyledAttributes(\n"
                            + "                                null, taAttr, defStyleAttr,"
                            + " styleResId);\n");
            out.append("            }\n");
            out.append("            try {\n");
            out.append("                ap = sa.getResourceId(0, -1);\n");
            out.append("            } finally {\n");
            out.append("                sa.recycle();\n");
            out.append("            }\n");
            out.append("        }\n");
            out.append("        int textSize = 15;\n");
            out.append("        if (ap != -1) {\n");
            out.append("            final int[] sizeAttr = {android.R.attr.textSize};\n");
            out.append(
                    "            final TypedArray appearance = context.obtainStyledAttributes(ap,"
                            + " sizeAttr);\n");
            out.append("            try {\n");
            out.append("                textSize = appearance.getDimensionPixelSize(0, 15);\n");
            out.append("            } finally {\n");
            out.append("                appearance.recycle();\n");
            out.append("            }\n");
            out.append("        }\n");
            out.append("        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, textSize);\n");
            out.append("    }\n");
        }

        private void appendApplyStyleTextAppearanceOverridesHelper(final StringBuilder out) {
            out.append("\n    private static void applyStyleTextAppearanceOverrides(\n");
            out.append("            final TextView view,\n");
            out.append("            final Context context,\n");
            out.append("            final int styleResId,\n");
            out.append("            final Typeface styleTypeface,\n");
            out.append("            final boolean applyTextSize) {\n");
            out.append("        final int[] attrs;\n");
            out.append("        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {\n");
            out.append("            attrs =\n");
            out.append("                    new int[] {\n");
            out.append("                        android.R.attr.textSize,\n");
            out.append("                        android.R.attr.typeface,\n");
            out.append("                        android.R.attr.textStyle,\n");
            out.append("                        android.R.attr.textColor,\n");
            out.append("                        android.R.attr.textColorHighlight,\n");
            out.append("                        android.R.attr.textColorHint,\n");
            out.append("                        android.R.attr.textColorLink,\n");
            out.append("                        android.R.attr.shadowColor,\n");
            out.append("                        android.R.attr.shadowDx,\n");
            out.append("                        android.R.attr.shadowDy,\n");
            out.append("                        android.R.attr.shadowRadius,\n");
            out.append("                        android.R.attr.textAllCaps,\n");
            out.append("                        android.R.attr.fontFamily,\n");
            out.append("                        android.R.attr.elegantTextHeight,\n");
            out.append("                        android.R.attr.letterSpacing,\n");
            out.append("                        android.R.attr.fontFeatureSettings,\n");
            out.append("                        android.R.attr.textFontWeight,\n");
            out.append("                    };\n");
            out.append("        } else {\n");
            out.append("            attrs =\n");
            out.append("                    new int[] {\n");
            out.append("                        android.R.attr.textSize,\n");
            out.append("                        android.R.attr.typeface,\n");
            out.append("                        android.R.attr.textStyle,\n");
            out.append("                        android.R.attr.textColor,\n");
            out.append("                        android.R.attr.textColorHighlight,\n");
            out.append("                        android.R.attr.textColorHint,\n");
            out.append("                        android.R.attr.textColorLink,\n");
            out.append("                        android.R.attr.shadowColor,\n");
            out.append("                        android.R.attr.shadowDx,\n");
            out.append("                        android.R.attr.shadowDy,\n");
            out.append("                        android.R.attr.shadowRadius,\n");
            out.append("                        android.R.attr.textAllCaps,\n");
            out.append("                        android.R.attr.fontFamily,\n");
            out.append("                        android.R.attr.elegantTextHeight,\n");
            out.append("                        android.R.attr.letterSpacing,\n");
            out.append("                        android.R.attr.fontFeatureSettings,\n");
            out.append("                    };\n");
            out.append("        }\n");
            out.append(
                    "        final TypedArray ta = context.obtainStyledAttributes(styleResId,"
                            + " attrs);\n");
            out.append("        try {\n");
            out.append("            if (applyTextSize && ta.hasValue(0)) {\n");
            out.append("                final int textSize = ta.getDimensionPixelSize(0, -1);\n");
            out.append("                if (textSize >= 0) {\n");
            out.append(
                    "                    view.setTextSize(TypedValue.COMPLEX_UNIT_PX,"
                            + " textSize);\n");
            out.append("                }\n");
            out.append("            }\n");
            out.append("            final int typefaceIndex = ta.getInt(1, -1);\n");
            out.append("            final int styleIndex = ta.getInt(2, -1);\n");
            out.append(
                    "            final int fontWeight = attrs.length > 16 ? ta.getInt(16, -1) :"
                            + " -1;\n");
            out.append("            if (ta.hasValue(12)) {\n");
            out.append("                Typeface fontTf = null;\n");
            out.append("                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {\n");
            out.append("                    try {\n");
            out.append("                        fontTf = ta.getFont(12);\n");
            out.append(
                    "                    } catch (final UnsupportedOperationException\n"
                            + "                            | Resources.NotFoundException ignored)"
                            + " {\n");
            out.append("                    }\n");
            out.append("                }\n");
            out.append("                if (fontTf == null) {\n");
            out.append("                    final String fontFamily = ta.getString(12);\n");
            out.append("                    fontTf =\n");
            out.append("                            fontFamily != null\n");
            out.append(
                    "                                    ? Typeface.create(fontFamily,"
                            + " Typeface.NORMAL)\n");
            out.append("                                    : styleTypeface;\n");
            out.append("                }\n");
            out.append("                final int resolvedStyle =\n");
            out.append("                        styleIndex >= 0\n");
            out.append("                                ? styleIndex\n");
            out.append("                                : (view.getTypeface() != null\n");
            out.append("                                        ? view.getTypeface().getStyle()\n");
            out.append("                                        : Typeface.NORMAL);\n");
            out.append(
                    "                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&"
                            + " fontWeight >= 0) {\n");
            out.append("                    view.setTypeface(\n");
            out.append("                            Typeface.create(\n");
            out.append("                                    fontTf,\n");
            out.append("                                    Math.min(1000, fontWeight),\n");
            out.append(
                    "                                    (resolvedStyle & Typeface.ITALIC) !="
                            + " 0));\n");
            out.append("                } else {\n");
            out.append("                    view.setTypeface(fontTf, resolvedStyle);\n");
            out.append("                }\n");
            out.append(
                    "            } else if (typefaceIndex >= 0 || styleIndex >= 0 || fontWeight >="
                            + " 0) {\n");
            out.append("                final Typeface base;\n");
            out.append("                if (typefaceIndex == 0) {\n");
            out.append("                    base = null;\n");
            out.append("                } else if (typefaceIndex == 1) {\n");
            out.append("                    base = Typeface.SANS_SERIF;\n");
            out.append("                } else if (typefaceIndex == 2) {\n");
            out.append("                    base = Typeface.SERIF;\n");
            out.append("                } else if (typefaceIndex == 3) {\n");
            out.append("                    base = Typeface.MONOSPACE;\n");
            out.append("                } else {\n");
            out.append("                    base = view.getTypeface();\n");
            out.append("                }\n");
            out.append("                final int resolvedStyle =\n");
            out.append("                        styleIndex >= 0\n");
            out.append("                                ? styleIndex\n");
            out.append("                                : (view.getTypeface() != null\n");
            out.append("                                        ? view.getTypeface().getStyle()\n");
            out.append("                                        : Typeface.NORMAL);\n");
            out.append(
                    "                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&"
                            + " fontWeight >= 0) {\n");
            out.append("                    view.setTypeface(\n");
            out.append("                            Typeface.create(\n");
            out.append("                                    base,\n");
            out.append("                                    Math.min(1000, fontWeight),\n");
            out.append(
                    "                                    (resolvedStyle & Typeface.ITALIC) !="
                            + " 0));\n");
            out.append("                } else if (styleIndex == Typeface.NORMAL) {\n");
            out.append("                    view.setTypeface(\n");
            out.append("                            typefaceIndex < 0 && base != null\n");
            out.append(
                    "                                    ? Typeface.create(base,"
                            + " Typeface.NORMAL)\n");
            out.append("                                    : base,\n");
            out.append("                            Typeface.NORMAL);\n");
            out.append("                } else if (styleIndex >= 0) {\n");
            out.append("                    view.setTypeface(base, styleIndex);\n");
            out.append("                } else {\n");
            out.append("                    view.setTypeface(base, resolvedStyle);\n");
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
            out.append(
                    "            if (ta.hasValue(7) || ta.hasValue(8) || ta.hasValue(9) ||"
                            + " ta.hasValue(10)) {\n");
            out.append(
                    "                final int shadowColor = ta.getColor(7,"
                            + " view.getShadowColor());\n");
            out.append("                if (shadowColor != 0 || ta.hasValue(7)) {\n");
            out.append(
                    "                    view.setShadowLayer(\n"
                            + "                            ta.getFloat(10,"
                            + " view.getShadowRadius()),\n"
                            + "                            ta.getFloat(8, view.getShadowDx()),\n"
                            + "                            ta.getFloat(9, view.getShadowDy()),\n"
                            + "                            shadowColor);\n");
            out.append("                }\n");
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
                if (next == 'u' && i + 5 < value.length()) {
                    final int d0 = hexDigit(value.charAt(i + 2));
                    final int d1 = hexDigit(value.charAt(i + 3));
                    final int d2 = hexDigit(value.charAt(i + 4));
                    final int d3 = hexDigit(value.charAt(i + 5));
                    if (d0 >= 0 && d1 >= 0 && d2 >= 0 && d3 >= 0) {
                        out.append((char) ((d0 << 12) | (d1 << 8) | (d2 << 4) | d3));
                        i += 5;
                        continue;
                    }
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
                    if (c < 0x20
                            || c == 0x7F
                            || Character.isISOControl(c)
                            || Character.isSurrogate(c)
                            || c == '\u2028'
                            || c == '\u2029'
                            || (c >= '\u202A' && c <= '\u202E')
                            || (c >= '\u2066' && c <= '\u2069')) {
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

    private static Map<String, String> createForegroundGravityFlags() {
        final Map<String, String> map = new LinkedHashMap<>();
        map.put("top", "Gravity.TOP");
        map.put("bottom", "Gravity.BOTTOM");
        map.put("left", "Gravity.LEFT");
        map.put("right", "Gravity.RIGHT");
        map.put("center_vertical", "Gravity.CENTER_VERTICAL");
        map.put("fill_vertical", "Gravity.FILL_VERTICAL");
        map.put("center_horizontal", "Gravity.CENTER_HORIZONTAL");
        map.put("fill_horizontal", "Gravity.FILL_HORIZONTAL");
        map.put("center", "Gravity.CENTER");
        map.put("fill", "Gravity.FILL");
        map.put("clip_vertical", "Gravity.CLIP_VERTICAL");
        map.put("clip_horizontal", "Gravity.CLIP_HORIZONTAL");
        return map;
    }

    private static Map<String, String> createLayoutDirections() {
        final Map<String, String> map = new LinkedHashMap<>();
        map.put("ltr", "View.LAYOUT_DIRECTION_LTR");
        map.put("rtl", "View.LAYOUT_DIRECTION_RTL");
        map.put("inherit", "View.LAYOUT_DIRECTION_INHERIT");
        map.put("locale", "View.LAYOUT_DIRECTION_LOCALE");
        return map;
    }

    private static Map<String, String> createDescendantFocusabilities() {
        final Map<String, String> map = new LinkedHashMap<>();
        map.put("beforeDescendants", "ViewGroup.FOCUS_BEFORE_DESCENDANTS");
        map.put("afterDescendants", "ViewGroup.FOCUS_AFTER_DESCENDANTS");
        map.put("blocksDescendants", "ViewGroup.FOCUS_BLOCK_DESCENDANTS");
        return map;
    }

    private static Map<String, String> createTextAlignments() {
        final Map<String, String> map = new LinkedHashMap<>();
        map.put("inherit", "View.TEXT_ALIGNMENT_INHERIT");
        map.put("gravity", "View.TEXT_ALIGNMENT_GRAVITY");
        map.put("textStart", "View.TEXT_ALIGNMENT_TEXT_START");
        map.put("textEnd", "View.TEXT_ALIGNMENT_TEXT_END");
        map.put("center", "View.TEXT_ALIGNMENT_CENTER");
        map.put("viewStart", "View.TEXT_ALIGNMENT_VIEW_START");
        map.put("viewEnd", "View.TEXT_ALIGNMENT_VIEW_END");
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

    private static Map<String, List<String>> createInputTypeFlags() {
        final Map<String, List<String>> map = new LinkedHashMap<>();
        map.put("none", List.of("InputType.TYPE_NULL"));
        map.put("text", List.of("InputType.TYPE_CLASS_TEXT"));
        map.put(
                "textCapCharacters",
                List.of("InputType.TYPE_CLASS_TEXT", "InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS"));
        map.put(
                "textCapWords",
                List.of("InputType.TYPE_CLASS_TEXT", "InputType.TYPE_TEXT_FLAG_CAP_WORDS"));
        map.put(
                "textCapSentences",
                List.of("InputType.TYPE_CLASS_TEXT", "InputType.TYPE_TEXT_FLAG_CAP_SENTENCES"));
        map.put(
                "textAutoCorrect",
                List.of("InputType.TYPE_CLASS_TEXT", "InputType.TYPE_TEXT_FLAG_AUTO_CORRECT"));
        map.put(
                "textAutoComplete",
                List.of("InputType.TYPE_CLASS_TEXT", "InputType.TYPE_TEXT_FLAG_AUTO_COMPLETE"));
        map.put(
                "textMultiLine",
                List.of("InputType.TYPE_CLASS_TEXT", "InputType.TYPE_TEXT_FLAG_MULTI_LINE"));
        map.put(
                "textImeMultiLine",
                List.of("InputType.TYPE_CLASS_TEXT", "InputType.TYPE_TEXT_FLAG_IME_MULTI_LINE"));
        map.put(
                "textNoSuggestions",
                List.of("InputType.TYPE_CLASS_TEXT", "InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS"));
        map.put(
                "textUri",
                List.of("InputType.TYPE_CLASS_TEXT", "InputType.TYPE_TEXT_VARIATION_URI"));
        map.put(
                "textEmailAddress",
                List.of(
                        "InputType.TYPE_CLASS_TEXT",
                        "InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS"));
        map.put(
                "textEmailSubject",
                List.of(
                        "InputType.TYPE_CLASS_TEXT",
                        "InputType.TYPE_TEXT_VARIATION_EMAIL_SUBJECT"));
        map.put(
                "textShortMessage",
                List.of(
                        "InputType.TYPE_CLASS_TEXT",
                        "InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE"));
        map.put(
                "textLongMessage",
                List.of("InputType.TYPE_CLASS_TEXT", "InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE"));
        map.put(
                "textPersonName",
                List.of("InputType.TYPE_CLASS_TEXT", "InputType.TYPE_TEXT_VARIATION_PERSON_NAME"));
        map.put(
                "textPostalAddress",
                List.of(
                        "InputType.TYPE_CLASS_TEXT",
                        "InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS"));
        map.put(
                "textPassword",
                List.of("InputType.TYPE_CLASS_TEXT", "InputType.TYPE_TEXT_VARIATION_PASSWORD"));
        map.put(
                "textVisiblePassword",
                List.of(
                        "InputType.TYPE_CLASS_TEXT",
                        "InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD"));
        map.put(
                "textWebEditText",
                List.of(
                        "InputType.TYPE_CLASS_TEXT",
                        "InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT"));
        map.put(
                "textFilter",
                List.of("InputType.TYPE_CLASS_TEXT", "InputType.TYPE_TEXT_VARIATION_FILTER"));
        map.put(
                "textPhonetic",
                List.of("InputType.TYPE_CLASS_TEXT", "InputType.TYPE_TEXT_VARIATION_PHONETIC"));
        map.put(
                "textWebEmailAddress",
                List.of(
                        "InputType.TYPE_CLASS_TEXT",
                        "InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS"));
        map.put(
                "textWebPassword",
                List.of("InputType.TYPE_CLASS_TEXT", "InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD"));
        map.put("number", List.of("InputType.TYPE_CLASS_NUMBER"));
        map.put(
                "numberSigned",
                List.of("InputType.TYPE_CLASS_NUMBER", "InputType.TYPE_NUMBER_FLAG_SIGNED"));
        map.put(
                "numberDecimal",
                List.of("InputType.TYPE_CLASS_NUMBER", "InputType.TYPE_NUMBER_FLAG_DECIMAL"));
        map.put(
                "numberPassword",
                List.of("InputType.TYPE_CLASS_NUMBER", "InputType.TYPE_NUMBER_VARIATION_PASSWORD"));
        map.put("phone", List.of("InputType.TYPE_CLASS_PHONE"));
        map.put("datetime", List.of("InputType.TYPE_CLASS_DATETIME"));
        map.put(
                "date",
                List.of("InputType.TYPE_CLASS_DATETIME", "InputType.TYPE_DATETIME_VARIATION_DATE"));
        map.put(
                "time",
                List.of("InputType.TYPE_CLASS_DATETIME", "InputType.TYPE_DATETIME_VARIATION_TIME"));
        return map;
    }

    private static Map<String, String> createUnsupportedInputTypeFlags() {
        final Map<String, String> map = new LinkedHashMap<>();
        map.put("textEnableTextConversionSuggestions", "API 33+");
        map.put("textEnableTextSuggestionSelected", "API 35+");
        return map;
    }

    private static Map<String, String> createImeOptionsFlags() {
        final Map<String, String> map = new LinkedHashMap<>();
        map.put("normal", "EditorInfo.IME_NULL");
        map.put("actionUnspecified", "EditorInfo.IME_ACTION_UNSPECIFIED");
        map.put("actionNone", "EditorInfo.IME_ACTION_NONE");
        map.put("actionGo", "EditorInfo.IME_ACTION_GO");
        map.put("actionSearch", "EditorInfo.IME_ACTION_SEARCH");
        map.put("actionSend", "EditorInfo.IME_ACTION_SEND");
        map.put("actionNext", "EditorInfo.IME_ACTION_NEXT");
        map.put("actionDone", "EditorInfo.IME_ACTION_DONE");
        map.put("actionPrevious", "EditorInfo.IME_ACTION_PREVIOUS");
        map.put("flagNoFullscreen", "EditorInfo.IME_FLAG_NO_FULLSCREEN");
        map.put("flagNavigatePrevious", "EditorInfo.IME_FLAG_NAVIGATE_PREVIOUS");
        map.put("flagNavigateNext", "EditorInfo.IME_FLAG_NAVIGATE_NEXT");
        map.put("flagNoExtractUi", "EditorInfo.IME_FLAG_NO_EXTRACT_UI");
        map.put("flagNoAccessoryAction", "EditorInfo.IME_FLAG_NO_ACCESSORY_ACTION");
        map.put("flagNoEnterAction", "EditorInfo.IME_FLAG_NO_ENTER_ACTION");
        map.put("flagForceAscii", "EditorInfo.IME_FLAG_FORCE_ASCII");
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
