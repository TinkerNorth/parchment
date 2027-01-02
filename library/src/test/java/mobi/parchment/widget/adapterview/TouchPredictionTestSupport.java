// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.content.res.XmlResourceParser;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.util.Xml;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridview.GridLayoutManager;
import mobi.parchment.widget.adapterview.gridview.GridLayoutManagerAttributes;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.gridview.Group;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Before;
import org.robolectric.Robolectric;
import org.xmlpull.v1.XmlPullParser;

abstract class TouchPredictionTestSupport {
    static final int VIEWPORT = 300;
    static final int CELL_SIZE = 100;
    static final long FRAME_60HZ_NANOS = 16_666_667L;
    static final long FRAME_90HZ_NANOS = 11_111_111L;
    static final long FRAME_120HZ_NANOS = 8_333_333L;
    static final long FRAME_240HZ_NANOS = 4_166_667L;
    static final long PACKET_240HZ_MS = 4L;

    Activity mActivity;
    FrameLayout mRoot;

    @Before
    public void setUp() {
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

    static void recordSingle(
            final TouchPredictionController controller,
            final ScrollTrajectoryPredictor predictor,
            final long timeMs,
            final int action,
            final float coordPx,
            final boolean vertical) {
        final MotionEvent event =
                MotionEvent.obtain(
                        timeMs,
                        timeMs,
                        action,
                        vertical ? 100f : coordPx,
                        vertical ? coordPx : 100f,
                        0);
        try {
            controller.recordMotionEvent(event, vertical, predictor);
        } finally {
            event.recycle();
        }
    }

    void driveFastDragAndDispatchVsync(
            final AbstractAdapterView<?, ?> view,
            final boolean vertical,
            final int physicalDirection,
            final long presentationLeadNanos) {
        final int slop = ViewConfiguration.get(mActivity).getScaledTouchSlop();
        final long downTime = SystemClock.uptimeMillis();
        long eventTime = downTime;
        float pos = physicalDirection < 0 ? 280f : 20f;
        final float step = physicalDirection < 0 ? -6f : 6f;

        dispatchPointer(
                view,
                downTime,
                eventTime,
                MotionEvent.ACTION_DOWN,
                vertical ? 150f : pos,
                vertical ? pos : 150f);

        eventTime += PACKET_240HZ_MS;
        pos += physicalDirection < 0 ? -(slop + 6f) : (slop + 6f);
        dispatchPointer(
                view,
                downTime,
                eventTime,
                MotionEvent.ACTION_MOVE,
                vertical ? 150f : pos,
                vertical ? pos : 150f);

        for (int i = 0; i < 6; i++) {
            eventTime += PACKET_240HZ_MS;
            pos += step;
            dispatchPointer(
                    view,
                    downTime,
                    eventTime,
                    MotionEvent.ACTION_MOVE,
                    vertical ? 150f : pos,
                    vertical ? pos : 150f);
        }

        final long frameTimeNanos = eventTime * 1_000_000L;
        final long presentationNanos =
                presentationLeadNanos > 0L
                        ? frameTimeNanos + presentationLeadNanos
                        : frameTimeNanos;
        host(view)
                .mVsyncScheduler
                .dispatchFrameForTest(
                        presentationNanos, frameTimeNanos, frameTimeNanos + 6_000_000L);
    }

    static void endDragCancel(final AbstractAdapterView<?, ?> view) {
        final long now = SystemClock.uptimeMillis();
        dispatchPointer(view, now, now, MotionEvent.ACTION_CANCEL, 150f, 150f);
    }

    static void endDragWithStationaryUp(
            final AbstractAdapterView<?, ?> view, final boolean vertical) {
        final long lastMs =
                host(view)
                                .mTouchCoordinator
                                .touchPredictionControllerForTest()
                                .lastSampleTimeNanos()
                        / 1_000_000L;
        final float lastCoord =
                host(view).mTouchCoordinator.touchPredictionControllerForTest().lastCoordPx();
        final long holdMs = lastMs + 250L;
        dispatchPointer(
                view,
                lastMs - 40L,
                holdMs,
                MotionEvent.ACTION_MOVE,
                vertical ? 150f : lastCoord,
                vertical ? lastCoord : 150f);
        dispatchPointer(
                view,
                lastMs - 40L,
                holdMs + 4L,
                MotionEvent.ACTION_UP,
                vertical ? 150f : lastCoord,
                vertical ? lastCoord : 150f);
    }

    static void dispatchPointer(
            final View view,
            final long downTime,
            final long eventTime,
            final int action,
            final float x,
            final float y) {
        final MotionEvent event = MotionEvent.obtain(downTime, eventTime, action, x, y, 0);
        try {
            view.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    static MotionEvent obtainTypedPointer(
            final long downTime,
            final long eventTime,
            final int action,
            final float x,
            final float y,
            final int toolType) {
        final MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[1];
        props[0] = new MotionEvent.PointerProperties();
        props[0].id = 0;
        props[0].toolType = toolType;

        final MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[1];
        coords[0] = new MotionEvent.PointerCoords();
        coords[0].x = x;
        coords[0].y = y;
        coords[0].pressure = 1f;
        coords[0].size = 1f;

        final int source =
                toolType == MotionEvent.TOOL_TYPE_STYLUS
                        ? InputDevice.SOURCE_STYLUS
                        : InputDevice.SOURCE_TOUCHSCREEN;
        return MotionEvent.obtain(
                downTime, eventTime, action, 1, props, coords, 0, 0, 1f, 1f, 7, 0, source, 0);
    }

    static boolean isMotionEventRecycled(final MotionEvent event) {
        try {
            event.recycle();
            return false;
        } catch (final RuntimeException alreadyRecycled) {
            return true;
        }
    }

    void mount(final View view, final int width, final int height) {
        mRoot.addView(view, new FrameLayout.LayoutParams(width, height));
        layoutExact(view, width, height);
    }

    static void layoutExact(final View view, final int width, final int height) {
        ParchmentViewTestFixtures.layoutExactly(view, width, height);
    }

    static AbstractAdapterView<?, ?> host(final AbstractAdapterView<?, ?> view) {
        return view;
    }

    static final class RecordingStylusBridge
            implements TouchPredictionController.StylusPredictorBridge {
        int mRecordCount;
        int mPredictCount;
        long mLastPredictTimeNanos;
        float mNextPredictedY;
        MotionEvent mLastReturnedEvent;

        @Override
        public boolean isPredictionAvailable(final int deviceId, final int source) {
            return true;
        }

        @Override
        public void record(final MotionEvent event) {
            mRecordCount++;
        }

        @Override
        public MotionEvent predict(final long predictionTimeNanos) {
            mPredictCount++;
            mLastPredictTimeNanos = predictionTimeNanos;
            mLastReturnedEvent =
                    obtainTypedPointer(
                            predictionTimeNanos / 1_000_000L,
                            predictionTimeNanos / 1_000_000L,
                            MotionEvent.ACTION_MOVE,
                            100f,
                            mNextPredictedY,
                            MotionEvent.TOOL_TYPE_STYLUS);
            return mLastReturnedEvent;
        }
    }

    static final class ColoredRowsAdapter extends BaseAdapter {
        final int mCount;
        final int mWidth;
        final int mHeight;
        final int mColor;
        int mBindCount;

        ColoredRowsAdapter(final int count, final int width, final int height, final int color) {
            mCount = count;
            mWidth = width;
            mHeight = height;
            mColor = color;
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
            mBindCount++;
            final View view = convertView != null ? convertView : new View(parent.getContext());
            view.setBackgroundColor(mColor);
            view.setLayoutParams(new ViewGroup.LayoutParams(mWidth, mHeight));
            return view;
        }
    }

    static final class ColoredAspectAdapter extends BaseAdapter implements ItemAspectRatios {
        final int mCount;
        final float mRatio;
        final int mColor;
        int mBindCount;

        ColoredAspectAdapter(final int count, final float ratio, final int color) {
            mCount = count;
            mRatio = ratio;
            mColor = color;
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
        public float getItemAspectRatio(final int position) {
            return mRatio;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            mBindCount++;
            final View view = convertView != null ? convertView : new View(parent.getContext());
            view.setBackgroundColor(mColor);
            return view;
        }
    }

    static final class RecordingCanvas extends Canvas {
        final List<Float> mTranslatedDx = new ArrayList<>();
        final List<Float> mTranslatedDy = new ArrayList<>();

        @Override
        public void translate(final float dx, final float dy) {
            if (dx != 0f) {
                mTranslatedDx.add(dx);
            }
            if (dy != 0f) {
                mTranslatedDy.add(dy);
            }
            super.translate(dx, dy);
        }
    }

    static final class ProbeListView extends ListView<Adapter> {
        static boolean sVertical = true;
        static boolean sCircular;
        static int sSpacing;
        static boolean sViewPager;
        static Drawable sDivider;
        static int sDividerSize;
        int mAnimationFramesRun;
        int mInvalidates;

        static ProbeListView create(
                final Context context, final boolean vertical, final boolean circular) {
            return create(context, vertical, circular, 0, false, null, 0);
        }

        static ProbeListView create(
                final Context context,
                final boolean vertical,
                final boolean circular,
                final int spacing,
                final boolean isViewPager,
                final Drawable divider,
                final int dividerSize) {
            sVertical = vertical;
            sCircular = circular;
            sSpacing = spacing;
            sViewPager = isViewPager;
            sDivider = divider;
            sDividerSize = dividerSize;
            return new ProbeListView(context);
        }

        ProbeListView(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributeSet) {
            final AdapterViewManager recycler = new AdapterViewManager();
            final LayoutManagerAttributes attrs =
                    new LayoutManagerAttributes(
                            sCircular,
                            sViewPager,
                            sViewPager,
                            sViewPager ? 1 : 0,
                            sViewPager ? SnapPosition.start : SnapPosition.onScreen,
                            false,
                            sSpacing,
                            false,
                            false,
                            sVertical);
            final ListLayoutManager layout = new ListLayoutManager(this, this, recycler, attrs);
            return createAdapterViewInitializer(
                    context, sViewPager, recycler, layout, sVertical, sDivider, sDividerSize);
        }

        void resetCounts() {
            mAnimationFramesRun = 0;
            mInvalidates = 0;
        }

        @Override
        protected void onAnimationFrame() {
            mAnimationFramesRun++;
            super.onAnimationFrame();
        }

        @Override
        public void invalidate() {
            mInvalidates++;
            super.invalidate();
        }
    }

    static final class ProbeGridView extends GridView<Adapter> {
        static int sColumns = 2;
        static int sSpacing;

        static ProbeGridView create(final Context context, final int columns) {
            return create(context, columns, 0);
        }

        static ProbeGridView create(final Context context, final int columns, final int spacing) {
            sColumns = columns;
            sSpacing = spacing;
            return new ProbeGridView(context);
        }

        ProbeGridView(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<Group> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            final AdapterViewManager recycler = new AdapterViewManager();
            final GridLayoutManagerAttributes attrs =
                    new GridLayoutManagerAttributes(
                            sColumns,
                            false,
                            false,
                            false,
                            0,
                            SnapPosition.onScreen,
                            false,
                            sSpacing,
                            false,
                            false,
                            true,
                            false,
                            false,
                            false,
                            false);
            final GridLayoutManager layout = new GridLayoutManager(this, this, recycler, attrs);
            return createAdapterViewInitializer(
                    context, false, recycler, layout, true, (Drawable) null, 0);
        }
    }

    static final class ProbeGridPatternView extends GridPatternView<Adapter> {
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

        ProbeGridPatternView(final Context context, final AttributeSet attrs) {
            super(context, attrs);
        }

        @Override
        protected boolean drawChild(final Canvas canvas, final View child, final long drawingTime) {
            if (canvas instanceof RecordingCanvas) {
                final RecordingCanvas rc = (RecordingCanvas) canvas;
                final int before = rc.mTranslatedDy.size();
                final boolean drawn = super.drawChild(canvas, child, drawingTime);
                float totalDy = 0f;
                for (int i = before; i < rc.mTranslatedDy.size(); i++) {
                    totalDy += rc.mTranslatedDy.get(i);
                }
                mChildCanvasDy.put(child, totalDy - child.getTop());
                return drawn;
            }
            return super.drawChild(canvas, child, drawingTime);
        }
    }
}
