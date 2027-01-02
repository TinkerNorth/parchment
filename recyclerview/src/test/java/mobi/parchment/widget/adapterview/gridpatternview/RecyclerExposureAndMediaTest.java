// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import mobi.parchment.widget.adapterview.MediaForecastSubscription;
import mobi.parchment.widget.adapterview.MediaTarget;
import mobi.parchment.widget.adapterview.OnTileExposureListener;
import mobi.parchment.widget.adapterview.OnUpcomingMediaListener;
import mobi.parchment.widget.adapterview.TileExposure;
import mobi.parchment.widget.adapterview.TileExposureSubscription;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowLooper;

@RunWith(RobolectricTestRunner.class)
public final class RecyclerExposureAndMediaTest {

    @Test
    public void tileExposureHandlesReadyGuardsAdapterSwapsStableAndUnstableIdsAndNonPatternPin() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final OverrideRecyclerView host = new OverrideRecyclerView(activity);
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        root.addView(host, new FrameLayout.LayoutParams(100, 200));

        final List<TileExposure> entered = new ArrayList<>();
        final List<TileExposure> exited = new ArrayList<>();
        final TileExposureSubscription sub =
                RecyclerTileExposure.observe(
                        host,
                        0.5,
                        0L,
                        new OnTileExposureListener() {
                            @Override
                            public void onTileEntered(final TileExposure tile) {
                                entered.add(tile);
                            }

                            @Override
                            public void onTileExited(final TileExposure tile) {
                                exited.add(tile);
                            }
                        });
        try {
            // 1) Not laid out yet + null adapter -> ready() false.
            host.getViewTreeObserver().dispatchOnPreDraw();
            ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS);
            assertThat(entered).isEmpty();

            // 2) Install LinearLayoutManager (non-PatternLayoutManager -> pinned() returns null)
            //    and an adapter WITHOUT stable IDs.
            final ExposureAdapter unstable = new ExposureAdapter(5, false);
            host.setLayoutManager(new LinearLayoutManager(activity));
            host.setAdapter(unstable);
            layout(root, 100, 200);

            // Exercise ready() false branches: layoutRequested, computingLayout, pendingUpdates.
            host.requestLayout();
            host.getViewTreeObserver().dispatchOnPreDraw();
            layout(root, 100, 200);

            host.mComputingLayoutOverride = Boolean.TRUE;
            host.getViewTreeObserver().dispatchOnPreDraw();
            host.mComputingLayoutOverride = null;

            host.mPendingUpdatesOverride = Boolean.TRUE;
            host.getViewTreeObserver().dispatchOnPreDraw();
            host.mPendingUpdatesOverride = null;

            // Ready sample with unstable IDs reports entries without stable IDs.
            host.getViewTreeObserver().dispatchOnPreDraw();
            ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS);
            assertThat(entered).isNotEmpty();
            assertThat(entered.get(0).getStableId()).isNull();

            // Exercise all five AdapterDataObserver callbacks on the watched adapter.
            unstable.notifyDataSetChanged();
            unstable.notifyItemRangeChanged(0, 1, "payload");
            unstable.mCount++;
            unstable.notifyItemInserted(0);
            unstable.mCount--;
            unstable.notifyItemRemoved(0);
            unstable.notifyItemMoved(0, 1);
            layout(root, 100, 200);
            host.getViewTreeObserver().dispatchOnPreDraw();
            ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS);

            // 3) Swap to PatternLayoutManager + adapter WITH stable IDs.
            entered.clear();
            final ExposureAdapter stable = new ExposureAdapter(5, true);
            host.setLayoutManager(singleVerticalPattern());
            host.setAdapter(stable);
            layout(root, 100, 200);
            host.getViewTreeObserver().dispatchOnPreDraw();
            ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS);
            assertThat(entered).isNotEmpty();
            assertThat(entered.get(0).getStableId()).isNotNull();

            // 4) Swap adapter back to null exercises adapter() unregister with current == null.
            host.setAdapter(null);
            layout(root, 100, 200);
            host.getViewTreeObserver().dispatchOnPreDraw();
            ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS);
            assertThat(exited).isNotEmpty();
        } finally {
            sub.close();
        }
    }

    @Test
    public void upcomingMediaCollectHandlesNonPatternUnstableIdsAndMidLoopMutations() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final OverrideRecyclerView host = new OverrideRecyclerView(activity);
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        root.addView(host, new FrameLayout.LayoutParams(100, 200));

        final List<MediaTarget> requested = new ArrayList<>();
        final MediaForecastSubscription sub =
                RecyclerUpcomingMedia.observe(
                        host,
                        new OnUpcomingMediaListener() {
                            @Override
                            public void onMediaRequested(final MediaTarget target) {
                                requested.add(target);
                            }

                            @Override
                            public void onMediaCancelled(final MediaTarget target) {}
                        });
        try {
            // 1) Non-PatternLayoutManager -> collect returns false.
            host.setLayoutManager(new LinearLayoutManager(activity));
            host.setAdapter(new ExposureAdapter(10, true));
            layout(host, 100, 200);
            ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
            assertThat(requested).isEmpty();

            // 2) PatternLayoutManager with null adapter -> returns false.
            final PatternLayoutManager pattern = singleVerticalPattern();
            host.setLayoutManager(pattern);
            host.setAdapter(null);
            layout(host, 100, 200);
            ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
            assertThat(requested).isEmpty();

            // 3) PatternLayoutManager with unstable IDs -> returns false.
            host.setAdapter(new ExposureAdapter(10, false));
            layout(host, 100, 200);
            ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
            assertThat(requested).isEmpty();

            // 4) PatternLayoutManager with stable IDs but layout requested -> mediaPositions false.
            final MutatingStableAdapter stable = new MutatingStableAdapter(10);
            host.setAdapter(stable);
            layout(host, 100, 200);
            host.requestLayout();
            host.getViewTreeObserver().dispatchOnPreDraw();
            assertThat(requested).isEmpty();
            layout(host, 100, 200);
            host.scrollBy(0, 10);
            ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);

            // 5) Mid-loop mutation: swap adapter inside getItemId (only triggered on collect()).
            requested.clear();
            stable.mOnGetItemId = () -> host.setAdapter(new ExposureAdapter(10, false));
            host.scrollBy(0, 1);
            ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
            assertThat(requested).isEmpty();

            // 6) Mid-loop mutation: swap layout manager inside getItemId.
            host.setAdapter(stable);
            layout(host, 100, 200);
            host.scrollBy(0, 10);
            ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
            requested.clear();
            stable.mOnGetItemId = () -> host.setLayoutManager(new LinearLayoutManager(activity));
            host.scrollBy(0, 1);
            ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
            assertThat(requested).isEmpty();

            // 7) Mid-loop mutation: pending adapter updates inside getItemId.
            host.setLayoutManager(pattern);
            layout(host, 100, 200);
            host.scrollBy(0, 10);
            ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
            requested.clear();
            stable.mOnGetItemId = () -> host.mPendingUpdatesOverride = Boolean.TRUE;
            host.scrollBy(0, 1);
            ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
            assertThat(requested).isEmpty();
            host.mPendingUpdatesOverride = null;

            // 8) Mid-loop mutation: itemVersion bumped inside getItemId.
            layout(host, 100, 200);
            host.scrollBy(0, 10);
            ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
            requested.clear();
            stable.mRepeatTrigger = true;
            stable.mOnGetItemId = () -> pattern.onItemsChanged(host);
            host.scrollBy(0, 1);
            ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
            assertThat(requested).isEmpty();
            stable.mRepeatTrigger = false;

            // 9) Clean vertical scroll delivers new upcoming media targets.
            stable.mOnGetItemId = null;
            layout(host, 100, 200);
            host.scrollBy(0, 150);
            ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
            assertThat(requested).isNotEmpty();
        } finally {
            sub.close();
        }
    }

    private static PatternLayoutManager singleVerticalPattern() {
        final GridPatternGroupDefinition single =
                new GridPatternGroupDefinition(
                        true, Collections.singletonList(new GridPatternItemDefinition(0, 0, 1, 1)));
        return new PatternLayoutManager(
                RecyclerView.VERTICAL, 0, 1f, Collections.singletonList(single));
    }

    private static void layout(final View host, final int width, final int height) {
        host.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        host.layout(0, 0, width, height);
    }

    private static final class OverrideRecyclerView extends RecyclerView {
        Boolean mComputingLayoutOverride;
        Boolean mPendingUpdatesOverride;

        OverrideRecyclerView(final Activity activity) {
            super(activity);
        }

        @Override
        public int getWindowVisibility() {
            return View.VISIBLE;
        }

        @Override
        public boolean isComputingLayout() {
            return mComputingLayoutOverride != null
                    ? mComputingLayoutOverride.booleanValue()
                    : super.isComputingLayout();
        }

        @Override
        public boolean hasPendingAdapterUpdates() {
            return mPendingUpdatesOverride != null
                    ? mPendingUpdatesOverride.booleanValue()
                    : super.hasPendingAdapterUpdates();
        }
    }

    private static final class SimpleHolder extends RecyclerView.ViewHolder {
        SimpleHolder(final View view) {
            super(view);
        }
    }

    private static class ExposureAdapter extends RecyclerView.Adapter<SimpleHolder> {
        int mCount;

        ExposureAdapter(final int count, final boolean stableIds) {
            mCount = count;
            setHasStableIds(stableIds);
        }

        @Override
        public int getItemCount() {
            return mCount;
        }

        @Override
        public long getItemId(final int position) {
            return hasStableIds() ? 1000L + position : RecyclerView.NO_ID;
        }

        @Override
        public SimpleHolder onCreateViewHolder(final ViewGroup parent, final int viewType) {
            final View view = new View(parent.getContext());
            view.setLayoutParams(new RecyclerView.LayoutParams(100, 100));
            return new SimpleHolder(view);
        }

        @Override
        public void onBindViewHolder(final SimpleHolder holder, final int position) {}
    }

    private static final class MutatingStableAdapter extends ExposureAdapter {
        Runnable mOnGetItemId;
        boolean mRepeatTrigger;

        MutatingStableAdapter(final int count) {
            super(count, true);
        }

        @Override
        public long getItemId(final int position) {
            if (mOnGetItemId != null) {
                final Runnable action = mOnGetItemId;
                if (!mRepeatTrigger) mOnGetItemId = null;
                action.run();
            }
            return super.getItemId(position);
        }
    }
}
