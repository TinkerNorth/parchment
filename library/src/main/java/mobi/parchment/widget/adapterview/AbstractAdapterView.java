// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.database.DataSetObserver;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcelable;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.AbsSavedState;
import android.view.Display;
import android.view.FocusFinder;
import android.view.HapticFeedbackConstants;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SoundEffectConstants;
import android.view.View;
import android.view.View.OnClickListener;
import android.view.View.OnLongClickListener;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewParent;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.LayoutAnimationController;
import android.widget.Adapter;
import android.widget.ListAdapter;
import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import java.util.ArrayList;
import java.util.Objects;
import mobi.parchment.R;
import mobi.parchment.widget.adapterview.listview.ListView;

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

    private static final int NO_ITEMS = 0;
    private static final int FIRST_ADAPTER_POSITION = 0;
    private static final int LEGACY_NOT_FOCUSABLE = 0;
    private static final String CHECKED_IDS_REQUIRED = "Checked IDs must be supplied.";

    private OnItemSelectedListener mOnItemSelectedListener;
    private ADAPTER mAdapter;
    private ShelfStateStore.Binding mShelfBinding;
    private ListTabFocus mTabFocus;
    private TabReveal mTabReveal;
    private FocusKeylineController mFocusKeyline;
    private ShelfStateStore.Binding mInstallingShelfBinding;
    private ADAPTER mInstallingShelfAdapter;
    private boolean mPreserveShelfScrap;
    private int mDeferredLayoutDepth;
    private boolean mDeferredLayoutRequested;
    AdapterViewInitializer<Cell> mAdapterViewInitializer;

    private final HostCallbacks mHostCallbacks = new HostCallbacks(this);
    private final VsyncFrameScheduler mVsyncScheduler = new VsyncFrameScheduler(mHostCallbacks);
    private ViewportObservers mViewportObservers;
    private ViewportState mViewportState = ViewportState.EMPTY;
    private ScrollItemState mItemState = ScrollItemState.EMPTY;
    private int mLastSettledItem = INVALID_POSITION;
    private boolean mHasScrollLayout;
    private final ScrollListenerDispatcher mScrollListenerDispatcher =
            new ScrollListenerDispatcher();
    private boolean mAnimationFrameRequested;
    private boolean mAttachAnimationLayoutOnly;
    private boolean mCleanPreAttachLayout;
    private boolean mInSetLayoutParams;
    private boolean mRequestedLayoutDuringOnLayout;
    private boolean mLastLayoutFrameAborted;
    private int mPreAttachBindingGen;
    private int mPreAttachWidth;
    private int mPreAttachHeight;
    private int mPreAttachPaddingLeft;
    private int mPreAttachPaddingTop;
    private int mPreAttachPaddingRight;
    private int mPreAttachPaddingBottom;
    private int mPreAttachLayoutDirection;
    private float mPreAttachFontScale;
    private int mPreAttachDensityDpi;
    private int mPreAttachUiMode;
    private boolean mInMeasurePass;
    private boolean mRetainedInParentBoundCache;
    private boolean mPreservedInParentBoundCache;
    private boolean mPreservedReattachLayoutOnly;
    private Adapter mCachedBoundAdapter;
    private ShelfStateStore.Binding mCachedBoundShelfBinding;
    private int mCachedBoundAdapterCount;
    private boolean mCachedBoundHasStableIds;
    private int mCachedBoundEntryCount;
    private int[] mCachedBoundPositions;
    private int[] mCachedBoundViewTypes;
    private long[] mCachedBoundStableIds;
    private int mCachedBoundWidth;
    private int mCachedBoundHeight;
    private int mCachedBoundPaddingLeft;
    private int mCachedBoundPaddingTop;
    private int mCachedBoundPaddingRight;
    private int mCachedBoundPaddingBottom;
    private int mCachedBoundLayoutDirection;
    private float mCachedBoundFontScale;
    private int mCachedBoundDensityDpi;
    private int mCachedBoundUiMode;
    private Adapter mCachedObservedAdapter;
    private boolean mCachedDataSetDirty;
    private boolean mHasActiveVsyncFrame;
    private long mActivePresentationTimeNanos;
    private long mActiveFrameTimeNanos;
    private long mActiveDeadlineNanos;
    private boolean mHasPendingVsyncFrame;
    private long mPendingVsyncPresentationNanos;
    private long mPendingVsyncFrameTimeNanos;
    private long mPendingVsyncDeadlineNanos;
    private long mCurrentFrameTimeNanos;
    private long mCurrentDeadlineNanos;
    private long mCurrentPhysicsTimeNanos;
    private int mLastPhysicalFrameDisplacement;
    private boolean mInLayoutFrame;
    private boolean mWorkingRangeSpecDirtyInLayout;
    private boolean mPointerDown;
    private boolean mPendingProgrammaticJumpVote;
    private static final int ACTION_CLEAR_JUMP_VOTE = 0;
    private static final int ACTION_SCROLL_ACCESSIBILITY = 1;
    private static final int ACTION_SCHEDULE_DETACHED_CLEANUP = 2;
    private static final int ACTION_DETACHED_CLEANUP = 3;
    private final Runnable mClearProgrammaticJumpVoteRunnable =
            new ScheduledAction(this, ACTION_CLEAR_JUMP_VOTE);
    private float mSubpixelOffset;
    private float mDragPredictionOffset;
    private float mStagedDragPredictionOffset;
    private boolean mRenderOffsetChanged;
    private boolean mTouchPredictionEnabled;
    private TouchPredictionController mTouchPredictionController;
    private boolean mFlingLayerCachingEnabled;
    private FlingLayerCache mFlingLayerCache;
    private View mOffsettingChild;
    private boolean mPositionOnlyPassiveInvalidation;
    private long mLastPassiveBindGeneration;
    private final Rect mPassiveSceneClipScratch = new Rect();
    private boolean mDisallowInterceptThisGesture;
    private boolean mChildDisallowsIntercept;
    private boolean mMultiPointerThisGesture;
    private boolean mUnbufferedRequestedThisGesture;
    private boolean mHasCoalescedDragPending;
    private boolean mFlushingCoalescedDrag;
    private float mLastTouchCrossAxisPx;
    private boolean mHasLastTouchCrossAxis;
    private FrameRateController mFrameRateController;
    private int mCachedRefreshDisplayId = -1;
    private int mCachedRefreshModeId = -1;
    private long mCachedDisplayFrameIntervalNanos;
    private ThermalGovernor mThermalGovernor;
    private ThermalGovernor.Tier mLastAppliedThermalTier = ThermalGovernor.Tier.NOMINAL;
    private int mConfiguredPrefetchCount;
    private int mEffectivePrefetchCount;
    private AdjacentPrefetch mPrefetch;
    private WorkingRangeSpec mWorkingRangeSpec = WorkingRangeSpec.DEFAULT;
    private final WorkingRangeTracker mWorkingRangeTracker = new WorkingRangeTracker();
    private ScrollTrajectoryPredictor mTrajectoryPredictor;
    private final int[] mVisibleRangeScratch = new int[2];
    private final int[] mLandingRangeScratch = new int[2];
    private static final int[] EMPTY_INT_ARRAY = new int[0];
    private static final float[] EMPTY_FLOAT_ARRAY = new float[0];
    private static final boolean[] EMPTY_BOOLEAN_ARRAY = new boolean[0];

    private ItemGestures mItemGestures;
    private CardDeckTouchController mCardDeckController;
    private GridPinchZoomController mPinchZoomController;
    private DragRangeSelectController mDragRangeSelectController;
    @Nullable private HapticDetentConfig mHapticDetentConfig;
    @Nullable private HapticDetentController mHapticDetentController;
    private int mLastHapticSnapItem = INVALID_POSITION;
    private long mLastHapticScrollNanos;
    private ItemMotionPolicy mItemMotionPolicy;
    private ParallaxMotionPreference mItemMotionPreference;
    private View mLastSkippedPinnedHeading;
    private boolean mHasAppliedItemMotion;
    private final MotionTransform3D mMotionScratch = new MotionTransform3D();
    private int[] mMotionDrawOrder = EMPTY_INT_ARRAY;
    private float[] mMotionZBuffer = EMPTY_FLOAT_ARRAY;
    private float[] mMotionDimBuffer = EMPTY_FLOAT_ARRAY;
    private float[] mMotionSpecularBuffer = EMPTY_FLOAT_ARRAY;
    private boolean[] mMotionCulledBuffer = EMPTY_BOOLEAN_ARRAY;
    private int mMotionChildCount;
    private boolean mLayoutWantsDrawingOrder;
    private boolean mHasMotionDrawOrder;
    private boolean mHasMotionOverlay;
    private boolean mHasMotionCulling;
    private Paint mMotionOverlayPaint;
    private PorterDuffXfermode mMotionSrcAtopMode;
    private LinearGradient mMotionSpecularShader;
    private final Matrix mMotionSpecularMatrix = new Matrix();
    private Outline mMotionOutlineScratch;
    private final Rect mMotionOutlineRect = new Rect();
    private final Rect mMotionClipRectScratch = new Rect();
    private final Rect mMotionCanvasClipScratch = new Rect();
    private final RectF mMotionLayerBoundsScratch = new RectF();
    private int[] mHitTestOrderBuffer = EMPTY_INT_ARRAY;
    private float[] mHitTestZBuffer = EMPTY_FLOAT_ARRAY;
    private int mHitTestOrderDepth;
    private final Matrix mMotionInverseMatrixScratch = new Matrix();
    private final float[] mMotionPointScratch = new float[2];
    private View mMotionTouchTarget;
    private boolean mMotionTouchActive;
    private boolean mSuperTouchActive;
    private View mMotionHoverTarget;
    private boolean mSuperHoverActive;
    private boolean mHasPendingDataSetChange;
    private int mLastLaidOutAdapterCount = INVALID_POSITION;
    private SceneHost mSceneHost;
    private CheckedItems mCheckedItems;
    private OnCheckedItemsChangedListener mCheckedListener;
    @Nullable private ArrayList<OnCheckedItemsChangedListener> mCheckedListeners;
    private int mClickModifiers;
    boolean mPassive;
    private boolean mDiscardTouchUntilDown;
    private ItemTransitions mItemTransitions;
    private CollectionNavigation mNavigation;
    private CollectionAccessibility mAccessibility;
    private NestedDrag mNestedDrag;
    private GenericScrollInput mGenericScroll;
    private CollectionEdges mEdges;
    private boolean mKeyboardFocusable;
    private boolean mAutomaticFocus;
    private boolean mTouchFocusable;
    private static final long SCROLL_ACCESSIBILITY_EVENT_INTERVAL_MS = 100L;
    private static final long NO_SCROLL_ACCESSIBILITY_EVENT = -1L;
    private static final long DPAD_REPEAT_MIN_INTERVAL_MS = 90L;
    static final long WORKLOAD_HINT_COOLDOWN_NANOS = 250_000_000L;
    static final long POST_IDLE_REST_NANOS = 100_000_000L;
    private final Rect mFocusRectScratch = new Rect();
    private int mConfirmKeyCode = KeyEvent.KEYCODE_UNKNOWN;
    private boolean mConfirmLongPressed;
    private View mConfirmTargetRow;
    private long mLastNavRepeatEventTimeMs = -1L;
    private int mLastNavRepeatKeyCode = KeyEvent.KEYCODE_UNKNOWN;
    private boolean mAnchoringHostFocus;
    private WorkloadHintSink mWorkloadHintSink;
    private boolean mGpuWorkloadHintsEnabled;
    private boolean mHasLastWorkloadHint;
    private long mLastWorkloadHintNanos;
    private boolean mHasLastMotionEnd;
    private long mLastMotionEndNanos;
    private boolean mWasMovingForWorkloadHint;
    private AccessibilityManager mAccessibilityManager;
    private AccessibilityDelegate mAccessibilityDelegate;
    private boolean mHasAccessibilityDelegate;
    private long mLastScrollAccessibilityEventTime = NO_SCROLL_ACCESSIBILITY_EVENT;
    private boolean mScrollAccessibilityEventPending;
    private final Runnable mScrollAccessibilityRunnable =
            new ScheduledAction(this, ACTION_SCROLL_ACCESSIBILITY);
    private boolean mScrollBarAwakenedThisFrame;
    private boolean mDispatchingTouch;
    private boolean mGestureObserved;
    private boolean mGestureConsumed;
    private boolean mHandledOwnTouch;
    private boolean mChildrenChanged;
    private final ArrayList<View> mDetachedViews = new ArrayList<>();
    private boolean mDetachedCleanupPosted;
    private final Runnable mDetachedCleanupScheduleRunnable =
            new ScheduledAction(this, ACTION_SCHEDULE_DETACHED_CLEANUP);
    private final Runnable mDetachedCleanupRunnable =
            new ScheduledAction(this, ACTION_DETACHED_CLEANUP);

    private final ItemUpdateObserver mDataSetObserver = new AdapterDataSetObserver(this);

    /**
     * Creates a collection view.
     *
     * @param context view context
     */
    public AbstractAdapterView(Context context) {
        super(context);
        initialize(context, null, 0);
    }

    /**
     * Creates a collection view from XML attributes.
     *
     * @param context view context
     * @param attributeSet XML attribute set, or {@code null}
     */
    public AbstractAdapterView(Context context, AttributeSet attributeSet) {
        super(context, attributeSet);
        initialize(context, attributeSet, 0);
    }

    /**
     * Creates a collection view with a default style attribute.
     *
     * @param context view context
     * @param attributeSet XML attribute set, or {@code null}
     * @param defStyle default style attribute resource ID
     */
    public AbstractAdapterView(Context context, AttributeSet attributeSet, int defStyle) {
        super(context, attributeSet, defStyle);
        initialize(context, attributeSet, defStyle);
    }

    private void initialize(
            final Context context, final AttributeSet attributeSet, final int defStyle) {
        mAccessibilityManager =
                (AccessibilityManager) context.getSystemService(Context.ACCESSIBILITY_SERVICE);
        mFrameRateController = FrameRateController.create(this);
        mThermalGovernor = ThermalGovernor.create(context);
        final ViewConfiguration viewConfiguration = ViewConfiguration.get(context);
        final float density = context.getResources().getDisplayMetrics().density;
        mTrajectoryPredictor =
                new ScrollTrajectoryPredictor(
                        ScrollTrajectoryPredictor.defaultHysteresisThresholdPx(
                                viewConfiguration.getScaledTouchSlop(), density));
        mTouchPredictionController = new TouchPredictionController(context);
        mAdapterViewInitializer = getAdapterViewInitializer(context, attributeSet);
        final LayoutManager<Cell> layout = mAdapterViewInitializer.getLayoutManager();
        mNavigation = new CollectionNavigation(this, layout);
        mAccessibility = new CollectionAccessibility(this, layout);
        mEdges = new CollectionEdges(this, layout.isVerticalScroll(), null);
        mNestedDrag = new NestedDrag(this, layout.isVerticalScroll());
        mGenericScroll = new GenericScrollInput(this, layout.isVerticalScroll());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) CollectionScrollCapture.install(this);
        mAdapterViewInitializer.getChildTouchListener().setNestedDrag(mNestedDrag);
        mAdapterViewInitializer.getAdapterViewManager().setDetachedHost(this);
        final TypedArray input =
                context.obtainStyledAttributes(
                        attributeSet, R.styleable.AbstractAdapterView, defStyle, 0);
        try {
            if (!input.hasValue(R.styleable.AbstractAdapterView_android_descendantFocusability)
                    && getDescendantFocusability() == FOCUS_BEFORE_DESCENDANTS) {
                setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
            }
            mKeyboardFocusable =
                    input.getBoolean(R.styleable.AbstractAdapterView_android_focusable, true);
            mAutomaticFocus =
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                            && input.getInt(
                                            R.styleable.AbstractAdapterView_android_focusable,
                                            FOCUSABLE)
                                    == FOCUSABLE_AUTO;
            if (input.getBoolean(
                    R.styleable.AbstractAdapterView_parchment_alignCircularItems, false))
                layout.alignCircularItems();
            layout.initializeCellOrder(
                    input.getBoolean(
                            R.styleable.AbstractAdapterView_parchment_reverseLayout, false),
                    input.getBoolean(
                            R.styleable.AbstractAdapterView_parchment_useLogicalDirection, false),
                    input.getBoolean(
                            R.styleable.AbstractAdapterView_parchment_stackFromEnd, false));
            mTouchFocusable = isFocusableInTouchMode();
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
            mAttachAnimationLayoutOnly = false;
            mPreservedReattachLayoutOnly = false;
            mCleanPreAttachLayout = false;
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
        return mPreservedInParentBoundCache;
    }

    static void enterParentBoundCache(final View view) {
        if (view == null || !view.isAttachedToWindow()) {
            return;
        }
        if (view instanceof AbstractAdapterView) {
            final AbstractAdapterView<?, ?> nested = (AbstractAdapterView<?, ?>) view;
            if (nested.canEnterParentBoundCache()) {
                nested.mRetainedInParentBoundCache = true;
            }
            return;
        }
        if (view instanceof ViewGroup) {
            final ViewGroup group = (ViewGroup) view;
            final int childCount = group.getChildCount();
            for (int index = 0; index < childCount; index++) {
                enterParentBoundCache(group.getChildAt(index));
            }
        }
    }

    static void clearRetainedInParentBoundCache(final View view) {
        if (view == null) {
            return;
        }
        if (view instanceof AbstractAdapterView) {
            ((AbstractAdapterView<?, ?>) view).mRetainedInParentBoundCache = false;
            return;
        }
        if (view instanceof ViewGroup) {
            final ViewGroup group = (ViewGroup) view;
            final int childCount = group.getChildCount();
            for (int index = 0; index < childCount; index++) {
                clearRetainedInParentBoundCache(group.getChildAt(index));
            }
        }
    }

    static void teardownParentBoundCache(final View view) {
        if (view == null) {
            return;
        }
        if (view instanceof AbstractAdapterView) {
            ((AbstractAdapterView<?, ?>) view).teardownPreservedParentBoundCache();
            return;
        }
        if (view instanceof ViewGroup) {
            final ViewGroup group = (ViewGroup) view;
            final int childCount = group.getChildCount();
            for (int index = 0; index < childCount; index++) {
                teardownParentBoundCache(group.getChildAt(index));
            }
        }
    }

    final int prepareForParentReattach() {
        if (!mPreservedInParentBoundCache) {
            return sceneLayout().isDetached()
                    ? LayoutManager.REATTACH_REBUILD
                    : LayoutManager.REATTACH_NONE;
        }
        if (validateParentBoundCacheSnapshot()) {
            return LayoutManager.REATTACH_PRESERVED;
        }
        teardownPreservedParentBoundCache();
        return LayoutManager.REATTACH_REBUILD;
    }

    private boolean canEnterParentBoundCache() {
        final AdapterViewInitializer<Cell> initializer = mAdapterViewInitializer;
        if (mPassive
                || mAdapter == null
                || mCheckedItems != null
                || initializer == null
                || isLayoutRequested()
                || hasChildLayoutRequested()) {
            return false;
        }
        final LayoutManager<Cell> layoutManager = initializer.getLayoutManager();
        final AdapterViewManager manager = initializer.getAdapterViewManager();
        return layoutManager != null
                && manager != null
                && layoutManager.usesStandardCellLayout()
                && layoutManager.hasDrawnCells()
                && !layoutManager.isDetached()
                && layoutManager.hasExactBreadth()
                && !layoutManager.hasPendingJump()
                && !layoutManager.hasPendingReveal()
                && !layoutManager.hasPendingShelfRestore()
                && manager.canPreserveDrawnChildrenInParentCache();
    }

    private boolean captureParentBoundCacheSnapshot(
            final LayoutManager<Cell> layoutManager, final AdapterViewManager manager) {
        final Adapter adapter = mAdapter;
        if (adapter == null || !canEnterParentBoundCache()) {
            return false;
        }
        final int adapterCount = adapter.getCount();
        final boolean hasStableIds = adapter.hasStableIds();
        final int viewportCount = manager.viewportCount();
        final int boundCount = manager.boundCount();
        final int totalCount = viewportCount + boundCount;
        if (totalCount > 0) {
            int[] positions = mCachedBoundPositions;
            int[] viewTypes = mCachedBoundViewTypes;
            long[] stableIds = mCachedBoundStableIds;
            if (positions == null
                    || positions.length < totalCount
                    || viewTypes == null
                    || viewTypes.length < totalCount
                    || stableIds == null
                    || stableIds.length < totalCount) {
                positions = new int[totalCount];
                viewTypes = new int[totalCount];
                stableIds = new long[totalCount];
                mCachedBoundPositions = positions;
                mCachedBoundViewTypes = viewTypes;
                mCachedBoundStableIds = stableIds;
            }
            int writeIndex = 0;
            for (int index = 0; index < viewportCount; index++) {
                final int position = manager.viewportPositionAt(index);
                if (position < 0
                        || position >= adapterCount
                        || manager.viewportHasStableIdAt(index) != hasStableIds) {
                    return false;
                }
                positions[writeIndex] = position;
                viewTypes[writeIndex] = manager.viewportViewTypeAt(index);
                stableIds[writeIndex] = hasStableIds ? manager.viewportStableIdAt(index) : 0L;
                writeIndex++;
            }
            for (int index = 0; index < boundCount; index++) {
                final int position = manager.boundPositionAt(index);
                if (position < 0
                        || position >= adapterCount
                        || manager.boundHasStableIdAt(index) != hasStableIds) {
                    return false;
                }
                positions[writeIndex] = position;
                viewTypes[writeIndex] = manager.boundViewTypeAt(index);
                stableIds[writeIndex] = hasStableIds ? manager.boundStableIdAt(index) : 0L;
                writeIndex++;
            }
        }
        final Resources resources = getResources();
        final Configuration config = resources == null ? null : resources.getConfiguration();
        mCachedBoundAdapter = adapter;
        mCachedBoundShelfBinding = mShelfBinding;
        mCachedBoundAdapterCount = adapterCount;
        mCachedBoundHasStableIds = hasStableIds;
        mCachedBoundEntryCount = totalCount;
        mCachedBoundWidth = getWidth();
        mCachedBoundHeight = getHeight();
        mCachedBoundPaddingLeft = getPaddingLeft();
        mCachedBoundPaddingTop = getPaddingTop();
        mCachedBoundPaddingRight = getPaddingRight();
        mCachedBoundPaddingBottom = getPaddingBottom();
        mCachedBoundLayoutDirection = getLayoutDirection();
        mCachedBoundFontScale = config == null ? 0f : config.fontScale;
        mCachedBoundDensityDpi = config == null ? 0 : config.densityDpi;
        mCachedBoundUiMode = config == null ? 0 : config.uiMode;
        mCachedDataSetDirty = false;
        unregisterCachedDataSetObserver();
        adapter.registerDataSetObserver(mHostCallbacks);
        mCachedObservedAdapter = adapter;
        return layoutManager.hasDrawnCells();
    }

    private boolean matchesCachedBoundEnvironment() {
        if (getLayoutDirection() != mCachedBoundLayoutDirection) {
            return false;
        }
        final Resources resources = getResources();
        final Configuration config = resources == null ? null : resources.getConfiguration();
        final float fontScale = config == null ? 0f : config.fontScale;
        final int densityDpi = config == null ? 0 : config.densityDpi;
        final int uiMode = config == null ? 0 : config.uiMode;
        return Float.compare(fontScale, mCachedBoundFontScale) == 0
                && densityDpi == mCachedBoundDensityDpi
                && uiMode == mCachedBoundUiMode;
    }

    private boolean matchesPreAttachEnvironment() {
        if (getLayoutDirection() != mPreAttachLayoutDirection) {
            return false;
        }
        final Resources resources = getResources();
        final Configuration config = resources == null ? null : resources.getConfiguration();
        final float fontScale = config == null ? 0f : config.fontScale;
        final int densityDpi = config == null ? 0 : config.densityDpi;
        final int uiMode = config == null ? 0 : config.uiMode;
        return Float.compare(fontScale, mPreAttachFontScale) == 0
                && densityDpi == mPreAttachDensityDpi
                && uiMode == mPreAttachUiMode;
    }

    private boolean validateParentBoundCacheSnapshot() {
        final Adapter adapter = mAdapter;
        if (!mPreservedInParentBoundCache
                || mCachedDataSetDirty
                || isLayoutRequested()
                || hasChildLayoutRequested()
                || !matchesCachedBoundEnvironment()
                || adapter == null
                || adapter != mCachedBoundAdapter
                || mCheckedItems != null
                || mShelfBinding != mCachedBoundShelfBinding) {
            return false;
        }
        final ShelfStateStore.Binding binding = mShelfBinding;
        if (binding != null && !binding.hasMatchingPreparedState()) {
            return false;
        }
        final int count = adapter.getCount();
        if (count != mCachedBoundAdapterCount
                || adapter.hasStableIds() != mCachedBoundHasStableIds) {
            return false;
        }
        final int entryCount = mCachedBoundEntryCount;
        if (entryCount > 0) {
            final int[] positions = mCachedBoundPositions;
            final int[] viewTypes = mCachedBoundViewTypes;
            final long[] stableIds = mCachedBoundStableIds;
            if (positions == null
                    || positions.length < entryCount
                    || viewTypes == null
                    || viewTypes.length < entryCount
                    || stableIds == null
                    || stableIds.length < entryCount) {
                return false;
            }
            for (int index = 0; index < entryCount; index++) {
                final int position = positions[index];
                if (position < 0 || position >= count) {
                    return false;
                }
                if (adapter.getItemViewType(position) != viewTypes[index]) {
                    return false;
                }
                if (mCachedBoundHasStableIds && adapter.getItemId(position) != stableIds[index]) {
                    return false;
                }
            }
        }
        return true;
    }

    final void onCachedDataSetInvalidated() {
        mCachedDataSetDirty = true;
        unregisterCachedDataSetObserver();
    }

    private void unregisterCachedDataSetObserver() {
        final Adapter observed = mCachedObservedAdapter;
        mCachedObservedAdapter = null;
        if (observed != null) {
            observed.unregisterDataSetObserver(mHostCallbacks);
        }
    }

    private void clearParentBoundCacheState() {
        unregisterCachedDataSetObserver();
        mRetainedInParentBoundCache = false;
        mPreservedInParentBoundCache = false;
        mPreservedReattachLayoutOnly = false;
        mCachedBoundAdapter = null;
        mCachedBoundShelfBinding = null;
        mCachedBoundAdapterCount = 0;
        mCachedBoundHasStableIds = false;
        mCachedBoundEntryCount = 0;
        mCachedDataSetDirty = false;
    }

    private void teardownPreservedParentBoundCache() {
        final boolean wasPreserved = mPreservedInParentBoundCache;
        clearParentBoundCacheState();
        final AdapterViewInitializer<Cell> initializer = mAdapterViewInitializer;
        if (wasPreserved && !isAttachedToWindow() && initializer != null) {
            final LayoutManager<Cell> layoutManager = initializer.getLayoutManager();
            if (layoutManager != null) {
                layoutManager.destroy();
            }
            finishDetachedViews();
            cancelPendingDetachedCleanup();
        }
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
        mAttachAnimationLayoutOnly = false;
        mPreservedReattachLayoutOnly = false;
        if (!mInSetLayoutParams || isAttachedToWindow()) {
            mCleanPreAttachLayout = false;
        }
        super.requestLayout();
    }

    final boolean isInCollectionLayoutPass() {
        return mAdapterViewInitializer != null
                && mAdapterViewInitializer.getAdapterViewManager().isInLayoutPass();
    }

    @Override
    public boolean isLayoutRequested() {
        if (mDeferredLayoutRequested || super.isLayoutRequested()) return true;
        final RowMeasurement rows =
                mAdapterViewInitializer == null
                        ? null
                        : AdapterViewManager.rows(mAdapterViewInitializer.getAdapterViewManager());
        return rows != null && rows.coalesceLayoutRequest();
    }

    /**
     * Aligns the actual keyboard-focused descendant on the padded scroll axis. Null clears the
     * line.
     *
     * @param alignment reading-line alignment for focused descendants, or {@code null} to disable
     */
    public void setFocusAlignment(final SnapAlignment alignment) {
        if (mTabReveal != null) mTabReveal.cancel();
        if (mFocusKeyline != null) mFocusKeyline.cancel();
        mFocusKeyline = alignment == null ? null : new NativeFocusKeyline(alignment);
        if (mFocusKeyline != null) mFocusKeyline.request(this);
    }

    private static final class NativeFocusKeyline extends FocusKeylineController {
        NativeFocusKeyline(final SnapAlignment alignment) {
            super(alignment);
        }

        @Override
        protected int distance(final ViewGroup host, final View focused) {
            final AbstractAdapterView<?, ?> view = (AbstractAdapterView<?, ?>) host;
            if (view.mPassive
                    || view.getScrollItemState().getScrollState() != ScrollState.idle
                    || view.mAdapterViewInitializer.getChildTouchListener().isAFingerDown())
                return 0;
            final LayoutManager<?> layout = view.sceneLayout();
            return distance(host, focused, layout.isVerticalScroll(), layout.logicalRtl());
        }

        @Override
        protected void scroll(final ViewGroup host, final int distance) {
            // A shelf arranged before its parent attaches already has committed child bounds.
            // Android resets isLaidOut on attachment, even when those bounds are still in use.
            ((AbstractAdapterView<?, ?>) host).moveViewportByPixels(distance);
        }
    }

    final void restoreShelfFocus() {
        sceneLayout().restoreShelfFocus();
    }

    final StableLayoutManagerState captureShelfState() {
        return sceneLayout().captureShelfState();
    }

    final void restoreShelfState(final StableLayoutManagerState state, final boolean restoreFocus) {
        cancelForGridReflow();
        sceneLayout().restoreShelfState(state, restoreFocus);
    }

    final boolean canRestoreShelfFocus() {
        if (mShelfBinding == null || !mShelfBinding.store().ownsFocus(this)) return false;
        return hasFocus() || getRootView().findFocus() == null;
    }

    @Override
    public void requestChildFocus(final View child, final View focused) {
        if (mTabReveal != null) mTabReveal.focused(focused);
        super.requestChildFocus(child, focused);
        if (mFocusKeyline != null && focused != null && focused.isFocused())
            mFocusKeyline.request(this);
        if (mItemMotionPolicy instanceof SpatialMotionPolicy
                && !mInLayoutFrame
                && mAdapterViewInitializer != null) {
            applyItemMotionPolicyIfNeeded();
            invalidate();
        }
        if (!mInLayoutFrame
                && !isInTouchMode()
                && focused != null
                && focused.isFocused()
                && mAdapterViewInitializer != null) {
            final LayoutManager<Cell> carouselLayout = sceneLayout();
            if (carouselLayout instanceof MaskedCarouselLayout) {
                final MaskedCarouselLayout carousel = (MaskedCarouselLayout) carouselLayout;
                final int pos = carousel.getPosition(child);
                if (pos != LayoutManager.INVALID_POSITION
                        && carousel.isNonFocalPreview(child, pos)) {
                    carouselLayout.selectPosition(pos);
                    if (!smoothScrollToPosition(pos, null)) {
                        final int delta =
                                carousel.focusScrollDistance(pos, child, View.FOCUS_FORWARD);
                        if (delta != 0) {
                            scrollForInput(delta, false, false);
                        }
                    }
                }
            }
        }
        final ShelfStateStore.Binding binding = mShelfBinding;
        if (binding == null || focused == null || !focused.isFocused()) return;
        final LayoutManager<Cell> layout = sceneLayout();
        if (layout.getPosition(child) == LayoutManager.INVALID_POSITION) return;
        binding.store().focused(this);
        if (binding.store().ownsFocus(this)) {
            layout.rememberShelfFocus(child, focused);
        }
    }

    @Override
    public void clearChildFocus(final View child) {
        super.clearChildFocus(child);
        if (mItemMotionPolicy instanceof SpatialMotionPolicy
                && !mInLayoutFrame
                && mAdapterViewInitializer != null) {
            applyItemMotionPolicyIfNeeded();
            invalidate();
        }
    }

    @Override
    public void addFocusables(
            final ArrayList<View> views, final int direction, final int focusableMode) {
        final int start = views.size();
        if (mTabReveal != null) mTabReveal.collecting(direction);
        super.addFocusables(views, direction, focusableMode);
        if (mHasMotionCulling) {
            removeMotionCulledViews(views, start);
        }
        final ListTabFocus tabs = tabFocus(direction);
        if (tabs != null) tabs.filter(views, start, focusableMode);
        if (direction == View.FOCUS_BACKWARD
                && mShelfBinding != null
                && getFocusedChild() != null
                && views.size() > start + 1
                && views.get(start) == this) {
            views.remove(start);
        }
        if ((direction == View.FOCUS_FORWARD || direction == View.FOCUS_BACKWARD)
                && mShelfBinding != null
                && !hasFocus()
                && getDescendantFocusability() == FOCUS_AFTER_DESCENDANTS
                && isFocusable()
                && isEnabled()
                && getVisibility() == VISIBLE
                && ((focusableMode & FOCUSABLES_TOUCH_MODE) == 0 || isFocusableInTouchMode())
                && views.size() > start
                && sceneLayout().hasRememberedShelfFocus()) {
            if (direction == View.FOCUS_FORWARD) {
                views.add(start, this);
            } else {
                views.add(this);
            }
        }
    }

    final ListTabFocus tabFocus(final int direction) {
        if ((direction != FOCUS_BACKWARD && direction != FOCUS_FORWARD)
                || !(this instanceof ListView)
                || (!isLaidOut() && !hasDrawnCells())) return null;
        if (mTabFocus == null) mTabFocus = new ListTabFocus(this);
        return mTabFocus;
    }

    @Override
    protected boolean onRequestFocusInDescendants(final int direction, final Rect previous) {
        if (mAnchoringHostFocus) return false;
        final ListTabFocus tabs = tabFocus(direction);
        if (tabs != null) {
            return tabs.request(this, null, direction, previous);
        }
        if (!mHasMotionCulling) {
            return super.onRequestFocusInDescendants(direction, previous);
        }
        final int count = getChildCount();
        final int index;
        final int increment;
        final int end;
        if ((direction & FOCUS_FORWARD) != 0) {
            index = 0;
            increment = 1;
            end = count;
        } else {
            index = count - 1;
            increment = -1;
            end = -1;
        }
        for (int i = index; i != end; i += increment) {
            final View child = getChildAt(i);
            if (child != null
                    && child.getVisibility() == VISIBLE
                    && !isMotionCulledChild(child)
                    && child.requestFocus(direction, previous)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean requestFocus(final int direction, final Rect previous) {
        if (mShelfBinding != null
                && getDescendantFocusability() != FOCUS_BLOCK_DESCENDANTS
                && sceneLayout().requestShelfFocus(direction, previous, tabFocus(direction)))
            return true;
        return super.requestFocus(direction, previous);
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

    @Override
    public boolean restoreDefaultFocus() {
        // A newly laid-out parent can recheck default focus after a keyed shelf or card deck
        // controller has already focused the intended child.
        if (!isInTouchMode() && getDescendantFocusability() != FOCUS_BLOCK_DESCENDANTS) {
            final View current = findFocus();
            if (current != null
                    && current != this
                    && current.isShown()
                    && !isMotionCulledChild(current)
                    && (mCardDeckController != null
                            || (isInLayout() && inFocusedKeylineShelf(current)))
                    && current.requestFocus()) return true;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return super.restoreDefaultFocus();
        }
        return requestFocus();
    }

    private boolean inFocusedKeylineShelf(final View focused) {
        for (ViewParent parent = focused.getParent();
                parent != this && parent != null;
                parent = parent.getParent()) {
            if (parent instanceof AbstractAdapterView) {
                final AbstractAdapterView<?, ?> shelf = (AbstractAdapterView<?, ?>) parent;
                if (shelf.mFocusKeyline != null
                        && shelf.mShelfBinding != null
                        && shelf.mShelfBinding.store().ownsFocus(shelf)) return true;
            }
        }
        return false;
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
            final boolean hadRenderOffset = mSubpixelOffset != 0f || mDragPredictionOffset != 0f;
            mEdges.finish();
            final ChildTouchGestureListener motion =
                    mAdapterViewInitializer.getChildTouchListener();
            motion.cancelItemSeek();
            motion.clearPendingScrollDisplacement();
            cancelItemInteractions();
            cancelPrefetch();
            mTrajectoryPredictor.reset();
            final LayoutManager<Cell> layout = sceneLayout();
            layout.clearSettlingLandingZone();
            layout.clearPlannedCandidates();
            layout.clearPassivePrefetchScenes();
            layout.setDragAdmissionMargins(0, 0);
            mAdapterViewInitializer.getAdapterViewManager().cancelAllPreparedJobs();
            mWorkingRangeTracker.clear(this);
            cancelScrollAccessibilityEvent();
            mVsyncScheduler.cancel();
            mAnimationFrameRequested = false;
            mHasPendingVsyncFrame = false;
            mPointerDown = false;
            clearPendingProgrammaticJumpVote();
            mScrollBarAwakenedThisFrame = false;
            mSubpixelOffset = 0f;
            mDragPredictionOffset = 0f;
            mStagedDragPredictionOffset = 0f;
            mRenderOffsetChanged = false;
            mTouchPredictionController.reset();
            mDisallowInterceptThisGesture = false;
            mMultiPointerThisGesture = false;
            mUnbufferedRequestedThisGesture = false;
            mHasCoalescedDragPending = false;
            mHasLastTouchCrossAxis = false;
            mWasMovingForWorkloadHint = false;
            mFrameRateController.onIdle();
            if (passive) {
                discardFlingLayers(false);
            }
            layout.setPassive(passive);
            if (hadRenderOffset) {
                invalidate();
            }
        } else if (host != null) {
            mTouchPredictionController.reset();
            mHasCoalescedDragPending = false;
            mAdapterViewInitializer.getChildTouchListener().clearPendingScrollDisplacement();
            mStagedDragPredictionOffset = 0f;
            sceneLayout().setDragAdmissionMargins(0, 0);
            clearDragPredictionAndInvalidateIfNeeded();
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
        setSubpixelOffset(
                mItemMotionPolicy == null && layout.supportsSubpixelCanvasTranslation()
                        ? subpixelResidual
                        : 0f);
        layout.placeScene(this, occurrence, start, single, wrap, readingLine);
        applyItemMotionPolicyIfNeeded();
        if (consumeRenderOffsetChanged()) {
            invalidatePassivePositionOnly();
        }
    }

    final void clearScene() {
        setSubpixelOffset(0f);
        sceneLayout().clearScene();
        if (consumeRenderOffsetChanged()) {
            invalidate();
        }
    }

    final float subpixelOffset() {
        return mSubpixelOffset;
    }

    final float dragPredictionOffset() {
        return mDragPredictionOffset;
    }

    final float stagedRenderOffsetForAdmission() {
        return mSubpixelOffset + mStagedDragPredictionOffset;
    }

    final ScrollState currentScrollState() {
        final AdapterAnimator animator = mAdapterViewInitializer.getChildTouchListener();
        final AdapterAnimator.State state = animator.getState();
        if (state == AdapterAnimator.State.notMoving) {
            return ScrollState.idle;
        }
        if (state != AdapterAnimator.State.scrolling && animator.isScrollAnimatorFinished()) {
            return ScrollState.idle;
        }
        return ScrollState.from(state);
    }

    final ThermalGovernor.Tier currentThermalTier() {
        return mThermalGovernor.tier();
    }

    final ThermalGovernor.Tier updateThermalTier() {
        final ThermalGovernor.Tier tier = mThermalGovernor.update(nowFrameTimeNanos());
        applyEffectivePrefetchCount(tier, false);
        return tier;
    }

    final long currentFrameTimeNanos() {
        return mCurrentFrameTimeNanos != 0L ? mCurrentFrameTimeNanos : nowFrameTimeNanos();
    }

    final long currentDeadlineNanos() {
        return mCurrentDeadlineNanos;
    }

    final long currentPhysicsTimeNanos() {
        return mCurrentPhysicsTimeNanos != 0L ? mCurrentPhysicsTimeNanos : currentFrameTimeNanos();
    }

    final long activeVsyncFrameTimeNanos() {
        return mHasActiveVsyncFrame ? mActiveFrameTimeNanos : 0L;
    }

    final long activeVsyncDeadlineNanos() {
        return mHasActiveVsyncFrame ? mActiveDeadlineNanos : 0L;
    }

    final int lastPhysicalFrameDisplacement() {
        return mLastPhysicalFrameDisplacement;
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
        return mWorkingRangeTracker.hasSubscribers();
    }

    final ThermalGovernor.Tier syncPassiveThermalTier(final ThermalGovernor.Tier foregroundTier) {
        final ThermalGovernor.Tier localTier = mThermalGovernor.update(nowFrameTimeNanos());
        final ThermalGovernor.Tier effectiveTier =
                foregroundTier != null && foregroundTier.ordinal() > localTier.ordinal()
                        ? foregroundTier
                        : localTier;
        applyEffectivePrefetchCount(effectiveTier, false);
        return effectiveTier;
    }

    final void cancelPassiveScenePrefetch() {
        sceneLayout().clearPassivePrefetchScenes();
        cancelPrefetch();
    }

    final void schedulePassiveScenePrefetch(
            final int[] scenes,
            final int count,
            final int imminentCount,
            final int adapterDirection,
            final long frameTimeNanos,
            final long preferredDeadlineNanos,
            final ThermalGovernor.Tier thermalTier) {
        applyEffectivePrefetchCount(thermalTier, false);
        if (!mPassive
                || mPrefetch == null
                || mEffectivePrefetchCount <= 0
                || thermalTier == ThermalGovernor.Tier.SEVERE
                || scenes == null
                || count <= 0) {
            cancelPassiveScenePrefetch();
            return;
        }
        sceneLayout().setPassivePrefetchScenes(scenes, count, imminentCount);
        final int syntheticDisplacement = adapterDirection < 0 ? 1 : -1;
        mPrefetch.scheduleWithDeadline(
                syntheticDisplacement, frameTimeNanos, preferredDeadlineNanos, true);
    }

    final void dispatchPassiveWorkingRange(
            final ThermalGovernor.Tier thermalTier,
            final int scrollDirection,
            final int[] upcomingScenes,
            final int upcomingCount,
            final int landingScene) {
        final LayoutManager<Cell> layout = sceneLayout();
        final int itemCount = getCount();
        if (itemCount <= 0 || !layout.resolveVisibleRange(mVisibleRangeScratch)) {
            mWorkingRangeTracker.clear(this);
            return;
        }
        final int rawVisFirst = mVisibleRangeScratch[0];
        final int rawVisLast = mVisibleRangeScratch[1];
        final int visFirst = rawVisFirst;
        final int visLast = rawVisFirst > rawVisLast ? itemCount - 1 : rawVisLast;
        final int empty = WorkingRangeSnapshot.EMPTY_POSITION;
        if (thermalTier == ThermalGovernor.Tier.SEVERE) {
            mWorkingRangeTracker.publish(
                    this, visFirst, visLast, empty, empty, empty, empty, empty, empty, empty, empty,
                    0);
            return;
        }
        final float effDisplay =
                WorkingRangeTracker.effectiveDisplayScreens(mWorkingRangeSpec, thermalTier);
        final float effPreload =
                WorkingRangeTracker.effectivePreloadScreens(mWorkingRangeSpec, thermalTier);
        final float effTrailing =
                WorkingRangeTracker.effectiveTrailingScreens(mWorkingRangeSpec, thermalTier);

        final int cellCount = layout.getCellCount();
        int dispFirst = empty;
        int dispLast = empty;
        int preFirst = empty;
        int preLast = empty;
        if (upcomingScenes != null && upcomingCount > 0 && cellCount > 0) {
            final int displayLimit =
                    effDisplay <= 0f
                            ? 0
                            : thermalTier == ThermalGovernor.Tier.MODERATE
                                    ? 1
                                    : Math.min(
                                            upcomingCount,
                                            Math.max(1, (int) Math.ceil(effDisplay)));
            final int preloadLimit =
                    effPreload <= 0f
                            ? 0
                            : thermalTier == ThermalGovernor.Tier.MODERATE
                                    ? Math.min(upcomingCount, 2)
                                    : upcomingCount;
            for (int index = 0; index < upcomingCount; index++) {
                final int scene = upcomingScenes[index];
                if (scene < 0 || scene >= cellCount) {
                    continue;
                }
                final int sceneFirst =
                        Math.max(
                                0,
                                Math.min(
                                        itemCount - 1,
                                        layout.getFirstAdapterPositionInCell(scene)));
                final int sceneLast =
                        Math.max(
                                sceneFirst,
                                Math.min(
                                        itemCount - 1, layout.getLastAdapterPositionInCell(scene)));
                if (index < displayLimit) {
                    dispFirst = dispFirst == empty ? sceneFirst : Math.min(dispFirst, sceneFirst);
                    dispLast = dispLast == empty ? sceneLast : Math.max(dispLast, sceneLast);
                }
                if (index < preloadLimit) {
                    preFirst = preFirst == empty ? sceneFirst : Math.min(preFirst, sceneFirst);
                    preLast = preLast == empty ? sceneLast : Math.max(preLast, sceneLast);
                }
            }
        }
        int landFirst = empty;
        int landLast = empty;
        if (landingScene >= 0 && landingScene < cellCount) {
            landFirst =
                    Math.max(
                            0,
                            Math.min(
                                    itemCount - 1,
                                    layout.getFirstAdapterPositionInCell(landingScene)));
            landLast =
                    Math.max(
                            landFirst,
                            Math.min(
                                    itemCount - 1,
                                    layout.getLastAdapterPositionInCell(landingScene)));
        }
        int trailFirst = empty;
        int trailLast = empty;
        final int dir = Integer.signum(scrollDirection);
        if (effTrailing > 0f && dir != 0) {
            if (dir > 0 && rawVisFirst > 0) {
                trailFirst = rawVisFirst - 1;
                trailLast = rawVisFirst - 1;
            } else if (dir < 0 && rawVisLast + 1 < itemCount) {
                trailFirst = rawVisLast + 1;
                trailLast = rawVisLast + 1;
            }
        }
        mWorkingRangeTracker.publish(
                this,
                visFirst,
                visLast,
                dispFirst,
                dispLast,
                preFirst,
                preLast,
                trailFirst,
                trailLast,
                landFirst,
                landLast,
                dir);
    }

    final void clearPassiveWorkingRange() {
        mWorkingRangeTracker.clear(this);
    }

    final void setSubpixelOffsetForTest(final float nextSubpixel) {
        setSubpixelOffset(nextSubpixel);
    }

    final void reportPassiveVelocity(
            final float velocityPxPerSec, final ThermalGovernor.Tier tier) {
        mFrameRateController.reportPassiveVelocity(velocityPxPerSec, tier);
    }

    final int configuredPrefetchCount() {
        return mConfiguredPrefetchCount;
    }

    final int effectivePrefetchCount() {
        return mEffectivePrefetchCount;
    }

    final void setThermalGovernorForTest(final ThermalGovernor governor) {
        if (governor == null) {
            throw new IllegalArgumentException("governor must not be null");
        }
        if (mThermalGovernor != null) {
            mThermalGovernor.detach();
        }
        mThermalGovernor = governor;
        if (isAttachedToWindow()) {
            mThermalGovernor.attach();
        }
        applyEffectivePrefetchCount(mThermalGovernor.tier(), false);
    }

    final void setFrameRateControllerForTest(final FrameRateController controller) {
        if (controller == null) {
            throw new IllegalArgumentException("controller must not be null");
        }
        mFrameRateController = controller;
    }

    final VsyncFrameScheduler vsyncSchedulerForTest() {
        return mVsyncScheduler;
    }

    final TouchPredictionController touchPredictionControllerForTest() {
        return mTouchPredictionController;
    }

    final boolean wasUnbufferedRequestedThisGestureForTest() {
        return mUnbufferedRequestedThisGesture;
    }

    final FlingLayerCache flingLayerCacheForTest() {
        return mFlingLayerCache;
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
        if (target == null) {
            return false;
        }
        return mOffsettingChild == target || (target == this && mPositionOnlyPassiveInvalidation);
    }

    final int boundPositionForChild(final View child) {
        return mAdapterViewInitializer.getAdapterViewManager().viewportPosition(child);
    }

    final boolean isCardDeckTargetFresh(
            @Nullable final View view, final int position, final int expectedBindingGen) {
        if (mHasPendingDataSetChange
                || (mLastLaidOutAdapterCount != INVALID_POSITION
                        && getCount() != mLastLaidOutAdapterCount)
                || mAdapterViewInitializer == null) {
            return false;
        }
        final LayoutManager<Cell> layout = mAdapterViewInitializer.getLayoutManager();
        if (expectedBindingGen != Integer.MIN_VALUE
                && layout != null
                && (layout.bindingGeneration() != expectedBindingGen || layout.hasPendingJump())) {
            return false;
        }
        if (view == null) {
            return true;
        }
        if (mAdapter == null || position < 0 || position >= mAdapter.getCount()) {
            return false;
        }
        if (!mAdapter.hasStableIds()) {
            return true;
        }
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
        final LayoutManager<Cell> layoutManager = mAdapterViewInitializer.getLayoutManager();
        final CellDivider cellDivider = mAdapterViewInitializer.getCellDivider();
        final int save = canvas.save();
        try {
            canvas.translate(offsetX, offsetY);
            if (layoutManager.resolvePassiveSceneClip(mPassiveSceneClipScratch)) {
                canvas.clipRect(mPassiveSceneClipScratch);
            }
            layoutManager.drawSectionDecorations(canvas, false, 0f, 0f, 0f);
            final int childCount = getChildCount();
            final boolean clipChildren = getClipChildren();
            for (int drawingPosition = 0; drawingPosition < childCount; drawingPosition++) {
                final View child = childInDrawingOrder(childCount, drawingPosition);
                if (child == null || child.getVisibility() != VISIBLE) {
                    continue;
                }
                final int childSave = canvas.save();
                try {
                    canvas.translate(child.getLeft(), child.getTop());
                    if (clipChildren) {
                        canvas.clipRect(0, 0, child.getWidth(), child.getHeight());
                    }
                    final int scrollX = child.getScrollX();
                    final int scrollY = child.getScrollY();
                    if (scrollX != 0 || scrollY != 0) {
                        canvas.translate(-scrollX, -scrollY);
                    }
                    child.draw(canvas);
                } finally {
                    canvas.restoreToCount(childSave);
                }
            }
            cellDivider.draw(canvas, layoutManager);
            layoutManager.drawSectionDecorations(canvas, true, 0f, 0f, 0f);
        } finally {
            canvas.restoreToCount(save);
        }
    }

    @Override
    public int getCount() {
        final ADAPTER adapter = getAdapter();
        if (adapter == null) {
            return NO_ITEMS;
        }
        return adapter.getCount();
    }

    @Override
    public int getFirstVisiblePosition() {
        final LayoutManager<Cell> layoutManager = mAdapterViewInitializer.getLayoutManager();
        final int drawnPosition = layoutManager.getFirstVisibleAdapterPosition();
        final int position = positionTheAdapterHas(drawnPosition);
        if (position == INVALID_POSITION) {
            return FIRST_ADAPTER_POSITION;
        }
        return position;
    }

    @Override
    public int getLastVisiblePosition() {
        final LayoutManager<Cell> layoutManager = mAdapterViewInitializer.getLayoutManager();
        final int drawnPosition = layoutManager.getLastVisibleAdapterPosition();
        return positionTheAdapterHas(drawnPosition);
    }

    private int positionTheAdapterHas(final int position) {
        final int count = getCount();
        final boolean isAfterTheFirst = position >= FIRST_ADAPTER_POSITION;
        final boolean isBeforeTheCount = position < count;
        final boolean theAdapterHasIt = isAfterTheFirst && isBeforeTheCount;
        if (theAdapterHasIt) {
            return position;
        }
        return INVALID_POSITION;
    }

    @Override
    protected boolean canAnimate() {
        final LayoutAnimationController layoutAnimation = getLayoutAnimation();
        final boolean hasALayoutAnimation = layoutAnimation != null;
        final int count = getCount();
        final boolean hasItems = count > NO_ITEMS;
        return hasALayoutAnimation && hasItems;
    }

    @Override
    public int getSelectedItemPosition() {
        final LayoutManager<Cell> layoutManager = mAdapterViewInitializer.getLayoutManager();
        return layoutManager.getSelectedPosition();
    }

    @Override
    public ADAPTER getAdapter() {
        return mAdapter;
    }

    @Override
    public View getSelectedView() {
        final LayoutManager<Cell> layoutManager = mAdapterViewInitializer.getLayoutManager();
        final int selectedPosition = getSelectedItemPosition();
        if (selectedPosition == INVALID_POSITION) {
            return null;
        }
        return adapterContent(layoutManager.getViewForPosition(selectedPosition));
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
                this, new NativeExposure(this), minimumFraction, dwellMillis, listener);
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

    private static final class NativeExposure implements TileExposureSubscription.Source {
        private final AbstractAdapterView<?, ?> mHost;

        NativeExposure(final AbstractAdapterView<?, ?> host) {
            mHost = host;
        }

        @Override
        public Object adapter() {
            return mHost.mPassive ? null : mHost.getAdapter();
        }

        @Override
        public long revision() {
            return mHost.sceneLayout().bindingGeneration();
        }

        @Override
        public boolean ready() {
            return !mHost.mPassive && !mHost.isLayoutRequested() && mHost.isLaidOut();
        }

        @Override
        public View pinned() {
            return mHost.sceneLayout().getPinnedHeading();
        }

        @Override
        public int position(final View child) {
            return mHost.mAdapterViewInitializer.getAdapterViewManager().boundPosition(child);
        }

        @Override
        public Long stableId(final View child) {
            return mHost.mAdapterViewInitializer.getAdapterViewManager().recordedId(child);
        }

        @Override
        public boolean supportsPrimitiveStableIds() {
            return true;
        }

        @Override
        public boolean hasStableIds() {
            return mHost.mAdapterViewInitializer.getAdapterViewManager().hasStableIds();
        }

        @Override
        public boolean hasStableId(final View child) {
            return mHost.mAdapterViewInitializer.getAdapterViewManager().hasRecordedId(child);
        }

        @Override
        public long stableIdValue(final View child) {
            return mHost.mAdapterViewInitializer.getAdapterViewManager().recordedIdValue(child);
        }

        @Override
        public View content(final View child) {
            return mHost.adapterContent(child);
        }

        @Override
        public void release() {}
    }

    final boolean isPositionEnabled(final int position) {
        if (mPassive || !isEnabled() || mAdapter == null) {
            return false;
        }
        if (position < 0 || position >= mAdapter.getCount()) {
            return false;
        }
        if (mAdapter instanceof ListAdapter && !((ListAdapter) mAdapter).isEnabled(position)) {
            return false;
        }
        return true;
    }

    final boolean isRowViewEnabled(final View view) {
        if (view == null || !view.isEnabled()) {
            return false;
        }
        final View content = adapterContent(view);
        return content == null || content.isEnabled();
    }

    final boolean isItemEnabled(final View view) {
        if (!isRowViewEnabled(view)) {
            return false;
        }
        final int position = getPositionForView(view);
        return isPositionEnabled(position);
    }

    final boolean isItemEnabled(final View view, final int position) {
        if (!isPositionEnabled(position)) {
            return false;
        }
        if (view != null) {
            return isRowViewEnabled(view);
        }
        final LayoutManager<Cell> layoutManager =
                mAdapterViewInitializer != null ? mAdapterViewInitializer.getLayoutManager() : null;
        final View boundRow =
                layoutManager != null ? layoutManager.getViewForPosition(position) : null;
        return boundRow == null || isRowViewEnabled(boundRow);
    }

    @Override
    public boolean performItemClick(final View row, final int position, final long id) {
        if (!isItemEnabled(row, position)) {
            return false;
        }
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
        return MediaForecastSubscription.observe(this, new NativeMedia(this), listener);
    }

    private static final class NativeMedia
            implements MediaForecastSubscription.Source, OnScrollListener {
        private final AbstractAdapterView<?, ?> mHost;
        private MediaForecastSubscription mObservation;

        NativeMedia(final AbstractAdapterView<?, ?> host) {
            mHost = host;
        }

        @Override
        public void start(final MediaForecastSubscription observation) {
            mObservation = observation;
            mHost.addOnScrollListener(this);
        }

        @Override
        public void stop() {
            mHost.removeOnScrollListener(this);
            mObservation = null;
        }

        @Override
        public Object adapter() {
            return mHost.getAdapter();
        }

        @Override
        public boolean collect(final int direction, final MediaForecastSubscription sink) {
            final Adapter adapter = mHost.getAdapter();
            return adapter != null
                    && !mHost.mPassive
                    && !mHost.isLayoutRequested()
                    && mHost.sceneLayout().collectUpcomingMedia(direction, adapter, sink);
        }

        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> view, final int delta) {
            mObservation.changed(-Integer.signum(delta));
        }

        @Override
        public void onScrollStateChanged(
                final AbstractAdapterView<?, ?> view, final ScrollState state) {}
    }

    /**
     * A snapshot of the committed padded viewport, visible endpoints and motion.
     *
     * @return immutable viewport snapshot, or {@link ViewportState#EMPTY} when unavailable
     */
    public ViewportState getViewportState() {
        if (mPassive || !isAttachedToWindow() || !isLaidOut() || isLayoutRequested())
            return ViewportState.EMPTY;
        final LayoutManager<Cell> layout = sceneLayout();
        final int generation = layout.bindingGeneration();
        final int count = getCount();
        if (generation != layout.bindingGeneration()) return ViewportState.EMPTY;
        final int first = count == 0 ? INVALID_POSITION : layout.getFirstVisibleAdapterPosition();
        final int last = count == 0 ? INVALID_POSITION : layout.getLastVisibleAdapterPosition();
        final View leading = first < 0 ? null : layout.getViewForPosition(first);
        final boolean vertical = layout.isVerticalScroll();
        final int edge;
        if (leading == null) edge = 0;
        else if (vertical) edge = leading.getTop() - getPaddingTop();
        else edge = leading.getLeft() - getPaddingLeft();
        final long offset = count == 0 ? UNKNOWN_SCROLL_OFFSET : layout.exactScrollOffset();
        final int width = Math.max(0, getWidth() - getPaddingLeft() - getPaddingRight());
        final int height = Math.max(0, getHeight() - getPaddingTop() - getPaddingBottom());
        final ScrollState motion =
                ScrollState.from(mAdapterViewInitializer.getChildTouchListener().getState());
        if (isLayoutRequested() || generation != layout.bindingGeneration())
            return ViewportState.EMPTY;
        mViewportState =
                ViewportState.capture(
                        mViewportState,
                        first,
                        last,
                        edge,
                        count,
                        width,
                        height,
                        offset,
                        vertical,
                        motion);
        return mViewportState;
    }

    /**
     * Registers a listener notified when the committed viewport snapshot changes.
     *
     * @param listener viewport observer to add
     */
    public void addOnViewportChangedListener(final OnViewportChangedListener listener) {
        if (listener == null) return;
        if (mViewportObservers == null) {
            mViewportObservers = new ViewportObservers(mHostCallbacks);
        }
        mViewportObservers.add(this, listener);
    }

    /**
     * Unregisters a previously registered viewport observer.
     *
     * @param listener viewport observer to remove
     */
    public void removeOnViewportChangedListener(final OnViewportChangedListener listener) {
        if (mViewportObservers != null) mViewportObservers.remove(listener);
    }

    private void viewportChanged() {
        if (mViewportObservers != null) mViewportObservers.changed(this);
    }

    /**
     * Returns the viewport item, active motion target and last item committed at rest.
     *
     * @return immutable scroll-item snapshot
     */
    public ScrollItemState getScrollItemState() {
        if (!mHasScrollLayout || mPassive) return ScrollItemState.EMPTY;
        final LayoutManager<Cell> layout = sceneLayout();
        final int current = layout.currentScrollItem();
        if (current == INVALID_POSITION) return ScrollItemState.EMPTY;
        final AdapterAnimator animator = mAdapterViewInitializer.getChildTouchListener();
        final int target = animator.itemTarget(current);
        final ScrollState motion = ScrollState.from(animator.getState());
        if (!mItemState.matches(current, target, mLastSettledItem, motion)) {
            mItemState = new ScrollItemState(current, target, mLastSettledItem, motion);
        }
        return mItemState;
    }

    private void commitScrollItems(final ScrollState state) {
        viewportChanged();
        mHasScrollLayout = !mPassive && getChildCount() != 0;
        if (state == ScrollState.idle)
            mLastSettledItem =
                    mHasScrollLayout ? sceneLayout().currentScrollItem() : INVALID_POSITION;
    }

    private void clearScrollItems() {
        viewportChanged();
        mLastSettledItem = INVALID_POSITION;
        mHasScrollLayout = false;
        mLastHapticSnapItem = INVALID_POSITION;
        mLastHapticScrollNanos = 0L;
    }

    private void maybeEmitSnapCrossingHaptic(final int displacement, final ScrollState state) {
        final HapticDetentController controller = mHapticDetentController;
        if (controller == null || mPassive || !mHasScrollLayout) {
            return;
        }
        final int current = sceneLayout().currentScrollItem();
        if (current == INVALID_POSITION) {
            mLastHapticSnapItem = INVALID_POSITION;
            mLastHapticScrollNanos = 0L;
            return;
        }
        if (state == ScrollState.idle && displacement == 0) {
            mLastHapticSnapItem = current;
            mLastHapticScrollNanos = 0L;
            return;
        }
        final long nowNanos = nowFrameTimeNanos();
        if (mLastHapticSnapItem == INVALID_POSITION) {
            mLastHapticSnapItem = current;
            mLastHapticScrollNanos = state == ScrollState.idle ? 0L : nowNanos;
            return;
        }
        if (current != mLastHapticSnapItem) {
            float velocityPxPerSec = 0f;
            if (displacement != 0) {
                final long dtNanos;
                if (mLastHapticScrollNanos != 0L && nowNanos > mLastHapticScrollNanos) {
                    dtNanos = nowNanos - mLastHapticScrollNanos;
                } else {
                    dtNanos = displayFrameIntervalNanos();
                }
                if (dtNanos > 0L) {
                    velocityPxPerSec =
                            (float) (Math.abs((double) displacement) * 1_000_000_000.0 / dtNanos);
                }
            }
            controller.trigger(this, HapticDetentType.SNAP_TICK, velocityPxPerSec);
            mLastHapticSnapItem = current;
        }
        mLastHapticScrollNanos = (state == ScrollState.idle && displacement == 0) ? 0L : nowNanos;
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
        mHapticDetentConfig = config;
        mHapticDetentController =
                config != null && config.isEnabled() ? new HapticDetentController(config) : null;
        mLastHapticSnapItem =
                mHasScrollLayout ? sceneLayout().currentScrollItem() : INVALID_POSITION;
        mLastHapticScrollNanos = 0L;
    }

    /**
     * Returns the currently installed haptic detent configuration, or {@code null} when disabled.
     *
     * @return installed {@link HapticDetentConfig}, or {@code null}
     */
    @Nullable
    public final HapticDetentConfig getHapticDetentConfig() {
        return mHapticDetentConfig;
    }

    @Nullable
    final HapticDetentController getHapticDetentController() {
        return mHapticDetentController;
    }

    /**
     * Supplies foldable display hinge geometry in host-view pixel coordinates so supporting layouts
     * (such as {@link mobi.parchment.widget.adapterview.gridview.GridView}) can partition panes
     * around a separating hinge. Pass {@code null} or {@link FoldHingeBounds#NONE} to clear.
     *
     * @param bounds foldable hinge bounds in host coordinates, or {@code null}
     */
    public final void setFoldHingeBounds(@Nullable final FoldHingeBounds bounds) {
        if (sceneLayout().setFoldHingeBounds(bounds)) {
            requestLayout();
        }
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
        if (mPassive || getCount() == 0) {
            return UNKNOWN_SCROLL_OFFSET;
        }
        return sceneLayout().exactScrollOffset();
    }

    /**
     * Reveals an adapter item on the next layout without animation or selection. A fully visible
     * item stays put. A clipped item moves to the nearest padded edge, and an offscreen item starts
     * at the padded leading edge subject to the collection's bounds. Finite collections clamp the
     * position and circular collections wrap it. An empty or passive collection ignores it.
     *
     * @param position target adapter position
     */
    public void scrollToPosition(final int position) {
        reveal(position, null);
    }

    /**
     * Places an item's leading edge at the given signed pixel offset from the padded start on the
     * next layout. Finite content bounds constrain the result. Selection remains independent.
     *
     * @param position target adapter position
     * @param edgeFromPadding signed offset in pixels from the padded leading edge
     */
    public void scrollToPositionWithOffset(final int position, final int edgeFromPadding) {
        reveal(position, edgeFromPadding);
    }

    private void reveal(final int position, final Integer edgeFromPadding) {
        if (mPassive) return;
        final LayoutManager<Cell> layout = mAdapterViewInitializer.getLayoutManager();
        if (!layout.requestReveal(position, edgeFromPadding)) return;
        cancelPrefetch();
        discardFlingLayers(false);
        mAdapterViewInitializer
                .getChildTouchListener()
                .discreteScroll(0, ScrollCompletion.Outcome.REPLACED);
        mNestedDrag.stopFling();
        armProgrammaticJumpVote(true);
        if (isInLayout()) layout.postRequestLayout();
        else requestLayout();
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
     * Physical scroll-axis coordinate of the committed viewport, or UNKNOWN_SCROLL_OFFSET.
     *
     * @return exact scroll offset in pixels, or {@link #UNKNOWN_SCROLL_OFFSET}
     */
    public long getScrollOffsetPixels() {
        if (mPassive
                || !isAttachedToWindow()
                || !isLaidOut()
                || isLayoutRequested()
                || getCount() == 0) return UNKNOWN_SCROLL_OFFSET;
        return sceneLayout().exactScrollOffset();
    }

    /**
     * Scrolls immediately along the active axis and returns the signed pixels consumed. Positive
     * distances reveal content farther down or to the right. A zero delta leaves motion alone.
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
        if (mAdapterViewInitializer.getChildTouchListener().isAFingerDown()) cancelTouchMotion();
        final int viewport = Math.max(1, layout.getSizeInsidePadding(this));
        final int limit =
                Math.abs((long) distance) > viewport && !layout.canIndexPixelMovement()
                        ? viewport
                        : Integer.MAX_VALUE / 4;
        long remaining = distance;
        while (remaining != 0 && request == layout.viewportRequest()) {
            // Leave room for drawing coordinates and endpoint correction in an int-sized frame.
            final int step = (int) Math.max(-limit, Math.min(limit, remaining));
            final int consumed = -scrollForInput(-step, true);
            remaining -= consumed;
            if (consumed != step) break;
        }
        return (int) (distance - remaining);
    }

    /** Stops the current drag, fling, seek or pending reveal at the committed viewport. */
    public void stopScroll() {
        if (mPassive) return;
        discardFlingLayers(false);
        final LayoutManager<Cell> layout = sceneLayout();
        final boolean hadAdmissionMargins = layout.hasDragAdmissionMargins();
        layout.holdViewport();
        layout.clearSettlingLandingZone();
        layout.clearPlannedCandidates();
        mTrajectoryPredictor.reset();
        mTouchPredictionController.reset();
        mHasCoalescedDragPending = false;
        mStagedDragPredictionOffset = 0f;
        layout.setDragAdmissionMargins(0, 0);
        clearDragPredictionAndInvalidateIfNeeded();
        mAdapterViewInitializer.getAdapterViewManager().cancelAllPreparedJobs();
        final ChildTouchGestureListener motion = mAdapterViewInitializer.getChildTouchListener();
        final boolean wasMoving =
                currentScrollState() != ScrollState.idle || mWasMovingForWorkloadHint;
        motion.clearPendingScrollDisplacement();
        if (motion.isAFingerDown()) cancelTouchMotion();
        else {
            cancelPrefetch();
            motion.discreteScroll(0);
            mNestedDrag.stopFling();
        }
        if (hadAdmissionMargins && isAttachedToWindow() && (isLaidOut() || hasDrawnCells())) {
            final boolean previousFlushing = mFlushingCoalescedDrag;
            mFlushingCoalescedDrag = true;
            mStagedDragPredictionOffset = 0f;
            layout.setDragAdmissionMargins(0, 0);
            try {
                layoutTouchDrag();
            } finally {
                mFlushingCoalescedDrag = previousFlushing;
            }
            mTouchPredictionController.reset();
            setDragPredictionOffset(0f);
        }
        final ScrollState state = ScrollState.from(motion.getState());
        if (state == ScrollState.idle) {
            if (wasMoving || mWasMovingForWorkloadHint) {
                recordMotionEndedForWorkloadHint(nowFrameTimeNanos());
            }
            mPointerDown = false;
            clearPendingProgrammaticJumpVote();
            mHasPendingVsyncFrame = false;
            mFrameRateController.onIdle();
            setSubpixelOffset(0f);
            setDragPredictionOffset(0f);
            if (consumeRenderOffsetChanged()) {
                invalidate();
            }
            if (mSceneHost != null) mSceneHost.onForegroundCommitted();
            refreshWorkingRangeAtRest();
        }
        commitScrollItems(state);
        if (state == ScrollState.idle && mScrollAccessibilityEventPending) {
            flushScrollAccessibilityEvent();
        }
        mScrollListenerDispatcher.dispatch(this, 0, state, state);
        mScrollListenerDispatcher.dispatchItems(this);
    }

    /**
     * Animates to an existing stable item ID using an optional reading line.
     *
     * @param itemId stable adapter item ID
     * @param alignment reading-line alignment for this scroll, or {@code null}
     * @return {@code true} if the scroll request was accepted
     */
    protected final boolean seekStableItem(final long itemId, final SnapAlignment alignment) {
        return seekStableItem(itemId, alignment, null);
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
        if (mPassive) return false;
        final ChildTouchGestureListener animator = mAdapterViewInitializer.getChildTouchListener();
        final boolean wasMoving =
                currentScrollState() != ScrollState.idle || mWasMovingForWorkloadHint;
        final boolean accepted = animator.smoothScrollToItemId(this, itemId, alignment, completion);
        if (accepted) {
            discardFlingLayers(false);
            clearPendingProgrammaticJumpVote();
            if (ScrollState.from(animator.getState()) == ScrollState.settling) {
                mWasMovingForWorkloadHint = true;
                final long nowNanos = nowFrameTimeNanos();
                final ThermalGovernor.Tier thermalTier = mThermalGovernor.update(nowNanos);
                mFrameRateController.onProgrammaticJump(thermalTier);
                mFrameRateController.markSettlingStart(animator.nowNanos());
                maybeNotifyWorkloadIncrease(
                        WorkloadHintSink.Reason.PROGRAMMATIC_JUMP, thermalTier, nowNanos);
            } else if (!mPointerDown) {
                if (wasMoving || mWasMovingForWorkloadHint) {
                    recordMotionEndedForWorkloadHint(nowFrameTimeNanos());
                }
                mFrameRateController.onIdle();
            }
            mNestedDrag.stopFling();
            viewportChanged();
            mScrollListenerDispatcher.dispatchItems(this);
        }
        return accepted;
    }

    /**
     * Starts an animated scroll toward {@code position}.
     *
     * @param position target adapter position
     */
    public void smoothScrollToPosition(final int position) {
        smoothScrollToPosition(position, null);
    }

    /**
     * Starts an animated seek and reports once on the main looper for each accepted request.
     *
     * @param position target adapter position
     * @param completion optional callback invoked with the terminal scroll outcome
     * @return {@code true} if the scroll request was accepted
     */
    public boolean smoothScrollToPosition(final int position, final ScrollCompletion completion) {
        if (mPassive) return false;
        final ChildTouchGestureListener animator = mAdapterViewInitializer.getChildTouchListener();
        final boolean wasMoving =
                currentScrollState() != ScrollState.idle || mWasMovingForWorkloadHint;
        final LayoutManager<Cell> layout = sceneLayout();
        final long request = layout.viewportRequest();
        final boolean accepted = animator.smoothScrollToPosition(position, completion);
        if (accepted) {
            discardFlingLayers(false);
            clearPendingProgrammaticJumpVote();
            if (ScrollState.from(animator.getState()) == ScrollState.settling) {
                mWasMovingForWorkloadHint = true;
                final long nowNanos = nowFrameTimeNanos();
                final ThermalGovernor.Tier thermalTier = mThermalGovernor.update(nowNanos);
                mFrameRateController.onProgrammaticJump(thermalTier);
                mFrameRateController.markSettlingStart(animator.nowNanos());
                maybeNotifyWorkloadIncrease(
                        WorkloadHintSink.Reason.PROGRAMMATIC_JUMP, thermalTier, nowNanos);
            } else if (!mPointerDown) {
                if (wasMoving || mWasMovingForWorkloadHint) {
                    recordMotionEndedForWorkloadHint(nowFrameTimeNanos());
                }
                mFrameRateController.onIdle();
            }
            if (request == layout.viewportRequest()) {
                layout.cancelReveal();
                layout.clearPendingJump();
            }
            mNestedDrag.stopFling();
            viewportChanged();
            mScrollListenerDispatcher.dispatchItems(this);
        }
        return accepted;
    }

    /**
     * Enables or disables checked rows backed by unique stable IDs. When enabled, row activation
     * toggles the row's checked ID. Disabling multi-selection clears any checked IDs, cancels any
     * pending restoration, and clears any pending {@link #isCheckedItemRestoreRequired()} request.
     *
     * @param enabled {@code true} to enable stable-ID multi-selection, {@code false} to disable it
     * @throws IllegalArgumentException if {@code enabled} is {@code true} and the current adapter
     *     does not report stable IDs
     */
    public void setMultiSelectEnabled(final boolean enabled) {
        if (enabled == (mCheckedItems != null)) return;
        if (enabled) {
            CheckedItems.requireKeys(mAdapter);
            mCheckedItems = new CheckedItems(this, mAdapterViewInitializer.getAdapterViewManager());
            mCheckedItems.updated(null);
        } else {
            final CheckedItems previous = mCheckedItems;
            mCheckedItems = null;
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
     * <p>When {@code true}, load the matching dataset's checked IDs and pass them to {@link
     * #restoreCheckedItemIds(long[])}, or discard the request with {@link #clearChoices()} or
     * {@link #setMultiSelectEnabled(boolean)}. A new user choice also supersedes the request.
     *
     * @return {@code true} if the application should restore checked IDs from its model
     */
    @MainThread
    public boolean isCheckedItemRestoreRequired() {
        return mCheckedItems != null && mCheckedItems.restoreRequired();
    }

    /**
     * Restores application-owned checked IDs in selection order, enables multi-selection, and
     * clears any pending {@link #isCheckedItemRestoreRequired()} request.
     *
     * <p>The supplied array is read once during this call and deduplicated in first-occurrence
     * order. A stable-ID adapter may be installed before or after this call. If the adapter is
     * currently null or empty, restoration waits for the first nonempty snapshot; otherwise it
     * reconciles immediately. As with hierarchy restoration, only missing IDs trigger {@link
     * OnCheckedItemsChangedListener#onCheckedItemsChanged(AbstractAdapterView)}.
     *
     * @param ids stable model IDs from the same dataset, in selection order
     * @throws IllegalArgumentException if {@code ids} is {@code null}, the current adapter does not
     *     report stable IDs, or scanning an unindexed current adapter encounters a repeated checked
     *     stable ID
     */
    @MainThread
    public void restoreCheckedItemIds(@NonNull final long[] ids) {
        if (ids == null) {
            throw new IllegalArgumentException(CHECKED_IDS_REQUIRED);
        }
        ensureCheckedItems().restore(ids);
    }

    private CheckedItems ensureCheckedItems() {
        if (mCheckedItems != null) return mCheckedItems;
        CheckedItems.requireKeys(mAdapter);
        return new CheckedItems(this, mAdapterViewInitializer.getAdapterViewManager());
    }

    final void installCheckedItems(final CheckedItems checkedItems) {
        mCheckedItems = checkedItems;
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
     * Clears the current checked IDs, any active keyboard range, any pending restoration, and any
     * pending {@link #isCheckedItemRestoreRequired()} request.
     */
    public void clearChoices() {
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
     * change, without removing additive listeners added via {@link
     * #addOnCheckedItemsChangedListener(OnCheckedItemsChangedListener)}.
     *
     * @param listener checked-items observer, or {@code null} to clear
     */
    public void setOnCheckedItemsChangedListener(final OnCheckedItemsChangedListener listener) {
        mCheckedListener = listener;
    }

    /**
     * Registers an additive listener notified whenever checked multi-selection items change,
     * without replacing the primary listener registered via {@link
     * #setOnCheckedItemsChangedListener(OnCheckedItemsChangedListener)}.
     *
     * <p>Adding a listener that is already registered is a no-op.
     *
     * @param listener non-null checked-items observer to add
     */
    public void addOnCheckedItemsChangedListener(
            @NonNull final OnCheckedItemsChangedListener listener) {
        Objects.requireNonNull(listener, "listener");
        if (mCheckedListeners == null) {
            mCheckedListeners = new ArrayList<>();
        }
        if (!mCheckedListeners.contains(listener)) {
            mCheckedListeners.add(listener);
        }
    }

    /**
     * Unregisters an additive checked-items observer previously registered via {@link
     * #addOnCheckedItemsChangedListener(OnCheckedItemsChangedListener)}.
     *
     * @param listener non-null checked-items observer to remove
     */
    public void removeOnCheckedItemsChangedListener(
            @NonNull final OnCheckedItemsChangedListener listener) {
        Objects.requireNonNull(listener, "listener");
        if (mCheckedListeners != null) {
            mCheckedListeners.remove(listener);
        }
    }

    final void checkedItemsChanged() {
        final OnCheckedItemsChangedListener primary = mCheckedListener;
        if (primary != null) {
            primary.onCheckedItemsChanged(this);
        }
        final ArrayList<OnCheckedItemsChangedListener> listeners = mCheckedListeners;
        if (listeners == null || listeners.isEmpty()) {
            return;
        }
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

    /**
     * Returns the active {@link CheckedItems} store when multi-selection mode is enabled, or {@code
     * null} when multi-selection is disabled.
     *
     * @return active {@link CheckedItems} instance, or {@code null}
     */
    @Nullable
    public final CheckedItems getCheckedItems() {
        return mCheckedItems;
    }

    @Override
    public void setSelection(final int position) {
        if (mPassive) return;
        final boolean wasMoving =
                currentScrollState() != ScrollState.idle || mWasMovingForWorkloadHint;
        discardFlingLayers(false);
        final LayoutManager<Cell> layoutManager = mAdapterViewInitializer.getLayoutManager();
        if (layoutManager instanceof SpatialLayout) layoutManager.cancelReveal();
        final long viewport = layoutManager.viewportRequest();
        final long selection = LayoutManager.HostSelection.request(layoutManager);
        mAdapterViewInitializer
                .getChildTouchListener()
                .cancelItemSeek(ScrollCompletion.Outcome.REPLACED);
        mNestedDrag.stopFling();
        cancelPrefetch();
        if (selection == LayoutManager.HostSelection.request(layoutManager)) {
            LayoutManager.HostSelection.select(layoutManager, position, this, viewport);
        }
        final boolean hasPendingJump = layoutManager.hasPendingJump();
        if (!hasPendingJump
                && !mPointerDown
                && currentScrollState() == ScrollState.idle
                && (wasMoving || mWasMovingForWorkloadHint)) {
            recordMotionEndedForWorkloadHint(nowFrameTimeNanos());
        }
        armProgrammaticJumpVote(hasPendingJump);
        requestLayout();
    }

    @Override
    protected void onConfigurationChanged(final Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        mCachedRefreshDisplayId = -1;
        mCachedRefreshModeId = -1;
        mCachedDisplayFrameIntervalNanos = 0L;
        mFrameRateController.onDisplayChanged();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        mThermalGovernor.attach();
        if (mItemMotionPolicy != null && mItemMotionPreference != null) {
            mItemMotionPreference.observe();
        }
        if (mFlingLayerCachingEnabled) {
            ensureFlingLayerCacheAttached();
        }
        final AdapterViewManager adapterViewManager =
                mAdapterViewInitializer.getAdapterViewManager();
        final LayoutManager<Cell> layoutManager = mAdapterViewInitializer.getLayoutManager();
        final boolean preservedValid =
                mPreservedInParentBoundCache && validateParentBoundCacheSnapshot();
        if (mPreservedInParentBoundCache && !preservedValid) {
            clearParentBoundCacheState();
            layoutManager.destroy();
            finishDetachedViews();
            cancelPendingDetachedCleanup();
        } else {
            unregisterCachedDataSetObserver();
            mRetainedInParentBoundCache = false;
            mCachedDataSetDirty = false;
        }
        LayoutManager.ObserverAccess.get(layoutManager).setHost(mDataSetObserver);
        layoutManager.listenForDataSetChanges();
        if (mCheckedItems != null) mCheckedItems.updated(null);
        if (mShelfBinding != null) mShelfBinding.store().attaching(this);
        if (preservedValid) {
            mPreservedInParentBoundCache = false;
            mCachedBoundAdapter = null;
            mCachedBoundShelfBinding = null;
            if (!layoutManager.isDetached()
                    && layoutManager.hasDrawnCells()
                    && !isLayoutRequested()) {
                mPreservedReattachLayoutOnly = true;
                layoutManager.requestRelayoutAfterReattach();
            }
        }
        refreshAdapterFocus();
        updateTheEmptyViewVisibility();
        if (mItemMotionPolicy != null && getChildCount() > 0) {
            applyItemMotionPolicyIfNeeded();
            invalidate();
        }
        if (mAnimationFrameRequested && !mPassive) {
            if (!isInLayout()) {
                final boolean attachAnimationOnly =
                        mCleanPreAttachLayout
                                && adapterViewManager.bindingGeneration() == mPreAttachBindingGen
                                && !layoutManager.hasPendingJump()
                                && !layoutManager.hasPendingReveal()
                                && !layoutManager.hasPendingShelfRestore()
                                && !layoutManager.isDetached()
                                && layoutManager.hasDrawnCells()
                                && !hasChildLayoutRequested();
                requestLayoutForCollection();
                if (attachAnimationOnly && mDeferredLayoutDepth == 0) {
                    mAttachAnimationLayoutOnly = true;
                }
            }
            mVsyncScheduler.requestFrame();
        }
        mCleanPreAttachLayout = false;
    }

    @Override
    public void onWindowFocusChanged(final boolean hasWindowFocus) {
        super.onWindowFocusChanged(hasWindowFocus);
        if (!hasWindowFocus) {
            mGenericScroll.reset();
            resetConfirmKeyState();
            resetNavRepeatState();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (mTabReveal != null) mTabReveal.cancel();
        if (mFocusKeyline != null) mFocusKeyline.cancel();
        mGenericScroll.reset();
        resetConfirmKeyState();
        resetNavRepeatState();
        mEdges.finish();
        if (mShelfBinding != null) mShelfBinding.store().detaching(this);
        clearScrollItems();
        mAdapterViewInitializer.getChildTouchListener().cancelItemSeek();
        mAdapterViewInitializer.getChildTouchListener().clearPendingScrollDisplacement();
        mNestedDrag.stopFling();
        cancelItemInteractions();
        mMotionTouchTarget = null;
        mMotionTouchActive = false;
        mSuperTouchActive = false;
        mMotionHoverTarget = null;
        mSuperHoverActive = false;
        super.onDetachedFromWindow();
        cancelPrefetch();
        mTrajectoryPredictor.reset();
        sceneLayout().clearSettlingLandingZone();
        sceneLayout().clearPlannedCandidates();
        sceneLayout().clearPassivePrefetchScenes();
        mAdapterViewInitializer.getAdapterViewManager().cancelAllPreparedJobs();
        mWorkingRangeTracker.clear(this);
        cancelScrollAccessibilityEvent();
        detachFlingLayerCache();
        mThermalGovernor.detach();
        mVsyncScheduler.cancel();
        mAnimationFrameRequested = false;
        mAttachAnimationLayoutOnly = false;
        mCleanPreAttachLayout = false;
        mPreservedReattachLayoutOnly = false;
        mHasPendingVsyncFrame = false;
        mPointerDown = false;
        mHasLastWorkloadHint = false;
        mLastWorkloadHintNanos = 0L;
        mHasLastMotionEnd = false;
        mLastMotionEndNanos = 0L;
        mWasMovingForWorkloadHint = false;
        clearPendingProgrammaticJumpVote();
        mCachedRefreshDisplayId = -1;
        mCachedRefreshModeId = -1;
        mCachedDisplayFrameIntervalNanos = 0L;
        mFrameRateController.onDetached();
        if (mItemMotionPreference != null) {
            mItemMotionPreference.stop();
        }
        if (mItemMotionPolicy != null) {
            resetAllItemMotion(mItemMotionPolicy);
        }
        mLastSkippedPinnedHeading = null;
        mHasAppliedItemMotion = false;
        final AdapterViewManager adapterViewManager =
                mAdapterViewInitializer.getAdapterViewManager();
        final LayoutManager<Cell> layoutManager = mAdapterViewInitializer.getLayoutManager();
        layoutManager.clearPressedView();
        LayoutManager.ObserverAccess.get(layoutManager).setHost(null);
        final boolean preserveChildren =
                mRetainedInParentBoundCache
                        && captureParentBoundCacheSnapshot(layoutManager, adapterViewManager);
        if (preserveChildren) {
            adapterViewManager.unregisterDataSetObserver(layoutManager);
            mPreservedInParentBoundCache = true;
            finishDetachedViews();
            cancelPendingDetachedCleanup();
        } else {
            clearParentBoundCacheState();
            layoutManager.destroy();
            finishDetachedViews();
            cancelPendingDetachedCleanup();
        }
        mSubpixelOffset = 0f;
        mDragPredictionOffset = 0f;
        mStagedDragPredictionOffset = 0f;
        mRenderOffsetChanged = false;
        mTouchPredictionController.reset();
        mDisallowInterceptThisGesture = false;
        mChildDisallowsIntercept = false;
        mMultiPointerThisGesture = false;
        mUnbufferedRequestedThisGesture = false;
        mHasCoalescedDragPending = false;
        mHasLastTouchCrossAxis = false;
    }

    @Override
    public void requestAnimationFrame() {
        if (mPassive) return;
        final AdapterAnimator animator = mAdapterViewInitializer.getChildTouchListener();
        if (ScrollState.from(animator.getState()) == ScrollState.settling) {
            mFrameRateController.markSettlingStart(animator.nowNanos());
            if (!animator.isScrollAnimatorFinished()) {
                mWasMovingForWorkloadHint = true;
            }
        }
        if (mAnimationFrameRequested) return;
        mAnimationFrameRequested = true;
        if (isAttachedToWindow()) {
            mVsyncScheduler.requestFrame();
        }
    }

    final void onVsyncAnimationFrame(
            final long presentationTimeNanos, final long frameTimeNanos, final long deadlineNanos) {
        mActivePresentationTimeNanos = presentationTimeNanos;
        mActiveFrameTimeNanos = frameTimeNanos;
        mActiveDeadlineNanos = deadlineNanos;
        mHasActiveVsyncFrame = true;
        try {
            onAnimationFrame();
        } finally {
            mHasActiveVsyncFrame = false;
        }
    }

    /** Advances one scheduled scroll animation frame and lays out visible cells. */
    protected void onAnimationFrame() {
        if (mPassive) return;
        mAnimationFrameRequested = false;
        if (isLayoutRequested()) {
            if (mHasActiveVsyncFrame) {
                mHasPendingVsyncFrame = true;
                mPendingVsyncPresentationNanos = mActivePresentationTimeNanos;
                mPendingVsyncFrameTimeNanos = mActiveFrameTimeNanos;
                mPendingVsyncDeadlineNanos = mActiveDeadlineNanos;
            }
            return;
        }
        final int applied = layoutFrame(getLeft(), getTop(), getRight(), getBottom(), true);
        invalidateAfterLayoutFrame(false, applied != 0);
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
     * Sets the positive platform friction coefficient for subsequent user flings. Finite positive
     * values are clamped to [{@link ScrollAnimator#MIN_FLING_FRICTION}, {@link
     * ScrollAnimator#MAX_FLING_FRICTION}].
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
     * @param durationMillis maximum snap duration within [{@link
     *     ScrollAnimator#MIN_SETTLE_DURATION_MS}, {@link ScrollAnimator#MAX_SETTLE_DURATION_MS}]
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
     * launch. Defaults to {@code null}, leaving free-scroll and explicit snap behavior unchanged.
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
     * prediction during active single-pointer touch drags. Disabled by default.
     *
     * <p>When enabled on standalone collections without an active nested scrolling parent or
     * parallax scene host, touch drags coalesce into a single layout pass per VSYNC and apply an
     * ephemeral, headroom-clamped canvas render offset during {@link ScrollState#dragging} while
     * materializing entering-edge guard cells without mutating child view translations. Prediction
     * is strictly zeroed at rest, during stationary holds, at finite content boundaries, during
     * active overscroll effects, under severe thermal load, on parallax-hosted collections, on
     * multi-pointer or nested-parent-handled gestures, and on layouts that opt out of sub-pixel
     * canvas translation (such as {@link MaskedCarouselView}).
     *
     * @param enabled {@code true} to enable unbuffered touch ingestion and visual drag prediction,
     *     {@code false} to disable it and immediately clear any active prediction offset
     */
    public void setTouchPredictionEnabled(final boolean enabled) {
        if (mTouchPredictionEnabled == enabled) {
            return;
        }
        mTouchPredictionEnabled = enabled;
        if (!enabled) {
            mTouchPredictionController.reset();
            clearDragPredictionAndInvalidateIfNeeded();
            flushPendingCoalescedDrag();
            mUnbufferedRequestedThisGesture = false;
        }
    }

    /**
     * Returns whether unbuffered high-rate touch ingestion and velocity-gated visual drag
     * prediction are enabled for this collection.
     *
     * @return {@code true} if touch prediction is enabled, {@code false} otherwise
     */
    public boolean isTouchPredictionEnabled() {
        return mTouchPredictionEnabled;
    }

    /**
     * Returns the current ephemeral foreground visual drag prediction offset in physical pixels
     * along the active scroll axis, or {@code 0f} when prediction is disabled or inactive.
     *
     * @return signed visual drag prediction offset in pixels
     */
    public float getVisualDragPredictionOffsetPx() {
        return mDragPredictionOffset;
    }

    /**
     * Enables or disables opt-in API 29+ ephemeral {@code RenderNode} compositing layer caching for
     * eligible child views during fast flings. Disabled by default.
     *
     * <p>When enabled on API 29 and later with {@link #getClipChildren()} set to {@code true},
     * eligible child views cache a transient hardware display list once a fling reaches {@code 600
     * dp/s} and remain cached while the fling stays at or above {@code 250 dp/s}, bounded to 24
     * live layers and excluding interactive, surface, software- or hardware-layered, transformed
     * (including API 29+ {@code transitionAlpha} and {@code animationMatrix}), {@link
     * BlurEffects#apply(View, float) BlurEffects}-blurred, oversized, or pinned-heading children.
     * Because Android's {@link View} exposes no public getter for an arbitrary external {@code
     * RenderEffect}, keep fling layer caching disabled when attaching a direct {@code
     * View.setRenderEffect(...)} to row roots outside {@link BlurEffects} (effects attached to
     * inner descendants are preserved). Cached display lists are discarded immediately—leaving zero
     * persistent VRAM—when the fling slows below {@code 250 dp/s} or exits, on touch-down, {@link
     * #stopScroll()}, non-movement full layout passes, descendant invalidation, child detach or
     * recycling, adapter or data-set updates, view or window visibility loss, disabling the view,
     * software layer switching, {@code SEVERE} thermal pressure, reduced-motion settings, window
     * detachment, or disabling this option.
     *
     * @param enabled {@code true} to enable opt-in fast-fling layer caching, {@code false} to
     *     disable it and immediately discard any cached display lists
     */
    public void setFlingLayerCachingEnabled(final boolean enabled) {
        if (mFlingLayerCachingEnabled == enabled) {
            return;
        }
        mFlingLayerCachingEnabled = enabled;
        if (!enabled) {
            if (mFlingLayerCache != null) {
                final boolean discarded = mFlingLayerCache.deactivateAndDiscard(true);
                mFlingLayerCache.detach();
                mFlingLayerCache = null;
                if (discarded) {
                    invalidate();
                }
            }
            return;
        }
        if (isAttachedToWindow()) {
            ensureFlingLayerCacheAttached();
        }
    }

    /**
     * Returns whether opt-in fast-fling {@code RenderNode} layer caching is enabled for this
     * collection.
     *
     * @return {@code true} if fling layer caching is enabled, {@code false} otherwise
     */
    public boolean isFlingLayerCachingEnabled() {
        return mFlingLayerCachingEnabled;
    }

    /**
     * Returns the exact count of child views currently holding a live cached fling display list.
     *
     * <p>Returns {@code 0} when fling layer caching is disabled, on API levels below 29, while
     * idle, dragging, snapping, detached, invisible, disabled, under {@code SEVERE} thermal
     * throttling or reduced-motion settings, or after any teardown trigger.
     *
     * @return number of child views currently holding a live cached fling layer
     */
    public int getCachedFlingLayerCount() {
        return mFlingLayerCache == null ? 0 : mFlingLayerCache.getLiveLayerCount();
    }

    /**
     * Installs or clears an optional sink notified of transient scroll-burst workload increases
     * (post-idle touch-downs, fast fling launches, and programmatic jumps).
     *
     * <p>The default sink is {@code null}, in which case workload hinting incurs a single null
     * check with zero allocations. The caller owns the lifecycle of any installed sink (including
     * closing native resources such as {@code mobi.parchment.adpf.AdpfWorkloadHintSink} when the
     * host screen is destroyed).
     *
     * @param sink workload hint sink to receive burst notifications, or {@code null} to disable
     */
    public void setWorkloadHintSink(@Nullable final WorkloadHintSink sink) {
        mWorkloadHintSink = sink;
    }

    /**
     * Returns the currently installed workload hint sink, or {@code null} if none is set.
     *
     * @return installed workload hint sink, or {@code null}
     */
    @Nullable
    public WorkloadHintSink getWorkloadHintSink() {
        return mWorkloadHintSink;
    }

    /**
     * Enables or disables optional GPU workload-increase hints on transient scroll bursts and
     * explicit GPU burst notifications (for example, shader masking, multi-plane parallax, or 3D
     * card transforms). Disabled by default so existing CPU-only hinting remains unchanged.
     *
     * @param enabled {@code true} to include GPU workload hints when a {@link WorkloadHintSink} is
     *     installed, {@code false} for CPU-only hints
     */
    public void setGpuWorkloadHintsEnabled(final boolean enabled) {
        mGpuWorkloadHintsEnabled = enabled;
    }

    /**
     * Returns whether optional GPU workload-increase hints are enabled for this collection.
     *
     * @return {@code true} when GPU workload hints are enabled, {@code false} otherwise
     */
    public boolean isGpuWorkloadHintsEnabled() {
        return mGpuWorkloadHintsEnabled;
    }

    /**
     * Emits an optional GPU-only workload-increase burst hint to the installed {@link
     * WorkloadHintSink} when {@link #isGpuWorkloadHintsEnabled()} is {@code true} and the
     * collection is active, visible, enabled, non-empty, non-passive, outside cooldown, and not
     * under {@code SEVERE} thermal throttling.
     *
     * @param durationNanos nonnegative expected GPU burst duration in nanoseconds ({@code 0L} when
     *     unspecified)
     * @throws IllegalArgumentException if {@code durationNanos} is negative
     */
    public void notifyGpuWorkloadIncrease(final long durationNanos) {
        if (durationNanos < 0L) {
            throw new IllegalArgumentException(
                    "GPU workload duration must be nonnegative: " + durationNanos);
        }
        if (!mGpuWorkloadHintsEnabled) {
            return;
        }
        final long nowNanos = nowFrameTimeNanos();
        final ThermalGovernor.Tier thermalTier = mThermalGovernor.update(nowNanos);
        if (!canDispatchWorkloadHint(thermalTier, nowNanos)) {
            return;
        }
        final WorkloadHintSink sink = mWorkloadHintSink;
        mHasLastWorkloadHint = true;
        mLastWorkloadHintNanos = nowNanos;
        sink.notifyGpuWorkloadIncrease(true, durationNanos);
    }

    @Override
    public void onDescendantInvalidated(@NonNull final View child, @NonNull final View target) {
        if (mFlingLayerCache != null && !(mOffsettingChild == child && child == target)) {
            if (mFlingLayerCache.onDescendantInvalidated(child)) {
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
        if (layerType == View.LAYER_TYPE_SOFTWARE) {
            discardFlingLayers(false);
        }
    }

    private void ensureFlingLayerCacheAttached() {
        if (!mFlingLayerCachingEnabled) {
            return;
        }
        if (mFlingLayerCache == null) {
            mFlingLayerCache =
                    new FlingLayerCache(
                            getContext(), FlingLayerCache.defaultLayerFactory(), mHostCallbacks);
        }
        mFlingLayerCache.attach();
        if (!mFlingLayerCache.isSupported()) {
            return;
        }
        final int count = getChildCount();
        for (int index = 0; index < count; index++) {
            mFlingLayerCache.onChildAttached(getChildAt(index));
        }
    }

    private void detachFlingLayerCache() {
        if (mFlingLayerCache == null) {
            return;
        }
        mFlingLayerCache.deactivateAndDiscard(true);
        mFlingLayerCache.detach();
        mFlingLayerCache = null;
    }

    private void discardFlingLayers(final boolean clearSlots) {
        if (mFlingLayerCache == null) {
            return;
        }
        final boolean discarded = mFlingLayerCache.deactivateAndDiscard(clearSlots);
        if (discarded) {
            if (mInLayoutFrame) {
                mChildrenChanged = true;
            } else {
                invalidate();
            }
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

    final CollectionEdges edges() {
        return mEdges;
    }

    /**
     * Installs or clears an opt-in per-item visual transform policy invoked after each layout and
     * scroll frame.
     *
     * <p>Passing {@code null} restores all currently attached child views via {@link
     * ItemMotionPolicy#reset(View)} and removes the motion observer so the default collection path
     * carries zero overhead.
     *
     * @param policy motion policy to apply, or {@code null} to disable
     */
    @MainThread
    public void setItemMotionPolicy(@Nullable final ItemMotionPolicy policy) {
        if (mItemMotionPolicy == policy) {
            return;
        }
        final ItemMotionPolicy previous = mItemMotionPolicy;
        if (previous != null) {
            resetAllItemMotion(previous);
        }
        mItemMotionPolicy = policy;
        if (policy == null) {
            if (mItemMotionPreference != null) {
                if (isAttachedToWindow()) {
                    mItemMotionPreference.stop();
                }
                mItemMotionPreference = null;
            }
            invalidate();
            return;
        }
        if (mItemMotionPreference == null) {
            mItemMotionPreference = new ParallaxMotionPreference(this);
            if (isAttachedToWindow()) {
                mItemMotionPreference.observe();
            }
        } else {
            mItemMotionPreference.onChange(false);
        }
        setSubpixelOffset(0f);
        clearDragPredictionAndInvalidateIfNeeded();
        applyItemMotionPolicyIfNeeded();
        invalidate();
    }

    /**
     * Returns the currently installed per-item motion policy, or {@code null} if none is set.
     *
     * @return active {@link ItemMotionPolicy}, or {@code null}
     */
    @Nullable
    public ItemMotionPolicy getItemMotionPolicy() {
        return mItemMotionPolicy;
    }

    /** Re-evaluates the active {@link ItemMotionPolicy} across all attached child views. */
    @MainThread
    public void refreshItemMotion() {
        if (mItemMotionPolicy == null) {
            return;
        }
        if (mItemMotionPreference != null) {
            mItemMotionPreference.onChange(false);
        }
        applyItemMotionPolicyIfNeeded();
        invalidate();
    }

    final void onItemTransitionsEnded() {
        if (mItemMotionPolicy != null && isAttachedToWindow()) {
            applyItemMotionPolicyIfNeeded();
            invalidate();
        }
    }

    private void resetAllItemMotion(@NonNull final ItemMotionPolicy policy) {
        final LayoutManager<Cell> layoutManager =
                mAdapterViewInitializer != null ? mAdapterViewInitializer.getLayoutManager() : null;
        final View pinnedHeading = layoutManager != null ? layoutManager.getPinnedHeading() : null;
        final int count = getChildCount();
        for (int index = 0; index < count; index++) {
            final View child = getChildAt(index);
            if (child != null && child != pinnedHeading) {
                policy.reset(child);
            }
        }
        mLastSkippedPinnedHeading = null;
        mHasAppliedItemMotion = false;
        clearMotionSpatialState();
    }

    private void clearMotionSpatialState() {
        mMotionChildCount = 0;
        mHasMotionDrawOrder = false;
        mHasMotionOverlay = false;
        mHasMotionCulling = false;
        updateChildrenDrawingOrderEnabled();
    }

    private void ensureMotionBuffers(final int count) {
        if (mMotionDrawOrder.length < count) {
            final int capacity = Math.max(count, 8);
            mMotionDrawOrder = new int[capacity];
            mMotionZBuffer = new float[capacity];
            mMotionDimBuffer = new float[capacity];
            mMotionSpecularBuffer = new float[capacity];
            mMotionCulledBuffer = new boolean[capacity];
        }
    }

    private float resolveItemMotionVelocity(final boolean skipVelocity) {
        if (skipVelocity || mAdapterViewInitializer == null) {
            return 0f;
        }
        final ChildTouchGestureListener touchListener =
                mAdapterViewInitializer.getChildTouchListener();
        if (touchListener == null) {
            return 0f;
        }
        if (touchListener.getState() == AdapterAnimator.State.scrolling) {
            return mTrajectoryPredictor != null
                    ? (float) mTrajectoryPredictor.dragVelocityPxPerSec()
                    : 0f;
        }
        return touchListener.currentSignedVelocityPxPerSec();
    }

    private void applyItemMotionPolicyIfNeeded() {
        final ItemMotionPolicy policy = mItemMotionPolicy;
        if (policy == null || mAdapterViewInitializer == null) {
            return;
        }
        final int count = getChildCount();
        if (count == 0) {
            mLastSkippedPinnedHeading = null;
            clearMotionSpatialState();
            return;
        }
        final LayoutManager<Cell> layoutManager = mAdapterViewInitializer.getLayoutManager();
        if (layoutManager == null) {
            return;
        }
        final boolean vertical = layoutManager.isVerticalScroll();
        final boolean axisReversed = layoutManager.getScrollDirectionManager().reversed();
        final int viewportStart = vertical ? getPaddingTop() : getPaddingLeft();
        final int viewportEnd =
                vertical ? getHeight() - getPaddingBottom() : getWidth() - getPaddingRight();
        final boolean reducedMotion = isItemMotionReduced();
        final View pinnedHeading = layoutManager.getPinnedHeading();
        if (pinnedHeading != null
                && pinnedHeading != mLastSkippedPinnedHeading
                && mHasAppliedItemMotion) {
            final float savedElevation = pinnedHeading.getElevation();
            policy.reset(pinnedHeading);
            if (pinnedHeading.getElevation() != savedElevation) {
                pinnedHeading.setElevation(savedElevation);
            }
        }
        mLastSkippedPinnedHeading = pinnedHeading;
        if (policy instanceof SpatialMotionPolicy) {
            applySpatialMotionPolicy(
                    (SpatialMotionPolicy) policy,
                    count,
                    viewportStart,
                    viewportEnd,
                    vertical,
                    axisReversed,
                    reducedMotion,
                    pinnedHeading);
            return;
        }
        if (mMotionChildCount != 0
                || mHasMotionDrawOrder
                || mHasMotionOverlay
                || mHasMotionCulling) {
            clearMotionSpatialState();
        }
        final InternalItemMotionPolicy internalPolicy =
                policy instanceof InternalItemMotionPolicy
                        ? (InternalItemMotionPolicy) policy
                        : null;
        final float velocity = resolveItemMotionVelocity(internalPolicy != null);
        final ItemTransitions itemTransitions = mItemTransitions;
        final CardDeckTouchController cardDeck = mCardDeckController;
        if (internalPolicy != null) {
            final float viewportExtent = Math.max(0f, (float) (viewportEnd - viewportStart));
            final float halfViewport = viewportExtent * 0.5f;
            final float viewportCenter = viewportStart + halfViewport;
            for (int index = 0; index < count; index++) {
                final View child = getChildAt(index);
                if (child == null
                        || child == pinnedHeading
                        || (itemTransitions != null && itemTransitions.isAnimating(child))
                        || (cardDeck != null
                                && (cardDeck.isControllingChild(child)
                                        || cardDeck.isParkedDismissedChild(child)))) {
                    continue;
                }
                final float childStart = vertical ? child.getTop() : child.getLeft();
                final float childEnd = vertical ? child.getBottom() : child.getRight();
                final float childExtent = Math.max(0f, childEnd - childStart);
                final float centerDistance = (childStart + (childExtent * 0.5f)) - viewportCenter;
                final float normalized =
                        halfViewport > 0f
                                ? ItemMotionPose.clampProgress(centerDistance / halfViewport)
                                : 0f;
                internalPolicy.applyRaw(child, normalized, centerDistance, vertical, reducedMotion);
                mHasAppliedItemMotion = true;
            }
            return;
        }
        for (int index = 0; index < count; index++) {
            final View child = getChildAt(index);
            if (child == null
                    || child == pinnedHeading
                    || (itemTransitions != null && itemTransitions.isAnimating(child))
                    || (cardDeck != null
                            && (cardDeck.isControllingChild(child)
                                    || cardDeck.isParkedDismissedChild(child)))) {
                continue;
            }
            final int position = getPositionForView(child);
            final ItemMotionPose pose =
                    ItemMotionPose.measureForChild(
                            child,
                            position,
                            viewportStart,
                            viewportEnd,
                            vertical,
                            velocity,
                            reducedMotion);
            policy.apply(child, pose);
            mHasAppliedItemMotion = true;
        }
    }

    private void applySpatialMotionPolicy(
            @NonNull final SpatialMotionPolicy spatialPolicy,
            final int count,
            final int viewportStart,
            final int viewportEnd,
            final boolean vertical,
            final boolean axisReversed,
            final boolean reducedMotion,
            @Nullable final View pinnedHeading) {
        ensureMotionBuffers(count);
        final MotionTransform3D.InternalSpatialEvaluator internalEvaluator =
                spatialPolicy instanceof MotionTransform3D.InternalSpatialEvaluator
                        ? (MotionTransform3D.InternalSpatialEvaluator) spatialPolicy
                        : null;
        final float velocity = resolveItemMotionVelocity(internalEvaluator != null);
        final float viewportExtent = Math.max(0f, (float) (viewportEnd - viewportStart));
        final float halfViewport = viewportExtent * 0.5f;
        final float viewportCenter = viewportStart + halfViewport;
        final float density = ItemMotionPose.displayDensity(this);
        final ItemTransitions itemTransitions = mItemTransitions;
        final CardDeckTouchController cardDeck = mCardDeckController;
        final MotionTransform3D scratch = mMotionScratch;
        final View focusedChild = getFocusedChild();

        int pinnedIndex = -1;
        int focusedIndex = -1;
        float maxNonPinnedZ = Float.NEGATIVE_INFINITY;
        boolean hasOverlay = false;
        boolean hasCulling = false;
        boolean hasFirstNonPinnedZ = false;
        float firstNonPinnedZ = 0f;
        boolean hasVaryingZ = false;

        for (int index = 0; index < count; index++) {
            final View child = getChildAt(index);
            mMotionDrawOrder[index] = index;
            if (child == null || child == pinnedHeading) {
                if (child == pinnedHeading) {
                    pinnedIndex = index;
                }
                mMotionZBuffer[index] = Float.POSITIVE_INFINITY;
                mMotionDimBuffer[index] = 0f;
                mMotionSpecularBuffer[index] = 0f;
                mMotionCulledBuffer[index] = false;
                continue;
            }
            if (cardDeck != null && cardDeck.isParkedDismissedChild(child)) {
                mMotionZBuffer[index] = Float.NEGATIVE_INFINITY;
                mMotionDimBuffer[index] = 0f;
                mMotionSpecularBuffer[index] = 0f;
                mMotionCulledBuffer[index] = true;
                hasCulling = true;
                if (!hasFirstNonPinnedZ) {
                    hasFirstNonPinnedZ = true;
                    firstNonPinnedZ = Float.NEGATIVE_INFINITY;
                } else if (Float.compare(Float.NEGATIVE_INFINITY, firstNonPinnedZ) != 0) {
                    hasVaryingZ = true;
                }
                continue;
            }
            if (itemTransitions != null && itemTransitions.isAnimating(child)) {
                mMotionZBuffer[index] = 0f;
                mMotionDimBuffer[index] = 0f;
                mMotionSpecularBuffer[index] = 0f;
                mMotionCulledBuffer[index] = false;
                if (!hasFirstNonPinnedZ) {
                    hasFirstNonPinnedZ = true;
                    firstNonPinnedZ = 0f;
                } else if (Float.compare(0f, firstNonPinnedZ) != 0) {
                    hasVaryingZ = true;
                }
                continue;
            }
            final boolean controlledByCardDeck =
                    cardDeck != null && cardDeck.isControllingChild(child);
            scratch.reset();
            final int position = getPositionForView(child);
            if (internalEvaluator != null) {
                final float childStart = vertical ? child.getTop() : child.getLeft();
                final float childEnd = vertical ? child.getBottom() : child.getRight();
                final float childExtent = Math.max(0f, childEnd - childStart);
                final float centerDistance = (childStart + (childExtent * 0.5f)) - viewportCenter;
                final float normalized =
                        halfViewport > 0f
                                ? ItemMotionPose.clampProgress(centerDistance / halfViewport)
                                : 0f;
                internalEvaluator.evaluateRawWithContext(
                        position,
                        normalized,
                        centerDistance,
                        viewportExtent,
                        childExtent,
                        vertical,
                        reducedMotion,
                        axisReversed,
                        density,
                        scratch);
            } else {
                final ItemMotionPose pose =
                        ItemMotionPose.measureForChild(
                                child,
                                position,
                                viewportStart,
                                viewportEnd,
                                vertical,
                                velocity,
                                reducedMotion);
                spatialPolicy.evaluate(pose, scratch);
            }
            if (!controlledByCardDeck) {
                scratch.applyToView(child, density);
            }
            mHasAppliedItemMotion = true;

            final float zOrder = scratch.getZOrder();
            final float dimAlpha = scratch.getDimAlpha();
            final float specular = scratch.getSpecularIntensity();
            final boolean culled = !controlledByCardDeck && !scratch.isVisible();

            mMotionZBuffer[index] = zOrder;
            mMotionDimBuffer[index] = dimAlpha;
            mMotionSpecularBuffer[index] = specular;
            mMotionCulledBuffer[index] = culled;

            if (!culled) {
                if (zOrder > maxNonPinnedZ) {
                    maxNonPinnedZ = zOrder;
                }
                if (child == focusedChild && !controlledByCardDeck) {
                    focusedIndex = index;
                }
            }
            if (dimAlpha > 0f || specular > 0f) {
                hasOverlay = true;
            }
            if (culled) {
                hasCulling = true;
            }
            if (!hasFirstNonPinnedZ) {
                hasFirstNonPinnedZ = true;
                firstNonPinnedZ = zOrder;
            } else if (Float.compare(zOrder, firstNonPinnedZ) != 0) {
                hasVaryingZ = true;
            }
        }

        if (focusedIndex >= 0 && maxNonPinnedZ > Float.NEGATIVE_INFINITY) {
            final float boostedZ = Math.max(mMotionZBuffer[focusedIndex], maxNonPinnedZ + 1f);
            if (Float.compare(boostedZ, mMotionZBuffer[focusedIndex]) != 0) {
                mMotionZBuffer[focusedIndex] = boostedZ;
                if (count > 1) {
                    hasVaryingZ = true;
                }
            }
        }

        if (hasOverlay && mMotionOverlayPaint == null) {
            final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setStyle(Paint.Style.FILL);
            mMotionOverlayPaint = paint;
        }

        mMotionChildCount = count;
        mHasMotionOverlay = hasOverlay;
        mHasMotionCulling = hasCulling;

        final boolean needsDrawOrder = hasVaryingZ && count > 1;
        if (needsDrawOrder) {
            for (int i = 1; i < count; i++) {
                final int keyIndex = mMotionDrawOrder[i];
                final float keyZ = mMotionZBuffer[keyIndex];
                int j = i - 1;
                while (j >= 0 && mMotionZBuffer[mMotionDrawOrder[j]] > keyZ) {
                    mMotionDrawOrder[j + 1] = mMotionDrawOrder[j];
                    j--;
                }
                mMotionDrawOrder[j + 1] = keyIndex;
            }
            if (pinnedIndex >= 0 && mMotionDrawOrder[count - 1] != pinnedIndex) {
                int pos = -1;
                for (int i = 0; i < count; i++) {
                    if (mMotionDrawOrder[i] == pinnedIndex) {
                        pos = i;
                        break;
                    }
                }
                if (pos >= 0) {
                    System.arraycopy(
                            mMotionDrawOrder, pos + 1, mMotionDrawOrder, pos, count - 1 - pos);
                    mMotionDrawOrder[count - 1] = pinnedIndex;
                }
            }
        }
        mHasMotionDrawOrder = needsDrawOrder;
        updateChildrenDrawingOrderEnabled();
    }

    private boolean isItemMotionReduced() {
        final ParallaxMotionPreference preference = mItemMotionPreference;
        if ((preference != null && !preference.isEnabled())
                || ItemMotionPose.isAnimatorGloballyDisabled()) {
            return true;
        }
        if (preference != null) {
            return false;
        }
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.O
                && ItemMotionPose.isSystemReducedMotion(getContext());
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
        final WorkingRangeSpec validated = Objects.requireNonNull(spec, "spec");
        mWorkingRangeSpec = validated;
        mWorkingRangeTracker.setSpec(validated);
        mAdapterViewInitializer
                .getAdapterViewManager()
                .setPreparationCapacity(validated.getMaxConcurrentPreparations());
        final ThermalGovernor.Tier tier = mThermalGovernor.tier();
        sceneLayout()
                .setDisplayListWarmupEnabled(
                        validated.isDisplayListWarmupEnabled()
                                && tier == ThermalGovernor.Tier.NOMINAL);
        if (!mPassive && mInLayoutFrame) {
            mWorkingRangeSpecDirtyInLayout = true;
        } else if (!mPassive && (isLaidOut() || hasDrawnCells()) && !isLayoutRequested()) {
            refreshWorkingRangeNow(tier);
        }
    }

    /**
     * Returns the active concentric working-range specification.
     *
     * @return current immutable {@link WorkingRangeSpec}
     */
    @NonNull
    public WorkingRangeSpec getWorkingRangeSpec() {
        return mWorkingRangeSpec;
    }

    /**
     * Subscribes to concentric working-range transitions ({@link WorkingRangeTier#PRELOAD}, {@link
     * WorkingRangeTier#DISPLAY}, and {@link WorkingRangeTier#TRAILING}) and predicted fling landing
     * zones. If this collection is already laid out, the current snapshot is delivered immediately
     * to {@code listener}.
     *
     * @param listener working-range observer
     * @return closeable subscription handle
     * @throws NullPointerException if {@code listener} is {@code null}
     */
    @NonNull
    public WorkingRangeSubscription observeWorkingRange(
            @NonNull final OnWorkingRangeListener listener) {
        Objects.requireNonNull(listener, "listener");
        final boolean laidOut = (isLaidOut() || hasDrawnCells()) && !isLayoutRequested();
        if (laidOut && !mWorkingRangeTracker.hasSubscribers()) {
            if (mPassive) {
                dispatchPassiveWorkingRange(
                        mThermalGovernor.tier(), 0, null, 0, WorkingRangeSnapshot.EMPTY_POSITION);
            } else {
                refreshWorkingRangeNow(mThermalGovernor.tier());
            }
        }
        final WorkingRangeSubscription subscription = mWorkingRangeTracker.subscribe(listener);
        if (laidOut) {
            mWorkingRangeTracker.deliverInitialSnapshot(subscription, this);
        }
        return subscription;
    }

    /**
     * Sets the maximum number of adjacent items to prepare after a frame (0, 1 or 2). A second item
     * is considered only by the built-in patterned viewport and uses the same cache budget.
     *
     * @param count number of adjacent items to prefetch ({@code 0}, {@code 1}, or {@code 2})
     */
    public void setItemPrefetchCount(final int count) {
        if (count < 0 || count > 2) {
            throw new IllegalArgumentException("Item prefetch count must be between 0 and 2");
        }
        mConfiguredPrefetchCount = count;
        applyEffectivePrefetchCount(mThermalGovernor.tier(), true);
    }

    private void applyEffectivePrefetchCount(
            final ThermalGovernor.Tier tier, final boolean forceReset) {
        final boolean tierChanged = tier != mLastAppliedThermalTier;
        mLastAppliedThermalTier = tier;
        final LayoutManager<Cell> layout = mAdapterViewInitializer.getLayoutManager();
        final AdapterViewManager recycler = mAdapterViewInitializer.getAdapterViewManager();
        layout.setDisplayListWarmupEnabled(
                mWorkingRangeSpec.isDisplayListWarmupEnabled()
                        && tier == ThermalGovernor.Tier.NOMINAL);
        if (tier == ThermalGovernor.Tier.SEVERE) {
            layout.clearPlannedCandidates();
            layout.clearPassivePrefetchScenes();
            layout.clearSettlingLandingZone();
            recycler.cancelAllPreparedJobs();
            cancelPrefetch();
            clearDragPredictionAndInvalidateIfNeeded();
            discardFlingLayers(false);
        }
        final int effective = ThermalGovernor.clampPrefetchCount(tier, mConfiguredPrefetchCount);
        if (forceReset || effective != mEffectivePrefetchCount) {
            mEffectivePrefetchCount = effective;
            recycler.setPrefetchCount(effective);
            if (effective > 0) {
                recycler.setPreparationCapacity(mWorkingRangeSpec.getMaxConcurrentPreparations());
            }
            cancelPrefetch();
            mPrefetch = effective == 0 ? null : AdjacentPrefetch.create(this, layout);
        }
        if (tierChanged
                && !mPassive
                && !mInLayoutFrame
                && (isLaidOut() || hasDrawnCells())
                && !isLayoutRequested()
                && (mWorkingRangeTracker.hasSubscribers() || mEffectivePrefetchCount > 0)) {
            refreshWorkingRangeNow(tier);
        }
    }

    /**
     * Installs a parent connection for finger-up fling frames. Passing null removes it.
     *
     * @param connection nested fling bridge, or {@code null} to disconnect
     */
    public void setNestedFlingConnection(final NestedFlingConnection connection) {
        mNestedDrag.setFlingConnection(connection);
    }

    @Override
    public void setNestedScrollingEnabled(final boolean enabled) {
        if (!enabled && mNestedDrag != null) mNestedDrag.stopFling();
        super.setNestedScrollingEnabled(enabled);
    }

    private void cancelPrefetch() {
        if (mPrefetch != null) mPrefetch.cancel();
    }

    @Override
    public void setFocusable(final boolean focusable) {
        setLegacyFocusable(focusable);
    }

    @Override
    public void setFocusable(final int focusable) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            setModernFocusable(focusable);
            return;
        }
        final boolean enabled = focusable != LEGACY_NOT_FOCUSABLE;
        setLegacyFocusable(enabled);
    }

    private void setLegacyFocusable(final boolean focusable) {
        mKeyboardFocusable = focusable;
        mAutomaticFocus = false;
        if (!focusable) mTouchFocusable = false;
        super.setFocusable(focusable);
    }

    private void setModernFocusable(final int focusable) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        final boolean notFocusable = focusable == NOT_FOCUSABLE;
        final boolean keyboardFocusable = !notFocusable;
        final boolean automaticFocus = focusable == FOCUSABLE_AUTO;
        mKeyboardFocusable = keyboardFocusable;
        mAutomaticFocus = automaticFocus;
        if (notFocusable) mTouchFocusable = false;
        super.setFocusable(focusable);
    }

    @Override
    public void setFocusableInTouchMode(final boolean focusable) {
        mTouchFocusable = focusable;
        if (focusable) {
            mKeyboardFocusable = true;
            mAutomaticFocus = false;
        }
        super.setFocusableInTouchMode(focusable);
    }

    private void refreshAdapterFocus() {
        super.setFocusableInTouchMode(mTouchFocusable);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && mAutomaticFocus) {
            super.setFocusable(FOCUSABLE_AUTO);
        } else {
            super.setFocusable(mKeyboardFocusable);
        }
    }

    @Override
    public void setAdapter(final ADAPTER adapter) {
        replaceAdapterInternal(adapter, false);
    }

    /**
     * Replaces the active adapter, optionally preserving detached recycled views when the new
     * adapter shares the same view type layout contract.
     *
     * <p>Pass {@code true} for {@code preserveRecycledViews} only when the outgoing and incoming
     * adapters produce compatible view hierarchies for every view type and report the same {@link
     * Adapter#getViewTypeCount()}. When {@code false}, or when either adapter is {@code null} or
     * their view type counts differ, recycled views are cleared as in {@link #setAdapter(Adapter)}.
     *
     * @param adapter new adapter, or {@code null}
     * @param preserveRecycledViews {@code true} to retain compatible detached scrap views across
     *     the swap
     */
    public void swapAdapter(final ADAPTER adapter, final boolean preserveRecycledViews) {
        replaceAdapterInternal(adapter, preserveRecycledViews);
    }

    private void replaceAdapterInternal(
            final ADAPTER adapter, final boolean preserveRecycledViews) {
        if (mCheckedItems != null) CheckedItems.requireKeys(adapter);
        mAttachAnimationLayoutOnly = false;
        mCleanPreAttachLayout = false;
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
        if (!isAttachedToWindow() && mPreservedInParentBoundCache && !preserve) {
            teardownPreservedParentBoundCache();
        } else {
            final boolean wasPreserved = mPreservedInParentBoundCache;
            clearParentBoundCacheState();
            if (wasPreserved && !isAttachedToWindow()) {
                layoutForReset.markDetached();
            }
        }
        mNestedDrag.stopFling();
        cancelPrefetch();
        mTrajectoryPredictor.reset();
        mTouchPredictionController.reset();
        mHasCoalescedDragPending = false;
        mStagedDragPredictionOffset = 0f;
        mAdapterViewInitializer.getChildTouchListener().clearPendingScrollDisplacement();
        clearDragPredictionAndInvalidateIfNeeded();
        discardFlingLayers(true);
        layoutForReset.clearSettlingLandingZone();
        layoutForReset.clearPlannedCandidates();
        layoutForReset.clearPassivePrefetchScenes();
        mAdapterViewInitializer.getAdapterViewManager().cancelAllPreparedJobs();
        mWorkingRangeTracker.clear(this);
        cancelScrollAccessibilityEvent();
        cancelItemInteractions();
        clearScrollItems();
        mHasPendingVsyncFrame = false;
        mWasMovingForWorkloadHint = false;
        clearPendingProgrammaticJumpVote();
        setSubpixelOffset(0f);
        mFrameRateController.onIdle();
        mAdapterViewInitializer.getChildTouchListener().cancelItemSeek();
        mAdapter = adapter;
        final LayoutManager<Cell> layoutManager = mAdapterViewInitializer.getLayoutManager();
        if (!layoutManager.replaceAdapter(adapter, preserve)) {
            return;
        }
        mHasPendingDataSetChange = true;
        if (mCheckedItems != null) mCheckedItems.updated(null);
        sceneDataChanged();

        refreshAdapterFocus();
        updateTheEmptyViewVisibility();
        requestLayoutForCollection();
    }

    final void onAdapterDataSetChanged() {
        mHasPendingDataSetChange = true;
        mCleanPreAttachLayout = false;
        mAttachAnimationLayoutOnly = false;
        mAdapterViewInitializer.getChildTouchListener().updateTrackedPosition(this, null);
        clearScrollItems();
        if (mCheckedItems != null) mCheckedItems.updated(null);
        mNestedDrag.stopFling();
        cancelPrefetch();
        mTrajectoryPredictor.reset();
        mTouchPredictionController.reset();
        mHasCoalescedDragPending = false;
        mStagedDragPredictionOffset = 0f;
        mAdapterViewInitializer.getChildTouchListener().clearPendingScrollDisplacement();
        setDragPredictionOffset(0f);
        discardFlingLayers(true);
        final LayoutManager<Cell> layoutForChange = mAdapterViewInitializer.getLayoutManager();
        layoutForChange.setDragAdmissionMargins(0, 0);
        layoutForChange.clearSettlingLandingZone();
        layoutForChange.clearPlannedCandidates();
        layoutForChange.clearPassivePrefetchScenes();
        mAdapterViewInitializer.getAdapterViewManager().cancelAllPreparedJobs();
        cancelScrollAccessibilityEvent();
        cancelItemInteractions();
        refreshAdapterFocus();
        updateTheEmptyViewVisibility();
        requestLayout();
        invalidate();
    }

    private void updateTheEmptyViewVisibility() {
        final View emptyView = getEmptyView();
        if (emptyView == null) {
            return;
        }

        final ADAPTER adapter = getAdapter();
        final boolean hasNoAdapter = adapter == null;
        final boolean isEmpty = hasNoAdapter || adapter.isEmpty();
        if (isEmpty) {
            showTheEmptyView(emptyView);
            return;
        }
        hideTheEmptyView(emptyView);
    }

    private void showTheEmptyView(final View emptyView) {
        emptyView.setVisibility(View.VISIBLE);
        setVisibility(View.GONE);
    }

    private void hideTheEmptyView(final View emptyView) {
        emptyView.setVisibility(View.GONE);
        setVisibility(View.VISIBLE);
    }

    @Override
    protected void onMeasure(final int widthMeasureSpec, final int heightMeasureSpec) {
        final int width = MeasureSpec.getSize(widthMeasureSpec);
        final int height = MeasureSpec.getSize(heightMeasureSpec);
        setMeasuredDimension(width, height);

        final LayoutManager<Cell> layoutManager = mAdapterViewInitializer.getLayoutManager();
        if (layoutManager == null) return;

        if (!mPassive && mPreservedReattachLayoutOnly) {
            if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY
                    && MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY
                    && width == mCachedBoundWidth
                    && height == mCachedBoundHeight
                    && getPaddingLeft() == mCachedBoundPaddingLeft
                    && getPaddingTop() == mCachedBoundPaddingTop
                    && getPaddingRight() == mCachedBoundPaddingRight
                    && getPaddingBottom() == mCachedBoundPaddingBottom
                    && matchesCachedBoundEnvironment()
                    && !hasChildLayoutRequested()) {
                return;
            }
            mPreservedReattachLayoutOnly = false;
        }

        final AdapterViewManager recycler = mAdapterViewInitializer.getAdapterViewManager();
        if (mSceneHost == null && !mPassive && AdapterViewManager.rows(recycler) == null) {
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

    @Override
    protected void onVisibilityChanged(final View changedView, final int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == View.GONE
                && mAdapterViewInitializer != null
                && !mDetachedViews.isEmpty()) {
            cleanupPendingDetachedViews();
        }
        if (visibility != View.VISIBLE || !isShown()) {
            if (mTouchPredictionController != null) {
                mTouchPredictionController.reset();
            }
            clearDragPredictionAndInvalidateIfNeeded();
            discardFlingLayers(false);
            if (mPendingProgrammaticJumpVote) {
                clearPendingProgrammaticJumpVote();
                if (mAdapterViewInitializer != null
                        && !mPointerDown
                        && currentScrollState() == ScrollState.idle) {
                    mFrameRateController.onIdle();
                }
            }
        }
    }

    @Override
    protected void onWindowVisibilityChanged(final int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility != View.VISIBLE) {
            discardFlingLayers(false);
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
            final int measuredWidth = scrollDirectionManager.toWidth(size, breadth);
            final int measuredHeight = scrollDirectionManager.toHeight(size, breadth);
            setMeasuredDimension(measuredWidth, measuredHeight);
            completed = true;
        } finally {
            mInMeasurePass = previousInMeasure;
            if (!completed && !mDetachedViews.isEmpty()) {
                cleanupPendingDetachedViews();
            }
        }
    }

    /**
     * Enables long-press reorder and cross-axis swipes. Pass null to disable both.
     *
     * @param listener item gesture handler, or {@code null} to disable
     */
    public void setOnItemGestureListener(final OnItemGestureListener listener) {
        if (mItemGestures != null) mItemGestures.cancel();
        final LayoutManager<Cell> layout = mAdapterViewInitializer.getLayoutManager();
        mItemGestures = listener == null ? null : new ItemGestures(this, listener, layout);
        sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED);
    }

    /**
     * Programmatically reorders the item at {@code fromPosition} to {@code toPosition} through the
     * installed {@link OnItemGestureListener}, when both positions are enabled and dragging is
     * permitted for {@code fromPosition}.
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
            if (mEdges != null) mEdges.finish();
            cancelItemInteractions();
            cancelActiveTouchOnDisable();
            discardFlingLayers(false);
        }
        super.setEnabled(enabled);
    }

    private void cancelActiveTouchOnDisable() {
        final AdapterViewInitializer<Cell> initializer = mAdapterViewInitializer;
        if (initializer == null) {
            return;
        }
        final LayoutManager<Cell> layoutManager = initializer.getLayoutManager();
        if (layoutManager != null) {
            layoutManager.clearPressedView();
        }
        final ChildTouchGestureListener listener = initializer.getChildTouchListener();
        listener.clearInitialTouchView();
        final boolean activeTouch =
                mPointerDown
                        || listener.isAFingerDown()
                        || mHasCoalescedDragPending
                        || mMultiPointerThisGesture
                        || hasNestedScrollingParent();
        if (!activeTouch) {
            return;
        }
        mTouchPredictionController.reset();
        mHasCoalescedDragPending = false;
        mStagedDragPredictionOffset = 0f;
        sceneLayout().setDragAdmissionMargins(0, 0);
        clearDragPredictionAndInvalidateIfNeeded();
        listener.clearPendingScrollDisplacement();
        if (mDispatchingTouch) {
            mDiscardTouchUntilDown = true;
            return;
        }
        final long now = SystemClock.uptimeMillis();
        final MotionEvent cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0, 0, 0);
        try {
            dispatchCollectionTouch(cancel);
        } finally {
            cancel.recycle();
        }
        mDiscardTouchUntilDown = true;
    }

    final void cancelForGridReflow() {
        if (mItemTransitions != null) mItemTransitions.cancel();
        cancelTouchMotion();
    }

    private void cancelTouchMotion() {
        final ChildTouchGestureListener listener = mAdapterViewInitializer.getChildTouchListener();
        final boolean wasMoving =
                currentScrollState() != ScrollState.idle
                        || mHasCoalescedDragPending
                        || mWasMovingForWorkloadHint;
        final boolean hadActiveEdges = mEdges.isActive();
        final boolean activeGesture =
                mPointerDown
                        || listener.isAFingerDown()
                        || mHasCoalescedDragPending
                        || mMultiPointerThisGesture;
        if (wasMoving) {
            mWasMovingForWorkloadHint = true;
        }
        cancelPrefetch();
        mTouchPredictionController.reset();
        mHasCoalescedDragPending = false;
        mStagedDragPredictionOffset = 0f;
        sceneLayout().setDragAdmissionMargins(0, 0);
        clearDragPredictionAndInvalidateIfNeeded();
        discardFlingLayers(false);
        if (mItemGestures != null) mItemGestures.cancel();
        if (mDragRangeSelectController != null) mDragRangeSelectController.cancelActiveSelection();
        mNestedDrag.stopFling();
        listener.clearPendingScrollDisplacement();
        listener.discreteScroll(0);
        if (activeGesture) {
            final long now = SystemClock.uptimeMillis();
            final MotionEvent cancel =
                    MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0, 0, 0);
            try {
                dispatchCollectionTouch(cancel);
            } finally {
                cancel.recycle();
            }
            mDiscardTouchUntilDown = true;
        } else if (wasMoving || hadActiveEdges) {
            mEdges.release();
            if (currentScrollState() == ScrollState.idle) {
                if (wasMoving || mWasMovingForWorkloadHint) {
                    recordMotionEndedForWorkloadHint(nowFrameTimeNanos());
                }
                if (mAnimationFrameRequested
                        && !mScrollListenerDispatcher.hasUndispatchedScrollState(
                                ScrollState.idle)) {
                    mVsyncScheduler.cancel();
                    mAnimationFrameRequested = false;
                }
                final LayoutManager<Cell> layout = sceneLayout();
                layout.clearSettlingLandingZone();
                layout.clearPlannedCandidates();
                refreshWorkingRangeAtRest();
                mFrameRateController.onIdle();
                if (mSceneHost != null) mSceneHost.onForegroundCommitted();
                if (mScrollAccessibilityEventPending) {
                    flushScrollAccessibilityEvent();
                }
            }
        }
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
        resetConfirmKeyState();
        resetNavRepeatState();
        if (mPinchZoomController != null) mPinchZoomController.cancelActiveInteraction();
        if (mCardDeckController != null) mCardDeckController.onHostInteractionCancelled();
        if (mDragRangeSelectController != null) mDragRangeSelectController.cancelActiveSelection();
        if (mItemGestures != null) mItemGestures.cancel();
        if (mItemTransitions != null) mItemTransitions.cancel();
    }

    /**
     * Replaces the primary scroll listener while preserving additive scroll listeners.
     *
     * @param onScrollListener primary scroll listener, or {@code null} to clear
     */
    public void setOnScrollListener(final OnScrollListener onScrollListener) {
        mScrollListenerDispatcher.setOnScrollListener(onScrollListener);
        final ChildTouchGestureListener childTouchListener =
                mAdapterViewInitializer.getChildTouchListener();
        childTouchListener.requestFrameForUndispatchedScrollState();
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
        if (!mPassive) {
            mRequestedLayoutDuringOnLayout = false;
            final boolean attachAnimationOnly =
                    !changed
                            && mAttachAnimationLayoutOnly
                            && (right - left) == mPreAttachWidth
                            && (bottom - top) == mPreAttachHeight
                            && getPaddingLeft() == mPreAttachPaddingLeft
                            && getPaddingTop() == mPreAttachPaddingTop
                            && getPaddingRight() == mPreAttachPaddingRight
                            && getPaddingBottom() == mPreAttachPaddingBottom
                            && matchesPreAttachEnvironment()
                            && !hasChildLayoutRequested();
            final boolean preservedSameSize =
                    mPreservedReattachLayoutOnly
                            && (right - left) == mCachedBoundWidth
                            && (bottom - top) == mCachedBoundHeight
                            && getPaddingLeft() == mCachedBoundPaddingLeft
                            && getPaddingTop() == mCachedBoundPaddingTop
                            && getPaddingRight() == mCachedBoundPaddingRight
                            && getPaddingBottom() == mCachedBoundPaddingBottom
                            && matchesCachedBoundEnvironment()
                            && !hasChildLayoutRequested();
            mAttachAnimationLayoutOnly = false;
            mCleanPreAttachLayout = false;
            mPreservedReattachLayoutOnly = false;
            if (mAnimationFrameRequested) {
                mAnimationFrameRequested = false;
                mVsyncScheduler.cancel();
            }
            final int applied =
                    layoutFrame(left, top, right, bottom, attachAnimationOnly || preservedSameSize);
            final boolean childrenChanged = consumeChildrenChanged();
            final boolean renderOffsetChanged = consumeRenderOffsetChanged();
            final boolean decorationRedraw =
                    mAdapterViewInitializer.getLayoutManager().consumeSectionDecorationRedraw();
            final boolean fullLayout = !attachAnimationOnly && !preservedSameSize;
            if (fullLayout
                    || (changed && !preservedSameSize)
                    || childrenChanged
                    || renderOffsetChanged
                    || decorationRedraw
                    || mEdges.isActive()
                    || (applied != 0 && needsParentRedrawOnMove())) {
                invalidate();
            }
            if (mFocusKeyline != null) mFocusKeyline.afterLayout(this);
            final AdapterViewInitializer<Cell> initializer = mAdapterViewInitializer;
            if (!isAttachedToWindow()
                    && !mLastLayoutFrameAborted
                    && !mRequestedLayoutDuringOnLayout
                    && !mDeferredLayoutRequested
                    && initializer != null) {
                final LayoutManager<Cell> layoutManager = initializer.getLayoutManager();
                final AdapterViewManager recycler = initializer.getAdapterViewManager();
                if (layoutManager != null
                        && recycler != null
                        && layoutManager.hasDrawnCells()
                        && !layoutManager.isDetached()
                        && !layoutManager.hasPendingJump()
                        && !layoutManager.hasPendingReveal()
                        && !layoutManager.hasPendingShelfRestore()
                        && !hasChildLayoutRequested()) {
                    final Resources resources = getResources();
                    final Configuration config =
                            resources == null ? null : resources.getConfiguration();
                    mCleanPreAttachLayout = true;
                    mPreAttachBindingGen = recycler.bindingGeneration();
                    mPreAttachWidth = right - left;
                    mPreAttachHeight = bottom - top;
                    mPreAttachPaddingLeft = getPaddingLeft();
                    mPreAttachPaddingTop = getPaddingTop();
                    mPreAttachPaddingRight = getPaddingRight();
                    mPreAttachPaddingBottom = getPaddingBottom();
                    mPreAttachLayoutDirection = getLayoutDirection();
                    mPreAttachFontScale = config == null ? 0f : config.fontScale;
                    mPreAttachDensityDpi = config == null ? 0 : config.densityDpi;
                    mPreAttachUiMode = config == null ? 0 : config.uiMode;
                }
            }
        }
    }

    private boolean hasChildLayoutRequested() {
        return hasDescendantLayoutRequested(this);
    }

    private static boolean hasDescendantLayoutRequested(final ViewGroup parent) {
        final int count = parent.getChildCount();
        for (int index = 0; index < count; index++) {
            final View child = parent.getChildAt(index);
            if (child == null) {
                continue;
            }
            if (child.isLayoutRequested()) {
                return true;
            }
            if (child instanceof ViewGroup && hasDescendantLayoutRequested((ViewGroup) child)) {
                return true;
            }
        }
        return false;
    }

    private long nowFrameTimeNanos() {
        return mHasActiveVsyncFrame
                ? mActiveFrameTimeNanos
                : mAdapterViewInitializer != null
                        ? mAdapterViewInitializer.getChildTouchListener().nowNanos()
                        : ScrollAnimator.defaultNowNanos();
    }

    private int layoutFrame(
            final int left,
            final int top,
            final int right,
            final int bottom,
            final boolean movementFrame) {
        mInLayoutFrame = true;
        final int applied;
        try {
            applied = layoutFrameInternal(left, top, right, bottom, movementFrame);
        } finally {
            mInLayoutFrame = false;
        }
        if (!movementFrame && !mLastLayoutFrameAborted) {
            mHasPendingDataSetChange = false;
            mLastLaidOutAdapterCount = getCount();
        }
        applyItemMotionPolicyIfNeeded();
        if (mCardDeckController != null) {
            mCardDeckController.onHostLayoutComplete();
        }
        drainWorkingRangeSpecUpdatesAfterLayout();
        return applied;
    }

    private boolean consumeWorkingRangeSpecDirtyInLayout() {
        final boolean dirty = mWorkingRangeSpecDirtyInLayout;
        mWorkingRangeSpecDirtyInLayout = false;
        return dirty;
    }

    private void drainWorkingRangeSpecUpdatesAfterLayout() {
        int remaining = 4;
        while (remaining-- > 0 && consumeWorkingRangeSpecDirtyInLayout()) {
            if (!mPassive) {
                refreshWorkingRangeNow(mThermalGovernor.tier());
            }
        }
    }

    private int layoutFrameInternal(
            final int left,
            final int top,
            final int right,
            final int bottom,
            final boolean movementFrame) {
        mScrollBarAwakenedThisFrame = false;
        mLastLayoutFrameAborted = false;
        if (!movementFrame) {
            discardFlingLayers(false);
        }
        final ChildTouchGestureListener childTouchListener =
                mAdapterViewInitializer.getChildTouchListener();
        final LayoutManager<Cell> layoutManager = mAdapterViewInitializer.getLayoutManager();

        final boolean useActiveVsync = mHasActiveVsyncFrame;
        final boolean usePendingVsync = !useActiveVsync && mHasPendingVsyncFrame;
        final long physicsTimeNanos;
        final long frameTimeNanos;
        final long deadlineNanos;
        if (useActiveVsync) {
            physicsTimeNanos = mActivePresentationTimeNanos;
            frameTimeNanos = mActiveFrameTimeNanos;
            deadlineNanos = mActiveDeadlineNanos;
            mHasPendingVsyncFrame = false;
        } else if (usePendingVsync) {
            physicsTimeNanos = mPendingVsyncPresentationNanos;
            frameTimeNanos = mPendingVsyncFrameTimeNanos;
            deadlineNanos = mPendingVsyncDeadlineNanos;
            mHasPendingVsyncFrame = false;
        } else {
            physicsTimeNanos = childTouchListener.nowNanos();
            frameTimeNanos = physicsTimeNanos;
            deadlineNanos = 0L;
        }
        mCurrentFrameTimeNanos = frameTimeNanos;
        mCurrentDeadlineNanos = deadlineNanos;
        mCurrentPhysicsTimeNanos = physicsTimeNanos;
        final ThermalGovernor.Tier thermalTier = mThermalGovernor.update(frameTimeNanos);
        applyEffectivePrefetchCount(thermalTier, false);

        if (useActiveVsync || usePendingVsync) {
            childTouchListener.computeScrollOffset(physicsTimeNanos);
        } else {
            childTouchListener.computeScrollOffset();
        }
        final Animation animation = childTouchListener.getAnimation();
        final AdapterAnimator.State stateDuringTheFrame = childTouchListener.getState();
        final int requestedDisplacement = animation.getDisplacement();

        mNestedDrag.beforeFlingLayout(animation, stateDuringTheFrame);
        final int offered = -animation.getDisplacement();
        final int flingVelocity =
                stateDuringTheFrame == AdapterAnimator.State.flinging
                        ? childTouchListener.flingVelocity()
                        : 0;
        final boolean isDragFrame =
                movementFrame && stateDuringTheFrame == AdapterAnimator.State.scrolling;
        final boolean coalescedDrag =
                stateDuringTheFrame == AdapterAnimator.State.scrolling && mHasCoalescedDragPending;
        if (coalescedDrag) {
            mHasCoalescedDragPending = false;
        }
        final float rawDragPrediction =
                isDragFrame && !mFlushingCoalescedDrag
                        ? computeRawDragPredictionOffset(
                                layoutManager, thermalTier, physicsTimeNanos, frameTimeNanos)
                        : 0f;
        final float stagedDragPrediction =
                clampDragPredictionForStaging(layoutManager, rawDragPrediction, animation.getId());
        final int frameDisplacement =
                layOutCells(
                        layoutManager,
                        animation,
                        requestedDisplacement,
                        left,
                        top,
                        right,
                        bottom,
                        movementFrame,
                        isDragFrame,
                        stagedDragPrediction);
        if (coalescedDrag && requestedDisplacement != 0) {
            final int requestedDistance = -requestedDisplacement;
            final int appliedDistance = -frameDisplacement;
            final int consumed = NestedDrag.clampConsumption(requestedDistance, appliedDistance);
            final int remainder = requestedDistance - consumed;
            if (remainder != 0) {
                mEdges.pull(remainder, mLastTouchCrossAxisPx, mHasLastTouchCrossAxis);
            }
        }
        if (mNestedDrag.afterFlingLayout(offered, frameDisplacement, flingVelocity))
            childTouchListener.onAnimationStopped();
        childTouchListener.onFrameLaidOut();
        final AdapterAnimator.State state = childTouchListener.getState();
        if (state != AdapterAnimator.State.flinging) mNestedDrag.stopFling();
        switch (state) {
            case animatingTo:
            case flinging:
            case jumpingTo:
            case snapingTo:
            case seekingTo:
                requestAnimationFrame();
                if (frameDisplacement != 0 && hasEnabledScrollBar()) {
                    mScrollBarAwakenedThisFrame = awakenScrollBars();
                }
                break;
            case scrolling:
                if (frameDisplacement != 0 && hasEnabledScrollBar()) {
                    mScrollBarAwakenedThisFrame = awakenScrollBars();
                }
                break;
            case notMoving:
            default:
                reportTheSelectionAtRest(layoutManager);
                break;
        }
        final ScrollState scrollStateDuringTheFrame = ScrollState.from(stateDuringTheFrame);
        final ScrollState scrollStateAtTheEnd = ScrollState.from(state);
        final int logicalDisplacement =
                movementFrame && frameDisplacement != 0 ? layoutManager.getFrameDisplacement() : 0;
        updatePredictiveStateAndPrefetch(
                layoutManager,
                childTouchListener,
                scrollStateAtTheEnd,
                logicalDisplacement,
                frameDisplacement,
                physicsTimeNanos,
                frameTimeNanos,
                deadlineNanos,
                useActiveVsync,
                thermalTier);
        final boolean boundaryClampedFrame =
                requestedDisplacement != 0 && frameDisplacement != requestedDisplacement;
        final float nextDragPrediction =
                finalizeDragPredictionOffset(
                        layoutManager,
                        rawDragPrediction,
                        mStagedDragPredictionOffset,
                        scrollStateAtTheEnd,
                        boundaryClampedFrame);
        setDragPredictionOffset(nextDragPrediction);
        final boolean wasMoving = scrollStateDuringTheFrame != ScrollState.idle;
        if (scrollStateAtTheEnd != ScrollState.idle) {
            mWasMovingForWorkloadHint = true;
            clearPendingProgrammaticJumpVote();
            if (scrollStateAtTheEnd == ScrollState.dragging && mDragPredictionOffset != 0f) {
                requestAnimationFrame();
            }
        } else {
            if (!mPointerDown && (wasMoving || mWasMovingForWorkloadHint)) {
                recordMotionEndedForWorkloadHint(frameTimeNanos);
            }
            setSubpixelOffset(0f);
            setDragPredictionOffset(0f);
            if (wasMoving && mSceneHost != null) {
                mSceneHost.onForegroundCommitted();
            }
        }
        final float arrVelocity =
                (requestedDisplacement != 0 && frameDisplacement == 0)
                        ? 0f
                        : childTouchListener.currentSignedVelocityPxPerSec();
        if (scrollStateAtTheEnd != ScrollState.idle
                || (!mPointerDown && !mPendingProgrammaticJumpVote)) {
            mFrameRateController.onFrame(
                    scrollStateAtTheEnd,
                    frameDisplacement,
                    arrVelocity,
                    frameTimeNanos,
                    thermalTier);
        }
        if (mFlingLayerCache != null) {
            final boolean inactive =
                    !isEnabled()
                            || getVisibility() != View.VISIBLE
                            || getWindowVisibility() != View.VISIBLE
                            || !isShown();
            final boolean discarded =
                    mFlingLayerCache.updateMotionState(
                            inactive ? AdapterAnimator.State.notMoving : state,
                            arrVelocity,
                            getResources().getDisplayMetrics().density,
                            thermalTier,
                            mEdges.isActive(),
                            mPassive,
                            getLayerType() == View.LAYER_TYPE_SOFTWARE);
            if (discarded) {
                mChildrenChanged = true;
            }
        }
        commitScrollItems(scrollStateAtTheEnd);
        maybeEmitSnapCrossingHaptic(frameDisplacement, scrollStateAtTheEnd);
        scheduleScrollAccessibilityEvent(frameDisplacement);
        if (scrollStateAtTheEnd == ScrollState.idle && mScrollAccessibilityEventPending) {
            flushScrollAccessibilityEvent();
        }
        mScrollListenerDispatcher.dispatch(
                this, frameDisplacement, scrollStateDuringTheFrame, scrollStateAtTheEnd);
        mScrollListenerDispatcher.dispatchItems(this);
        return frameDisplacement;
    }

    private void updatePredictiveStateAndPrefetch(
            final LayoutManager<Cell> layoutManager,
            final ChildTouchGestureListener animator,
            final ScrollState scrollState,
            final int logicalDisplacement,
            final int physicalDisplacement,
            final long physicsTimeNanos,
            final long frameTimeNanos,
            final long deadlineNanos,
            final boolean useActiveVsync,
            final ThermalGovernor.Tier thermalTier) {
        final boolean trackRanges =
                mWorkingRangeTracker.hasSubscribers() || mEffectivePrefetchCount > 0;
        if (scrollState == ScrollState.settling) {
            final double remainingPhysicalPx = animator.predictRemainingTotalOffset();
            final long remainingDurationNanos = animator.remainingDurationNanos(physicsTimeNanos);
            final int adapterDir =
                    remainingPhysicalPx != 0.0
                            ? layoutManager.physicalToAdapterDirection(remainingPhysicalPx)
                            : (physicalDisplacement != 0
                                    ? layoutManager.physicalToAdapterDirection(physicalDisplacement)
                                    : 0);
            final int itemCount = getCount();
            final boolean hasVisible =
                    itemCount > 0 && layoutManager.resolveVisibleRange(mVisibleRangeScratch);
            final int visFirst =
                    hasVisible ? mVisibleRangeScratch[0] : WorkingRangeSnapshot.EMPTY_POSITION;
            final int visLast =
                    hasVisible ? mVisibleRangeScratch[1] : WorkingRangeSnapshot.EMPTY_POSITION;
            final int viewportPx = Math.max(0, layoutManager.getSizeInsidePadding(this));
            final int avgExtent = hasVisible ? layoutManager.estimateAverageItemExtent() : 0;

            int landingFirst = WorkingRangeSnapshot.EMPTY_POSITION;
            int landingLast = WorkingRangeSnapshot.EMPTY_POSITION;
            if (hasVisible
                    && remainingPhysicalPx != 0.0
                    && adapterDir != 0
                    && thermalTier != ThermalGovernor.Tier.SEVERE) {
                final long contentShiftPx =
                        Math.round((double) adapterDir * Math.abs(remainingPhysicalPx));
                if (layoutManager.resolvePixelRange(
                        contentShiftPx,
                        contentShiftPx + viewportPx,
                        viewportPx,
                        mLandingRangeScratch)) {
                    landingFirst = mLandingRangeScratch[0];
                    landingLast = mLandingRangeScratch[1];
                }
            }
            layoutManager.setSettlingLandingZone(landingFirst, landingLast);
            if (trackRanges) {
                mWorkingRangeTracker.update(
                        this,
                        thermalTier,
                        visFirst,
                        visLast,
                        itemCount,
                        viewportPx,
                        avgExtent,
                        adapterDir,
                        landingFirst,
                        landingLast,
                        layoutManager.isCircular());
            }
            final int effectiveLogicalDisplacement =
                    logicalDisplacement != 0
                            ? logicalDisplacement
                            : (remainingPhysicalPx != 0.0 && remainingDurationNanos > 0L
                                    ? layoutManager.axisDelta(remainingPhysicalPx > 0.0 ? 1 : -1)
                                    : 0);
            if (mPrefetch == null
                    || thermalTier == ThermalGovernor.Tier.SEVERE
                    || effectiveLogicalDisplacement == 0) {
                layoutManager.clearPlannedCandidates();
                cancelPrefetch();
                return;
            }
            if (hasVisible
                    && remainingDurationNanos > 0L
                    && remainingPhysicalPx != 0.0
                    && avgExtent > 0) {
                prunePreparedJobsOutsideWorkingRange(landingFirst, landingLast);
                final int planned =
                        planSettlingCandidates(
                                layoutManager,
                                animator,
                                physicsTimeNanos,
                                remainingPhysicalPx,
                                remainingDurationNanos,
                                viewportPx,
                                avgExtent,
                                adapterDir);
                if (planned > 0) {
                    layoutManager.setPlannedCandidates(mTrajectoryPredictor);
                } else {
                    layoutManager.clearPlannedCandidates();
                }
            } else {
                layoutManager.clearPlannedCandidates();
            }
            mPrefetch.scheduleWithDeadline(
                    effectiveLogicalDisplacement,
                    useActiveVsync ? frameTimeNanos : 0L,
                    useActiveVsync ? deadlineNanos : 0L,
                    true);
            return;
        }

        layoutManager.clearSettlingLandingZone();
        layoutManager.clearPlannedCandidates();

        if (scrollState == ScrollState.dragging) {
            final int confirmedDir = mTrajectoryPredictor.confirmedDirection();
            final int adapterDir =
                    confirmedDir != 0
                            ? layoutManager.physicalToAdapterDirection(confirmedDir)
                            : (physicalDisplacement != 0
                                    ? layoutManager.physicalToAdapterDirection(physicalDisplacement)
                                    : 0);
            if (trackRanges) {
                updateWorkingRangeFromLayout(layoutManager, thermalTier, adapterDir);
            }
            if (mPrefetch != null) {
                if (thermalTier == ThermalGovernor.Tier.SEVERE || logicalDisplacement == 0) {
                    cancelPrefetch();
                } else {
                    final boolean allowReversalCancel =
                            mTrajectoryPredictor.consumePendingReversal()
                                    || (confirmedDir != 0
                                            && Integer.signum(confirmedDir)
                                                    == Integer.signum(physicalDisplacement));
                    final boolean immediateDeadline =
                            useActiveVsync && mTrajectoryPredictor.hasSustainedDrag();
                    mPrefetch.scheduleWithDeadline(
                            logicalDisplacement,
                            immediateDeadline ? frameTimeNanos : 0L,
                            immediateDeadline ? deadlineNanos : 0L,
                            allowReversalCancel);
                }
            }
            return;
        }

        cancelPrefetch();
        if (trackRanges) {
            updateWorkingRangeFromLayout(layoutManager, thermalTier, 0);
        }
    }

    private void updateWorkingRangeFromLayout(
            final LayoutManager<Cell> layoutManager,
            final ThermalGovernor.Tier thermalTier,
            final int adapterDir) {
        final int itemCount = getCount();
        if (itemCount <= 0 || !layoutManager.resolveVisibleRange(mVisibleRangeScratch)) {
            mWorkingRangeTracker.clear(this);
            return;
        }
        final int viewportPx = Math.max(0, layoutManager.getSizeInsidePadding(this));
        final int avgExtent = layoutManager.estimateAverageItemExtent();
        mWorkingRangeTracker.update(
                this,
                thermalTier,
                mVisibleRangeScratch[0],
                mVisibleRangeScratch[1],
                itemCount,
                viewportPx,
                avgExtent,
                adapterDir,
                WorkingRangeSnapshot.EMPTY_POSITION,
                WorkingRangeSnapshot.EMPTY_POSITION,
                layoutManager.isCircular());
    }

    private void refreshWorkingRangeNow(final ThermalGovernor.Tier thermalTier) {
        final LayoutManager<Cell> layout = sceneLayout();
        final ScrollState state = currentScrollState();
        if (state == ScrollState.settling) {
            final ChildTouchGestureListener animator =
                    mAdapterViewInitializer.getChildTouchListener();
            final double remainingPhysicalPx = animator.predictRemainingTotalOffset();
            final int adapterDir =
                    remainingPhysicalPx != 0.0
                            ? layout.physicalToAdapterDirection(remainingPhysicalPx)
                            : 0;
            final int itemCount = getCount();
            final boolean hasVisible =
                    itemCount > 0 && layout.resolveVisibleRange(mVisibleRangeScratch);
            final int viewportPx = Math.max(0, layout.getSizeInsidePadding(this));
            final int avgExtent = hasVisible ? layout.estimateAverageItemExtent() : 0;
            int landingFirst = WorkingRangeSnapshot.EMPTY_POSITION;
            int landingLast = WorkingRangeSnapshot.EMPTY_POSITION;
            if (hasVisible
                    && remainingPhysicalPx != 0.0
                    && adapterDir != 0
                    && thermalTier != ThermalGovernor.Tier.SEVERE) {
                final long contentShiftPx =
                        Math.round((double) adapterDir * Math.abs(remainingPhysicalPx));
                if (layout.resolvePixelRange(
                        contentShiftPx,
                        contentShiftPx + viewportPx,
                        viewportPx,
                        mLandingRangeScratch)) {
                    landingFirst = mLandingRangeScratch[0];
                    landingLast = mLandingRangeScratch[1];
                }
            }
            layout.setSettlingLandingZone(landingFirst, landingLast);
            mWorkingRangeTracker.update(
                    this,
                    thermalTier,
                    hasVisible ? mVisibleRangeScratch[0] : WorkingRangeSnapshot.EMPTY_POSITION,
                    hasVisible ? mVisibleRangeScratch[1] : WorkingRangeSnapshot.EMPTY_POSITION,
                    itemCount,
                    viewportPx,
                    avgExtent,
                    adapterDir,
                    landingFirst,
                    landingLast,
                    layout.isCircular());
            return;
        }
        final int dir =
                state == ScrollState.dragging && mTrajectoryPredictor.confirmedDirection() != 0
                        ? layout.physicalToAdapterDirection(
                                mTrajectoryPredictor.confirmedDirection())
                        : 0;
        updateWorkingRangeFromLayout(layout, thermalTier, dir);
    }

    private void refreshWorkingRangeAtRest() {
        if (mWorkingRangeTracker.hasSubscribers() || mEffectivePrefetchCount > 0) {
            updateWorkingRangeFromLayout(sceneLayout(), mThermalGovernor.tier(), 0);
        }
    }

    private void prunePreparedJobsOutsideWorkingRange(
            final int landingFirst, final int landingLast) {
        mAdapterViewInitializer
                .getAdapterViewManager()
                .cancelPreparedJobsOutside(mWorkingRangeTracker, landingFirst, landingLast);
    }

    private int planSettlingCandidates(
            final LayoutManager<Cell> layoutManager,
            final ChildTouchGestureListener animator,
            final long physicsTimeNanos,
            final double remainingPhysicalPx,
            final long remainingDurationNanos,
            final int viewportPx,
            final int averageItemExtentPx,
            final int adapterDir) {
        mTrajectoryPredictor.beginPlan();
        if (mWorkingRangeTracker.isEmpty() || averageItemExtentPx <= 0) {
            return 0;
        }
        final AdapterViewManager recycler = mAdapterViewInitializer.getAdapterViewManager();
        final ScrollAnimator oracle = animator.scrollAnimator();
        final double currentSpeed = Math.abs(animator.predictVelocityAtNanos(physicsTimeNanos));
        final long frameIntervalNanos = displayFrameIntervalNanos();
        final int leadingRemainingPx = layoutManager.leadingEdgeRemainingPx(adapterDir);
        final boolean forward = adapterDir >= 0;
        final boolean circular = layoutManager.isCircular();
        final int itemCount = getCount();
        final int visFirst =
                mVisibleRangeScratch[0] >= 0
                        ? mVisibleRangeScratch[0]
                        : mWorkingRangeTracker.visibleFirst();
        final int visLast =
                mVisibleRangeScratch[1] >= 0
                        ? mVisibleRangeScratch[1]
                        : mWorkingRangeTracker.visibleLast();
        final int landFirst = mWorkingRangeTracker.landingFirst();
        final int landLast = mWorkingRangeTracker.landingLast();
        final int dispFirst = mWorkingRangeTracker.displayFirst();
        final int dispLast = mWorkingRangeTracker.displayLast();
        final int preFirst = mWorkingRangeTracker.preloadFirst();
        final int preLast = mWorkingRangeTracker.preloadLast();
        final boolean hasOracleSpan = oracle != null && remainingDurationNanos > 0L;
        final double baseOffset =
                hasOracleSpan ? oracle.predictOffsetAtNanos(physicsTimeNanos) : 0.0;
        final double signedSpan =
                hasOracleSpan
                        ? oracle.predictOffsetAtNanos(
                                        ScrollTrajectoryPredictor.safeAddNanos(
                                                physicsTimeNanos, remainingDurationNanos))
                                - baseOffset
                        : 0.0;

        offerSettlingRange(
                layoutManager,
                recycler,
                landFirst,
                landLast,
                landFirst,
                landLast,
                dispFirst,
                dispLast,
                preFirst,
                preLast,
                visFirst,
                visLast,
                forward,
                circular,
                itemCount,
                leadingRemainingPx,
                averageItemExtentPx,
                viewportPx,
                physicsTimeNanos,
                remainingPhysicalPx,
                remainingDurationNanos,
                currentSpeed,
                oracle,
                baseOffset,
                signedSpan,
                frameIntervalNanos,
                ScrollTrajectoryPredictor.TIER_LANDING);
        offerSettlingRange(
                layoutManager,
                recycler,
                dispFirst,
                dispLast,
                landFirst,
                landLast,
                dispFirst,
                dispLast,
                preFirst,
                preLast,
                visFirst,
                visLast,
                forward,
                circular,
                itemCount,
                leadingRemainingPx,
                averageItemExtentPx,
                viewportPx,
                physicsTimeNanos,
                remainingPhysicalPx,
                remainingDurationNanos,
                currentSpeed,
                oracle,
                baseOffset,
                signedSpan,
                frameIntervalNanos,
                ScrollTrajectoryPredictor.TIER_DISPLAY);
        if (!mTrajectoryPredictor.isFullAtOrAboveTier(ScrollTrajectoryPredictor.TIER_DISPLAY)) {
            offerSettlingRange(
                    layoutManager,
                    recycler,
                    preFirst,
                    preLast,
                    landFirst,
                    landLast,
                    dispFirst,
                    dispLast,
                    preFirst,
                    preLast,
                    visFirst,
                    visLast,
                    forward,
                    circular,
                    itemCount,
                    leadingRemainingPx,
                    averageItemExtentPx,
                    viewportPx,
                    physicsTimeNanos,
                    remainingPhysicalPx,
                    remainingDurationNanos,
                    currentSpeed,
                    oracle,
                    baseOffset,
                    signedSpan,
                    frameIntervalNanos,
                    ScrollTrajectoryPredictor.TIER_PRELOAD);
        }
        return mTrajectoryPredictor.candidateCount();
    }

    private void offerSettlingRange(
            final LayoutManager<Cell> layoutManager,
            final AdapterViewManager recycler,
            final int rangeFirst,
            final int rangeLast,
            final int landFirst,
            final int landLast,
            final int dispFirst,
            final int dispLast,
            final int preFirst,
            final int preLast,
            final int visFirst,
            final int visLast,
            final boolean forward,
            final boolean circular,
            final int itemCount,
            final int leadingRemainingPx,
            final int averageItemExtentPx,
            final int viewportPx,
            final long physicsTimeNanos,
            final double remainingPhysicalPx,
            final long remainingDurationNanos,
            final double currentSpeed,
            final ScrollAnimator oracle,
            final double baseOffset,
            final double signedSpan,
            final long frameIntervalNanos,
            final int passTier) {
        if (rangeFirst < 0 || rangeLast < rangeFirst) {
            return;
        }
        int effectiveFirst = rangeFirst;
        int effectiveLast = rangeLast;
        if (passTier == ScrollTrajectoryPredictor.TIER_PRELOAD
                && dispFirst >= 0
                && dispLast >= dispFirst) {
            if (forward && effectiveFirst >= dispFirst && effectiveFirst <= dispLast) {
                effectiveFirst = dispLast + 1;
            } else if (!forward && effectiveLast >= dispFirst && effectiveLast <= dispLast) {
                effectiveLast = dispFirst - 1;
            }
            if (effectiveLast < effectiveFirst) {
                return;
            }
        }
        final double absRemaining = Math.abs(remainingPhysicalPx);
        final long urgentHorizonNanos =
                ScrollTrajectoryPredictor.URGENT_HORIZON_FRAMES * Math.max(1L, frameIntervalNanos);

        final int start = forward ? effectiveFirst : effectiveLast;
        final int step = forward ? 1 : -1;
        final int count = effectiveLast - effectiveFirst + 1;
        for (int index = 0; index < count; index++) {
            final int pos = start + index * step;
            final boolean inLanding = landFirst >= 0 && pos >= landFirst && pos <= landLast;
            if (passTier != ScrollTrajectoryPredictor.TIER_LANDING && inLanding) {
                continue;
            }
            final boolean inDisplay = dispFirst >= 0 && pos >= dispFirst && pos <= dispLast;
            if (passTier == ScrollTrajectoryPredictor.TIER_PRELOAD && inDisplay) {
                continue;
            }
            if (layoutManager.isPositionMaterialized(pos)) {
                continue;
            }
            final int stepsAhead =
                    ScrollTrajectoryPredictor.computeStepsAhead(
                            pos, visFirst, visLast, forward, circular, itemCount);
            if (stepsAhead < 0) {
                continue;
            }
            final boolean inPreload = preFirst >= 0 && pos >= preFirst && pos <= preLast;

            double leadDistancePx =
                    Math.max(
                            0.0,
                            (double) leadingRemainingPx
                                    + (double) stepsAhead * (double) averageItemExtentPx);
            if (inLanding && leadDistancePx > absRemaining) {
                leadDistancePx = absRemaining;
            }
            final long enterNanos =
                    ScrollTrajectoryPredictor.estimateEntryTimeNanos(
                            leadDistancePx,
                            physicsTimeNanos,
                            remainingPhysicalPx,
                            remainingDurationNanos,
                            oracle,
                            baseOffset,
                            signedSpan);
            if (!circular) {
                if (passTier == ScrollTrajectoryPredictor.TIER_DISPLAY
                        && mTrajectoryPredictor.isFullAtOrAboveTier(
                                ScrollTrajectoryPredictor.TIER_LANDING)
                        && enterNanos > urgentHorizonNanos) {
                    break;
                }
                if (passTier == ScrollTrajectoryPredictor.TIER_PRELOAD
                        && mTrajectoryPredictor.isFullAtOrAboveTier(
                                ScrollTrajectoryPredictor.TIER_PRELOAD)
                        && (forward
                                || enterNanos > mTrajectoryPredictor.worstCandidateEnterNanos())) {
                    break;
                }
            }
            final long exitNanos =
                    inLanding
                            ? Long.MAX_VALUE
                            : ScrollTrajectoryPredictor.estimateExitTimeNanos(
                                    leadDistancePx,
                                    averageItemExtentPx,
                                    viewportPx,
                                    physicsTimeNanos,
                                    remainingPhysicalPx,
                                    remainingDurationNanos,
                                    oracle,
                                    baseOffset,
                                    signedSpan);
            final long totalPrepNanos = recycler.estimateRemainingPrepNanos(pos);
            final long uiPrepNanos = recycler.estimateUiPrepNanos(pos);
            mTrajectoryPredictor.offerCandidate(
                    pos,
                    enterNanos,
                    exitNanos,
                    totalPrepNanos,
                    uiPrepNanos,
                    frameIntervalNanos,
                    currentSpeed,
                    viewportPx,
                    remainingDurationNanos,
                    inLanding,
                    inDisplay,
                    inPreload);
        }
    }

    private long displayFrameIntervalNanos() {
        final Display display = getDisplay();
        if (display == null) {
            mCachedRefreshDisplayId = -1;
            mCachedRefreshModeId = -1;
            mCachedDisplayFrameIntervalNanos = 0L;
            return 16_666_667L;
        }
        final int displayId = display.getDisplayId();
        final int modeId = FrameRateController.displayModeId(display);
        if (mCachedRefreshDisplayId == displayId
                && mCachedRefreshModeId == modeId
                && mCachedDisplayFrameIntervalNanos > 0L) {
            return mCachedDisplayFrameIntervalNanos;
        }
        final float rate = display.getRefreshRate();
        final long interval =
                rate > 0f && !Float.isNaN(rate) && !Float.isInfinite(rate)
                        ? (long) (1_000_000_000.0 / (double) rate)
                        : 16_666_667L;
        mCachedRefreshDisplayId = displayId;
        mCachedRefreshModeId = modeId;
        mCachedDisplayFrameIntervalNanos = interval;
        return interval;
    }

    private void reportTheSelectionAtRest(final LayoutManager<Cell> layoutManager) {
        if (layoutManager == null) return;

        layoutManager.reportTheSelectionAtRest();
    }

    private int layOutCells(
            final LayoutManager<Cell> layoutManager,
            final Animation animation,
            final int requestedDisplacement,
            final int left,
            final int top,
            final int right,
            final int bottom,
            final boolean movementFrame,
            final boolean isDragFrame,
            final float stagedDragPrediction) {
        if (layoutManager == null) {
            mLastLayoutFrameAborted = true;
            return ScrollListenerDispatcher.NO_DISPLACEMENT;
        }

        final float previousSubpixel = mSubpixelOffset;
        final boolean supportsSubpixel =
                !mPassive
                        && mItemMotionPolicy == null
                        && layoutManager.supportsSubpixelCanvasTranslation();
        final boolean preConsumed =
                requestedDisplacement != 0 && animation.getDisplacement() != requestedDisplacement;
        final float stagedSubpixel =
                supportsSubpixel && !preConsumed && currentScrollState() != ScrollState.idle
                        ? sanitizeSubpixel(
                                mAdapterViewInitializer
                                        .getChildTouchListener()
                                        .getSubpixelResidual())
                        : 0f;
        final float safeStagedPrediction =
                supportsSubpixel
                                && mSceneHost == null
                                && !preConsumed
                                && currentScrollState() != ScrollState.idle
                        ? sanitizeDragPrediction(stagedDragPrediction)
                        : 0f;
        mSubpixelOffset = stagedSubpixel;
        mStagedDragPredictionOffset = safeStagedPrediction;
        final int leadMargin;
        final int trailMargin;
        if (safeStagedPrediction != 0f) {
            final float totalRenderOffset = stagedSubpixel + safeStagedPrediction;
            final float logicalRenderOffset =
                    (float) layoutManager.axisDelta(1) * totalRenderOffset;
            final int padPx = (int) Math.ceil(Math.abs(logicalRenderOffset));
            leadMargin = logicalRenderOffset > 0f ? padPx : 0;
            trailMargin = logicalRenderOffset < 0f ? padPx : 0;
        } else {
            leadMargin = 0;
            trailMargin = 0;
        }
        layoutManager.setDragAdmissionMargins(leadMargin, trailMargin);

        final AdapterViewManager recycler = mAdapterViewInitializer.getAdapterViewManager();
        if (mSceneHost == null && AdapterViewManager.rows(recycler) == null) {
            layoutManager.layout(this, animation, left, top, right, bottom, movementFrame);
        } else {
            recycler.beginSceneBindings();
            try {
                layoutManager.layout(this, animation, left, top, right, bottom, movementFrame);
            } catch (final AdapterViewManager.StaleSceneBinding changed) {
                mLastLayoutFrameAborted = true;
                mSubpixelOffset = previousSubpixel;
                mStagedDragPredictionOffset = 0f;
                layoutManager.setDragAdmissionMargins(0, 0);
                sceneDataChanged();
                return ScrollListenerDispatcher.NO_DISPLACEMENT;
            } finally {
                recycler.endSceneBindings();
            }
        }
        if (mItemTransitions != null) mItemTransitions.finishWhenLaidOut();
        final int applied = layoutManager.getFrameDisplacement();
        final int physicalApplied = layoutManager.axisDelta(applied);
        mLastPhysicalFrameDisplacement = physicalApplied;
        if (!mPassive
                && isDragFrame
                && physicalApplied != 0
                && !mFlushingCoalescedDrag
                && !(mTouchPredictionEnabled && mTouchPredictionController.hasFedPredictor())) {
            mTrajectoryPredictor.observeDrag(physicalApplied, mCurrentFrameTimeNanos);
        }
        final boolean clampedOrConsumed =
                requestedDisplacement != 0 && physicalApplied != requestedDisplacement;
        final float finalSubpixel =
                (!supportsSubpixel || clampedOrConsumed)
                        ? 0f
                        : sanitizeSubpixel(
                                mAdapterViewInitializer
                                        .getChildTouchListener()
                                        .getSubpixelResidual());
        mSubpixelOffset = finalSubpixel;
        if (Float.compare(finalSubpixel, previousSubpixel) != 0) {
            mRenderOffsetChanged = true;
        }
        if (mSceneHost != null) mSceneHost.onForegroundCommitted();
        return physicalApplied;
    }

    final void setChildrenDrawingOrderEnabledForLayout(final boolean enabled) {
        mLayoutWantsDrawingOrder = enabled;
        updateChildrenDrawingOrderEnabled();
    }

    private void updateChildrenDrawingOrderEnabled() {
        final boolean enabled = mLayoutWantsDrawingOrder || mHasMotionDrawOrder;
        if (isChildrenDrawingOrderEnabled() != enabled) {
            setChildrenDrawingOrderEnabled(enabled);
        }
    }

    @Override
    protected int getChildDrawingOrder(final int childCount, final int drawingPosition) {
        if (drawingPosition < 0 || drawingPosition >= childCount) {
            return drawingPosition;
        }
        if (mHasMotionDrawOrder && mMotionChildCount == childCount) {
            final int mapped = mMotionDrawOrder[drawingPosition];
            if (mapped >= 0 && mapped < childCount) {
                return mapped;
            }
        }
        if (mAdapterViewInitializer == null) {
            return drawingPosition;
        }
        final LayoutManager<Cell> layoutManager = mAdapterViewInitializer.getLayoutManager();
        if (layoutManager == null) {
            return drawingPosition;
        }
        return layoutManager.getChildDrawingOrder(childCount, drawingPosition);
    }

    final int[] acquireHitTestOrder(final int childCount) {
        final int actualCount = Math.min(childCount, getChildCount());
        if (actualCount <= 0) {
            return EMPTY_INT_ARRAY;
        }
        final int[] order;
        final float[] zValues;
        if (mHitTestOrderDepth == 0) {
            if (mHitTestOrderBuffer.length < actualCount) {
                final int capacity = Math.max(actualCount, 8);
                mHitTestOrderBuffer = new int[capacity];
                mHitTestZBuffer = new float[capacity];
            }
            order = mHitTestOrderBuffer;
            zValues = mHitTestZBuffer;
        } else {
            order = new int[actualCount];
            zValues = new float[actualCount];
        }
        mHitTestOrderDepth++;
        final boolean customOrder = isChildrenDrawingOrderEnabled();
        boolean hasNonZeroZ = false;
        for (int i = 0; i < actualCount; i++) {
            int index = customOrder ? getChildDrawingOrder(actualCount, i) : i;
            if (index < 0 || index >= actualCount) {
                index = i;
            }
            order[i] = index;
            final View child = getChildAt(index);
            final float z = child != null ? child.getZ() : 0f;
            final float safeZ = Float.isFinite(z) ? z : 0f;
            zValues[i] = safeZ;
            if (safeZ != 0f) {
                hasNonZeroZ = true;
            }
        }
        if (hasNonZeroZ && actualCount > 1) {
            for (int i = 1; i < actualCount; i++) {
                final int keyIndex = order[i];
                final float keyZ = zValues[i];
                int j = i - 1;
                while (j >= 0 && zValues[j] > keyZ) {
                    order[j + 1] = order[j];
                    zValues[j + 1] = zValues[j];
                    j--;
                }
                order[j + 1] = keyIndex;
                zValues[j + 1] = keyZ;
            }
        }
        return order;
    }

    final void releaseHitTestOrder(@NonNull final int[] order) {
        if (order != EMPTY_INT_ARRAY && mHitTestOrderDepth > 0) {
            mHitTestOrderDepth--;
        }
    }

    @Nullable
    final View childAtOrderedIndex(final int childCount, final int childIndex) {
        if (childIndex < 0 || childIndex >= childCount) {
            return null;
        }
        if (mHasMotionCulling
                && mMotionChildCount == childCount
                && mMotionCulledBuffer[childIndex]) {
            return null;
        }
        return getChildAt(childIndex);
    }

    final View childInDrawingOrder(final int childCount, final int drawingPosition) {
        final int actualCount = Math.min(childCount, getChildCount());
        if (drawingPosition < 0 || drawingPosition >= actualCount) {
            return getChildAt(drawingPosition);
        }
        final int[] order = acquireHitTestOrder(actualCount);
        try {
            return childAtOrderedIndex(actualCount, order[drawingPosition]);
        } finally {
            releaseHitTestOrder(order);
        }
    }

    @Override
    protected void dispatchDraw(final Canvas canvas) {
        final FlingLayerCache flingCache = mFlingLayerCache;
        if (flingCache != null) {
            flingCache.beginDispatchDraw();
        }
        try {
            final LayoutManager<Cell> layoutManager = mAdapterViewInitializer.getLayoutManager();
            final CellDivider cellDivider = mAdapterViewInitializer.getCellDivider();
            final boolean passive = mPassive;
            final float renderOffset = mSubpixelOffset + mDragPredictionOffset;
            final boolean vertical = layoutManager.isVerticalScroll();
            final float dx = vertical ? 0f : renderOffset;
            final float dy = vertical ? renderOffset : 0f;
            final float pinnedDelta =
                    renderOffset != 0f
                            ? layoutManager.getPinnedHeadingVisualDelta(renderOffset)
                            : 0f;
            final int save = passive ? canvas.save() : 0;
            try {
                if (passive) {
                    layoutManager.clipPassiveScene(canvas);
                }
                layoutManager.drawSectionDecorations(canvas, false, dx, dy, pinnedDelta);
                super.dispatchDraw(canvas);
                if (renderOffset != 0f) {
                    if (cellDivider.hasDivider()) {
                        final int divSave = canvas.save();
                        try {
                            if (getClipToPadding() && Math.abs(renderOffset) > 0.5f) {
                                if (vertical) {
                                    canvas.clipRect(
                                            0,
                                            getPaddingTop(),
                                            getWidth(),
                                            getHeight() - getPaddingBottom());
                                } else {
                                    canvas.clipRect(
                                            getPaddingLeft(),
                                            0,
                                            getWidth() - getPaddingRight(),
                                            getHeight());
                                }
                            }
                            canvas.translate(dx, dy);
                            cellDivider.draw(canvas, layoutManager);
                        } finally {
                            canvas.restoreToCount(divSave);
                        }
                    }
                } else {
                    cellDivider.draw(canvas, layoutManager);
                }
                layoutManager.drawSectionDecorations(canvas, true, dx, dy, pinnedDelta);
                if (mItemGestures != null) mItemGestures.drawDropTarget(canvas);
            } finally {
                if (passive) canvas.restoreToCount(save);
            }
            if (!mPassive) mEdges.draw(canvas);
            if (mPendingProgrammaticJumpVote
                    && currentScrollState() == ScrollState.idle
                    && !mPointerDown) {
                mPendingProgrammaticJumpVote = false;
                removeCallbacks(mClearProgrammaticJumpVoteRunnable);
                if (isAttachedToWindow()) {
                    postOnAnimation(mClearProgrammaticJumpVoteRunnable);
                } else {
                    mFrameRateController.onIdle();
                }
            }
        } finally {
            if (flingCache != null) {
                flingCache.endDispatchDraw();
            }
        }
    }

    @Override
    protected boolean drawChild(final Canvas canvas, final View child, final long drawingTime) {
        int motionChildIndex = -1;
        if ((mHasMotionCulling || mHasMotionOverlay) && mMotionChildCount == getChildCount()) {
            motionChildIndex = indexOfChild(child);
            if (motionChildIndex >= 0
                    && motionChildIndex < mMotionChildCount
                    && mMotionCulledBuffer[motionChildIndex]) {
                return false;
            }
        }
        final float dimAlpha =
                motionChildIndex >= 0 && motionChildIndex < mMotionChildCount
                        ? mMotionDimBuffer[motionChildIndex]
                        : 0f;
        final float rawSpecular =
                motionChildIndex >= 0 && motionChildIndex < mMotionChildCount
                        ? mMotionSpecularBuffer[motionChildIndex]
                        : 0f;
        final float specularIntensity =
                mThermalGovernor != null && mThermalGovernor.tier() == ThermalGovernor.Tier.SEVERE
                        ? 0f
                        : rawSpecular;
        final boolean hasMotionOverlay = dimAlpha > 0f || specularIntensity > 0f;

        final float renderOffset = mSubpixelOffset + mDragPredictionOffset;
        final LayoutManager<Cell> layoutManager = mAdapterViewInitializer.getLayoutManager();
        final boolean isPinnedHeading =
                layoutManager != null && child == layoutManager.getPinnedHeading();
        if (isPinnedHeading) {
            if (mFlingLayerCache != null) {
                mFlingLayerCache.discardChild(child);
            }
        } else if (!hasMotionOverlay
                && mFlingLayerCache != null
                && mFlingLayerCache.isActive()
                && canvas.isHardwareAccelerated()) {
            final boolean vertical = layoutManager != null && layoutManager.isVerticalScroll();
            final float dx = vertical ? 0f : renderOffset;
            final float dy = vertical ? renderOffset : 0f;
            if (mFlingLayerCache.drawChildCached(canvas, child, dx, dy, getClipChildren())) {
                return false;
            }
        }
        if (renderOffset == 0f) {
            if (hasMotionOverlay) {
                return drawChildWithMotionOverlay(
                        canvas, child, drawingTime, dimAlpha, specularIntensity);
            }
            return super.drawChild(canvas, child, drawingTime);
        }
        final float childOffset;
        if (isPinnedHeading) {
            childOffset = layoutManager.getPinnedHeadingVisualDelta(renderOffset);
            if (childOffset == 0f) {
                return super.drawChild(canvas, child, drawingTime);
            }
        } else {
            childOffset = renderOffset;
        }
        final int save = canvas.save();
        try {
            if (layoutManager != null && layoutManager.isVerticalScroll()) {
                canvas.translate(0f, childOffset);
            } else {
                canvas.translate(childOffset, 0f);
            }
            if (hasMotionOverlay) {
                return drawChildWithMotionOverlay(
                        canvas, child, drawingTime, dimAlpha, specularIntensity);
            }
            return super.drawChild(canvas, child, drawingTime);
        } finally {
            canvas.restoreToCount(save);
        }
    }

    private boolean drawChildWithMotionOverlay(
            final Canvas canvas,
            final View child,
            final long drawingTime,
            final float dimAlpha,
            final float specularIntensity) {
        if (child.getVisibility() != VISIBLE || child.getAlpha() <= 0f) {
            return super.drawChild(canvas, child, drawingTime);
        }
        final int width = child.getWidth();
        final int height = child.getHeight();
        if (width <= 0 || height <= 0) {
            return super.drawChild(canvas, child, drawingTime);
        }
        float drawLeft = 0f;
        float drawTop = 0f;
        float drawRight = width;
        float drawBottom = height;
        float cornerRadius = 0f;
        boolean directSrcOverEligible = false;
        if (child instanceof CarouselWindow) {
            final float cwRadius = ((CarouselWindow) child).cornerRadiusForTest();
            if (cwRadius > 0f) {
                cornerRadius = CarouselWindow.effectiveRadius(width, height, cwRadius);
            }
            directSrcOverEligible = true;
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            final ViewOutlineProvider provider = child.getOutlineProvider();
            if (provider != null) {
                if (mMotionOutlineScratch == null) {
                    mMotionOutlineScratch = new Outline();
                }
                mMotionOutlineScratch.setEmpty();
                provider.getOutline(child, mMotionOutlineScratch);
                final float outlineRadius = Api24Outline.getRadius(mMotionOutlineScratch);
                final boolean hasRect =
                        Api24Outline.getRect(mMotionOutlineScratch, mMotionOutlineRect);
                if (hasRect && !mMotionOutlineRect.isEmpty()) {
                    final boolean matchesFullBounds =
                            mMotionOutlineRect.left == 0
                                    && mMotionOutlineRect.top == 0
                                    && mMotionOutlineRect.right == width
                                    && mMotionOutlineRect.bottom == height;
                    if (child.getClipToOutline()) {
                        drawLeft = mMotionOutlineRect.left;
                        drawTop = mMotionOutlineRect.top;
                        drawRight = mMotionOutlineRect.right;
                        drawBottom = mMotionOutlineRect.bottom;
                        cornerRadius = Math.max(0f, outlineRadius);
                        directSrcOverEligible = true;
                    } else if (outlineRadius > 0f && matchesFullBounds) {
                        drawLeft = mMotionOutlineRect.left;
                        drawTop = mMotionOutlineRect.top;
                        drawRight = mMotionOutlineRect.right;
                        drawBottom = mMotionOutlineRect.bottom;
                        cornerRadius = Math.max(0f, outlineRadius);
                    }
                }
            }
        }
        if (directSrcOverEligible) {
            final boolean more = super.drawChild(canvas, child, drawingTime);
            drawMotionOverlay(
                    canvas,
                    child,
                    dimAlpha,
                    specularIntensity,
                    drawLeft,
                    drawTop,
                    drawRight,
                    drawBottom,
                    cornerRadius,
                    false);
            return more;
        }
        if (!computeMotionLayerBounds(canvas, child, mMotionLayerBoundsScratch)) {
            return super.drawChild(canvas, child, drawingTime);
        }
        final int layerSave = canvas.saveLayer(mMotionLayerBoundsScratch, null);
        try {
            final boolean more = super.drawChild(canvas, child, drawingTime);
            drawMotionOverlay(
                    canvas,
                    child,
                    dimAlpha,
                    specularIntensity,
                    drawLeft,
                    drawTop,
                    drawRight,
                    drawBottom,
                    cornerRadius,
                    true);
            return more;
        } finally {
            canvas.restoreToCount(layerSave);
        }
    }

    private boolean computeMotionLayerBounds(
            @NonNull final Canvas canvas, @NonNull final View child, @NonNull final RectF out) {
        final int width = child.getWidth();
        final int height = child.getHeight();
        if (width <= 0 || height <= 0) {
            return false;
        }
        if (resolveChildClipBounds(child, mMotionClipRectScratch)) {
            out.set(mMotionClipRectScratch);
        } else {
            out.set(0f, 0f, width, height);
        }
        if (out.isEmpty()) {
            return false;
        }
        final Matrix matrix = child.getMatrix();
        if (matrix != null && !matrix.isIdentity()) {
            matrix.mapRect(out);
        }
        out.offset(child.getLeft(), child.getTop());
        if (!Float.isFinite(out.left)
                || !Float.isFinite(out.top)
                || !Float.isFinite(out.right)
                || !Float.isFinite(out.bottom)
                || out.isEmpty()) {
            return false;
        }
        out.inset(-2f, -2f);
        if (canvas.getClipBounds(mMotionCanvasClipScratch)) {
            if (!out.intersect(
                    mMotionCanvasClipScratch.left,
                    mMotionCanvasClipScratch.top,
                    mMotionCanvasClipScratch.right,
                    mMotionCanvasClipScratch.bottom)) {
                return false;
            }
        }
        return !out.isEmpty();
    }

    private void drawMotionOverlay(
            final Canvas canvas,
            final View child,
            final float dimAlpha,
            final float specularIntensity,
            final float drawLeft,
            final float drawTop,
            final float drawRight,
            final float drawBottom,
            final float cornerRadius,
            final boolean useSrcAtop) {
        if (dimAlpha <= 0f && specularIntensity <= 0f) {
            return;
        }
        final Paint paint = mMotionOverlayPaint;
        if (paint == null || child.getVisibility() != VISIBLE) {
            return;
        }
        final float childAlpha = child.getAlpha();
        if (childAlpha <= 0f) {
            return;
        }
        if (useSrcAtop && mMotionSrcAtopMode == null) {
            mMotionSrcAtopMode = new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP);
        }
        final float alphaScale = useSrcAtop ? 1f : childAlpha;

        final int save = canvas.save();
        try {
            canvas.translate(child.getLeft(), child.getTop());
            final Matrix matrix = child.getMatrix();
            if (matrix != null && !matrix.isIdentity()) {
                canvas.concat(matrix);
            }
            if (resolveChildClipBounds(child, mMotionClipRectScratch)) {
                canvas.clipRect(mMotionClipRectScratch);
            }
            paint.setXfermode(useSrcAtop ? mMotionSrcAtopMode : null);
            if (dimAlpha > 0f) {
                final int alphaInt = Math.min(255, Math.round(255f * dimAlpha * alphaScale));
                if (alphaInt > 0) {
                    paint.setShader(null);
                    paint.setColor(alphaInt << 24);
                    if (cornerRadius > 0f) {
                        canvas.drawRoundRect(
                                drawLeft,
                                drawTop,
                                drawRight,
                                drawBottom,
                                cornerRadius,
                                cornerRadius,
                                paint);
                    } else {
                        canvas.drawRect(drawLeft, drawTop, drawRight, drawBottom, paint);
                    }
                }
            }
            if (specularIntensity > 0f) {
                final int alphaInt =
                        Math.min(255, Math.round(255f * specularIntensity * alphaScale));
                if (alphaInt > 0) {
                    if (mMotionSpecularShader == null) {
                        mMotionSpecularShader =
                                new LinearGradient(
                                        0f,
                                        0f,
                                        1f,
                                        1f,
                                        new int[] {0xFFFFFFFF, 0x73FFFFFF, 0x00FFFFFF},
                                        new float[] {0f, 0.45f, 1f},
                                        Shader.TileMode.CLAMP);
                    }
                    final float drawWidth = Math.max(1f, drawRight - drawLeft);
                    final float drawHeight = Math.max(1f, drawBottom - drawTop);
                    mMotionSpecularMatrix.setScale(drawWidth, drawHeight);
                    mMotionSpecularMatrix.postTranslate(drawLeft, drawTop);
                    mMotionSpecularShader.setLocalMatrix(mMotionSpecularMatrix);
                    paint.setShader(mMotionSpecularShader);
                    paint.setColor(0xFFFFFFFF);
                    paint.setAlpha(alphaInt);
                    if (cornerRadius > 0f) {
                        canvas.drawRoundRect(
                                drawLeft,
                                drawTop,
                                drawRight,
                                drawBottom,
                                cornerRadius,
                                cornerRadius,
                                paint);
                    } else {
                        canvas.drawRect(drawLeft, drawTop, drawRight, drawBottom, paint);
                    }
                }
            }
        } finally {
            paint.setShader(null);
            paint.setXfermode(null);
            canvas.restoreToCount(save);
        }
    }

    final boolean isMotionCulledChild(@Nullable final View child) {
        if (!mHasMotionCulling || child == null) {
            return false;
        }
        final int count = getChildCount();
        if (mMotionChildCount != count) {
            return false;
        }
        final int index = indexOfChild(child);
        return index >= 0 && index < mMotionChildCount && mMotionCulledBuffer[index];
    }

    private void removeMotionCulledViews(final ArrayList<View> views, final int start) {
        if (!mHasMotionCulling || views == null) {
            return;
        }
        for (int index = views.size() - 1; index >= start; index--) {
            View current = views.get(index);
            boolean culled = false;
            if (current != null && current != this) {
                while (current != null) {
                    final ViewParent parent = current.getParent();
                    if (parent == this) {
                        culled = isMotionCulledChild(current);
                        break;
                    }
                    current = parent instanceof View ? (View) parent : null;
                }
            }
            if (culled) {
                views.remove(index);
            }
        }
    }

    private boolean isPointInTransformedChild(
            @NonNull final View child, final float x, final float y) {
        final int width = child.getWidth();
        final int height = child.getHeight();
        if (width <= 0 || height <= 0) {
            return false;
        }
        final float localX = x + getScrollX() - child.getLeft();
        final float localY = y + getScrollY() - child.getTop();
        final Matrix matrix = child.getMatrix();
        final float mappedX;
        final float mappedY;
        if (matrix == null) {
            mappedX = localX - child.getTranslationX();
            mappedY = localY - child.getTranslationY();
        } else if (matrix.isIdentity()) {
            mappedX = localX;
            mappedY = localY;
        } else {
            if (!matrix.invert(mMotionInverseMatrixScratch)) {
                return false;
            }
            mMotionPointScratch[0] = localX;
            mMotionPointScratch[1] = localY;
            mMotionInverseMatrixScratch.mapPoints(mMotionPointScratch);
            mappedX = mMotionPointScratch[0];
            mappedY = mMotionPointScratch[1];
        }
        return mappedX >= 0f && mappedX < width && mappedY >= 0f && mappedY < height;
    }

    private boolean dispatchTransformedMotionToChild(
            @NonNull final MotionEvent event,
            @NonNull final View child,
            final boolean isTouch,
            final boolean isHover,
            final int overrideAction) {
        final int originalAction = event.getAction();
        final boolean changeAction = overrideAction != originalAction;
        if (isTouch && overrideAction == MotionEvent.ACTION_CANCEL) {
            final MotionEvent cancelEvent = MotionEvent.obtain(event);
            try {
                cancelEvent.setAction(MotionEvent.ACTION_CANCEL);
                return child.dispatchTouchEvent(cancelEvent);
            } finally {
                cancelEvent.recycle();
            }
        }
        final float offsetX = getScrollX() - child.getLeft();
        final float offsetY = getScrollY() - child.getTop();
        final Matrix matrix = child.getMatrix();
        final boolean hasMatrix = matrix != null && !matrix.isIdentity();
        final boolean needsPointerSource =
                isHover && (event.getSource() & InputDevice.SOURCE_CLASS_POINTER) == 0;
        if (!hasMatrix && !changeAction && !needsPointerSource) {
            event.offsetLocation(offsetX, offsetY);
            try {
                return isTouch
                        ? child.dispatchTouchEvent(event)
                        : child.dispatchGenericMotionEvent(event);
            } finally {
                event.offsetLocation(-offsetX, -offsetY);
            }
        }
        final MotionEvent transformed = MotionEvent.obtain(event);
        try {
            if (changeAction) {
                transformed.setAction(overrideAction);
            }
            if (needsPointerSource) {
                transformed.setSource(transformed.getSource() | InputDevice.SOURCE_CLASS_POINTER);
            }
            transformed.offsetLocation(offsetX, offsetY);
            if (hasMatrix) {
                if (!matrix.invert(mMotionInverseMatrixScratch)) {
                    return false;
                }
                transformed.transform(mMotionInverseMatrixScratch);
            }
            return isTouch
                    ? child.dispatchTouchEvent(transformed)
                    : child.dispatchGenericMotionEvent(transformed);
        } finally {
            transformed.recycle();
        }
    }

    private boolean dispatchMotionCulledTouchEvent(@NonNull final MotionEvent ev) {
        final int action = ev.getAction();
        final int actionMasked = action & MotionEvent.ACTION_MASK;
        if (actionMasked == MotionEvent.ACTION_DOWN && mMotionTouchTarget != null) {
            final View previous = mMotionTouchTarget;
            mMotionTouchTarget = null;
            dispatchTransformedMotionToChild(ev, previous, true, false, MotionEvent.ACTION_CANCEL);
        }
        final boolean intercepted;
        if (actionMasked == MotionEvent.ACTION_DOWN || mMotionTouchTarget != null) {
            if (!mChildDisallowsIntercept) {
                intercepted = onInterceptTouchEvent(ev);
                ev.setAction(action);
            } else {
                intercepted = false;
            }
        } else {
            intercepted = true;
        }
        final boolean canceled = actionMasked == MotionEvent.ACTION_CANCEL;
        boolean alreadyDispatched = false;
        if (!canceled
                && !intercepted
                && mMotionTouchTarget == null
                && (actionMasked == MotionEvent.ACTION_DOWN
                        || actionMasked == MotionEvent.ACTION_HOVER_MOVE)) {
            final int childCount = getChildCount();
            if (childCount > 0) {
                final float x = ev.getX(0);
                final float y = ev.getY(0);
                final int[] order = acquireHitTestOrder(childCount);
                try {
                    final int effectiveCount = Math.min(childCount, order.length);
                    for (int i = effectiveCount - 1; i >= 0; i--) {
                        final View child = childAtOrderedIndex(effectiveCount, order[i]);
                        if (child == null
                                || (child.getVisibility() != VISIBLE
                                        && child.getAnimation() == null)
                                || !isPointInTransformedChild(child, x, y)) {
                            continue;
                        }
                        if (dispatchTransformedMotionToChild(ev, child, true, false, action)) {
                            mMotionTouchTarget = child;
                            alreadyDispatched = true;
                            break;
                        }
                    }
                } finally {
                    releaseHitTestOrder(order);
                }
            }
        }
        final boolean handled;
        if (mMotionTouchTarget == null) {
            final int savedAction = ev.getAction();
            if (canceled && savedAction != MotionEvent.ACTION_CANCEL) {
                ev.setAction(MotionEvent.ACTION_CANCEL);
            }
            try {
                handled = onTouchEvent(ev);
            } finally {
                if (canceled && savedAction != MotionEvent.ACTION_CANCEL) {
                    ev.setAction(savedAction);
                }
            }
        } else if (alreadyDispatched) {
            handled = true;
        } else {
            final boolean cancelChild = canceled || intercepted;
            final View target = mMotionTouchTarget;
            if (cancelChild) {
                mMotionTouchTarget = null;
            }
            handled =
                    dispatchTransformedMotionToChild(
                            ev,
                            target,
                            true,
                            false,
                            cancelChild ? MotionEvent.ACTION_CANCEL : action);
        }
        if (canceled
                || actionMasked == MotionEvent.ACTION_UP
                || actionMasked == MotionEvent.ACTION_HOVER_MOVE) {
            mMotionTouchTarget = null;
            mMotionTouchActive = false;
        }
        return handled;
    }

    @Override
    public void addChildrenForAccessibility(final ArrayList<View> children) {
        if (mPassive) {
            return;
        }
        final int start = children.size();
        super.addChildrenForAccessibility(children);
        if (mHasMotionCulling) {
            removeMotionCulledViews(children, start);
        }
    }

    @Override
    public void findViewsWithText(
            final ArrayList<View> results, final CharSequence text, final int flags) {
        // Accessibility's global text query walks visible views independently of importance.
        if (mPassive) {
            return;
        }
        final int start = results.size();
        super.findViewsWithText(results, text, flags);
        if (mHasMotionCulling) {
            removeMotionCulledViews(results, start);
        }
    }

    @Override
    public boolean dispatchKeyEvent(final KeyEvent event) {
        if (mPassive) return false;
        final int keyCode = event.getKeyCode();
        final int action = event.getAction();
        if (action == KeyEvent.ACTION_UP && keyCode == mLastNavRepeatKeyCode) {
            resetNavRepeatState();
        }
        if (mItemGestures != null && mItemGestures.key(event, mNavigation)) return true;
        if (mDragRangeSelectController != null
                && mDragRangeSelectController.onHostKeyEvent(event, mNavigation)) return true;
        if (mCardDeckController != null && mCardDeckController.onHostKeyEvent(event)) return true;
        if (mCheckedItems != null && mCheckedItems.key(event, mNavigation)) return true;
        if (keyCode == KeyEvent.KEYCODE_TAB
                && action == KeyEvent.ACTION_DOWN
                && (event.hasNoModifiers() || event.hasModifiers(KeyEvent.META_SHIFT_ON))
                && this instanceof ListView
                && hasFocus()
                && canRevealTab()) {
            if (mTabReveal == null) mTabReveal = new TabReveal();
            mTabReveal.begin(event.isShiftPressed() ? FOCUS_BACKWARD : FOCUS_FORWARD);
            final boolean consumed = super.dispatchKeyEvent(event);
            mTabReveal.finish(consumed);
            return consumed;
        }
        if (super.dispatchKeyEvent(event)) return true;
        if (isConfirmKey(keyCode)
                && !isFocused()
                && (action == KeyEvent.ACTION_UP
                        ? mConfirmKeyCode == keyCode
                        : event.hasNoModifiers() || mConfirmKeyCode == keyCode)) {
            return event.dispatch(this, getKeyDispatcherState(), this);
        }
        if (action != KeyEvent.ACTION_DOWN || !event.hasNoModifiers()) return false;
        if (isFocused() && CollectionNavigation.isPageOrBoundaryKey(keyCode)) return false;
        return dispatchNavigationKey(keyCode, event);
    }

    @Override
    public boolean onKeyDown(final int keyCode, final KeyEvent event) {
        if (!mPassive && event != null) {
            if (isConfirmKey(keyCode)) {
                final int repeatCount = event.getRepeatCount();
                if (repeatCount == 0) {
                    if (event.hasNoModifiers() && beginConfirmKey(keyCode, event)) {
                        return true;
                    }
                } else if (mConfirmKeyCode == keyCode) {
                    if (event.isLongPress()
                            && !mConfirmLongPressed
                            && getKeyDispatcherState() == null) {
                        onKeyLongPress(keyCode, event);
                    }
                    return true;
                }
            } else if (event.hasNoModifiers()
                    && CollectionNavigation.isPageOrBoundaryKey(keyCode)
                    && dispatchNavigationKey(keyCode, event)) {
                return true;
            }
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean onKeyLongPress(final int keyCode, final KeyEvent event) {
        if (!mPassive && isConfirmKey(keyCode) && mConfirmKeyCode == keyCode) {
            final View row = resolveLiveConfirmRow();
            clearConfirmPressedState();
            if (row != null
                    && ((mItemGestures != null && mItemGestures.pickUpFromKeyboard(row))
                            || onLongClick(row))) {
                mConfirmLongPressed = true;
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                return true;
            }
            return false;
        }
        return super.onKeyLongPress(keyCode, event);
    }

    @Override
    public boolean onKeyUp(final int keyCode, final KeyEvent event) {
        if (!mPassive && event != null && isConfirmKey(keyCode) && mConfirmKeyCode == keyCode) {
            final boolean tracked = event.isTracking() || getKeyDispatcherState() == null;
            final boolean canceled = event.isCanceled();
            final boolean longPressed = mConfirmLongPressed;
            final View row = resolveLiveConfirmRow();
            resetConfirmKeyState();
            if (tracked && !canceled && !longPressed && row != null) {
                if (getOnItemClickListener() == null) {
                    playSoundEffect(SoundEffectConstants.CLICK);
                }
                onClick(row);
            }
            return true;
        }
        return super.onKeyUp(keyCode, event);
    }

    private static boolean isConfirmKey(final int keyCode) {
        return keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
                || keyCode == KeyEvent.KEYCODE_BUTTON_A;
    }

    private boolean beginConfirmKey(final int keyCode, final KeyEvent event) {
        final View focused = findFocus();
        if (focused != null && focused.onCheckIsTextEditor()) return false;
        final View row = resolveConfirmTargetRow();
        if (row == null) return false;
        final int position = getPositionForView(row);
        if (!canHandleConfirmRow(row, position)) return false;
        clearConfirmPressedState();
        mConfirmKeyCode = keyCode;
        mConfirmLongPressed = false;
        mConfirmTargetRow = row;
        row.setPressed(true);
        event.startTracking();
        return true;
    }

    private View resolveConfirmTargetRow() {
        if (mPassive || !isEnabled() || mAdapter == null) return null;
        final View focusedChild = getFocusedChild();
        if (focusedChild != null) {
            final int pos = getPositionForView(focusedChild);
            if (pos != INVALID_POSITION && isItemEnabled(focusedChild, pos)) {
                return focusedChild;
            }
            return null;
        }
        final int selected = getSelectedItemPosition();
        if (selected != INVALID_POSITION && isPositionEnabled(selected)) {
            final View row = sceneLayout().getViewForPosition(selected);
            if (row != null && isRowViewEnabled(row)) {
                return row;
            }
        }
        return null;
    }

    private View resolveLiveConfirmRow() {
        final View tracked = mConfirmTargetRow;
        if (tracked != null
                && tracked.getParent() == this
                && getPositionForView(tracked) != INVALID_POSITION
                && isItemEnabled(tracked)) {
            return tracked;
        }
        return resolveConfirmTargetRow();
    }

    private boolean canHandleConfirmRow(final View row, final int position) {
        if (!isPositionEnabled(position)) return false;
        final LayoutManager<Cell> layout = sceneLayout();
        return getOnItemClickListener() != null
                || getOnItemLongClickListener() != null
                || mCheckedItems != null
                || layout.isTapToSnapEnabled()
                || willConsumeClickForFocus(row, position)
                || mItemGestures != null
                || mDragRangeSelectController != null;
    }

    private void clearConfirmPressedState() {
        final View target = mConfirmTargetRow;
        if (target != null) {
            mConfirmTargetRow = null;
            target.setPressed(false);
        }
    }

    private void resetConfirmKeyState() {
        clearConfirmPressedState();
        mConfirmKeyCode = KeyEvent.KEYCODE_UNKNOWN;
        mConfirmLongPressed = false;
    }

    private void resetNavRepeatState() {
        mLastNavRepeatKeyCode = KeyEvent.KEYCODE_UNKNOWN;
        mLastNavRepeatEventTimeMs = -1L;
    }

    private boolean dispatchNavigationKey(final int keyCode, final KeyEvent event) {
        if (!CollectionNavigation.isNavigationKey(keyCode)) return false;
        final int repeatCount = event.getRepeatCount();
        final boolean repeating = repeatCount > 0;
        final long eventTime = event.getEventTime();
        if (!repeating
                && CollectionNavigation.isDirectionalKey(keyCode)
                && mGenericScroll.shouldDedupeDpadKey(keyCode, eventTime)) {
            return true;
        }
        if (repeating) {
            if (isLayoutRequested()) return true;
            if (mLastNavRepeatKeyCode == keyCode
                    && mLastNavRepeatEventTimeMs >= 0L
                    && eventTime >= mLastNavRepeatEventTimeMs
                    && (eventTime - mLastNavRepeatEventTimeMs) < DPAD_REPEAT_MIN_INTERVAL_MS) {
                return true;
            }
        }
        mLastNavRepeatKeyCode = keyCode;
        mLastNavRepeatEventTimeMs = eventTime;
        if (mNavigation.move(keyCode, repeating)) {
            return true;
        }
        if (CollectionNavigation.isDirectionalKey(keyCode)
                && isInTouchMode()
                && findFocus() == null) {
            return mNavigation.enterVisibleFocus(keyCode);
        }
        return false;
    }

    final boolean navigateFromJoystick(final int keyCode, final boolean repeating) {
        if (mPassive || !isEnabled()) return false;
        if (mNavigation.move(keyCode, repeating)) {
            return true;
        }
        if (CollectionNavigation.isDirectionalKey(keyCode)
                && isInTouchMode()
                && findFocus() == null) {
            return mNavigation.enterVisibleFocus(keyCode);
        }
        return false;
    }

    final void playNavigationSound(final int direction, final boolean repeating) {
        final int effect = resolveNavigationSoundEffect(direction, repeating);
        if (effect >= 0) {
            playSoundEffect(effect);
        }
    }

    private int resolveNavigationSoundEffect(final int direction, final boolean repeating) {
        final int normalized = normalizeFocusDirection(direction);
        if (normalized != View.FOCUS_LEFT
                && normalized != View.FOCUS_RIGHT
                && normalized != View.FOCUS_UP
                && normalized != View.FOCUS_DOWN) {
            return -1;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return Api31SoundEffects.constantForFocusDirection(normalized, repeating);
        }
        switch (normalized) {
            case View.FOCUS_LEFT:
                return SoundEffectConstants.NAVIGATION_LEFT;
            case View.FOCUS_RIGHT:
                return SoundEffectConstants.NAVIGATION_RIGHT;
            case View.FOCUS_UP:
                return SoundEffectConstants.NAVIGATION_UP;
            case View.FOCUS_DOWN:
            default:
                return SoundEffectConstants.NAVIGATION_DOWN;
        }
    }

    private int normalizeFocusDirection(final int direction) {
        if (direction == View.FOCUS_FORWARD || direction == View.FOCUS_BACKWARD) {
            final boolean forward = direction == View.FOCUS_FORWARD;
            if (sceneLayout().isVerticalScroll()) {
                return forward ? View.FOCUS_DOWN : View.FOCUS_UP;
            }
            final boolean rtl = getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
            return (forward != rtl) ? View.FOCUS_RIGHT : View.FOCUS_LEFT;
        }
        return direction;
    }

    @Override
    public View focusSearch(final int direction) {
        if (mTabReveal != null) mTabReveal.searching(this, direction);
        return super.focusSearch(direction);
    }

    @Override
    public View focusSearch(final View focused, final int direction) {
        if (mTabReveal != null) mTabReveal.searching(focused, direction);
        return super.focusSearch(focused, direction);
    }

    final boolean canRevealTab() {
        final LayoutManager<Cell> layout = sceneLayout();
        return isEnabled()
                && mFocusKeyline == null
                && !mPassive
                && !mInLayoutFrame
                && !isInLayout()
                && !isInCollectionLayoutPass()
                && !isInTouchMode()
                && !mPointerDown
                && isAttachedToWindow()
                && hasWindowFocus()
                && currentScrollState() == ScrollState.idle
                && !mAdapterViewInitializer.getChildTouchListener().isAFingerDown()
                && !layout.hasPendingJump()
                && !layout.hasPendingReveal()
                && !layout.hasPendingShelfRestore();
    }

    private final class TabReveal implements Runnable {
        private View mFrom;
        private View mTarget;
        private int mDirection;
        private int mGeneration;
        private long mRequest;
        private boolean mSearching;
        private boolean mRetried;

        void begin(final int direction) {
            cancel();
            mDirection = direction;
            mFrom = findFocus();
            mGeneration = sceneLayout().bindingGeneration();
            mRequest = sceneLayout().viewportRequest();
            mSearching = false;
            mRetried = false;
        }

        void finish(final boolean consumed) {
            if (consumed || mTarget != null || !current()) cancel();
            else postOnAnimation(this);
        }

        void collecting(final int direction) {
            if (mFrom != null && direction == mDirection) mSearching = true;
        }

        void searching(final View from, final int direction) {
            if (mFrom != null) mSearching = from == mFrom && direction == mDirection;
        }

        void focused(final View focus) {
            if (mFrom == null) return;
            if (!mSearching
                    || !hasFocus()
                    || (isFocused() && (mFrom != AbstractAdapterView.this || mTarget != null))
                    || focus == mFrom
                    || (mTarget != null && focus != mTarget)) {
                cancel();
            } else {
                mTarget = focus;
            }
        }

        void cancel() {
            if (mFrom == null) return;
            removeCallbacks(this);
            mFrom = null;
            mTarget = null;
        }

        private boolean current() {
            return mFrom != null
                    && canRevealTab()
                    && mGeneration == sceneLayout().bindingGeneration()
                    && mRequest == sceneLayout().viewportRequest();
        }

        @Override
        public void run() {
            final View focus = mTarget;
            if (current()
                    && focus != null
                    && focus == findFocus()
                    && (Build.VERSION.SDK_INT < 25 || focus.getRevealOnFocusHint())) {
                if (isLayoutRequested() && !mRetried) {
                    mRetried = true;
                    postOnAnimation(this);
                    return;
                }
                if (!isLayoutRequested()) reveal(focus);
            }
            mFrom = null;
            mTarget = null;
        }

        private void reveal(final View focus) {
            final ListTabFocus tabs = tabFocus(mDirection);
            if (tabs == null) return;
            final int distance = tabs.revealDistance(focus, sceneLayout().isVerticalScroll());
            if (distance != 0 && current() && focus == findFocus()) moveViewportByPixels(distance);
        }
    }

    final void describeItem(final View item, final AccessibilityNodeInfo info) {
        mAccessibility.describeItem(item, info);
        if (mCheckedItems != null) mCheckedItems.describe(getPositionForView(item), info);
        if (mItemGestures != null) mItemGestures.describe(getPositionForView(item), info);
    }

    final boolean performChoiceAction(final View item, final int action) {
        return mCheckedItems != null && mCheckedItems.action(getPositionForView(item), action);
    }

    final boolean performItemAction(final View item, final int action) {
        return mItemGestures != null && mItemGestures.perform(getPositionForView(item), action);
    }

    final void focusItem(final int target, final int direction) {
        focusItem(target, direction, false, true);
    }

    final void focusItem(
            final int target,
            final int direction,
            final boolean repeating,
            final boolean allowHardJump) {
        final LayoutManager<Cell> layout = mAdapterViewInitializer.getLayoutManager();
        layout.cancelReveal();
        final View outgoingFocus = findFocus();
        final boolean hasOutgoingRect =
                outgoingFocus != null
                        && outgoingFocus != this
                        && FocusKeylineController.computeUntransformedBounds(
                                this, outgoingFocus, mFocusRectScratch);
        layout.selectPosition(target);
        int appliedTotal = 0;
        boolean scrolled = false;
        if (!layout.isPositionDrawn(target)) {
            boolean admitted = false;
            if (!allowHardJump) {
                for (int attempt = 0; attempt < 3 && !layout.isPositionDrawn(target); attempt++) {
                    final int step = layout.adjacentFocusScrollDelta(this, target);
                    if (step == 0) break;
                    final int applied = scrollForInput(step, false, repeating);
                    appliedTotal += applied;
                    scrolled = true;
                    if (applied == 0) break;
                }
                admitted = layout.isPositionDrawn(target);
            }
            if (!admitted) {
                layout.bringCellIntoLayout(target);
                appliedTotal += scrollForInput(0, false, repeating);
                scrolled = true;
            }
        }
        View child = layout.getViewForPosition(target);
        if (child == null) {
            if (!scrolled) {
                appliedTotal += scrollForInput(0, false, repeating);
                scrolled = true;
                child = layout.getViewForPosition(target);
            }
            if (child == null) return;
        }
        int revealDelta = layout.focusScrollDistance(target, child, direction);
        if (revealDelta == 0) {
            revealDelta = computeFocusRevealDelta(layout, child);
        }
        if (revealDelta != 0) {
            appliedTotal += scrollForInput(revealDelta, false, repeating);
            scrolled = true;
        } else if (!scrolled) {
            if (currentScrollState() != ScrollState.idle) {
                scrollForInput(0, false, repeating);
            } else {
                layout.commitFocusSelection();
            }
        }
        final View liveChild = layout.getViewForPosition(target);
        final View targetChild = liveChild != null ? liveChild : child;
        boolean focused = false;
        if (hasOutgoingRect) {
            if (appliedTotal != 0) {
                if (layout.isVerticalScroll()) {
                    mFocusRectScratch.offset(0, appliedTotal);
                } else {
                    mFocusRectScratch.offset(appliedTotal, 0);
                }
            }
            mFocusRectScratch.offset(-targetChild.getLeft(), -targetChild.getTop());
            AbstractAdapterView<?, ?> nestedShelf = null;
            if (targetChild instanceof AbstractAdapterView
                    && ((AbstractAdapterView<?, ?>) targetChild).mShelfBinding != null) {
                nestedShelf = (AbstractAdapterView<?, ?>) targetChild;
            } else if (targetChild instanceof ViewGroup) {
                final ViewGroup group = (ViewGroup) targetChild;
                for (int i = 0, count = group.getChildCount(); i < count; i++) {
                    final View childView = group.getChildAt(i);
                    if (childView instanceof AbstractAdapterView
                            && ((AbstractAdapterView<?, ?>) childView).mShelfBinding != null) {
                        nestedShelf = (AbstractAdapterView<?, ?>) childView;
                        break;
                    }
                }
            }
            if (nestedShelf != null) {
                focused = nestedShelf.requestFocus(direction, mFocusRectScratch);
            } else if (targetChild instanceof ViewGroup) {
                final View spatial =
                        FocusFinder.getInstance()
                                .findNextFocusFromRect(
                                        (ViewGroup) targetChild, mFocusRectScratch, direction);
                if (spatial != null) {
                    focused = spatial.requestFocus(direction, mFocusRectScratch);
                }
            }
            if (!focused) {
                focused = targetChild.requestFocus(direction, mFocusRectScratch);
            }
        } else {
            focused = targetChild.requestFocus(direction);
        }
        if (!focused && isInTouchMode()) {
            focused = targetChild.requestFocusFromTouch();
        }
        if (!focused && !requestFocus() && isInTouchMode()) {
            requestFocusFromTouch();
        }
    }

    private int computeFocusRevealDelta(final LayoutManager<Cell> layout, final View child) {
        final ScrollDirectionManager axis = layout.getScrollDirectionManager();
        int start = layout.getStartSizePadding();
        final int end = start + layout.getSizeInsidePadding(this);
        final View pinned = layout.getPinnedHeading();
        if (pinned != null && pinned != child && pinned.getParent() == this) {
            final int headingEnd = axis.getViewEnd(pinned);
            if (headingEnd > start && headingEnd < end) {
                start = headingEnd;
            }
        }
        if (mItemMotionPolicy instanceof SpatialMotionPolicy && !isInTouchMode()) {
            final int viewportCenter = start + (end - start) / 2;
            final int childCenter = (axis.getViewStart(child) + axis.getViewEnd(child)) / 2;
            return layout.axisDelta(viewportCenter - childCenter);
        }
        final int before = start - axis.getViewStart(child);
        final int after = end - axis.getViewEnd(child);
        if (before > 0 && after < 0) return 0;
        if (before > 0) return layout.axisDelta(before);
        if (after < 0) return layout.axisDelta(after);
        return 0;
    }

    @Override
    public void setAccessibilityDelegate(final AccessibilityDelegate delegate) {
        mAccessibilityDelegate = delegate;
        super.setAccessibilityDelegate(delegate);
        mHasAccessibilityDelegate = delegate != null;
    }

    @Nullable
    final AccessibilityDelegate getCurrentAccessibilityDelegate() {
        return mAccessibilityDelegate;
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(final AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        if (mAccessibility != null) mAccessibility.describe(info);
        if (mCardDeckController != null) mCardDeckController.populateAccessibilityNodeInfo(info);
    }

    @Override
    public boolean performAccessibilityAction(final int action, final Bundle arguments) {
        if (mPassive) return false;
        if (mCardDeckController != null && mCardDeckController.performAccessibilityAction(action)) {
            return true;
        }
        final int direction = mAccessibility.direction(action);
        if (direction == 0) return super.performAccessibilityAction(action, arguments);
        if (!isEnabled() || !canScrollInDirection(direction)) return false;
        final int page = mAdapterViewInitializer.getLayoutManager().getSizeInsidePadding(this);
        return scrollForInput(-direction * page) != 0;
    }

    final boolean canScrollInDirection(final int direction) {
        return !mPassive && sceneLayout().canScrollForInput(sceneLayout().axisDelta(direction));
    }

    @Override
    public boolean canScrollHorizontally(final int direction) {
        return mAdapterViewInitializer != null
                && !mAdapterViewInitializer.getLayoutManager().isVerticalScroll()
                && canScrollInDirection(direction);
    }

    @Override
    public boolean canScrollVertically(final int direction) {
        return mAdapterViewInitializer != null
                && mAdapterViewInitializer.getLayoutManager().isVerticalScroll()
                && canScrollInDirection(direction);
    }

    final int scrollForInput(final int displacement) {
        LayoutManager.clearReveal(sceneLayout());
        return scrollForInput(displacement, false, false);
    }

    private int scrollForInput(final int displacement, final boolean measurePixels) {
        return scrollForInput(displacement, measurePixels, false);
    }

    final int scrollForInput(
            final int displacement, final boolean measurePixels, final boolean repeating) {
        mScrollBarAwakenedThisFrame = false;
        final LayoutManager<Cell> layout = sceneLayout();
        final long request = layout.viewportRequest();
        mNestedDrag.stopFling();
        if (!repeating) {
            cancelPrefetch();
        }
        discardFlingLayers(false);
        final int generation = layout.bindingGeneration();
        final long before = measurePixels ? layout.exactScrollOffset() : UNKNOWN_SCROLL_OFFSET;
        if (measurePixels
                && (request != layout.viewportRequest()
                        || generation != layout.bindingGeneration())) return 0;
        final ChildTouchGestureListener motion = mAdapterViewInitializer.getChildTouchListener();
        final boolean wasMoving =
                currentScrollState() != ScrollState.idle || mWasMovingForWorkloadHint;
        final ScrollCompletion.Outcome outcome =
                measurePixels
                        ? ScrollCompletion.Outcome.REPLACED
                        : ScrollCompletion.Outcome.INTERRUPTED;
        final long now = nowFrameTimeNanos();
        mCurrentFrameTimeNanos = now;
        final ThermalGovernor.Tier thermalTier = mThermalGovernor.update(now);
        applyEffectivePrefetchCount(thermalTier, false);
        final Animation animation = motion.discreteScroll(displacement, outcome);
        mHasPendingVsyncFrame = false;
        mHasCoalescedDragPending = false;
        clearPendingProgrammaticJumpVote();
        setDragPredictionOffset(0f);
        final int frame =
                layOutCells(
                        layout,
                        animation,
                        animation.getDisplacement(),
                        getLeft(),
                        getTop(),
                        getRight(),
                        getBottom(),
                        !isLayoutRequested(),
                        false,
                        0f);
        layout.clearSettlingLandingZone();
        layout.clearPlannedCandidates();
        final int adapterDir;
        if (repeating) {
            final int physicalBias = frame != 0 ? frame : displacement;
            adapterDir = physicalBias != 0 ? layout.physicalToAdapterDirection(physicalBias) : 0;
        } else {
            adapterDir = 0;
        }
        if (mWorkingRangeTracker.hasSubscribers() || mEffectivePrefetchCount > 0) {
            updateWorkingRangeFromLayout(layout, thermalTier, adapterDir);
        }
        if (repeating
                && mPrefetch != null
                && thermalTier != ThermalGovernor.Tier.SEVERE
                && frame != 0) {
            mPrefetch.scheduleWithDeadline(layout.axisDelta(frame), 0L, 0L, false);
        }
        final long after =
                before == UNKNOWN_SCROLL_OFFSET || generation != layout.bindingGeneration()
                        ? UNKNOWN_SCROLL_OFFSET
                        : layout.exactScrollOffset();
        final int applied = after == UNKNOWN_SCROLL_OFFSET ? frame : (int) (before - after);
        final boolean moved = frame != 0 || applied != 0;
        if (moved && hasEnabledScrollBar()) {
            mScrollBarAwakenedThisFrame = awakenScrollBars();
        }
        if (!mPointerDown) {
            if (repeating && moved) {
                armProgrammaticJumpVote(true);
            } else {
                if (moved || wasMoving || mWasMovingForWorkloadHint) {
                    recordMotionEndedForWorkloadHint(now);
                }
                mFrameRateController.onIdle();
            }
        }
        commitScrollItems(ScrollState.idle);
        maybeEmitSnapCrossingHaptic(applied != 0 ? applied : frame, ScrollState.idle);
        scheduleScrollAccessibilityEvent(applied != 0 ? applied : frame);
        mScrollListenerDispatcher.dispatch(this, applied, ScrollState.idle, ScrollState.idle);
        mScrollListenerDispatcher.dispatchItems(this);
        applyItemMotionPolicyIfNeeded();
        invalidateAfterLayoutFrame(false, moved);
        return applied;
    }

    final int layoutTouchDrag() {
        final boolean needsMeasure = isLayoutRequested();
        if (needsMeasure) {
            final LayoutManager<Cell> layout = mAdapterViewInitializer.getLayoutManager();
            layout.measure(this, layout.getWidthMeasureSpec(), layout.getHeightMeasureSpec());
        }
        final int applied =
                layoutFrame(getLeft(), getTop(), getRight(), getBottom(), !needsMeasure);
        invalidateAfterLayoutFrame(needsMeasure, applied != 0);
        return -applied;
    }

    @Override
    public boolean dispatchHoverEvent(final MotionEvent event) {
        if (mPassive) {
            return false;
        }
        final int action = event.getAction();
        if (!mHasMotionCulling && mMotionHoverTarget == null) {
            mSuperHoverActive =
                    action == MotionEvent.ACTION_HOVER_ENTER
                            || action == MotionEvent.ACTION_HOVER_MOVE;
            return super.dispatchHoverEvent(event);
        }
        if (mSuperHoverActive) {
            mSuperHoverActive = false;
            final MotionEvent exitEvent = MotionEvent.obtain(event);
            try {
                exitEvent.setAction(MotionEvent.ACTION_HOVER_EXIT);
                super.dispatchHoverEvent(exitEvent);
            } finally {
                exitEvent.recycle();
            }
        }
        final View previousTarget = mMotionHoverTarget;
        View nextTarget = null;
        boolean handled = false;
        if (action != MotionEvent.ACTION_HOVER_EXIT) {
            final int childCount = getChildCount();
            if (childCount > 0) {
                final float x = event.getX();
                final float y = event.getY();
                final int[] order = acquireHitTestOrder(childCount);
                try {
                    final int effectiveCount = Math.min(childCount, order.length);
                    for (int i = effectiveCount - 1; i >= 0; i--) {
                        final View child = childAtOrderedIndex(effectiveCount, order[i]);
                        if (child == null
                                || (child.getVisibility() != VISIBLE
                                        && child.getAnimation() == null)
                                || !isPointInTransformedChild(child, x, y)) {
                            continue;
                        }
                        if (child == previousTarget) {
                            nextTarget = child;
                            handled =
                                    action == MotionEvent.ACTION_HOVER_MOVE
                                            && dispatchTransformedMotionToChild(
                                                    event,
                                                    child,
                                                    false,
                                                    true,
                                                    MotionEvent.ACTION_HOVER_MOVE);
                            break;
                        }
                        boolean entered =
                                dispatchTransformedMotionToChild(
                                        event, child, false, true, MotionEvent.ACTION_HOVER_ENTER);
                        if (action == MotionEvent.ACTION_HOVER_MOVE
                                && child.getParent() == this
                                && !isMotionCulledChild(child)) {
                            entered |=
                                    dispatchTransformedMotionToChild(
                                            event,
                                            child,
                                            false,
                                            true,
                                            MotionEvent.ACTION_HOVER_MOVE);
                        }
                        if (entered) {
                            nextTarget = child;
                            handled = true;
                            break;
                        }
                    }
                } finally {
                    releaseHitTestOrder(order);
                }
            }
        }
        if (previousTarget != null && previousTarget != nextTarget) {
            if (previousTarget.getParent() == this && !isMotionCulledChild(previousTarget)) {
                dispatchTransformedMotionToChild(
                        event, previousTarget, false, true, MotionEvent.ACTION_HOVER_EXIT);
            }
        }
        mMotionHoverTarget = nextTarget;
        return handled || onHoverEvent(event);
    }

    @Override
    protected boolean dispatchGenericPointerEvent(final MotionEvent event) {
        if (mPassive) {
            return false;
        }
        if (!mHasMotionCulling) {
            return super.dispatchGenericPointerEvent(event);
        }
        final int childCount = getChildCount();
        if (childCount > 0) {
            final float x = event.getX();
            final float y = event.getY();
            final int[] order = acquireHitTestOrder(childCount);
            try {
                final int effectiveCount = Math.min(childCount, order.length);
                for (int i = effectiveCount - 1; i >= 0; i--) {
                    final View child = childAtOrderedIndex(effectiveCount, order[i]);
                    if (child == null
                            || (child.getVisibility() != VISIBLE && child.getAnimation() == null)
                            || !isPointInTransformedChild(child, x, y)) {
                        continue;
                    }
                    if (dispatchTransformedMotionToChild(
                            event, child, false, false, event.getAction())) {
                        return true;
                    }
                }
            } finally {
                releaseHitTestOrder(order);
            }
        }
        return false;
    }

    @Override
    protected boolean dispatchGenericFocusedEvent(final MotionEvent event) {
        if (mPassive) {
            return false;
        }
        if (mHasMotionCulling) {
            final View focusedChild = getFocusedChild();
            if (focusedChild != null && isMotionCulledChild(focusedChild)) {
                return false;
            }
        }
        return super.dispatchGenericFocusedEvent(event);
    }

    @Override
    public boolean onGenericMotionEvent(final MotionEvent event) {
        if (!mPassive
                && mAdapterViewInitializer.getChildTouchListener().getState()
                        != AdapterAnimator.State.scrolling
                && mGenericScroll.scroll(event)) return true;
        return super.onGenericMotionEvent(event);
    }

    @Override
    public boolean dispatchGenericMotionEvent(final MotionEvent event) {
        return !mPassive && super.dispatchGenericMotionEvent(event);
    }

    @Override
    public boolean dispatchTouchEvent(final MotionEvent event) {
        if (mPassive || !isEnabled()) return false;
        final int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            mChildDisallowsIntercept = false;
            mGenericScroll.reset();
            if (mTabReveal != null) mTabReveal.cancel();
        }
        if (mDiscardTouchUntilDown) {
            if (action != MotionEvent.ACTION_DOWN) return true;
            mDiscardTouchUntilDown = false;
        }
        if (mPinchZoomController != null && mPinchZoomController.onHostTouchEvent(event))
            return true;
        if (mCardDeckController != null && mCardDeckController.onHostTouchEvent(event)) return true;
        if (mDragRangeSelectController != null
                && mDragRangeSelectController.onHostTouchEvent(event)) return true;
        if (mItemGestures != null && mItemGestures.touch(event)) return true;
        if (mCheckedItems == null || action != MotionEvent.ACTION_UP)
            return dispatchCollectionTouch(event);
        mClickModifiers = KeyEvent.normalizeMetaState(event.getMetaState());
        try {
            return dispatchCollectionTouch(event);
        } finally {
            mClickModifiers = 0;
        }
    }

    final void cancelCollectionTouch(final MotionEvent source) {
        final MotionEvent cancel = MotionEvent.obtain(source);
        try {
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            dispatchCollectionTouch(cancel);
        } finally {
            cancel.recycle();
        }
    }

    final void cancelCollectionTouchWithoutSnap(final MotionEvent source) {
        final ChildTouchGestureListener listener = mAdapterViewInitializer.getChildTouchListener();
        listener.setSuppressSnapOnCancel(true);
        try {
            cancelCollectionTouch(source);
            listener.cancelTouchWithoutSnap();
        } finally {
            listener.setSuppressSnapOnCancel(false);
        }
    }

    final boolean isDisallowInterceptActive() {
        return mChildDisallowsIntercept;
    }

    @Override
    public void requestDisallowInterceptTouchEvent(final boolean disallowIntercept) {
        super.requestDisallowInterceptTouchEvent(disallowIntercept);
        mChildDisallowsIntercept = disallowIntercept;
        if (disallowIntercept) {
            mDisallowInterceptThisGesture = true;
            if (mTouchPredictionController != null) {
                mTouchPredictionController.reset();
            }
            clearDragPredictionAndInvalidateIfNeeded();
            flushPendingCoalescedDrag();
        }
    }

    private boolean canCoalesceTouchDrag() {
        return mTouchPredictionEnabled
                && !mPassive
                && mSceneHost == null
                && isAttachedToWindow()
                && mNestedDrag != null
                && !mNestedDrag.hasNestedParent()
                && !mDisallowInterceptThisGesture
                && !mMultiPointerThisGesture;
    }

    final boolean coalesceTouchDragFrame() {
        if (!canCoalesceTouchDrag()) {
            return false;
        }
        mWasMovingForWorkloadHint = true;
        mHasCoalescedDragPending = true;
        requestAnimationFrame();
        return true;
    }

    final void flushPendingCoalescedDrag() {
        final ChildTouchGestureListener listener =
                mAdapterViewInitializer != null
                        ? mAdapterViewInitializer.getChildTouchListener()
                        : null;
        final LayoutManager<Cell> layoutManager =
                mAdapterViewInitializer != null ? mAdapterViewInitializer.getLayoutManager() : null;
        final boolean hadCoalescedPending = mHasCoalescedDragPending;
        final boolean hadAdmissionMargins =
                layoutManager != null && layoutManager.hasDragAdmissionMargins();
        mHasCoalescedDragPending = false;
        if (!hadCoalescedPending && !hadAdmissionMargins) {
            return;
        }
        final boolean hasPendingDisplacement =
                hadCoalescedPending && listener != null && listener.hasPendingScrollDisplacement();
        if (hasPendingDisplacement) {
            final int requestedDistance = -listener.pendingScrollDisplacement();
            final boolean previousFlushing = mFlushingCoalescedDrag;
            mFlushingCoalescedDrag = true;
            final int appliedDistance;
            try {
                appliedDistance = layoutTouchDrag();
            } finally {
                mFlushingCoalescedDrag = previousFlushing;
            }
            final int consumed = NestedDrag.clampConsumption(requestedDistance, appliedDistance);
            final int remainder = requestedDistance - consumed;
            if (remainder != 0) {
                mEdges.pull(remainder, mLastTouchCrossAxisPx, mHasLastTouchCrossAxis);
            }
            return;
        }
        if (hadAdmissionMargins) {
            if (isAttachedToWindow() && (isLaidOut() || hasDrawnCells())) {
                final boolean previousFlushing = mFlushingCoalescedDrag;
                mFlushingCoalescedDrag = true;
                try {
                    layoutTouchDrag();
                } finally {
                    mFlushingCoalescedDrag = previousFlushing;
                }
            } else {
                mStagedDragPredictionOffset = 0f;
                layoutManager.setDragAdmissionMargins(0, 0);
            }
        }
    }

    final void clearDragPredictionOnNestedConsumption() {
        mTouchPredictionController.reset();
        clearDragPredictionAndInvalidateIfNeeded();
    }

    private void requestUnbufferedDispatchIfEligible(final MotionEvent event) {
        if (mUnbufferedRequestedThisGesture
                || !mTouchPredictionEnabled
                || mPassive
                || mSceneHost != null
                || mDisallowInterceptThisGesture
                || mMultiPointerThisGesture
                || mNestedDrag.hasNestedParent()
                || event.getPointerCount() != 1) {
            return;
        }
        mUnbufferedRequestedThisGesture = true;
        requestUnbufferedDispatch(event);
    }

    private void recordTouchPredictionSample(final MotionEvent event) {
        if (mSceneHost != null || mNestedDrag.hasNestedParent()) {
            return;
        }
        final boolean vertical = sceneLayout().isVerticalScroll();
        mLastTouchCrossAxisPx = vertical ? event.getX(0) : event.getY(0);
        mHasLastTouchCrossAxis = true;
        mTouchPredictionController.recordMotionEvent(event, vertical, mTrajectoryPredictor);
        if (mDragPredictionOffset != 0f) {
            final float lastRawDelta = mTouchPredictionController.lastRawDeltaPx();
            final boolean microReversal =
                    lastRawDelta != 0f && lastRawDelta * mDragPredictionOffset < 0f;
            final boolean holdStale =
                    mTouchPredictionController.isHoldStale(
                            mTouchPredictionController.lastSampleTimeNanos());
            if (microReversal || holdStale) {
                clearDragPredictionAndInvalidateIfNeeded();
            }
        }
    }

    private float computeRawDragPredictionOffset(
            final LayoutManager<Cell> layoutManager,
            final ThermalGovernor.Tier thermalTier,
            final long physicsTimeNanos,
            final long frameTimeNanos) {
        if (!mTouchPredictionEnabled
                || mItemMotionPolicy != null
                || mPassive
                || mSceneHost != null
                || !mPointerDown
                || mFlushingCoalescedDrag
                || layoutManager == null
                || !layoutManager.supportsSubpixelCanvasTranslation()
                || mEdges.isActive()
                || mNestedDrag.hasNestedParent()
                || mNestedDrag.wasParentConsumedThisGesture()
                || mDisallowInterceptThisGesture
                || mMultiPointerThisGesture
                || thermalTier == ThermalGovernor.Tier.SEVERE
                || (mItemGestures != null && mItemGestures.hasActiveDropTarget())
                || getVisibility() != View.VISIBLE
                || !isShown()) {
            return 0f;
        }
        final long frameIntervalNanos = displayFrameIntervalNanos();
        final long targetPresentationNanos =
                physicsTimeNanos > frameTimeNanos
                        ? physicsTimeNanos
                        : TouchPredictionController.safeAddNanos(
                                frameTimeNanos, frameIntervalNanos);
        final float density = getResources().getDisplayMetrics().density;
        return mTouchPredictionController.computePredictionOffset(
                frameTimeNanos,
                targetPresentationNanos,
                frameIntervalNanos,
                density,
                mTrajectoryPredictor,
                Integer.MAX_VALUE,
                mTrajectoryPredictor.confirmedDirection());
    }

    private float clampDragPredictionForStaging(
            final LayoutManager<Cell> layoutManager,
            final float rawPrediction,
            final int animationId) {
        if (rawPrediction == 0f || !Float.isFinite(rawPrediction) || layoutManager == null) {
            return 0f;
        }
        final int motionDir = rawPrediction > 0f ? 1 : -1;
        final int remainingHeadroomPx =
                layoutManager.getRemainingDragHeadroomPxForStaging(motionDir, animationId);
        return clampToHeadroom(rawPrediction, remainingHeadroomPx);
    }

    private float finalizeDragPredictionOffset(
            final LayoutManager<Cell> layoutManager,
            final float rawPrediction,
            final float stagedPrediction,
            final ScrollState scrollStateAtTheEnd,
            final boolean boundaryClampedFrame) {
        if (rawPrediction == 0f
                || stagedPrediction == 0f
                || !Float.isFinite(rawPrediction)
                || !Float.isFinite(stagedPrediction)
                || scrollStateAtTheEnd != ScrollState.dragging
                || boundaryClampedFrame
                || layoutManager == null
                || !mTouchPredictionEnabled
                || mItemMotionPolicy != null
                || mPassive
                || mSceneHost != null
                || !mPointerDown
                || mFlushingCoalescedDrag
                || mEdges.isActive()
                || mNestedDrag.hasNestedParent()
                || mNestedDrag.wasParentConsumedThisGesture()
                || mDisallowInterceptThisGesture
                || mMultiPointerThisGesture) {
            return 0f;
        }
        final int motionDir = rawPrediction > 0f ? 1 : -1;
        final int remainingHeadroomPx = layoutManager.getRemainingDragHeadroomPx(motionDir);
        if (remainingHeadroomPx <= 0) {
            return 0f;
        }
        final int materializedLimitPx = (int) Math.ceil(Math.abs(stagedPrediction));
        final int effectiveLimitPx = Math.min(remainingHeadroomPx, materializedLimitPx);
        return clampToHeadroom(rawPrediction, effectiveLimitPx);
    }

    private static float clampToHeadroom(final float rawPrediction, final int maxHeadroomPx) {
        if (maxHeadroomPx <= 0 || rawPrediction == 0f || !Float.isFinite(rawPrediction)) {
            return 0f;
        }
        final float limit = (float) maxHeadroomPx;
        final float clamped =
                rawPrediction > 0f
                        ? Math.min(rawPrediction, limit)
                        : Math.max(rawPrediction, -limit);
        return clamped == 0f ? 0f : clamped;
    }

    private boolean dispatchCollectionTouch(final MotionEvent event) {
        final int action = event.getActionMasked();
        final boolean wasMovingBeforeTouchEnd =
                (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP)
                        && (currentScrollState() != ScrollState.idle || mWasMovingForWorkloadHint);
        if (action == MotionEvent.ACTION_DOWN) {
            final boolean wasIdle = currentScrollState() == ScrollState.idle;
            mWasMovingForWorkloadHint = !wasIdle;
            mPointerDown = true;
            mDisallowInterceptThisGesture = false;
            mMultiPointerThisGesture = event.getPointerCount() != 1;
            mUnbufferedRequestedThisGesture = false;
            mHasCoalescedDragPending = false;
            mHasLastTouchCrossAxis = false;
            mNestedDrag.resetGestureState();
            clearPendingProgrammaticJumpVote();
            mTrajectoryPredictor.reset();
            mTouchPredictionController.reset();
            clearDragPredictionAndInvalidateIfNeeded();
            discardFlingLayers(false);
            sceneLayout().clearSettlingLandingZone();
            sceneLayout().clearPlannedCandidates();
            final long nowNanos = nowFrameTimeNanos();
            final ThermalGovernor.Tier thermalTier = mThermalGovernor.update(nowNanos);
            mFrameRateController.onTouchDown(thermalTier);
            if (wasIdle && hasSatisfiedPostIdleRest(nowNanos)) {
                maybeNotifyWorkloadIncrease(
                        WorkloadHintSink.Reason.TOUCH_DOWN, thermalTier, nowNanos);
            }
            if (mTouchPredictionEnabled && !mMultiPointerThisGesture) {
                recordTouchPredictionSample(event);
            }
        } else if (action == MotionEvent.ACTION_POINTER_DOWN
                || action == MotionEvent.ACTION_POINTER_UP
                || event.getPointerCount() != 1) {
            mMultiPointerThisGesture = true;
            mTouchPredictionController.reset();
            clearDragPredictionAndInvalidateIfNeeded();
            flushPendingCoalescedDrag();
        } else if (action == MotionEvent.ACTION_MOVE) {
            if (mTouchPredictionEnabled
                    && !mMultiPointerThisGesture
                    && !mDisallowInterceptThisGesture) {
                requestUnbufferedDispatchIfEligible(event);
                recordTouchPredictionSample(event);
            }
        } else if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP) {
            mTouchPredictionController.reset();
            clearDragPredictionAndInvalidateIfNeeded();
            flushPendingCoalescedDrag();
        }
        mDispatchingTouch = true;
        mGestureObserved = false;
        mHandledOwnTouch = false;
        final boolean handled;
        try {
            if (action == MotionEvent.ACTION_DOWN) {
                if (mHasMotionCulling) {
                    if (mSuperTouchActive) {
                        mSuperTouchActive = false;
                        final MotionEvent cancelSuper = MotionEvent.obtain(event);
                        try {
                            cancelSuper.setAction(MotionEvent.ACTION_CANCEL);
                            super.dispatchTouchEvent(cancelSuper);
                        } finally {
                            cancelSuper.recycle();
                        }
                    }
                    mMotionTouchActive = true;
                    handled = dispatchMotionCulledTouchEvent(event);
                } else {
                    if (mMotionTouchTarget != null) {
                        final View previous = mMotionTouchTarget;
                        mMotionTouchTarget = null;
                        dispatchTransformedMotionToChild(
                                event, previous, true, false, MotionEvent.ACTION_CANCEL);
                    }
                    mMotionTouchActive = false;
                    mSuperTouchActive = true;
                    handled = super.dispatchTouchEvent(event);
                }
            } else if (mMotionTouchActive) {
                handled = dispatchMotionCulledTouchEvent(event);
            } else if (mSuperTouchActive) {
                handled = super.dispatchTouchEvent(event);
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    mSuperTouchActive = false;
                }
            } else if (mHasMotionCulling) {
                handled = dispatchMotionCulledTouchEvent(event);
            } else {
                handled = super.dispatchTouchEvent(event);
            }
        } finally {
            mDispatchingTouch = false;
        }
        if (action == MotionEvent.ACTION_DOWN) {
            if (isEnabled()) {
                mNestedDrag.start();
                if (mNestedDrag.hasNestedParent()) {
                    mTouchPredictionController.reset();
                } else if (mTouchPredictionEnabled
                        && !isNestedScrollingEnabled()
                        && !mMultiPointerThisGesture
                        && !mDisallowInterceptThisGesture) {
                    requestUnbufferedDispatchIfEligible(event);
                }
                mAdapterViewInitializer
                        .getChildTouchListener()
                        .setIsChildConsumingTouch(handled && !mHandledOwnTouch);
            } else {
                mPointerDown = false;
                mDisallowInterceptThisGesture = false;
                mChildDisallowsIntercept = false;
                mMultiPointerThisGesture = false;
                mUnbufferedRequestedThisGesture = false;
                mHasLastTouchCrossAxis = false;
                mNestedDrag.resetGestureState();
                stopNestedScroll();
                mFrameRateController.onIdle();
            }
        } else if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP) {
            mPointerDown = false;
            mDisallowInterceptThisGesture = false;
            mChildDisallowsIntercept = false;
            mMultiPointerThisGesture = false;
            mUnbufferedRequestedThisGesture = false;
            mHasLastTouchCrossAxis = false;
            mNestedDrag.resetGestureState();
            mEdges.release();
            stopNestedScroll();
            if (currentScrollState() == ScrollState.idle) {
                if (wasMovingBeforeTouchEnd || mWasMovingForWorkloadHint) {
                    recordMotionEndedForWorkloadHint(nowFrameTimeNanos());
                }
                if (mAnimationFrameRequested
                        && !mScrollListenerDispatcher.hasUndispatchedScrollState(
                                ScrollState.idle)) {
                    mVsyncScheduler.cancel();
                    mAnimationFrameRequested = false;
                }
                cancelPrefetch();
                final LayoutManager<Cell> layout = sceneLayout();
                layout.clearSettlingLandingZone();
                layout.clearPlannedCandidates();
                refreshWorkingRangeAtRest();
                mFrameRateController.onIdle();
                if (mSceneHost != null) mSceneHost.onForegroundCommitted();
                if (mScrollAccessibilityEventPending) {
                    flushScrollAccessibilityEvent();
                }
            }
        }
        return true;
    }

    private boolean observeGesture(final MotionEvent event) {
        if (!mDispatchingTouch || !mGestureObserved) {
            mGestureConsumed = mNestedDrag.observe(mAdapterViewInitializer, event);
            mGestureObserved = true;
        }
        return mGestureConsumed;
    }

    @Override
    public boolean onTouchEvent(final MotionEvent event) {
        if (mPassive || !isEnabled()) return false;
        final int action = event.getActionMasked();
        final boolean wasMovingBeforeTouchEnd =
                !mDispatchingTouch
                        && (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)
                        && (currentScrollState() != ScrollState.idle || mWasMovingForWorkloadHint);
        if (!mDispatchingTouch) {
            if (action == MotionEvent.ACTION_DOWN) {
                final boolean wasIdle = currentScrollState() == ScrollState.idle;
                mWasMovingForWorkloadHint = !wasIdle;
                mPointerDown = true;
                mDisallowInterceptThisGesture = false;
                mMultiPointerThisGesture = event.getPointerCount() != 1;
                mUnbufferedRequestedThisGesture = false;
                mHasCoalescedDragPending = false;
                mHasLastTouchCrossAxis = false;
                mNestedDrag.resetGestureState();
                clearPendingProgrammaticJumpVote();
                mTrajectoryPredictor.reset();
                mTouchPredictionController.reset();
                clearDragPredictionAndInvalidateIfNeeded();
                discardFlingLayers(false);
                sceneLayout().clearSettlingLandingZone();
                sceneLayout().clearPlannedCandidates();
                final long nowNanos = nowFrameTimeNanos();
                final ThermalGovernor.Tier thermalTier = mThermalGovernor.update(nowNanos);
                mFrameRateController.onTouchDown(thermalTier);
                if (wasIdle && hasSatisfiedPostIdleRest(nowNanos)) {
                    maybeNotifyWorkloadIncrease(
                            WorkloadHintSink.Reason.TOUCH_DOWN, thermalTier, nowNanos);
                }
                if (mTouchPredictionEnabled && !mMultiPointerThisGesture) {
                    recordTouchPredictionSample(event);
                    if (!isNestedScrollingEnabled()) {
                        requestUnbufferedDispatchIfEligible(event);
                    }
                }
            } else if (action == MotionEvent.ACTION_POINTER_DOWN
                    || action == MotionEvent.ACTION_POINTER_UP
                    || event.getPointerCount() != 1) {
                mMultiPointerThisGesture = true;
                mTouchPredictionController.reset();
                clearDragPredictionAndInvalidateIfNeeded();
                flushPendingCoalescedDrag();
            } else if (action == MotionEvent.ACTION_MOVE) {
                if (mTouchPredictionEnabled
                        && !mMultiPointerThisGesture
                        && !mDisallowInterceptThisGesture) {
                    requestUnbufferedDispatchIfEligible(event);
                    recordTouchPredictionSample(event);
                }
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                mTouchPredictionController.reset();
                clearDragPredictionAndInvalidateIfNeeded();
                flushPendingCoalescedDrag();
            }
        }
        mHandledOwnTouch = true;
        observeGesture(event);
        if (!mDispatchingTouch
                && (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)) {
            mPointerDown = false;
            mDisallowInterceptThisGesture = false;
            mChildDisallowsIntercept = false;
            mMultiPointerThisGesture = false;
            mUnbufferedRequestedThisGesture = false;
            mHasLastTouchCrossAxis = false;
            mNestedDrag.resetGestureState();
            if (currentScrollState() == ScrollState.idle) {
                if (wasMovingBeforeTouchEnd || mWasMovingForWorkloadHint) {
                    recordMotionEndedForWorkloadHint(nowFrameTimeNanos());
                }
                if (mAnimationFrameRequested
                        && !mScrollListenerDispatcher.hasUndispatchedScrollState(
                                ScrollState.idle)) {
                    mVsyncScheduler.cancel();
                    mAnimationFrameRequested = false;
                }
                cancelPrefetch();
                final LayoutManager<Cell> layout = sceneLayout();
                layout.clearSettlingLandingZone();
                layout.clearPlannedCandidates();
                refreshWorkingRangeAtRest();
                mFrameRateController.onIdle();
                if (mSceneHost != null) mSceneHost.onForegroundCommitted();
            }
        }
        return true;
    }

    @Override
    public boolean onInterceptTouchEvent(final MotionEvent event) {
        if (mPassive || !isEnabled()) return false;
        final boolean consumed = observeGesture(event);
        if (consumed)
            mAdapterViewInitializer.getChildTouchListener().setIsChildConsumingTouch(false);
        return consumed || super.onInterceptTouchEvent(event);
    }

    boolean willConsumeClickForFocus(final View view, final int position) {
        return false;
    }

    @Override
    public void onClick(final View view) {
        final int clickModifiers = mClickModifiers;
        mClickModifiers = 0;
        if (mPassive || !isEnabled()) return;
        final LayoutManager<Cell> layoutManager = mAdapterViewInitializer.getLayoutManager();
        if (layoutManager == null || mAdapter == null || !isRowViewEnabled(view)) return;

        final int position = getPositionForView(view);
        if (!isPositionEnabled(position)) return;
        final long id = mAdapter.getItemId(position);
        if (willConsumeClickForFocus(view, position)) {
            performItemClick(view, position, id);
            return;
        }
        layoutManager.onItemClick(view, position, id);
        if (mCheckedItems != null) mCheckedItems.click(position, clickModifiers);
        performItemClick(view, position, id);
        if (layoutManager.isTapToSnapEnabled()
                && !mAdapterViewInitializer.getChildTouchListener().isDispatchingSingleTapUp()) {
            final int size = layoutManager.getSizeInsidePadding(this);
            if (layoutManager.getTapSnapDistanceForView(size, view) != 0) {
                mAdapterViewInitializer.getChildTouchListener().snapToTapTarget(view);
            }
        }
    }

    private boolean hasEnabledScrollBar() {
        return isHorizontalScrollBarEnabled() || isVerticalScrollBarEnabled();
    }

    private boolean needsParentRedrawOnMove() {
        return needsParentRedrawOnMove(Build.VERSION.SDK_INT);
    }

    boolean needsParentRedrawOnMove(final int sdkInt) {
        if (sdkInt < Build.VERSION_CODES.M
                || isVerticalFadingEdgeEnabled()
                || isHorizontalFadingEdgeEnabled()) {
            return true;
        }
        final LayoutManager<Cell> layoutManager = mAdapterViewInitializer.getLayoutManager();
        final CellDivider cellDivider = mAdapterViewInitializer.getCellDivider();
        return (mPassive && layoutManager.isPassiveSceneIsolated())
                || (mFlingLayerCache != null && mFlingLayerCache.isActive())
                || (mItemMotionPolicy instanceof SpatialMotionPolicy)
                || mHasMotionDrawOrder
                || mHasMotionOverlay
                || mHasMotionCulling
                || cellDivider.hasDivider()
                || layoutManager.hasVisibleSectionDecorations()
                || mEdges.isActive()
                || (mItemGestures != null && mItemGestures.hasActiveDropTarget())
                || (hasEnabledScrollBar() && !mScrollBarAwakenedThisFrame);
    }

    final void invalidatePassiveScene(final boolean force, final boolean moved) {
        final boolean childrenChanged = consumeChildrenChanged();
        final boolean renderOffsetChanged = consumeRenderOffsetChanged();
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
                || (moved && needsParentRedrawOnMove())) {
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

    private void invalidateAfterLayoutFrame(final boolean force, final boolean moved) {
        final boolean childrenChanged = consumeChildrenChanged();
        final boolean renderOffsetChanged = consumeRenderOffsetChanged();
        final boolean decorationRedraw =
                mAdapterViewInitializer.getLayoutManager().consumeSectionDecorationRedraw();
        if (force
                || childrenChanged
                || renderOffsetChanged
                || decorationRedraw
                || (moved && needsParentRedrawOnMove())) {
            invalidate();
        }
    }

    private static float sanitizeSubpixel(final float nextSubpixel) {
        if (Float.isNaN(nextSubpixel) || Float.isInfinite(nextSubpixel)) {
            return 0f;
        }
        final float clamped = Math.max(-0.5f, Math.min(0.5f, nextSubpixel));
        return clamped == 0f ? 0f : clamped;
    }

    private static float sanitizeDragPrediction(final float nextPrediction) {
        if (!Float.isFinite(nextPrediction) || nextPrediction == 0f) {
            return 0f;
        }
        return nextPrediction;
    }

    private void setSubpixelOffset(final float nextSubpixel) {
        final float normalized = sanitizeSubpixel(nextSubpixel);
        if (Float.compare(normalized, mSubpixelOffset) != 0) {
            mSubpixelOffset = normalized;
            mRenderOffsetChanged = true;
        }
    }

    private void setDragPredictionOffset(final float nextPrediction) {
        final float normalized = sanitizeDragPrediction(nextPrediction);
        if (Float.compare(normalized, mDragPredictionOffset) != 0) {
            mDragPredictionOffset = normalized;
            mRenderOffsetChanged = true;
        }
    }

    private void clearDragPredictionAndInvalidateIfNeeded() {
        if (Float.compare(0f, mDragPredictionOffset) != 0) {
            mDragPredictionOffset = 0f;
            mRenderOffsetChanged = true;
            if (!mInLayoutFrame) {
                consumeRenderOffsetChanged();
                invalidate();
            }
        }
    }

    private void armProgrammaticJumpVote(final boolean emitWorkloadHint) {
        clearPendingProgrammaticJumpVote();
        if (isAttachedToWindow() && getVisibility() == View.VISIBLE && isShown()) {
            mPendingProgrammaticJumpVote = true;
            final long nowNanos = nowFrameTimeNanos();
            final ThermalGovernor.Tier thermalTier = mThermalGovernor.update(nowNanos);
            mFrameRateController.onProgrammaticJump(thermalTier);
            if (emitWorkloadHint) {
                maybeNotifyWorkloadIncrease(
                        WorkloadHintSink.Reason.PROGRAMMATIC_JUMP, thermalTier, nowNanos);
            }
        } else if (!mPointerDown && currentScrollState() == ScrollState.idle) {
            mFrameRateController.onIdle();
        }
    }

    final void onFlingStarted(final float launchVelocityPxPerSec) {
        if (mPassive) {
            return;
        }
        mWasMovingForWorkloadHint = true;
        if (mWorkloadHintSink == null || !Float.isFinite(launchVelocityPxPerSec)) {
            return;
        }
        final float rawDensity = getResources().getDisplayMetrics().density;
        final float density = rawDensity > 0f && Float.isFinite(rawDensity) ? rawDensity : 1f;
        final float speedDpPerSec = Math.abs(launchVelocityPxPerSec) / density;
        if (speedDpPerSec < FlingLayerCache.ENTER_VELOCITY_DP_PER_SEC) {
            return;
        }
        final long nowNanos = nowFrameTimeNanos();
        maybeNotifyWorkloadIncrease(
                WorkloadHintSink.Reason.FLING_START, mThermalGovernor.update(nowNanos), nowNanos);
    }

    private void recordMotionEndedForWorkloadHint(final long nowNanos) {
        mWasMovingForWorkloadHint = false;
        mHasLastMotionEnd = true;
        mLastMotionEndNanos = nowNanos;
    }

    private boolean hasSatisfiedPostIdleRest(final long nowNanos) {
        if (!mHasLastMotionEnd) {
            return true;
        }
        final long elapsed = nowNanos - mLastMotionEndNanos;
        return elapsed >= POST_IDLE_REST_NANOS;
    }

    private boolean canDispatchWorkloadHint(
            final ThermalGovernor.Tier thermalTier, final long nowNanos) {
        if (mWorkloadHintSink == null
                || mPassive
                || !isAttachedToWindow()
                || getVisibility() != View.VISIBLE
                || getWindowVisibility() != View.VISIBLE
                || !isShown()
                || !isEnabled()
                || getCount() == 0
                || thermalTier == ThermalGovernor.Tier.SEVERE) {
            return false;
        }
        if (mHasLastWorkloadHint) {
            final long elapsed = nowNanos - mLastWorkloadHintNanos;
            if (elapsed < WORKLOAD_HINT_COOLDOWN_NANOS) {
                return false;
            }
        }
        return true;
    }

    private void maybeNotifyWorkloadIncrease(
            final WorkloadHintSink.Reason reason,
            final ThermalGovernor.Tier thermalTier,
            final long nowNanos) {
        if (!canDispatchWorkloadHint(thermalTier, nowNanos)) {
            return;
        }
        final WorkloadHintSink sink = mWorkloadHintSink;
        mHasLastWorkloadHint = true;
        mLastWorkloadHintNanos = nowNanos;
        sink.notifyWorkloadIncrease(true, mGpuWorkloadHintsEnabled, reason);
    }

    private void clearPendingProgrammaticJumpVote() {
        mPendingProgrammaticJumpVote = false;
        removeCallbacks(mClearProgrammaticJumpVoteRunnable);
    }

    private boolean consumeRenderOffsetChanged() {
        final boolean changed = mRenderOffsetChanged;
        mRenderOffsetChanged = false;
        return changed;
    }

    private boolean shouldDispatchScrollAccessibilityEvent() {
        return mHasAccessibilityDelegate
                || (mAccessibilityManager != null && mAccessibilityManager.isEnabled());
    }

    private void scheduleScrollAccessibilityEvent(final int applied) {
        if (mPassive || !shouldDispatchScrollAccessibilityEvent()) {
            if (mScrollAccessibilityEventPending) {
                removeCallbacks(mScrollAccessibilityRunnable);
                mScrollAccessibilityEventPending = false;
            }
            return;
        }
        if (applied == 0) {
            return;
        }
        final long now = SystemClock.uptimeMillis();
        final long elapsed = now - mLastScrollAccessibilityEventTime;
        if (mLastScrollAccessibilityEventTime == NO_SCROLL_ACCESSIBILITY_EVENT
                || elapsed >= SCROLL_ACCESSIBILITY_EVENT_INTERVAL_MS
                || elapsed < 0L) {
            removeCallbacks(mScrollAccessibilityRunnable);
            mScrollAccessibilityEventPending = false;
            mLastScrollAccessibilityEventTime = now;
            sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SCROLLED);
        } else if (!mScrollAccessibilityEventPending) {
            mScrollAccessibilityEventPending = true;
            postDelayed(
                    mScrollAccessibilityRunnable, SCROLL_ACCESSIBILITY_EVENT_INTERVAL_MS - elapsed);
        }
    }

    private void flushScrollAccessibilityEvent() {
        removeCallbacks(mScrollAccessibilityRunnable);
        mScrollAccessibilityEventPending = false;
        if (mPassive || !shouldDispatchScrollAccessibilityEvent()) {
            return;
        }
        mLastScrollAccessibilityEventTime = SystemClock.uptimeMillis();
        sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SCROLLED);
    }

    private void dispatchPendingScrollAccessibilityEvent() {
        mScrollAccessibilityEventPending = false;
        if (mPassive || !shouldDispatchScrollAccessibilityEvent()) {
            return;
        }
        mLastScrollAccessibilityEventTime = SystemClock.uptimeMillis();
        sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SCROLLED);
    }

    private void cancelScrollAccessibilityEvent() {
        removeCallbacks(mScrollAccessibilityRunnable);
        mScrollAccessibilityEventPending = false;
        mLastScrollAccessibilityEventTime = NO_SCROLL_ACCESSIBILITY_EVENT;
    }

    private boolean consumeChildrenChanged() {
        final boolean changed = mChildrenChanged;
        mChildrenChanged = false;
        return changed;
    }

    final void detachViewForLayout(final View view) {
        if (view.getParent() == this) {
            final boolean mustRemoveNow =
                    !isAttachedToWindow()
                            || view.hasTransientState()
                            || view.getAnimation() != null
                            || mItemTransitions != null;
            if (mustRemoveNow) {
                removeViewInAdapterView(view);
                return;
            }
        }
        if (mAdapterViewInitializer != null) {
            mAdapterViewInitializer.getLayoutManager().clearPressedView(view);
        }
        if (mFlingLayerCache != null && mFlingLayerCache.removeChild(view)) {
            if (mInLayoutFrame) {
                mChildrenChanged = true;
            } else {
                invalidate();
            }
        }
        if (mItemGestures != null) {
            mItemGestures.removed(view);
        }
        if (mLastSkippedPinnedHeading == view) {
            mLastSkippedPinnedHeading = null;
        }
        if (mConfirmTargetRow == view) {
            clearConfirmPressedState();
        }
        if (mCheckedItems != null) {
            view.setActivated(false);
        }
        if (mPassive && view.getAnimation() != null) {
            view.clearAnimation();
        }
        if (view.getParent() != this) {
            if (mMotionTouchTarget == view) mMotionTouchTarget = null;
            if (mMotionHoverTarget == view) mMotionHoverTarget = null;
            if (mCardDeckController != null) {
                mCardDeckController.onHostChildRemoved(view);
            }
            if (mItemMotionPolicy != null) {
                mItemMotionPolicy.reset(view);
            }
            return;
        }
        detachViewFromParent(view);
        mDetachedViews.add(view);
        mMotionChildCount = 0;
        mChildrenChanged = true;
        if (mMotionTouchTarget == view) mMotionTouchTarget = null;
        if (mMotionHoverTarget == view) mMotionHoverTarget = null;
        if (mCardDeckController != null) {
            mCardDeckController.onHostChildRemoved(view);
        }
        if (mItemMotionPolicy != null) {
            mItemMotionPolicy.reset(view);
        }
        if (mAdapterViewInitializer != null
                && !mAdapterViewInitializer.getAdapterViewManager().isInLayoutPass()
                && !mDetachedCleanupPosted) {
            mDetachedCleanupPosted = true;
            if (mInMeasurePass) {
                post(mDetachedCleanupRunnable);
            } else {
                postOnAnimation(mDetachedCleanupScheduleRunnable);
            }
        }
    }

    final void finishDetachedViews() {
        cancelPendingDetachedCleanup();
        while (!mDetachedViews.isEmpty()) {
            final int lastIndex = mDetachedViews.size() - 1;
            final View detached = mDetachedViews.remove(lastIndex);
            removeTemporarilyDetachedView(detached);
        }
    }

    final void finishDetachedView(final View view) {
        if (takeDetachedView(view)) {
            removeTemporarilyDetachedView(view);
        }
    }

    private void cleanupPendingDetachedViews() {
        cancelPendingDetachedCleanup();
        if (mAdapterViewInitializer != null) {
            mAdapterViewInitializer.getAdapterViewManager().finishUpdateLayout(false);
        }
        finishDetachedViews();
    }

    private void cancelPendingDetachedCleanup() {
        if (mDetachedCleanupPosted) {
            mDetachedCleanupPosted = false;
            removeCallbacks(mDetachedCleanupScheduleRunnable);
            removeCallbacks(mDetachedCleanupRunnable);
        }
    }

    private void removeTemporarilyDetachedView(final View view) {
        final boolean hadFocus = view == getFocusedChild() || view.hasFocus();
        if (view == getFocusedChild()) {
            clearChildFocus(view);
        }
        if (view.hasFocus()) {
            view.clearFocus();
        }
        if (view.getParent() == null) {
            if (view.getAnimation() != null) {
                view.clearAnimation();
            }
            final LayoutParams params =
                    view.getLayoutParams() != null
                            ? view.getLayoutParams()
                            : generateDefaultLayoutParams();
            attachViewToParent(view, 0, params);
            removeViewInLayout(view);
        }
        if (hadFocus) {
            anchorFocusAfterChildDetach(view);
        }
    }

    private void anchorFocusAfterChildDetach(final View detached) {
        if (isInTouchMode()
                || mPassive
                || !isAttachedToWindow()
                || !isEnabled()
                || getVisibility() != VISIBLE
                || getCount() <= 0
                || findFocus() != null) {
            return;
        }
        if (getDescendantFocusability() != FOCUS_BLOCK_DESCENDANTS) {
            final LayoutManager<Cell> layout = sceneLayout();
            final ScrollDirectionManager axis = layout.getScrollDirectionManager();
            final int start = layout.getStartSizePadding();
            final int end = start + layout.getSizeInsidePadding(this);
            final int detachedEdge = axis.getViewStart(detached);
            final boolean departedStart = detachedEdge < start;
            View best = null;
            int bestEdge = departedStart ? Integer.MAX_VALUE : Integer.MIN_VALUE;
            final int childCount = getChildCount();
            for (int i = 0; i < childCount; i++) {
                final View child = getChildAt(i);
                if (child == null
                        || child == detached
                        || child.getVisibility() != VISIBLE
                        || isMotionCulledChild(child)) {
                    continue;
                }
                final int pos = getPositionForView(child);
                if (pos == INVALID_POSITION || !isItemEnabled(child, pos)) continue;
                final int childStart = axis.getViewStart(child);
                final int childEnd = axis.getViewEnd(child);
                if (childEnd <= start || childStart >= end) continue;
                if (departedStart ? childStart < bestEdge : childEnd > bestEdge) {
                    best = child;
                    bestEdge = departedStart ? childStart : childEnd;
                }
            }
            if (best != null && !containsBoundShelf(best) && best.requestFocus()) {
                return;
            }
        }
        if (isFocusable()) {
            mAnchoringHostFocus = true;
            try {
                super.requestFocus(FOCUS_DOWN, null);
            } finally {
                mAnchoringHostFocus = false;
            }
        }
    }

    private boolean containsBoundShelf(final View view) {
        if (view != this
                && view instanceof AbstractAdapterView
                && ((AbstractAdapterView<?, ?>) view).mShelfBinding != null) {
            return true;
        }
        if (view instanceof ViewGroup) {
            final ViewGroup group = (ViewGroup) view;
            final int count = group.getChildCount();
            for (int i = 0; i < count; i++) {
                final View child = group.getChildAt(i);
                if (child != null && containsBoundShelf(child)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean takeDetachedView(final View child) {
        if (mDetachedViews.isEmpty()) {
            return false;
        }
        final int lastIndex = mDetachedViews.size() - 1;
        for (int index = lastIndex; index >= 0; index--) {
            if (mDetachedViews.get(index) == child) {
                if (index != lastIndex) {
                    mDetachedViews.set(index, mDetachedViews.get(lastIndex));
                }
                mDetachedViews.remove(lastIndex);
                if (mDetachedViews.isEmpty()) {
                    cancelPendingDetachedCleanup();
                }
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean addViewInAdapterView(
            final View child, final int index, final LayoutParams layoutParams) {
        if (mItemTransitions != null) mItemTransitions.beforeAttach(child);
        ItemAccessibilityDelegate.bind(child);
        final int childCount = getChildCount();
        final int drawPosition = Math.min(index, childCount);
        if (mCheckedItems != null) mCheckedItems.bind(child);
        mChildrenChanged = true;
        final boolean added;
        if (takeDetachedView(child)) {
            attachViewToParent(child, drawPosition, layoutParams);
            added = true;
        } else {
            added = addViewInLayout(child, drawPosition, layoutParams, true);
        }
        if (added && mFlingLayerCache != null) {
            mFlingLayerCache.onChildAttached(child);
        }
        return added;
    }

    @Override
    public void removeViewInAdapterView(final View view) {
        if (mAdapterViewInitializer != null) {
            mAdapterViewInitializer.getLayoutManager().clearPressedView(view);
        }
        if (mFlingLayerCache != null && mFlingLayerCache.removeChild(view) && !mInLayoutFrame) {
            invalidate();
        }
        if (mItemGestures != null) mItemGestures.removed(view);
        if (mLastSkippedPinnedHeading == view) mLastSkippedPinnedHeading = null;
        if (mConfirmTargetRow == view) clearConfirmPressedState();
        if (mCheckedItems != null) view.setActivated(false);
        if (mPassive && view.getAnimation() != null) view.clearAnimation();
        if (takeDetachedView(view)) {
            removeTemporarilyDetachedView(view);
        } else {
            removeViewInLayout(view);
        }
        mMotionChildCount = 0;
        if (mMotionTouchTarget == view) mMotionTouchTarget = null;
        if (mMotionHoverTarget == view) mMotionHoverTarget = null;
        if (mCardDeckController != null) mCardDeckController.onHostChildRemoved(view);
        if (mItemMotionPolicy != null) mItemMotionPolicy.reset(view);
        final boolean inOverlay = mItemTransitions != null && mItemTransitions.removed(view);
        // ViewGroup continues to draw a removed child until its legacy Animation finishes.
        if ((inOverlay || view.getAnimation() != null) && mAdapterViewInitializer != null) {
            mAdapterViewInitializer.getAdapterViewManager().discard(view);
        }
        mChildrenChanged = true;
    }

    @Override
    public int getPositionForView(final View view) {
        final LayoutManager<Cell> layoutManager = mAdapterViewInitializer.getLayoutManager();
        if (layoutManager == null) {
            return INVALID_POSITION;
        }

        View item = view;
        while (item != null && item.getParent() != this) {
            final ViewParent parent = item.getParent();
            item = parent instanceof View ? (View) parent : null;
        }
        final int position = layoutManager.getPosition(item);
        if (position == LayoutManager.INVALID_POSITION) {
            return INVALID_POSITION;
        }

        return position;
    }

    @Override
    public void setOnItemLongClickListener(OnItemLongClickListener onItemLongClickListener) {
        super.setOnItemLongClickListener(onItemLongClickListener);
        if (isLongClickable()) {
            setLongClickable(false);
        }
    }

    @Override
    public void onSelected(final View view) {
        if (mPassive || mOnItemSelectedListener == null) {
            return;
        }

        if (view != null) {
            final LayoutManager<Cell> layoutManager = mAdapterViewInitializer.getLayoutManager();
            if (layoutManager == null || mAdapter == null) return;

            final int position = getPositionForView(view);
            if (position == android.widget.AdapterView.INVALID_POSITION) return;

            final long id = mAdapter.getItemId(position);
            mOnItemSelectedListener.onItemSelected(this, adapterContent(view), position, id);
        } else {
            mOnItemSelectedListener.onNothingSelected(this);
        }
    }

    @Override
    public boolean onLongClick(final View view) {
        if (mPassive || !isEnabled() || !isRowViewEnabled(view)) return false;

        final LayoutManager<Cell> layoutManager = mAdapterViewInitializer.getLayoutManager();
        if (layoutManager == null || mAdapter == null) return false;

        final int position = getPositionForView(view);
        if (!isPositionEnabled(position)) return false;
        if (mItemGestures != null && mItemGestures.pickUp(view)) return true;
        if (mDragRangeSelectController != null
                && mDragRangeSelectController.onItemLongClick(position)) return true;

        final OnItemLongClickListener onItemLongClickListener = getOnItemLongClickListener();
        if (onItemLongClickListener == null) return false;

        final long id = mAdapter.getItemId(position);

        return onItemLongClickListener.onItemLongClick(this, adapterContent(view), position, id);
    }

    @Override
    protected Parcelable onSaveInstanceState() {
        final Parcelable parcelable = super.onSaveInstanceState();
        final LayoutManager<Cell> layoutManager = mAdapterViewInitializer.getLayoutManager();
        final Parcelable layout = layoutManager.onSaveInstanceState(parcelable);
        if (mCheckedItems == null) return layout;
        final CheckedIds snapshot = mCheckedItems.snapshot();
        return new CheckedItemsState(layout, snapshot);
    }

    @Override
    protected void onRestoreInstanceState(final Parcelable parcelable) {
        final CheckedItemsState checked =
                parcelable instanceof CheckedItemsState ? (CheckedItemsState) parcelable : null;
        final Parcelable layout = checked == null ? parcelable : checked.getSuperState();
        final Parcelable superState =
                layout instanceof AbsSavedState ? ((AbsSavedState) layout).getSuperState() : layout;
        super.onRestoreInstanceState(superState);
        final LayoutManager<Cell> layoutManager = mAdapterViewInitializer.getLayoutManager();
        layoutManager.onRestoreInstanceState(layout);
        if (checked != null) {
            ensureCheckedItems().restoreState(checked.ids());
        }
    }

    @Override
    protected int computeHorizontalScrollExtent() {
        final LayoutManager<Cell> layoutManager =
                mAdapterViewInitializer != null ? mAdapterViewInitializer.getLayoutManager() : null;
        if (layoutManager == null || layoutManager.isVerticalScroll()) {
            return 0;
        }
        return (int) layoutManager.getScrollBarExtent();
    }

    @Override
    protected int computeHorizontalScrollOffset() {
        final LayoutManager<Cell> layoutManager =
                mAdapterViewInitializer != null ? mAdapterViewInitializer.getLayoutManager() : null;
        if (layoutManager == null || layoutManager.isVerticalScroll()) {
            return 0;
        }
        return (int) layoutManager.getScrollBarOffset();
    }

    @Override
    protected int computeHorizontalScrollRange() {
        final LayoutManager<Cell> layoutManager =
                mAdapterViewInitializer != null ? mAdapterViewInitializer.getLayoutManager() : null;
        if (layoutManager == null || layoutManager.isVerticalScroll()) {
            return 0;
        }
        return (int) layoutManager.getScrollBarRange();
    }

    @Override
    protected int computeVerticalScrollExtent() {
        final LayoutManager<Cell> layoutManager =
                mAdapterViewInitializer != null ? mAdapterViewInitializer.getLayoutManager() : null;
        if (layoutManager == null || !layoutManager.isVerticalScroll()) {
            return 0;
        }
        return (int) layoutManager.getScrollBarExtent();
    }

    @Override
    protected int computeVerticalScrollOffset() {
        final LayoutManager<Cell> layoutManager =
                mAdapterViewInitializer != null ? mAdapterViewInitializer.getLayoutManager() : null;
        if (layoutManager == null || !layoutManager.isVerticalScroll()) {
            return 0;
        }
        return (int) layoutManager.getScrollBarOffset();
    }

    @Override
    protected int computeVerticalScrollRange() {
        final LayoutManager<Cell> layoutManager =
                mAdapterViewInitializer != null ? mAdapterViewInitializer.getLayoutManager() : null;
        if (layoutManager == null || !layoutManager.isVerticalScroll()) {
            return 0;
        }
        return (int) layoutManager.getScrollBarRange();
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

    final void onAdapterItemsUpdated(final AdapterUpdate update) {
        mCleanPreAttachLayout = false;
        mAttachAnimationLayoutOnly = false;
        discardFlingLayers(true);
        if (mItemGestures != null) mItemGestures.cancel();
        cancelPrefetch();
        if (!update.changesStructure()) return;
        mHasPendingDataSetChange = true;
        mTrajectoryPredictor.reset();
        mTouchPredictionController.reset();
        mHasCoalescedDragPending = false;
        mStagedDragPredictionOffset = 0f;
        mAdapterViewInitializer.getChildTouchListener().clearPendingScrollDisplacement();
        clearDragPredictionAndInvalidateIfNeeded();
        final LayoutManager<?> layout = mAdapterViewInitializer.getLayoutManager();
        layout.setDragAdmissionMargins(0, 0);
        layout.clearSettlingLandingZone();
        layout.clearPlannedCandidates();
        layout.clearPassivePrefetchScenes();
        mAdapterViewInitializer.getAdapterViewManager().cancelAllPreparedJobs();
        mAdapterViewInitializer.getChildTouchListener().updateTrackedPosition(this, update);
        if (mLastSettledItem != INVALID_POSITION)
            mLastSettledItem = update.mapPosition(mLastSettledItem);
        mHasScrollLayout = false;
        if (mCheckedItems != null) mCheckedItems.updated(update);
        mNestedDrag.stopFling();
        refreshAdapterFocus();
        updateTheEmptyViewVisibility();
        if (layout.mWindowRetainedPendingHostSync) {
            layout.mWindowRetainedPendingHostSync = false;
            syncAfterRetainedWindow();
        }
    }

    final void runScheduledAction(final int action) {
        switch (action) {
            case ACTION_CLEAR_JUMP_VOTE:
                if (currentScrollState() == ScrollState.idle
                        && !mPointerDown
                        && !mPendingProgrammaticJumpVote) {
                    mFrameRateController.onIdle();
                }
                break;
            case ACTION_SCROLL_ACCESSIBILITY:
                dispatchPendingScrollAccessibilityEvent();
                break;
            case ACTION_SCHEDULE_DETACHED_CLEANUP:
                if (!mDetachedCleanupPosted || mDetachedViews.isEmpty()) {
                    mDetachedCleanupPosted = false;
                    return;
                }
                post(mDetachedCleanupRunnable);
                break;
            case ACTION_DETACHED_CLEANUP:
            default:
                mDetachedCleanupPosted = false;
                if (!mDetachedViews.isEmpty()) {
                    cleanupPendingDetachedViews();
                }
                break;
        }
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

    void syncAfterRetainedWindow() {
        final ScrollState state = currentScrollState();
        commitScrollItems(state);
        if (mHapticDetentController != null && !mPassive && mHasScrollLayout) {
            mLastHapticSnapItem = sceneLayout().currentScrollItem();
        }
        if (mWorkingRangeTracker.hasSubscribers() || mEffectivePrefetchCount > 0) {
            refreshWorkingRangeNow(mThermalGovernor.tier());
        }
        mScrollListenerDispatcher.dispatchItems(this);
        if (hasEnabledScrollBar()) {
            invalidate();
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
            mView.onVsyncAnimationFrame(presentationTimeNanos, frameTimeNanos, deadlineNanos);
        }

        @Override
        public void onChanged() {
            mView.onCachedDataSetInvalidated();
        }

        @Override
        public void onInvalidated() {
            mView.onCachedDataSetInvalidated();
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

    private static boolean resolveChildClipBounds(
            @NonNull final View child, @NonNull final Rect outRect) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return Api23ClipBounds.getClipBounds(child, outRect);
        }
        final Rect clipBounds = child.getClipBounds();
        if (clipBounds == null) {
            return false;
        }
        outRect.set(clipBounds);
        return true;
    }

    @RequiresApi(Build.VERSION_CODES.M)
    private static final class Api23ClipBounds {
        private Api23ClipBounds() {}

        static boolean getClipBounds(@NonNull final View child, @NonNull final Rect outRect) {
            return child.getClipBounds(outRect);
        }
    }

    @RequiresApi(Build.VERSION_CODES.N)
    private static final class Api24Outline {
        private Api24Outline() {}

        static float getRadius(@NonNull final Outline outline) {
            return outline.getRadius();
        }

        static boolean getRect(@NonNull final Outline outline, @NonNull final Rect outRect) {
            return outline.getRect(outRect);
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private static final class Api31SoundEffects {
        private Api31SoundEffects() {}

        static int constantForFocusDirection(final int direction, final boolean repeating) {
            return SoundEffectConstants.getConstantForFocusDirection(direction, repeating);
        }
    }
}
