// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.test.R;
import mobi.parchment.testing.rules.AccessibilitySyncRule;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.RecyclerTileExposure;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayoutLookup;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class StickyHeaderInstrumentedTest {
    private static final int BREADTH = 176;
    private static final int EXTENT = 48;
    private static final int LEFT = 9;
    private static final int TOP = 7;
    private static final int SECONDARY = android.R.id.button2;

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mRule =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Test
    public void nativeVerticalHeaderRemainsInteractiveThroughPushOffAndReverse() {
        exercise(false, true);
    }

    @Test
    public void nativeHorizontalHeaderRemainsInteractiveThroughPushOffAndReverse() {
        exercise(false, false);
    }

    @Test
    public void recyclerVerticalHeaderRemainsInteractiveThroughPushOffAndReverse() {
        exercise(true, true);
    }

    @Test
    public void recyclerHorizontalHeaderRemainsInteractiveThroughPushOffAndReverse() {
        exercise(true, false);
    }

    @Test
    public void dwellingBehindAPinnedHeadingUsesTheUncoveredBodyPixelsOnEachHostAndAxis()
            throws InterruptedException {
        for (final boolean recycler : new boolean[] {false, true}) {
            for (final boolean vertical : new boolean[] {true, false}) {
                final Gallery gallery = new Gallery(recycler, vertical);
                mRule.getScenario().onActivity(gallery);
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                final WatchExposure watch = new WatchExposure(gallery);
                mRule.getScenario().onActivity(watch);
                assertTrue("body dwell", watch.mReady.await(4, TimeUnit.SECONDS));
                mRule.getScenario().onActivity(new CheckExposure(watch));
            }
        }
    }

    private static final class WatchExposure
            implements ActivityAction<HarnessActivity>, OnTileExposureListener {
        private final Gallery mGallery;
        private final CountDownLatch mReady = new CountDownLatch(1);
        private TileExposureSubscription mWatch;
        private TileExposure mTile;
        private long mStart;
        private long mElapsed;

        WatchExposure(final Gallery gallery) {
            mGallery = gallery;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            mGallery.scrollTo(24);
            mStart = SystemClock.uptimeMillis();
            mWatch =
                    mGallery.mRecycler != null
                            ? RecyclerTileExposure.observe(mGallery.mRecycler, .1, 120, this)
                            : mGallery.mNative.observeTileExposure(.1, 120, this);
        }

        @Override
        public void onTileEntered(final TileExposure tile) {
            if (tile.getPosition() != 1) return;
            mTile = tile;
            mElapsed = SystemClock.uptimeMillis() - mStart;
            mReady.countDown();
        }

        @Override
        public void onTileExited(final TileExposure tile) {}
    }

    private static final class CheckExposure implements ActivityAction<HarnessActivity> {
        private final WatchExposure mCase;

        CheckExposure(final WatchExposure watch) {
            mCase = watch;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            final Gallery gallery = mCase.mGallery;
            final Rect body = gallery.bounds(1);
            final Rect heading = gallery.bounds(0);
            final Rect exposed = new Rect(body);
            if (gallery.mVertical) exposed.top = heading.bottom;
            else exposed.left = heading.right;
            assertEquals(exposed, mCase.mTile.getVisibleBounds());
            final double fraction =
                    (double) exposed.width() * exposed.height() / (body.width() * body.height());
            assertEquals(fraction, mCase.mTile.getVisibleFraction(), .000001);
            assertTrue(mCase.mElapsed >= 120);
            mCase.mWatch.close();
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 31)
    public void startingAServiceAfterBindingExposesTheAlreadyFocusedRecyclerHeading()
            throws InterruptedException {
        final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        final Context context = instrumentation.getTargetContext();
        final AccessibilityManager accessibility = accessibility(instrumentation);
        final UiAutomation initialService = instrumentation.getUiAutomation();
        final AccessibilityServiceInfo initialInfo = initialService.getServiceInfo();
        final boolean hadInfo = initialInfo != null;
        final int originalFlags = hadInfo ? initialInfo.flags : 0;
        try {
            instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_USE_ACCESSIBILITY);
            AccessibilitySyncRule.awaitAccessibilityState(
                    context, false, AccessibilitySyncRule.DEFAULT_TIMEOUT_MS);
            final Gallery gallery = new Gallery(true, true);
            mRule.getScenario().onActivity(gallery);
            instrumentation.waitForIdleSync();
            final ServiceLayout layout = new ServiceLayout(gallery, accessibility);
            mRule.getScenario().onActivity(layout);
            final UiAutomation service = instrumentation.getUiAutomation();
            AccessibilitySyncRule.awaitAccessibilityEnabled(
                    context, AccessibilitySyncRule.DEFAULT_TIMEOUT_MS);
            assertTrue(
                    "The bound collection lays out when accessibility starts",
                    layout.mCommitted.await(5, TimeUnit.SECONDS));
            mRule.getScenario().onActivity(new PushOff(gallery));
            instrumentation.waitForIdleSync();
            final AccessibilityNodeInfo root =
                    AccessibilitySyncRule.awaitRootInActiveWindow(
                            service, AccessibilitySyncRule.DEFAULT_TIMEOUT_MS);
            final VisibleHeading visible = new VisibleHeading();
            visible.visit(root, false);
            assertEquals(1, visible.mHeadingCount);
            assertEquals(1, visible.mButtonCount);
            assertTrue(visible.mButton.isFocused());
        } finally {
            final UiAutomation restored = instrumentation.getUiAutomation();
            AccessibilitySyncRule.awaitAccessibilityEnabled(
                    context, AccessibilitySyncRule.DEFAULT_TIMEOUT_MS);
            if (hadInfo) {
                AccessibilitySyncRule.restoreServiceFlags(
                        restored, context, originalFlags, AccessibilitySyncRule.DEFAULT_TIMEOUT_MS);
            }
        }
    }

    private static AccessibilityManager accessibility(final Instrumentation instrumentation) {
        return (AccessibilityManager)
                instrumentation.getTargetContext().getSystemService(Context.ACCESSIBILITY_SERVICE);
    }

    private static final class ServiceLayout
            implements ActivityAction<HarnessActivity>, ViewTreeObserver.OnGlobalLayoutListener {
        private final Gallery mGallery;
        private final AccessibilityManager mAccessibility;
        private final CountDownLatch mCommitted = new CountDownLatch(1);

        ServiceLayout(final Gallery gallery, final AccessibilityManager accessibility) {
            mGallery = gallery;
            mAccessibility = accessibility;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            assertTrue(mGallery.mButton.hasFocus());
            mGallery.mHost.getViewTreeObserver().addOnGlobalLayoutListener(this);
        }

        @Override
        public void onGlobalLayout() {
            if (!mAccessibility.isEnabled()) return;
            mGallery.mHost.getViewTreeObserver().removeOnGlobalLayoutListener(this);
            mCommitted.countDown();
        }
    }

    @Test
    public void nativeChapterPlacementReplacesAnAcceptedSeek()
            throws java.util.concurrent.TimeoutException {
        seekThenChapter(false);
    }

    @Test
    public void recyclerChapterPlacementReplacesAnAcceptedSeek()
            throws java.util.concurrent.TimeoutException {
        seekThenChapter(true);
    }

    private void seekThenChapter(final boolean recycler)
            throws java.util.concurrent.TimeoutException {
        final Instrumentation device = InstrumentationRegistry.getInstrumentation();
        final UiAutomation service = device.getUiAutomation();
        final Gallery gallery = openWithNextHeading(device, recycler);
        final SeekThenChapter replacement = new SeekThenChapter(gallery);
        service.executeAndWaitForEvent(
                replacement::startOnMain, new HeadingReached("Winter"), 6000);
        device.waitForIdleSync();
        device.runOnMainSync(replacement::verify);
    }

    private Gallery openWithNextHeading(final Instrumentation device, final boolean recycler) {
        AccessibilitySyncRule.awaitAccessibilityEnabled(
                device.getTargetContext(), AccessibilitySyncRule.DEFAULT_TIMEOUT_MS);
        final Gallery gallery = new Gallery(recycler, true);
        gallery.mChapterActions = true;
        gallery.mExposeNext = true;
        mRule.getScenario().onActivity(gallery);
        device.waitForIdleSync();
        return gallery;
    }

    private static final class SeekThenChapter implements Runnable, ScrollCompletion {
        private final Gallery mGallery;
        private Outcome mOutcome;
        private int mCalls;

        SeekThenChapter(final Gallery gallery) {
            mGallery = gallery;
        }

        void startOnMain() {
            InstrumentationRegistry.getInstrumentation().runOnMainSync(this);
        }

        @Override
        public void run() {
            if (mGallery.mBridge) {
                final PatternLayoutManager manager =
                        (PatternLayoutManager) mGallery.mRecycler.getLayoutManager();
                assertTrue(manager.smoothScrollToPosition(12, this));
            } else {
                assertTrue(mGallery.mNative.smoothScrollToPosition(12, this));
            }
            assertTrue(
                    mGallery.mHost.performAccessibilityAction(
                            mobi.parchment.R.id.parchment_next_chapter, null));
        }

        @Override
        public void onFinished(final Outcome outcome) {
            mCalls++;
            mOutcome = outcome;
        }

        void verify() {
            assertEquals(1, mCalls);
            assertEquals(Outcome.REPLACED, mOutcome);
            final Rect heading = mGallery.bounds(5);
            assertNotNull(heading);
            assertEquals(mGallery.mHost.getPaddingTop(), heading.top);
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 34)
    public void recyclerSmoothScrollReplacesThePendingChapterBeforeItCanAnnounce()
            throws InterruptedException {
        final Instrumentation device = InstrumentationRegistry.getInstrumentation();
        device.getUiAutomation();
        final Gallery gallery = openWithNextHeading(device, true);
        final ChapterThenSeek replacement = new ChapterThenSeek(gallery);
        device.runOnMainSync(replacement::start);
        assertTrue("The replacement seek finishes", replacement.mLanded.await(7, TimeUnit.SECONDS));
        device.waitForIdleSync();
        device.runOnMainSync(replacement::verify);
    }

    private static final class ChapterThenSeek extends RecyclerView.OnScrollListener {
        private final Gallery mGallery;
        private final TargetEvents mEvents = new TargetEvents();
        private final CountDownLatch mLanded = new CountDownLatch(1);

        ChapterThenSeek(final Gallery gallery) {
            mGallery = gallery;
        }

        void start() {
            final RecyclerView host = mGallery.mRecycler;
            final PatternLayoutManager manager = (PatternLayoutManager) host.getLayoutManager();
            final long before = manager.getScrollOffsetPixels();
            final View heading = mGallery.at(5);
            assertNotNull(heading);
            assertTrue(heading.getTop() > host.getPaddingTop());
            heading.setAccessibilityDelegate(mEvents);
            assertTrue(
                    host.performAccessibilityAction(
                            mobi.parchment.R.id.parchment_next_chapter, null));
            host.addOnScrollListener(this);
            host.smoothScrollToPosition(12);
            assertTrue(manager.isSmoothScrolling());

            // Commit the pending layout before the smooth scroller has advanced a single frame.
            host.forceLayout();
            host.measure(
                    View.MeasureSpec.makeMeasureSpec(host.getWidth(), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(host.getHeight(), View.MeasureSpec.EXACTLY));
            host.layout(host.getLeft(), host.getTop(), host.getRight(), host.getBottom());
            assertEquals(before, manager.getScrollOffsetPixels());
            assertEquals(0, mEvents.mAnnouncements);
        }

        @Override
        public void onScrollStateChanged(final RecyclerView host, final int state) {
            if (state == RecyclerView.SCROLL_STATE_IDLE && mGallery.at(12) != null) {
                host.removeOnScrollListener(this);
                mLanded.countDown();
            }
        }

        void verify() {
            final RecyclerView host = mGallery.mRecycler;
            assertEquals(RecyclerView.SCROLL_STATE_IDLE, host.getScrollState());
            final View tile = mGallery.at(12);
            assertNotNull(tile);
            assertTrue(tile.getTop() < host.getHeight() - host.getPaddingBottom());
            assertTrue(tile.getBottom() > host.getPaddingTop());
            assertEquals(0, mEvents.mAnnouncements);
        }
    }

    private static final class TargetEvents extends View.AccessibilityDelegate {
        private int mAnnouncements;

        @Override
        public void sendAccessibilityEvent(final View host, final int type) {
            if (android.os.Build.VERSION.SDK_INT >= 34
                    && type == AccessibilityEvent.TYPE_VIEW_TARGETED_BY_SCROLL) {
                mAnnouncements++;
            }
            super.sendAccessibilityEvent(host, type);
        }
    }

    @Test
    public void serviceJumpsBetweenTheNativeRealHeadings()
            throws java.util.concurrent.TimeoutException {
        chapterActions(false);
    }

    @Test
    public void serviceJumpsBetweenTheRecyclerRealHeadings()
            throws java.util.concurrent.TimeoutException {
        chapterActions(true);
    }

    @Test
    public void nativeServiceCanTargetAnAlreadyVisibleHeading()
            throws java.util.concurrent.TimeoutException {
        chapterActions(false, true);
    }

    @Test
    public void recyclerServiceCanTargetAnAlreadyVisibleHeading()
            throws java.util.concurrent.TimeoutException {
        chapterActions(true, true);
    }

    private void chapterActions(final boolean recycler)
            throws java.util.concurrent.TimeoutException {
        chapterActions(recycler, false);
    }

    private void chapterActions(final boolean recycler, final boolean alreadyVisible)
            throws java.util.concurrent.TimeoutException {
        final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        final Context context = instrumentation.getTargetContext();
        final UiAutomation service = instrumentation.getUiAutomation();
        final int original =
                AccessibilitySyncRule.enableTouchExploration(
                        service, context, AccessibilitySyncRule.DEFAULT_TIMEOUT_MS);
        try {
            final Gallery gallery = new Gallery(recycler, true);
            gallery.mChapterActions = true;
            gallery.mExposeNext = alreadyVisible;
            mRule.getScenario().onActivity(gallery);
            instrumentation.waitForIdleSync();
            jump(service, mobi.parchment.R.id.parchment_next_chapter, "Next chapter", "Winter");
            jump(
                    service,
                    mobi.parchment.R.id.parchment_previous_chapter,
                    "Previous chapter",
                    "Autumn");
        } finally {
            AccessibilitySyncRule.restoreServiceFlags(
                    service, context, original, AccessibilitySyncRule.DEFAULT_TIMEOUT_MS);
        }
    }

    private static void jump(
            final UiAutomation service, final int id, final String label, final String heading)
            throws java.util.concurrent.TimeoutException {
        final ActionMatcher matcher = new ActionMatcher(id, label);
        final AccessibilityNodeInfo host =
                AccessibilitySyncRule.awaitMatchingNode(
                        service, matcher, AccessibilitySyncRule.DEFAULT_TIMEOUT_MS);
        assertNotNull("Available collection action " + label, host);
        final AccessibilityEvent reached =
                service.executeAndWaitForEvent(
                        new ServiceAction(host, id), new HeadingReached(heading), 6000);
        AccessibilityNodeInfo target =
                android.os.Build.VERSION.SDK_INT >= 34 ? reached.getSource() : null;
        if (target == null || !target.refresh()) {
            target =
                    AccessibilitySyncRule.awaitNodeByText(
                            service, heading, AccessibilitySyncRule.DEFAULT_TIMEOUT_MS);
        }
        assertNotNull("Jump identifies a real header to the service", target);
        service.executeAndWaitForEvent(
                new ServiceAction(target, AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS),
                new HeadingFocused(target),
                6000);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        final AccessibilityNodeInfo focused =
                service.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY);
        assertEquals("Chapter receives accessibility focus", target, focused);
        assertEquals(heading, focused.getContentDescription());
        assertTrue(AccessibilityNodeInfoCompat.wrap(focused).isHeading());
        final VisibleHeading controls = new VisibleHeading();
        controls.visit(focused, false);
        assertEquals(1, controls.mButtonCount);
        assertTrue(
                "Focused chapter retains its action",
                controls.mButton.performAction(AccessibilityNodeInfo.ACTION_CLICK));
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        AccessibilitySyncRule.awaitNoMatchingNode(
                service, matcher, AccessibilitySyncRule.DEFAULT_TIMEOUT_MS);
    }

    private static final class ActionMatcher implements Predicate<AccessibilityNodeInfo> {
        private final int mId;
        private final String mLabel;

        ActionMatcher(final int id, final String label) {
            mId = id;
            mLabel = label;
        }

        @Override
        public boolean test(final AccessibilityNodeInfo node) {
            if (node == null) return false;
            for (final AccessibilityNodeInfo.AccessibilityAction action : node.getActionList()) {
                if (action.getId() == mId && mLabel.contentEquals(action.getLabel())) return true;
            }
            return false;
        }
    }

    private static final class ServiceAction implements Runnable {
        private final AccessibilityNodeInfo mNode;
        private final int mAction;

        ServiceAction(final AccessibilityNodeInfo node, final int action) {
            mNode = node;
            mAction = action;
        }

        @Override
        public void run() {
            assertTrue("Service dispatches action " + mAction, mNode.performAction(mAction));
        }
    }

    private static final class HeadingFocused implements UiAutomation.AccessibilityEventFilter {
        private final AccessibilityNodeInfo mTarget;

        HeadingFocused(final AccessibilityNodeInfo target) {
            mTarget = target;
        }

        @Override
        public boolean accept(final AccessibilityEvent event) {
            return event.getEventType() == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED
                    && mTarget.equals(event.getSource());
        }
    }

    private static final class HeadingReached implements UiAutomation.AccessibilityEventFilter {
        private final String mHeading;

        HeadingReached(final String heading) {
            mHeading = heading;
        }

        @Override
        public boolean accept(final AccessibilityEvent event) {
            if (android.os.Build.VERSION.SDK_INT >= 34)
                return event.getEventType() == AccessibilityEvent.TYPE_VIEW_TARGETED_BY_SCROLL
                        && mHeading.equals(event.getContentDescription());
            return isLegacyAnnouncement(event) && event.getText().contains(mHeading);
        }

        @SuppressWarnings("deprecation") // API 21–33 report chapter arrival via TYPE_ANNOUNCEMENT.
        private static boolean isLegacyAnnouncement(final AccessibilityEvent event) {
            return event.getEventType() == AccessibilityEvent.TYPE_ANNOUNCEMENT;
        }
    }

    private void exercise(final boolean recycler, final boolean vertical) {
        final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        final UiAutomation service = instrumentation.getUiAutomation();
        AccessibilitySyncRule.awaitAccessibilityEnabled(
                instrumentation.getTargetContext(), AccessibilitySyncRule.DEFAULT_TIMEOUT_MS);
        final Gallery gallery = new Gallery(recycler, vertical);
        mRule.getScenario().onActivity(gallery);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        mRule.getScenario().onActivity(new PushOff(gallery));
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        mRule.getScenario().onActivity(new Activate(gallery));
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        final AccessibilityNodeInfo root =
                AccessibilitySyncRule.awaitRootInActiveWindow(
                        service, AccessibilitySyncRule.DEFAULT_TIMEOUT_MS);
        final VisibleHeading visible = new VisibleHeading();
        visible.visit(root, false);
        assertEquals(1, visible.mHeadingCount);
        assertEquals(1, visible.mButtonCount);
        assertTrue(visible.mButton.performAction(AccessibilityNodeInfo.ACTION_CLICK));
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        mRule.getScenario().onActivity(new Reverse(gallery));
    }

    private static final class PushOff implements ActivityAction<HarnessActivity> {
        private final Gallery mGallery;

        PushOff(final Gallery gallery) {
            mGallery = gallery;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            assertEquals(1, mGallery.mHeadingClicks);
            assertEquals(mGallery.tile(0, 0, EXTENT, BREADTH), mGallery.bounds(0));
            assertEquals(mGallery.tile(56, 0, 84, 84), mGallery.bounds(1));
            mGallery.scrollTo(16);
            assertEquals(mGallery.tile(0, 0, EXTENT, BREADTH), mGallery.bounds(0));
            mGallery.scrollTo(176);
            assertEquals(mGallery.tile(0, 0, EXTENT, BREADTH), mGallery.bounds(0));
            mGallery.scrollTo(200);
            assertEquals(mGallery.tile(-16, 0, EXTENT, BREADTH), mGallery.bounds(0));
            assertEquals(mGallery.tile(40, 0, BREADTH, BREADTH), mGallery.bounds(5));
            assertSame(mGallery.mHeader, mGallery.at(0));
            assertSame(mGallery.mButton, mGallery.mHost.findFocus());
            final AccessibilityNodeInfo.CollectionItemInfo item =
                    mGallery.mHeader.createAccessibilityNodeInfo().getCollectionItemInfo();
            assertNotNull(item);
            assertEquals(0, item.getColumnIndex());
            assertEquals(0, item.getRowIndex());
            assertEquals(mGallery.mVertical ? 1 : 2, item.getRowSpan());
            assertEquals(mGallery.mVertical ? 2 : 1, item.getColumnSpan());
            mGallery.tapButton();
        }
    }

    private static final class Activate implements ActivityAction<HarnessActivity> {
        private final Gallery mGallery;

        Activate(final Gallery gallery) {
            mGallery = gallery;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            assertEquals(2, mGallery.mHeadingClicks);
            assertSame(mGallery.mButton, mGallery.mHost.findFocus());
            mGallery.mHost.dispatchKeyEvent(
                    new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER));
            mGallery.mHost.dispatchKeyEvent(
                    new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER));
        }
    }

    private static final class VisibleHeading {
        int mHeadingCount;
        int mButtonCount;
        AccessibilityNodeInfo mButton;

        void visit(final AccessibilityNodeInfo node, final boolean inHeading) {
            final boolean heading = AccessibilityNodeInfoCompat.wrap(node).isHeading();
            if (node.isVisibleToUser()) {
                if (heading) mHeadingCount++;
                if (inHeading && Button.class.getName().contentEquals(node.getClassName())) {
                    mButtonCount++;
                    mButton = node;
                }
            }
            for (int index = 0; index < node.getChildCount(); index++) {
                final AccessibilityNodeInfo child = node.getChild(index);
                if (child != null) visit(child, inHeading || heading);
            }
        }
    }

    private static final class Reverse implements ActivityAction<HarnessActivity> {
        private final Gallery mGallery;

        Reverse(final Gallery gallery) {
            mGallery = gallery;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            assertEquals(4, mGallery.mHeadingClicks);
            assertEquals(0, mGallery.mBodyClicks);
            mGallery.scrollTo(232);
            final Rect departed = mGallery.bounds(0);
            assertTrue(
                    departed == null
                            || (mGallery.mVertical
                                    ? departed.bottom <= TOP
                                    : departed.right <= LEFT));
            assertEquals(mGallery.tile(8, 0, BREADTH, BREADTH), mGallery.bounds(5));
            mGallery.scrollTo(200);
            assertEquals(mGallery.tile(-16, 0, EXTENT, BREADTH), mGallery.bounds(0));
            mGallery.scrollTo(176);
            assertEquals(mGallery.tile(0, 0, EXTENT, BREADTH), mGallery.bounds(0));
            mGallery.scrollTo(0);
            assertEquals(mGallery.tile(0, 0, EXTENT, BREADTH), mGallery.bounds(0));
        }
    }

    private static final class Gallery
            implements ActivityAction<HarnessActivity>,
                    SectionLayoutLookup<Object>,
                    View.OnClickListener {
        private boolean mChapterActions;
        private boolean mExposeNext;
        private final boolean mBridge;
        private final boolean mVertical;
        private final SectionLayout mFeature = SectionLayout.grid(2).withPinnedHeader(EXTENT);
        private Object mFirst;
        private ViewGroup mHost;
        private RecyclerView mRecycler;
        private GridPatternView<SectionAdapter> mNative;
        private int mScroll;
        private int mHeadingClicks;
        private int mBodyClicks;
        private View mHeader;
        private View mButton;

        Gallery(final boolean bridge, final boolean vertical) {
            mBridge = bridge;
            mVertical = vertical;
        }

        @Override
        public SectionLayout layoutFor(final Object child) {
            if (child == mFirst) return mFeature;
            return mChapterActions ? SectionLayout.rows().withHeader(EXTENT) : SectionLayout.rows();
        }

        @Override
        public void onClick(final View view) {
            if (view == mButton) mHeadingClicks++;
            else mBodyClicks++;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            final GridPatternItemDefinition square = new GridPatternItemDefinition(0, 0, 1, 1);
            if (mBridge) {
                mRecycler = new RecyclerView(activity);
                final PatternLayoutManager manager =
                        new PatternLayoutManager(
                                mVertical ? RecyclerView.VERTICAL : RecyclerView.HORIZONTAL,
                                8,
                                1f,
                                Collections.singletonList(
                                        new GridPatternGroupDefinition(
                                                mVertical, Collections.singletonList(square))));
                mRecycler.setLayoutManager(manager);
                final Cards first = new Cards(this, 5, true, 0);
                mFirst = first;
                final ConcatAdapter.Config stable =
                        new ConcatAdapter.Config.Builder()
                                .setStableIdMode(
                                        ConcatAdapter.Config.StableIdMode.SHARED_STABLE_IDS)
                                .build();
                mRecycler.setAdapter(
                        new ConcatAdapter(
                                stable,
                                first,
                                new Cards(this, 0, false, 40),
                                new Cards(this, 8, mChapterActions, 100)));
                manager.setSectionLayoutLookup(this);
                mHost = mRecycler;
            } else {
                final ViewGroup fixtures =
                        (ViewGroup)
                                activity.getLayoutInflater()
                                        .inflate(
                                                R.layout.instrumented_sticky_gallery,
                                                activity.content(),
                                                false);
                mNative =
                        fixtures.findViewById(
                                mVertical ? R.id.sticky_vertical : R.id.sticky_horizontal);
                fixtures.removeView(mNative);
                mNative.addGridPatternGroupDefinition(Collections.singletonList(square));
                final NativeCards first = new NativeCards(this, 5, true, 0);
                mFirst = first;
                final SectionAdapter adapters = new SectionAdapter(6, true);
                adapters.insertSection(0, first);
                adapters.insertSection(1, new NativeCards(this, 0, false, 40));
                adapters.insertSection(2, new NativeCards(this, 8, mChapterActions, 100));
                mNative.setSectionLayoutLookup(this);
                mNative.setAdapter(adapters);
                mHost = mNative;
            }
            final int width = mVertical ? 196 : 172;
            final int height = mVertical ? 172 : 196;
            mHost.setPadding(LEFT, TOP, 11, 13);
            mHost.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            activity.content().addView(mHost, new FrameLayout.LayoutParams(width, height));
            mHost.measure(
                    View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            mHost.layout(0, 0, width, height);
            mHeader = at(0);
            assertNotNull(mHeader);
            mButton = mHeader.findViewById(SECONDARY);
            assertTrue(mButton.requestFocus());
            tapButton();
            if (mExposeNext) {
                scrollTo(177);
                final Rect heading = bounds(5);
                assertNotNull(heading);
                assertTrue(
                        heading.top > TOP
                                && heading.bottom <= mHost.getHeight() - mHost.getPaddingBottom());
            }
        }

        Rect tile(final int along, final int across, final int length, final int breadth) {
            return mVertical
                    ? new Rect(
                            LEFT + across,
                            TOP + along,
                            LEFT + across + breadth,
                            TOP + along + length)
                    : new Rect(
                            LEFT + along,
                            TOP + across,
                            LEFT + along + length,
                            TOP + across + breadth);
        }

        void scrollTo(final int destination) {
            final int distance = destination - mScroll;
            if (mRecycler != null)
                mRecycler.scrollBy(mVertical ? 0 : distance, mVertical ? distance : 0);
            else ((AbstractAdapterView<?, ?>) mNative).scrollForInput(-distance);
            mScroll = destination;
        }

        View at(final int position) {
            View found = null;
            for (int i = 0; i < mHost.getChildCount(); i++) {
                final View child = mHost.getChildAt(i);
                final int global =
                        mRecycler != null
                                ? mRecycler.getChildAdapterPosition(child)
                                : mNative.getPositionForView(child);
                if (global == position) {
                    assertTrue("Duplicate attached heading or tile at " + position, found == null);
                    found = child;
                }
            }
            return found;
        }

        Rect bounds(final int position) {
            final View item = at(position);
            if (item == null) return null;
            final Rect rect = new Rect();
            item.getHitRect(rect);
            return rect;
        }

        void tapButton() {
            final float x = LEFT + (mVertical ? 128 : 15);
            final float y = TOP + (mVertical ? 15 : 128);
            final long down = SystemClock.uptimeMillis();
            for (final int action : new int[] {MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
                final MotionEvent event = MotionEvent.obtain(down, down + action, action, x, y, 0);
                try {
                    mHost.dispatchTouchEvent(event);
                } finally {
                    event.recycle();
                }
            }
        }

        View row(final ViewGroup host, final boolean heading) {
            if (!heading) {
                final TextView text = new TextView(host.getContext());
                text.setText("Body");
                text.setElevation(4f);
                text.setOnClickListener(this);
                return text;
            }
            final LinearLayout header = new LinearLayout(host.getContext());
            header.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            header.setOrientation(mVertical ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
            final TextView title = new TextView(host.getContext());
            title.setText("Autumn");
            header.addView(
                    title,
                    new LinearLayout.LayoutParams(mVertical ? 0 : -1, mVertical ? -1 : 0, 1));
            final Button button = new Button(host.getContext());
            button.setText("More");
            button.setId(SECONDARY);
            button.setFocusableInTouchMode(true);
            button.setOnClickListener(this);
            header.addView(
                    button,
                    new LinearLayout.LayoutParams(mVertical ? 0 : -1, mVertical ? -1 : 0, 1));
            return header;
        }
    }

    private static final class NativeCards extends BaseAdapter {
        private final Gallery mGallery;
        private final int mCount;
        private final boolean mHasHeader;
        private final int mIdStart;

        NativeCards(
                final Gallery gallery,
                final int count,
                final boolean hasHeader,
                final int idStart) {
            mGallery = gallery;
            mCount = count;
            mHasHeader = hasHeader;
            mIdStart = idStart;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Integer getItem(final int position) {
            return mIdStart + position;
        }

        @Override
        public long getItemId(final int position) {
            return mIdStart + position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(final int position) {
            return mHasHeader && position == 0 ? 1 : 0;
        }

        @Override
        public View getView(final int position, final View reused, final ViewGroup host) {
            final View view =
                    reused == null ? mGallery.row(host, getItemViewType(position) == 1) : reused;
            if (mGallery.mChapterActions && getItemViewType(position) == 1)
                view.setContentDescription(mIdStart == 0 ? "Autumn" : "Winter");
            return view;
        }
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        Holder(final View item) {
            super(item);
        }
    }

    private static final class Cards extends RecyclerView.Adapter<Holder> {
        private final Gallery mGallery;
        private final int mCount;
        private final boolean mHasHeader;
        private final int mIdStart;

        Cards(final Gallery gallery, final int count, final boolean hasHeader, final int idStart) {
            mGallery = gallery;
            mCount = count;
            mHasHeader = hasHeader;
            mIdStart = idStart;
            setHasStableIds(true);
        }

        @Override
        public int getItemCount() {
            return mCount;
        }

        @Override
        public long getItemId(final int position) {
            return mIdStart + position;
        }

        @Override
        public int getItemViewType(final int position) {
            return mHasHeader && position == 0 ? 1 : 0;
        }

        @Override
        public Holder onCreateViewHolder(final ViewGroup host, final int type) {
            return new Holder(mGallery.row(host, type == 1));
        }

        @Override
        public void onBindViewHolder(final Holder holder, final int position) {
            if (mGallery.mChapterActions && getItemViewType(position) == 1)
                holder.itemView.setContentDescription(mIdStart == 0 ? "Autumn" : "Winter");
        }
    }
}
