// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Application;
import android.content.Intent;
import android.view.View;
import android.widget.RadioButton;
import android.widget.TextView;
import androidx.test.core.app.ApplicationProvider;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class ParallaxGalleryTest {

    @Test
    public void passage_hasFiveIndependentlySizedPrints() {
        final ParallaxGalleryActivity activity = open(AtlasWalk.PASSAGE).get();
        final AbstractAdapterView<?, ?> front = activity.findViewById(R.id.atlas_foreground);
        final AbstractAdapterView<?, ?> back = activity.findViewById(R.id.atlas_background);
        assertThat(front.getCount()).isEqualTo(5);
        assertThat(back.getCount()).isEqualTo(5);
        assertThat(extent(front, 1, false)).isLessThan(extent(back, 1, false));
        assertThat(extent(front, 2, false)).isGreaterThan(extent(back, 2, false));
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
    public void presentationChoiceSurvivesRecreation() {
        final ActivityController<ParallaxGalleryActivity> controller = open(AtlasWalk.FIELD_CARDS);
        controller.get().findViewById(R.id.atlas_one_scene).performClick();
        controller.recreate();
        final RadioButton one = controller.get().findViewById(R.id.atlas_one_scene);
        assertThat(one.isChecked()).isTrue();
        final AbstractAdapterView<?, ?> front =
                controller.get().findViewById(R.id.atlas_foreground);
        assertThat(front.getCount()).isEqualTo(15);
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-port-mdpi")
    public void largeTypeKeepsTheOpeningCaptionAndPresentationControlsReadable() {
        RuntimeEnvironment.setFontScale(2f);
        final ParallaxGalleryActivity activity = open(AtlasWalk.PASSAGE).get();
        final AbstractAdapterView<?, ?> front = activity.findViewById(R.id.atlas_foreground);
        final View note = front.getChildAt(0);
        assertTextFits(note.findViewById(R.id.atlas_observation));
        assertTextFits(activity.findViewById(R.id.atlas_strip));
        assertTextFits(activity.findViewById(R.id.atlas_one_scene));
        assertThat(front.getHeight()).isGreaterThan(150);
        assertThat(note.getContentDescription().toString()).contains("Signal Point");
    }

    @Test
    @Config(qualifiers = "w640dp-h320dp-land-mdpi")
    public void landscapeKeepsTheStageBesideTheLargeTypeControls() {
        RuntimeEnvironment.setFontScale(2f);
        final ParallaxGalleryActivity activity = open(AtlasWalk.SOUNDINGS).get();
        final View stage = activity.findViewById(R.id.atlas_stage);
        final RadioButton choice = activity.findViewById(R.id.atlas_one_scene);
        assertThat(stage.getLeft()).isPositive();
        assertThat(stage.getHeight()).isGreaterThan(150);
        assertTextFits(choice);
        choice.performClick();
        assertThat(choice.isChecked()).isTrue();
    }

    private static void assertTextFits(final TextView text) {
        assertThat(text.getLayout()).isNotNull();
        final int lines = text.getLayout().getLineCount();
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
