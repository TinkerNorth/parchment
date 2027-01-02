// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Exhaustive branch-coverage tests for {@link PaddingEmitter} and {@link MarginEmitter} across
 * runtime {@code @dimen}/{@code ?attr} guards, relative/physical precedence, RTL/LTR/inherited
 * existing-padding resolution, and mixed static/runtime margin axes.
 */
public final class PaddingAndMarginCoverageTest {
    @Rule public final TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void coversLiteralAndRuntimeAllPaddingWithRelativeAndAllFallbackAxes()
            throws IOException {
        final String xml =
                "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:orientation=\"vertical\">\n"
                        // Literal all + relative start/end combinations
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:padding=\"12dp\" android:paddingStart=\"4dp\" />\n"
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:padding=\"12dp\" android:paddingEnd=\"6dp\" />\n"
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:padding=\"12dp\" android:paddingStart=\"4dp\""
                        + " android:paddingEnd=\"6dp\" />\n"
                        // Runtime @dimen/?attr all + relative start/end combinations
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:padding=\"@dimen/suite_space_md\""
                        + " android:paddingStart=\"4dp\" />\n"
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:padding=\"?attr/sample_padding\""
                        + " android:paddingEnd=\"6dp\" />\n"
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:padding=\"?attr/sample_padding\""
                        + " android:paddingStart=\"4dp\" android:paddingEnd=\"6dp\" />\n"
                        // Runtime all + every fallback axis individually (horiz, vert, left, right,
                        // bottom)
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:padding=\"?attr/sample_padding\""
                        + " android:paddingHorizontal=\"8dp\" />\n"
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:padding=\"?attr/sample_padding\""
                        + " android:paddingVertical=\"8dp\" />\n"
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:padding=\"?attr/sample_padding\""
                        + " android:paddingLeft=\"8dp\" />\n"
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:padding=\"?attr/sample_padding\""
                        + " android:paddingRight=\"8dp\" />\n"
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:padding=\"?attr/sample_padding\""
                        + " android:paddingBottom=\"8dp\" />\n"
                        // Background=@null and #color with paddingStart (hasBackground == false)
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:background=\"@null\" android:paddingStart=\"4dp\" />\n"
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:background=\"#112233\" android:paddingEnd=\"4dp\" />\n"
                        + "</LinearLayout>\n";

        final String generated =
                compileAndVerify("padding_all_matrix", "PaddingAllMatrixFactory", xml);
        assertThat(generated)
                .contains("v1.setPaddingRelative(dpToPx(context, 4f), v1Padding, v1Padding,")
                .contains("v2.setPaddingRelative(v2Padding, v2Padding, dpToPx(context, 6f),")
                .contains(
                        "v3.setPaddingRelative(dpToPx(context, 4f), v3Padding,"
                                + " dpToPx(context, 6f), v3Padding);")
                .contains("if (v4Padding >= 0) {")
                .contains("v4.setPaddingRelative(dpToPx(context, 4f), v4Padding, v4Padding,")
                .contains("v5.setPaddingRelative(v5Padding, v5Padding, dpToPx(context, 6f),")
                .contains("v13.setPaddingRelative(v13.getPaddingStart(), v13.getPaddingTop(),");
    }

    @Test
    public void coversRuntimeHorizontalAndVerticalPaddingMatrixAndPreserveRelativeBranches()
            throws IOException {
        final String xml =
                "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:orientation=\"vertical\">\n"
                        // Runtime horiz alone (vert/top/bottom all null)
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:paddingHorizontal=\"?attr/sample_padding\" />\n"
                        // Runtime horiz + static vert (else branch -> emitVerticalPaddingResolved)
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:paddingHorizontal=\"?attr/sample_padding\""
                        + " android:paddingVertical=\"8dp\" />\n"
                        // Runtime horiz + top only / bottom only
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:paddingHorizontal=\"?attr/sample_padding\""
                        + " android:paddingTop=\"4dp\" />\n"
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:paddingHorizontal=\"?attr/sample_padding\""
                        + " android:paddingBottom=\"4dp\" />\n"
                        // Runtime horiz + runtime vert + top / bottom (else branch in runtime
                        // horiz)
                        + "    <TextView android:layout_width=\"1dp\""
                        + " android:layout_height=\"1dp\"\n"
                        + "        android:paddingHorizontal=\"?attr/sample_padding\"\n"
                        + "        android:paddingVertical=\"?attr/sample_padding\"\n"
                        + "        android:paddingTop=\"4px\" />\n"
                        + "    <TextView android:layout_width=\"1dp\""
                        + " android:layout_height=\"1dp\"\n"
                        + "        android:paddingHorizontal=\"?attr/sample_padding\"\n"
                        + "        android:paddingVertical=\"?attr/sample_padding\"\n"
                        + "        android:paddingBottom=\"4px\" />\n"
                        // Runtime horiz WITH physical left or right (exits fast-path to baseHoriz)
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:paddingHorizontal=\"?attr/sample_padding\""
                        + " android:paddingLeft=\"4dp\"\n"
                        + "        android:paddingVertical=\"?attr/sample_padding\""
                        + " android:paddingBottom=\"6dp\" />\n"
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:paddingHorizontal=\"@dimen/suite_space_md\""
                        + " android:paddingRight=\"4dp\" />\n"
                        // paddingRight alone (horiz==null, left==null, right!=null)
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:paddingRight=\"8dp\" />\n"
                        // Vertical-only: runtime vert alone, runtime vert + top, runtime vert +
                        // bottom
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:paddingVertical=\"?attr/sample_padding\" />\n"
                        + "    <TextView android:layout_width=\"1dp\""
                        + " android:layout_height=\"1dp\"\n"
                        + "        android:paddingVertical=\"?attr/sample_padding\""
                        + " android:paddingTop=\"4px\" />\n"
                        + "    <mobi.parchment.ui.widget.TideCard android:layout_width=\"1dp\"\n"
                        + "        android:layout_height=\"1dp\"\n"
                        + "        android:paddingVertical=\"?attr/sample_padding\""
                        + " android:paddingBottom=\"4px\" />\n"
                        // Vertical-only static: plain View (preserveRelative=false) vs
                        // styled/TextView
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:paddingVertical=\"8dp\" />\n"
                        + "    <TextView android:layout_width=\"1dp\""
                        + " android:layout_height=\"1dp\"\n"
                        + "        android:paddingVertical=\"8dp\" />\n"
                        + "    <TextView android:layout_width=\"1dp\""
                        + " android:layout_height=\"1dp\"\n"
                        + "        android:paddingTop=\"4px\" android:paddingBottom=\"8dp\" />\n"
                        + "    <TextView android:layout_width=\"1dp\""
                        + " android:layout_height=\"1dp\"\n"
                        + "        android:paddingBottom=\"4px\" />\n"
                        + "</LinearLayout>\n";

        final String generated =
                compileAndVerify("padding_horiz_vert", "PaddingHorizVertFactory", xml);
        assertThat(generated)
                .contains("if (v1PaddingHorizontal >= 0) {")
                .contains("if (v10PaddingVertical >= 0) {")
                .contains("final int v11PaddingTop =")
                .contains("final int v12PaddingBottom =")
                .contains("final int v15PaddingBottom = dpToPx(context, 8f);")
                .contains("v13.setPadding(v13.getPaddingLeft(), v13PaddingVertical,");
    }

    @Test
    public void coversRelativeNonAllPaddingAndExistingRelativePaddingAcrossLtrRtlLocale()
            throws IOException {
        final String xml =
                "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:orientation=\"vertical\">\n"
                        // Runtime horiz + paddingStart (plain View -> non-ternary fallback)
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:paddingHorizontal=\"?attr/sample_padding\""
                        + " android:paddingStart=\"4dp\" />\n"
                        // Runtime horiz + paddingEnd (styled -> existingPaddingStart helper)
                        + "    <TextView android:layout_width=\"1dp\""
                        + " android:layout_height=\"1dp\"\n"
                        + "        android:paddingHorizontal=\"?attr/sample_padding\""
                        + " android:paddingEnd=\"6dp\" />\n"
                        // Runtime horiz + both start & end + runtime vert
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:paddingHorizontal=\"?attr/sample_padding\"\n"
                        + "        android:paddingVertical=\"?attr/sample_padding\"\n"
                        + "        android:paddingStart=\"4dp\" android:paddingEnd=\"6dp\" />\n"
                        // Static horiz + start only / end only / both start & end
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:paddingHorizontal=\"12dp\" android:paddingStart=\"4dp\""
                        + " />\n"
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:paddingHorizontal=\"12dp\" android:paddingEnd=\"6dp\""
                        + " />\n"
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:paddingHorizontal=\"12dp\" android:paddingStart=\"4dp\""
                        + " android:paddingEnd=\"6dp\" />\n"
                        // Custom view (mayHaveExistingPadding via CUSTOM) with paddingStart
                        + "    <mobi.parchment.ui.widget.TideCard android:layout_width=\"1dp\"\n"
                        + "        android:layout_height=\"1dp\" android:paddingStart=\"8dp\" />\n"
                        // Explicit LTR ancestor: styled/background views with start & end + runtime
                        // horiz (parenthesizeIfTernary == true!)
                        + "    <FrameLayout android:layout_width=\"match_parent\"\n"
                        + "        android:layout_height=\"wrap_content\""
                        + " android:layoutDirection=\"ltr\">\n"
                        + "        <View android:layout_width=\"1dp\""
                        + " android:layout_height=\"1dp\"\n"
                        + "            android:background=\"@drawable/suite_panel\"\n"
                        + "            android:paddingStart=\"8dp\" />\n"
                        + "        <View android:layout_width=\"1dp\""
                        + " android:layout_height=\"1dp\"\n"
                        + "            android:background=\"@drawable/suite_panel\"\n"
                        + "            android:paddingEnd=\"8dp\" />\n"
                        + "        <View android:layout_width=\"1dp\""
                        + " android:layout_height=\"1dp\"\n"
                        + "            android:background=\"@drawable/suite_panel\"\n"
                        + "            android:paddingHorizontal=\"?attr/sample_padding\"\n"
                        + "            android:paddingStart=\"4dp\" />\n"
                        + "    </FrameLayout>\n"
                        // Explicit RTL ancestor: background view with paddingEnd (isStart == true)
                        + "    <FrameLayout android:layout_width=\"match_parent\"\n"
                        + "        android:layout_height=\"wrap_content\""
                        + " android:layoutDirection=\"rtl\">\n"
                        + "        <View android:layout_width=\"1dp\""
                        + " android:layout_height=\"1dp\"\n"
                        + "            android:background=\"@drawable/suite_panel\"\n"
                        + "            android:paddingEnd=\"8dp\" />\n"
                        + "        <View android:layout_width=\"1dp\""
                        + " android:layout_height=\"1dp\"\n"
                        + "            android:layoutDirection=\"locale\"\n"
                        + "            android:background=\"@drawable/suite_panel\"\n"
                        + "            android:paddingStart=\"8dp\" />\n"
                        + "        <View android:layout_width=\"1dp\""
                        + " android:layout_height=\"1dp\"\n"
                        + "            android:layoutDirection=\"inherit\"\n"
                        + "            android:background=\"@drawable/suite_panel\"\n"
                        + "            android:paddingEnd=\"8dp\" />\n"
                        + "    </FrameLayout>\n"
                        + "</LinearLayout>\n";

        final String generated =
                compileAndVerify("padding_relative_rtl", "PaddingRelativeRtlFactory", xml);
        assertThat(generated)
                .contains("v9.isPaddingRelative() ? v9.getPaddingEnd() : v9.getPaddingRight()")
                .contains("v10.isPaddingRelative() ? v10.getPaddingStart() : v10.getPaddingLeft()")
                .contains(
                        "(v11.isPaddingRelative() ? v11.getPaddingEnd() :"
                                + " v11.getPaddingRight())")
                .contains("v13.isPaddingRelative() ? v13.getPaddingStart() : v13.getPaddingRight()")
                .contains("existingPaddingEnd(v14, context)")
                .contains(
                        "v15.isPaddingRelative() ? v15.getPaddingStart() : v15.getPaddingRight()");
    }

    @Test
    public void coversMarginEmitterStaticRuntimeNegativeAndAxisEdgeCombinations()
            throws IOException {
        final String xml =
                "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:orientation=\"vertical\">\n"
                        // Negative axis margins alone -> ignored (no Lp local)
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:layout_marginHorizontal=\"-4dp\" />\n"
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:layout_marginVertical=\"-4dp\" />\n"
                        // Individual margin edges to cover hasEffectiveNonAllMargins + static paths
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:layout_marginVertical=\"8dp\" />\n"
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:layout_marginLeft=\"4dp\" />\n"
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:layout_marginRight=\"6dp\" />\n"
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:layout_marginBottom=\"8dp\" />\n"
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:layout_marginStart=\"8dp\" />\n"
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:layout_marginEnd=\"8dp\" />\n"
                        // Static horiz + partial top/bottom, trivial px literal margins
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:layout_margin=\"4px\" />\n"
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:layout_marginHorizontal=\"4px\""
                        + " android:layout_marginBottom=\"4dp\" />\n"
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:layout_marginLeft=\"4dp\""
                        + " android:layout_marginTop=\"4dp\" android:layout_marginRight=\"4dp\""
                        + " />\n"
                        // Runtime horiz + both edges + static non-negative vert
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:layout_marginHorizontal=\"?attr/sample_margin\"\n"
                        + "        android:layout_marginLeft=\"2dp\"\n"
                        + "        android:layout_marginRight=\"4dp\"\n"
                        + "        android:layout_marginVertical=\"8dp\" />\n"
                        // Runtime horiz + negative vert + top & bottom fallback edges
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:layout_marginHorizontal=\"?attr/sample_margin\"\n"
                        + "        android:layout_marginVertical=\"-2dp\"\n"
                        + "        android:layout_marginTop=\"3dp\"\n"
                        + "        android:layout_marginBottom=\"5dp\" />\n"
                        // Static trivial horiz + runtime vert + secondEdge (bottom) only
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:layout_marginHorizontal=\"6px\"\n"
                        + "        android:layout_marginVertical=\"?attr/sample_margin\"\n"
                        + "        android:layout_marginBottom=\"7dp\" />\n"
                        // Runtime horiz + no vert/top/bottom (else branch with null edges)
                        + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:layout_marginHorizontal=\"@dimen/suite_space_md\" />\n"
                        // Runtime aggregate margin with dynamic ?attr style + no non-all margins
                        + "    <View style=\"?attr/sample_text_size\"\n"
                        + "        android:layout_width=\"1dp\" android:layout_height=\"1dp\"\n"
                        + "        android:layout_margin=\"?attr/sample_margin\" />\n"
                        + "</LinearLayout>\n";

        final String generated = compileAndVerify("margin_matrix", "MarginMatrixFactory", xml);
        assertThat(generated)
                .doesNotContain("v1Lp")
                .doesNotContain("v2Lp")
                .contains("v4Lp.leftMargin = dpToPx(context, 4f);")
                .contains("v5Lp.rightMargin = dpToPx(context, 6f);")
                .contains("v6Lp.bottomMargin = dpToPx(context, 8f);")
                .contains("v9Lp.setMargins(4, 4, 4, 4);")
                .contains("v12Lp.leftMargin = dpToPx(context, 2f);")
                .contains("v12Lp.rightMargin = dpToPx(context, 4f);")
                .contains("v13Lp.topMargin = dpToPx(context, 3f);")
                .contains("v13Lp.bottomMargin = dpToPx(context, 5f);")
                .contains("v14Lp.leftMargin = 6;")
                .contains("v14Lp.bottomMargin = dpToPx(context, 7f);")
                .contains("if (v16Style != 0) {");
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
}
