// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.graphics.Rect;
import android.os.ConditionVariable;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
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
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.test.R;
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
        final AccessibilityManager accessibility = accessibility(instrumentation);
        instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_USE_ACCESSIBILITY);
        awaitServiceState(accessibility, false);
        final Gallery gallery = new Gallery(true, true);
        mRule.getScenario().onActivity(gallery);
        instrumentation.waitForIdleSync();
        final ServiceLayout layout = new ServiceLayout(gallery, accessibility);
        mRule.getScenario().onActivity(layout);
        final UiAutomation service = instrumentation.getUiAutomation();
        assertTrue(
                "The bound collection lays out when accessibility starts",
                layout.mCommitted.await(5, TimeUnit.SECONDS));
        mRule.getScenario().onActivity(new PushOff(gallery));
        instrumentation.waitForIdleSync();
        final AccessibilityNodeInfo root = service.getRootInActiveWindow();
        assertNotNull(root);
        final VisibleHeading visible = new VisibleHeading();
        visible.visit(root, false);
        assertEquals(1, visible.mHeadingCount);
        assertEquals(1, visible.mButtonCount);
        assertTrue(visible.mButton.isFocused());
    }

    private static AccessibilityManager accessibility(final Instrumentation instrumentation) {
        return (AccessibilityManager)
                instrumentation.getTargetContext().getSystemService(Context.ACCESSIBILITY_SERVICE);
    }

    private static void awaitServiceState(
            final AccessibilityManager manager, final boolean enabled) {
        final ServiceState state = new ServiceState(enabled);
        manager.addAccessibilityStateChangeListener(state);
        try {
            state.onAccessibilityStateChanged(manager.isEnabled());
            assertTrue(
                    "The app observes the requested accessibility service state",
                    state.mReady.block(5000));
        } finally {
            manager.removeAccessibilityStateChangeListener(state);
        }
    }

    private static final class ServiceState
            implements AccessibilityManager.AccessibilityStateChangeListener {
        private final boolean mExpected;
        private final ConditionVariable mReady = new ConditionVariable();

        ServiceState(final boolean expected) {
            mExpected = expected;
        }

        @Override
        public void onAccessibilityStateChanged(final boolean enabled) {
            if (enabled == mExpected) mReady.open();
        }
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

    private void exercise(final boolean recycler, final boolean vertical) {
        final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        final UiAutomation service = instrumentation.getUiAutomation();
        awaitServiceState(accessibility(instrumentation), true);
        final Gallery gallery = new Gallery(recycler, vertical);
        mRule.getScenario().onActivity(gallery);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        mRule.getScenario().onActivity(new PushOff(gallery));
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        mRule.getScenario().onActivity(new Activate(gallery));
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        final AccessibilityNodeInfo root = service.getRootInActiveWindow();
        assertNotNull(root);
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
            return child == mFirst ? mFeature : SectionLayout.rows();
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
                                new Cards(this, 8, false, 100)));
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
                adapters.insertSection(2, new NativeCards(this, 8, false, 100));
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
            return reused == null ? mGallery.row(host, getItemViewType(position) == 1) : reused;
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
        public void onBindViewHolder(final Holder holder, final int position) {}
    }
}
