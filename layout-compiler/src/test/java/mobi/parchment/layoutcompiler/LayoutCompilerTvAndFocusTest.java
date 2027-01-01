// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Tests Android TV focus navigation, transform pivot/scale, {@code stateListAnimator}, {@code
 * @bool} references, and strict rejection of unsupported TV/focus attributes.
 */
public final class LayoutCompilerTvAndFocusTest {
    @Rule public final TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void compilesAndroidTvFocusTransformAnimatorAndBoolRefAttributesCleanly()
            throws IOException {
        final String xml =
                "<FrameLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                    + "    android:id=\"@+id/root_row\"\n"
                    + "    android:layout_width=\"match_parent\"\n"
                    + "    android:layout_height=\"wrap_content\"\n"
                    + "    android:descendantFocusability=\"afterDescendants\"\n"
                    + "    android:addStatesFromChildren=\"@bool/is_tv\"\n"
                    + "    android:clipChildren=\"false\"\n"
                    + "    android:focusable=\"@bool/is_tv\"\n"
                    + "    android:focusableInTouchMode=\"@android:bool/config_showNavigationBar\"\n"
                    + "    android:longClickable=\"true\"\n"
                    + "    android:nextFocusLeft=\"@id/avatar\"\n"
                    + "    android:nextFocusRight=\"@id/title\"\n"
                    + "    android:nextFocusUp=\"@+id/subtitle\"\n"
                    + "    android:nextFocusDown=\"@android:id/list\"\n"
                    + "    android:nextFocusForward=\"@id/root_row\"\n"
                    + "    android:stateListAnimator=\"@animator/tv_card_focus_lift\"\n"
                    + "    android:scaleX=\"1.05\"\n"
                    + "    android:scaleY=\"1.05\"\n"
                    + "    android:transformPivotX=\"16dp\"\n"
                    + "    android:transformPivotY=\"@dimen/suite_space_md\">\n"
                    + "    <LinearLayout\n"
                    + "        android:layout_width=\"match_parent\"\n"
                    + "        android:layout_height=\"wrap_content\"\n"
                    + "        android:descendantFocusability=\"beforeDescendants\"\n"
                    + "        android:addStatesFromChildren=\"true\"\n"
                    + "        android:stateListAnimator=\"@null\">\n"
                    + "        <TextView\n"
                    + "            android:id=\"@+id/title\"\n"
                    + "            android:layout_width=\"wrap_content\"\n"
                    + "            android:layout_height=\"wrap_content\"\n"
                    + "            android:singleLine=\"@bool/compact_mode\"\n"
                    + "            android:textAllCaps=\"@bool/is_tv\"\n"
                    + "            android:transformPivotX=\"-4dp\"\n"
                    + "            android:transformPivotY=\"0dp\"\n"
                    + "            android:stateListAnimator=\"@android:animator/fade_in\" />\n"
                    + "        <ProgressBar\n"
                    + "            android:layout_width=\"wrap_content\"\n"
                    + "            android:layout_height=\"wrap_content\"\n"
                    + "            android:indeterminate=\"@bool/is_tv\"\n"
                    + "            android:max=\"100\"\n"
                    + "            android:progress=\"20\" />\n"
                    + "    </LinearLayout>\n"
                    + "    <RelativeLayout\n"
                    + "        android:layout_width=\"match_parent\"\n"
                    + "        android:layout_height=\"wrap_content\"\n"
                    + "        android:descendantFocusability=\"blocksDescendants\">\n"
                    + "        <View\n"
                    + "            android:id=\"@+id/avatar\"\n"
                    + "            android:layout_width=\"20dp\"\n"
                    + "            android:layout_height=\"20dp\"\n"
                    + "            android:layout_centerInParent=\"@bool/is_tv\" />\n"
                    + "    </RelativeLayout>\n"
                    + "</FrameLayout>\n";

        final String generated =
                LayoutCompiler.compileXml(
                        xml,
                        "tv_card",
                        "mobi.parchment.sample.generated",
                        "TvCardFactory",
                        "mobi.parchment.sample",
                        false);

        assertThat(generated)
                .contains("import android.animation.AnimatorInflater;")
                .contains("root.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);")
                .contains(
                        "root.setAddStatesFromChildren(context.getResources().getBoolean("
                                + "R.bool.is_tv));")
                .contains("root.setFocusable(context.getResources().getBoolean(R.bool.is_tv));")
                .contains(
                        "root.setFocusableInTouchMode(context.getResources().getBoolean("
                                + "android.R.bool.config_showNavigationBar));")
                .contains("root.setLongClickable(true);")
                .contains("root.setNextFocusLeftId(R.id.avatar);")
                .contains("root.setNextFocusRightId(R.id.title);")
                .contains("root.setNextFocusUpId(R.id.subtitle);")
                .contains("root.setNextFocusDownId(android.R.id.list);")
                .contains("root.setNextFocusForwardId(R.id.root_row);")
                .contains(
                        "root.setStateListAnimator(AnimatorInflater.loadStateListAnimator("
                                + "context, R.animator.tv_card_focus_lift));")
                .contains("root.setScaleX(1.05f);")
                .contains("root.setScaleY(1.05f);")
                .contains("root.setPivotX(dpToPxFloat(context, 16f));")
                .contains(
                        "root.setPivotY(context.getResources().getDimension("
                                + "R.dimen.suite_space_md));")
                .contains("v1.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);")
                .contains("v1.setAddStatesFromChildren(true);")
                .contains("v1.setStateListAnimator(null);")
                .contains("v2.setPivotX(dpToPxFloat(context, -4f));")
                .contains("v2.setPivotY(0f);")
                .contains(
                        "v2.setStateListAnimator(AnimatorInflater.loadStateListAnimator("
                                + "context, android.R.animator.fade_in));")
                .contains(
                        "final boolean v2SingleLine = context.getResources().getBoolean("
                                + "R.bool.compact_mode);")
                .contains(
                        "final boolean v2AllCaps = context.getResources().getBoolean("
                                + "R.bool.is_tv);")
                .contains(
                        "final boolean v3Indeterminate = context.getResources().getBoolean("
                                + "R.bool.is_tv);")
                .contains("v4.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);")
                .contains(
                        "if (context.getResources().getBoolean(R.bool.is_tv)) {\n"
                                + "            v5Lp.addRule(RelativeLayout.CENTER_IN_PARENT);\n"
                                + "        }");

        // focusable MUST be emitted before focusableInTouchMode.
        assertThat(generated.indexOf("root.setFocusable("))
                .isLessThan(generated.indexOf("root.setFocusableInTouchMode("));

        CompilerTestHarness.compileGeneratedJavaWithXlintWerror(
                tempFolder, "mobi.parchment.sample.generated", "TvCardFactory", generated);
    }

    @Test
    public void rejectsDefaultFocusHighlightEnabledAndInvalidTvAttributeValues() {
        CompilerTestHarness.assertStrictFailure(
                "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:defaultFocusHighlightEnabled=\"false\" />\n",
                "bad.xml:4:",
                "Unsupported attribute 'android:defaultFocusHighlightEnabled' (requires API 26+)");

        CompilerTestHarness.assertStrictFailure(
                "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:descendantFocusability=\"invalidMode\" />\n",
                "bad.xml:4:",
                "android:descendantFocusability");

        CompilerTestHarness.assertStrictFailure(
                "<TextView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"wrap_content\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:descendantFocusability=\"afterDescendants\" />\n",
                "bad.xml:4:",
                "Unsupported attribute 'android:descendantFocusability' on <TextView>");

        CompilerTestHarness.assertStrictFailure(
                "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"wrap_content\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:addStatesFromChildren=\"true\" />\n",
                "bad.xml:4:",
                "Unsupported attribute 'android:addStatesFromChildren' on <View>");

        CompilerTestHarness.assertStrictFailure(
                "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"wrap_content\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:stateListAnimator=\"@drawable/suite_panel\" />\n",
                "bad.xml:4:",
                "android:stateListAnimator");

        CompilerTestHarness.assertStrictFailure(
                "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"wrap_content\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:focusable=\"@bool/class\" />\n",
                "bad.xml:4:",
                "android:focusable");
    }
}
