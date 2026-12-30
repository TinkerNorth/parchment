// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.TypedArray;
import android.database.DataSetObserver;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcelable;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.View.OnClickListener;
import android.view.View.OnLongClickListener;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.LayoutAnimationController;
import android.widget.Adapter;
import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.ArrayList;
import java.util.Objects;
import mobi.parchment.R;

/**
 * Base native scrolling collection view supporting recycling, snapping, paging, circular layouts,
 * gestures, accessibility, and multi-selection.
 *
 * @param <ADAPTER> adapter type supplying data and child views
 * @param <Cell> layout cell type managed by the subclass's {@link LayoutManager}
 */
public abstract class AbstractAdapterView<ADAPTER extends Adapter, Cell>
        extends android.widget.AdapterView<ADAPTER>
        implements OnLongClickListener,
                OnClickListener,
                OnSelectedListener,
                AdapterViewHandler,
                AnimationFrameScheduler {

    /** A drawable finite content origin is unavailable. Valid pixel offsets can be negative. */
    public static final long UNKNOWN_SCROLL_OFFSET = Long.MIN_VALUE;

    static final long WORKLOAD_HINT_COOLDOWN_NANOS =
            CollectionFramePipeline.WORKLOAD_HINT_COOLDOWN_NANOS;
    static final long POST_IDLE_REST_NANOS = CollectionFramePipeline.POST_IDLE_REST_NANOS;

    static {
        BoundAndUpdateCache.sDefaultParentBoundCacheHook = DefaultParentBoundCacheHook.INSTANCE;
    }

    private static final int NO_ITEMS = 0;
    private static final int FIRST_ADAPTER_POSITION = 0;
    private static final String CHECKED_IDS_REQUIRED = "Checked IDs must be supplied.";
    private static final int ACTION_CLEAR_JUMP_VOTE = 0;
    private static final int ACTION_SCROLL_ACCESSIBILITY = 1;
    private static final int ACTION_SCHEDULE_DETACHED_CLEANUP = 2;
    private static final int ACTION_DETACHED_CLEANUP = 3;

    final AdapterViewInitializer<Cell> mAdapterViewInitializer;
    boolean mPassive;

    private final HostCallbacks mHostCallbacks = new HostCallbacks(this);
    private final CollectionHostPort mHostPort = new CollectionHostPort(this);
    private final CollectionHostExtension.Registry mExtensions =
            new CollectionHostExtension.Registry();
    private final ChildTransformArbiter mTransformArbiter = new ChildTransformArbiter();
    private SystemEnvironmentHub mSystemEnvironmentHub;
    private final VsyncFrameScheduler mVsyncScheduler = new VsyncFrameScheduler(mHostCallbacks);
    private final ScrollListenerDispatcher mScrollListenerDispatcher =
            new ScrollListenerDispatcher();
    private final ItemUpdateObserver mDataSetObserver = new AdapterDataSetObserver(this);
    final CollectionMotionAndDrawHost mMotionHost = new CollectionMotionAndDrawHost(this);
    private final CollectionPrefetchCoordinator mPrefetchCoordinator =
            new CollectionPrefetchCoordinator(this);

    final ParentBoundCachePreserver mBoundCachePreserver;
    private final CollectionDetachedChildHost mDetachedHost;
    final CollectionFocusCoordinator mFocusCoordinator;
    final CollectionInputRouter mInputRouter;
    final CollectionFramePipeline mFramePipeline;
    final CollectionTouchCoordinator mTouchCoordinator;
    private final CollectionConfigAndStateCoordinator mConfigAndState;
    private final ScrollTrajectoryPredictor mTrajectoryPredictor;
    final CollectionNavigation mNavigation;
    private final CollectionAccessibility mAccessibility;
    private final NestedDrag mNestedDrag;
    final GenericScrollInput mGenericScroll;
    private CollectionEdges mEdges;

    OnItemSelectedListener mOnItemSelectedListener;
    private ADAPTER mAdapter;
    private ShelfStateStore.Binding mShelfBinding;
    private ShelfStateStore.Binding mInstallingShelfBinding;
    private ADAPTER mInstallingShelfAdapter;
    private boolean mPreserveShelfScrap;
    private int mDeferredLayoutDepth;
    private boolean mDeferredLayoutRequested;
    private boolean mInSetLayoutParams;
    private boolean mRequestedLayoutDuringOnLayout;
    boolean mInMeasurePass;
    private View mOffsettingChild;
    private boolean mPositionOnlyPassiveInvalidation;
    private long mLastPassiveBindGeneration;
    private boolean mChildrenChanged;

    private SceneHost mSceneHost;
    private CheckedItems mCheckedItems;
    private OnCheckedItemsChangedListener mCheckedListener;
    @Nullable private ArrayList<OnCheckedItemsChangedListener> mCheckedListeners;
    ItemGestures mItemGestures;
    CardDeckTouchController mCardDeckController;
    private GridPinchZoomController mPinchZoomController;
    private DragRangeSelectController mDragRangeSelectController;
    ItemTransitions mItemTransitions;
    private final AccessibilityManager mAccessibilityManager;
    private boolean mHasAccessibilityDelegate;

    /**
     * Creates a collection view.
     *
     * @param context view context
     */
    public AbstractAdapterView(final Context context) {
        this(context, null, 0);
    }

    /**
     * Creates a collection view from XML attributes.
     *
     * @param context view context
     * @param attributeSet XML attribute set, or {@code null}
     */
    public AbstractAdapterView(final Context context, final AttributeSet attributeSet) {
        this(context, attributeSet, 0);
    }

    /**
     * Creates a collection view with a default style attribute.
     *
     * @param context view context
     * @param attributeSet XML attribute set, or {@code null}
     * @param defStyle default style attribute resource ID
     */
    public AbstractAdapterView(
            final Context context, final AttributeSet attributeSet, final int defStyle) {
        super(context, attributeSet, defStyle);
        mBoundCachePreserver = new ParentBoundCachePreserver(this, mHostCallbacks);
        mDetachedHost =
                new CollectionDetachedChildHost(
                        this,
                        new ScheduledAction(this, ACTION_SCHEDULE_DETACHED_CLEANUP),
                        new ScheduledAction(this, ACTION_DETACHED_CLEANUP));
        mFocusCoordinator = new CollectionFocusCoordinator(this);
        mInputRouter = new CollectionInputRouter(this);
        mAccessibilityManager =
                (AccessibilityManager) context.getSystemService(Context.ACCESSIBILITY_SERVICE);
        final ViewConfiguration viewConfiguration = ViewConfiguration.get(context);
        final float density = context.getResources().getDisplayMetrics().density;
        mTrajectoryPredictor =
                new ScrollTrajectoryPredictor(
                        ScrollTrajectoryPredictor.defaultHysteresisThresholdPx(
                                viewConfiguration.getScaledTouchSlop(), density));
        mFramePipeline =
                new CollectionFramePipeline(
                        this,
                        context,
                        mVsyncScheduler,
                        mScrollListenerDispatcher,
                        mHostCallbacks,
                        mHostCallbacks,
                        new ScheduledAction(this, ACTION_CLEAR_JUMP_VOTE),
                        new ScheduledAction(this, ACTION_SCROLL_ACCESSIBILITY));
        mTouchCoordinator = new CollectionTouchCoordinator(this, context, viewConfiguration);
        mConfigAndState = new CollectionConfigAndStateCoordinator(this, context);
        mAdapterViewInitializer = getAdapterViewInitializer(context, attributeSet);
        final LayoutManager<Cell> layout = mAdapterViewInitializer.getLayoutManager();
        final AdapterViewManager recycler = mAdapterViewInitializer.getAdapterViewManager();
        final ChildTouchGestureListener touchListener =
                mAdapterViewInitializer.getChildTouchListener();
        mNavigation = new CollectionNavigation(this, layout);
        mAccessibility = new CollectionAccessibility(this, layout);
        mEdges = new CollectionEdges(this, layout.isVerticalScroll(), null);
        mNestedDrag = new NestedDrag(this, layout.isVerticalScroll());
        mGenericScroll = new GenericScrollInput(this, layout.isVerticalScroll());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) CollectionScrollCapture.install(this);
        touchListener.setNestedDrag(mNestedDrag);
        touchListener.setHostPort(mHostPort);
        recycler.setLifecycleHook(mHostPort);
        layout.getScrollDirectionManager().setChildOffsetObserver(mHostPort);
        layout.attachHostPort(mHostPort);
        final TypedArray input =
                context.obtainStyledAttributes(
                        attributeSet, R.styleable.AbstractAdapterView, defStyle, 0);
        try {
            if (!input.hasValue(R.styleable.AbstractAdapterView_android_descendantFocusability)
                    && getDescendantFocusability() == FOCUS_BEFORE_DESCENDANTS) {
                setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
            }
            final boolean keyboardFocusable =
                    input.getBoolean(R.styleable.AbstractAdapterView_android_focusable, true);
            final boolean automaticFocus =
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                            && input.getInt(
                                            R.styleable.AbstractAdapterView_android_focusable,
                                            FOCUSABLE)
                                    == FOCUSABLE_AUTO;
            if (input.getBoolean(
                    R.styleable.AbstractAdapterView_parchment_alignCircularItems, false)) {
                layout.alignCircularItems();
            }
            layout.initializeCellOrder(
                    input.getBoolean(
                            R.styleable.AbstractAdapterView_parchment_reverseLayout, false),
                    input.getBoolean(
                            R.styleable.AbstractAdapterView_parchment_useLogicalDirection, false),
                    input.getBoolean(
                            R.styleable.AbstractAdapterView_parchment_stackFromEnd, false));
            mFocusCoordinator.initializeFocusability(
                    keyboardFocusable, automaticFocus, isFocusableInTouchMode());
            setNestedScrollingEnabled(
                    input.getBoolean(
                            R.styleable.AbstractAdapterView_android_nestedScrollingEnabled, true));
        } finally {
            input.recycle();
        }
    }

    /**
     * Assembles the standard gesture detector, touch listener, and cell divider around a subclass's
     * layout manager and view manager.
     *
     * @param context view context
     * @param isViewPager {@code true} for pager fling mode
     * @param adapterViewManager view binding and recycling coordinator
     * @param layoutManager subclass layout manager
     * @param isVerticalScroll {@code true} for vertical scrolling, {@code false} for horizontal
     * @param divider optional divider drawable, or {@code null}
     * @param dividerSize divider thickness in pixels, or {@link CellDivider#INTRINSIC_SIZE}
     * @return wired collection initializer
     */
    protected AdapterViewInitializer<Cell> createAdapterViewInitializer(
            final Context context,
            final boolean isViewPager,
            final AdapterViewManager adapterViewManager,
            final LayoutManager<Cell> layoutManager,
            final boolean isVerticalScroll,
            final Drawable divider,
            final int dividerSize) {
        final LayoutManagerBridge layoutManagerBridge = new LayoutManagerBridge(layoutManager);
        final ViewConfiguration viewConfiguration = ViewConfiguration.get(context);
        final ChildTouchGestureListener childTouchGestureListener =
                new ChildTouchGestureListener(
                        this,
                        this,
                        isViewPager,
                        isVerticalScroll,
                        this,
                        this,
                        layoutManagerBridge,
                        viewConfiguration,
                        mScrollListenerDispatcher);
        final AdapterViewGestureDetector adapterViewGestureDetector =
                new AdapterViewGestureDetector(context, childTouchGestureListener);
        final ScrollDirectionManager scrollDirectionManager =
                layoutManager.getScrollDirectionManager();
        final CellDivider cellDivider =
                new CellDivider(divider, dividerSize, scrollDirectionManager);
        return new AdapterViewInitializer<Cell>(
                childTouchGestureListener,
                adapterViewGestureDetector,
                layoutManager,
                adapterViewManager,
                cellDivider);
    }

    /**
     * Creates the subclass-specific layout manager, recycler, gesture controller, and divider
     * collaborators from XML attributes.
     *
     * @param context view context
     * @param attributeSet XML attribute set, or {@code null}
     * @return wired collection initializer
     */
    protected abstract AdapterViewInitializer<Cell> getAdapterViewInitializer(
            final Context context, final AttributeSet attributeSet);

    final CollectionHostPort hostPort() {
        return mHostPort;
    }

    final CollectionDetachedChildHost detachedHost() {
        return mDetachedHost;
    }

    final CollectionPrefetchCoordinator prefetchCoordinator() {
        return mPrefetchCoordinator;
    }

    final CollectionFocusCoordinator focusCoordinator() {
        return mFocusCoordinator;
    }

    final CollectionFramePipeline framePipeline() {
        return mFramePipeline;
    }

    final CollectionAccessibility accessibility() {
        return mAccessibility;
    }

    final NestedDrag nestedDrag() {
        return mNestedDrag;
    }

    final CollectionEdges edges() {
        return mEdges;
    }

    final void markChildrenChanged() {
        mChildrenChanged = true;
    }

    final boolean consumeChildrenChanged() {
        final boolean changed = mChildrenChanged;
        mChildrenChanged = false;
        return changed;
    }

    final CollectionHostExtension.Registry extensions() {
        return mExtensions;
    }

    final ChildTransformArbiter transformArbiter() {
        return mTransformArbiter;
    }

    final SystemEnvironmentHub systemEnvironmentHub() {
        if (mSystemEnvironmentHub == null) {
            mSystemEnvironmentHub = SystemEnvironmentHub.create(this);
            if (isAttachedToWindow()) {
                mSystemEnvironmentHub.attach();
            }
        }
        return mSystemEnvironmentHub;
    }

    // A deck samples at animation boundaries. Only refresh observers if the host already owns them.
    final boolean refreshAndReadReducedMotion() {
        final SystemEnvironmentHub hub = mSystemEnvironmentHub;
        if (hub == null) {
            return MotionSettings.isSystemReducedMotion(
                    MotionSettings.applicationContext(getContext()));
        }
        hub.refreshReducedMotion();
        return hub.isReducedMotion();
    }

    final boolean isChildVisuallyHidden(@Nullable final View child) {
        if (child == null) {
            return false;
        }
        if (mMotionHost.mHitTestRouter.isMotionCulledChild(child)) {
            return true;
        }
        return mCardDeckController != null
                && mCardDeckController.mEngine.isParkedDismissedChild(child);
    }

    static boolean isVisuallyHiddenChild(
            @Nullable final ViewGroup host, @Nullable final View target) {
        final AbstractAdapterView<?, ?> adapterView = asAdapterViewFromView(host);
        if (adapterView == null || target == null || target == adapterView) {
            return false;
        }
        View current = target;
        while (current != null) {
            final ViewParent parent = current.getParent();
            if (parent == adapterView) {
                return adapterView.isChildVisuallyHidden(current);
            }
            current = parent instanceof View ? (View) parent : null;
        }
        return false;
    }

    static boolean isParentAxisReversed(@NonNull final View itemView, final boolean vertical) {
        final AbstractAdapterView<?, ?> host = asAdapterViewFromParent(itemView.getParent());
        if (host != null) {
            final LayoutManager<?> layout = host.sceneLayout();
            return layout != null && layout.getScrollDirectionManager().reversed();
        }
        return !vertical && itemView.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
    }

    final boolean hasActiveGestureDropTarget() {
        return mItemGestures != null && mItemGestures.hasActiveDropTarget();
    }

    final void onHostConfigurationChanged() {
        if (mSystemEnvironmentHub != null) {
            mSystemEnvironmentHub.onConfigurationChanged();
        }
    }

    final void notifyItemGesturesRemoved(final View view) {
        if (mItemGestures != null) mItemGestures.removed(view);
    }

    final void notifySceneHostForegroundCommitted() {
        if (mSceneHost != null) mSceneHost.onForegroundCommitted();
    }

    final boolean shouldDispatchScrollAccessibilityEvent() {
        return mHasAccessibilityDelegate
                || (mAccessibilityManager != null && mAccessibilityManager.isEnabled());
    }

    final ShelfStateStore.Binding shelfBinding() {
        return mShelfBinding;
    }

    final void setShelfBinding(final ShelfStateStore.Binding binding) {
        mShelfBinding = binding;
        sceneLayout().retireShelfState();
    }

    final void installShelfAdapter(
            final ShelfStateStore.Binding binding,
            final ADAPTER adapter,
            final boolean preserveRecycledViews) {
        final ShelfStateStore.Binding previousBinding = mInstallingShelfBinding;
        final ADAPTER previousAdapter = mInstallingShelfAdapter;
        final boolean previousPreserve = mPreserveShelfScrap;
        mInstallingShelfBinding = binding;
        mInstallingShelfAdapter = adapter;
        mPreserveShelfScrap = preserveRecycledViews;
        try {
            setAdapter(adapter);
        } finally {
            mInstallingShelfBinding = previousBinding;
            mInstallingShelfAdapter = previousAdapter;
            mPreserveShelfScrap = previousPreserve;
        }
    }

    final void beginShelfBindLayoutCoalescing() {
        mDeferredLayoutDepth++;
    }

    final void endShelfBindLayoutCoalescing() {
        if (mDeferredLayoutDepth == 0) return;
        mDeferredLayoutDepth--;
        if (mDeferredLayoutDepth == 0 && mDeferredLayoutRequested) {
            mDeferredLayoutRequested = false;
            requestLayout();
        }
    }

    final void requestLayoutForCollection() {
        if (mDeferredLayoutDepth > 0) {
            mBoundCachePreserver.clearForDeferredRequest();
            mDeferredLayoutRequested = true;
            return;
        }
        requestLayout();
    }

    final boolean hasPendingShelfRestore() {
        return sceneLayout().hasPendingShelfRestore();
    }

    final boolean hasDrawnCells() {
        return sceneLayout().hasDrawnCells();
    }

    final boolean isPreservedInParentBoundCache() {
        return mBoundCachePreserver.isPreserved();
    }

    final int prepareForParentReattach() {
        return mBoundCachePreserver.prepareForParentReattach();
    }

    static void enterParentBoundCache(final View view) {
        ParentBoundCachePreserver.enterParentBoundCache(view);
    }

    final boolean isInCollectionLayoutPass() {
        return mAdapterViewInitializer != null
                && mAdapterViewInitializer.getAdapterViewManager().isInLayoutPass();
    }

    @Override
    public void setLayoutParams(final ViewGroup.LayoutParams params) {
        final boolean previous = mInSetLayoutParams;
        mInSetLayoutParams = true;
        try {
            super.setLayoutParams(params);
        } finally {
            mInSetLayoutParams = previous;
        }
    }

    @Override
    public void requestLayout() {
        mRequestedLayoutDuringOnLayout = true;
        if (mBoundCachePreserver != null) {
            mBoundCachePreserver.clearOnRequestLayout(mInSetLayoutParams);
        }
        super.requestLayout();
    }

    @Override
    public boolean isLayoutRequested() {
        if (mDeferredLayoutRequested || super.isLayoutRequested()) return true;
        final AttachmentMeasurer measurer =
                mAdapterViewInitializer == null
                        ? null
                        : mAdapterViewInitializer.getLayoutManager().attachmentMeasurer();
        return measurer != null && measurer.coalesceLayoutRequest();
    }

    /**
     * Aligns the actual keyboard-focused descendant on the padded scroll axis. Null clears the
     * line.
     *
     * @param alignment reading-line alignment for focused descendants, or {@code null} to disable
     */
    public void setFocusAlignment(final SnapAlignment alignment) {
        mFocusCoordinator.setFocusAlignment(alignment);
    }

    final void restoreShelfFocus() {
        sceneLayout().restoreShelfFocus();
    }

    final StableLayoutManagerState captureShelfState() {
        return sceneLayout().captureShelfState();
    }

    final void restoreShelfState(final StableLayoutManagerState state, final boolean restoreFocus) {
        if (mItemTransitions != null) mItemTransitions.cancel();
        mTouchCoordinator.cancelTouchMotion();
        sceneLayout().restoreShelfState(state, restoreFocus);
    }

    final boolean canRestoreShelfFocus() {
        if (mShelfBinding == null || !mShelfBinding.store().ownsFocus(this)) return false;
        return hasFocus() || getRootView().findFocus() == null;
    }

    @Override
    public void requestChildFocus(final View child, final View focused) {
        mFocusCoordinator.requestChildFocus(child, focused);
    }

    @Override
    public void clearChildFocus(final View child) {
        mFocusCoordinator.clearChildFocus(child);
    }

    @Override
    public void addFocusables(
            final ArrayList<View> views, final int direction, final int focusableMode) {
        mFocusCoordinator.addFocusables(views, direction, focusableMode);
    }

    @Override
    protected boolean onRequestFocusInDescendants(final int direction, final Rect previous) {
        return mFocusCoordinator.onRequestFocusInDescendants(direction, previous);
    }

    @Override
    public boolean requestFocus(final int direction, final Rect previous) {
        return mFocusCoordinator.requestFocus(direction, previous);
    }

    @Override
    public boolean restoreDefaultFocus() {
        return mFocusCoordinator.restoreDefaultFocus();
    }

    @Override
    public boolean requestChildRectangleOnScreen(
            final View child, final Rect rectangle, final boolean immediate) {
        return mFocusCoordinator.requestChildRectangleOnScreen(child, rectangle);
    }

    @Override
    public View focusSearch(final int direction) {
        mFocusCoordinator.onFocusSearch(this, direction);
        return super.focusSearch(direction);
    }

    @Override
    public View focusSearch(final View focused, final int direction) {
        mFocusCoordinator.onFocusSearch(focused, direction);
        return super.focusSearch(focused, direction);
    }

    /**
     * Configures the tail-follow distance threshold on the layout manager.
     *
     * @param distancePx pixel threshold from the trailing edge, or {@code -1} to disable
     */
    protected final void configureTailFollow(final int distancePx) {
        sceneLayout().configureTailFollow(distancePx);
    }

    final boolean hasSceneHost() {
        return mSceneHost != null;
    }

    final boolean isPassiveCollection() {
        return mPassive;
    }

    /**
     * Configures how the viewport anchor responds when new items are prepended at the start of the
     * collection.
     *
     * @param policy non-null prepend anchoring policy
     * @throws NullPointerException if {@code policy} is {@code null}
     */
    public final void setPrependAnchorPolicy(@NonNull final PrependAnchorPolicy policy) {
        sceneLayout().setPrependAnchorPolicy(Objects.requireNonNull(policy, "policy"));
    }

    /**
     * Returns the currently configured prepend anchoring policy.
     *
     * @return non-null {@link PrependAnchorPolicy}
     */
    @NonNull
    public final PrependAnchorPolicy getPrependAnchorPolicy() {
        return sceneLayout().getPrependAnchorPolicy();
    }

    /**
     * Registers or clears the listener notified when items are prepended above an anchored viewport
     * under a non-default {@link PrependAnchorPolicy}.
     *
     * @param listener prepend anchor listener, or {@code null} to clear
     */
    public final void setOnPrependAnchorListener(@Nullable final OnPrependAnchorListener listener) {
        sceneLayout().setOnPrependAnchorListener(listener);
    }

    /**
     * Returns this collection's active layout manager.
     *
     * @return layout manager instance
     */
    protected final LayoutManager<Cell> sceneLayout() {
        return mAdapterViewInitializer.getLayoutManager();
    }

    final void setSceneHost(final SceneHost host, final boolean passive) {
        if (passive != mPassive) {
            mGenericScroll.reset();
            mEdges.finish();
            final ChildTouchGestureListener motion =
                    mAdapterViewInitializer.getChildTouchListener();
            motion.cancelItemSeek();
            motion.clearPendingScrollDisplacement();
            cancelItemInteractions();
            mPrefetchCoordinator.cancelPrefetch();
            mTrajectoryPredictor.reset();
            final LayoutManager<Cell> layout = sceneLayout();
            layout.clearSettlingLandingZone();
            layout.clearPlannedCandidates();
            layout.clearPassivePrefetchScenes();
            layout.setDragAdmissionMargins(0, 0);
            mAdapterViewInitializer.getAdapterViewManager().cancelAllPreparedJobs();
            mPrefetchCoordinator.clearTracker();
            mTouchCoordinator.resetOnPassiveToggle();
            mFramePipeline.onPassiveChanged(passive);
            layout.setPassive(passive);
        } else if (host != null) {
            mTouchCoordinator.resetOnSceneHostAttach();
            mFramePipeline.clearStagedDragPrediction();
            sceneLayout().setDragAdmissionMargins(0, 0);
            mFramePipeline.clearDragPredictionAndInvalidateIfNeeded();
        }
        mSceneHost = host;
        mPassive = passive;
        mLastPassiveBindGeneration =
                mAdapterViewInitializer.getAdapterViewManager().viewportBindGeneration();
    }

    final void sceneDataChanged() {
        if (mSceneHost != null) mSceneHost.onSceneDataChanged();
    }

    final void placeScene(
            final long occurrence,
            final long start,
            final boolean single,
            final boolean wrap,
            final int readingLine) {
        placeScene(occurrence, start, single, wrap, readingLine, 0f);
    }

    final void placeScene(
            final long occurrence,
            final long start,
            final boolean single,
            final boolean wrap,
            final int readingLine,
            final float subpixelResidual) {
        final LayoutManager<Cell> layout = sceneLayout();
        mFramePipeline.setSubpixelOffset(
                mMotionHost.mSpatialHost.mItemMotionPolicy == null
                                && layout.supportsSubpixelCanvasTranslation()
                        ? subpixelResidual
                        : 0f);
        layout.placeScene(this, occurrence, start, single, wrap, readingLine);
        mMotionHost.mSpatialHost.applyItemMotionPolicyIfNeeded();
        if (mFramePipeline.consumeRenderOffsetChanged()) {
            invalidatePassivePositionOnly();
        }
    }

    final void clearScene() {
        mFramePipeline.setSubpixelOffset(0f);
        sceneLayout().clearScene();
        if (mFramePipeline.consumeRenderOffsetChanged()) {
            invalidate();
        }
    }

    final float subpixelOffset() {
        return mFramePipeline.subpixelOffset();
    }

    final float dragPredictionOffset() {
        return mFramePipeline.dragPredictionOffset();
    }

    final float stagedRenderOffsetForAdmission() {
        return mFramePipeline.stagedRenderOffsetForAdmission();
    }

    final ScrollState currentScrollState() {
        final AdapterAnimator animator = mAdapterViewInitializer.getChildTouchListener();
        final AdapterAnimator.State state = animator.getState();
        if (state == AdapterAnimator.State.notMoving) return ScrollState.idle;
        if (state != AdapterAnimator.State.scrolling && animator.isScrollAnimatorFinished()) {
            return ScrollState.idle;
        }
        return ScrollState.from(state);
    }

    final ThermalGovernor.Tier currentThermalTier() {
        return mFramePipeline.mTelemetry.currentThermalTier();
    }

    final ThermalGovernor.Tier updateThermalTier() {
        return mFramePipeline.mTelemetry.updateThermalTierAndApplyPrefetch();
    }

    final long currentFrameTimeNanos() {
        return mFramePipeline.currentFrameTimeNanos();
    }

    final long currentDeadlineNanos() {
        return mFramePipeline.currentDeadlineNanos();
    }

    final long currentPhysicsTimeNanos() {
        return mFramePipeline.currentPhysicsTimeNanos();
    }

    final long activeVsyncFrameTimeNanos() {
        return mFramePipeline.activeVsyncFrameTimeNanos();
    }

    final long activeVsyncDeadlineNanos() {
        return mFramePipeline.activeVsyncDeadlineNanos();
    }

    final int lastPhysicalFrameDisplacement() {
        return mFramePipeline.lastPhysicalFrameDisplacement();
    }

    final ScrollTrajectoryPredictor trajectoryPredictor() {
        return mTrajectoryPredictor;
    }

    final ScrollAnimator scrollAnimatorOracle() {
        return mAdapterViewInitializer.getChildTouchListener().scrollAnimator();
    }

    final double predictRemainingTotalOffset() {
        return mAdapterViewInitializer.getChildTouchListener().predictRemainingTotalOffset();
    }

    final long remainingDurationNanos(final long nowNanos) {
        return mAdapterViewInitializer.getChildTouchListener().remainingDurationNanos(nowNanos);
    }

    final double predictVelocityAtNanos(final long timeNanos) {
        return mAdapterViewInitializer.getChildTouchListener().predictVelocityAtNanos(timeNanos);
    }

    final boolean hasWorkingRangeSubscribers() {
        return mPrefetchCoordinator.hasSubscribers();
    }

    final ThermalGovernor.Tier syncPassiveThermalTier(final ThermalGovernor.Tier foregroundTier) {
        return mFramePipeline.mTelemetry.syncPassiveThermalTier(foregroundTier);
    }

    final void cancelPassiveScenePrefetch() {
        mPrefetchCoordinator.cancelPassiveScenePrefetch();
    }

    final void schedulePassiveScenePrefetch(
            final int[] scenes,
            final int count,
            final int imminentCount,
            final int adapterDirection,
            final long frameTimeNanos,
            final long preferredDeadlineNanos,
            final ThermalGovernor.Tier thermalTier) {
        mPrefetchCoordinator.schedulePassiveScenePrefetch(
                scenes,
                count,
                imminentCount,
                adapterDirection,
                frameTimeNanos,
                preferredDeadlineNanos,
                thermalTier);
    }

    final void dispatchPassiveWorkingRange(
            final ThermalGovernor.Tier thermalTier,
            final int scrollDirection,
            final int[] upcomingScenes,
            final int upcomingCount,
            final int landingScene) {
        mPrefetchCoordinator.dispatchPassiveWorkingRange(
                thermalTier, scrollDirection, upcomingScenes, upcomingCount, landingScene);
    }

    final void clearPassiveWorkingRange() {
        mPrefetchCoordinator.clearTracker();
    }

    final void applySubpixelOffsetForTest(final float nextSubpixel) {
        mFramePipeline.setSubpixelOffset(nextSubpixel);
    }

    final void reportPassiveVelocity(
            final float velocityPxPerSec, final ThermalGovernor.Tier tier) {
        mFramePipeline.mTelemetry.reportPassiveVelocity(velocityPxPerSec, tier);
    }

    final int configuredPrefetchCount() {
        return mPrefetchCoordinator.configuredPrefetchCount();
    }

    final int effectivePrefetchCount() {
        return mPrefetchCoordinator.effectivePrefetchCount();
    }

    final AdjacentPrefetch prefetchForTest() {
        return mPrefetchCoordinator.prefetchForTest();
    }

    final void installThermalGovernorForTest(final ThermalGovernor governor) {
        mFramePipeline.mTelemetry.installThermalGovernorForTest(governor);
    }

    final void installFrameRateControllerForTest(final FrameRateController controller) {
        mFramePipeline.mTelemetry.installFrameRateControllerForTest(controller);
    }

    final VsyncFrameScheduler vsyncSchedulerForTest() {
        return mVsyncScheduler;
    }

    final TouchPredictionController touchPredictionControllerForTest() {
        return mTouchCoordinator.touchPredictionControllerForTest();
    }

    final boolean wasUnbufferedRequestedThisGestureForTest() {
        return mTouchCoordinator.wasUnbufferedRequestedThisGestureForTest();
    }

    final FlingLayerCache flingLayerCacheForTest() {
        return mFramePipeline.mTelemetry.flingLayerCache();
    }

    final long displayFrameIntervalNanos() {
        return mFramePipeline.mTelemetry.displayFrameIntervalNanos();
    }

    final View beginChildOffset(final View child) {
        final View previous = mOffsettingChild;
        mOffsettingChild = child;
        return previous;
    }

    final void endChildOffset(final View previous) {
        mOffsettingChild = previous;
    }

    final boolean isOffsettingDescendant(final View target) {
        if (target == null) return false;
        return mOffsettingChild == target || (target == this && mPositionOnlyPassiveInvalidation);
    }

    final int boundPositionForChild(final View child) {
        return mAdapterViewInitializer.getAdapterViewManager().viewportPosition(child);
    }

    final boolean isCardDeckTargetFresh(
            @Nullable final View view, final int position, final int expectedBindingGen) {
        final int lastCount = mFramePipeline.lastLaidOutAdapterCount();
        if (mFramePipeline.hasPendingDataSetChange()
                || (lastCount != INVALID_POSITION && getCount() != lastCount)
                || mAdapterViewInitializer == null) {
            return false;
        }
        final LayoutManager<Cell> layout = mAdapterViewInitializer.getLayoutManager();
        if (expectedBindingGen != Integer.MIN_VALUE
                && layout != null
                && (layout.bindingGeneration() != expectedBindingGen || layout.hasPendingJump())) {
            return false;
        }
        if (view == null) return true;
        if (mAdapter == null || position < 0 || position >= mAdapter.getCount()) return false;
        if (!mAdapter.hasStableIds()) return true;
        final AdapterViewManager manager = mAdapterViewInitializer.getAdapterViewManager();
        return manager == null
                || !manager.hasRecordedId(view)
                || manager.recordedIdValue(view) == mAdapter.getItemId(position);
    }

    final long bindGenerationForChild(final View child) {
        return mAdapterViewInitializer.getAdapterViewManager().bindGenerationForView(child);
    }

    final void drawPassivePlaneToCanvas(
            final Canvas canvas, final float offsetX, final float offsetY) {
        mMotionHost.drawPassivePlaneToCanvas(canvas, offsetX, offsetY);
    }

    @Override
    public int getCount() {
        final ADAPTER adapter = getAdapter();
        return adapter == null ? NO_ITEMS : adapter.getCount();
    }

    @Override
    public int getFirstVisiblePosition() {
        final int position = positionTheAdapterHas(sceneLayout().getFirstVisibleAdapterPosition());
        return position == INVALID_POSITION ? FIRST_ADAPTER_POSITION : position;
    }

    @Override
    public int getLastVisiblePosition() {
        return positionTheAdapterHas(sceneLayout().getLastVisibleAdapterPosition());
    }

    private int positionTheAdapterHas(final int position) {
        return position >= FIRST_ADAPTER_POSITION && position < getCount()
                ? position
                : INVALID_POSITION;
    }

    @Override
    protected boolean canAnimate() {
        final LayoutAnimationController layoutAnimation = getLayoutAnimation();
        return layoutAnimation != null && getCount() > NO_ITEMS;
    }

    @Override
    public int getSelectedItemPosition() {
        return sceneLayout().getSelectedPosition();
    }

    @Override
    public ADAPTER getAdapter() {
        return mAdapter;
    }

    @Override
    public View getSelectedView() {
        final int selectedPosition = getSelectedItemPosition();
        if (selectedPosition == INVALID_POSITION) return null;
        return adapterContent(sceneLayout().getViewForPosition(selectedPosition));
    }

    final View adapterContent(final View row) {
        return mAdapterViewInitializer.getAdapterViewManager().adapterContent(row);
    }

    /**
     * Observe continuous visibility of actual bound adapter tiles on the main thread.
     *
     * @param minimumFraction minimum visible area fraction in {@code [0, 1]}
     * @param dwellMillis nonnegative continuous exposure duration in milliseconds
     * @param listener callback notified when tiles enter or exit exposure
     * @return closeable exposure subscription
     */
    public TileExposureSubscription observeTileExposure(
            final double minimumFraction,
            final long dwellMillis,
            final OnTileExposureListener listener) {
        return TileExposureSubscription.observe(
                this,
                CollectionHostPort.exposureSource(this),
                minimumFraction,
                dwellMillis,
                listener);
    }

    /**
     * Observes deterministic single-winner autoplay playback focus across all attached adapter
     * items on the main thread.
     *
     * @param config non-null playback focus configuration
     * @param listener non-null listener notified when the active item, next candidate, or velocity
     *     suppression state changes
     * @return closeable {@link ActivePlaybackFocusController}
     * @throws NullPointerException if {@code config} or {@code listener} is {@code null}
     */
    @MainThread
    @NonNull
    public ActivePlaybackFocusController observePlaybackFocus(
            @NonNull final PlaybackFocusConfig config,
            @NonNull final OnActivePlaybackItemListener listener) {
        return observePlaybackFocus(config, null, listener);
    }

    /**
     * Observes deterministic single-winner autoplay playback focus across eligible adapter items on
     * the main thread.
     *
     * @param config non-null playback focus configuration
     * @param eligibility optional predicate filtering which items qualify for playback and
     *     pre-buffering, or {@code null} to treat all items as eligible
     * @param listener non-null listener notified when the active item, next candidate, or velocity
     *     suppression state changes
     * @return closeable {@link ActivePlaybackFocusController}
     * @throws NullPointerException if {@code config} or {@code listener} is {@code null}
     */
    @MainThread
    @NonNull
    public ActivePlaybackFocusController observePlaybackFocus(
            @NonNull final PlaybackFocusConfig config,
            @Nullable final PlaybackEligibilityPredicate eligibility,
            @NonNull final OnActivePlaybackItemListener listener) {
        return ActivePlaybackFocusController.observe(this, config, eligibility, listener);
    }

    final boolean isItemEnabled(final View view) {
        return mInputRouter.isItemEnabled(view);
    }

    final boolean isItemEnabled(final View view, final int position) {
        return mInputRouter.isItemEnabled(view, position);
    }

    @Override
    public boolean performItemClick(final View row, final int position, final long id) {
        if (!isItemEnabled(row, position)) return false;
        return super.performItemClick(adapterContent(row), position, id);
    }

    @Override
    public long getSelectedItemId() {
        final Adapter adapter = getAdapter();
        final int selectedPosition = getSelectedItemPosition();
        if (adapter == null || selectedPosition < 0 || selectedPosition >= adapter.getCount()) {
            return INVALID_ROW_ID;
        }
        return adapter.getItemId(selectedPosition);
    }

    /**
     * Requests and cancels upcoming stable media as the physical viewport moves.
     *
     * @param listener callback owning speculative media requests
     * @return closeable forecast subscription
     */
    public MediaForecastSubscription observeUpcomingMedia(final OnUpcomingMediaListener listener) {
        return MediaForecastSubscription.observe(
                this, CollectionHostPort.mediaSource(this), listener);
    }

    /**
     * A snapshot of the committed padded viewport, visible endpoints and motion.
     *
     * @return immutable viewport snapshot, or {@link ViewportState#EMPTY} when unavailable
     */
    public ViewportState getViewportState() {
        return mFramePipeline.mTelemetry.getViewportState();
    }

    /**
     * Registers a listener notified when the committed viewport snapshot changes.
     *
     * @param listener viewport observer to add
     */
    public void addOnViewportChangedListener(final OnViewportChangedListener listener) {
        mFramePipeline.mTelemetry.addOnViewportChangedListener(listener);
    }

    /**
     * Unregisters a previously registered viewport observer.
     *
     * @param listener viewport observer to remove
     */
    public void removeOnViewportChangedListener(final OnViewportChangedListener listener) {
        mFramePipeline.mTelemetry.removeOnViewportChangedListener(listener);
    }

    /**
     * Returns the viewport item, active motion target and last item committed at rest.
     *
     * @return immutable scroll-item snapshot
     */
    public ScrollItemState getScrollItemState() {
        return mFramePipeline.mTelemetry.getScrollItemState();
    }

    /**
     * Enables or disables RTL logical horizontal progression on the layout manager.
     *
     * @param enabled {@code true} to mirror horizontal progression in RTL layouts
     */
    protected final void setLogicalCellDirection(final boolean enabled) {
        sceneLayout().setUseLogicalDirection(enabled);
    }

    /**
     * Reverses physical cell ordering along the scroll axis on the layout manager.
     *
     * @param reverse {@code true} to lay out items in reverse physical order
     */
    protected final void setCellOrderReversed(final boolean reverse) {
        sceneLayout().setReverseLayout(reverse);
    }

    /**
     * Configures end-anchored initial placement on the layout manager.
     *
     * @param enabled {@code true} to anchor fresh viewports at the trailing end
     */
    protected final void setCellStackFromEnd(final boolean enabled) {
        sceneLayout().setStackFromEnd(enabled);
    }

    /**
     * Installs or clears a custom cell reading line on the layout manager.
     *
     * @param alignment reading-line alignment, or {@code null} to restore default snap alignment
     */
    protected final void setCellSnapAlignment(final SnapAlignment alignment) {
        if (sceneLayout().setCellSnapAlignment(alignment)) requestLayout();
    }

    /**
     * Caps snap fling target travel to at most {@code maxItems} cells from the currently
     * snap-nearest cell without requiring pager mode. Pass {@code 0} for unbounded snap flings.
     *
     * @param maxItems nonnegative cell delta ceiling ({@code 0} means unbounded)
     * @throws IllegalArgumentException if {@code maxItems < 0}
     */
    public final void setMaxFlingItems(final int maxItems) {
        sceneLayout().setMaxFlingItems(maxItems);
    }

    /**
     * Returns the maximum cell delta allowed per snap fling, or {@code 0} when unbounded.
     *
     * @return nonnegative snap fling cell cap
     */
    public final int getMaxFlingItems() {
        return sceneLayout().getMaxFlingItems();
    }

    /**
     * Enables or disables smooth tap-to-snap alignment when tapping an off-alignment visible item.
     *
     * @param enabled {@code true} to smoothly snap tapped items onto the configured reading line
     */
    public final void setTapToSnapEnabled(final boolean enabled) {
        sceneLayout().setTapToSnapEnabled(enabled);
    }

    /**
     * Returns whether tap-to-snap alignment is enabled.
     *
     * @return {@code true} if tapping an off-alignment visible item snaps it to the reading line
     */
    public final boolean isTapToSnapEnabled() {
        return sceneLayout().isTapToSnapEnabled();
    }

    /**
     * Configures opt-in velocity-aware haptic detents for snap crossings, item gestures, and paired
     * scrubbers. Pass {@code null} or {@link HapticDetentConfig#disabled()} to turn haptics off.
     *
     * @param config haptic detent configuration, or {@code null} to disable
     */
    public final void setHapticDetentConfig(@Nullable final HapticDetentConfig config) {
        mFramePipeline.mTelemetry.setHapticDetentConfig(config);
    }

    /**
     * Returns the currently installed haptic detent configuration, or {@code null} when disabled.
     *
     * @return installed {@link HapticDetentConfig}, or {@code null}
     */
    @Nullable
    public final HapticDetentConfig getHapticDetentConfig() {
        return mFramePipeline.mTelemetry.getHapticDetentConfig();
    }

    @Nullable
    final HapticDetentController getHapticDetentController() {
        return mFramePipeline.mTelemetry.getHapticDetentController();
    }

    /**
     * Supplies foldable display hinge geometry in host-view pixel coordinates so supporting layouts
     * (such as {@link mobi.parchment.widget.adapterview.gridview.GridView}) can partition panes
     * around a separating hinge. Pass {@code null} or {@link FoldHingeBounds#NONE} to clear.
     *
     * @param bounds foldable hinge bounds in host coordinates, or {@code null}
     */
    public final void setFoldHingeBounds(@Nullable final FoldHingeBounds bounds) {
        if (sceneLayout().setFoldHingeBounds(bounds)) requestLayout();
    }

    /**
     * Returns the currently installed foldable hinge geometry, or {@code null} if none is set.
     *
     * @return installed {@link FoldHingeBounds}, or {@code null}
     */
    @Nullable
    public final FoldHingeBounds getFoldHingeBounds() {
        return sceneLayout().getFoldHingeBounds();
    }

    final long exactScrollOffset() {
        return mPassive || getCount() == 0
                ? UNKNOWN_SCROLL_OFFSET
                : sceneLayout().exactScrollOffset();
    }

    /**
     * Reveals an adapter item on the next layout without animation or selection.
     *
     * @param position target adapter position
     */
    public void scrollToPosition(final int position) {
        mFramePipeline.mScrollDriver.reveal(position, null);
    }

    /**
     * Places an item's leading edge at the given signed pixel offset from the padded start on the
     * next layout.
     *
     * @param position target adapter position
     * @param edgeFromPadding signed offset in pixels from the padded leading edge
     */
    public void scrollToPositionWithOffset(final int position, final int edgeFromPadding) {
        mFramePipeline.mScrollDriver.reveal(position, edgeFromPadding);
    }

    /**
     * Identifies the latest viewport placement request or cancellation.
     *
     * @return monotonic request generation counter
     */
    protected final long viewportRequestGeneration() {
        return sceneLayout().viewportRequest();
    }

    /**
     * Physical scroll-axis coordinate of the committed viewport, or {@link #UNKNOWN_SCROLL_OFFSET}.
     *
     * @return exact scroll offset in pixels, or {@link #UNKNOWN_SCROLL_OFFSET}
     */
    public long getScrollOffsetPixels() {
        if (mPassive
                || !isAttachedToWindow()
                || !isLaidOut()
                || isLayoutRequested()
                || getCount() == 0) {
            return UNKNOWN_SCROLL_OFFSET;
        }
        return sceneLayout().exactScrollOffset();
    }

    /**
     * Scrolls immediately along the active axis and returns the signed pixels consumed.
     *
     * @param distance signed pixel distance to scroll
     * @return signed pixels actually consumed
     */
    public int scrollByPixels(final int distance) {
        return isLaidOut() ? moveViewportByPixels(distance) : 0;
    }

    final int moveViewportByPixels(final int distance) {
        if (distance == 0 || mPassive || isInLayout() || !isAttachedToWindow()) return 0;
        final LayoutManager<Cell> layout = sceneLayout();
        final long previous = layout.viewportRequest();
        if (getCount() == 0 || previous != layout.viewportRequest()) return 0;
        layout.holdViewport();
        final long request = layout.viewportRequest();
        if (mAdapterViewInitializer.getChildTouchListener().isAFingerDown()) {
            mTouchCoordinator.cancelTouchMotion();
        }
        final int viewport = Math.max(1, layout.getSizeInsidePadding(this));
        final int limit =
                Math.abs((long) distance) > viewport && !layout.canIndexPixelMovement()
                        ? viewport
                        : Integer.MAX_VALUE / 4;
        long remaining = distance;
        while (remaining != 0 && request == layout.viewportRequest()) {
            final int step = (int) Math.max(-limit, Math.min(limit, remaining));
            final int consumed = -mFramePipeline.mScrollDriver.scrollForInput(-step, true, false);
            remaining -= consumed;
            if (consumed != step) break;
        }
        return (int) (distance - remaining);
    }

    /** Stops the current drag, fling, seek or pending reveal at the committed viewport. */
    public void stopScroll() {
        mFramePipeline.mScrollDriver.stopScroll();
        mExtensions.dispatchHostEvent(HostLifecycleHub.EVENT_STOP_SCROLL);
    }

    /**
     * Animates to an existing stable item ID using an optional reading line.
     *
     * @param itemId stable adapter item ID
     * @param alignment reading-line alignment for this scroll, or {@code null}
     * @return {@code true} if the scroll request was accepted
     */
    protected final boolean seekStableItem(final long itemId, final SnapAlignment alignment) {
        return mFramePipeline.mScrollDriver.seekStableItem(itemId, alignment, null);
    }

    /**
     * Animates to an existing stable item ID and reports its terminal outcome.
     *
     * @param itemId stable adapter item ID
     * @param alignment reading-line alignment for this scroll, or {@code null}
     * @param completion optional callback invoked with the terminal scroll outcome
     * @return {@code true} if the scroll request was accepted
     */
    protected final boolean seekStableItem(
            final long itemId, final SnapAlignment alignment, final ScrollCompletion completion) {
        return mFramePipeline.mScrollDriver.seekStableItem(itemId, alignment, completion);
    }

    /**
     * Starts an animated scroll toward {@code position}.
     *
     * @param position target adapter position
     */
    public void smoothScrollToPosition(final int position) {
        mFramePipeline.mScrollDriver.smoothScrollToPosition(position, null);
    }

    /**
     * Starts an animated seek and reports once on the main looper for each accepted request.
     *
     * @param position target adapter position
     * @param completion optional callback invoked with the terminal scroll outcome
     * @return {@code true} if the scroll request was accepted
     */
    public boolean smoothScrollToPosition(final int position, final ScrollCompletion completion) {
        return mFramePipeline.mScrollDriver.smoothScrollToPosition(position, completion);
    }

    /**
     * Releases all off-screen recycled views, scrap pools, prefetched rows, fling display-list
     * caches, and cell container pools without discarding currently visible viewport children.
     */
    @MainThread
    public void clearRecycledViews() {
        mConfigAndState.clearRecycledViews();
    }

    /**
     * Enables or disables checked rows backed by unique stable IDs. Disabling multi-selection ends
     * any active lasso and clears checked rows.
     *
     * @param enabled {@code true} to enable stable-ID multi-selection, {@code false} to disable it
     * @throws IllegalArgumentException if {@code enabled} is {@code true} and the current adapter
     *     does not report stable IDs
     */
    public void setMultiSelectEnabled(final boolean enabled) {
        if (enabled == (mCheckedItems != null)) return;
        if (enabled) {
            CheckedItems.requireKeys(mAdapter);
            final CheckedItems checked =
                    new CheckedItems(this, mAdapterViewInitializer.getAdapterViewManager());
            installCheckedItems(checked);
            checked.updated(null);
        } else {
            final CheckedItems previous = mCheckedItems;
            installCheckedItems(null);
            previous.clear();
        }
    }

    /**
     * Returns a snapshot of the checked model IDs in selection order.
     *
     * @return array of checked stable item IDs
     */
    public long[] getCheckedItemIds() {
        return mCheckedItems == null ? new long[0] : mCheckedItems.ids();
    }

    /**
     * Returns whether hierarchy restoration could not fit the complete checked set within the
     * saved-state budget and the application must supply the selection from its own model.
     *
     * @return {@code true} if the application should restore checked IDs from its model
     */
    @MainThread
    public boolean isCheckedItemRestoreRequired() {
        return mCheckedItems != null && mCheckedItems.restoreRequired();
    }

    /**
     * Restores application-owned checked IDs in selection order, enables multi-selection, ends any
     * active lasso, and clears any pending {@link #isCheckedItemRestoreRequired()} request.
     *
     * @param ids stable model IDs from the same dataset, in selection order
     * @throws IllegalArgumentException if {@code ids} is {@code null}, the current adapter does not
     *     report stable IDs, or scanning encounters a repeated checked stable ID
     */
    @MainThread
    public void restoreCheckedItemIds(@NonNull final long[] ids) {
        if (ids == null) throw new IllegalArgumentException(CHECKED_IDS_REQUIRED);
        ensureCheckedItems().restore(ids);
    }

    final CheckedItems ensureCheckedItems() {
        if (mCheckedItems != null) return mCheckedItems;
        CheckedItems.requireKeys(mAdapter);
        return new CheckedItems(this, mAdapterViewInitializer.getAdapterViewManager());
    }

    final void installCheckedItems(@Nullable final CheckedItems checkedItems) {
        // A restore can reuse the same store. Its new contents supersede any lasso snapshot.
        if (mDragRangeSelectController != null) mDragRangeSelectController.endSelection();
        if (mCheckedItems != null && mCheckedItems != checkedItems) {
            mCheckedItems.detachExtension();
        }
        mCheckedItems = checkedItems;
        if (checkedItems != null) {
            checkedItems.attachExtension();
        }
    }

    @Nullable
    final CheckedItems checkedItems() {
        return mCheckedItems;
    }

    /**
     * Returns whether the row at the current adapter position is checked.
     *
     * @param position adapter item position
     * @return {@code true} if the item is currently checked
     */
    public boolean isItemChecked(final int position) {
        return mCheckedItems != null && mCheckedItems.checked(position);
    }

    /**
     * Changes the checked state of an enabled row in multi-selection mode.
     *
     * @param position adapter item position
     * @param checked {@code true} to check the row, {@code false} to uncheck it
     */
    public void setItemChecked(final int position, final boolean checked) {
        if (mCheckedItems != null) mCheckedItems.set(position, checked);
    }

    /**
     * Clears the current checked IDs, any active keyboard range or lasso, pending restoration, and
     * any pending {@link #isCheckedItemRestoreRequired()} request.
     */
    public void clearChoices() {
        if (mDragRangeSelectController != null) mDragRangeSelectController.endSelection();
        if (mCheckedItems != null) mCheckedItems.clear();
    }

    /** Receives membership changes after touch, keyboard, service actions, or removal. */
    public interface OnCheckedItemsChangedListener {
        /**
         * Called when the host's checked item set changes.
         *
         * @param host collection whose checked set changed
         */
        void onCheckedItemsChanged(AbstractAdapterView<?, ?> host);
    }

    /**
     * Registers or replaces the primary listener notified when checked multi-selection items
     * change.
     *
     * @param listener checked-items observer, or {@code null} to clear
     */
    public void setOnCheckedItemsChangedListener(final OnCheckedItemsChangedListener listener) {
        mCheckedListener = listener;
    }

    /**
     * Registers an additive listener notified whenever checked multi-selection items change.
     *
     * @param listener non-null checked-items observer to add
     */
    public void addOnCheckedItemsChangedListener(
            @NonNull final OnCheckedItemsChangedListener listener) {
        Objects.requireNonNull(listener, "listener");
        if (mCheckedListeners == null) mCheckedListeners = new ArrayList<>();
        if (!mCheckedListeners.contains(listener)) mCheckedListeners.add(listener);
    }

    /**
     * Unregisters an additive checked-items observer.
     *
     * @param listener non-null checked-items observer to remove
     */
    public void removeOnCheckedItemsChangedListener(
            @NonNull final OnCheckedItemsChangedListener listener) {
        Objects.requireNonNull(listener, "listener");
        if (mCheckedListeners != null) mCheckedListeners.remove(listener);
    }

    final void checkedItemsChanged() {
        final OnCheckedItemsChangedListener primary = mCheckedListener;
        if (primary != null) primary.onCheckedItemsChanged(this);
        final ArrayList<OnCheckedItemsChangedListener> listeners = mCheckedListeners;
        if (listeners == null || listeners.isEmpty()) return;
        final OnCheckedItemsChangedListener[] snapshot =
                listeners.toArray(new OnCheckedItemsChangedListener[listeners.size()]);
        for (int index = 0; index < snapshot.length; index++) {
            final OnCheckedItemsChangedListener listener = snapshot[index];
            if (listener != primary && listeners.contains(listener)) {
                listener.onCheckedItemsChanged(this);
            }
        }
    }

    /**
     * Returns whether this host owns a checked set.
     *
     * @return {@code true} when multi-selection mode is enabled
     */
    public boolean isMultiSelectEnabled() {
        return mCheckedItems != null;
    }

    @Override
    public void setSelection(final int position) {
        mFramePipeline.mScrollDriver.setSelection(position);
    }

    @Override
    protected void onConfigurationChanged(final Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        mConfigAndState.onConfigurationChanged(newConfig);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (mSystemEnvironmentHub != null) {
            mSystemEnvironmentHub.attach();
        }
        mFramePipeline.mTelemetry.onAttachedToWindow();
        mMotionHost.mSpatialHost.onAttachedToWindow();
        mExtensions.dispatchHostEvent(HostLifecycleHub.EVENT_ATTACHED);
        final AdapterViewManager adapterViewManager =
                mAdapterViewInitializer.getAdapterViewManager();
        final LayoutManager<Cell> layoutManager = mAdapterViewInitializer.getLayoutManager();
        final boolean preservedValid =
                mBoundCachePreserver.onAttachedToWindow(layoutManager, mDetachedHost);
        layoutManager.sharedObserver().setHost(mDataSetObserver);
        layoutManager.listenForDataSetChanges();
        if (mCheckedItems != null) mCheckedItems.updated(null);
        if (mShelfBinding != null) mShelfBinding.store().attaching(this);
        if (preservedValid) {
            mBoundCachePreserver.finishPreservedReattach(layoutManager);
        }
        mFocusCoordinator.refreshAdapterFocus();
        updateTheEmptyViewVisibility();
        mMotionHost.mSpatialHost.applyAfterAttachIfNeeded();
        if (mFramePipeline.isAnimationFrameRequested() && !mPassive) {
            mBoundCachePreserver.markAttachAnimationIfClean(
                    adapterViewManager, layoutManager, mDeferredLayoutDepth);
            mVsyncScheduler.requestFrame();
        }
        mBoundCachePreserver.clearCleanPreAttach();
    }

    @Override
    public void onWindowFocusChanged(final boolean hasWindowFocus) {
        super.onWindowFocusChanged(hasWindowFocus);
        if (!hasWindowFocus) {
            mGenericScroll.reset();
            mInputRouter.resetConfirmKeyState();
            mInputRouter.resetNavRepeatState();
            mExtensions.dispatchHostEvent(HostLifecycleHub.EVENT_WINDOW_FOCUS_LOST);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        mFocusCoordinator.cancelOnDetach();
        mGenericScroll.reset();
        mInputRouter.resetConfirmKeyState();
        mInputRouter.resetNavRepeatState();
        mEdges.finish();
        if (mShelfBinding != null) mShelfBinding.store().detaching(this);
        mAdapterViewInitializer.getChildTouchListener().cancelItemSeek();
        mAdapterViewInitializer.getChildTouchListener().clearPendingScrollDisplacement();
        mNestedDrag.stopFling();
        mExtensions.dispatchHostEvent(HostLifecycleHub.EVENT_DETACHED);
        cancelItemInteractions();
        mTransformArbiter.clearAllLeases();
        if (mSystemEnvironmentHub != null) {
            mSystemEnvironmentHub.detach();
        }
        super.onDetachedFromWindow();
        mPrefetchCoordinator.cancelPrefetch();
        mTrajectoryPredictor.reset();
        sceneLayout().clearSettlingLandingZone();
        sceneLayout().clearPlannedCandidates();
        sceneLayout().clearPassivePrefetchScenes();
        mAdapterViewInitializer.getAdapterViewManager().cancelAllPreparedJobs();
        mPrefetchCoordinator.clearTracker();
        mFramePipeline.onDetachedFromWindow();
        mBoundCachePreserver.clearOnDetach();
        mMotionHost.onDetachedFromWindow();
        final AdapterViewManager adapterViewManager =
                mAdapterViewInitializer.getAdapterViewManager();
        final LayoutManager<Cell> layoutManager = mAdapterViewInitializer.getLayoutManager();
        layoutManager.clearPressedView();
        layoutManager.sharedObserver().setHost(null);
        mBoundCachePreserver.onDetachedFromWindow(layoutManager, adapterViewManager, mDetachedHost);
        mTouchCoordinator.resetOnDetach();
    }

    @Override
    public void requestAnimationFrame() {
        mFramePipeline.requestAnimationFrame();
    }

    /** Advances one scheduled scroll animation frame and lays out visible cells. */
    protected void onAnimationFrame() {
        mFramePipeline.onAnimationFrame();
    }

    /**
     * Installs a factory for finite edges. Pass null to use the platform effect.
     *
     * @param factory edge effect factory, or {@code null} for default platform edge effects
     */
    public void setEdgeEffectFactory(final CollectionEdgeEffectFactory factory) {
        mEdges.finish();
        mEdges = new CollectionEdges(this, sceneLayout().isVerticalScroll(), factory);
        invalidate();
    }

    /**
     * Sets the positive platform friction coefficient for subsequent user flings.
     *
     * @param friction positive finite fling friction coefficient
     * @throws IllegalArgumentException if {@code friction} is non-positive, NaN, or infinite
     */
    public void setFlingFriction(final float friction) {
        mAdapterViewInitializer.getChildTouchListener().setFlingFriction(friction);
    }

    /**
     * Returns the effective bounded fling friction coefficient applied to subsequent user flings.
     *
     * @return positive finite fling friction coefficient
     */
    public float getFlingFriction() {
        return mAdapterViewInitializer.getChildTouchListener().getFlingFriction();
    }

    /**
     * Sets the maximum duration in milliseconds for snap-settling animations.
     *
     * @param durationMillis maximum snap duration
     * @throws IllegalArgumentException if {@code durationMillis} is outside the supported bounds
     */
    public void setMaxSnapDurationMillis(final int durationMillis) {
        mAdapterViewInitializer.getChildTouchListener().setMaxSnapDurationMillis(durationMillis);
    }

    /**
     * Returns the maximum duration in milliseconds used for snap-settling animations.
     *
     * @return maximum snap duration in milliseconds
     */
    public int getMaxSnapDurationMillis() {
        return mAdapterViewInitializer.getChildTouchListener().getMaxSnapDurationMillis();
    }

    /**
     * Installs or clears an optional magnetic capture policy evaluated on drag release and fling
     * launch.
     *
     * @param policy magnetic capture policy, or {@code null} to disable magnetic capture
     */
    public void setMagneticSnapPolicy(@Nullable final MagneticSnapPolicy policy) {
        mAdapterViewInitializer.getChildTouchListener().setMagneticSnapPolicy(policy);
    }

    /**
     * Returns the installed magnetic capture policy, or {@code null} if magnetic capture is
     * disabled.
     *
     * @return installed magnetic capture policy, or {@code null}
     */
    @Nullable
    public MagneticSnapPolicy getMagneticSnapPolicy() {
        return mAdapterViewInitializer.getChildTouchListener().getMagneticSnapPolicy();
    }

    /**
     * Enables or disables unbuffered high-rate touch ingestion and velocity-gated visual drag
     * prediction during active single-pointer touch drags.
     *
     * @param enabled {@code true} to enable touch prediction, {@code false} to disable it
     */
    public void setTouchPredictionEnabled(final boolean enabled) {
        mTouchCoordinator.setTouchPredictionEnabled(enabled);
    }

    /**
     * Returns whether unbuffered high-rate touch ingestion and visual drag prediction are enabled.
     *
     * @return {@code true} if touch prediction is enabled, {@code false} otherwise
     */
    public boolean isTouchPredictionEnabled() {
        return mTouchCoordinator.isTouchPredictionEnabled();
    }

    /**
     * Returns the current ephemeral foreground visual drag prediction offset in physical pixels.
     *
     * @return signed visual drag prediction offset in pixels
     */
    public float getVisualDragPredictionOffsetPx() {
        return mFramePipeline.dragPredictionOffset();
    }

    /**
     * Enables or disables opt-in API 29+ ephemeral {@code RenderNode} compositing layer caching for
     * eligible child views during fast flings.
     *
     * @param enabled {@code true} to enable fast-fling layer caching, {@code false} to disable it
     */
    public void setFlingLayerCachingEnabled(final boolean enabled) {
        mFramePipeline.mTelemetry.setFlingLayerCachingEnabled(enabled);
    }

    /**
     * Returns whether opt-in fast-fling {@code RenderNode} layer caching is enabled.
     *
     * @return {@code true} if fling layer caching is enabled, {@code false} otherwise
     */
    public boolean isFlingLayerCachingEnabled() {
        return mFramePipeline.mTelemetry.isFlingLayerCachingEnabled();
    }

    /**
     * Returns the exact count of child views currently holding a live cached fling display list.
     *
     * @return number of child views currently holding a live cached fling layer
     */
    public int getCachedFlingLayerCount() {
        return mFramePipeline.mTelemetry.getCachedFlingLayerCount();
    }

    /**
     * Installs or clears an optional sink notified of transient scroll-burst workload increases.
     *
     * @param sink workload hint sink, or {@code null} to disable
     */
    public void setWorkloadHintSink(@Nullable final WorkloadHintSink sink) {
        mFramePipeline.mTelemetry.setWorkloadHintSink(sink);
    }

    /**
     * Returns the currently installed workload hint sink, or {@code null} if none is set.
     *
     * @return installed workload hint sink, or {@code null}
     */
    @Nullable
    public WorkloadHintSink getWorkloadHintSink() {
        return mFramePipeline.mTelemetry.getWorkloadHintSink();
    }

    /**
     * Enables or disables optional GPU workload-increase hints on transient scroll bursts.
     *
     * @param enabled {@code true} to include GPU workload hints, {@code false} for CPU-only hints
     */
    public void setGpuWorkloadHintsEnabled(final boolean enabled) {
        mFramePipeline.mTelemetry.setGpuWorkloadHintsEnabled(enabled);
    }

    /**
     * Returns whether optional GPU workload-increase hints are enabled for this collection.
     *
     * @return {@code true} when GPU workload hints are enabled, {@code false} otherwise
     */
    public boolean isGpuWorkloadHintsEnabled() {
        return mFramePipeline.mTelemetry.isGpuWorkloadHintsEnabled();
    }

    /**
     * Emits an optional GPU-only workload-increase burst hint with unspecified duration ({@code
     * 0L}) to the installed {@link WorkloadHintSink}.
     */
    public void notifyGpuWorkloadIncrease() {
        notifyGpuWorkloadIncrease(0L);
    }

    /**
     * Emits an optional GPU-only workload-increase burst hint to the installed {@link
     * WorkloadHintSink}.
     *
     * @param durationNanos nonnegative expected GPU burst duration in nanoseconds ({@code 0L} when
     *     unspecified)
     * @throws IllegalArgumentException if {@code durationNanos} is negative
     */
    public void notifyGpuWorkloadIncrease(final long durationNanos) {
        mFramePipeline.mTelemetry.notifyGpuWorkloadIncrease(durationNanos);
    }

    @Override
    public void onDescendantInvalidated(@NonNull final View child, @NonNull final View target) {
        final FlingLayerCache flingCache =
                mFramePipeline != null ? mFramePipeline.mTelemetry.flingLayerCache() : null;
        if (flingCache != null && !(mOffsettingChild == child && child == target)) {
            if (flingCache.onDescendantInvalidated(child)) {
                invalidate();
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            super.onDescendantInvalidated(child, target);
        }
    }

    @Override
    public void setLayerType(final int layerType, final Paint paint) {
        super.setLayerType(layerType, paint);
        if (layerType == View.LAYER_TYPE_SOFTWARE && mFramePipeline != null) {
            mFramePipeline.mTelemetry.discardFlingLayers(false);
        }
    }

    @Override
    public void setOverScrollMode(final int mode) {
        final int previous = getOverScrollMode();
        super.setOverScrollMode(mode);
        if (mode != previous && mEdges != null) {
            mEdges.finish();
            invalidate();
        }
    }

    /**
     * Installs or clears an opt-in per-item visual transform policy invoked after each layout and
     * scroll frame.
     *
     * @param policy motion policy to apply, or {@code null} to disable
     */
    @MainThread
    public void setItemMotionPolicy(@Nullable final ItemMotionPolicy policy) {
        mMotionHost.mSpatialHost.setItemMotionPolicy(policy);
    }

    /**
     * Returns the currently installed per-item motion policy, or {@code null} if none is set.
     *
     * @return active {@link ItemMotionPolicy}, or {@code null}
     */
    @Nullable
    public ItemMotionPolicy getItemMotionPolicy() {
        return mMotionHost.mSpatialHost.mItemMotionPolicy;
    }

    /** Re-evaluates the active {@link ItemMotionPolicy} across all attached child views. */
    @MainThread
    public void refreshItemMotion() {
        mMotionHost.mSpatialHost.refreshItemMotion();
    }

    final void onItemTransitionsEnded() {
        mMotionHost.mSpatialHost.onItemTransitionsEnded();
    }

    /**
     * Retains up to this many detached, still-bound rows for immediate reuse on a reversal.
     *
     * @param size nonnegative view cache size
     */
    public void setItemViewCacheSize(final int size) {
        mAdapterViewInitializer.getAdapterViewManager().setItemViewCacheSize(size);
    }

    /**
     * Allows the UI thread to prepare the next row when a frame has sufficient time remaining.
     *
     * @param enabled {@code true} to prefetch one adjacent item
     */
    public void setItemPrefetchEnabled(final boolean enabled) {
        setItemPrefetchCount(enabled ? 1 : 0);
    }

    /**
     * Replaces the concentric working-range specification governing speculative preload, display,
     * trailing, display-list warmup, and background preparation concurrency bounds.
     *
     * @param spec immutable working-range configuration
     * @throws NullPointerException if {@code spec} is {@code null}
     */
    public void setWorkingRangeSpec(@NonNull final WorkingRangeSpec spec) {
        mPrefetchCoordinator.setWorkingRangeSpec(spec);
    }

    /**
     * Returns the active concentric working-range specification.
     *
     * @return current immutable {@link WorkingRangeSpec}
     */
    @NonNull
    public WorkingRangeSpec getWorkingRangeSpec() {
        return mPrefetchCoordinator.getWorkingRangeSpec();
    }

    /**
     * Subscribes to concentric working-range transitions and predicted fling landing zones.
     *
     * @param listener working-range observer
     * @return closeable subscription handle
     * @throws NullPointerException if {@code listener} is {@code null}
     */
    @NonNull
    public WorkingRangeSubscription observeWorkingRange(
            @NonNull final OnWorkingRangeListener listener) {
        return mPrefetchCoordinator.observeWorkingRange(listener);
    }

    /**
     * Sets the maximum number of adjacent items to prepare after a frame (0, 1 or 2).
     *
     * @param count number of adjacent items to prefetch ({@code 0}, {@code 1}, or {@code 2})
     */
    public void setItemPrefetchCount(final int count) {
        mPrefetchCoordinator.setItemPrefetchCount(count);
    }

    /**
     * Installs a parent connection for finger-up fling frames. Passing null removes it.
     *
     * @param connection nested fling bridge, or {@code null} to disconnect
     */
    public void setNestedFlingConnection(final NestedFlingConnection connection) {
        mNestedDrag.setFlingConnection(connection);
    }

    /**
     * Installs an optional nested touch-scroll bridge reporting parent-consumed scroll distances
     * for {@code TYPE_TOUCH} drags. Passing {@code null} reverts to framework nested scroll.
     *
     * @param connection nested touch bridge, or {@code null} to disconnect
     */
    public void setNestedTouchConnection(@Nullable final NestedTouchConnection connection) {
        mNestedDrag.setTouchConnection(connection);
    }

    @Override
    public void setNestedScrollingEnabled(final boolean enabled) {
        if (!enabled && mNestedDrag != null) mNestedDrag.stopFling();
        super.setNestedScrollingEnabled(enabled);
    }

    @Override
    public void setFocusable(final boolean focusable) {
        if (mFocusCoordinator == null) {
            super.setFocusable(focusable);
            return;
        }
        mFocusCoordinator.setLegacyFocusable(focusable);
    }

    @Override
    public void setFocusable(final int focusable) {
        if (mFocusCoordinator == null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                super.setFocusable(focusable);
            }
            return;
        }
        mFocusCoordinator.setFocusableInt(focusable);
    }

    @Override
    public void setFocusableInTouchMode(final boolean focusable) {
        if (mFocusCoordinator == null) {
            super.setFocusableInTouchMode(focusable);
            return;
        }
        mFocusCoordinator.setFocusableInTouchMode(focusable);
    }

    @Override
    public void setAdapter(final ADAPTER adapter) {
        replaceAdapterInternal(adapter, false);
    }

    /**
     * Replaces the active adapter, optionally preserving detached recycled views when the new
     * adapter shares the same view type layout contract.
     *
     * @param adapter new adapter, or {@code null}
     * @param preserveRecycledViews {@code true} to retain compatible detached scrap views
     */
    public void swapAdapter(final ADAPTER adapter, final boolean preserveRecycledViews) {
        replaceAdapterInternal(adapter, preserveRecycledViews);
    }

    private void replaceAdapterInternal(
            final ADAPTER adapter, final boolean preserveRecycledViews) {
        final AdapterViewManager manager = mAdapterViewInitializer.getAdapterViewManager();
        final int before = manager.adapterSwapGeneration();
        if (mCheckedItems != null) CheckedItems.requireKeys(adapter);
        if (!manager.isAdapterSwapCurrent(before)) return;
        mGenericScroll.reset();
        mEdges.finish();
        boolean preserve = preserveRecycledViews;
        final ShelfStateStore.Binding install = mInstallingShelfBinding;
        if (install != null && adapter == mInstallingShelfAdapter) {
            final boolean preserveShelfScrap = mPreserveShelfScrap;
            mInstallingShelfBinding = null;
            mInstallingShelfAdapter = null;
            mPreserveShelfScrap = false;
            if (mShelfBinding != install) return;
            preserve = preserve || preserveShelfScrap;
        } else if (mShelfBinding != null) {
            final ShelfStateStore.Binding outgoing = mShelfBinding;
            outgoing.store().detaching(this);
            if (mShelfBinding != outgoing) return;
            setShelfBinding(null);
        }
        final LayoutManager<Cell> layoutForReset = mAdapterViewInitializer.getLayoutManager();
        mBoundCachePreserver.onAdapterSwap(preserve, layoutForReset);
        mNestedDrag.stopFling();
        mPrefetchCoordinator.cancelPrefetch();
        mTrajectoryPredictor.reset();
        mTouchCoordinator.resetOnAdapterOrDataChange();
        layoutForReset.clearSettlingLandingZone();
        layoutForReset.clearPlannedCandidates();
        layoutForReset.clearPassivePrefetchScenes();
        manager.cancelAllPreparedJobs();
        mPrefetchCoordinator.clearTracker();
        cancelItemInteractions();
        mExtensions.dispatchHostEvent(HostLifecycleHub.EVENT_ADAPTER_REPLACED);
        mFramePipeline.onAdapterSwapped();
        mAdapterViewInitializer.getChildTouchListener().cancelItemSeek();
        if (!manager.isAdapterSwapCurrent(before)) return;
        mAdapter = adapter;
        final LayoutManager<Cell> layoutManager = mAdapterViewInitializer.getLayoutManager();
        if (!layoutManager.replaceAdapter(adapter, preserve)) return;
        final int installed = manager.adapterSwapGeneration();
        mFramePipeline.markPendingDataSetChange();
        if (mCheckedItems != null) mCheckedItems.updated(null);
        if (!manager.isAdapterSwapCurrent(installed)) return;
        sceneDataChanged();
        mFocusCoordinator.refreshAdapterFocus();
        updateTheEmptyViewVisibility();
        requestLayoutForCollection();
    }

    final void onAdapterDataSetChanged() {
        mBoundCachePreserver.clearPreAttachFlags();
        mAdapterViewInitializer.getChildTouchListener().updateTrackedPosition(null);
        if (mCheckedItems != null) mCheckedItems.updated(null);
        mNestedDrag.stopFling();
        mPrefetchCoordinator.cancelPrefetch();
        mTrajectoryPredictor.reset();
        mTouchCoordinator.resetOnAdapterOrDataChange();
        mFramePipeline.onDataSetChanged();
        final LayoutManager<Cell> layoutForChange = mAdapterViewInitializer.getLayoutManager();
        layoutForChange.setDragAdmissionMargins(0, 0);
        layoutForChange.clearSettlingLandingZone();
        layoutForChange.clearPlannedCandidates();
        layoutForChange.clearPassivePrefetchScenes();
        mAdapterViewInitializer.getAdapterViewManager().cancelAllPreparedJobs();
        cancelItemInteractions(
                mItemGestures != null && mItemGestures.acceptMoveNotification(null)
                        ? mItemGestures
                        : null);
        mExtensions.dispatchHostEvent(HostLifecycleHub.EVENT_DATASET_CHANGED);
        mFocusCoordinator.refreshAdapterFocus();
        updateTheEmptyViewVisibility();
        requestLayout();
        invalidate();
    }

    final void onAdapterItemsUpdated(final AdapterUpdate update) {
        mBoundCachePreserver.clearPreAttachFlags();
        mFramePipeline.mTelemetry.discardFlingLayers(true);
        mExtensions.dispatchItemsUpdated(update);
        mPrefetchCoordinator.cancelPrefetch();
        if (!update.changesStructure()) return;
        mTrajectoryPredictor.reset();
        mTouchCoordinator.resetOnAdapterOrDataChange();
        mFramePipeline.onItemsUpdatedStructureChanged(update);
        final LayoutManager<?> layout = mAdapterViewInitializer.getLayoutManager();
        layout.setDragAdmissionMargins(0, 0);
        layout.clearSettlingLandingZone();
        layout.clearPlannedCandidates();
        layout.clearPassivePrefetchScenes();
        mAdapterViewInitializer.getAdapterViewManager().cancelAllPreparedJobs();
        mAdapterViewInitializer.getChildTouchListener().updateTrackedPosition(update);
        if (mCheckedItems != null) mCheckedItems.updated(update);
        mNestedDrag.stopFling();
        mFocusCoordinator.refreshAdapterFocus();
        updateTheEmptyViewVisibility();
        if (layout.mWindowRetainedPendingHostSync) {
            layout.mWindowRetainedPendingHostSync = false;
            mFramePipeline.syncAfterRetainedWindow();
        }
    }

    private void updateTheEmptyViewVisibility() {
        final View emptyView = getEmptyView();
        if (emptyView == null) return;
        final AdapterViewManager manager = mAdapterViewInitializer.getAdapterViewManager();
        final int before = manager.adapterSwapGeneration();
        final ADAPTER adapter = getAdapter();
        final boolean isEmpty = adapter == null || adapter.isEmpty();
        if (!manager.isAdapterSwapCurrent(before) || getEmptyView() != emptyView) return;
        emptyView.setVisibility(isEmpty ? View.VISIBLE : View.GONE);
        if (!manager.isAdapterSwapCurrent(before) || getEmptyView() != emptyView) return;
        setVisibility(isEmpty ? View.GONE : View.VISIBLE);
    }

    @Override
    protected void onMeasure(final int widthMeasureSpec, final int heightMeasureSpec) {
        final int width = MeasureSpec.getSize(widthMeasureSpec);
        final int height = MeasureSpec.getSize(heightMeasureSpec);
        setMeasuredDimension(width, height);
        final LayoutManager<Cell> layoutManager = mAdapterViewInitializer.getLayoutManager();
        if (layoutManager == null) return;
        if (mBoundCachePreserver.shouldSkipOnMeasureForPreservedReattach(
                widthMeasureSpec, heightMeasureSpec, width, height)) {
            return;
        }
        final AdapterViewManager recycler = mAdapterViewInitializer.getAdapterViewManager();
        if (mSceneHost == null && !mPassive && !recycler.hasDeferredRowMeasurement()) {
            measureCollection(layoutManager, widthMeasureSpec, heightMeasureSpec);
            return;
        }
        recycler.beginSceneBindings();
        try {
            measureCollection(layoutManager, widthMeasureSpec, heightMeasureSpec);
        } catch (final AdapterViewManager.StaleSceneBinding changed) {
            sceneDataChanged();
        } finally {
            recycler.endSceneBindings();
        }
    }

    private void measureCollection(
            final LayoutManager<Cell> layoutManager,
            final int widthMeasureSpec,
            final int heightMeasureSpec) {
        final boolean previousInMeasure = mInMeasurePass;
        mInMeasurePass = true;
        boolean completed = false;
        try {
            layoutManager.measure(this, widthMeasureSpec, heightMeasureSpec);
            final ScrollDirectionManager scrollDirectionManager =
                    layoutManager.getScrollDirectionManager();
            final int sizeMeasureSpec =
                    scrollDirectionManager.getSizeMeasureSpec(widthMeasureSpec, heightMeasureSpec);
            final int breadthMeasureSpec =
                    scrollDirectionManager.getBreadthMeasureSpec(
                            widthMeasureSpec, heightMeasureSpec);
            final int size = MeasureSpec.getSize(sizeMeasureSpec);
            final int breadth = layoutManager.measureBreadth(this, breadthMeasureSpec);
            setMeasuredDimension(
                    scrollDirectionManager.toWidth(size, breadth),
                    scrollDirectionManager.toHeight(size, breadth));
            completed = true;
        } finally {
            mInMeasurePass = previousInMeasure;
            if (!completed && !mDetachedHost.isEmpty()) {
                mDetachedHost.cleanupPendingDetachedViews();
            }
        }
    }

    @Override
    public void onCancelPendingInputEvents() {
        super.onCancelPendingInputEvents();
        if (mGenericScroll != null) mInputRouter.cancelPendingInput();
    }

    @Override
    protected void onVisibilityChanged(final View changedView, final int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == View.GONE
                && mAdapterViewInitializer != null
                && mDetachedHost != null
                && !mDetachedHost.isEmpty()) {
            mDetachedHost.cleanupPendingDetachedViews();
        }
        if (visibility != View.VISIBLE || !isShown()) {
            if (mGenericScroll != null) mInputRouter.cancelPendingInput();
            if (mTouchCoordinator != null) mTouchCoordinator.resetPredictionOnVisibilityLoss();
            if (mFramePipeline != null) mFramePipeline.onVisibilityHidden();
        }
    }

    @Override
    protected void onWindowVisibilityChanged(final int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility != View.VISIBLE) {
            if (mGenericScroll != null) mInputRouter.cancelPendingInput();
            if (mFramePipeline != null) mFramePipeline.mTelemetry.discardFlingLayers(false);
        }
    }

    /**
     * Enables long-press reorder and cross-axis swipes. Pass null to disable both.
     *
     * @param listener item gesture handler, or {@code null} to disable
     */
    public void setOnItemGestureListener(final OnItemGestureListener listener) {
        if (mItemGestures != null) {
            mItemGestures.detach();
        }
        final LayoutManager<Cell> layout = mAdapterViewInitializer.getLayoutManager();
        mItemGestures = listener == null ? null : new ItemGestures(this, listener, layout);
        sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED);
    }

    /**
     * Programmatically reorders the item at {@code fromPosition} to {@code toPosition}.
     *
     * @param fromPosition source adapter position
     * @param toPosition destination adapter position
     * @return {@code true} if the gesture listener accepted the move, {@code false} otherwise
     */
    public boolean moveItem(final int fromPosition, final int toPosition) {
        return !mPassive
                && mItemGestures != null
                && mItemGestures.moveItem(fromPosition, toPosition);
    }

    /**
     * Animates visible row changes from granular adapter notifications. Disabled by default.
     *
     * @param enabled {@code true} to animate granular item updates
     */
    public void setItemAnimationsEnabled(final boolean enabled) {
        if (enabled == (mItemTransitions != null)) return;
        if (mItemTransitions != null) mItemTransitions.cancel();
        mItemTransitions = enabled ? new ItemTransitions(this) : null;
        mAdapterViewInitializer.getLayoutManager().setItemTransitions(mItemTransitions);
    }

    @Override
    public void setEnabled(final boolean enabled) {
        if (!enabled) {
            if (mGenericScroll != null) mGenericScroll.reset();
            if (mEdges != null) mEdges.finish();
            cancelItemInteractions();
            if (mTouchCoordinator != null) mTouchCoordinator.cancelActiveTouchOnDisable();
            if (mFramePipeline != null) mFramePipeline.mTelemetry.discardFlingLayers(false);
        }
        super.setEnabled(enabled);
    }

    final void cancelForGridReflow() {
        if (mItemTransitions != null) mItemTransitions.cancel();
        mTouchCoordinator.cancelTouchMotion(HostLifecycleHub.EVENT_GRID_REFLOW);
    }

    final void setCardDeckTouchController(@Nullable final CardDeckTouchController controller) {
        mCardDeckController = controller;
        sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED);
    }

    final void setPinchZoomController(@Nullable final GridPinchZoomController controller) {
        mPinchZoomController = controller;
    }

    @Nullable
    final GridPinchZoomController getPinchZoomController() {
        return mPinchZoomController;
    }

    final void setDragRangeSelectController(@Nullable final DragRangeSelectController controller) {
        mDragRangeSelectController = controller;
    }

    @Nullable
    final DragRangeSelectController getDragRangeSelectController() {
        return mDragRangeSelectController;
    }

    private void cancelItemInteractions() {
        cancelItemInteractions(null);
    }

    private void cancelItemInteractions(@Nullable final ItemGestures except) {
        if (mInputRouter != null) {
            mInputRouter.resetConfirmKeyState();
            mInputRouter.resetNavRepeatState();
        }
        mExtensions.dispatchHostEvent(HostLifecycleHub.EVENT_INTERACTION_CANCELLED, except);
        if (mItemTransitions != null) mItemTransitions.cancel();
    }

    /**
     * Replaces the primary scroll listener while preserving additive scroll listeners.
     *
     * @param onScrollListener primary scroll listener, or {@code null} to clear
     */
    public void setOnScrollListener(final OnScrollListener onScrollListener) {
        mScrollListenerDispatcher.setOnScrollListener(onScrollListener);
        mAdapterViewInitializer.getChildTouchListener().requestFrameForUndispatchedScrollState();
    }

    /**
     * Registers an independent scroll listener. Repeated registration is idempotent.
     *
     * @param listener scroll listener to add
     */
    public void addOnScrollListener(final OnScrollListener listener) {
        mScrollListenerDispatcher.add(listener);
        mAdapterViewInitializer.getChildTouchListener().requestFrameForUndispatchedScrollState();
    }

    /**
     * Removes the independent registration for this listener.
     *
     * @param listener scroll listener to remove
     */
    public void removeOnScrollListener(final OnScrollListener listener) {
        mScrollListenerDispatcher.remove(listener);
    }

    @Override
    public void setOnItemSelectedListener(final OnItemSelectedListener onItemSelectedListener) {
        mOnItemSelectedListener = onItemSelectedListener;
        super.setOnItemSelectedListener(onItemSelectedListener);
    }

    @Override
    protected void onLayout(
            final boolean changed,
            final int left,
            final int top,
            final int right,
            final int bottom) {
        if (mPassive) return;
        mRequestedLayoutDuringOnLayout = false;
        final int width = right - left;
        final int height = bottom - top;
        final int reuseMode = mBoundCachePreserver.consumeOnLayoutReuseMode(changed, width, height);
        final boolean attachAnimationOnly = (reuseMode & 1) != 0;
        final boolean preservedSameSize = (reuseMode & 2) != 0;
        mFramePipeline.cancelPendingAnimationFrameForLayout();
        final int applied =
                mFramePipeline.layoutFrame(
                        left, top, right, bottom, attachAnimationOnly || preservedSameSize);
        final boolean childrenChanged = consumeChildrenChanged();
        final boolean renderOffsetChanged = mFramePipeline.consumeRenderOffsetChanged();
        final boolean decorationRedraw =
                mAdapterViewInitializer.getLayoutManager().consumeSectionDecorationRedraw();
        final boolean fullLayout = !attachAnimationOnly && !preservedSameSize;
        if (fullLayout
                || (changed && !preservedSameSize)
                || childrenChanged
                || renderOffsetChanged
                || decorationRedraw
                || mEdges.isActive()
                || (applied != 0 && needsParentRedrawOnMove(Build.VERSION.SDK_INT))) {
            invalidate();
        }
        mFocusCoordinator.afterLayout();
        final AdapterViewInitializer<Cell> initializer = mAdapterViewInitializer;
        if (!isAttachedToWindow()
                && !mFramePipeline.lastLayoutFrameAborted()
                && !mRequestedLayoutDuringOnLayout
                && !mDeferredLayoutRequested
                && initializer != null) {
            mBoundCachePreserver.recordCleanPreAttachSnapshot(
                    width,
                    height,
                    initializer.getLayoutManager(),
                    initializer.getAdapterViewManager());
        }
    }

    final void setChildrenDrawingOrderEnabledForLayout(final boolean enabled) {
        mMotionHost.setChildrenDrawingOrderEnabledForLayout(enabled);
    }

    @Override
    protected int getChildDrawingOrder(final int childCount, final int drawingPosition) {
        return mMotionHost.getChildDrawingOrder(childCount, drawingPosition);
    }

    final int[] acquireHitTestOrder(final int childCount) {
        return mMotionHost.mHitTestRouter.acquireHitTestOrder(childCount);
    }

    final void releaseHitTestOrder(@NonNull final int[] order) {
        mMotionHost.mHitTestRouter.releaseHitTestOrder(order);
    }

    @Nullable
    final View childAtOrderedIndex(final int childCount, final int childIndex) {
        return mMotionHost.mHitTestRouter.childAtOrderedIndex(childCount, childIndex);
    }

    final View childInDrawingOrder(final int childCount, final int drawingPosition) {
        return mMotionHost.mHitTestRouter.childInDrawingOrder(childCount, drawingPosition);
    }

    @Override
    protected void dispatchDraw(final Canvas canvas) {
        mMotionHost.dispatchDraw(canvas);
    }

    @Override
    protected boolean drawChild(final Canvas canvas, final View child, final long drawingTime) {
        return mMotionHost.drawChild(canvas, child, drawingTime);
    }

    final boolean isMotionCulledChild(@Nullable final View child) {
        return mMotionHost.mHitTestRouter.isMotionCulledChild(child);
    }

    @Override
    public void addChildrenForAccessibility(final ArrayList<View> children) {
        if (mPassive) return;
        final int start = children.size();
        super.addChildrenForAccessibility(children);
        mMotionHost.mHitTestRouter.removeMotionCulledViews(children, start);
    }

    @Override
    public void findViewsWithText(
            final ArrayList<View> results, final CharSequence text, final int flags) {
        if (mPassive) return;
        final int start = results.size();
        super.findViewsWithText(results, text, flags);
        mMotionHost.mHitTestRouter.removeMotionCulledViews(results, start);
    }

    @Override
    public boolean dispatchKeyEvent(final KeyEvent event) {
        return mInputRouter.dispatchKeyEvent(event);
    }

    @Override
    public boolean onKeyDown(final int keyCode, final KeyEvent event) {
        return mInputRouter.onKeyDown(keyCode, event);
    }

    @Override
    public boolean onKeyLongPress(final int keyCode, final KeyEvent event) {
        return mInputRouter.onKeyLongPress(keyCode, event);
    }

    @Override
    public boolean onKeyUp(final int keyCode, final KeyEvent event) {
        return mInputRouter.onKeyUp(keyCode, event);
    }

    final boolean navigateFromJoystick(final int keyCode, final boolean repeating) {
        return mInputRouter.navigateFromJoystick(keyCode, repeating);
    }

    final void playNavigationSound(final int direction, final boolean repeating) {
        mInputRouter.playNavigationSound(direction, repeating);
    }

    final void describeItem(final View item, final AccessibilityNodeInfo info) {
        mAccessibility.describeItem(item, info);
        mExtensions.dispatchPopulateItemAccessibility(getPositionForView(item), info);
    }

    final boolean performChoiceAction(final View item, final int action) {
        return mCheckedItems != null && mCheckedItems.action(getPositionForView(item), action);
    }

    final boolean performItemAction(final View item, final int action) {
        return mExtensions.dispatchPerformItemAccessibilityAction(getPositionForView(item), action);
    }

    final void focusItem(final int target, final int direction) {
        mFocusCoordinator.focusItem(target, direction, false, true);
    }

    final void focusItem(
            final int target,
            final int direction,
            final boolean repeating,
            final boolean allowHardJump) {
        mFocusCoordinator.focusItem(target, direction, repeating, allowHardJump);
    }

    @Override
    public void setAccessibilityDelegate(final AccessibilityDelegate delegate) {
        super.setAccessibilityDelegate(delegate);
        mHasAccessibilityDelegate = delegate != null;
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(final AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        if (mAccessibility != null) mAccessibility.describe(info);
        mExtensions.dispatchPopulateHostAccessibility(info);
    }

    @Override
    public boolean performAccessibilityAction(final int action, final Bundle arguments) {
        return mInputRouter.performAccessibilityAction(action, arguments);
    }

    final boolean canScrollInDirection(final int direction) {
        return mInputRouter.canScrollInDirection(direction);
    }

    @Override
    public boolean canScrollHorizontally(final int direction) {
        return mInputRouter.canScrollHorizontally(direction);
    }

    @Override
    public boolean canScrollVertically(final int direction) {
        return mInputRouter.canScrollVertically(direction);
    }

    final int scrollForInput(final int displacement) {
        sceneLayout().clearReveal();
        return mFramePipeline.mScrollDriver.scrollForInput(displacement, false, false);
    }

    final int scrollForInput(
            final int displacement, final boolean measurePixels, final boolean repeating) {
        return mFramePipeline.mScrollDriver.scrollForInput(displacement, measurePixels, repeating);
    }

    @Override
    public boolean dispatchHoverEvent(final MotionEvent event) {
        return mMotionHost.mHitTestRouter.dispatchHoverEvent(event);
    }

    @Override
    protected boolean dispatchGenericPointerEvent(final MotionEvent event) {
        return mMotionHost.mHitTestRouter.dispatchGenericPointerEvent(event);
    }

    @Override
    protected boolean dispatchGenericFocusedEvent(final MotionEvent event) {
        return mMotionHost.mHitTestRouter.dispatchGenericFocusedEvent(event);
    }

    @Override
    public boolean onGenericMotionEvent(final MotionEvent event) {
        return mInputRouter.onGenericMotionEvent(event);
    }

    @Override
    public boolean dispatchGenericMotionEvent(final MotionEvent event) {
        return !mPassive && super.dispatchGenericMotionEvent(event);
    }

    @Override
    public boolean dispatchTouchEvent(final MotionEvent event) {
        return mTouchCoordinator.dispatchTouchEvent(event);
    }

    final void cancelCollectionTouch(final MotionEvent source) {
        mTouchCoordinator.cancelCollectionTouch(source);
    }

    final void cancelCollectionTouchWithoutSnap(final MotionEvent source) {
        mTouchCoordinator.cancelCollectionTouchWithoutSnap(source);
    }

    final boolean isDisallowInterceptActive() {
        return mTouchCoordinator.isDisallowInterceptActive();
    }

    @Override
    public void requestDisallowInterceptTouchEvent(final boolean disallowIntercept) {
        mTouchCoordinator.requestDisallowInterceptTouchEvent(disallowIntercept);
    }

    @Override
    public boolean onTouchEvent(final MotionEvent event) {
        return mTouchCoordinator.onTouchEvent(event);
    }

    @Override
    public boolean onInterceptTouchEvent(final MotionEvent event) {
        return mTouchCoordinator.onInterceptTouchEvent(event);
    }

    boolean willConsumeClickForFocus(final View view, final int position) {
        return false;
    }

    @Override
    public void onClick(final View view) {
        mInputRouter.onClick(view);
    }

    boolean needsParentRedrawOnMove(final int sdkInt) {
        return mFramePipeline.needsParentRedrawOnMove(sdkInt);
    }

    final void invalidatePassiveScene(final boolean force, final boolean moved) {
        final boolean childrenChanged = consumeChildrenChanged();
        final boolean renderOffsetChanged = mFramePipeline.consumeRenderOffsetChanged();
        final LayoutManager<Cell> layoutManager = mAdapterViewInitializer.getLayoutManager();
        final boolean decorationRedraw = layoutManager.consumeSectionDecorationRedraw();
        final long currentBindGen =
                mAdapterViewInitializer.getAdapterViewManager().viewportBindGeneration();
        final boolean bindingsChanged = currentBindGen != mLastPassiveBindGeneration;
        mLastPassiveBindGeneration = currentBindGen;
        if (force
                || childrenChanged
                || renderOffsetChanged
                || decorationRedraw
                || bindingsChanged
                || (moved && needsParentRedrawOnMove(Build.VERSION.SDK_INT))) {
            final boolean dividerAffected =
                    childrenChanged && mAdapterViewInitializer.getCellDivider().hasDivider();
            if (!force && !decorationRedraw && !dividerAffected && !bindingsChanged) {
                invalidatePassivePositionOnly();
            } else {
                invalidate();
            }
        }
    }

    private void invalidatePassivePositionOnly() {
        final boolean previous = mPositionOnlyPassiveInvalidation;
        mPositionOnlyPassiveInvalidation = true;
        try {
            invalidate();
        } finally {
            mPositionOnlyPassiveInvalidation = previous;
        }
    }

    final void onFlingStarted(final float launchVelocityPxPerSec) {
        mFramePipeline.mTelemetry.onFlingStarted(launchVelocityPxPerSec);
    }

    final void detachViewForLayout(final View view) {
        mDetachedHost.detachViewForLayout(view, RemovalReason.SCROLL_OFF);
    }

    final void finishDetachedViews() {
        mDetachedHost.finishDetachedViews();
    }

    final void finishDetachedView(final View view) {
        mDetachedHost.finishDetachedView(view);
    }

    @Override
    public boolean addViewInAdapterView(
            final View child, final int index, final LayoutParams layoutParams) {
        return mDetachedHost.addViewInAdapterView(child, index, layoutParams);
    }

    @Override
    public void removeViewInAdapterView(final View view) {
        mDetachedHost.removeViewInAdapterView(view);
    }

    @Override
    public int getPositionForView(final View view) {
        final LayoutManager<Cell> layoutManager = mAdapterViewInitializer.getLayoutManager();
        if (layoutManager == null) return INVALID_POSITION;
        View item = view;
        while (item != null && item.getParent() != this) {
            final ViewParent parent = item.getParent();
            item = parent instanceof View ? (View) parent : null;
        }
        final int position = layoutManager.getPosition(item);
        return position == LayoutManager.INVALID_POSITION ? INVALID_POSITION : position;
    }

    @Override
    public void setOnItemLongClickListener(final OnItemLongClickListener onItemLongClickListener) {
        super.setOnItemLongClickListener(onItemLongClickListener);
        if (isLongClickable()) setLongClickable(false);
    }

    @Override
    public void onSelected(final View view) {
        mInputRouter.onSelected(view);
    }

    @Override
    public boolean onLongClick(final View view) {
        return mInputRouter.onLongClick(view);
    }

    @Override
    protected Parcelable onSaveInstanceState() {
        return mConfigAndState.onSaveInstanceState(super.onSaveInstanceState());
    }

    @Override
    protected void onRestoreInstanceState(final Parcelable parcelable) {
        super.onRestoreInstanceState(mConfigAndState.unwrapSuperState(parcelable));
        mConfigAndState.finishRestoreInstanceState(parcelable);
    }

    private LayoutManager<Cell> scrollbarLayout(final boolean vertical) {
        if (mAdapterViewInitializer == null) return null;
        final LayoutManager<Cell> layout = mAdapterViewInitializer.getLayoutManager();
        return layout != null && layout.isVerticalScroll() == vertical ? layout : null;
    }

    @Override
    protected int computeHorizontalScrollExtent() {
        final LayoutManager<Cell> layout = scrollbarLayout(false);
        return layout == null ? 0 : (int) layout.getScrollBarExtent();
    }

    @Override
    protected int computeHorizontalScrollOffset() {
        final LayoutManager<Cell> layout = scrollbarLayout(false);
        return layout == null ? 0 : (int) layout.getScrollBarOffset();
    }

    @Override
    protected int computeHorizontalScrollRange() {
        final LayoutManager<Cell> layout = scrollbarLayout(false);
        return layout == null ? 0 : (int) layout.getScrollBarRange();
    }

    @Override
    protected int computeVerticalScrollExtent() {
        final LayoutManager<Cell> layout = scrollbarLayout(true);
        return layout == null ? 0 : (int) layout.getScrollBarExtent();
    }

    @Override
    protected int computeVerticalScrollOffset() {
        final LayoutManager<Cell> layout = scrollbarLayout(true);
        return layout == null ? 0 : (int) layout.getScrollBarOffset();
    }

    @Override
    protected int computeVerticalScrollRange() {
        final LayoutManager<Cell> layout = scrollbarLayout(true);
        return layout == null ? 0 : (int) layout.getScrollBarRange();
    }

    /**
     * Reports whether the horizontal scrollbar is enabled via XML {@code android:scrollbars} or
     * {@link #setHorizontalScrollBarEnabled(boolean)}.
     *
     * @return {@code true} if the horizontal scrollbar is enabled
     */
    @Override
    public boolean isHorizontalScrollBarEnabled() {
        return super.isHorizontalScrollBarEnabled();
    }

    /**
     * Reports whether the vertical scrollbar is enabled via XML {@code android:scrollbars} or
     * {@link #setVerticalScrollBarEnabled(boolean)}.
     *
     * @return {@code true} if the vertical scrollbar is enabled
     */
    @Override
    public boolean isVerticalScrollBarEnabled() {
        return super.isVerticalScrollBarEnabled();
    }

    final void runScheduledAction(final int action) {
        switch (action) {
            case ACTION_CLEAR_JUMP_VOTE:
                mFramePipeline.mTelemetry.runClearJumpVote();
                break;
            case ACTION_SCROLL_ACCESSIBILITY:
                mFramePipeline.mTelemetry.dispatchPendingScrollAccessibilityEvent();
                break;
            case ACTION_SCHEDULE_DETACHED_CLEANUP:
                mDetachedHost.runScheduleCleanup();
                break;
            case ACTION_DETACHED_CLEANUP:
            default:
                mDetachedHost.runCleanup();
                break;
        }
    }

    final boolean superDispatchKeyEvent(final KeyEvent event) {
        return super.dispatchKeyEvent(event);
    }

    final boolean superOnKeyDown(final int keyCode, final KeyEvent event) {
        return super.onKeyDown(keyCode, event);
    }

    final boolean superOnKeyLongPress(final int keyCode, final KeyEvent event) {
        return super.onKeyLongPress(keyCode, event);
    }

    final boolean superOnKeyUp(final int keyCode, final KeyEvent event) {
        return super.onKeyUp(keyCode, event);
    }

    final boolean superOnGenericMotionEvent(final MotionEvent event) {
        return super.onGenericMotionEvent(event);
    }

    final boolean superPerformAccessibilityAction(final int action, final Bundle arguments) {
        return super.performAccessibilityAction(action, arguments);
    }

    final void superSetFocusable(final boolean focusable) {
        super.setFocusable(focusable);
    }

    final void superSetFocusable(final int focusable) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) super.setFocusable(focusable);
    }

    final void superSetFocusableInTouchMode(final boolean focusable) {
        super.setFocusableInTouchMode(focusable);
    }

    final void superRequestChildFocus(final View child, final View focused) {
        super.requestChildFocus(child, focused);
    }

    final void superClearChildFocus(final View child) {
        super.clearChildFocus(child);
    }

    final void superAddFocusables(
            final ArrayList<View> views, final int direction, final int focusableMode) {
        super.addFocusables(views, direction, focusableMode);
    }

    final boolean superOnRequestFocusInDescendants(final int direction, final Rect previous) {
        return super.onRequestFocusInDescendants(direction, previous);
    }

    final boolean superRequestFocus(final int direction, final Rect previous) {
        return super.requestFocus(direction, previous);
    }

    final boolean superRestoreDefaultFocus() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? super.restoreDefaultFocus()
                : super.requestFocus();
    }

    final void superDispatchDraw(final Canvas canvas) {
        super.dispatchDraw(canvas);
    }

    final boolean superDrawChild(final Canvas canvas, final View child, final long drawingTime) {
        return super.drawChild(canvas, child, drawingTime);
    }

    final boolean superDispatchTouchEvent(final MotionEvent event) {
        return super.dispatchTouchEvent(event);
    }

    final boolean superOnInterceptTouchEvent(final MotionEvent event) {
        return super.onInterceptTouchEvent(event);
    }

    final void superRequestDisallowInterceptTouchEvent(final boolean disallowIntercept) {
        super.requestDisallowInterceptTouchEvent(disallowIntercept);
    }

    final boolean superDispatchHoverEvent(final MotionEvent event) {
        return super.dispatchHoverEvent(event);
    }

    final boolean superDispatchGenericPointerEvent(final MotionEvent event) {
        return super.dispatchGenericPointerEvent(event);
    }

    final boolean superDispatchGenericFocusedEvent(final MotionEvent event) {
        return super.dispatchGenericFocusedEvent(event);
    }

    final boolean isChildrenDrawingOrderEnabledInternal() {
        return isChildrenDrawingOrderEnabled();
    }

    final void setChildrenDrawingOrderEnabledInternal(final boolean enabled) {
        setChildrenDrawingOrderEnabled(enabled);
    }

    final boolean awakenScrollBarsInternal() {
        return awakenScrollBars();
    }

    final void detachViewFromParentInternal(final View view) {
        detachViewFromParent(view);
    }

    final void attachViewToParentInternal(
            final View child, final int index, final LayoutParams params) {
        attachViewToParent(child, index, params);
    }

    final boolean addViewInLayoutInternal(
            final View child, final int index, final LayoutParams params, final boolean prevent) {
        return addViewInLayout(child, index, params, prevent);
    }

    final void removeViewInLayoutInternal(final View view) {
        removeViewInLayout(view);
    }

    final LayoutParams generateDefaultLayoutParamsInternal() {
        return generateDefaultLayoutParams();
    }

    @Nullable
    static AbstractAdapterView<?, ?> asAdapterViewFromView(@Nullable final View view) {
        return view instanceof AbstractAdapterView ? (AbstractAdapterView<?, ?>) view : null;
    }

    @Nullable
    static AbstractAdapterView<?, ?> asAdapterViewFromParent(@Nullable final ViewParent parent) {
        return parent instanceof AbstractAdapterView ? (AbstractAdapterView<?, ?>) parent : null;
    }

    final ArrayList<View> detachedViewsForTest() {
        return mDetachedHost.detachedViewsForTest();
    }

    final boolean isAnimationFrameRequestedForTest() {
        return mFramePipeline.isAnimationFrameRequested();
    }

    final boolean wasMovingForWorkloadHintForTest() {
        return mFramePipeline.mTelemetry.wasMovingForWorkloadHint();
    }

    private static final class AdapterDataSetObserver extends ItemUpdateObserver {
        private final AbstractAdapterView<?, ?> mView;

        AdapterDataSetObserver(final AbstractAdapterView<?, ?> view) {
            mView = view;
        }

        @Override
        void onItemsUpdated(final AdapterUpdate update) {
            mView.onAdapterItemsUpdated(update);
        }

        @Override
        public void onChanged() {
            mView.onAdapterDataSetChanged();
        }

        @Override
        public void onInvalidated() {
            mView.onAdapterDataSetChanged();
        }
    }

    private static final class ScheduledAction implements Runnable {
        private final AbstractAdapterView<?, ?> mView;
        private final int mAction;

        ScheduledAction(final AbstractAdapterView<?, ?> view, final int action) {
            mView = view;
            mAction = action;
        }

        @Override
        public void run() {
            mView.runScheduledAction(mAction);
        }
    }

    private static final class HostCallbacks extends DataSetObserver
            implements VsyncFrameScheduler.FrameListener,
                    FlingLayerCache.Host,
                    ViewportObservers.Source {
        private final AbstractAdapterView<?, ?> mView;

        HostCallbacks(final AbstractAdapterView<?, ?> view) {
            mView = view;
        }

        @Override
        public void onVsyncFrame(
                final long presentationTimeNanos,
                final long frameTimeNanos,
                final long deadlineNanos) {
            mView.mFramePipeline.onVsyncAnimationFrame(
                    presentationTimeNanos, frameTimeNanos, deadlineNanos);
        }

        @Override
        public void onChanged() {
            mView.mBoundCachePreserver.onCachedDataSetInvalidated();
        }

        @Override
        public void onInvalidated() {
            mView.mBoundCachePreserver.onCachedDataSetInvalidated();
        }

        @Override
        public void invalidateHost() {
            mView.invalidate();
        }

        @Override
        public void postDeferredDiscard(final Runnable action) {
            mView.post(action);
        }

        @Override
        public void removeDeferredDiscard(final Runnable action) {
            mView.removeCallbacks(action);
        }

        @Override
        public ViewportState getViewportState() {
            return mView.getViewportState();
        }
    }
}
