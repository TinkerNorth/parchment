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
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import java.util.Collections;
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

    private static final class FixedBoxAdapter extends BaseAdapter {
        private final int mCount;

        FixedBoxAdapter(final int count) {
            mCount = count;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view = convertView != null ? convertView : new View(parent.getContext());
            view.setLayoutParams(new ViewGroup.LayoutParams(120, 100));
            return view;
        }
    }

    private static void layoutHost(final View host) {
        host.measure(
                MeasureSpec.makeMeasureSpec(480, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(400, MeasureSpec.EXACTLY));
        host.layout(0, 0, 480, 400);
    }

    @Test
    public void listViewProgrammaticConstructorSetsOrientationSnapAndNoId() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final ListView<FixedBoxAdapter> horizontal =
                new ListView<>(activity, Orientation.horizontal, SnapPosition.onScreen);
        assertEquals(View.NO_ID, horizontal.getId());
        assertFalse(horizontal.sceneLayout().isVerticalScroll());
        assertEquals(SnapPosition.onScreen, horizontal.sceneLayout().getEffectiveSnapPosition());
        horizontal.setAdapter(new FixedBoxAdapter(10));
        layoutHost(horizontal);
        assertTrue(horizontal.getChildCount() > 0);

        final ListView<FixedBoxAdapter> vertical =
                new ListView<>(activity, Orientation.vertical, SnapPosition.start);
        assertEquals(View.NO_ID, vertical.getId());
        assertTrue(vertical.sceneLayout().isVerticalScroll());
        assertEquals(SnapPosition.start, vertical.sceneLayout().getEffectiveSnapPosition());

        // Subsequent default constructor must not inherit stale programmatic config.
        final ListView<FixedBoxAdapter> defaultView = new ListView<>(activity);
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
        final GridView<FixedBoxAdapter> horizontal =
                new GridView<>(activity, Orientation.horizontal, SnapPosition.onScreen);
        assertEquals(View.NO_ID, horizontal.getId());
        assertFalse(horizontal.sceneLayout().isVerticalScroll());
        assertEquals(SnapPosition.onScreen, horizontal.sceneLayout().getEffectiveSnapPosition());
        horizontal.setFixedLaneCount(2);
        horizontal.setAdapter(new FixedBoxAdapter(12));
        layoutHost(horizontal);
        assertTrue(horizontal.getChildCount() > 0);

        final GridView<FixedBoxAdapter> defaultView = new GridView<>(activity);
        assertTrue(defaultView.sceneLayout().isVerticalScroll());
        assertEquals(SnapPosition.center, defaultView.sceneLayout().getEffectiveSnapPosition());
    }

    @Test
    public void gridPatternViewProgrammaticConstructorSetsOrientationSnapAndNoId() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final GridPatternView<FixedBoxAdapter> horizontal =
                new GridPatternView<>(activity, Orientation.horizontal, SnapPosition.onScreen);
        assertEquals(View.NO_ID, horizontal.getId());
        assertFalse(horizontal.sceneLayout().isVerticalScroll());
        assertEquals(SnapPosition.onScreen, horizontal.sceneLayout().getEffectiveSnapPosition());
        horizontal.addGridPatternGroupDefinition(
                Collections.singletonList(new GridPatternItemDefinition(0, 0, 1, 1)));
        horizontal.setAdapter(new FixedBoxAdapter(8));
        layoutHost(horizontal);
        assertTrue(horizontal.getChildCount() > 0);

        final GridPatternView<FixedBoxAdapter> defaultView = new GridPatternView<>(activity);
        assertTrue(defaultView.sceneLayout().isVerticalScroll());
        assertEquals(SnapPosition.center, defaultView.sceneLayout().getEffectiveSnapPosition());
    }
}
