// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class PatternFocusTest {
    @Test
    public void horizontalGroupsWithDifferentRowCountsKeepPhysicalAlignment() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final View root =
                activity.getLayoutInflater().inflate(R.layout.surface_grid_pattern_view, null);
        final GridPatternView<BaseAdapter> view = root.findViewById(R.id.surface_grid_pattern_view);
        view.add(column(4));
        view.add(column(2));
        view.setAdapter(new Rows());
        activity.setContentView(view);
        final int spec = View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY);
        view.measure(spec, spec);
        view.layout(0, 0, 300, 300);
        assertTrue(view.getChildAt(1).requestFocus());
        assertTrue(
                view.dispatchKeyEvent(
                        new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)));
        assertEquals(4, view.getPositionForView(view.findFocus()));
    }

    private static List<GridPatternItemDefinition> column(final int count) {
        final List<GridPatternItemDefinition> items = new ArrayList<>();
        for (int row = 0; row < count; row++)
            items.add(new GridPatternItemDefinition(row, 0, 1, 1));
        return items;
    }

    private static final class Rows extends BaseAdapter {
        @Override
        public int getCount() {
            return 12;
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
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final View child = recycled == null ? new View(parent.getContext()) : recycled;
            child.setFocusableInTouchMode(true);
            return child;
        }
    }
}
