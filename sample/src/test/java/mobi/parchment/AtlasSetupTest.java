// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import androidx.test.core.app.ApplicationProvider;
import mobi.parchment.data.AtlasPair;
import mobi.parchment.data.SampleDestination;
import mobi.parchment.host.SampleNavigator;
import mobi.parchment.playground.OrientationOption;
import mobi.parchment.playground.PatternOption;
import mobi.parchment.playground.PlaygroundOptions;
import mobi.parchment.playground.RatioOption;
import mobi.parchment.playground.ViewKind;
import mobi.parchment.playground.ViewsPerCellOption;
import mobi.parchment.sample.R;
import mobi.parchment.ui.feature.atlas.AtlasAdapter;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.ParallaxOptions;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;

@RunWith(RobolectricTestRunner.class)
public class AtlasSetupTest {

    @Test
    public void pairedEditorPreservesTheForegroundAndItsOwnChoicesThroughRecreationAndPreview() {
        final ActivityController<PlaygroundActivity> foreground =
                Robolectric.buildActivity(PlaygroundActivity.class).setup();
        final PlaygroundActivity form = foreground.get();
        form.<RadioGroup>findViewById(R.id.playground_view_kind)
                .check(R.id.playground_view_kind_grid_view);
        form.<RadioGroup>findViewById(R.id.playground_orientation)
                .check(R.id.playground_orientation_vertical);
        form.<RadioGroup>findViewById(R.id.playground_views_per_cell)
                .check(ViewsPerCellOption.three.getRadioButtonId());
        form.findViewById(R.id.playground_divider).performClick();
        foreground.recreate();
        foreground.get().findViewById(R.id.custom_parallax).performClick();
        final Intent pairEditor = shadowOf(foreground.get()).getNextStartedActivity();
        assertThat(pairEditor.getComponent().getClassName())
                .isEqualTo(AtlasSetupActivity.class.getName());

        final ActivityController<AtlasSetupActivity> editor =
                Robolectric.buildActivity(AtlasSetupActivity.class, pairEditor).setup();
        select(editor.get(), R.id.custom_background, ViewKind.listView);
        select(editor.get(), R.id.custom_presentation, ParallaxOptions.Presentation.ONE_SCENE);
        select(editor.get(), R.id.custom_alignment, ParallaxOptions.Alignment.END);
        select(editor.get(), R.id.custom_curve, ParallaxOptions.Curve.SMOOTHSTEP);
        select(editor.get(), R.id.custom_interior, ParallaxOptions.Interior.LANDMARK);
        editor.recreate();
        final Intent preview = preview(editor.get());
        final AtlasPair settings = AtlasPair.fromBundle(preview.getBundleExtra("customPair"));
        assertThat(settings.mFront.getViewKind()).isEqualTo(ViewKind.gridView);
        assertThat(settings.mFront.getOrientation()).isEqualTo(OrientationOption.vertical);
        assertThat(settings.mFront.getViewsPerCell()).isEqualTo(ViewsPerCellOption.three);
        assertThat(settings.mFront.hasDivider()).isTrue();
        assertThat(settings.mBackground.getViewKind()).isEqualTo(ViewKind.listView);
        assertThat(settings.mAlignment).isEqualTo(ParallaxOptions.Alignment.END);
        assertThat(settings.mCurve).isEqualTo(ParallaxOptions.Curve.SMOOTHSTEP);
        assertThat(settings.mInterior).isEqualTo(ParallaxOptions.Interior.LANDMARK);

        final ActivityController<ParallaxGalleryActivity> stage =
                Robolectric.buildActivity(ParallaxGalleryActivity.class, preview).setup();
        stage.recreate();
        final TextView mode = stage.get().findViewById(R.id.atlas_mode);
        assertThat(mode.getText()).isEqualTo(stage.get().getString(R.string.atlas_isolated));
        assertAttachedPlane(stage.get(), R.id.atlas_foreground, ViewKind.gridView);
        stage.get().findViewById(R.id.atlas_navigate).performClick();
        assertThat(stage.get().isFinishing()).isTrue();
        assertThat(shadowOf(stage.get()).getNextStartedActivity()).isNull();
        assertThat(
                        editor.get()
                                .<Spinner>findViewById(R.id.custom_alignment)
                                .getSelectedItemPosition())
                .isEqualTo(ParallaxOptions.Alignment.END.ordinal());
    }

    @Test
    public void everyForegroundAndBackgroundCombinationPaintsBothPlanesAtEitherEnd() {
        for (final ViewKind front : ViewKind.values()) {
            final PlaygroundOptions options =
                    new PlaygroundOptions.Builder().viewKind(front).build();
            final ActivityController<AtlasSetupActivity> editor = editor(options);
            for (final ViewKind back : ViewKind.values()) {
                select(editor.get(), R.id.custom_background, back);
                for (final ParallaxOptions.Edges edges : ParallaxOptions.Edges.values()) {
                    select(editor.get(), R.id.custom_edges, edges);
                    assertBothEndsPaint(editor.get(), front, back);
                }
            }
            editor.pause().stop().destroy();
        }
    }

    private static void assertBothEndsPaint(
            final AtlasSetupActivity editor, final ViewKind front, final ViewKind back) {
        final ActivityController<ParallaxGalleryActivity> stage =
                Robolectric.buildActivity(ParallaxGalleryActivity.class, preview(editor)).setup();
        assertAttachedPlane(stage.get(), R.id.atlas_foreground, front);
        assertAttachedPlane(stage.get(), R.id.atlas_background, back);
        final AbstractAdapterView<?, ?> driver = stage.get().findViewById(R.id.atlas_foreground);
        final int distance = 20 * driver.getWidth();
        assertThat(driver.scrollByPixels(distance)).isPositive();
        assertThat(driver.scrollByPixels(1)).isZero();
        assertThat(driver.getLastVisiblePosition()).isEqualTo(driver.getCount() - 1);
        shadowOf(Looper.getMainLooper()).idle();
        assertAttachedPlane(stage.get(), R.id.atlas_background, back);
        final AbstractAdapterView<?, ?> follower = stage.get().findViewById(R.id.atlas_background);
        assertThat(follower.getFirstVisiblePosition()).isPositive();
        stage.pause().stop().destroy();
    }

    @Test
    public void finiteEdgeChoicesApplyOnlyToAContinuousNonCircularStrip() {
        final ActivityController<AtlasSetupActivity> finite =
                editor(new PlaygroundOptions.Builder().build());
        final View edges = finite.get().findViewById(R.id.custom_edge_row);
        assertThat(finite.get().findViewById(R.id.custom_seam_row).getVisibility())
                .isEqualTo(View.GONE);
        assertThat(edges.getVisibility()).isEqualTo(View.VISIBLE);
        select(finite.get(), R.id.custom_edges, ParallaxOptions.Edges.ENDS_TOGETHER);
        final AtlasPair configured =
                AtlasPair.fromBundle(preview(finite.get()).getBundleExtra("customPair"));
        assertThat(configured.mEdges).isEqualTo(ParallaxOptions.Edges.ENDS_TOGETHER);
        select(finite.get(), R.id.custom_presentation, ParallaxOptions.Presentation.ONE_SCENE);
        assertThat(edges.getVisibility()).isEqualTo(View.GONE);
        select(finite.get(), R.id.custom_presentation, ParallaxOptions.Presentation.STRIP);
        assertThat(edges.getVisibility()).isEqualTo(View.VISIBLE);

        final PlaygroundOptions circular =
                new PlaygroundOptions.Builder().isCircularScroll(true).build();
        final AtlasSetupActivity looping = editor(circular).get();
        assertThat(looping.findViewById(R.id.custom_edge_row).getVisibility()).isEqualTo(View.GONE);
    }

    @Test
    public void stripAndLoopControlsFollowTheSelectedTransitionAndRoundTrip() {
        final PlaygroundOptions circular =
                new PlaygroundOptions.Builder().isCircularScroll(true).build();
        final ActivityController<AtlasSetupActivity> controller = editor(circular);
        final AtlasSetupActivity form = controller.get();
        assertThat(form.findViewById(R.id.custom_underfill_row).getVisibility())
                .isEqualTo(View.VISIBLE);
        assertThat(form.findViewById(R.id.custom_seam_row).getVisibility()).isEqualTo(View.VISIBLE);
        assertThat(form.findViewById(R.id.custom_handoff_row).getVisibility()).isEqualTo(View.GONE);
        final AtlasPair defaults = AtlasPair.fromBundle(preview(form).getBundleExtra("customPair"));
        assertThat(defaults.mUnderfill).isEqualTo(ParallaxOptions.Gravity.CENTER);
        assertThat(defaults.mSeam).isEqualTo(ParallaxOptions.Seam.WRAP);
        assertThat(defaults.mHandoff).isEqualTo(0.5);
        assertThat(defaults.mFallback).isEqualTo(ParallaxOptions.Fallback.LOCAL);

        select(form, R.id.custom_underfill, ParallaxOptions.Gravity.END);
        select(form, R.id.custom_seam, ParallaxOptions.Seam.CUT);
        assertThat(form.findViewById(R.id.custom_handoff_row).getVisibility())
                .isEqualTo(View.VISIBLE);
        form.<SeekBar>findViewById(R.id.custom_handoff).setProgress(75);
        select(form, R.id.custom_fallback, ParallaxOptions.Fallback.MEASURE);
        controller.recreate();
        final AtlasSetupActivity restored = controller.get();
        final TextView handoffLabel = restored.findViewById(R.id.custom_handoff_value);
        assertThat(handoffLabel.getText())
                .isEqualTo(restored.getString(R.string.atlas_handoff_label, 75));
        final AtlasPair configured =
                AtlasPair.fromBundle(preview(restored).getBundleExtra("customPair"));
        assertThat(configured.mUnderfill).isEqualTo(ParallaxOptions.Gravity.END);
        assertThat(configured.mSeam).isEqualTo(ParallaxOptions.Seam.CUT);
        assertThat(configured.mHandoff).isEqualTo(0.75);
        assertThat(configured.mFallback).isEqualTo(ParallaxOptions.Fallback.MEASURE);

        select(restored, R.id.custom_seam, ParallaxOptions.Seam.HOLD);
        assertThat(restored.findViewById(R.id.custom_handoff_row).getVisibility())
                .isEqualTo(View.GONE);
        select(restored, R.id.custom_presentation, ParallaxOptions.Presentation.ONE_SCENE);
        assertThat(restored.findViewById(R.id.custom_handoff_row).getVisibility())
                .isEqualTo(View.VISIBLE);
        assertThat(restored.findViewById(R.id.custom_underfill_row).getVisibility())
                .isEqualTo(View.GONE);
    }

    @Test
    public void aFiniteGridMeasuresForAlignedEndsAndRestoresTheChosenFallbackAfterwards() {
        final PlaygroundOptions grid =
                new PlaygroundOptions.Builder().viewKind(ViewKind.gridView).build();
        final AtlasSetupActivity form = editor(grid).get();
        select(form, R.id.custom_edges, ParallaxOptions.Edges.ENDS_TOGETHER);
        assertThat(form.findViewById(R.id.custom_measure_grid_ends).getVisibility())
                .isEqualTo(View.VISIBLE);
        assertThat(form.findViewById(R.id.custom_fallback_row).getVisibility())
                .isEqualTo(View.GONE);
        final AtlasPair aligned = AtlasPair.fromBundle(preview(form).getBundleExtra("customPair"));
        assertThat(aligned.mFallback).isEqualTo(ParallaxOptions.Fallback.MEASURE);
        select(form, R.id.custom_edges, ParallaxOptions.Edges.GUTTERS);
        assertThat(form.findViewById(R.id.custom_fallback_row).getVisibility())
                .isEqualTo(View.VISIBLE);
        final AtlasPair local = AtlasPair.fromBundle(preview(form).getBundleExtra("customPair"));
        assertThat(local.mFallback).isEqualTo(ParallaxOptions.Fallback.LOCAL);
    }

    @Test
    public void chosenBackgroundGeometryDeterminesTheNumberOfPrintsInEachGroup() {
        final PlaygroundOptions front =
                new PlaygroundOptions.Builder().orientation(OrientationOption.vertical).build();
        final AtlasSetupActivity form = editor(front).get();
        select(form, R.id.custom_background, ViewKind.gridView);
        assertThat(form.findViewById(R.id.custom_pattern_row).getVisibility()).isEqualTo(View.GONE);
        assertThat(form.findViewById(R.id.custom_members_row).getVisibility())
                .isEqualTo(View.VISIBLE);
        select(form, R.id.custom_members, ViewsPerCellOption.four);
        final ParallaxGalleryActivity grid =
                Robolectric.buildActivity(ParallaxGalleryActivity.class, preview(form))
                        .setup()
                        .get();
        final AbstractAdapterView<?, ?> frontView = grid.findViewById(R.id.atlas_foreground);
        final AbstractAdapterView<?, ?> backGrid = grid.findViewById(R.id.atlas_background);
        assertThat(backGrid.getCount()).isEqualTo(frontView.getCount() * 4);
        assertAttachedPlane(grid, R.id.atlas_background, ViewKind.gridView);

        select(form, R.id.custom_background, ViewKind.gridPatternView);
        assertThat(form.findViewById(R.id.custom_pattern_row).getVisibility())
                .isEqualTo(View.VISIBLE);
        assertThat(form.findViewById(R.id.custom_ratio_row).getVisibility())
                .isEqualTo(View.VISIBLE);
        assertThat(form.findViewById(R.id.custom_members_row).getVisibility()).isEqualTo(View.GONE);
        select(form, R.id.custom_ratio, RatioOption.inverseGolden);
        for (final PatternOption pattern : PatternOption.values()) {
            select(form, R.id.custom_pattern, pattern);
            final Intent settings = preview(form);
            final AtlasPair pair = AtlasPair.fromBundle(settings.getBundleExtra("customPair"));
            assertThat(pair.mBackground.getPattern()).isEqualTo(pattern);
            assertThat(pair.mBackground.getRatio()).isEqualTo(RatioOption.inverseGolden);
            final ActivityController<ParallaxGalleryActivity> stage =
                    Robolectric.buildActivity(ParallaxGalleryActivity.class, settings).setup();
            assertAttachedPlane(stage.get(), R.id.atlas_background, ViewKind.gridPatternView);
            final AbstractAdapterView<?, ?> plane = stage.get().findViewById(R.id.atlas_background);
            final AtlasAdapter prints = (AtlasAdapter) plane.getAdapter();
            int position = 0;
            for (int scene = 0; scene < frontView.getCount(); scene++) {
                for (int member = 0; member < pattern.itemCountInGroup(scene); member++) {
                    assertThat(prints.sceneAt(position)).isEqualTo(scene);
                    assertThat(prints.memberAt(position)).isEqualTo(member);
                    position++;
                }
            }
            assertThat(prints.getCount()).isEqualTo(position);
            stage.pause().stop().destroy();
        }
        select(form, R.id.custom_background, ViewKind.listView);
        assertThat(form.findViewById(R.id.custom_ratio_row).getVisibility()).isEqualTo(View.GONE);
    }

    private static ActivityController<AtlasSetupActivity> editor(final PlaygroundOptions front) {
        final Context context = ApplicationProvider.getApplicationContext();
        return Robolectric.buildActivity(
                        AtlasSetupActivity.class,
                        SampleNavigator.intent(context, SampleDestination.atlasSetup(front)))
                .setup();
    }

    private static void select(
            final AtlasSetupActivity editor, final int spinnerId, final Enum<?> option) {
        final Spinner spinner = editor.findViewById(spinnerId);
        spinner.setSelection(option.ordinal());
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static Intent preview(final AtlasSetupActivity editor) {
        editor.findViewById(R.id.custom_preview_pair).performClick();
        return shadowOf(editor).getNextStartedActivity();
    }

    private static void assertAttachedPlane(
            final ParallaxGalleryActivity stage, final int planeId, final ViewKind kind) {
        final AbstractAdapterView<?, ?> plane = stage.findViewById(planeId);
        assertThat(plane.getClass().getName()).isEqualTo(kind.getXmlTag());
        final TextView summary = stage.findViewById(R.id.atlas_walk_hint);
        assertThat(plane.getChildCount())
                .as(summary.getText() + " attached " + kind.name())
                .isPositive();
        final View first = plane.getChildAt(0);
        assertThat(first.getWidth()).isPositive();
        assertThat(first.getHeight()).isPositive();
    }
}
