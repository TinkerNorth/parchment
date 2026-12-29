// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Declarative Android XML widget/attribute allow-lists, constant tables, and validation rules. */
final class AndroidAttributeTables {
    static final String ANDROID_NS = "http://schemas.android.com/apk/res/android";
    static final String TOOLS_NS = "http://schemas.android.com/tools";
    static final int MAX_INCLUDE_DEPTH = 16;
    static final String TYPED_VIEW_FACTORY_PACKAGE = "mobi.parchment.widget.adapterview";
    static final String TYPED_VIEW_FACTORY_FQCN = TYPED_VIEW_FACTORY_PACKAGE + ".TypedViewFactory";

    static final Map<String, String> GRAVITY_FLAGS = createGravityFlags();
    static final Map<String, String> FOREGROUND_GRAVITY_FLAGS = createForegroundGravityFlags();
    static final Map<String, String> LAYOUT_DIRECTIONS = createLayoutDirections();
    static final Map<String, String> DESCENDANT_FOCUSABILITIES = createDescendantFocusabilities();
    static final Map<String, String> TEXT_ALIGNMENTS = createTextAlignments();
    static final Map<String, String> SCALE_TYPES = createScaleTypes();
    static final Map<String, String> ELLIPSIZE_MODES = createEllipsizeModes();
    static final Map<String, List<String>> INPUT_TYPE_FLAGS = createInputTypeFlags();
    static final Map<String, String> UNSUPPORTED_INPUT_TYPE_FLAGS =
            createUnsupportedInputTypeFlags();
    static final Map<String, String> IME_OPTIONS_FLAGS = createImeOptionsFlags();
    static final Map<String, String> RELATIVE_ANCHOR_RULES = createRelativeAnchorRules();
    static final Map<String, String> RELATIVE_BOOLEAN_RULES = createRelativeBooleanRules();

    static final Map<String, String> STRICT_REJECTED_ATTRS = createStrictRejectedAttrs();

    static final Set<String> LAYOUT_MARGIN_ATTRS =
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

    static final Set<String> PADDING_ATTRS =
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

    static final Set<String> COMMON_VIEW_ATTRS =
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

    static final Set<String> VIEW_GROUP_ATTRS =
            Set.of(
                    "clipToPadding",
                    "clipChildren",
                    "descendantFocusability",
                    "addStatesFromChildren");

    static final Set<String> LINEAR_LAYOUT_ATTRS =
            Set.of("orientation", "weightSum", "baselineAligned");

    static final Set<String> SCROLL_VIEW_ATTRS = Set.of("fillViewport");

    static final Set<String> IMAGE_VIEW_ATTRS =
            Set.of("scaleType", "src", "adjustViewBounds", "maxWidth", "maxHeight", "tint");

    static final Set<String> COMPOUND_DRAWABLE_ATTRS =
            Set.of(
                    "drawableStart",
                    "drawableEnd",
                    "drawableTop",
                    "drawableBottom",
                    "drawableLeft",
                    "drawableRight");

    static final Set<String> TEXT_VIEW_ATTRS =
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

    static final Set<String> EDIT_TEXT_ATTRS =
            Set.of("inputType", "imeOptions", "selectAllOnFocus");

    static final Set<String> COMPOUND_BUTTON_ATTRS = Set.of("button", "checked");

    static final Set<String> PROGRESS_BAR_ATTRS = Set.of("indeterminate", "max", "progress");

    private AndroidAttributeTables() {}

    static boolean hasAny(final Map<String, XmlAttribute> attrs, final Set<String> keys) {
        for (final String key : keys) {
            if (attrs.containsKey(key)) {
                return true;
            }
        }
        return false;
    }

    static void validateIncludeLayoutAttrAllowed(
            final XmlAttribute attr,
            final ViewKind parentKind,
            final String sourceName,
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
                    || parentKind.isFrameLayout()
                    || parentKind == ViewKind.CUSTOM) {
                return;
            }
            throw unsupportedAttr(attr, "include", sourceName, line);
        }
        if ("layout_weight".equals(name)) {
            if (parentKind == null
                    || parentKind == ViewKind.LINEAR_LAYOUT
                    || parentKind == ViewKind.CUSTOM) {
                return;
            }
            throw unsupportedAttr(attr, "include", sourceName, line);
        }
        if (RELATIVE_ANCHOR_RULES.containsKey(name)
                || RELATIVE_BOOLEAN_RULES.containsKey(name)
                || "layout_alignWithParentIfMissing".equals(name)) {
            if (parentKind == null
                    || parentKind == ViewKind.RELATIVE_LAYOUT
                    || parentKind == ViewKind.CUSTOM) {
                return;
            }
            throw unsupportedAttr(attr, "include", sourceName, line);
        }
        throw unsupportedAttr(attr, "include", sourceName, line);
    }

    static void validateAndroidAttributeAllowed(
            final XmlAttribute attr,
            final ViewKind kind,
            final ViewKind parentKind,
            final String tag,
            final String sourceName,
            final int line) {
        final String name = attr.getLocalName();
        final String rejectedApi = STRICT_REJECTED_ATTRS.get(name);
        if (rejectedApi != null) {
            throw LayoutCompilationException.unsupported(
                    sourceName,
                    line,
                    "Unsupported attribute 'android:" + name + "' (requires " + rejectedApi + ").");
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
            throw unsupportedAttr(attr, tag, sourceName, line);
        }
        if ("layout_weight".equals(name)) {
            if (parentKind == null
                    || parentKind == ViewKind.LINEAR_LAYOUT
                    || parentKind == ViewKind.CUSTOM) {
                return;
            }
            throw unsupportedAttr(attr, tag, sourceName, line);
        }
        if (RELATIVE_ANCHOR_RULES.containsKey(name)
                || RELATIVE_BOOLEAN_RULES.containsKey(name)
                || "layout_alignWithParentIfMissing".equals(name)) {
            if (parentKind == null
                    || parentKind == ViewKind.RELATIVE_LAYOUT
                    || parentKind == ViewKind.CUSTOM) {
                return;
            }
            throw unsupportedAttr(attr, tag, sourceName, line);
        }
        if (COMMON_VIEW_ATTRS.contains(name) || PADDING_ATTRS.contains(name)) {
            return;
        }
        if (VIEW_GROUP_ATTRS.contains(name)) {
            if (kind.isContainer() || kind == ViewKind.CUSTOM) {
                return;
            }
            throw unsupportedAttr(attr, tag, sourceName, line);
        }
        if ("gravity".equals(name)) {
            if (kind == ViewKind.LINEAR_LAYOUT
                    || kind == ViewKind.RELATIVE_LAYOUT
                    || kind.isTextViewFamily()
                    || kind == ViewKind.CUSTOM) {
                return;
            }
            throw unsupportedAttr(attr, tag, sourceName, line);
        }
        if (LINEAR_LAYOUT_ATTRS.contains(name)) {
            if (kind == ViewKind.LINEAR_LAYOUT || kind == ViewKind.CUSTOM) {
                return;
            }
            throw unsupportedAttr(attr, tag, sourceName, line);
        }
        if (SCROLL_VIEW_ATTRS.contains(name)) {
            if (kind.isScrollView() || kind == ViewKind.CUSTOM) {
                return;
            }
            throw unsupportedAttr(attr, tag, sourceName, line);
        }
        if (IMAGE_VIEW_ATTRS.contains(name)
                && (kind.isImageViewFamily() || kind == ViewKind.CUSTOM)) {
            return;
        }
        if (TEXT_VIEW_ATTRS.contains(name)
                && (kind.isTextViewFamily() || kind == ViewKind.CUSTOM)) {
            return;
        }
        if (EDIT_TEXT_ATTRS.contains(name) && (kind.isEditableText() || kind == ViewKind.CUSTOM)) {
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
        throw unsupportedAttr(attr, tag, sourceName, line);
    }

    static LayoutCompilationException unsupportedAttr(
            final XmlAttribute attr, final String tag, final String sourceName, final int line) {
        return LayoutCompilationException.unsupported(
                sourceName,
                line,
                "Unsupported attribute '" + attr.getQualifiedName() + "' on <" + tag + ">.");
    }

    private static Map<String, String> createStrictRejectedAttrs() {
        final Map<String, String> map = new LinkedHashMap<>();
        map.put("breakStrategy", "API 23+");
        map.put("defaultFocusHighlightEnabled", "API 26+");
        return Collections.unmodifiableMap(map);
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
        return Collections.unmodifiableMap(map);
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
        return Collections.unmodifiableMap(map);
    }

    private static Map<String, String> createLayoutDirections() {
        final Map<String, String> map = new LinkedHashMap<>();
        map.put("ltr", "View.LAYOUT_DIRECTION_LTR");
        map.put("rtl", "View.LAYOUT_DIRECTION_RTL");
        map.put("inherit", "View.LAYOUT_DIRECTION_INHERIT");
        map.put("locale", "View.LAYOUT_DIRECTION_LOCALE");
        return Collections.unmodifiableMap(map);
    }

    private static Map<String, String> createDescendantFocusabilities() {
        final Map<String, String> map = new LinkedHashMap<>();
        map.put("beforeDescendants", "ViewGroup.FOCUS_BEFORE_DESCENDANTS");
        map.put("afterDescendants", "ViewGroup.FOCUS_AFTER_DESCENDANTS");
        map.put("blocksDescendants", "ViewGroup.FOCUS_BLOCK_DESCENDANTS");
        return Collections.unmodifiableMap(map);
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
        return Collections.unmodifiableMap(map);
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
        return Collections.unmodifiableMap(map);
    }

    private static Map<String, String> createEllipsizeModes() {
        final Map<String, String> map = new LinkedHashMap<>();
        map.put("start", "START");
        map.put("middle", "MIDDLE");
        map.put("end", "END");
        map.put("marquee", "MARQUEE");
        return Collections.unmodifiableMap(map);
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
        return Collections.unmodifiableMap(map);
    }

    private static Map<String, String> createUnsupportedInputTypeFlags() {
        final Map<String, String> map = new LinkedHashMap<>();
        map.put("textEnableTextConversionSuggestions", "API 33+");
        map.put("textEnableTextSuggestionSelected", "API 35+");
        return Collections.unmodifiableMap(map);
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
        return Collections.unmodifiableMap(map);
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
        return Collections.unmodifiableMap(map);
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
        return Collections.unmodifiableMap(map);
    }
}
