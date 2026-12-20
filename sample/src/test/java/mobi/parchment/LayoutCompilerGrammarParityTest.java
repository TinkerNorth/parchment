// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.test.core.app.ApplicationProvider;
import mobi.parchment.generated.ArchivePrintRowFactory;
import mobi.parchment.generated.PrintSelectionTileFactory;
import mobi.parchment.generated.test.CompilerGrammarIncludeHostFactory;
import mobi.parchment.generated.test.CompilerGrammarNegLineSpacingFactory;
import mobi.parchment.generated.test.CompilerGrammarTextRoundingFactory;
import mobi.parchment.generated.test.CompilerGrammarThemeAttrsFactory;
import mobi.parchment.generated.test.CompilerGrammarWidgetsFactory;
import mobi.parchment.generated.test.CompilerGrammarZeroTaFactory;
import mobi.parchment.sample.R;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
public final class LayoutCompilerGrammarParityTest {
    private static final int[] STATE_PRESSED =
            new int[] {android.R.attr.state_enabled, android.R.attr.state_pressed};
    private static final int[] STATE_DISABLED = new int[] {-android.R.attr.state_enabled};
    private static final int[] STATE_ENABLED = new int[] {android.R.attr.state_enabled};

    @Test
    @Config(sdk = Build.VERSION_CODES.N, qualifiers = "w360dp-h800dp-mdpi")
    public void allEightNewViewsAndExpandedAttributesMatchLayoutInflaterOnApi24() {
        assertWidgetsParity(false);
    }

    @Test
    @Config(sdk = 37, qualifiers = "w360dp-h800dp-mdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void allEightNewViewsAndExpandedAttributesMatchLayoutInflaterAndPixelsOnApi37() {
        assertWidgetsParity(true);
    }

    @Test
    @Config(sdk = Build.VERSION_CODES.N, qualifiers = "w360dp-h800dp-mdpi")
    public void themeAttrResolutionMatchesLayoutInflaterOnApi24() {
        assertThemeAttrsParity(false);
    }

    @Test
    @Config(sdk = 37, qualifiers = "w360dp-h800dp-mdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void themeAttrResolutionMatchesLayoutInflaterAndPixelsOnApi37() {
        assertThemeAttrsParity(true);
    }

    @Test
    @Config(sdk = 37, qualifiers = "w360dp-h800dp-hdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void themeAttrTextSizeMatchesLayoutInflaterRoundingAtFractionalScale() {
        RuntimeEnvironment.setFontScale(1.3f);
        assertThemeAttrsParity(true);
        final Context context = themedContext();
        final FrameLayout parent = new FrameLayout(context);
        final FrameLayout inflated =
                (FrameLayout)
                        LayoutInflater.from(context)
                                .inflate(R.layout.compiler_grammar_theme_attrs, parent, false);
        final FrameLayout compiled =
                (FrameLayout)
                        CompilerGrammarThemeAttrsFactory.INSTANCE.createView(context, parent, 0);
        final TextView compiledCustom = compiled.findViewById(R.id.grammar_theme_text_custom);
        final TextView inflatedCustom = inflated.findViewById(R.id.grammar_theme_text_custom);
        final float unroundedPx =
                context.getResources().getDimension(R.dimen.compiler_grammar_text_size);
        final float compiledSize = compiledCustom.getTextSize();
        assertThat(unroundedPx).isNotEqualTo((float) Math.rint(unroundedPx));
        assertThat(compiledSize)
                .isEqualTo(inflatedCustom.getTextSize())
                .isEqualTo((float) Math.rint(compiledSize));
    }

    @Test
    @Config(sdk = Build.VERSION_CODES.N, qualifiers = "w411dp-h914dp-420dpi")
    public void textSizeAndLineSpacingExtraRoundingMatchesLayoutInflaterAt420dpiOnApi24() {
        assertTextRoundingParityAt420dpi(false);
    }

    @Test
    @Config(sdk = 37, qualifiers = "w411dp-h914dp-420dpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void textSizeAndLineSpacingExtraRoundingMatchesLayoutInflaterAndPixelsAt420dpiOnApi37() {
        assertTextRoundingParityAt420dpi(true);
        assertThemeAttrsParity(true);
    }

    @Test
    @Config(sdk = Build.VERSION_CODES.N, qualifiers = "w411dp-h914dp-420dpi")
    public void archivePrintRowAndPrintSelectionTileMatchLayoutInflaterAt420dpiOnApi24() {
        assertSampleFactoriesParityAt420dpi(false);
    }

    @Test
    @Config(sdk = 37, qualifiers = "w411dp-h914dp-420dpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void archivePrintRowAndPrintSelectionTileMatchLayoutInflaterAndPixelsAt420dpiOnApi37() {
        assertSampleFactoriesParityAt420dpi(true);
    }

    @Test
    @Config(sdk = Build.VERSION_CODES.N, qualifiers = "w360dp-h800dp-mdpi")
    public void staticIncludeAndMergeOverridesMatchLayoutInflaterOnApi24() {
        assertIncludeAndMergeParity(false);
    }

    @Test
    @Config(sdk = 37, qualifiers = "w360dp-h800dp-mdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void staticIncludeAndMergeOverridesMatchLayoutInflaterAndPixelsOnApi37() {
        assertIncludeAndMergeParity(true);
    }

    @Test
    @Config(sdk = Build.VERSION_CODES.N, qualifiers = "w360dp-h800dp-mdpi")
    public void api21RuntimeFallbackBranchesExecuteCleanlyWithoutApi23Calls() {
        final Context context = themedContext();
        final FrameLayout parent = new FrameLayout(context);
        final int expectedAccent = context.getColor(R.color.compiler_grammar_accent);
        final int expectedPressed = context.getColor(R.color.compiler_grammar_pressed);
        final int expectedDisabled = context.getColor(R.color.compiler_grammar_disabled);

        final int originalSdk = Build.VERSION.SDK_INT;
        ReflectionHelpers.setStaticField(
                Build.VERSION.class, "SDK_INT", Build.VERSION_CODES.LOLLIPOP);
        try {
            final LinearLayout widgetsRoot =
                    (LinearLayout)
                            CompilerGrammarWidgetsFactory.INSTANCE.createView(context, parent, 0);
            // Non-FrameLayout LinearLayout must skip View.setForeground on API 21-22.
            assertThat(widgetsRoot.getForeground()).isNull();
            // ScrollView extends FrameLayout, so API 1 FrameLayout.setForeground still runs.
            final ScrollView vScroll = widgetsRoot.findViewById(R.id.grammar_vscroll);
            assertThat(vScroll.getForeground()).isNotNull();
            assertThat(vScroll.getForegroundGravity())
                    .isEqualTo(Gravity.FILL_HORIZONTAL | Gravity.TOP);

            // API 21-22 XML selector parser for ImageButton tint.
            final ImageButton imgBtn = widgetsRoot.findViewById(R.id.grammar_image_btn);
            final ColorStateList tint = imgBtn.getImageTintList();
            assertThat(tint).isNotNull();
            assertThat(tint.getColorForState(STATE_ENABLED, 0)).isEqualTo(expectedAccent);
            assertThat(tint.getColorForState(STATE_PRESSED, 0)).isEqualTo(expectedPressed);
            assertThat(tint.getColorForState(STATE_DISABLED, 0)).isEqualTo(expectedDisabled);

            // API 21-22 theme attr textColor selector, tint selector, textAppearance fallback,
            // and FrameLayout foreground.
            final FrameLayout themeRoot =
                    (FrameLayout)
                            CompilerGrammarThemeAttrsFactory.INSTANCE.createView(
                                    context, parent, 0);
            assertThat(themeRoot.getForeground()).isNotNull();
            final TextView themeCustom = themeRoot.findViewById(R.id.grammar_theme_text_custom);
            final ColorStateList textColors = themeCustom.getTextColors();
            assertThat(textColors.getColorForState(STATE_ENABLED, 0)).isEqualTo(expectedAccent);
            assertThat(textColors.getColorForState(STATE_PRESSED, 0)).isEqualTo(expectedPressed);
            assertThat(textColors.getColorForState(STATE_DISABLED, 0)).isEqualTo(expectedDisabled);

            final TextView themeAndroid = themeRoot.findViewById(R.id.grammar_theme_text_android);
            final FrameLayout inflatedThemeRoot =
                    (FrameLayout)
                            LayoutInflater.from(context)
                                    .inflate(R.layout.compiler_grammar_theme_attrs, parent, false);
            final TextView inflatedThemeAndroid =
                    inflatedThemeRoot.findViewById(R.id.grammar_theme_text_android);
            assertThat(themeAndroid.getTypeface()).isEqualTo(inflatedThemeAndroid.getTypeface());
            assertThat(themeAndroid.getTextSize())
                    .isEqualTo(inflatedThemeAndroid.getTextSize())
                    .isEqualTo(15f);

            final ImageButton themeImg = themeRoot.findViewById(R.id.grammar_theme_img);
            final ColorStateList themeTint = themeImg.getImageTintList();
            assertThat(themeTint).isNotNull();
            assertThat(themeTint.getColorForState(STATE_PRESSED, 0)).isEqualTo(expectedPressed);

            // API 21-22 pre-O applyStyleLayoutParams inside <include> host.
            final LinearLayout includeRoot =
                    (LinearLayout)
                            CompilerGrammarIncludeHostFactory.INSTANCE.createView(
                                    context, parent, 0);
            assertThat(includeRoot.getChildCount()).isEqualTo(5);
            final LinearLayout.LayoutParams originalLp =
                    (LinearLayout.LayoutParams) includeRoot.getChildAt(0).getLayoutParams();
            assertThat(originalLp.leftMargin).isEqualTo(12);
            assertThat(originalLp.gravity).isEqualTo(Gravity.END);
            final LinearLayout.LayoutParams overriddenLp =
                    (LinearLayout.LayoutParams) includeRoot.getChildAt(2).getLayoutParams();
            assertThat(overriddenLp.leftMargin).isZero();
            assertThat(overriddenLp.topMargin).isEqualTo(4);

            // API 21-22 applyTextAppearance fallback honors 0px textSize (textSize >= 0).
            final FrameLayout zeroTaRoot =
                    (FrameLayout)
                            CompilerGrammarZeroTaFactory.INSTANCE.createView(context, parent, 0);
            final TextView zeroTaText = zeroTaRoot.findViewById(R.id.zero_ta_text);
            assertThat(zeroTaText.getTextSize()).isEqualTo(0f);
        } finally {
            ReflectionHelpers.setStaticField(Build.VERSION.class, "SDK_INT", originalSdk);
        }
    }

    private static void assertWidgetsParity(final boolean verifyPixels) {
        final Context context = themedContext();
        final FrameLayout parent = new FrameLayout(context);
        final LinearLayout inflated =
                (LinearLayout)
                        LayoutInflater.from(context)
                                .inflate(R.layout.compiler_grammar_widgets, parent, false);
        final LinearLayout compiled =
                (LinearLayout)
                        CompilerGrammarWidgetsFactory.INSTANCE.createView(context, parent, 0);

        assertThat(compiled.getId()).isEqualTo(inflated.getId());
        assertThat(compiled.getClipToPadding()).isFalse();
        assertThat(compiled.getClipToPadding()).isEqualTo(inflated.getClipToPadding());
        assertThat(compiled.getClipChildren()).isFalse();
        assertThat(compiled.getClipChildren()).isEqualTo(inflated.getClipChildren());
        assertThat(compiled.getForeground()).isNotNull();
        assertThat(inflated.getForeground()).isNotNull();
        assertThat(compiled.getForegroundGravity()).isEqualTo(inflated.getForegroundGravity());
        assertSameLayoutParams(compiled, inflated);
        assertSamePaddings(compiled, inflated);
        assertThat(compiled.getChildCount()).isEqualTo(inflated.getChildCount());

        // Styled Button (?android:attr/borderlessButtonStyle) + letterSpacing + minWidth
        final Button compiledStyledBtn = compiled.findViewById(R.id.grammar_button_styled);
        final Button inflatedStyledBtn = inflated.findViewById(R.id.grammar_button_styled);
        assertThat(compiledStyledBtn.getLetterSpacing())
                .isEqualTo(inflatedStyledBtn.getLetterSpacing());
        assertThat(compiledStyledBtn.getMinimumWidth())
                .isEqualTo(inflatedStyledBtn.getMinimumWidth());
        assertThat(compiledStyledBtn.getMinWidth()).isEqualTo(inflatedStyledBtn.getMinWidth());
        assertThat(compiledStyledBtn.getTextSize()).isEqualTo(inflatedStyledBtn.getTextSize());
        assertThat(compiledStyledBtn.getCurrentTextColor())
                .isEqualTo(inflatedStyledBtn.getCurrentTextColor());
        assertThat(compiledStyledBtn.getText().toString())
                .isEqualTo(inflatedStyledBtn.getText().toString());

        // Plain Button (minWidth + textAllCaps=false)
        final Button compiledPlainBtn = compiled.findViewById(R.id.grammar_button_plain);
        final Button inflatedPlainBtn = inflated.findViewById(R.id.grammar_button_plain);
        assertThat(compiledPlainBtn.getMinimumWidth())
                .isEqualTo(inflatedPlainBtn.getMinimumWidth());
        assertThat(compiledPlainBtn.getMinWidth()).isEqualTo(inflatedPlainBtn.getMinWidth());
        assertThat(compiledPlainBtn.getTransformationMethod()).isNull();
        assertThat(inflatedPlainBtn.getTransformationMethod()).isNull();

        // CheckBox (button + checked)
        final CheckBox compiledCheck = compiled.findViewById(R.id.grammar_checkbox);
        final CheckBox inflatedCheck = inflated.findViewById(R.id.grammar_checkbox);
        assertThat(compiledCheck.isChecked()).isTrue();
        assertThat(compiledCheck.isChecked()).isEqualTo(inflatedCheck.isChecked());
        assertThat(compiledCheck.getButtonDrawable()).isNotNull();
        assertThat(inflatedCheck.getButtonDrawable()).isNotNull();
        assertThat(compiledCheck.getText().toString())
                .isEqualTo(inflatedCheck.getText().toString());

        // RadioButton (checked)
        final RadioButton compiledRadio = compiled.findViewById(R.id.grammar_radiobutton);
        final RadioButton inflatedRadio = inflated.findViewById(R.id.grammar_radiobutton);
        assertThat(compiledRadio.isChecked()).isTrue();
        assertThat(compiledRadio.isChecked()).isEqualTo(inflatedRadio.isChecked());
        assertThat(compiledRadio.getText().toString())
                .isEqualTo(inflatedRadio.getText().toString());

        // TextView with relative compound drawables, maxEms/ems/minEms, labelFor, textAlignment,
        // and @string tag
        final TextView compiledRel = compiled.findViewById(R.id.grammar_label_relative);
        final TextView inflatedRel = inflated.findViewById(R.id.grammar_label_relative);
        assertSameNonNullSlots(
                compiledRel.getCompoundDrawablesRelative(),
                inflatedRel.getCompoundDrawablesRelative());
        assertThat(compiledRel.getCompoundDrawablePadding())
                .isEqualTo(inflatedRel.getCompoundDrawablePadding());
        assertThat(compiledRel.getMinEms()).isEqualTo(inflatedRel.getMinEms());
        assertThat(compiledRel.getMaxEms()).isEqualTo(inflatedRel.getMaxEms());
        assertThat(compiledRel.getLabelFor()).isEqualTo(R.id.grammar_edit_primary);
        assertThat(compiledRel.getLabelFor()).isEqualTo(inflatedRel.getLabelFor());
        assertThat(compiledRel.getTag()).isEqualTo("tagged-from-string");
        assertThat(compiledRel.getTag()).isEqualTo(inflatedRel.getTag());

        // TextView with physical compound drawables, negative drawablePadding, literal tag
        final TextView compiledPhys = compiled.findViewById(R.id.grammar_label_physical);
        final TextView inflatedPhys = inflated.findViewById(R.id.grammar_label_physical);
        assertSameNonNullSlots(
                compiledPhys.getCompoundDrawables(), inflatedPhys.getCompoundDrawables());
        assertThat(compiledPhys.getCompoundDrawablePadding()).isEqualTo(-2);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            assertThat(compiledPhys.getCompoundDrawablePadding())
                    .isEqualTo(inflatedPhys.getCompoundDrawablePadding());
        }
        assertThat(compiledPhys.getTag()).isEqualTo("literal-tag");
        assertThat(compiledPhys.getTag()).isEqualTo(inflatedPhys.getTag());

        // Styled TextView preserving style drawableStart when XML only sets drawableEnd
        final TextView compiledStyledComp =
                compiled.findViewById(R.id.grammar_label_styled_compound);
        final TextView inflatedStyledComp =
                inflated.findViewById(R.id.grammar_label_styled_compound);
        assertThat(compiledStyledComp.getCompoundDrawablesRelative()[0]).isNotNull();
        assertThat(compiledStyledComp.getCompoundDrawablesRelative()[2]).isNotNull();
        assertSameNonNullSlots(
                compiledStyledComp.getCompoundDrawablesRelative(),
                inflatedStyledComp.getCompoundDrawablesRelative());

        // EditText (inputType before maxLines, imeOptions, selectAllOnFocus, @null tag)
        final EditText compiledEdit = compiled.findViewById(R.id.grammar_edit_primary);
        final EditText inflatedEdit = inflated.findViewById(R.id.grammar_edit_primary);
        assertThat(compiledEdit.getInputType()).isEqualTo(inflatedEdit.getInputType());
        assertThat(compiledEdit.getMaxLines()).isEqualTo(3);
        assertThat(compiledEdit.getMaxLines()).isEqualTo(inflatedEdit.getMaxLines());
        assertThat(compiledEdit.getImeOptions()).isEqualTo(inflatedEdit.getImeOptions());
        assertThat(compiledEdit.getTag()).isNull();
        assertThat(inflatedEdit.getTag()).isNull();

        // EditText password (inputType before fontFamily + textStyle, hint)
        final EditText compiledPwd = compiled.findViewById(R.id.grammar_edit_password);
        final EditText inflatedPwd = inflated.findViewById(R.id.grammar_edit_password);
        assertThat(compiledPwd.getInputType()).isEqualTo(inflatedPwd.getInputType());
        assertThat(compiledPwd.getTypeface()).isEqualTo(inflatedPwd.getTypeface());
        assertThat(compiledPwd.getHint().toString()).isEqualTo(inflatedPwd.getHint().toString());
        assertThat(compiledPwd.getTransformationMethod()).isNotNull();
        assertThat(compiledPwd.getTransformationMethod().getClass())
                .isEqualTo(inflatedPwd.getTransformationMethod().getClass());

        // ProgressBar determinate (style=?android:attr/progressBarStyleHorizontal)
        final ProgressBar compiledDet = compiled.findViewById(R.id.grammar_progress_det);
        final ProgressBar inflatedDet = inflated.findViewById(R.id.grammar_progress_det);
        assertThat(compiledDet.isIndeterminate()).isFalse();
        assertThat(compiledDet.isIndeterminate()).isEqualTo(inflatedDet.isIndeterminate());
        assertThat(compiledDet.getMax()).isEqualTo(200);
        assertThat(compiledDet.getMax()).isEqualTo(inflatedDet.getMax());
        assertThat(compiledDet.getProgress()).isEqualTo(75);
        assertThat(compiledDet.getProgress()).isEqualTo(inflatedDet.getProgress());

        // ProgressBar indeterminate (indeterminate=true applied last)
        final ProgressBar compiledIndet = compiled.findViewById(R.id.grammar_progress_indet);
        final ProgressBar inflatedIndet = inflated.findViewById(R.id.grammar_progress_indet);
        assertThat(compiledIndet.isIndeterminate()).isTrue();
        assertThat(compiledIndet.isIndeterminate()).isEqualTo(inflatedIndet.isIndeterminate());
        assertThat(compiledIndet.getMax()).isEqualTo(inflatedIndet.getMax());

        // ScrollView (fillViewport, foreground, foregroundGravity, FrameLayout.LayoutParams child)
        final ScrollView compiledVScroll = compiled.findViewById(R.id.grammar_vscroll);
        final ScrollView inflatedVScroll = inflated.findViewById(R.id.grammar_vscroll);
        assertThat(compiledVScroll.isFillViewport()).isTrue();
        assertThat(compiledVScroll.isFillViewport()).isEqualTo(inflatedVScroll.isFillViewport());
        assertThat(compiledVScroll.getForeground()).isNotNull();
        assertThat(compiledVScroll.getForegroundGravity())
                .isEqualTo(inflatedVScroll.getForegroundGravity());
        assertSameLayoutParams(
                compiledVScroll.findViewById(R.id.grammar_vscroll_child),
                inflatedVScroll.findViewById(R.id.grammar_vscroll_child));

        // HorizontalScrollView (fillViewport, FrameLayout.LayoutParams child)
        final HorizontalScrollView compiledHScroll = compiled.findViewById(R.id.grammar_hscroll);
        final HorizontalScrollView inflatedHScroll = inflated.findViewById(R.id.grammar_hscroll);
        assertThat(compiledHScroll.isFillViewport()).isTrue();
        assertThat(compiledHScroll.isFillViewport()).isEqualTo(inflatedHScroll.isFillViewport());
        assertSameLayoutParams(
                compiledHScroll.findViewById(R.id.grammar_hscroll_child),
                inflatedHScroll.findViewById(R.id.grammar_hscroll_child));

        // ImageButton (src, tint selector, scaleType, contentDescription, duplicateParentState)
        final ImageButton compiledImgBtn = compiled.findViewById(R.id.grammar_image_btn);
        final ImageButton inflatedImgBtn = inflated.findViewById(R.id.grammar_image_btn);
        assertThat(compiledImgBtn.getDrawable()).isNotNull();
        assertThat(compiledImgBtn.getScaleType()).isEqualTo(ImageView.ScaleType.CENTER_INSIDE);
        assertThat(compiledImgBtn.getScaleType()).isEqualTo(inflatedImgBtn.getScaleType());
        assertThat(compiledImgBtn.getContentDescription())
                .isEqualTo(inflatedImgBtn.getContentDescription());
        assertThat(compiledImgBtn.isDuplicateParentStateEnabled()).isTrue();
        assertThat(compiledImgBtn.isDuplicateParentStateEnabled())
                .isEqualTo(inflatedImgBtn.isDuplicateParentStateEnabled());
        assertSameColorStateList(
                compiledImgBtn.getImageTintList(), inflatedImgBtn.getImageTintList());
        assertThat(compiledImgBtn.getImageTintMode())
                .isEqualTo(PorterDuff.Mode.SRC_ATOP)
                .isEqualTo(inflatedImgBtn.getImageTintMode());

        // ImageView with translucent #80... hex tint (SRC_ATOP vs SRC_IN visibly differs in Skia)
        final ImageView compiledTranslucent =
                compiled.findViewById(R.id.grammar_image_translucent_tint);
        final ImageView inflatedTranslucent =
                inflated.findViewById(R.id.grammar_image_translucent_tint);
        assertThat(compiledTranslucent.getImageTintMode())
                .isEqualTo(PorterDuff.Mode.SRC_ATOP)
                .isEqualTo(inflatedTranslucent.getImageTintMode());
        assertSameColorStateList(
                compiledTranslucent.getImageTintList(), inflatedTranslucent.getImageTintList());

        measureLayoutAndAssertTree(compiled, inflated, 360, 1200, verifyPixels);
        assertThat(compiled.getLayoutDirection()).isEqualTo(View.LAYOUT_DIRECTION_RTL);
        assertThat(compiled.getLayoutDirection()).isEqualTo(inflated.getLayoutDirection());
        assertThat(compiledRel.getTextAlignment()).isEqualTo(View.TEXT_ALIGNMENT_VIEW_END);
        assertThat(compiledRel.getTextAlignment()).isEqualTo(inflatedRel.getTextAlignment());
    }

    private static void assertThemeAttrsParity(final boolean verifyPixels) {
        final Context context = themedContext();
        final FrameLayout parent = new FrameLayout(context);
        final FrameLayout inflated =
                (FrameLayout)
                        LayoutInflater.from(context)
                                .inflate(R.layout.compiler_grammar_theme_attrs, parent, false);
        final FrameLayout compiled =
                (FrameLayout)
                        CompilerGrammarThemeAttrsFactory.INSTANCE.createView(context, parent, 0);

        assertThat(compiled.getForeground()).isNotNull();
        assertThat(inflated.getForeground()).isNotNull();
        assertSamePaddings(compiled, inflated);

        final LinearLayout compiledCol = compiled.findViewById(R.id.grammar_theme_col);
        final LinearLayout inflatedCol = inflated.findViewById(R.id.grammar_theme_col);
        assertSameLayoutParams(compiledCol, inflatedCol);
        assertSamePaddings(compiledCol, inflatedCol);
        assertThat(compiledCol.getBackground()).isNotNull();

        final TextView compiledCustom = compiled.findViewById(R.id.grammar_theme_text_custom);
        final TextView inflatedCustom = inflated.findViewById(R.id.grammar_theme_text_custom);
        assertSameLayoutParams(compiledCustom, inflatedCustom);
        assertThat(compiledCustom.getBackground()).isNotNull();
        assertThat(compiledCustom.getElevation()).isEqualTo(inflatedCustom.getElevation());
        assertThat(compiledCustom.getLineSpacingExtra())
                .isEqualTo(inflatedCustom.getLineSpacingExtra());
        assertThat(compiledCustom.getTextSize()).isEqualTo(inflatedCustom.getTextSize());
        assertSameColorStateList(compiledCustom.getTextColors(), inflatedCustom.getTextColors());
        assertSameNonNullSlots(
                compiledCustom.getCompoundDrawablesRelative(),
                inflatedCustom.getCompoundDrawablesRelative());

        final TextView compiledAndroid = compiled.findViewById(R.id.grammar_theme_text_android);
        final TextView inflatedAndroid = inflated.findViewById(R.id.grammar_theme_text_android);
        assertThat(compiledAndroid.getBackground()).isNotNull();
        assertThat(inflatedAndroid.getBackground()).isNotNull();
        assertThat(compiledAndroid.getTextSize()).isEqualTo(inflatedAndroid.getTextSize());
        assertThat(compiledAndroid.getTypeface()).isEqualTo(inflatedAndroid.getTypeface());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            assertThat(compiledAndroid.getTypeface().isBold()).isTrue();
        }
        assertSameColorStateList(compiledAndroid.getTextColors(), inflatedAndroid.getTextColors());

        final CheckBox compiledCheck = compiled.findViewById(R.id.grammar_theme_check);
        final CheckBox inflatedCheck = inflated.findViewById(R.id.grammar_theme_check);
        assertSameLayoutParams(compiledCheck, inflatedCheck);
        assertThat(compiledCheck.getButtonDrawable()).isNotNull();
        assertThat(inflatedCheck.getButtonDrawable()).isNotNull();

        final ImageButton compiledImg = compiled.findViewById(R.id.grammar_theme_img);
        final ImageButton inflatedImg = inflated.findViewById(R.id.grammar_theme_img);
        assertThat(compiledImg.getDrawable()).isNotNull();
        assertSameColorStateList(compiledImg.getImageTintList(), inflatedImg.getImageTintList());
        assertThat(compiledImg.getImageTintMode())
                .isEqualTo(PorterDuff.Mode.SRC_ATOP)
                .isEqualTo(inflatedImg.getImageTintMode());

        // @null aggregate layout_margin="?attr/..." must fall through to style margins and
        // explicit side margins instead of overwriting with 0.
        final TextView compiledNull = compiled.findViewById(R.id.grammar_theme_null_margin);
        final TextView inflatedNull = inflated.findViewById(R.id.grammar_theme_null_margin);
        assertSameLayoutParams(compiledNull, inflatedNull);
        final LinearLayout.LayoutParams nullLp =
                (LinearLayout.LayoutParams) compiledNull.getLayoutParams();
        assertThat(nullLp.leftMargin).isPositive();
        assertThat(nullLp.topMargin).isPositive();
        assertThat(nullLp.rightMargin).isPositive();
        assertThat(nullLp.bottomMargin).isPositive().isNotEqualTo(nullLp.leftMargin);

        // Unresolved (missing from theme) aggregate layout_margin="?attr/..." also preserves
        // style and explicit side margins cleanly without overwriting with 0.
        final Context bareContext =
                new ContextThemeWrapper(
                        ApplicationProvider.getApplicationContext(),
                        android.R.style.Theme_Material_Light_NoActionBar);
        final FrameLayout bareRoot =
                (FrameLayout)
                        CompilerGrammarThemeAttrsFactory.INSTANCE.createView(
                                bareContext, new FrameLayout(bareContext), 0);
        final TextView bareNull = bareRoot.findViewById(R.id.grammar_theme_null_margin);
        final LinearLayout.LayoutParams bareLp =
                (LinearLayout.LayoutParams) bareNull.getLayoutParams();
        assertThat(bareLp.leftMargin).isEqualTo(nullLp.leftMargin);
        assertThat(bareLp.topMargin).isEqualTo(nullLp.topMargin);
        assertThat(bareLp.rightMargin).isEqualTo(nullLp.rightMargin);
        assertThat(bareLp.bottomMargin).isEqualTo(nullLp.bottomMargin);

        measureLayoutAndAssertTree(compiled, inflated, 360, 1200, verifyPixels);
    }

    private static void assertIncludeAndMergeParity(final boolean verifyPixels) {
        final Context context = themedContext();
        final FrameLayout parent = new FrameLayout(context);
        final LinearLayout inflated =
                (LinearLayout)
                        LayoutInflater.from(context)
                                .inflate(R.layout.compiler_grammar_include_host, parent, false);
        final LinearLayout compiled =
                (LinearLayout)
                        CompilerGrammarIncludeHostFactory.INSTANCE.createView(context, parent, 0);

        assertThat(compiled.getChildCount()).isEqualTo(5);
        assertThat(inflated.getChildCount()).isEqualTo(5);

        // Child 0: <include> with no overrides preserves original id, visibility, style margins &
        // style layout_gravity.
        final TextView compiled0 = (TextView) compiled.getChildAt(0);
        final TextView inflated0 = (TextView) inflated.getChildAt(0);
        assertThat(compiled0.getId()).isEqualTo(R.id.grammar_include_original);
        assertThat(compiled0.getVisibility()).isEqualTo(View.VISIBLE);
        assertSameLayoutParams(compiled0, inflated0);
        assertThat(((LinearLayout.LayoutParams) compiled0.getLayoutParams()).leftMargin)
                .isEqualTo(12);
        assertThat(((LinearLayout.LayoutParams) compiled0.getLayoutParams()).gravity)
                .isEqualTo(Gravity.END);
        assertSamePaddings(compiled0, inflated0);

        // Child 1: <include> with id + visibility only still preserves style margins & gravity.
        final TextView compiled1 = (TextView) compiled.getChildAt(1);
        final TextView inflated1 = (TextView) inflated.getChildAt(1);
        assertThat(compiled1.getId()).isEqualTo(R.id.grammar_inc_id_override);
        assertThat(compiled1.getVisibility()).isEqualTo(View.INVISIBLE);
        assertThat(compiled1.getVisibility()).isEqualTo(inflated1.getVisibility());
        assertSameLayoutParams(compiled1, inflated1);
        assertThat(((LinearLayout.LayoutParams) compiled1.getLayoutParams()).leftMargin)
                .isEqualTo(12);
        assertThat(((LinearLayout.LayoutParams) compiled1.getLayoutParams()).gravity)
                .isEqualTo(Gravity.END);

        // Child 2: <include> with layout_width + layout_height + layout_marginTop replaces margins
        // and suppresses style LP (12dp margin + gravity=end) while keeping style background &
        // padding!
        final TextView compiled2 = (TextView) compiled.getChildAt(2);
        final TextView inflated2 = (TextView) inflated.getChildAt(2);
        assertThat(compiled2.getId()).isEqualTo(R.id.grammar_inc_lp_override);
        assertSameLayoutParams(compiled2, inflated2);
        final LinearLayout.LayoutParams lp2 =
                (LinearLayout.LayoutParams) compiled2.getLayoutParams();
        assertThat(lp2.width).isEqualTo(ViewGroup.LayoutParams.MATCH_PARENT);
        assertThat(lp2.height).isEqualTo(44);
        assertThat(lp2.topMargin).isEqualTo(4);
        assertThat(lp2.leftMargin).isZero();
        assertThat(lp2.rightMargin).isZero();
        assertThat(lp2.bottomMargin).isZero();
        assertThat(lp2.gravity)
                .isEqualTo(((LinearLayout.LayoutParams) inflated2.getLayoutParams()).gravity);
        assertThat(compiled2.getBackground()).isNotNull();
        assertSamePaddings(compiled2, inflated2);

        // Child 3: direct child from inlined <merge>.
        final TextView compiled3 = (TextView) compiled.getChildAt(3);
        final TextView inflated3 = (TextView) inflated.getChildAt(3);
        assertThat(compiled3.getId()).isEqualTo(R.id.grammar_merge_first);
        assertThat(compiled3.getText().toString()).isEqualTo(inflated3.getText().toString());
        assertSameLayoutParams(compiled3, inflated3);

        // Child 4: nested <include> inside <merge>.
        final TextView compiled4 = (TextView) compiled.getChildAt(4);
        final TextView inflated4 = (TextView) inflated.getChildAt(4);
        assertThat(compiled4.getId()).isEqualTo(R.id.grammar_inc_nested);
        assertSameLayoutParams(compiled4, inflated4);
        assertSamePaddings(compiled4, inflated4);

        measureLayoutAndAssertTree(compiled, inflated, 360, 800, verifyPixels);
    }

    private static void assertTextRoundingParityAt420dpi(final boolean verifyPixels) {
        final Context context = themedContext();
        final DisplayMetrics dm = context.getResources().getDisplayMetrics();
        assertThat(dm.density).isEqualTo(2.625f);

        // Prove every tested dimension produces a fractional unrounded float at Pixel 8 420dpi.
        assertFractional(
                context.getResources().getDimension(R.dimen.compiler_grammar_text_size_14));
        assertFractional(
                context.getResources().getDimension(R.dimen.compiler_grammar_text_size_12));
        assertFractional(context.getResources().getDimension(R.dimen.compiler_grammar_text_size));
        assertFractional(
                context.getResources().getDimension(R.dimen.compiler_grammar_line_extra_2));
        assertFractional(
                context.getResources().getDimension(R.dimen.compiler_grammar_line_extra_neg));
        assertFractional(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 14f, dm));
        assertFractional(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 13f, dm));
        assertFractional(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 3f, dm));
        assertFractional(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, -2f, dm));

        final FrameLayout parent = new FrameLayout(context);
        final LinearLayout inflated =
                (LinearLayout)
                        LayoutInflater.from(context)
                                .inflate(R.layout.compiler_grammar_text_rounding, parent, false);
        final LinearLayout compiled =
                (LinearLayout)
                        CompilerGrammarTextRoundingFactory.INSTANCE.createView(context, parent, 0);

        assertTextMetricsMatch(compiled, inflated, R.id.rounding_dimen_14sp, 37f, 5f);
        assertTextMetricsMatch(compiled, inflated, R.id.rounding_dimen_12sp, 32f, 8f);
        assertTextMetricsMatch(compiled, inflated, R.id.rounding_literal_14sp, 37f, 5f);
        assertTextMetricsMatch(compiled, inflated, R.id.rounding_literal_13dp, 34f, 5f);
        // @null theme attr on lineSpacingExtra overrides style's 4dp back to 0 identically to
        // LayoutInflater; omitting lineSpacingExtra while setting multiplier preserves style's 4dp
        // (11px).
        assertTextMetricsMatch(compiled, inflated, R.id.rounding_theme_attr, 45f, 0f);
        assertTextMetricsMatch(compiled, inflated, R.id.rounding_style_spacing_preserved, 37f, 11f);
        assertTextMetricsMatch(compiled, inflated, R.id.rounding_theme_zero, 0f, 0f);
        // style="@style/CompilerGrammarStyledText" sets 20sp (53px at 420dpi); explicit XML
        // textSize="?attr/compilerTestNullMargin" (@null) clears style's 20sp back to theme
        // default 14sp (37px != 53px) identically to LayoutInflater.
        assertTextMetricsMatch(compiled, inflated, R.id.rounding_theme_null, 37f, 0f);
        assertThat(compiled.<TextView>findViewById(R.id.rounding_theme_null).getTextSize())
                .isNotEqualTo(53f);
        // style (20sp = 53px) overrides textAppearance (12sp = 32px) while retaining
        // textAppearance italic style.
        assertTextMetricsMatch(
                compiled, inflated, R.id.rounding_style_beats_text_appearance, 53f, 0f);
        assertThat(
                        compiled.<TextView>findViewById(R.id.rounding_style_beats_text_appearance)
                                .getTypeface())
                .isEqualTo(
                        inflated.<TextView>findViewById(R.id.rounding_style_beats_text_appearance)
                                .getTypeface());
        // style (20sp) + textAppearance (12sp) + XML textSize="@null": @null masks style's 20sp,
        // leaving textAppearance's 12sp (32px).
        assertTextMetricsMatch(compiled, inflated, R.id.rounding_style_ta_null_text_size, 32f, 0f);
        assertThat(
                        compiled.<TextView>findViewById(R.id.rounding_style_ta_null_text_size)
                                .getTypeface())
                .isEqualTo(
                        inflated.<TextView>findViewById(R.id.rounding_style_ta_null_text_size)
                                .getTypeface());
        // style with textAppearance="@null" + textSize="20sp" + XML textSize="@null": style's
        // @null textAppearance masks defStyleAttr's textAppearance (14sp -> 37px), landing on
        // TextView's base 15px identically to LayoutInflater.
        assertTextMetricsMatch(compiled, inflated, R.id.rounding_style_null_ta_null_size, 15f, 0f);
        // Dynamic XML textAppearance="?attr/..." (@null -> 0) + XML textSize="@null" does not fall
        // back to style/defStyleAttr, landing on base 15px identically to LayoutInflater.
        assertTextMetricsMatch(compiled, inflated, R.id.rounding_xml_null_ta_null_size, 15f, 0f);
        // style with typeface="normal" + partial shadowDx="4" resets textAppearance's monospace
        // back to default family and merges shadowDx with textAppearance's shadowColor/Radius/Dy.
        final TextView compiledShadow =
                compiled.findViewById(R.id.rounding_style_normal_typeface_partial_shadow);
        final TextView inflatedShadow =
                inflated.findViewById(R.id.rounding_style_normal_typeface_partial_shadow);
        assertTextMetricsMatch(
                compiled, inflated, R.id.rounding_style_normal_typeface_partial_shadow, 37f, 0f);
        assertThat(compiledShadow.getTypeface()).isEqualTo(inflatedShadow.getTypeface());
        assertThat(compiledShadow.getShadowColor())
                .isEqualTo(inflatedShadow.getShadowColor())
                .isEqualTo(0xFF333333);
        assertThat(compiledShadow.getShadowRadius())
                .isEqualTo(inflatedShadow.getShadowRadius())
                .isEqualTo(2f);
        assertThat(compiledShadow.getShadowDx())
                .isEqualTo(inflatedShadow.getShadowDx())
                .isEqualTo(4f);
        assertThat(compiledShadow.getShadowDy())
                .isEqualTo(inflatedShadow.getShadowDy())
                .isEqualTo(1f);

        final TextView compiledNegDimen = compiled.findViewById(R.id.rounding_neg_dimen_spacing);
        final TextView inflatedNegDimen = inflated.findViewById(R.id.rounding_neg_dimen_spacing);
        assertThat(compiledNegDimen.getTextSize())
                .isEqualTo(inflatedNegDimen.getTextSize())
                .isEqualTo(37f);
        assertThat(compiledNegDimen.getLineSpacingExtra())
                .isEqualTo(inflatedNegDimen.getLineSpacingExtra());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            assertThat(compiledNegDimen.getLineSpacingExtra()).isEqualTo(-5f);
        }

        measureLayoutAndAssertTree(compiled, inflated, 1080, 4000, verifyPixels);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            final FrameLayout inflatedZeroTa =
                    (FrameLayout)
                            LayoutInflater.from(context)
                                    .inflate(R.layout.compiler_grammar_zero_ta, parent, false);
            final FrameLayout compiledZeroTa =
                    (FrameLayout)
                            CompilerGrammarZeroTaFactory.INSTANCE.createView(context, parent, 0);
            assertTextMetricsMatch(compiledZeroTa, inflatedZeroTa, R.id.zero_ta_text, 0f, 0f);
        }

        // Unresolved (missing from theme) attributes do not crash compiled factories: styled
        // textSize resets cleanly to default 14sp (37px) and lineSpacingExtra defaults to 0px.
        final Context bareContext =
                new ContextThemeWrapper(
                        ApplicationProvider.getApplicationContext(),
                        android.R.style.Theme_Material_Light_NoActionBar);
        final FrameLayout bareParent = new FrameLayout(bareContext);
        final LinearLayout bareCompiled =
                (LinearLayout)
                        CompilerGrammarTextRoundingFactory.INSTANCE.createView(
                                bareContext, bareParent, 0);
        final TextView bareThemeAttr = bareCompiled.findViewById(R.id.rounding_theme_attr);
        assertThat(bareThemeAttr.getTextSize()).isEqualTo(37f);
        assertThat(bareThemeAttr.getLineSpacingExtra()).isEqualTo(0f);
        final TextView bareThemeZero = bareCompiled.findViewById(R.id.rounding_theme_zero);
        assertThat(bareThemeZero.getTextSize()).isEqualTo(37f);
        final TextView bareStyleTaNull =
                bareCompiled.findViewById(R.id.rounding_style_ta_null_text_size);
        assertThat(bareStyleTaNull.getTextSize()).isEqualTo(32f);
        final TextView bareLiteral14 = bareCompiled.findViewById(R.id.rounding_literal_14sp);
        assertThat(bareLiteral14.getTextSize()).isEqualTo(37f);
        assertThat(bareLiteral14.getLineSpacingExtra()).isEqualTo(0f);

        // Negative literal lineSpacingExtra="-2dp": symmetric API 26+ rounding (-5px) matches
        // LayoutInflater measure, bounds, and native pixels on API 37.
        final LinearLayout inflatedNeg =
                (LinearLayout)
                        LayoutInflater.from(context)
                                .inflate(R.layout.compiler_grammar_neg_line_spacing, parent, false);
        final LinearLayout compiledNeg =
                (LinearLayout)
                        CompilerGrammarNegLineSpacingFactory.INSTANCE.createView(
                                context, parent, 0);
        final TextView compiledNegLit = compiledNeg.findViewById(R.id.rounding_neg_literal_spacing);
        final TextView inflatedNegLit = inflatedNeg.findViewById(R.id.rounding_neg_literal_spacing);
        assertThat(compiledNegLit.getTextSize())
                .isEqualTo(inflatedNegLit.getTextSize())
                .isEqualTo(37f);
        assertThat(compiledNegLit.getLineSpacingExtra()).isEqualTo(-5f);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            assertThat(compiledNegLit.getLineSpacingExtra())
                    .isEqualTo(inflatedNegLit.getLineSpacingExtra());
            measureLayoutAndAssertTree(compiledNeg, inflatedNeg, 1080, 2000, verifyPixels);
        }
    }

    private static void assertSampleFactoriesParityAt420dpi(final boolean verifyPixels) {
        final Context context =
                new ContextThemeWrapper(
                        ApplicationProvider.getApplicationContext(), R.style.AppTheme);
        assertThat(context.getResources().getDisplayMetrics().density).isEqualTo(2.625f);
        final FrameLayout parent = new FrameLayout(context);
        final LayoutInflater inflater = LayoutInflater.from(context);

        // ArchivePrintRowFactory (closed and open states at full Pixel 8 1080px width).
        final String title = context.getResources().getStringArray(R.array.atlas_details)[0];
        for (final boolean open : new boolean[] {false, true}) {
            final LinearLayout inflatedRow =
                    (LinearLayout) inflater.inflate(R.layout.archive_print_row, parent, false);
            final LinearLayout compiledRow =
                    (LinearLayout) ArchivePrintRowFactory.INSTANCE.createView(context, parent, 0);
            bindArchiveRow(context, inflatedRow, title, open);
            bindArchiveRow(context, compiledRow, title, open);

            assertSameLayoutParams(compiledRow, inflatedRow);
            assertSamePaddings(compiledRow, inflatedRow);
            assertSameTextMetrics(
                    compiledRow.findViewById(R.id.archive_print_title),
                    inflatedRow.findViewById(R.id.archive_print_title));
            assertSameTextMetrics(
                    compiledRow.findViewById(R.id.archive_toggle),
                    inflatedRow.findViewById(R.id.archive_toggle));
            assertSameTextMetrics(
                    compiledRow.findViewById(R.id.archive_confirm),
                    inflatedRow.findViewById(R.id.archive_confirm));
            measureLayoutAndAssertTree(compiledRow, inflatedRow, 1080, 1000, verifyPixels);
        }

        // PrintSelectionTileFactory (default and activated states at 2-column 540px Pixel 8 width).
        for (final boolean activated : new boolean[] {false, true}) {
            final FrameLayout inflatedTile =
                    (FrameLayout) inflater.inflate(R.layout.print_selection_tile, parent, false);
            final FrameLayout compiledTile =
                    (FrameLayout) PrintSelectionTileFactory.INSTANCE.createView(context, parent, 0);
            bindSelectionTile(context, inflatedTile, activated);
            bindSelectionTile(context, compiledTile, activated);

            assertSameLayoutParams(compiledTile, inflatedTile);
            assertSamePaddings(compiledTile, inflatedTile);
            assertSameTextMetrics(
                    compiledTile.findViewById(R.id.demo_caption),
                    inflatedTile.findViewById(R.id.demo_caption));
            assertSameTextMetrics(
                    compiledTile.findViewById(R.id.demo_index),
                    inflatedTile.findViewById(R.id.demo_index));

            final int tileHeight = inflatedTile.getLayoutParams().height;
            assertThat(compiledTile.getLayoutParams().height).isEqualTo(tileHeight);
            final int widthSpec = View.MeasureSpec.makeMeasureSpec(540, View.MeasureSpec.EXACTLY);
            final int heightSpec =
                    View.MeasureSpec.makeMeasureSpec(tileHeight, View.MeasureSpec.EXACTLY);
            inflatedTile.measure(widthSpec, heightSpec);
            compiledTile.measure(widthSpec, heightSpec);
            assertThat(compiledTile.getMeasuredWidth()).isEqualTo(inflatedTile.getMeasuredWidth());
            assertThat(compiledTile.getMeasuredHeight())
                    .isEqualTo(inflatedTile.getMeasuredHeight());
            inflatedTile.layout(
                    0, 0, inflatedTile.getMeasuredWidth(), inflatedTile.getMeasuredHeight());
            compiledTile.layout(
                    0, 0, compiledTile.getMeasuredWidth(), compiledTile.getMeasuredHeight());
            assertBoundsRecursive(compiledTile, inflatedTile);
            if (verifyPixels) {
                final Bitmap inflatedBitmap = drawToBitmap(inflatedTile);
                final Bitmap compiledBitmap = drawToBitmap(compiledTile);
                assertThat(hasNonBlankPixels(inflatedBitmap)).isTrue();
                assertThat(compiledBitmap.sameAs(inflatedBitmap)).isTrue();
            }
        }
    }

    private static void bindArchiveRow(
            final Context context, final View row, final String title, final boolean open) {
        row.<TextView>findViewById(R.id.archive_print_title).setText(title);
        row.findViewById(R.id.archive_grip).setVisibility(open ? View.GONE : View.VISIBLE);
        final Button toggle = row.findViewById(R.id.archive_toggle);
        toggle.setText(open ? R.string.archive_cancel : R.string.archive_actions);
        final Button confirm = row.findViewById(R.id.archive_confirm);
        confirm.setVisibility(open ? View.VISIBLE : View.GONE);
        confirm.setContentDescription(context.getString(R.string.archive_confirm_named, title));
    }

    private static void bindSelectionTile(
            final Context context, final FrameLayout tile, final boolean activated) {
        tile.setClipToOutline(true);
        tile.<CoastImage>findViewById(R.id.demo_artwork).show(AtlasAdapter.PRINTS[0], 0);
        tile.<TextView>findViewById(R.id.demo_caption).setText("Fog Arch");
        tile.<TextView>findViewById(R.id.demo_index)
                .setText(context.getString(R.string.demo_index, 1));
        tile.setContentDescription(
                context.getString(R.string.demo_plate_description, 1, "Fog Arch"));
        tile.setActivated(activated);
        tile.refreshDrawableState();
    }

    private static void assertFractional(final float value) {
        assertThat(value).isNotEqualTo((float) Math.rint(value));
    }

    private static void assertTextMetricsMatch(
            final ViewGroup compiledRoot,
            final ViewGroup inflatedRoot,
            final int viewId,
            final float expectedTextSizePx,
            final float expectedLineSpacingExtraPx) {
        final TextView compiled = compiledRoot.findViewById(viewId);
        final TextView inflated = inflatedRoot.findViewById(viewId);
        assertThat(compiled.getTextSize())
                .isEqualTo(inflated.getTextSize())
                .isEqualTo(expectedTextSizePx);
        assertThat(compiled.getLineSpacingExtra())
                .isEqualTo(inflated.getLineSpacingExtra())
                .isEqualTo(expectedLineSpacingExtraPx);
        assertThat(compiled.getLineSpacingMultiplier())
                .isEqualTo(inflated.getLineSpacingMultiplier());
    }

    private static void assertSameTextMetrics(final TextView compiled, final TextView inflated) {
        assertThat(compiled.getTextSize()).isEqualTo(inflated.getTextSize());
        assertThat(compiled.getLineSpacingExtra()).isEqualTo(inflated.getLineSpacingExtra());
        assertThat(compiled.getLineSpacingMultiplier())
                .isEqualTo(inflated.getLineSpacingMultiplier());
    }

    private static Context themedContext() {
        return new ContextThemeWrapper(
                ApplicationProvider.getApplicationContext(), R.style.CompilerGrammarTestTheme);
    }

    private static void measureLayoutAndAssertTree(
            final ViewGroup compiled,
            final ViewGroup inflated,
            final int width,
            final int maxHeight,
            final boolean verifyPixels) {
        final int widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY);
        final int heightSpec =
                View.MeasureSpec.makeMeasureSpec(maxHeight, View.MeasureSpec.AT_MOST);
        inflated.measure(widthSpec, heightSpec);
        compiled.measure(widthSpec, heightSpec);
        assertThat(compiled.getMeasuredWidth()).isEqualTo(inflated.getMeasuredWidth());
        assertThat(compiled.getMeasuredHeight()).isEqualTo(inflated.getMeasuredHeight());

        inflated.layout(0, 0, inflated.getMeasuredWidth(), inflated.getMeasuredHeight());
        compiled.layout(0, 0, compiled.getMeasuredWidth(), compiled.getMeasuredHeight());
        assertBoundsRecursive(compiled, inflated);

        if (verifyPixels) {
            final Bitmap inflatedBitmap = drawToBitmap(inflated);
            final Bitmap compiledBitmap = drawToBitmap(compiled);
            assertThat(hasNonBlankPixels(inflatedBitmap)).isTrue();
            assertThat(compiledBitmap.sameAs(inflatedBitmap)).isTrue();
        }
    }

    private static void assertBoundsRecursive(final View compiled, final View inflated) {
        assertThat(compiled.getClass()).isEqualTo(inflated.getClass());
        assertThat(compiled.getId()).isEqualTo(inflated.getId());
        assertThat(compiled.getLeft()).isEqualTo(inflated.getLeft());
        assertThat(compiled.getTop()).isEqualTo(inflated.getTop());
        assertThat(compiled.getRight()).isEqualTo(inflated.getRight());
        assertThat(compiled.getBottom()).isEqualTo(inflated.getBottom());
        if (inflated instanceof ViewGroup) {
            final ViewGroup compiledGroup = (ViewGroup) compiled;
            final ViewGroup inflatedGroup = (ViewGroup) inflated;
            assertThat(compiledGroup.getChildCount()).isEqualTo(inflatedGroup.getChildCount());
            for (int i = 0; i < inflatedGroup.getChildCount(); i++) {
                assertBoundsRecursive(compiledGroup.getChildAt(i), inflatedGroup.getChildAt(i));
            }
        }
    }

    private static void assertSameColorStateList(
            final ColorStateList compiled, final ColorStateList inflated) {
        assertThat(compiled).isNotNull();
        assertThat(inflated).isNotNull();
        assertThat(compiled.getColorForState(STATE_ENABLED, 0))
                .isEqualTo(inflated.getColorForState(STATE_ENABLED, 0));
        assertThat(compiled.getColorForState(STATE_PRESSED, 0))
                .isEqualTo(inflated.getColorForState(STATE_PRESSED, 0));
        assertThat(compiled.getColorForState(STATE_DISABLED, 0))
                .isEqualTo(inflated.getColorForState(STATE_DISABLED, 0));
    }

    private static void assertSameNonNullSlots(
            final Drawable[] compiled, final Drawable[] inflated) {
        assertThat(compiled.length).isEqualTo(inflated.length);
        for (int i = 0; i < inflated.length; i++) {
            assertThat(compiled[i] != null).isEqualTo(inflated[i] != null);
        }
    }

    private static void assertSameLayoutParams(final View compiled, final View inflated) {
        final ViewGroup.LayoutParams compiledLp = compiled.getLayoutParams();
        final ViewGroup.LayoutParams inflatedLp = inflated.getLayoutParams();
        assertThat(compiledLp).isNotNull();
        assertThat(inflatedLp).isNotNull();
        assertThat(compiledLp.getClass()).isEqualTo(inflatedLp.getClass());
        assertThat(compiledLp.width).isEqualTo(inflatedLp.width);
        assertThat(compiledLp.height).isEqualTo(inflatedLp.height);
        if (inflatedLp instanceof LinearLayout.LayoutParams) {
            final LinearLayout.LayoutParams c = (LinearLayout.LayoutParams) compiledLp;
            final LinearLayout.LayoutParams inf = (LinearLayout.LayoutParams) inflatedLp;
            assertThat(c.gravity).isEqualTo(inf.gravity);
            assertThat(c.weight).isEqualTo(inf.weight);
        }
        if (inflatedLp instanceof FrameLayout.LayoutParams) {
            final FrameLayout.LayoutParams c = (FrameLayout.LayoutParams) compiledLp;
            final FrameLayout.LayoutParams inf = (FrameLayout.LayoutParams) inflatedLp;
            assertThat(c.gravity).isEqualTo(inf.gravity);
        }
        if (inflatedLp instanceof ViewGroup.MarginLayoutParams) {
            final ViewGroup.MarginLayoutParams c = (ViewGroup.MarginLayoutParams) compiledLp;
            final ViewGroup.MarginLayoutParams inf = (ViewGroup.MarginLayoutParams) inflatedLp;
            assertThat(c.leftMargin).isEqualTo(inf.leftMargin);
            assertThat(c.topMargin).isEqualTo(inf.topMargin);
            assertThat(c.rightMargin).isEqualTo(inf.rightMargin);
            assertThat(c.bottomMargin).isEqualTo(inf.bottomMargin);
        }
    }

    private static void assertSamePaddings(final View compiled, final View inflated) {
        assertThat(compiled.getPaddingLeft()).isEqualTo(inflated.getPaddingLeft());
        assertThat(compiled.getPaddingTop()).isEqualTo(inflated.getPaddingTop());
        assertThat(compiled.getPaddingRight()).isEqualTo(inflated.getPaddingRight());
        assertThat(compiled.getPaddingBottom()).isEqualTo(inflated.getPaddingBottom());
    }

    private static Bitmap drawToBitmap(final View view) {
        final Bitmap bitmap =
                Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        final Canvas canvas = new Canvas(bitmap);
        view.draw(canvas);
        return bitmap;
    }

    private static boolean hasNonBlankPixels(final Bitmap bitmap) {
        int first = 0;
        boolean sawNonZero = false;
        for (int y = 0; y < bitmap.getHeight(); y++) {
            for (int x = 0; x < bitmap.getWidth(); x++) {
                final int pixel = bitmap.getPixel(x, y);
                if (pixel != 0) {
                    if (!sawNonZero) {
                        first = pixel;
                        sawNonZero = true;
                    } else if (pixel != first) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
