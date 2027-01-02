// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.content.res.XmlResourceParser;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RecordingCanvas;
import android.graphics.RenderNode;
import android.os.Looper;
import android.provider.Settings;
import android.util.AttributeSet;
import android.util.Xml;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.robolectric.Robolectric;
import org.robolectric.util.ReflectionHelpers;
import org.xmlpull.v1.XmlPullParser;

/**
 * Shared activity host, recording canvas utilities, and doubles for {@link FlingLayerCache} tests.
 */
final class FlingLayerCacheTestSupport {

    static final int VIEWPORT_W = 300;
    static final int VIEWPORT_H = 300;
    static final int ROW_H = 100;
    static final long FRAME_60HZ_NANOS = 16_666_667L;

    Activity mActivity;
    FrameLayout mRoot;

    void setUp() {
        mActivity =
                Robolectric.buildActivity(Activity.class)
                        .setup()
                        .visible()
                        .windowFocusChanged(true)
                        .get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
        Settings.Global.putFloat(
                mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        shadowOf(Looper.getMainLooper()).idle();
    }

    void tearDown() {
        Settings.Global.putFloat(
                mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        shadowOf(Looper.getMainLooper()).idle();
    }

    static AbstractAdapterView<?, ?> host(final AbstractAdapterView<?, ?> view) {
        return view;
    }

    void activateAndCache(final ProbeListView list) {
        startFastFling(list, -3000f);
        drawWithRealRecordingCanvas(list);
        assertThat(list.getCachedFlingLayerCount()).isGreaterThan(0);
    }

    void startFastFling(final ProbeListView view, final float velocityPxPerSec) {
        view.mTouchListener.fling(0f, velocityPxPerSec, false);
        final long nowNanos = host(view).mFramePipeline.currentFrameTimeNanos() + FRAME_60HZ_NANOS;
        host(view).mVsyncScheduler.dispatchFrameForTest(nowNanos, nowNanos, nowNanos + 8_000_000L);
    }

    void startFastFling(final ProbeGridPatternView view, final float velocityPxPerSec) {
        view.mTouchListener.fling(0f, velocityPxPerSec, false);
        final long nowNanos = host(view).mFramePipeline.currentFrameTimeNanos() + FRAME_60HZ_NANOS;
        host(view).mVsyncScheduler.dispatchFrameForTest(nowNanos, nowNanos, nowNanos + 8_000_000L);
    }

    static void drawWithRealRecordingCanvas(final View view) {
        final int w = Math.max(1, view.getWidth());
        final int h = Math.max(1, view.getHeight());
        final RenderNode parent = new RenderNode("TestParent");
        parent.setPosition(0, 0, w, h);
        final RecordingCanvas canvas = parent.beginRecording(w, h);
        try {
            view.draw(canvas);
        } finally {
            parent.endRecording();
            parent.discardDisplayList();
        }
    }

    void mount(final View view, final int width, final int height) {
        if (view.getParent() != null) {
            ((ViewGroup) view.getParent()).removeView(view);
        }
        mRoot.addView(view, new FrameLayout.LayoutParams(width, height));
        ParchmentViewTestFixtures.layoutExactly(view, width, height);
        shadowOf(Looper.getMainLooper()).idle();
        // Robolectric's headless window leaves AttachInfo.mWindowVisibility as GONE after attach.
        setWindowVisibility(view, View.VISIBLE);
    }

    static void setWindowVisibility(final View view, final int visibility) {
        final Object attachment = ReflectionHelpers.getField(view, "mAttachInfo");
        if (attachment != null) {
            ReflectionHelpers.setField(attachment, "mWindowVisibility", visibility);
        }
        if (view instanceof AbstractAdapterView<?, ?>) {
            ((AbstractAdapterView<?, ?>) view).onWindowVisibilityChanged(visibility);
        }
    }

    void mountLayout(final View view) {
        ParchmentViewTestFixtures.layoutExactly(view, VIEWPORT_W, VIEWPORT_H);
    }

    CountingRow makeMeasuredRow(final int width, final int height) {
        final CountingRow row = new CountingRow(mActivity);
        ParchmentViewTestFixtures.layoutExactly(row, width, height);
        return row;
    }

    static void relayoutChildInPlace(final View child) {
        child.measure(
                View.MeasureSpec.makeMeasureSpec(child.getWidth(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(child.getHeight(), View.MeasureSpec.EXACTLY));
        child.layout(child.getLeft(), child.getTop(), child.getRight(), child.getBottom());
    }

    static boolean drawSingleChildOnRealRecordingCanvas(
            final FlingLayerCache cache, final View child) {
        final int w = Math.max(1, child.getWidth());
        final int h = Math.max(1, child.getHeight());
        final RenderNode parent = new RenderNode("SingleChildParent");
        parent.setPosition(0, 0, w, h);
        final RecordingCanvas canvas = parent.beginRecording(w, h);
        try {
            return cache.drawChildCached(canvas, child, 0f, 0f, true);
        } finally {
            parent.endRecording();
            parent.discardDisplayList();
        }
    }

    static void resetChildDrawCounts(final ViewGroup parent) {
        for (int i = 0; i < parent.getChildCount(); i++) {
            final View child = parent.getChildAt(i);
            if (child instanceof CountingRow) {
                ((CountingRow) child).mDrawCount = 0;
            }
        }
    }

    static final class ProbeListView extends ListView<Adapter> {
        ChildTouchGestureListener mTouchListener;
        int mInvalidateCalls;

        ProbeListView(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attrs) {
            final AdapterViewManager recycler = new AdapterViewManager();
            final LayoutManagerAttributes layoutAttrs =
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
                    new ListLayoutManager(this, this, recycler, layoutAttrs);
            final AdapterViewInitializer<View> initializer =
                    createAdapterViewInitializer(context, false, recycler, layout, true, null, 0);
            mTouchListener = initializer.getChildTouchListener();
            return initializer;
        }

        @Override
        public void invalidate() {
            mInvalidateCalls++;
            super.invalidate();
        }
    }

    static final class ProbeGridPatternView extends GridPatternView<Adapter> {
        ChildTouchGestureListener mTouchListener;

        static ProbeGridPatternView createVertical(final Context context) {
            try (XmlResourceParser parser =
                    context.getResources()
                            .getLayout(mobi.parchment.test.R.layout.sticky_pattern_vertical)) {
                int event = parser.getEventType();
                while (event != XmlPullParser.START_TAG && event != XmlPullParser.END_DOCUMENT) {
                    event = parser.next();
                }
                return new ProbeGridPatternView(context, Xml.asAttributeSet(parser));
            } catch (final Exception failure) {
                throw new AssertionError("Failed to parse vertical pattern attributes", failure);
            }
        }

        private ProbeGridPatternView(final Context context, final AttributeSet attrs) {
            super(context, attrs);
        }

        @Override
        protected AdapterViewInitializer<
                        mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroup>
                getAdapterViewInitializer(final Context context, final AttributeSet attrs) {
            final AdapterViewInitializer<
                            mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroup>
                    initializer = super.getAdapterViewInitializer(context, attrs);
            mTouchListener = initializer.getChildTouchListener();
            return initializer;
        }
    }

    static class CountingRow extends FrameLayout {
        private final Paint mPaint = new Paint();
        int mDrawCount;

        CountingRow(final Context context) {
            super(context);
            setWillNotDraw(false);
            mPaint.setColor(Color.DKGRAY);
        }

        @Override
        public void draw(final Canvas canvas) {
            mDrawCount++;
            super.draw(canvas);
        }

        @Override
        protected void onDraw(final Canvas canvas) {
            canvas.drawRect(0f, 0f, getWidth(), getHeight(), mPaint);
        }
    }

    static final class CountingAdapter extends BaseAdapter {
        private final int mCount;
        private final int mWidth;
        private final int mHeight;

        CountingAdapter(final int count, final int width, final int height) {
            mCount = count;
            mWidth = width;
            mHeight = height;
        }

        @Override
        public int getCount() {
            return mCount;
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
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final CountingRow row =
                    convertView instanceof CountingRow
                            ? (CountingRow) convertView
                            : new CountingRow(parent.getContext());
            row.setLayoutParams(new ViewGroup.LayoutParams(mWidth, mHeight));
            return row;
        }
    }

    static final class FakeHardwareCanvas extends Canvas {
        FakeHardwareCanvas() {
            super(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888));
        }

        @Override
        public boolean isHardwareAccelerated() {
            return true;
        }
    }

    static final class FakeLayerFactory implements FlingLayerCache.LayerFactory {
        final List<FakeLayerHandle> mCreated = new ArrayList<>();

        @Override
        public FlingLayerCache.LayerHandle create() {
            final FakeLayerHandle handle = new FakeLayerHandle();
            mCreated.add(handle);
            return handle;
        }
    }

    static final class FakeLayerHandle implements FlingLayerCache.LayerHandle {
        private boolean mHasDisplayList;
        int mDiscardCount;

        @Override
        public void record(
                final View child, final int width, final int height, final boolean clipToBounds) {
            mHasDisplayList = true;
        }

        @Override
        public boolean draw(final Canvas canvas) {
            return mHasDisplayList;
        }

        @Override
        public boolean hasDisplayList() {
            return mHasDisplayList;
        }

        @Override
        public void discardDisplayList() {
            mDiscardCount++;
            mHasDisplayList = false;
        }
    }
}
