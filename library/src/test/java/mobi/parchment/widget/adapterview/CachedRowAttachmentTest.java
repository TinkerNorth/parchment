// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static android.view.View.LAYOUT_DIRECTION_LTR;
import static android.view.View.LAYOUT_DIRECTION_RTL;
import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.pm.ApplicationInfo;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.time.Duration;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.AdapterViewSurfaceTest.SurfaceListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {35, 36, 37})
public final class CachedRowAttachmentTest {
    private static final int SIZE = 64;
    private static final int SCROLL = SIZE + SIZE / 2;
    private static final int TARGET = 4;
    private static final int INSET = 10;
    private static final Duration SETTLE = Duration.ofMillis(100);

    @Test
    public void returningRowAppliesPaddingRequestedOnAttachment() {
        checkAttachment(Change.ON_ATTACH);
    }

    @Test
    public void resolvingInheritedDirectionAppliesNewPaddingToWrapContent() {
        checkAttachment(Change.ON_DIRECTION);
    }

    @Test
    public void unchangedReturningRowMeasuresAtMostOnce() {
        checkAttachment(Change.NONE);
    }

    @Test
    public void firstAttachmentAppliesPaddingAfterADetachedSizeProbe() {
        checkAttachment(Change.AFTER_PROBE);
    }

    @Test
    public void prefetchedScrapAppliesANewRequestOnAttachment() {
        checkAttachment(Change.PREFETCH);
    }

    @Test
    public void clippedReturnToLtrMeasuresOnceDetachedAndOnceOnScreen() {
        checkAttachment(Change.RETURN_LTR);
    }

    @Test
    public void clippedReturnToLtrRemeasuresChildResizedOnAttachment() {
        checkAttachment(Change.RESIZE_ON_RETURN);
    }

    @Test
    public void clippedReturnToLtrRemeasuresChildResizedDuringDirectionResolution() {
        checkAttachment(Change.RESIZE_ON_DIRECTION);
    }

    @Test
    public void unclippedReturnToLtrMeasuresOnceAfterAttachment() {
        checkAttachment(Change.UNCLIPPED_RETURN);
    }

    private enum Change {
        NONE,
        ON_ATTACH,
        ON_DIRECTION,
        AFTER_PROBE,
        PREFETCH,
        RETURN_LTR,
        RESIZE_ON_RETURN,
        RESIZE_ON_DIRECTION,
        UNCLIPPED_RETURN
    }

    private static void checkAttachment(final Change change) {
        try (final ActivityController<Activity> controller =
                Robolectric.buildActivity(Activity.class).setup().visible()) {
            final Activity activity = controller.get();
            final ApplicationInfo app = activity.getApplicationInfo();
            final int flags = app.flags;
            app.flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
            try {
                verifyAttachment(activity, change);
            } finally {
                app.flags = flags;
            }
        }
    }

    private static void verifyAttachment(final Activity activity, final Change change) {
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        final SurfaceListView list =
                (SurfaceListView) View.inflate(activity, R.layout.surface_list_view, null);
        list.setLayoutDirection(LAYOUT_DIRECTION_RTL);
        final boolean returnToLtr =
                change == Change.RETURN_LTR
                        || change == Change.RESIZE_ON_RETURN
                        || change == Change.RESIZE_ON_DIRECTION
                        || change == Change.UNCLIPPED_RETURN;
        list.setUseLogicalDirection(!returnToLtr);
        list.setItemViewCacheSize(2);
        list.setItemPrefetchCount(0);
        list.setAdapter(new Rows(change));
        root.addView(list, new FrameLayout.LayoutParams(3 * SIZE, SIZE));
        shadowOf(Looper.getMainLooper()).idleFor(SETTLE);
        final LayoutManager<?> layout = list.sceneLayout();
        if (change == Change.AFTER_PROBE) {
            assertThat(layout.getViewForPosition(TARGET)).isNull();
            // A single long input step enters the target partway through its measured width.
            final AbstractAdapterView<?, ?> host = list;
            host.scrollForInput(TARGET * SIZE + SIZE / 2);
            shadowOf(Looper.getMainLooper()).idleFor(SETTLE);
            final Row target = (Row) layout.getViewForPosition(TARGET);
            assertThat(target.isAttachedToWindow()).isTrue();
            assertThat(target.mDetachedMeasures).isOne();
            assertThat(target.getPaddingLeft()).isEqualTo(INSET);
            assertThat(target.getChildAt(0).getLeft()).isEqualTo(INSET);
            assertThat(target.getChildAt(0).getWidth()).isEqualTo(SIZE - INSET);
            return;
        }
        final Row first = (Row) layout.getViewForPosition(0);
        final View label = first.getChildAt(0);
        assertThat(first.getWidth()).isEqualTo(SIZE);
        assertThat(label.getWidth()).isEqualTo(SIZE);

        final int travel = returnToLtr ? SCROLL : -SCROLL;
        assertThat(list.scrollByPixels(travel)).isEqualTo(travel);
        shadowOf(Looper.getMainLooper()).idleFor(SETTLE);
        assertThat(first.isAttachedToWindow()).isFalse();
        final AdapterViewManager views = layout.getAdapterViewManager();
        assertThat(views.peekBoundView(0)).isSameAs(first);
        if (returnToLtr) {
            checkLtrReturn(list, first, change);
            return;
        }
        if (change == Change.PREFETCH) {
            // Reuse a fully laid-out RTL row without a binding-time layout request.
            list.setItemViewCacheSize(0);
            list.setItemViewCacheSize(2);
            assertThat(views.peekBoundView(0)).isNull();
            list.setItemPrefetchCount(1);
            final int width = layout.prefetchWidthMeasureSpec(0);
            final int height = layout.prefetchHeightMeasureSpec(0);
            final boolean ready = views.prefetch(list, 0, width, height, Long.MAX_VALUE);
            assertThat(ready).isTrue();
            assertThat(views.peekBoundView(0)).isSameAs(first);
            assertThat(first.isLayoutRequested()).isFalse();
        }
        final int before = first.mMeasures;
        first.mChange = change == Change.PREFETCH ? Change.ON_ATTACH : change;

        assertThat(list.scrollByPixels(SCROLL)).isEqualTo(SCROLL);
        shadowOf(Looper.getMainLooper()).idleFor(SETTLE);
        assertThat(layout.getViewForPosition(0)).isSameAs(first);
        assertThat(first.getLayoutDirection()).isEqualTo(LAYOUT_DIRECTION_RTL);
        final int inset = change == Change.NONE ? 0 : INSET;
        assertThat(first.getPaddingLeft()).isEqualTo(inset);
        assertThat(label.getLeft()).isEqualTo(inset);
        assertThat(label.getWidth()).isEqualTo(SIZE - inset);
        final int measures = first.mMeasures - before;
        assertThat(measures).isLessThanOrEqualTo(1);
    }

    private static void checkLtrReturn(
            final SurfaceListView list, final Row first, final Change change) {
        final LayoutManager<?> layout = list.sceneLayout();
        final AdapterViewManager views = layout.getAdapterViewManager();
        list.setLayoutDirection(LAYOUT_DIRECTION_LTR);
        shadowOf(Looper.getMainLooper()).idleFor(SETTLE);
        assertThat(views.peekBoundView(0)).isSameAs(first);
        first.mChange = change;
        final int before = first.mMeasures;
        final int probes = first.mDetachedMeasures;
        final int admissions = first.mAttaches;
        final int clip = change == Change.UNCLIPPED_RETURN ? 0 : INSET;
        list.scrollToPositionWithOffset(0, -clip);
        shadowOf(Looper.getMainLooper()).idleFor(SETTLE);
        assertThat(layout.getViewForPosition(0)).isSameAs(first);
        assertThat(first.getLayoutDirection()).isEqualTo(LAYOUT_DIRECTION_LTR);
        assertThat(first.getLeft()).isEqualTo(-clip);
        assertThat(first.mAttaches - admissions).isOne();
        assertThat(first.getWidth()).isEqualTo(SIZE);
        final boolean resize =
                change == Change.RESIZE_ON_RETURN || change == Change.RESIZE_ON_DIRECTION;
        final int width = resize ? SIZE / 2 : SIZE;
        final View label = first.getChildAt(0);
        assertThat(label.getLayoutParams().width).isEqualTo(resize ? width : MATCH_PARENT);
        assertThat(label.getMeasuredWidth()).isEqualTo(width);
        assertThat(label.getWidth()).isEqualTo(width);
        final int detached = first.mDetachedMeasures - probes;
        assertThat(detached).isEqualTo(clip == 0 ? 0 : 1);
        assertThat(first.mMeasures - before - detached).isOne();
    }

    private static final class Rows extends BaseAdapter {
        private final Change mChange;

        Rows(final Change change) {
            mChange = change;
        }

        @Override
        public int getCount() {
            return 32;
        }

        @Override
        public Integer getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            if (mChange == Change.PREFETCH && recycled != null) return recycled;
            final Row row = new Row(parent, mChange == Change.ON_DIRECTION);
            if (position == TARGET && mChange == Change.AFTER_PROBE) row.mChange = mChange;
            return row;
        }
    }

    private static final class Row extends FrameLayout {
        private Change mChange = Change.NONE;
        private int mMeasures;
        private int mDetachedMeasures;
        private int mAttaches;

        Row(final ViewGroup parent, final boolean wrap) {
            super(parent.getContext());
            final int width = wrap ? WRAP_CONTENT : SIZE;
            setLayoutParams(new ViewGroup.LayoutParams(width, SIZE));
            addView(new TextView(getContext()), new LayoutParams(MATCH_PARENT, MATCH_PARENT));
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            mAttaches++;
            if (mChange == Change.RESIZE_ON_RETURN) {
                getChildAt(0).setLayoutParams(new LayoutParams(SIZE / 2, MATCH_PARENT));
                return;
            }
            if (mChange == Change.AFTER_PROBE) {
                setPadding(INSET, 0, 0, 0);
                return;
            }
            if (mChange != Change.ON_ATTACH) return;
            setPadding(INSET, 0, 0, 0);
            // Resolving the same direction must not hide the new layout request.
            setLayoutDirection(LAYOUT_DIRECTION_RTL);
        }

        @Override
        public void onRtlPropertiesChanged(final int direction) {
            super.onRtlPropertiesChanged(direction);
            if (mChange == Change.RESIZE_ON_DIRECTION
                    && direction == LAYOUT_DIRECTION_LTR
                    && isAttachedToWindow()) {
                mChange = Change.NONE;
                getChildAt(0).setLayoutParams(new LayoutParams(SIZE / 2, MATCH_PARENT));
            }
            if (mChange == Change.ON_DIRECTION
                    && direction == LAYOUT_DIRECTION_RTL
                    && getParent() != null) {
                setPadding(INSET, 0, 0, 0);
            }
        }

        @Override
        protected void onMeasure(final int width, final int height) {
            mMeasures++;
            if (!isAttachedToWindow()) mDetachedMeasures++;
            final boolean wrap = MeasureSpec.getMode(width) == MeasureSpec.UNSPECIFIED;
            final int spec = wrap ? MeasureSpec.makeMeasureSpec(SIZE, MeasureSpec.EXACTLY) : width;
            super.onMeasure(spec, height);
        }
    }
}
