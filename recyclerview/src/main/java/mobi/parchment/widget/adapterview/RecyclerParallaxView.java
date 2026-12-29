// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewTreeObserver;
import androidx.annotation.MainThread;
import androidx.recyclerview.widget.RecyclerView;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.PatternSnapHelper;

/**
 * Pairs a Parchment background with a finite patterned RecyclerView foreground. The foreground
 * retains its original adapter, holders, input, focus, accessibility and scroll ownership.
 */
public final class RecyclerParallaxView extends ParallaxStage {
    private Front mFront;
    private final Events mEvents = new Events();
    private RecyclerView mRecycler;
    private RecyclerView.Adapter<?> mWatched;
    private ViewTreeObserver mTree;
    private long mRevision;
    private Installation mInstallation = new Installation();
    private boolean mDetached;
    private boolean mSyncedByHardwarePreDraw;

    /**
     * Creates a parallax stage for a RecyclerView foreground and Parchment background.
     *
     * @param context view context
     */
    public RecyclerParallaxView(final Context context) {
        super(context);
    }

    /**
     * Creates a parallax stage from XML attributes.
     *
     * @param context view context
     * @param attrs XML attribute set, or {@code null}
     */
    public RecyclerParallaxView(final Context context, final AttributeSet attrs) {
        super(context, attrs);
    }

    /**
     * Creates a parallax stage with a default style attribute.
     *
     * @param context view context
     * @param attrs XML attribute set, or {@code null}
     * @param style default style attribute resource ID
     */
    public RecyclerParallaxView(final Context context, final AttributeSet attrs, final int style) {
        super(context, attrs, style);
    }

    /**
     * Installs either or both planes. Passing null removes the corresponding plane. Install a
     * PatternLayoutManager with the same physical scroll axis as the background. A later manager
     * replacement suspends projection until a compatible manager commits its layout.
     *
     * @param background Parchment collection plane rendered behind the foreground, or {@code null}
     * @param foreground RecyclerView plane driving parallax motion, or {@code null}
     */
    @MainThread
    public void setPlanes(
            final AbstractAdapterView<?, ?> background, final RecyclerView foreground) {
        checkThread();
        if (background != null) {
            validateBackground(background);
            checkParent(background);
        }
        if (foreground != null) {
            validateForeground(background, foreground);
            checkParent(foreground);
        }
        mInstallation.mCurrent = false;
        final Installation installation = new Installation();
        mInstallation = installation;
        for (int i = getChildCount() - 1; i >= 0; i--) {
            final View child = getChildAt(i);
            if (isInternalHardwareHost(child)) continue;
            if (child != background && child != foreground) removeView(child);
            if (!installation.mCurrent) return;
        }
        if (background != null && background.getParent() != this) addView(background, 0);
        if (!installation.mCurrent) return;
        if (foreground != null && foreground.getParent() != this) addView(foreground);
    }

    private static final class Installation {
        boolean mCurrent = true;
    }

    private static void checkThread() {
        if (Looper.myLooper() != Looper.getMainLooper())
            throw new IllegalStateException("Change a paired host on the UI thread");
    }

    private void checkParent(final View view) {
        if (view.getParent() != null && view.getParent() != this)
            throw new IllegalArgumentException("A plane already belongs to a parent");
    }

    /** Replaces presentation and scene mapping, including while idle. */
    @Override
    public void setOptions(final ParallaxOptions options) {
        checkThread();
        super.setOptions(options);
    }

    /** Returns the current immutable presentation and mapping. */
    @Override
    public ParallaxOptions getOptions() {
        return super.getOptions();
    }

    /** Disables continuous motion when false. System animator settings also apply. */
    @Override
    public void setMotionEnabled(final boolean enabled) {
        checkThread();
        super.setMotionEnabled(enabled);
    }

    /**
     * Enables or disables the opt-in API 34+ hardware composer (DPU) background parallax plane.
     *
     * <p>Disabled ({@code false}) by default. On Android versions below API 34, or whenever the
     * host or background plane does not meet hardware composition eligibility requirements, the
     * stage transparently falls back to normal Canvas rendering.
     *
     * @param enabled {@code true} to opt in to hardware background plane composition, {@code false}
     *     to render the background exclusively through the standard View Canvas pipeline
     */
    @Override
    public void setHardwareBackgroundPlaneEnabled(final boolean enabled) {
        checkThread();
        if (!enabled) mSyncedByHardwarePreDraw = false;
        super.setHardwareBackgroundPlaneEnabled(enabled);
    }

    /**
     * Returns whether the opt-in hardware composer background parallax plane is enabled.
     *
     * @return {@code true} if hardware background plane composition has been requested, {@code
     *     false} otherwise
     */
    @Override
    public boolean isHardwareBackgroundPlaneEnabled() {
        checkThread();
        return super.isHardwareBackgroundPlaneEnabled();
    }

    /**
     * Returns whether the hardware composer background parallax plane is currently active and
     * presenting a latched hardware buffer on screen.
     *
     * @return {@code true} when a hardware background buffer is actively composited behind the
     *     foreground plane, {@code false} when disabled, unsupported, cold-starting, or fallen back
     *     to Canvas
     */
    @Override
    public boolean isHardwareBackgroundPlaneActive() {
        checkThread();
        return super.isHardwareBackgroundPlaneActive();
    }

    @Override
    void syncForegroundBeforePreDraw() {
        mSyncedByHardwarePreDraw = true;
        mEvents.syncForeground();
    }

    @Override
    boolean acceptsLoneForeground(final View view) {
        return view instanceof RecyclerView;
    }

    @Override
    void validateForeground(final AbstractAdapterView<?, ?> background, final View foreground) {
        if (!(foreground instanceof RecyclerView))
            throw new IllegalArgumentException("The foreground must be a RecyclerView");
        final RecyclerView.LayoutManager manager = ((RecyclerView) foreground).getLayoutManager();
        if (background == null || manager == null) return;
        if (!(manager instanceof PatternLayoutManager))
            throw new IllegalArgumentException("The foreground requires a PatternLayoutManager");
        if (background.sceneLayout().isVerticalScroll() != manager.canScrollVertically()) {
            throw new IllegalArgumentException(
                    "Both parallax planes must use the same scroll axis");
        }
    }

    @Override
    void connectForeground(final View view) {
        mRecycler = (RecyclerView) view;
        if (isAttachedToWindow() && !mDetached) startObserving();
    }

    @Override
    void disconnectForeground(final View view) {
        stopObserving();
        mRecycler = null;
        mFront = null;
        mRevision++;
    }

    private void observe(final RecyclerView.Adapter<?> adapter) {
        if (mWatched == adapter) return;
        if (mWatched != null) mWatched.unregisterAdapterDataObserver(mEvents);
        mWatched = adapter;
        if (adapter != null) adapter.registerAdapterDataObserver(mEvents);
        mRevision++;
    }

    @Override
    Source scenes(final View foreground) {
        if (mDetached || mRecycler == null || !isAttachedToWindow()) return null;
        observe(mRecycler.getAdapter());
        if (!mRecycler.isShown()) {
            mFront = null;
            return null;
        }
        final RecyclerView.LayoutManager current = mRecycler.getLayoutManager();
        if (!(current instanceof PatternLayoutManager)
                || !matchesBackground(current.canScrollVertically())) {
            mFront = null;
            return null;
        }
        final PatternLayoutManager manager = (PatternLayoutManager) current;
        final PatternLayoutManager.CommittedScenes frame = manager.committedScenes(mRecycler);
        if (frame == null) {
            mFront = null;
            return null;
        }
        if (mFront == null || frame != mFront.mFrame || manager != mFront.mManager) {
            mRevision++;
            mFront = new Front(manager, frame);
        }
        return mFront;
    }

    @Override
    protected void onLayout(
            final boolean changed,
            final int left,
            final int top,
            final int right,
            final int bottom) {
        if (mRecycler != null && !mDetached && isAttachedToWindow()) {
            startObserving();
        }
        super.onLayout(changed, left, top, right, bottom);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        mDetached = false;
        mSyncedByHardwarePreDraw = false;
        if (mRecycler != null) startObserving();
    }

    private void startObserving() {
        observe(mRecycler.getAdapter());
        final ViewTreeObserver current = getViewTreeObserver();
        if (mTree != null && mTree == current && mTree.isAlive()) return;
        removePreDrawListener();
        if (current != null && current.isAlive()) {
            mTree = current;
            current.addOnPreDrawListener(mEvents);
        }
    }

    private void stopObserving() {
        removePreDrawListener();
        observe(null);
        mEvents.mLastFront = null;
        mSyncedByHardwarePreDraw = false;
    }

    private void removePreDrawListener() {
        final ViewTreeObserver stored = mTree;
        mTree = null;
        if (stored != null && stored.isAlive()) {
            stored.removeOnPreDrawListener(mEvents);
        }
        final ViewTreeObserver current = getViewTreeObserver();
        if (current != null && current != stored && current.isAlive()) {
            current.removeOnPreDrawListener(mEvents);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        mDetached = true;
        stopObserving();
        mFront = null;
        mRevision++;
        project();
        super.onDetachedFromWindow();
    }

    private final class Front implements Source {
        final PatternLayoutManager mManager;
        final PatternLayoutManager.CommittedScenes mFrame;

        Front(
                final PatternLayoutManager manager,
                final PatternLayoutManager.CommittedScenes frame) {
            mManager = manager;
            mFrame = frame;
        }

        private boolean current() {
            return this == mFront
                    && mRecycler != null
                    && mRecycler.getAdapter() == mWatched
                    && mManager.committedScenes(mRecycler) == mFrame;
        }

        @Override
        public int count() {
            return mFrame.count();
        }

        @Override
        public int viewport() {
            return mFrame.viewport();
        }

        @Override
        public int spacing() {
            return mFrame.spacing();
        }

        @Override
        public boolean circular() {
            return false;
        }

        @Override
        public long generation() {
            return (mRevision << 1) | (current() ? 0L : 1L);
        }

        @Override
        public int anchor() {
            return mFrame.anchor();
        }

        @Override
        public long anchorStart() {
            return mFrame.anchorStart();
        }

        @Override
        public SnapPosition alignment() {
            return mRecycler != null && mRecycler.getOnFlingListener() instanceof PatternSnapHelper
                    ? SnapPosition.start
                    : SnapPosition.center;
        }

        @Override
        public long extent(final int cell) {
            return mFrame.start(cell + 1) - mFrame.start(cell) - spacing();
        }

        @Override
        public long distance(final int first, final int last, final boolean traverse) {
            return mFrame.start(last) - mFrame.start(first);
        }

        @Override
        public long key(final int cell) {
            return mFrame.key(cell);
        }

        @Override
        public boolean isAt(final int group, final long start) {
            return current()
                    && mRecycler.getVisibility() == VISIBLE
                    && anchor() == group
                    && anchorStart() == start;
        }
    }

    private final class Events extends RecyclerView.AdapterDataObserver
            implements ViewTreeObserver.OnPreDrawListener {
        Front mLastFront;
        private long mLastRevision, mLastStart;
        private int mLastGroup, mLastVisibility;
        private SnapPosition mLastAlignment;

        private void changed() {
            mRevision++;
            // RecyclerView schedules its own adapter update. Read its committed pose at pre-draw.
            postInvalidateOnAnimation();
        }

        @Override
        public void onChanged() {
            changed();
        }

        @Override
        public void onItemRangeChanged(final int start, final int count, final Object payload) {
            changed();
        }

        @Override
        public void onItemRangeInserted(final int start, final int count) {
            changed();
        }

        @Override
        public void onItemRangeRemoved(final int start, final int count) {
            changed();
        }

        @Override
        public void onItemRangeMoved(final int from, final int to, final int count) {
            changed();
        }

        void syncForeground() {
            if (mRecycler == null || mDetached) return;
            final Front front = (Front) scenes(mRecycler);
            final int group = front == null ? -1 : front.anchor();
            final SnapPosition alignment = front == null ? null : front.alignment();
            final long start = front == null ? 0 : front.anchorStart();
            final View background = backgroundPlaneView();
            final int visibility = background != null ? background.getVisibility() : GONE;
            if (front != mLastFront
                    || alignment != mLastAlignment
                    || group != mLastGroup
                    || start != mLastStart
                    || mLastRevision != mRevision
                    || mLastVisibility != visibility) {
                mLastFront = front;
                mLastAlignment = alignment;
                mLastGroup = group;
                mLastStart = start;
                mLastRevision = mRevision;
                mLastVisibility = visibility;
                project();
            }
        }

        @Override
        public boolean onPreDraw() {
            if (mSyncedByHardwarePreDraw) {
                mSyncedByHardwarePreDraw = false;
                return true;
            }
            syncForeground();
            return true;
        }
    }
}
