// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.util.Map;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Branch-coverage tests for {@link AndroidAttributeTables}, {@link TextViewEmitter}, {@link
 * BaseViewEmitter}, {@link ImageViewEmitter}, {@link CompoundViewEmitter}, {@link
 * LayoutParamsEmitter}, {@link WidgetAttributeEmitters}, and {@link InflaterFallbackEmitter}.
 */
public final class AttributeTablesAndEmittersCoverageTest {
    @Rule public final TemporaryFolder tempFolder = new TemporaryFolder();

    private static final String LEAF_XML =
            "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                    + "    android:layout_width=\"10dp\"\n"
                    + "    android:layout_height=\"10dp\" />\n";

    @Test
    public void validatesIncludeLayoutAttributeAllowAndRejectMatrixAcrossAllParents() {
        final XmlAttribute width = androidAttr("layout_width", "match_parent");
        final XmlAttribute height = androidAttr("layout_height", "wrap_content");
        final XmlAttribute margin = androidAttr("layout_margin", "8dp");
        final XmlAttribute gravity = androidAttr("layout_gravity", "center");
        final XmlAttribute weight = androidAttr("layout_weight", "1");
        final XmlAttribute anchor = androidAttr("layout_below", "@id/title");
        final XmlAttribute boolRule = androidAttr("layout_centerInParent", "true");
        final XmlAttribute alignParent = androidAttr("layout_alignWithParentIfMissing", "true");
        final XmlAttribute unknown = androidAttr("layout_bogus", "1");

        // Width, height, margins always allowed
        AndroidAttributeTables.validateIncludeLayoutAttrAllowed(width, ViewKind.VIEW, "a.xml", 1);
        AndroidAttributeTables.validateIncludeLayoutAttrAllowed(height, ViewKind.VIEW, "a.xml", 1);
        AndroidAttributeTables.validateIncludeLayoutAttrAllowed(margin, ViewKind.VIEW, "a.xml", 1);

        // layout_gravity allowed in null, LinearLayout, FrameLayout, ScrollView, CUSTOM; rejected
        // in RelativeLayout
        for (final ViewKind ok :
                new ViewKind[] {
                    null,
                    ViewKind.LINEAR_LAYOUT,
                    ViewKind.FRAME_LAYOUT,
                    ViewKind.SCROLL_VIEW,
                    ViewKind.CUSTOM
                }) {
            AndroidAttributeTables.validateIncludeLayoutAttrAllowed(gravity, ok, "a.xml", 2);
        }
        assertIncludeAttrRejected(gravity, ViewKind.RELATIVE_LAYOUT);

        // layout_weight allowed in null, LinearLayout, CUSTOM; rejected in FrameLayout
        for (final ViewKind ok : new ViewKind[] {null, ViewKind.LINEAR_LAYOUT, ViewKind.CUSTOM}) {
            AndroidAttributeTables.validateIncludeLayoutAttrAllowed(weight, ok, "a.xml", 3);
        }
        assertIncludeAttrRejected(weight, ViewKind.FRAME_LAYOUT);

        // Relative rules allowed in null, RelativeLayout, CUSTOM; rejected in LinearLayout
        for (final XmlAttribute relAttr : new XmlAttribute[] {anchor, boolRule, alignParent}) {
            for (final ViewKind ok :
                    new ViewKind[] {null, ViewKind.RELATIVE_LAYOUT, ViewKind.CUSTOM}) {
                AndroidAttributeTables.validateIncludeLayoutAttrAllowed(relAttr, ok, "a.xml", 4);
            }
            assertIncludeAttrRejected(relAttr, ViewKind.LINEAR_LAYOUT);
        }

        // Unknown layout_* rejected for every parent
        assertIncludeAttrRejected(unknown, ViewKind.LINEAR_LAYOUT);

        // End-to-end <include> with layout_gravity/weight/relative rules in matching vs mismatched
        // parents
        final Map<String, String> includes = Map.of("leaf", LEAF_XML);
        final String okIncludeXml =
                "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\">\n"
                        + "    <include layout=\"@layout/leaf\"\n"
                        + "        android:layout_width=\"0dp\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:layout_margin=\"4dp\"\n"
                        + "        android:layout_gravity=\"center\"\n"
                        + "        android:layout_weight=\"1\" />\n"
                        + "</LinearLayout>\n";
        assertThat(
                        LayoutCompiler.compileXml(
                                okIncludeXml,
                                "inc_ok",
                                "com.example.gen",
                                "IncOkFactory",
                                "com.example",
                                false,
                                includes::get))
                .contains("v1Lp.weight = 1f;");

        assertThatThrownBy(() ->
                        LayoutCompiler.compileXml(
                                "<FrameLayout"
                                    + " xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                                    + "    android:layout_width=\"match_parent\"\n"
                                    + "    android:layout_height=\"wrap_content\">\n"
                                    + "    <include layout=\"@layout/leaf\"\n"
                                    + "        android:layout_width=\"0dp\"\n"
                                    + "        android:layout_height=\"wrap_content\"\n"
                                    + "        android:layout_weight=\"1\" />\n"
                                    + "</FrameLayout>\n",
                                "inc_bad",
                                "com.example.gen",
                                "IncBadFactory",
                                "com.example",
                                false,
                                includes::get))
                .isInstanceOf(LayoutCompilationException.class)
                .hasMessageContaining("android:layout_weight");
    }

    @Test
    public void validatesAndroidAttributeAllowAndRejectMatrixAcrossAllWidgets() {
        // Parent layout_* rules
        assertAndroidAttrRejected(
                androidAttr("layout_gravity", "center"), ViewKind.VIEW, ViewKind.RELATIVE_LAYOUT);
        assertAndroidAttrRejected(
                androidAttr("layout_weight", "1"), ViewKind.VIEW, ViewKind.FRAME_LAYOUT);
        assertAndroidAttrRejected(
                androidAttr("layout_below", "@id/a"), ViewKind.VIEW, ViewKind.LINEAR_LAYOUT);
        assertAndroidAttrRejected(
                androidAttr("layout_centerInParent", "true"),
                ViewKind.VIEW,
                ViewKind.LINEAR_LAYOUT);
        assertAndroidAttrRejected(
                androidAttr("layout_alignWithParentIfMissing", "true"),
                ViewKind.VIEW,
                ViewKind.LINEAR_LAYOUT);

        // Allowed on CUSTOM parent
        AndroidAttributeTables.validateAndroidAttributeAllowed(
                androidAttr("layout_gravity", "center"),
                ViewKind.VIEW,
                ViewKind.CUSTOM,
                "View",
                "a.xml",
                1);
        AndroidAttributeTables.validateAndroidAttributeAllowed(
                androidAttr("layout_weight", "1"),
                ViewKind.VIEW,
                ViewKind.CUSTOM,
                "View",
                "a.xml",
                1);
        AndroidAttributeTables.validateAndroidAttributeAllowed(
                androidAttr("layout_below", "@id/a"),
                ViewKind.VIEW,
                ViewKind.CUSTOM,
                "View",
                "a.xml",
                1);

        // Widget-specific allowed on CUSTOM, rejected on mismatched built-ins
        for (final XmlAttribute attr :
                new XmlAttribute[] {
                    androidAttr("clipToPadding", "false"),
                    androidAttr("gravity", "center"),
                    androidAttr("orientation", "vertical"),
                    androidAttr("fillViewport", "true"),
                    androidAttr("scaleType", "center"),
                    androidAttr("text", "hi"),
                    androidAttr("inputType", "text"),
                    androidAttr("checked", "true"),
                    androidAttr("progress", "10")
                }) {
            AndroidAttributeTables.validateAndroidAttributeAllowed(
                    attr,
                    ViewKind.CUSTOM,
                    ViewKind.LINEAR_LAYOUT,
                    "com.example.Custom",
                    "a.xml",
                    1);
        }

        assertAndroidAttrRejected(
                androidAttr("gravity", "center"), ViewKind.FRAME_LAYOUT, ViewKind.LINEAR_LAYOUT);
        assertAndroidAttrRejected(
                androidAttr("fillViewport", "true"), ViewKind.FRAME_LAYOUT, ViewKind.LINEAR_LAYOUT);
        assertAndroidAttrRejected(
                androidAttr("scaleType", "center"), ViewKind.VIEW, ViewKind.LINEAR_LAYOUT);
        assertAndroidAttrRejected(androidAttr("text", "hi"), ViewKind.VIEW, ViewKind.LINEAR_LAYOUT);
        assertAndroidAttrRejected(
                androidAttr("progress", "10"), ViewKind.VIEW, ViewKind.LINEAR_LAYOUT);
        assertAndroidAttrRejected(
                androidAttr("unknownAttr", "1"), ViewKind.CUSTOM, ViewKind.LINEAR_LAYOUT);
    }

    @Test
    public void coversTextViewCompoundDrawablesTypefaceEllipsizeAndTextValidation()
            throws IOException {
        final String xml =
                "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:orientation=\"vertical\">\n"
                        // Dynamic singleLine @bool on TextView and CustomTextView
                        + "    <TextView android:layout_width=\"wrap_content\""
                        + " android:layout_height=\"wrap_content\"\n"
                        + "        android:singleLine=\"@bool/compact_mode\" />\n"
                        + "    <mobi.parchment.CustomTextView"
                        + " android:layout_width=\"wrap_content\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:singleLine=\"@bool/compact_mode\"\n"
                        + "        android:textSize=\"?attr/sample_text_size\" />\n"
                        // Compound drawables: end-only, right-only, start+top+bottom,
                        // all-4-physical,
                        // bottom-only, top+bottom with @null
                        + "    <TextView android:layout_width=\"wrap_content\""
                        + " android:layout_height=\"wrap_content\"\n"
                        + "        android:drawableEnd=\"@drawable/suite_panel\" />\n"
                        + "    <TextView android:layout_width=\"wrap_content\""
                        + " android:layout_height=\"wrap_content\"\n"
                        + "        android:drawableRight=\"@drawable/suite_panel\" />\n"
                        + "    <TextView android:layout_width=\"wrap_content\""
                        + " android:layout_height=\"wrap_content\"\n"
                        + "        android:drawableStart=\"@drawable/suite_panel\"\n"
                        + "        android:drawableTop=\"@drawable/suite_panel\"\n"
                        + "        android:drawableBottom=\"@drawable/suite_panel\" />\n"
                        + "    <TextView android:layout_width=\"wrap_content\""
                        + " android:layout_height=\"wrap_content\"\n"
                        + "        android:drawableLeft=\"@drawable/suite_panel\"\n"
                        + "        android:drawableTop=\"@drawable/suite_panel\"\n"
                        + "        android:drawableRight=\"@drawable/suite_panel\"\n"
                        + "        android:drawableBottom=\"@drawable/suite_panel\" />\n"
                        + "    <TextView android:layout_width=\"wrap_content\""
                        + " android:layout_height=\"wrap_content\"\n"
                        + "        android:drawableBottom=\"@drawable/suite_panel\" />\n"
                        + "    <TextView android:layout_width=\"wrap_content\""
                        + " android:layout_height=\"wrap_content\"\n"
                        + "        android:drawableTop=\"@drawable/suite_panel\"\n"
                        + "        android:drawableBottom=\"@null\" />\n"
                        // text="@null", fontFamily="@string/row_desc", fontFamily without textStyle
                        + "    <TextView android:layout_width=\"wrap_content\""
                        + " android:layout_height=\"wrap_content\"\n"
                        + "        android:text=\"@null\"\n"
                        + "        android:fontFamily=\"@string/row_desc\" />\n"
                        + "    <TextView android:layout_width=\"wrap_content\""
                        + " android:layout_height=\"wrap_content\"\n"
                        + "        android:fontFamily=\"monospace\" />\n"
                        + "</LinearLayout>\n";

        final String generated = compileAndVerify("tv_coverage", "TvCoverageFactory", xml);
        assertThat(generated)
                .contains("if (v1SingleLine) {")
                .contains("if (v2SingleLine && !(v2SingleLineView instanceof EditText)) {")
                .contains("v9.setText(null);")
                .contains("Typeface.create(context.getString(R.string.row_desc), Typeface.NORMAL)")
                .contains("v10.setTypeface(Typeface.create(\"monospace\", Typeface.NORMAL));");

        // TextView strict rejections
        CompilerTestHarness.assertStrictFailure(
                textViewWith("android:ellipsize=\"bogus\""), "bad.xml:", "android:ellipsize");
        CompilerTestHarness.assertStrictFailure(
                textViewWith(
                        "android:drawableEnd=\"@drawable/suite_panel\""
                                + " android:drawableRight=\"@drawable/suite_panel\""),
                "bad.xml:",
                "Cannot mix relative");
        CompilerTestHarness.assertStrictFailure(
                textViewWith("android:text=\"?attr/sample_text_size\""),
                "bad.xml:",
                "android:text");
        CompilerTestHarness.assertStrictFailure(
                textViewWith("android:text=\"@dimen/suite_space_md\""), "bad.xml:", "android:text");
        CompilerTestHarness.assertStrictFailure(
                textViewWith("android:textColor=\"not_a_color\""), "bad.xml:", "android:textColor");
        CompilerTestHarness.assertStrictFailure(
                textViewWith("android:fontFamily=\"@android:font/roboto\""),
                "bad.xml:",
                "require API 26+");
        CompilerTestHarness.assertStrictFailure(
                textViewWith("android:fontFamily=\"\""), "bad.xml:", "android:fontFamily");
        CompilerTestHarness.assertStrictFailure(
                textViewWith("android:fontFamily=\"?attr/sample_text_size\""),
                "bad.xml:",
                "android:fontFamily");
        CompilerTestHarness.assertStrictFailure(
                textViewWith("android:fontFamily=\"@dimen/suite_space_md\""),
                "bad.xml:",
                "android:fontFamily");
    }

    @Test
    public void coversBaseViewImageViewCompoundViewAndLayoutParamsEdgeBranches()
            throws IOException {
        final String xml =
                "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:layout_gravity=\"center\"\n"
                        + "    android:layout_below=\"@id/title\"\n"
                        + "    android:orientation=\"vertical\">\n"
                        // Dynamic style on non-defStyleAttr View and ProgressBar
                        + "    <View style=\"?attr/sample_text_size\"\n"
                        + "        android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:visibility=\"invisible\"\n"
                        + "        android:importantForAccessibility=\"auto\" />\n"
                        + "    <ProgressBar style=\"?attr/sample_text_size\"\n"
                        + "        android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:importantForAccessibility=\"no\" />\n"
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:importantForAccessibility=\"noHideDescendants\"\n"
                        + "        android:foreground=\"#22000000\" />\n"
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:foregroundGravity=\"center\" />\n"
                        // FrameLayout foreground-only and foregroundGravity-only
                        + "    <FrameLayout android:layout_width=\"1dp\""
                        + " android:layout_height=\"1dp\"\n"
                        + "        android:foreground=\"#33000000\" />\n"
                        + "    <FrameLayout android:layout_width=\"1dp\""
                        + " android:layout_height=\"1dp\"\n"
                        + "        android:foregroundGravity=\"fill\" />\n"
                        // Custom container with foreground-only, foregroundGravity-only, trivial
                        // minWidth, and plain child + child with relative rule
                        + "    <mobi.parchment.ui.widget.TideCard android:layout_width=\"1dp\"\n"
                        + "        android:layout_height=\"1dp\"\n"
                        + "        android:foreground=\"#44000000\"\n"
                        + "        android:minWidth=\"12px\">\n"
                        + "        <View android:layout_width=\"1dp\" android:layout_height=\"1dp\""
                        + " />\n"
                        + "        <View android:layout_width=\"1dp\""
                        + " android:layout_height=\"1dp\"\n"
                        + "            android:layout_alignParentTop=\"@bool/is_tv\" />\n"
                        + "    </mobi.parchment.ui.widget.TideCard>\n"
                        + "    <mobi.parchment.ui.widget.TideCard android:layout_width=\"1dp\"\n"
                        + "        android:layout_height=\"1dp\"\n"
                        + "        android:foregroundGravity=\"center\" />\n"
                        // TextView with trivial minWidth
                        + "    <TextView android:layout_width=\"1dp\""
                        + " android:layout_height=\"1dp\"\n"
                        + "        android:minWidth=\"12px\" />\n"
                        // ImageView src=@null, tint=@null; custom CoastImage tint=#FF0000
                        + "    <ImageView android:layout_width=\"1dp\""
                        + " android:layout_height=\"1dp\"\n"
                        + "        android:src=\"@null\" android:tint=\"@null\" />\n"
                        + "    <mobi.parchment.ui.widget.CoastImage android:layout_width=\"1dp\"\n"
                        + "        android:layout_height=\"1dp\" android:tint=\"#FF0000\" />\n"
                        // CheckBox button=@null and button=#00FF00
                        + "    <CheckBox android:layout_width=\"wrap_content\""
                        + " android:layout_height=\"wrap_content\"\n"
                        + "        android:button=\"@null\" />\n"
                        + "    <CheckBox android:layout_width=\"wrap_content\""
                        + " android:layout_height=\"wrap_content\"\n"
                        + "        android:button=\"#00FF00\" />\n"
                        + "</LinearLayout>\n";

        final String generated = compileAndVerify("emitters_edge", "EmittersEdgeFactory", xml);
        assertThat(generated)
                .contains("final ViewGroup.LayoutParams rootLp = createRootLayoutParams(")
                .contains("v1Style != 0 ? new View(context, null, 0, v1Style) : new View(context)")
                .contains("createStyledProgressBar(context, v2Style)")
                .contains("v1.setVisibility(View.INVISIBLE);")
                .contains("v1.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);")
                .contains("v2.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);")
                .contains("View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS")
                .contains("v7.addView(v8, createChildLayoutParams(v7, dpToPx(context, 1f),")
                .contains("if (context.getResources().getBoolean(R.bool.is_tv)) {")
                .contains("v12.setImageDrawable(null);")
                .contains("v12.setImageTintList(null);")
                .contains("if (v13.getImageTintMode() == null) {")
                .contains("v14.setButtonDrawable(null);")
                .contains("v15.setButtonDrawable(new ColorDrawable(0xFF00FF00));");

        // Strict invalid-value rejections across BaseView/ImageView/CompoundView/WidgetEmitters
        CompilerTestHarness.assertStrictFailure(
                viewWith("android:layoutDirection=\"diagonal\""),
                "bad.xml:",
                "android:layoutDirection");
        CompilerTestHarness.assertStrictFailure(
                "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "    android:orientation=\"diagonal\" />\n",
                "bad.xml:",
                "android:orientation");
        CompilerTestHarness.assertStrictFailure(
                viewWith("android:visibility=\"hidden\""), "bad.xml:", "android:visibility");
        CompilerTestHarness.assertStrictFailure(
                viewWith("android:importantForAccessibility=\"maybe\""),
                "bad.xml:",
                "android:importantForAccessibility");
        CompilerTestHarness.assertStrictFailure(
                viewWith("android:textAlignment=\"diagonal\""),
                "bad.xml:",
                "android:textAlignment");
        CompilerTestHarness.assertStrictFailure(
                viewWith("android:background=\"plain_bg\""), "bad.xml:", "android:background");
        CompilerTestHarness.assertStrictFailure(
                "<ImageView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "    android:scaleType=\"stretch\" />\n",
                "bad.xml:",
                "android:scaleType");
        CompilerTestHarness.assertStrictFailure(
                "<ImageView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "    android:src=\"plain_src\" />\n",
                "bad.xml:",
                "android:src");
        CompilerTestHarness.assertStrictFailure(
                "<ImageView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "    android:tint=\"plain_tint\" />\n",
                "bad.xml:",
                "android:tint");
        CompilerTestHarness.assertStrictFailure(
                "<CheckBox xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "    android:button=\"plain_btn\" />\n",
                "bad.xml:",
                "android:button");
        CompilerTestHarness.assertStrictFailure(
                "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    foo=\"bar\" android:layout_width=\"1dp\""
                        + " android:layout_height=\"1dp\" />\n",
                "bad.xml:",
                "Unsupported attribute 'foo'");
        CompilerTestHarness.assertStrictFailure(
                "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_height=\"1dp\" />\n",
                "bad.xml:",
                "Missing required android:layout_width or android:layout_height");
        CompilerTestHarness.assertStrictFailure(
                "<com.class.BadView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"1dp\" android:layout_height=\"1dp\" />\n",
                "bad.xml:",
                "Invalid custom view class name");

        // Same package as TypedViewFactory & rPackage omits redundant imports in both normal and
        // fallback emitters
        final String samePkgNormal =
                LayoutCompiler.compileXml(
                        "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                                + "    android:id=\"@+id/title\"\n"
                                + "    android:layout_width=\"1dp\""
                                + " android:layout_height=\"1dp\" />\n",
                        "same_pkg",
                        AndroidAttributeTables.TYPED_VIEW_FACTORY_PACKAGE,
                        "SamePkgFactory",
                        AndroidAttributeTables.TYPED_VIEW_FACTORY_PACKAGE,
                        false);
        assertThat(samePkgNormal)
                .doesNotContain("import mobi.parchment.widget.adapterview.TypedViewFactory;")
                .doesNotContain("import mobi.parchment.widget.adapterview.R;");

        final String samePkgFallback =
                LayoutJavaGenerator.generateInflaterFallback(
                        "same_pkg",
                        AndroidAttributeTables.TYPED_VIEW_FACTORY_PACKAGE,
                        "SamePkgFallbackFactory",
                        AndroidAttributeTables.TYPED_VIEW_FACTORY_PACKAGE);
        assertThat(samePkgFallback)
                .doesNotContain("import mobi.parchment.widget.adapterview.TypedViewFactory;")
                .doesNotContain("import mobi.parchment.widget.adapterview.R;");
    }

    private String compileAndVerify(
            final String layoutName, final String className, final String xml) throws IOException {
        final String generated =
                LayoutCompiler.compileXml(
                        xml,
                        layoutName,
                        "mobi.parchment.sample.generated",
                        className,
                        "mobi.parchment.sample",
                        false);
        CompilerTestHarness.compileGeneratedJavaWithXlintWerror(
                tempFolder, "mobi.parchment.sample.generated", className, generated);
        return generated;
    }

    private static XmlAttribute androidAttr(final String local, final String value) {
        return new XmlAttribute(
                AndroidAttributeTables.ANDROID_NS, local, "android:" + local, value);
    }

    private static void assertIncludeAttrRejected(
            final XmlAttribute attr, final ViewKind parentKind) {
        assertThatThrownBy(() ->
                        AndroidAttributeTables.validateIncludeLayoutAttrAllowed(
                                attr, parentKind, "a.xml", 1))
                .isInstanceOf(LayoutCompilationException.class);
    }

    private static void assertAndroidAttrRejected(
            final XmlAttribute attr, final ViewKind kind, final ViewKind parentKind) {
        assertThatThrownBy(() ->
                        AndroidAttributeTables.validateAndroidAttributeAllowed(
                                attr, kind, parentKind, "Tag", "a.xml", 1))
                .isInstanceOf(LayoutCompilationException.class);
    }

    private static String viewWith(final String attrSnippet) {
        return "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                + "    android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                + "    "
                + attrSnippet
                + " />\n";
    }

    private static String textViewWith(final String attrSnippet) {
        return "<TextView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                + "    android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                + "    "
                + attrSnippet
                + " />\n";
    }
}
