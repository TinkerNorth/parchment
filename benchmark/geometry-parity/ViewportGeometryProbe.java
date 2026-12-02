// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.app.Activity;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import java.util.Arrays;
import java.util.Locale;
import java.util.TreeMap;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class ViewportGeometryProbe {
    private static final int WIDTH = 183;
    private static final int HEIGHT = 156;
    private static final int ROW_EXTENT = 54;
    private static final int[] ITEM_COUNTS = {3, 9, 67};
    private static final int[] DISPLACEMENTS = {
        0, -1, -130, -370, 45, -520, 1200, -12000, 19650, -17
    };
    private static final boolean[] PADDING = {false, true};
    private static final int[] CONFIGURATIONS = {
        R.xml.parity_horizontal_finite, R.xml.parity_horizontal_circular,
        R.xml.parity_vertical_finite, R.xml.parity_vertical_circular
    };

    @Test
    public void captureViewportPositionsAndPixelBounds() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        for (final int configuration : CONFIGURATIONS) {
            final AttributeSet attributes = Robolectric.getAttributeSetFromXml(configuration);
            final String name = activity.getResources().getResourceEntryName(configuration);
            for (final int count : ITEM_COUNTS) {
                for (final boolean padded : PADDING) {
                    final String scenario = name + " " + count + " " + padded;
                    capture(pattern(activity, attributes, count), "pattern " + scenario, padded);
                    capture(list(activity, attributes, count), "list " + scenario, padded);
                }
            }
        }
    }

    private static GridPatternView<BaseAdapter> pattern(
            final Activity activity, final AttributeSet attributes, final int count) {
        final GridPatternView<BaseAdapter> view = new GridPatternView<>(activity, attributes);
        view.addGridPatternGroupDefinition(
                Arrays.asList(
                        new GridPatternItemDefinition(1, 2, 1, 3),
                        new GridPatternItemDefinition(0, 0, 1, 1),
                        new GridPatternItemDefinition(1, 0, 1, 2),
                        new GridPatternItemDefinition(0, 3, 1, 2)));
        view.addGridPatternGroupDefinition(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 1, 1, 2),
                        new GridPatternItemDefinition(1, 0, 2, 1)));
        view.setAdapter(new Rows(count));
        return view;
    }

    private static ListView<BaseAdapter> list(
            final Activity activity, final AttributeSet attributes, final int count) {
        final ListView<BaseAdapter> view = new ListView<>(activity, attributes);
        view.setAdapter(new FixedRows(count));
        return view;
    }

    private static void capture(
            final AbstractAdapterView<?, ?> view, final String scenario, final boolean padded) {
        if (padded) view.setPadding(23, 9, 17, 11);
        final int widthSpec = View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY);
        final int heightSpec = View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY);
        view.measure(widthSpec, heightSpec);
        view.layout(0, 0, WIDTH, HEIGHT);
        for (final int delta : DISPLACEMENTS) {
            if (delta != 0) view.scrollForInput(delta);
            final TreeMap<Integer, String> bounds = new TreeMap<>();
            for (int index = 0; index < view.getChildCount(); index++) {
                final View child = view.getChildAt(index);
                if (!intersectsViewport(child)) continue;
                final int position = view.getPositionForView(child);
                final String pixels =
                        String.format(
                                Locale.ROOT,
                                "%d,%d,%d,%d",
                                child.getLeft(),
                                child.getTop(),
                                child.getRight(),
                                child.getBottom());
                if (bounds.put(position, pixels) != null) {
                    throw new AssertionError("Repeated visible position " + position);
                }
            }
            System.out.printf(
                    Locale.ROOT,
                    "viewport %s %d %d..%d %s%n",
                    scenario,
                    delta,
                    view.getFirstVisiblePosition(),
                    view.getLastVisiblePosition(),
                    bounds);
        }
    }

    private static boolean intersectsViewport(final View view) {
        return view.getLeft() < WIDTH
                && view.getRight() > 0
                && view.getTop() < HEIGHT
                && view.getBottom() > 0;
    }

    private static class Rows extends BaseAdapter {
        private final int mCount;

        private Rows(final int count) {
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
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            if (recycled != null) return recycled;
            return new View(parent.getContext());
        }
    }

    private static final class FixedRows extends Rows implements FixedItemExtentProvider {
        private FixedRows(final int count) {
            super(count);
        }

        @Override
        public int getFixedItemExtent(final ViewGroup viewport, final boolean vertical) {
            return ROW_EXTENT;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final View row = super.getView(position, recycled, parent);
            row.setLayoutParams(new ViewGroup.LayoutParams(ROW_EXTENT, ROW_EXTENT));
            return row;
        }
    }
}
