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
import mobi.parchment.generated.test.CompilerGrammarIncludeHostFactory;
import mobi.parchment.generated.test.CompilerGrammarThemeAttrsFactory;
import mobi.parchment.generated.test.CompilerGrammarWidgetsFactory;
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
