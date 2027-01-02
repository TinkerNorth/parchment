// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.Test;

/**
 * Tests strict-mode rejection of unsupported elements, attributes, API 23-35 constructs, child
 * arity violations, and invalid attribute values with exact file/line diagnostics.
 */
public final class LayoutCompilerStrictRejectionTest {
    @Test
    public void strictModeRejectsUnsupportedElementsWithExactFileAndLine() {
        CompilerTestHarness.assertStrictFailure(
                "<include xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    layout=\"@layout/other\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\" />\n",
                "bad.xml:4:",
                "Unsupported layout element <include>");

        CompilerTestHarness.assertStrictFailure(
                "<merge xmlns:android=\"http://schemas.android.com/apk/res/android\" />\n",
                "bad.xml:1:",
                "Unsupported layout element <merge>");

        CompilerTestHarness.assertStrictFailure(
                "<ViewGroup xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\" />\n",
                "bad.xml:3:",
                "Unsupported layout element <ViewGroup>");

        CompilerTestHarness.assertStrictFailure(
                "<fragment xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\" />\n",
                "bad.xml:3:",
                "Unsupported layout element <fragment>");

        CompilerTestHarness.assertStrictFailure(
                "<WebView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\" />\n",
                "bad.xml:3:",
                "Unsupported view element <WebView>");

        CompilerTestHarness.assertStrictFailure(
                "<TextView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\">\n"
                        + "    <View android:layout_width=\"1dp\""
                        + " android:layout_height=\"1dp\" />\n"
                        + "</TextView>\n",
                "bad.xml:3:",
                "does not support child elements");
    }

    @Test
    public void strictModeRejectsUnsupportedAttributesAndApi26AndInvalidValues() {
        CompilerTestHarness.assertStrictFailure(
                "<mobi.parchment.ui.widget.TideCard"
                        + " xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    style=\"@style/SuitePanel\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\" />\n",
                "bad.xml:4:",
                "Unsupported attribute 'style' on custom view");

        CompilerTestHarness.assertStrictFailure(
                "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    xmlns:app=\"http://schemas.android.com/apk/res-auto\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    app:customAttr=\"true\" />\n",
                "bad.xml:5:",
                "Unsupported attribute 'app:customAttr'");

        CompilerTestHarness.assertStrictFailure(
                "<TextView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:fontFamily=\"@font/inter_regular\" />\n",
                "bad.xml:4:",
                "require API 26+");

        CompilerTestHarness.assertStrictFailure(
                "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:focusable=\"auto\" />\n",
                "bad.xml:4:",
                "requires API 26+");

        CompilerTestHarness.assertStrictFailure(
                "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"-10dp\"\n"
                        + "    android:layout_height=\"wrap_content\" />\n",
                "bad.xml:3:",
                "android:layout_width");

        CompilerTestHarness.assertStrictFailure(
                "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"12pt\"\n"
                        + "    android:layout_height=\"wrap_content\" />\n",
                "bad.xml:3:",
                "android:layout_width");

        CompilerTestHarness.assertStrictFailure(
                "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:background=\"#12345\" />\n",
                "bad.xml:4:",
                "android:background");

        CompilerTestHarness.assertStrictFailure(
                "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:background=\"#12g456\" />\n",
                "bad.xml:4:",
                "android:background");

        final String hexColors =
                LayoutCompiler.compileXml(
                        "<LinearLayout"
                                + " xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                                + "    android:layout_width=\"match_parent\"\n"
                                + "    android:layout_height=\"wrap_content\"\n"
                                + "    android:background=\"#abc\">\n"
                                + "    <View android:layout_width=\"1dp\""
                                + " android:layout_height=\"1dp\" android:background=\"#80fA\" />\n"
                                + "    <View android:layout_width=\"1dp\""
                                + " android:layout_height=\"1dp\" android:background=\"#1a2B3c\""
                                + " />\n"
                                + "    <View android:layout_width=\"1dp\""
                                + " android:layout_height=\"1dp\" android:background=\"#89AbCdEf\""
                                + " />\n"
                                + "</LinearLayout>\n",
                        "hex_colors",
                        "mobi.parchment.generated",
                        "HexColorsFactory",
                        "mobi.parchment.sample",
                        false);
        assertThat(hexColors)
                .contains("root.setBackgroundColor(0xFFAABBCC);")
                .contains("v1.setBackgroundColor(0x8800FFAA);")
                .contains("v2.setBackgroundColor(0xFF1A2B3C);")
                .contains("v3.setBackgroundColor(0x89ABCDEF);");

        CompilerTestHarness.assertStrictFailure(
                "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:id=\"@+id/class\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\" />\n",
                "bad.xml:4:",
                "android:id");

        CompilerTestHarness.assertStrictFailure(
                "<FrameLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:orientation=\"vertical\" />\n",
                "bad.xml:4:",
                "Unsupported attribute 'android:orientation'");

        CompilerTestHarness.assertStrictFailure(
                "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\" />\n",
                "bad.xml:2:",
                "Missing required android:layout_width or android:layout_height");
    }

    @Test
    public void strictModeRejectsApi23Through35AndWidgetChildAndAttrErrors() {
        CompilerTestHarness.assertStrictFailure(
                "<TextView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:breakStrategy=\"high_quality\" />\n",
                "bad.xml:4:",
                "requires API 23+");

        CompilerTestHarness.assertStrictFailure(
                "<ProgressBar xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:minHeight=\"12dp\" />\n",
                "bad.xml:4:",
                "requires API 29+");

        CompilerTestHarness.assertStrictFailure(
                "<ProgressBar xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:minWidth=\"12dp\" />\n",
                "bad.xml:4:",
                "requires API 29+");

        CompilerTestHarness.assertStrictFailure(
                "<EditText xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:inputType=\"textEnableTextConversionSuggestions\" />\n",
                "bad.xml:4:",
                "requires API 33+");

        CompilerTestHarness.assertStrictFailure(
                "<EditText xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:inputType=\"textEnableTextSuggestionSelected\" />\n",
                "bad.xml:4:",
                "requires API 35+");

        CompilerTestHarness.assertStrictFailure(
                "<EditText xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:imeOptions=\"flagNoPersonalizedLearning\" />\n",
                "bad.xml:4:",
                "requires API 26+");

        CompilerTestHarness.assertStrictFailure(
                "<FrameLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:foregroundGravity=\"start\" />\n",
                "bad.xml:4:",
                "android:foregroundGravity");

        CompilerTestHarness.assertStrictFailure(
                "<TextView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:drawableStart=\"@drawable/suite_panel\"\n"
                        + "    android:drawableLeft=\"@drawable/suite_panel\" />\n",
                "bad.xml:5:",
                "Cannot mix relative");

        CompilerTestHarness.assertStrictFailure(
                "<ScrollView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"match_parent\">\n"
                        + "    <View android:layout_width=\"match_parent\""
                        + " android:layout_height=\"1dp\" />\n"
                        + "    <View android:layout_width=\"match_parent\""
                        + " android:layout_height=\"1dp\" />\n"
                        + "</ScrollView>\n",
                "bad.xml:3:",
                "can host at most 1 direct child");

        CompilerTestHarness.assertStrictFailure(
                "<HorizontalScrollView"
                        + " xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\">\n"
                        + "    <View android:layout_width=\"1dp\""
                        + " android:layout_height=\"1dp\" />\n"
                        + "    <View android:layout_width=\"1dp\""
                        + " android:layout_height=\"1dp\" />\n"
                        + "</HorizontalScrollView>\n",
                "bad.xml:3:",
                "can host at most 1 direct child");

        CompilerTestHarness.assertStrictFailure(
                "<TextView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:clipToPadding=\"false\" />\n",
                "bad.xml:4:",
                "Unsupported attribute 'android:clipToPadding'");

        CompilerTestHarness.assertStrictFailure(
                "<Button xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"wrap_content\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:checked=\"true\" />\n",
                "bad.xml:4:",
                "Unsupported attribute 'android:checked'");

        CompilerTestHarness.assertStrictFailure(
                "<Button xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"wrap_content\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:inputType=\"text\" />\n",
                "bad.xml:4:",
                "Unsupported attribute 'android:inputType'");
    }
}
