// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

/** Supported built-in Android view types and custom view subclass classification. */
enum ViewKind {
    VIEW("View", "android.view.View", false, 0, null),
    LINEAR_LAYOUT("LinearLayout", "android.widget.LinearLayout", true, Integer.MAX_VALUE, null),
    FRAME_LAYOUT("FrameLayout", "android.widget.FrameLayout", true, Integer.MAX_VALUE, null),
    RELATIVE_LAYOUT(
            "RelativeLayout", "android.widget.RelativeLayout", true, Integer.MAX_VALUE, null),
    SCROLL_VIEW(
            "ScrollView", "android.widget.ScrollView", true, 1, "android.R.attr.scrollViewStyle"),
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

    static ViewKind resolve(final String tag, final String sourceName, final int line) {
        switch (tag) {
            case "View":
                return VIEW;
            case "LinearLayout":
                return LINEAR_LAYOUT;
            case "FrameLayout":
                return FRAME_LAYOUT;
            case "RelativeLayout":
                return RELATIVE_LAYOUT;
            case "ScrollView":
                return SCROLL_VIEW;
            case "HorizontalScrollView":
                return HORIZONTAL_SCROLL_VIEW;
            case "TextView":
                return TEXT_VIEW;
            case "Button":
                return BUTTON;
            case "CheckBox":
                return CHECK_BOX;
            case "RadioButton":
                return RADIO_BUTTON;
            case "EditText":
                return EDIT_TEXT;
            case "ImageView":
                return IMAGE_VIEW;
            case "ImageButton":
                return IMAGE_BUTTON;
            case "ProgressBar":
                return PROGRESS_BAR;
            case "Space":
                return SPACE;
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
                                sourceName, line, "Invalid custom view class name '" + tag + "'.");
                    }
                    return CUSTOM;
                }
                throw LayoutCompilationException.unsupported(
                        sourceName, line, "Unsupported view element <" + tag + ">.");
        }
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
