// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Matrix;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.test.core.app.ApplicationProvider;
import java.util.HashSet;
import java.util.Set;
import mobi.parchment.playground.PatternOption;
import mobi.parchment.playground.PlaygroundOptions;
import mobi.parchment.playground.ViewKind;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.ParallaxView;
import mobi.parchment.widget.adapterview.RecyclerParallaxView;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;

@RunWith(RobolectricTestRunner.class)
public class ParallaxGalleryTest {

    @Test
    public void eachNamedWalkDisplaysItsFixedPresentation() {
        for (final AtlasWalk walk : AtlasWalk.values()) {
            final ActivityController<ParallaxGalleryActivity> controller = open(walk);
            final ParallaxGalleryActivity activity = controller.get();
            final boolean strip = walk == AtlasWalk.PASSAGE || walk == AtlasWalk.FIELD_CARDS;
            assertWalk(activity, walk, strip ? R.string.atlas_strip : R.string.atlas_isolated);
            final TextView mode = activity.findViewById(R.id.atlas_mode);
            assertThat(mode.isClickable()).isFalse();
            assertThat(mode.isFocusable()).isFalse();
            controller.pause().stop().destroy();
        }
    }

    @Test
    public void passage_hasFiveIndependentlySizedPrints() {
        final ParallaxGalleryActivity activity = open(AtlasWalk.PASSAGE).get();
        final AbstractAdapterView<?, ?> front = activity.findViewById(R.id.atlas_foreground);
        final AbstractAdapterView<?, ?> back = activity.findViewById(R.id.atlas_background);
        assertThat(front.getCount()).isEqualTo(5);
        assertThat(back.getCount()).isEqualTo(5);
        assertThat(extent(front, 2, false)).isLessThan(extent(back, 2, false));
        assertThat(extent(front, 3, false)).isGreaterThan(extent(back, 3, false));
    }

    @Test
    public void soundings_travelsInsideOnePairWithDifferentExtents() {
        final ParallaxGalleryActivity activity = open(AtlasWalk.SOUNDINGS).get();
        final AbstractAdapterView<?, ?> front = activity.findViewById(R.id.atlas_foreground);
        final AbstractAdapterView<?, ?> back = activity.findViewById(R.id.atlas_background);
        assertThat(front.getCount()).isOne();
        assertThat(back.getCount()).isOne();
        assertThat(extent(front, 0, true)).isGreaterThan(extent(back, 0, true));
        assertThat(extent(back, 0, true)).isGreaterThan(back.getHeight());
    }

    @Test
    public void fieldCards_pairsFifteenForegroundTilesWithFivePrints() {
        final ParallaxGalleryActivity activity = open(AtlasWalk.FIELD_CARDS).get();
        final AbstractAdapterView<?, ?> front = activity.findViewById(R.id.atlas_foreground);
        final AbstractAdapterView<?, ?> back = activity.findViewById(R.id.atlas_background);
        assertThat(front).isInstanceOf(GridPatternView.class);
        assertThat(front.getCount()).isEqualTo(15);
        assertThat(back.getCount()).isEqualTo(5);
    }

    @Test
    public void contactSheets_pairsFiveCaptionsWithFifteenBackgroundTiles() {
        final ParallaxGalleryActivity activity = open(AtlasWalk.CONTACT_SHEETS).get();
        final AbstractAdapterView<?, ?> front = activity.findViewById(R.id.atlas_foreground);
        final AbstractAdapterView<?, ?> back = activity.findViewById(R.id.atlas_background);
        assertThat(front.getCount()).isEqualTo(5);
        assertThat(back).isInstanceOf(GridPatternView.class);
        assertThat(back.getCount()).isEqualTo(15);
    }

    @Test
    public void choosingAnotherWalkReplacesItsLayoutAndRestoresThatWalkOnRecreation() {
        final ActivityController<ParallaxGalleryActivity> controller = open(AtlasWalk.FIELD_CARDS);
        final AlertDialog chooser = chooseWalk(controller.get());
        assertThat(chooser.getListView().getCheckedItemPosition())
                .isEqualTo(AtlasWalk.FIELD_CARDS.ordinal());
        assertThat(chooser.getListView().getCount()).isEqualTo(AtlasWalk.values().length);

        shadowOf(chooser).clickOnItem(AtlasWalk.CONTACT_SHEETS.ordinal());
        assertThat(chooser.isShowing()).isFalse();
        assertWalk(controller.get(), AtlasWalk.CONTACT_SHEETS, R.string.atlas_isolated);

        controller.recreate();
        assertWalk(controller.get(), AtlasWalk.CONTACT_SHEETS, R.string.atlas_isolated);
        assertThat(controller.get().<View>findViewById(R.id.atlas_background))
                .isInstanceOf(GridPatternView.class);
    }

    @Test
    public void cancelOrReselectKeepsTheCurrentPair() {
        final ParallaxGalleryActivity activity = open(AtlasWalk.PASSAGE).get();
        final ParallaxView original = pair(activity);
        final AlertDialog chooser = chooseWalk(activity);
        chooser.getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
        assertThat(pair(activity)).isSameAs(original);

        shadowOf(chooseWalk(activity)).clickOnItem(AtlasWalk.PASSAGE.ordinal());
        assertThat(pair(activity)).isSameAs(original);
    }

    @Test
    public void rotationKeepsAnOpenWalkChooserAndItsCurrentSelection() {
        final ActivityController<ParallaxGalleryActivity> controller = open(AtlasWalk.SOUNDINGS);
        chooseWalk(controller.get());
        controller.recreate();
        final AlertDialog restored = ShadowAlertDialog.getLatestAlertDialog();
        assertThat(restored.isShowing()).isTrue();
        assertThat(restored.getListView().getCheckedItemPosition())
                .isEqualTo(AtlasWalk.SOUNDINGS.ordinal());
    }

    @Test
    public void regularGridPrintsShowThePlaceAndDetailInsteadOfCompassBearings() {
        final Context context = ApplicationProvider.getApplicationContext();
        final AtlasAdapter adapter =
                AtlasAdapter.forPlane(
                        context,
                        new PlaygroundOptions.Builder().viewKind(ViewKind.gridView).build(),
                        false);
        final FrameLayout parent = new FrameLayout(context);
        final AtlasPrint first = (AtlasPrint) adapter.getView(0, null, parent);
        final TextView mark = (TextView) first.getChildAt(1);
        assertThat(mark.getText().toString()).isEqualTo(adapter.getItem(0));

        adapter.getView(1, first, parent);
        assertThat(mark.getText().toString()).isEqualTo(adapter.getItem(1));
    }

    @Test
    public void magazineGroupHasFourDistinctLabeledDetailsAroundItsOpeningPrint() {
        final Context context = ApplicationProvider.getApplicationContext();
        final PlaygroundOptions options =
                new PlaygroundOptions.Builder()
                        .viewKind(ViewKind.gridPatternView)
                        .pattern(PatternOption.magazine)
                        .build();
        final AtlasAdapter prints = AtlasAdapter.forPlane(context, options, false);
        final AtlasAdapter notes = AtlasAdapter.forPlane(context, options, true);
        final FrameLayout viewport = new FrameLayout(context);
        final AtlasPrint card = (AtlasPrint) prints.getView(1, null, viewport);
        final CoastImage image = (CoastImage) card.getChildAt(0);
        image.layout(0, 0, 150, 150);
        image.setImageDrawable(context.getDrawable(R.drawable.atlas_arch));
        final TextView caption = (TextView) card.getChildAt(1);
        final Set<String> names = new HashSet<>();
        final Set<String> crops = new HashSet<>();
        for (int position = 1; position <= 5; position++) {
            prints.getView(position, card, viewport);
            final String title = caption.getText().toString();
            assertThat(title).isEqualTo(notes.getItem(position));
            names.add(title);
            final Matrix crop = image.getImageMatrix();
            crops.add(crop.toShortString());
        }
        assertThat(names)
                .containsExactlyInAnyOrder(
                        "Fog Arch", "Stone vault", "Blue channel", "Cliff mist", "Cresting wave");
        assertThat(crops).hasSize(5);
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-port-mdpi")
    public void largeTypePreservesTheCaptionAndWalkNavigationInPortrait() {
        RuntimeEnvironment.setFontScale(2f);
        final ParallaxGalleryActivity activity = open(AtlasWalk.PASSAGE).get();
        final AbstractAdapterView<?, ?> front = activity.findViewById(R.id.atlas_foreground);
        final View note = front.getChildAt(0);
        assertTextFits(note.findViewById(R.id.atlas_observation));
        assertTextFits(activity.findViewById(R.id.atlas_mode));
        assertTextFits(activity.findViewById(R.id.atlas_navigate));
        assertThat(front.getHeight()).isGreaterThan(150);
        assertThat(note.getContentDescription().toString()).contains("Signal Point");
    }

    @Test
    @Config(qualifiers = "w640dp-h320dp-land-mdpi")
    public void landscapeKeepsTheStageBesideTheLargeTypeWalkNavigation() {
        RuntimeEnvironment.setFontScale(2f);
        final ParallaxGalleryActivity activity = open(AtlasWalk.SOUNDINGS).get();
        final View stage = activity.findViewById(R.id.atlas_stage);
        final Button navigate = activity.findViewById(R.id.atlas_navigate);
        assertThat(stage.getLeft()).isPositive();
        assertThat(stage.getHeight()).isGreaterThan(150);
        assertTextFits(activity.findViewById(R.id.atlas_mode));
        assertTextFits(navigate);
        assertThat(chooseWalk(activity).isShowing()).isTrue();
    }

    private static void assertWalk(
            final ParallaxGalleryActivity activity, final AtlasWalk walk, final int presentation) {
        final TextView title = activity.findViewById(R.id.atlas_walk_title);
        final TextView mode = activity.findViewById(R.id.atlas_mode);
        assertThat(title.getText().toString()).isEqualTo(activity.getString(walk.mTitle));
        assertThat(mode.getText().toString()).isEqualTo(activity.getString(presentation));
        if (walk == AtlasWalk.FIELD_LOG) {
            final FrameLayout stage = activity.findViewById(R.id.atlas_stage);
            assertThat(((RecyclerParallaxView) stage.getChildAt(0)).getOptions())
                    .isSameAs(walk.mOptions);
        } else {
            assertThat(pair(activity).getOptions()).isSameAs(walk.mOptions);
        }
    }

    private static ParallaxView pair(final ParallaxGalleryActivity activity) {
        final FrameLayout stage = activity.findViewById(R.id.atlas_stage);
        return (ParallaxView) stage.getChildAt(0);
    }

    private static AlertDialog chooseWalk(final ParallaxGalleryActivity activity) {
        activity.findViewById(R.id.atlas_navigate).performClick();
        return ShadowAlertDialog.getLatestAlertDialog();
    }

    private static void assertTextFits(final TextView text) {
        assertThat(text.getLayout()).isNotNull();
        final int lines = text.getLayout().getLineCount();
        assertThat(lines).isPositive();
        for (int line = 0; line < lines; line++)
            assertThat(text.getLayout().getEllipsisCount(line)).isZero();
        final int bottom = text.getLayout().getLineBottom(lines - 1);
        assertThat(
                        text.getHeight()
                                - text.getCompoundPaddingTop()
                                - text.getCompoundPaddingBottom())
                .isGreaterThanOrEqualTo(bottom);
    }

    private static ActivityController<ParallaxGalleryActivity> open(final AtlasWalk walk) {
        final Intent intent =
                ParallaxGalleryActivity.intentFor(
                        ApplicationProvider.getApplicationContext(), walk);
        return Robolectric.buildActivity(ParallaxGalleryActivity.class, intent).setup();
    }

    private static int extent(
            final AbstractAdapterView<?, ?> view, final int position, final boolean vertical) {
        final ItemExtentProvider provider = (ItemExtentProvider) view.getAdapter();
        return provider.getItemExtent(position, view, vertical);
    }
}
