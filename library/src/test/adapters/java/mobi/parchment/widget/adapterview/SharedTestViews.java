// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;

/**
 * Shared Robolectric view and bridge test doubles for {@code :library} unit tests: {@link
 * MyViewGroup}, {@link HorizontalListView}, {@link VerticalListView}, {@link
 * NoOpLayoutManagerBridge}, and {@link FakeThermalSource}.
 */
final class SharedTestViews {

    private SharedTestViews() {}

    /** Lightweight {@link LinearLayout} {@link AdapterViewHandler} tracking attached children. */
    static class MyViewGroup extends LinearLayout implements AdapterViewHandler {
        final List<View> mViews = new ArrayList<View>();

        MyViewGroup(final Context context) {
            super(context);
        }

        MyViewGroup(final Context context, final int uniformPadding) {
            super(context);
            setPadding(uniformPadding, uniformPadding, uniformPadding, uniformPadding);
        }

        View forPosition(final int position) {
            Collections.sort(
                    mViews,
                    new Comparator<View>() {
                        @Override
                        public int compare(final View lhs, final View rhs) {
                            return lhs.getLeft() - rhs.getLeft();
                        }
                    });
            return mViews.get(position);
        }

        @Override
        public boolean addViewInAdapterView(
                final View view, final int index, final ViewGroup.LayoutParams layoutParams) {
            mViews.add(index, view);
            return true;
        }

        @Override
        public void removeViewInAdapterView(final View view) {
            mViews.remove(view);
        }
    }

    /** Programmatic horizontal {@link ListView} configured with {@link SnapPosition#onScreen}. */
    static class HorizontalListView extends ListView<BaseAdapter> {
        HorizontalListView(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            final AdapterViewManager recycler = new AdapterViewManager();
            final LayoutManagerAttributes layoutAttributes =
                    new LayoutManagerAttributes(
                            false,
                            false,
                            false,
                            0,
                            SnapPosition.onScreen,
                            false,
                            0,
                            false,
                            false,
                            false);
            final ListLayoutManager layout =
                    new ListLayoutManager(this, this, recycler, layoutAttributes);
            return createAdapterViewInitializer(context, false, recycler, layout, false, null, 0);
        }
    }

    /**
     * Programmatic vertical {@link ListView} configured with {@link SnapPosition#onScreen} and
     * deterministic frame stepping.
     */
    static class VerticalListView<A extends Adapter> extends ListView<A> {
        AdapterViewInitializer<View> mInitializer;

        VerticalListView(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            final AdapterViewManager recycler = new AdapterViewManager();
            final LayoutManagerAttributes layoutAttributes =
                    new LayoutManagerAttributes(
                            false,
                            false,
                            false,
                            0,
                            SnapPosition.onScreen,
                            false,
                            0,
                            false,
                            false,
                            true);
            final ListLayoutManager layout =
                    new ListLayoutManager(this, this, recycler, layoutAttributes);
            mInitializer =
                    createAdapterViewInitializer(context, false, recycler, layout, true, null, 0);
            return mInitializer;
        }

        void advanceSettlingFrame(final long deltaNanos) {
            final long base = mInitializer.getChildTouchListener().nowNanos();
            final long frameTime = base + deltaNanos;
            final long deadline = frameTime + 16_666_667L;
            ((AbstractAdapterView<?, ?>) this)
                    .mVsyncScheduler.dispatchFrameForTest(frameTime, frameTime, deadline);
        }
    }

    /** No-op {@link LayoutManagerBridge} for gesture and hit-test unit tests. */
    static final class NoOpLayoutManagerBridge extends LayoutManagerBridge {
        NoOpLayoutManagerBridge() {
            super(null);
        }

        @Override
        public void setAnimationStoppedListener(final AnimationStoppedListener listener) {}

        @Override
        public int onSingleTapUp(final ViewGroup parent, final View view) {
            return 0;
        }

        @Override
        public int snapTo(final ViewGroup parent) {
            return 0;
        }

        @Override
        public boolean snapsToItem() {
            return false;
        }
    }

    /** Mutable {@link ThermalGovernor.ThermalSignalSource} for thermal-tier unit tests. */
    static final class FakeThermalSource implements ThermalGovernor.ThermalSignalSource {
        float mHeadroom;
        int mStatus = ThermalGovernor.STATUS_NONE;

        FakeThermalSource() {
            this(Float.NaN);
        }

        FakeThermalSource(final float initialHeadroom) {
            mHeadroom = initialHeadroom;
        }

        @Override
        public float getThermalHeadroom(final int forecastSeconds) {
            return mHeadroom;
        }

        @Override
        public int getCurrentThermalStatus() {
            return mStatus;
        }

        @Override
        public Map<Integer, Float> getThermalHeadroomThresholds() {
            return null;
        }

        @Override
        public boolean registerHeadroomListener(final ThermalGovernor.HeadroomObserver observer) {
            return false;
        }

        @Override
        public void unregisterHeadroomListener() {}

        @Override
        public boolean registerStatusListener(final ThermalGovernor.StatusObserver observer) {
            return false;
        }

        @Override
        public void unregisterStatusListener() {}
    }
}
