// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Declarative runtime helper registry defining each generated private helper's direct dependencies
 * and required imports. Transitive closure is resolved automatically via {@link
 * #resolveClosure(Set)}.
 */
enum HelperId {
    CHILD_LAYOUT_PARAMS(Set.of()),
    APPLY_TEXT_DEF_STYLE_FALLBACK(
            Set.of(
                    "android.content.res.ColorStateList",
                    "android.content.res.Resources",
                    "android.content.res.TypedArray",
                    "android.graphics.Typeface",
                    "android.os.Build",
                    "android.util.TypedValue",
                    "android.view.Gravity",
                    "android.widget.TextView")),
    TEXT_DEF_STYLE_COMPOUND_BUTTON(Set.of("android.widget.CompoundButton")),
    TEXT_DEF_STYLE_BUTTON_ANIMATOR(Set.of("android.animation.AnimatorInflater")),
    APPLY_IMAGE_BUTTON_DEF_STYLE_FALLBACK(
            Set.of(
                    "android.animation.AnimatorInflater",
                    "android.content.res.Resources",
                    "android.content.res.TypedArray",
                    "android.util.TypedValue",
                    "android.widget.ImageButton",
                    "android.widget.ImageView")),
    APPLY_SCROLL_VIEW_DEF_STYLE_FALLBACK(
            Set.of(
                    "android.content.res.Resources",
                    "android.content.res.TypedArray",
                    "android.util.TypedValue")),
    CREATE_STYLED_PROGRESS_BAR(
            Set.of("android.content.res.TypedArray", "android.widget.ProgressBar")),
    APPLY_VIEW_STYLE_OVERRIDES(Set.of("android.content.res.TypedArray", "android.os.Build")),
    SAME_TYPED_VALUE(Set.of("android.util.TypedValue")),
    HAS_STYLE_PADDING(Set.of("android.content.res.TypedArray", "android.os.Build")),
    EXISTING_PADDING_START(Set.of()),
    EXISTING_PADDING_END(Set.of()),
    RESOLVE_THEME_RES_ID(Set.of("android.util.TypedValue")),
    RESOLVE_THEME_DIMEN_PX(Set.of("android.util.TypedValue")),
    RESOLVE_THEME_DIMEN_FLOAT(Set.of("android.util.TypedValue")),
    RESOLVE_THEME_DRAWABLE(
            Set.of(
                    "android.graphics.drawable.ColorDrawable",
                    "android.graphics.drawable.Drawable",
                    "android.util.TypedValue")),
    APPLY_THEME_BACKGROUND(Set.of("android.util.TypedValue")),
    APPLY_THEME_TEXT_COLOR(Set.of()),
    APPLY_THEME_TEXT_APPEARANCE(Set.of()),
    APPLY_STYLE_GRAVITY_AND_WEIGHT(Set.of("android.content.res.TypedArray")),
    APPLY_STYLE_LAYOUT_PARAMS(Set.of("android.content.res.TypedArray", "android.os.Build")),
    DP_TO_PX(Set.of("android.util.TypedValue")),
    SP_TO_PX(Set.of("android.util.TypedValue")),
    DP_TO_PX_FLOAT(Set.of("android.util.TypedValue")),
    SP_TO_PX_FLOAT(Set.of("android.util.TypedValue")),
    APPLY_TEXT_COLOR(
            Set.of("android.os.Build", "android.util.TypedValue", "android.widget.TextView")),
    RESOLVE_COLOR_STATE_LIST(Set.of("android.os.Build", "android.util.TypedValue")),
    RESOLVE_THEME_COLOR_STATE_LIST(Set.of()),
    PARSE_COLOR_STATE_LIST_XML(
            Set.of(
                    "android.content.res.ColorStateList",
                    "android.content.res.TypedArray",
                    "android.content.res.XmlResourceParser",
                    "android.graphics.Color",
                    "android.util.AttributeSet",
                    "android.util.StateSet",
                    "android.util.Xml",
                    "java.io.IOException",
                    "java.util.ArrayList",
                    "java.util.List",
                    "org.xmlpull.v1.XmlPullParser",
                    "org.xmlpull.v1.XmlPullParserException")),
    APPLY_TEXT_APPEARANCE(
            Set.of(
                    "android.content.res.ColorStateList",
                    "android.content.res.TypedArray",
                    "android.graphics.Typeface",
                    "android.os.Build",
                    "android.util.TypedValue",
                    "android.widget.TextView")),
    APPLY_DEFAULT_TEXT_SIZE(
            Set.of(
                    "android.content.res.Resources",
                    "android.content.res.TypedArray",
                    "android.util.TypedValue",
                    "android.widget.TextView")),
    APPLY_STYLE_TEXT_APPEARANCE_OVERRIDES(
            Set.of(
                    "android.content.res.ColorStateList",
                    "android.content.res.Resources",
                    "android.content.res.TypedArray",
                    "android.graphics.Typeface",
                    "android.os.Build",
                    "android.util.TypedValue",
                    "android.widget.TextView"));

    private static final Map<HelperId, Set<HelperId>> DIRECT_DEPENDENCIES = buildDependencies();

    private final Set<String> requiredImports;

    HelperId(final Set<String> requiredImports) {
        this.requiredImports = requiredImports;
    }

    Set<String> requiredImports() {
        return requiredImports;
    }

    Set<HelperId> directDependencies() {
        return DIRECT_DEPENDENCIES.getOrDefault(this, Set.of());
    }

    static EnumSet<HelperId> resolveClosure(final Set<HelperId> requested) {
        final EnumSet<HelperId> resolved = EnumSet.noneOf(HelperId.class);
        final Deque<HelperId> queue = new ArrayDeque<>(requested);
        while (!queue.isEmpty()) {
            final HelperId next = queue.removeFirst();
            if (resolved.add(next)) {
                queue.addAll(next.directDependencies());
            }
        }
        return resolved;
    }

    static Set<String> collectImports(final Set<HelperId> resolvedHelpers) {
        final TreeSet<String> imports = new TreeSet<>();
        for (final HelperId helper : resolvedHelpers) {
            imports.addAll(helper.requiredImports);
        }
        return imports;
    }

    private static Map<HelperId, Set<HelperId>> buildDependencies() {
        final EnumMap<HelperId, Set<HelperId>> deps = new EnumMap<>(HelperId.class);
        deps.put(
                APPLY_TEXT_DEF_STYLE_FALLBACK,
                Set.of(
                        SAME_TYPED_VALUE,
                        HAS_STYLE_PADDING,
                        APPLY_TEXT_APPEARANCE,
                        APPLY_STYLE_TEXT_APPEARANCE_OVERRIDES));
        deps.put(TEXT_DEF_STYLE_COMPOUND_BUTTON, Set.of(APPLY_TEXT_DEF_STYLE_FALLBACK));
        deps.put(TEXT_DEF_STYLE_BUTTON_ANIMATOR, Set.of(APPLY_TEXT_DEF_STYLE_FALLBACK));
        deps.put(
                APPLY_IMAGE_BUTTON_DEF_STYLE_FALLBACK, Set.of(SAME_TYPED_VALUE, HAS_STYLE_PADDING));
        deps.put(APPLY_SCROLL_VIEW_DEF_STYLE_FALLBACK, Set.of(SAME_TYPED_VALUE, HAS_STYLE_PADDING));
        deps.put(CREATE_STYLED_PROGRESS_BAR, Set.of(APPLY_VIEW_STYLE_OVERRIDES));
        deps.put(APPLY_VIEW_STYLE_OVERRIDES, Set.of(EXISTING_PADDING_START, EXISTING_PADDING_END));
        deps.put(APPLY_THEME_TEXT_COLOR, Set.of(APPLY_TEXT_COLOR));
        deps.put(APPLY_THEME_TEXT_APPEARANCE, Set.of(RESOLVE_THEME_RES_ID, APPLY_TEXT_APPEARANCE));
        deps.put(APPLY_TEXT_COLOR, Set.of(PARSE_COLOR_STATE_LIST_XML));
        deps.put(RESOLVE_COLOR_STATE_LIST, Set.of(PARSE_COLOR_STATE_LIST_XML));
        deps.put(RESOLVE_THEME_COLOR_STATE_LIST, Set.of(RESOLVE_COLOR_STATE_LIST));
        return Collections.unmodifiableMap(deps);
    }
}
