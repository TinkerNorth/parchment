// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.harness;

import android.app.Instrumentation;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Build;
import android.os.ConditionVariable;
import android.os.SystemClock;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;

/**
 * Inflates a Parchment view from a layout with the real {@link LayoutInflater}, attaches it to a
 * real Activity at an exact pixel size, drives real measure and layout passes, and hands a test an
 * immutable snapshot of where the children landed.
 */
public final class ParchmentViewHarness<VIEW extends AbstractAdapterView<BaseAdapter, ?>> {

    private static final int LAYOUT_ATTEMPTS = 100;
    private static final int SETTLE_ATTEMPTS = 400;
    private static final int STABLE_READS_REQUIRED = 20;
    private static final int MINIMUM_SETTLE_MILLISECONDS = 250;
    private static final int SLOP_CROSSINGS_IN_THE_FIRST_MOVE = 2;
    private static final int FIRST_STEP = 1;
    private static final int ONE_STEP = 1;
    private static final int SECOND_STEP = FIRST_STEP + ONE_STEP;
    private static final float WHOLE_GESTURE = 1f;
    private static final int FRAME_MILLISECONDS = 16;
    private static final int NO_META_STATE = 0;
    private static final int NO_OFFSET = 0;
    private static final int NO_HOLD = 0;
    private static final int RELEASE_HOLD_STEPS = 10;
    private static final int HALVES = 2;

    private enum GestureStep {
        FRAME_INTERVAL,
        AFTER_DRAW
    }

    private final VIEW mView;

    private ParchmentViewHarness(final VIEW view) {
        mView = view;
    }

    /**
     * Inflates the layout, attaches it to the harness Activity at exactly the requested pixel size,
     * and returns once the framework has laid it out at that size.
     */
    public static <VIEW extends AbstractAdapterView<BaseAdapter, ?>>
            ParchmentViewHarness<VIEW> attach(
                    final ActivityScenario<HarnessActivity> scenario,
                    final int layoutResource,
                    final int width,
                    final int height) {
        final ParchmentViewHarness<VIEW> harness =
                attachAndLayOut(scenario, layoutResource, width, height);
        harness.requireViewport(width, height);
        return harness;
    }

    /**
     * Inflates a layout whose root is a parent of the Parchment view, attaches that root to the
     * harness Activity at exactly the requested pixel size, and returns once the framework has laid
     * it out. The Parchment view takes whatever size the parent gives it, which is what a test of
     * {@code wrap_content} asserts, so nothing here requires it to fill the root.
     */
    public static <VIEW extends AbstractAdapterView<BaseAdapter, ?>>
            ParchmentViewHarness<VIEW> attachInsideAParent(
                    final ActivityScenario<HarnessActivity> scenario,
                    final int layoutResource,
                    final int parentWidth,
                    final int parentHeight) {
        return attachAndLayOut(scenario, layoutResource, parentWidth, parentHeight);
    }

    private static <VIEW extends AbstractAdapterView<BaseAdapter, ?>>
            ParchmentViewHarness<VIEW> attachAndLayOut(
                    final ActivityScenario<HarnessActivity> scenario,
                    final int layoutResource,
                    final int width,
                    final int height) {
        final InflateAndAttach<VIEW> inflateAndAttach =
                new InflateAndAttach<>(layoutResource, width, height);
        scenario.onActivity(inflateAndAttach);
        final VIEW view = inflateAndAttach.view();
        final ParchmentViewHarness<VIEW> harness = new ParchmentViewHarness<>(view);
        harness.waitForLayout();
        return harness;
    }

    public VIEW view() {
        return mView;
    }

    /** Runs the setup against the view on the main thread and waits for the layout it asks for. */
    public void apply(final ViewSetup<VIEW> setup) {
        final PerformSetup<VIEW> performSetup = new PerformSetup<>(mView, setup);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(performSetup);
        waitForLayout();
    }

    /** Sets the adapter on the main thread and waits for the layout pass it triggers. */
    public void setAdapter(final BaseAdapter adapter) {
        final SetAdapter<VIEW> setAdapter = new SetAdapter<>(mView, adapter);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(setAdapter);
        waitForLayout();
    }

    /** Calls setSelection on the main thread and waits for the layout it asks for. */
    public void setSelection(final int position) {
        final SetSelection<VIEW> setSelection = new SetSelection<>(mView, position);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(setSelection);
        waitForLayout();
    }

    /** Calls smoothScrollToPosition on the main thread; settle() waits for where it lands. */
    public void smoothScrollToPosition(final int position) {
        final SmoothScrollToPosition<VIEW> smoothScrollToPosition =
                new SmoothScrollToPosition<>(mView, position);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(smoothScrollToPosition);
    }

    /** Reads getSelectedItemPosition on the main thread. */
    public int selectedItemPosition() {
        final ReadSelectedPosition<VIEW> readSelectedPosition = new ReadSelectedPosition<>(mView);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(readSelectedPosition);
        return readSelectedPosition.selectedPosition();
    }

    /**
     * Keeps Android's default focus tint out of exact colour checks without changing focusability.
     * Call on the main thread before the host or row can gain focus. Android installs the highlight
     * on focus gain, so changing the flag in {@link #paint()} would be too late.
     */
    public static void excludeDefaultFocusHighlight(final View view) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            view.setDefaultFocusHighlightEnabled(false);
        }
    }

    /**
     * Rasterises the view into a bitmap on the main thread and hands back an immutable snapshot of
     * the pixels, so a test can assert what was painted and not only where the children landed.
     */
    public PaintedPixels paint() {
        final DrawToBitmap<VIEW> drawToBitmap = new DrawToBitmap<>(mView);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(drawToBitmap);
        return drawToBitmap.paintedPixels();
    }

    /**
     * Reads the inherited {@code android.widget.AdapterView} surface on the main thread: the count,
     * the first and last visible positions, and the view's own visibility.
     */
    public VisibleSurface surface() {
        final ReadSurface<VIEW> readSurface = new ReadSurface<>(mView);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(readSurface);
        return readSurface.surface();
    }

    /** Reads the visibility of another view in the same inflated layout, on the main thread. */
    public int visibilityOf(final int viewId) {
        final ReadVisibility<VIEW> readVisibility = new ReadVisibility<>(mView, viewId);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(readVisibility);
        return readVisibility.visibility();
    }

    /** Reads every child's bounds and adapter position on the main thread. */
    public LaidOutChildren children() {
        final ReadChildren<VIEW> readChildren = new ReadChildren<>(mView);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(readChildren);
        return readChildren.children();
    }

    /**
     * Dispatches a real down-move-up gesture to the view, fast enough for the platform {@link
     * android.view.GestureDetector} to call it a fling.
     */
    public void fling(
            final int fromX, final int fromY, final int toX, final int toY, final int steps) {
        performGesture(fromX, fromY, toX, toY, steps, NO_HOLD, GestureStep.FRAME_INTERVAL);
    }

    /**
     * Dispatches a real down-move-up gesture that ends held still, so the platform {@link
     * android.view.GestureDetector} reports a scroll and no fling.
     */
    public void dragAndRelease(
            final int fromX, final int fromY, final int toX, final int toY, final int steps) {
        performGesture(
                fromX, fromY, toX, toY, steps, RELEASE_HOLD_STEPS, GestureStep.FRAME_INTERVAL);
    }

    /**
     * Renders each drag step before sending another, including a step refused by a page boundary.
     */
    public void dragAndReleaseInDrawnSteps(
            final int fromX, final int fromY, final int toX, final int toY, final int steps) {
        performGesture(fromX, fromY, toX, toY, steps, RELEASE_HOLD_STEPS, GestureStep.AFTER_DRAW);
    }

    /**
     * Dispatches a drag that applies a setup on the main thread part-way through: after the content
     * has started moving and a frame has shown it, and before the finger lifts.
     */
    public void dragAndRelease(
            final int fromX,
            final int fromY,
            final int toX,
            final int toY,
            final int steps,
            final ViewSetup<VIEW> midGestureSetup) {
        performGestureWithMidGestureSetup(fromX, fromY, toX, toY, steps, midGestureSetup);
    }

    /** Dispatches a real down and up at one point, which the platform detector reports as a tap. */
    public void tap(final int x, final int y) {
        final long downTime = SystemClock.uptimeMillis();
        dispatch(downTime, downTime, MotionEvent.ACTION_DOWN, x, y);
        sleepOneFrame();
        final long upTime = downTime + FRAME_MILLISECONDS;
        dispatch(downTime, upTime, MotionEvent.ACTION_UP, x, y);
    }

    /**
     * The first movement crosses touch slop in the same main-thread pass as the down. Subsequent
     * movements have a frame between them so the layout can apply their displacement.
     *
     * <p>The moves stop one step short of the target and the event that ends the gesture carries
     * the last of the travel, so the final stretch of the gesture is still moving when the finger
     * leaves. A move that already sat on the target followed by a lift at the same place gives the
     * platform detector a stationary frame to end on, and the velocity it derives from that is too
     * near zero to have a reliable sign: the same upward gesture was read as a fling one way from a
     * cell boundary and the other way from a resting position part-way through a cell.
     */
    private void performGesture(
            final int fromX,
            final int fromY,
            final int toX,
            final int toY,
            final int steps,
            final int holdSteps,
            final GestureStep pacing) {
        final float firstProgress = firstMoveProgress(fromX, fromY, toX, toY, steps);
        final int movesBeforeTheLastEvent = Math.max(FIRST_STEP, steps - ONE_STEP);
        final long downTime = startGesture(fromX, fromY, toX, toY, firstProgress);
        long eventTime = downTime + FRAME_MILLISECONDS;
        eventTime =
                dispatchMoves(
                        downTime,
                        eventTime,
                        fromX,
                        fromY,
                        toX,
                        toY,
                        steps,
                        firstProgress,
                        SECOND_STEP,
                        movesBeforeTheLastEvent,
                        pacing);
        eventTime = dispatchHold(downTime, eventTime, toX, toY, holdSteps, pacing);
        dispatchUp(downTime, eventTime, toX, toY, pacing);
    }

    private void performGestureWithMidGestureSetup(
            final int fromX,
            final int fromY,
            final int toX,
            final int toY,
            final int steps,
            final ViewSetup<VIEW> midGestureSetup) {
        final float firstProgress = firstMoveProgress(fromX, fromY, toX, toY, steps);
        final int movesBeforeTheLastEvent = Math.max(FIRST_STEP, steps - ONE_STEP);
        final int movesBeforeTheSetup = Math.max(FIRST_STEP, movesBeforeTheLastEvent / HALVES);
        final int firstMoveAfterTheSetup = movesBeforeTheSetup + ONE_STEP;
        final long downTime = startGesture(fromX, fromY, toX, toY, firstProgress);
        long eventTime = downTime + FRAME_MILLISECONDS;
        eventTime =
                dispatchMoves(
                        downTime,
                        eventTime,
                        fromX,
                        fromY,
                        toX,
                        toY,
                        steps,
                        firstProgress,
                        SECOND_STEP,
                        movesBeforeTheSetup,
                        GestureStep.FRAME_INTERVAL);
        sleepOneFrame();
        apply(midGestureSetup);
        eventTime =
                dispatchMoves(
                        downTime,
                        eventTime,
                        fromX,
                        fromY,
                        toX,
                        toY,
                        steps,
                        firstProgress,
                        firstMoveAfterTheSetup,
                        movesBeforeTheLastEvent,
                        GestureStep.FRAME_INTERVAL);
        eventTime =
                dispatchHold(
                        downTime,
                        eventTime,
                        toX,
                        toY,
                        RELEASE_HOLD_STEPS,
                        GestureStep.FRAME_INTERVAL);
        dispatchUp(downTime, eventTime, toX, toY, GestureStep.FRAME_INTERVAL);
    }

    private long startGesture(
            final int fromX,
            final int fromY,
            final int toX,
            final int toY,
            final float firstProgress) {
        final float travelX = toX - fromX;
        final float travelY = toY - fromY;
        final float firstX = fromX + travelX * firstProgress;
        final float firstY = fromY + travelY * firstProgress;
        final StartGesture<VIEW> start = new StartGesture<>(mView, fromX, fromY, firstX, firstY);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(start);
        return start.downTime();
    }

    private long dispatchMoves(
            final long downTime,
            final long eventTimeBefore,
            final int fromX,
            final int fromY,
            final int toX,
            final int toY,
            final int steps,
            final float firstProgress,
            final int firstMove,
            final int lastMove,
            final GestureStep pacing) {
        long eventTime = eventTimeBefore;
        for (int step = firstMove; step <= lastMove; step++) {
            waitForGestureStep(pacing);
            eventTime = eventTime + FRAME_MILLISECONDS;
            final float progress = progressAt(step, steps, firstProgress);
            final float x = fromX + (toX - fromX) * progress;
            final float y = fromY + (toY - fromY) * progress;
            dispatch(downTime, eventTime, MotionEvent.ACTION_MOVE, x, y);
        }
        return eventTime;
    }

    private long dispatchHold(
            final long downTime,
            final long eventTimeBefore,
            final int toX,
            final int toY,
            final int holdSteps,
            final GestureStep pacing) {
        long eventTime = eventTimeBefore;
        for (int hold = 0; hold < holdSteps; hold++) {
            waitForGestureStep(pacing);
            eventTime = eventTime + FRAME_MILLISECONDS;
            dispatch(downTime, eventTime, MotionEvent.ACTION_MOVE, toX, toY);
        }
        return eventTime;
    }

    private void dispatchUp(
            final long downTime,
            final long eventTimeBefore,
            final int toX,
            final int toY,
            final GestureStep pacing) {
        waitForGestureStep(pacing);
        final long eventTime = eventTimeBefore + FRAME_MILLISECONDS;
        dispatch(downTime, eventTime, MotionEvent.ACTION_UP, toX, toY);
    }

    private void waitForGestureStep(final GestureStep pacing) {
        if (pacing == GestureStep.FRAME_INTERVAL) {
            sleepOneFrame();
            return;
        }
        final AwaitPreDraw preDraw = new AwaitPreDraw(mView);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(preDraw);
        preDraw.await();
    }

    private static final class AwaitPreDraw
            implements Runnable, ViewTreeObserver.OnPreDrawListener {
        private static final long DRAW_TIMEOUT_MILLISECONDS = 60000;
        private final View mView;
        private final ConditionVariable mDrawn = new ConditionVariable();

        private AwaitPreDraw(final View view) {
            mView = view;
        }

        @Override
        public void run() {
            mView.getViewTreeObserver().addOnPreDrawListener(this);
            mView.invalidate();
        }

        @Override
        public boolean onPreDraw() {
            mView.getViewTreeObserver().removeOnPreDrawListener(this);
            mDrawn.open();
            return true;
        }

        private void await() {
            final boolean traversed = mDrawn.block(DRAW_TIMEOUT_MILLISECONDS);
            if (!traversed) throw new AssertionError("the drag step never reached pre-draw");
        }
    }

    /**
     * How far along the gesture the first move lands. It clears the touch slop in one event so that
     * the number of events needed to start scrolling never depends on how quickly the machine can
     * dispatch them, and so that the platform long-press timeout — which runs on the wall clock —
     * is cancelled before it can fire and swallow the rest of the gesture.
     */
    private float firstMoveProgress(
            final int fromX, final int fromY, final int toX, final int toY, final int steps) {
        final float travelX = toX - fromX;
        final float travelY = toY - fromY;
        final float travel = (float) Math.hypot(travelX, travelY);
        if (travel <= 0f) {
            return WHOLE_GESTURE;
        }
        final int slopToClear = SLOP_CROSSINGS_IN_THE_FIRST_MOVE * touchSlop() + 1;
        final float slopProgress = slopToClear / travel;
        final float evenProgress = WHOLE_GESTURE / steps;
        return Math.min(WHOLE_GESTURE, Math.max(evenProgress, slopProgress));
    }

    private static float progressAt(final int step, final int steps, final float firstProgress) {
        if (step >= steps) {
            return WHOLE_GESTURE;
        }
        if (step == FIRST_STEP) {
            return firstProgress;
        }
        final float stepsAfterTheFirst = steps - FIRST_STEP;
        final float stepsTaken = step - FIRST_STEP;
        final float remaining = WHOLE_GESTURE - firstProgress;
        return firstProgress + remaining * (stepsTaken / stepsAfterTheFirst);
    }

    /**
     * The platform touch slop for this view, so a test that depends on a gesture shorter than one
     * cell can state the premise its numbers rest on rather than failing obscurely on a device with
     * a different density.
     */
    public int touchSlop() {
        final ReadTouchSlop<VIEW> readTouchSlop = new ReadTouchSlop<>(mView);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(readTouchSlop);
        return readTouchSlop.touchSlop();
    }

    /**
     * Event times are stepped by hand rather than read off the clock: the velocity the platform
     * detector derives from them has to come out the same on every run, and the real time between
     * two dispatches on a busy emulator does not.
     */
    private void dispatch(
            final long downTime,
            final long eventTime,
            final int action,
            final float x,
            final float y) {
        final DispatchTouch<VIEW> dispatchTouch =
                new DispatchTouch<>(mView, downTime, eventTime, action, x, y);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(dispatchTouch);
    }

    /**
     * Waits until the children stop moving, so an assertion sees where the content came to rest.
     */
    public LaidOutChildren settle() {
        // Nothing public reports whether the animator is still running, so rest has to be inferred
        // from the children not moving. The fixed wait first covers an animation that has been
        // asked for but has not produced its first frame yet, which would otherwise read as rest.
        SystemClock.sleep(MINIMUM_SETTLE_MILLISECONDS);
        LaidOutChildren previous = children();
        int stableReads = 0;
        for (int attempt = 0; attempt < SETTLE_ATTEMPTS; attempt++) {
            sleepOneFrame();
            final LaidOutChildren current = children();
            if (current.sameGeometryAs(previous)) {
                stableReads++;
                if (stableReads >= STABLE_READS_REQUIRED) {
                    return current;
                }
            } else {
                stableReads = 0;
            }
            previous = current;
        }
        throw new AssertionError("the content never came to rest: " + previous);
    }

    private void waitForLayout() {
        final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        final IsLaidOut<VIEW> isLaidOut = new IsLaidOut<>(mView);
        for (int attempt = 0; attempt < LAYOUT_ATTEMPTS; attempt++) {
            instrumentation.waitForIdleSync();
            instrumentation.runOnMainSync(isLaidOut);
            if (isLaidOut.isLaidOut()) {
                return;
            }
            sleepOneFrame();
        }
        throw new AssertionError("the view never finished a layout pass");
    }

    private void requireViewport(final int width, final int height) {
        final LaidOutChildren children = children();
        final boolean widthMatches = children.viewWidth() == width;
        final boolean heightMatches = children.viewHeight() == height;
        if (!widthMatches || !heightMatches) {
            throw new AssertionError(
                    "the harness asked for a "
                            + width
                            + "x"
                            + height
                            + " viewport but the framework gave it "
                            + children.viewWidth()
                            + "x"
                            + children.viewHeight());
        }
    }

    private static void sleepOneFrame() {
        SystemClock.sleep(FRAME_MILLISECONDS);
    }

    /** What a test does to a view on the main thread before the content is measured. */
    public interface ViewSetup<VIEW> {
        void setUp(VIEW view);
    }

    private static final class InflateAndAttach<VIEW extends AbstractAdapterView<BaseAdapter, ?>>
            implements ActivityScenario.ActivityAction<HarnessActivity> {

        private final int mLayoutResource;
        private final int mWidth;
        private final int mHeight;
        private VIEW mView;

        InflateAndAttach(final int layoutResource, final int width, final int height) {
            mLayoutResource = layoutResource;
            mWidth = width;
            mHeight = height;
        }

        VIEW view() {
            return mView;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            final FrameLayout content = activity.content();
            content.removeAllViews();
            final LayoutInflater layoutInflater = LayoutInflater.from(activity);
            final View inflated = layoutInflater.inflate(mLayoutResource, content, false);
            final ViewGroup.LayoutParams layoutParams =
                    new FrameLayout.LayoutParams(mWidth, mHeight);
            inflated.setLayoutParams(layoutParams);
            content.addView(inflated);
            mView = inflated.findViewById(R.id.parchment_view);
        }
    }

    private static final class SetAdapter<VIEW extends AbstractAdapterView<BaseAdapter, ?>>
            implements Runnable {

        private final VIEW mView;
        private final BaseAdapter mAdapter;

        SetAdapter(final VIEW view, final BaseAdapter adapter) {
            mView = view;
            mAdapter = adapter;
        }

        @Override
        public void run() {
            mView.setAdapter(mAdapter);
        }
    }

    private static final class SetSelection<VIEW extends AbstractAdapterView<BaseAdapter, ?>>
            implements Runnable {

        private final VIEW mView;
        private final int mPosition;

        SetSelection(final VIEW view, final int position) {
            mView = view;
            mPosition = position;
        }

        @Override
        public void run() {
            mView.setSelection(mPosition);
        }
    }

    private static final class SmoothScrollToPosition<
                    VIEW extends AbstractAdapterView<BaseAdapter, ?>>
            implements Runnable {

        private final VIEW mView;
        private final int mPosition;

        SmoothScrollToPosition(final VIEW view, final int position) {
            mView = view;
            mPosition = position;
        }

        @Override
        public void run() {
            mView.smoothScrollToPosition(mPosition);
        }
    }

    private static final class ReadSelectedPosition<
                    VIEW extends AbstractAdapterView<BaseAdapter, ?>>
            implements Runnable {

        private final VIEW mView;
        private int mSelectedPosition;

        ReadSelectedPosition(final VIEW view) {
            mView = view;
        }

        int selectedPosition() {
            return mSelectedPosition;
        }

        @Override
        public void run() {
            mSelectedPosition = mView.getSelectedItemPosition();
        }
    }

    private static final class PerformSetup<VIEW extends AbstractAdapterView<BaseAdapter, ?>>
            implements Runnable {

        private final VIEW mView;
        private final ViewSetup<VIEW> mSetup;

        PerformSetup(final VIEW view, final ViewSetup<VIEW> setup) {
            mView = view;
            mSetup = setup;
        }

        @Override
        public void run() {
            mSetup.setUp(mView);
        }
    }

    private static final class IsLaidOut<VIEW extends AbstractAdapterView<BaseAdapter, ?>>
            implements Runnable {

        private final VIEW mView;
        private boolean mIsLaidOut;

        IsLaidOut(final VIEW view) {
            mView = view;
        }

        boolean isLaidOut() {
            return mIsLaidOut;
        }

        /**
         * A hidden view counts as settled. The framework lays out nothing that is {@code GONE}, so
         * a view an empty view has hidden keeps its layout request forever and waiting for one
         * would never return.
         */
        @Override
        public void run() {
            final boolean isHidden = mView.getVisibility() == View.GONE;
            if (isHidden) {
                mIsLaidOut = true;
                return;
            }
            final boolean hasBeenLaidOut = mView.isLaidOut();
            final boolean layoutIsPending = mView.isLayoutRequested();
            mIsLaidOut = hasBeenLaidOut && !layoutIsPending;
        }
    }

    private static final class ReadTouchSlop<VIEW extends AbstractAdapterView<BaseAdapter, ?>>
            implements Runnable {

        private final VIEW mView;
        private int mTouchSlop;

        ReadTouchSlop(final VIEW view) {
            mView = view;
        }

        int touchSlop() {
            return mTouchSlop;
        }

        @Override
        public void run() {
            final ViewConfiguration viewConfiguration = ViewConfiguration.get(mView.getContext());
            mTouchSlop = viewConfiguration.getScaledTouchSlop();
        }
    }

    private static final class ReadChildren<VIEW extends AbstractAdapterView<BaseAdapter, ?>>
            implements Runnable {

        private final VIEW mView;
        private LaidOutChildren mChildren;

        ReadChildren(final VIEW view) {
            mView = view;
        }

        LaidOutChildren children() {
            return mChildren;
        }

        @Override
        public void run() {
            final int childCount = mView.getChildCount();
            final int[] lefts = new int[childCount];
            final int[] tops = new int[childCount];
            final int[] rights = new int[childCount];
            final int[] bottoms = new int[childCount];
            final int[] adapterPositions = new int[childCount];
            for (int index = 0; index < childCount; index++) {
                final View child = mView.getChildAt(index);
                lefts[index] = child.getLeft();
                tops[index] = child.getTop();
                rights[index] = child.getRight();
                bottoms[index] = child.getBottom();
                adapterPositions[index] = mView.getPositionForView(child);
            }
            mChildren =
                    new LaidOutChildren(
                            lefts,
                            tops,
                            rights,
                            bottoms,
                            adapterPositions,
                            mView.getWidth(),
                            mView.getHeight());
        }
    }

    private static final class ReadSurface<VIEW extends AbstractAdapterView<BaseAdapter, ?>>
            implements Runnable {

        private final VIEW mView;
        private VisibleSurface mSurface;

        private ReadSurface(final VIEW view) {
            mView = view;
        }

        private VisibleSurface surface() {
            return mSurface;
        }

        @Override
        public void run() {
            mSurface =
                    new VisibleSurface(
                            mView.getCount(),
                            mView.getFirstVisiblePosition(),
                            mView.getLastVisiblePosition(),
                            mView.getVisibility());
        }
    }

    private static final class ReadVisibility<VIEW extends AbstractAdapterView<BaseAdapter, ?>>
            implements Runnable {

        private final VIEW mView;
        private final int mViewId;
        private int mVisibility;

        private ReadVisibility(final VIEW view, final int viewId) {
            mView = view;
            mViewId = viewId;
        }

        private int visibility() {
            return mVisibility;
        }

        @Override
        public void run() {
            final View found = mView.getRootView().findViewById(mViewId);
            if (found == null) {
                throw new AssertionError("no view with that id is in the layout");
            }
            mVisibility = found.getVisibility();
        }
    }

    private static final class DrawToBitmap<VIEW extends AbstractAdapterView<BaseAdapter, ?>>
            implements Runnable {

        private final VIEW mView;
        private PaintedPixels mPaintedPixels;

        private DrawToBitmap(final VIEW view) {
            mView = view;
        }

        private PaintedPixels paintedPixels() {
            return mPaintedPixels;
        }

        @Override
        public void run() {
            final int width = mView.getWidth();
            final int height = mView.getHeight();
            final boolean hasSize = width > 0 && height > 0;
            if (!hasSize) {
                throw new AssertionError(
                        "the view has no size to paint into: " + width + "x" + height);
            }
            final Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            final Canvas canvas = new Canvas(bitmap);
            mView.draw(canvas);
            final int[] pixels = new int[width * height];
            bitmap.getPixels(pixels, NO_OFFSET, width, NO_OFFSET, NO_OFFSET, width, height);
            bitmap.recycle();
            mPaintedPixels = new PaintedPixels(pixels, width, height);
        }
    }

    private static final class StartGesture<VIEW extends AbstractAdapterView<BaseAdapter, ?>>
            implements Runnable {
        private final VIEW mView;
        private final int mDownX;
        private final int mDownY;
        private final float mFirstX;
        private final float mFirstY;
        private long mDownTime;

        private StartGesture(
                final VIEW view,
                final int downX,
                final int downY,
                final float firstX,
                final float firstY) {
            mView = view;
            mDownX = downX;
            mDownY = downY;
            mFirstX = firstX;
            mFirstY = firstY;
        }

        @Override
        public void run() {
            mDownTime = SystemClock.uptimeMillis();
            final DispatchTouch<VIEW> down =
                    new DispatchTouch<>(
                            mView, mDownTime, mDownTime, MotionEvent.ACTION_DOWN, mDownX, mDownY);
            down.run();
            final long firstMoveTime = mDownTime + FRAME_MILLISECONDS;
            final DispatchTouch<VIEW> firstMove =
                    new DispatchTouch<>(
                            mView,
                            mDownTime,
                            firstMoveTime,
                            MotionEvent.ACTION_MOVE,
                            mFirstX,
                            mFirstY);
            firstMove.run();
        }

        private long downTime() {
            return mDownTime;
        }
    }

    private static final class DispatchTouch<VIEW extends AbstractAdapterView<BaseAdapter, ?>>
            implements Runnable {

        private final VIEW mView;
        private final long mDownTime;
        private final long mEventTime;
        private final int mAction;
        private final float mX;
        private final float mY;

        DispatchTouch(
                final VIEW view,
                final long downTime,
                final long eventTime,
                final int action,
                final float x,
                final float y) {
            mView = view;
            mDownTime = downTime;
            mEventTime = eventTime;
            mAction = action;
            mX = x;
            mY = y;
        }

        @Override
        public void run() {
            final MotionEvent event =
                    MotionEvent.obtain(mDownTime, mEventTime, mAction, mX, mY, NO_META_STATE);
            try {
                mView.dispatchTouchEvent(event);
            } finally {
                event.recycle();
            }
        }
    }
}
