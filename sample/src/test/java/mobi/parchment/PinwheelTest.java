// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.content.Intent;
import android.graphics.Rect;
import android.view.View;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.playground.PlaygroundXml;
import mobi.parchment.sample.R;
import mobi.parchment.ui.feature.playground.PlaygroundForm;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "w480dp-h800dp-mdpi")
public final class PinwheelTest {
    private static final String PINWHEEL = "Pinwheel";
    private static final int BREADTH = 420;

    @Test
    public void theBackgroundPickerAndForegroundEditorUseTheSamePatternOrder() {
        final PlaygroundActivity setup =
                Robolectric.buildActivity(PlaygroundActivity.class).setup().get();
        final String[] backgrounds = setup.getResources().getStringArray(R.array.atlas_patterns);
        assertThat(backgrounds).containsOnlyOnce(PINWHEEL);
        final RadioGroup choices = setup.findViewById(R.id.playground_pattern);
        final List<String> labels = new ArrayList<>();
        for (int index = 0; index < choices.getChildCount(); index++) {
            final RadioButton choice = (RadioButton) choices.getChildAt(index);
            labels.add(choice.getText().toString());
        }
        assertThat(labels).containsExactly(backgrounds);
    }

    @Test
    public void aHorizontalPinwheelKeepsItsLeadingSpaceAndOpenCenterThroughTheLastPair() {
        final GridPatternView<?> strip = lastPair(R.id.playground_orientation_horizontal);
        assertThat(tile(strip, 16)).isEqualTo(new Rect(60, 60, 300, 180));
        assertThat(tile(strip, 17)).isEqualTo(new Rect(300, 60, 420, 300));
    }

    @Test
    public void aVerticalPinwheelKeepsItsLeadingSpaceAndOpenCenterThroughTheLastPair() {
        final GridPatternView<?> strip = lastPair(R.id.playground_orientation_vertical);
        assertThat(tile(strip, 16)).isEqualTo(new Rect(60, 180, 300, 300));
        assertThat(tile(strip, 17)).isEqualTo(new Rect(300, 180, 420, 420));
    }

    private static GridPatternView<?> lastPair(final int orientation) {
        final GridPatternView<?> grid = preview(orientation);
        final int width = BREADTH + grid.getPaddingLeft() + grid.getPaddingRight();
        final int height = BREADTH + grid.getPaddingTop() + grid.getPaddingBottom();
        grid.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        grid.layout(0, 0, width, height);
        assertThat(grid.getCount()).isEqualTo(18);
        final Rect first = tile(grid, 0);
        assertThat(first).isEqualTo(new Rect(60, 60, 300, 180));
        assertThat(tile(grid, 1)).isEqualTo(new Rect(300, 60, 420, 300));
        assertThat(tile(grid, 2)).isEqualTo(new Rect(60, 180, 180, 420));
        assertThat(tile(grid, 3)).isEqualTo(new Rect(180, 300, 420, 420));
        assertThat(grid.scrollByPixels(BREADTH)).isEqualTo(BREADTH);
        assertThat(tile(grid, 4)).isEqualTo(first);
        grid.scrollByPixels(BREADTH * 4);
        assertThat(grid.scrollByPixels(1)).isZero();
        return grid;
    }

    private static Rect tile(final GridPatternView<?> grid, final int position) {
        for (int index = 0; index < grid.getChildCount(); index++) {
            final View tile = grid.getChildAt(index);
            if (grid.getPositionForView(tile) != position) continue;
            final Rect bounds = new Rect();
            tile.getHitRect(bounds);
            bounds.offset(-grid.getPaddingLeft(), -grid.getPaddingTop());
            return bounds;
        }
        throw new AssertionError("Missing tile " + position);
    }

    private static GridPatternView<?> preview(final int orientation) {
        final ActivityController<PlaygroundActivity> screen =
                Robolectric.buildActivity(PlaygroundActivity.class).setup();
        final PlaygroundActivity setup = screen.get();
        setup.findViewById(R.id.playground_view_kind_grid_pattern_view).performClick();
        setup.findViewById(orientation).performClick();
        setup.findViewById(R.id.playground_cell_spacing_none).performClick();
        setup.findViewById(R.id.playground_ratio_square).performClick();
        setup.findViewById(R.id.playground_pattern_pinwheel).performClick();
        screen.recreate();
        final PlaygroundActivity restored = screen.get();
        assertThat(PlaygroundXml.of(new PlaygroundForm(restored).read(), restored.getResources()))
                .contains("PatternOption.pinwheel");
        restored.findViewById(R.id.playground_show).performClick();
        final Intent request = shadowOf(restored).getNextStartedActivity();
        final DemoActivity preview =
                Robolectric.buildActivity(DemoActivity.class, request).setup().get();
        return preview.findViewById(R.id.parchment_view);
    }
}
