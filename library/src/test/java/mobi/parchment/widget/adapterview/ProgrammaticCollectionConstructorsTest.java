// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.view.View;
import android.view.View.MeasureSpec;
import java.util.Collections;
import mobi.parchment.widget.adapterview.SharedTestAdapters.FixedRows;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public final class ProgrammaticCollectionConstructorsTest {

    private static void layoutHost(final View host) {
        host.measure(
                MeasureSpec.makeMeasureSpec(480, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(400, MeasureSpec.EXACTLY));
        host.layout(0, 0, 480, 400);
    }

    @Test
    public void listViewProgrammaticConstructorSetsOrientationSnapAndNoId() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final ListView<FixedRows> horizontal =
                new ListView<>(activity, Orientation.horizontal, SnapPosition.onScreen);
        assertEquals(View.NO_ID, horizontal.getId());
        assertFalse(horizontal.sceneLayout().isVerticalScroll());
        assertEquals(SnapPosition.onScreen, horizontal.sceneLayout().getEffectiveSnapPosition());
        horizontal.setAdapter(new FixedRows(10, 120, 100));
        layoutHost(horizontal);
        assertTrue(horizontal.getChildCount() > 0);

        final ListView<FixedRows> vertical =
                new ListView<>(activity, Orientation.vertical, SnapPosition.start);
        assertEquals(View.NO_ID, vertical.getId());
        assertTrue(vertical.sceneLayout().isVerticalScroll());
        assertEquals(SnapPosition.start, vertical.sceneLayout().getEffectiveSnapPosition());

        // Subsequent default constructor must not inherit stale programmatic config.
        final ListView<FixedRows> defaultView = new ListView<>(activity);
        assertTrue(defaultView.sceneLayout().isVerticalScroll());
        assertEquals(SnapPosition.center, defaultView.sceneLayout().getEffectiveSnapPosition());

        assertThrows(
                NullPointerException.class,
                () -> new ListView<>(activity, null, SnapPosition.onScreen));
        assertThrows(
                NullPointerException.class,
                () -> new ListView<>(activity, Orientation.vertical, null));
    }

    @Test
    public void gridViewProgrammaticConstructorSetsOrientationSnapAndNoId() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final GridView<FixedRows> horizontal =
                new GridView<>(activity, Orientation.horizontal, SnapPosition.onScreen);
        assertEquals(View.NO_ID, horizontal.getId());
        assertFalse(horizontal.sceneLayout().isVerticalScroll());
        assertEquals(SnapPosition.onScreen, horizontal.sceneLayout().getEffectiveSnapPosition());
        horizontal.setFixedLaneCount(2);
        horizontal.setAdapter(new FixedRows(12, 120, 100));
        layoutHost(horizontal);
        assertTrue(horizontal.getChildCount() > 0);

        final GridView<FixedRows> defaultView = new GridView<>(activity);
        assertTrue(defaultView.sceneLayout().isVerticalScroll());
        assertEquals(SnapPosition.center, defaultView.sceneLayout().getEffectiveSnapPosition());
    }

    @Test
    public void gridPatternViewProgrammaticConstructorSetsOrientationSnapAndNoId() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final GridPatternView<FixedRows> horizontal =
                new GridPatternView<>(activity, Orientation.horizontal, SnapPosition.onScreen);
        assertEquals(View.NO_ID, horizontal.getId());
        assertFalse(horizontal.sceneLayout().isVerticalScroll());
        assertEquals(SnapPosition.onScreen, horizontal.sceneLayout().getEffectiveSnapPosition());
        horizontal.addGridPatternGroupDefinition(
                Collections.singletonList(new GridPatternItemDefinition(0, 0, 1, 1)));
        horizontal.setAdapter(new FixedRows(8, 120, 100));
        layoutHost(horizontal);
        assertTrue(horizontal.getChildCount() > 0);

        final GridPatternView<FixedRows> defaultView = new GridPatternView<>(activity);
        assertTrue(defaultView.sceneLayout().isVerticalScroll());
        assertEquals(SnapPosition.center, defaultView.sceneLayout().getEffectiveSnapPosition());
    }
}
