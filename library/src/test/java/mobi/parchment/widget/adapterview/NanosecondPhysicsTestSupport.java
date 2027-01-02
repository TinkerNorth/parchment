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
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.util.AttributeSet;
import android.util.Xml;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Adapter;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroup;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridview.GridLayoutManager;
import mobi.parchment.widget.adapterview.gridview.GridLayoutManagerAttributes;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.gridview.Group;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.robolectric.Robolectric;
import org.robolectric.shadows.ShadowSystemClock;
import org.xmlpull.v1.XmlPullParser;

/**
 * Shared 120 Hz VSYNC harness, recording canvases, and probes for nanosecond physics & ARR tests.
 */
final class NanosecondPhysicsTestSupport {

    static final int VIEWPORT = 300;
    static final int CELL_SIZE = 100;
    static final long FRAME_120HZ_NANOS = 8_333_333L;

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
        shadowOf(Looper.getMainLooper()).idle();
    }

    static AbstractAdapterView<?, ?> host(final AbstractAdapterView<?, ?> view) {
        return view;
    }

    void mount(final View view, final int width, final int height) {
        mRoot.addView(view, new FrameLayout.LayoutParams(width, height));
        layoutExact(view, width, height);
    }

    static void layoutExact(final View view, final int width, final int height) {
        ParchmentViewTestFixtures.layoutExactly(view, width, height);
    }

    static void triggerFling(
            final ChildTouchGestureListener listener, final float vx, final float vy) {
        final MotionEvent down = downEvent(150f, 150f);
        final MotionEvent move = moveEvent(150f, 100f);
        try {
            listener.onDown(down);
            listener.onFling(down, move, vx, vy);
            listener.onUp();
        } finally {
            down.recycle();
            move.recycle();
        }
    }

    static int drive120HzToRest(final AbstractAdapterView<?, ?> view) {
        return drive120HzToRest(view, null, null);
    }

    static int drive120HzToRest(
            final AbstractAdapterView<?, ?> view,
            final ChildTouchGestureListener gesture,
            final float[] peakSpeedOut) {
        long now =
                Math.max(
                        view.mFramePipeline.currentFrameTimeNanos(),
                        ScrollAnimator.defaultNowNanos());
        if (gesture != null && peakSpeedOut != null) {
            peakSpeedOut[0] =
                    Math.max(peakSpeedOut[0], Math.abs(gesture.currentSignedVelocityPxPerSec()));
        }
        int frames = 0;
        while (view.currentScrollState() != ScrollState.idle && frames < 300) {
            now += FRAME_120HZ_NANOS;
            view.mVsyncScheduler.dispatchFrameForTest(now, now, now + 4_000_000L);
            if (gesture != null && peakSpeedOut != null) {
                peakSpeedOut[0] =
                        Math.max(
                                peakSpeedOut[0], Math.abs(gesture.currentSignedVelocityPxPerSec()));
            }
            frames++;
        }
        return frames;
    }

    static void advance120HzFrames(final AbstractAdapterView<?, ?> view, final int count) {
        long now =
                Math.max(
                        view.mFramePipeline.currentFrameTimeNanos(),
                        ScrollAnimator.defaultNowNanos());
        for (int i = 0; i < count; i++) {
            now += FRAME_120HZ_NANOS;
            view.mVsyncScheduler.dispatchFrameForTest(now, now, now + 4_000_000L);
        }
        ShadowSystemClock.advanceBy(Duration.ofNanos(count * FRAME_120HZ_NANOS));
    }

    static void assertMonotonicNegative(final List<Integer> displacements) {
        assertThat(displacements).isNotEmpty();
        for (final int d : displacements) {
            assertThat(d).isNegative();
        }
    }

    static int sum(final List<Integer> values) {
        int total = 0;
        for (final int v : values) {
            total += v;
        }
        return total;
    }

    static MotionEvent downEvent(final float x, final float y) {
        return MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, x, y, 0);
    }

    static MotionEvent moveEvent(final float x, final float y) {
        return MotionEvent.obtain(0L, 10L, MotionEvent.ACTION_MOVE, x, y, 0);
    }

    static final class RecordingScrollListener implements OnScrollListener {
        final List<Integer> mDisplacements = new ArrayList<>();

        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {
            if (displacement != 0) {
                mDisplacements.add(displacement);
            }
        }

        @Override
        public void onScrollStateChanged(
                final AbstractAdapterView<?, ?> view, final ScrollState state) {}
    }

    static final class RecordingCanvas extends Canvas {
        final List<Float> mTranslatedDy = new ArrayList<>();
        final List<Rect> mClipRects = new ArrayList<>();
        private final List<Float> mSubpixelDyStack = new ArrayList<>();
        private int mEventSequence;
        int mFirstClipIndex = -1;
        int mFirstSubpixelTranslateIndex = -1;
        private float mCurrentSubpixelDy;

        RecordingCanvas() {
            super(Bitmap.createBitmap(VIEWPORT, VIEWPORT, Bitmap.Config.ARGB_8888));
        }

        @Override
        public int save() {
            mSubpixelDyStack.add(mCurrentSubpixelDy);
            return super.save();
        }

        @Override
        public void restore() {
            if (!mSubpixelDyStack.isEmpty()) {
                mCurrentSubpixelDy = mSubpixelDyStack.remove(mSubpixelDyStack.size() - 1);
            }
            super.restore();
        }

        @Override
        public void restoreToCount(final int saveCount) {
            while (mSubpixelDyStack.size() >= saveCount && !mSubpixelDyStack.isEmpty()) {
                mCurrentSubpixelDy = mSubpixelDyStack.remove(mSubpixelDyStack.size() - 1);
            }
            super.restoreToCount(saveCount);
        }

        @Override
        public boolean clipRect(final int left, final int top, final int right, final int bottom) {
            if (mFirstClipIndex < 0) {
                mFirstClipIndex = mEventSequence;
            }
            mEventSequence++;
            mClipRects.add(new Rect(left, top, right, bottom));
            return super.clipRect(left, top, right, bottom);
        }

        @Override
        public void translate(final float dx, final float dy) {
            if (dy != 0f && Math.abs(dy) <= 0.5f) {
                if (mFirstSubpixelTranslateIndex < 0) {
                    mFirstSubpixelTranslateIndex = mEventSequence;
                }
                mCurrentSubpixelDy += dy;
            }
            mEventSequence++;
            mTranslatedDy.add(dy);
            super.translate(dx, dy);
        }

        float currentSubpixelDy() {
            return mCurrentSubpixelDy;
        }
    }

    static final class RecordingArrTarget implements FrameRateController.ArrTarget {
        float mLastVelocity;
        float mPeakVelocity;
        float mLastFrameRate = FrameRateController.FRAME_RATE_CATEGORY_DEFAULT;
        int mDisplayChangedCount;

        void reset() {
            mLastVelocity = 0f;
            mPeakVelocity = 0f;
            mLastFrameRate = FrameRateController.FRAME_RATE_CATEGORY_DEFAULT;
        }

        @Override
        public void setFrameContentVelocity(final float pixelsPerSecond) {
            mLastVelocity = pixelsPerSecond;
            mPeakVelocity = Math.max(mPeakVelocity, pixelsPerSecond);
        }

        @Override
        public void setRequestedFrameRate(final float frameRate) {
            mLastFrameRate = frameRate;
        }

        @Override
        public boolean hasArrSupport() {
            return false;
        }

        @Override
        public float suggestedFrameRate(final int category) {
            return 0f;
        }

        @Override
        public float velocityForFrameRateHz(final float targetHz, final float density) {
            return Float.POSITIVE_INFINITY;
        }

        @Override
        public void onDisplayChanged() {
            mDisplayChangedCount++;
        }
    }

    static final class ProbeListView extends ListView<Adapter> {
        private static boolean sVertical;
        private static boolean sCircular;
        private static boolean sSnapToPosition;
        private static boolean sViewPager;
        private static SnapPosition sSnapPosition = SnapPosition.onScreen;
        private static Drawable sDivider;
        private static int sDividerSize;
        private static int sCellSpacing;

        ChildTouchGestureListener mGestureListener;
        AdapterViewManager mRecycler;
        int mInvalidates;

        static ProbeListView create(
                final Context context,
                final boolean vertical,
                final boolean snapToPosition,
                final boolean viewPager,
                final SnapPosition snapPosition) {
            sVertical = vertical;
            sCircular = false;
            sSnapToPosition = snapToPosition;
            sViewPager = viewPager;
            sSnapPosition = snapPosition;
            sDivider = null;
            sDividerSize = 0;
            sCellSpacing = 0;
            return new ProbeListView(context);
        }

        static ProbeListView createCircular(
                final Context context,
                final boolean vertical,
                final boolean snapToPosition,
                final SnapPosition snapPosition) {
            sVertical = vertical;
            sCircular = true;
            sSnapToPosition = snapToPosition;
            sViewPager = false;
            sSnapPosition = snapPosition;
            sDivider = null;
            sDividerSize = 0;
            sCellSpacing = 0;
            return new ProbeListView(context);
        }

        static ProbeListView createWithDivider(
                final Context context,
                final Drawable divider,
                final int dividerSize,
                final int cellSpacing) {
            sVertical = true;
            sCircular = false;
            sSnapToPosition = false;
            sViewPager = false;
            sSnapPosition = SnapPosition.onScreen;
            sDivider = divider;
            sDividerSize = dividerSize;
            sCellSpacing = cellSpacing;
            return new ProbeListView(context);
        }

        private ProbeListView(final Context context) {
            super(context);
        }

        boolean seekStableItemForTest(final long itemId) {
            return seekStableItem(itemId, null, null);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            final Drawable divider = sDivider;
            sDivider = null;
            mRecycler = new AdapterViewManager();
            final LayoutManagerAttributes layoutAttributes =
                    new LayoutManagerAttributes(
                            sCircular,
                            sSnapToPosition,
                            sViewPager,
                            sCellSpacing,
                            sSnapPosition,
                            false,
                            0,
                            false,
                            false,
                            sVertical);
            final ListLayoutManager layout =
                    new ListLayoutManager(this, this, mRecycler, layoutAttributes);
            final AdapterViewInitializer<View> init =
                    createAdapterViewInitializer(
                            context,
                            sViewPager,
                            mRecycler,
                            layout,
                            sVertical,
                            divider,
                            sDividerSize);
            mGestureListener = init.getChildTouchListener();
            return init;
        }

        @Override
        public void invalidate() {
            mInvalidates++;
            super.invalidate();
        }
    }

    static final class ProbeGridView extends GridView<Adapter> {
        private static int sColumns = 2;
        private static boolean sSnapToPosition = true;
        private static SnapPosition sSnapPosition = SnapPosition.center;

        ChildTouchGestureListener mGestureListener;

        static ProbeGridView create(
                final Context context,
                final int columns,
                final boolean snapToPosition,
                final SnapPosition snapPosition) {
            sColumns = columns;
            sSnapToPosition = snapToPosition;
            sSnapPosition = snapPosition;
            return new ProbeGridView(context);
        }

        private ProbeGridView(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<Group> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            final AdapterViewManager recycler = new AdapterViewManager();
            final GridLayoutManagerAttributes layoutAttributes =
                    new GridLayoutManagerAttributes(
                            sColumns,
                            false,
                            sSnapToPosition,
                            false,
                            0,
                            sSnapPosition,
                            false,
                            0,
                            false,
                            false,
                            true,
                            false,
                            false,
                            false,
                            false);
            final GridLayoutManager layout =
                    new GridLayoutManager(this, this, recycler, layoutAttributes);
            final AdapterViewInitializer<Group> init =
                    createAdapterViewInitializer(context, false, recycler, layout, true, null, 0);
            mGestureListener = init.getChildTouchListener();
            return init;
        }
    }

    static final class ProbeGridPatternView extends GridPatternView<Adapter> {
        ChildTouchGestureListener mGestureListener;
        final Map<View, Float> mChildCanvasDy = new IdentityHashMap<>();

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
        protected AdapterViewInitializer<GridPatternGroup> createAdapterViewInitializer(
                final Context context,
                final boolean isViewPager,
                final AdapterViewManager adapterViewManager,
                final LayoutManager<GridPatternGroup> layoutManager,
                final boolean isVerticalScroll,
                final Drawable divider,
                final int dividerSize) {
            final AdapterViewInitializer<GridPatternGroup> init =
                    super.createAdapterViewInitializer(
                            context,
                            isViewPager,
                            adapterViewManager,
                            layoutManager,
                            isVerticalScroll,
                            divider,
                            dividerSize);
            mGestureListener = init.getChildTouchListener();
            return init;
        }

        @Override
        protected boolean drawChild(final Canvas canvas, final View child, final long drawingTime) {
            if (canvas instanceof RecordingCanvas) {
                final RecordingCanvas recording = (RecordingCanvas) canvas;
                final int start = recording.mTranslatedDy.size();
                final boolean more = super.drawChild(canvas, child, drawingTime);
                float subpixelDy = 0f;
                for (int i = start; i < recording.mTranslatedDy.size(); i++) {
                    final float dy = recording.mTranslatedDy.get(i);
                    if (dy != 0f && Math.abs(dy) <= 0.5f) {
                        subpixelDy = dy;
                        break;
                    }
                }
                mChildCanvasDy.put(child, subpixelDy);
                return more;
            }
            return super.drawChild(canvas, child, drawingTime);
        }
    }
}
