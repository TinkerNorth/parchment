// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.annotation.NonNull;
import androidx.test.core.app.ApplicationProvider;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.widget.adapterview.SharedTestAdapters.NeutralBoxAdapter;
import mobi.parchment.widget.adapterview.SharedTestViews.HorizontalListView;
import mobi.parchment.widget.adapterview.SharedTestViews.VerticalListView;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.robolectric.util.ReflectionHelpers;

/**
 * Shared host builders, touch dispatchers, and assertions for 3D spatial motion & card deck tests.
 */
final class SpatialMotion3DTestSupport {

    Context mContext;

    void setUp() {
        mContext = ApplicationProvider.getApplicationContext();
        Settings.Global.putFloat(
                mContext.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
    }

    void tearDown() {
        Settings.Global.putFloat(
                mContext.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
    }

    AbstractAdapterView<?, ?> mountStackedDeck(final Activity activity) {
        final ListView<BaseAdapter> host = createStackedDeckHost(5);
        activity.setContentView(host, new FrameLayout.LayoutParams(480, 240));
        layoutView(host, 480, 240);
        assertTrue(host.isAttachedToWindow());
        return host;
    }

    ListView<BaseAdapter> createStackedDeckHost(final int count) {
        final ListView<BaseAdapter> listView = createListView(false, count, 200, 480, 240);
        // Position 0 frontmost at [0, 200] (z=10), position 1 directly underneath at [0, 200]
        // (z=9, translated -200 to align under card 0), position 2 exposed at [220, 420] (z=8)
        // for background-tap focus verification.
        listView.setItemMotionPolicy(
                new SpatialMotionPolicy() {
                    @Override
                    public void evaluate(
                            @NonNull final ItemMotionPose pose,
                            @NonNull final MotionTransform3D out) {
                        final int pos = pose.getPosition();
                        out.setZOrder(10f - pos);
                        if (pos == 1) {
                            out.setTranslationX(-200f);
                            out.setScaleX(0.92f);
                            out.setScaleY(0.92f);
                        } else if (pos == 2) {
                            out.setTranslationX(-180f);
                            out.setScaleX(0.86f);
                            out.setScaleY(0.86f);
                        }
                    }
                });
        return listView;
    }

    static boolean isDrawingOrderEnabled(final AbstractAdapterView<?, ?> host) {
        return Boolean.TRUE.equals(
                ReflectionHelpers.callInstanceMethod(host, "isChildrenDrawingOrderEnabled"));
    }

    ListView<BaseAdapter> createListView(
            final boolean vertical,
            final int count,
            final int itemExtentPx,
            final int widthPx,
            final int heightPx) {
        final ListView<BaseAdapter> listView =
                vertical
                        ? new VerticalListView<BaseAdapter>(mContext)
                        : new HorizontalListView(mContext);
        listView.setAdapter(
                new NeutralBoxAdapter(mContext, count, itemExtentPx, vertical, 200, "Card "));
        layoutView(listView, widthPx, heightPx);
        return listView;
    }

    static void layoutView(final View view, final int widthPx, final int heightPx) {
        ParchmentViewTestFixtures.layoutExactly(view, widthPx, heightPx);
    }

    static void advanceControllerAnimations(final CardDeckTouchController controller) {
        for (int step = 0; step < 60 && controller.isAnimating(); step++) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
        }
        assertFalse(controller.isAnimating());
    }

    static void dispatchTap(final View target, final float x, final float y) {
        final long downTime = SystemClock.uptimeMillis();
        dispatchTouch(target, MotionEvent.ACTION_DOWN, downTime, downTime, x, y);
        dispatchTouch(target, MotionEvent.ACTION_UP, downTime, downTime + 40L, x, y);
    }

    static void dispatchTouch(
            final View target,
            final int action,
            final long downTime,
            final long eventTime,
            final float x,
            final float y) {
        final MotionEvent event = MotionEvent.obtain(downTime, eventTime, action, x, y, 0);
        try {
            target.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    static List<View> snapshotChildren(final ViewGroup parent) {
        final List<View> views = new ArrayList<>(parent.getChildCount());
        for (int index = 0; index < parent.getChildCount(); index++) {
            views.add(parent.getChildAt(index));
        }
        return views;
    }

    static void assertIdentityTransform3D(
            final MotionTransform3D out, final boolean allowNonZeroZOrder) {
        assertEquals(0f, out.getTranslationX(), 0.001f);
        assertEquals(0f, out.getTranslationY(), 0.001f);
        assertEquals(1f, out.getScaleX(), 0.001f);
        assertEquals(1f, out.getScaleY(), 0.001f);
        assertEquals(0f, out.getRotationX(), 0.001f);
        assertEquals(0f, out.getRotationY(), 0.001f);
        assertEquals(0f, out.getRotationZ(), 0.001f);
        assertEquals(0.5f, out.getPivotFractionX(), 0.001f);
        assertEquals(0.5f, out.getPivotFractionY(), 0.001f);
        assertEquals(1f, out.getAlpha(), 0.001f);
        assertEquals(0f, out.getDimAlpha(), 0.001f);
        assertEquals(0f, out.getSpecularIntensity(), 0.001f);
        assertTrue(out.isVisible());
        if (!allowNonZeroZOrder) {
            assertEquals(0f, out.getZOrder(), 0.001f);
        }
    }

    static void assertNeutralTransform(final View view) {
        assertEquals(0f, view.getTranslationX(), 0.001f);
        assertEquals(0f, view.getTranslationY(), 0.001f);
        assertEquals(0f, view.getTranslationZ(), 0.001f);
        assertEquals(1f, view.getScaleX(), 0.001f);
        assertEquals(1f, view.getScaleY(), 0.001f);
        assertEquals(0f, view.getRotation(), 0.001f);
        assertEquals(0f, view.getRotationX(), 0.001f);
        assertEquals(0f, view.getRotationY(), 0.001f);
        assertEquals(1f, view.getAlpha(), 0.001f);
    }

    static void assertThrowsIllegalArgument(final Runnable action) {
        try {
            action.run();
            fail("Expected IllegalArgumentException");
        } catch (final IllegalArgumentException expected) {
            // Expected.
        }
    }

    static final class RecordingItemClickListener implements AdapterView.OnItemClickListener {
        int mLastPosition = -1;

        @Override
        public void onItemClick(
                final AdapterView<?> parent, final View view, final int position, final long id) {
            mLastPosition = position;
        }
    }
}
