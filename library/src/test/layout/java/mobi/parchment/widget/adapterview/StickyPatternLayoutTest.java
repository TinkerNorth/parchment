// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Adapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.ScrollCompletionTest.Receipt;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayoutLookup;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
public final class StickyPatternLayoutTest {
    private final Cards mAlbum = new Cards(5, 0, true);
    private final Cards mTail = new Cards(20, 100, false);
    private final SectionAdapter mSections = new SectionAdapter(8, true);
    private ActivityController<Activity> mController;
    private GridPatternView<Adapter> mView;
    private boolean mVertical;

    @After
    public void tearDown() {
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    @Test
    public void anInterruptedVerticalScrollKeepsThePinnedButtonFocused() {
        expectPinnedButton(true);
    }

    @Test
    public void anInterruptedHorizontalScrollKeepsThePinnedButtonFocused() {
        expectPinnedButton(false);
    }

    private void expectPinnedButton(final boolean vertical) {
        mAlbum.mCount = 50;
        open(vertical);
        advanceFrames();
        final View heading = at(0);
        final View button = heading.findViewById(android.R.id.button2);
        assertThat(button.requestFocus()).isTrue();
        advanceFrames();
        assertThat(at(5)).isNull();
        mAlbum.mChangeDuringBind = true;
        scroll(176);
        assertThat(mAlbum.mChangeDuringBind).isFalse();
        advanceFrames();

        assertThat(at(0)).isSameAs(heading);
        assertThat(start(heading)).isEqualTo(7);
        assertThat(mView.findFocus()).isSameAs(button);
        assertThat(mAlbum.mHeaderBinds).isOne();
        assertThat(start(at(3))).isEqualTo(-21);
        assertThat(start(at(4))).isEqualTo(-21);
        assertThat(start(at(5))).isEqualTo(71);
        assertThat(start(at(6))).isEqualTo(71);
        assertThat(at(49)).isNull();
    }

    private static void advanceFrames() {
        shadowOf(Looper.getMainLooper()).idleFor(80, TimeUnit.MILLISECONDS);
    }

    @Test
    @Config(sdk = {24, 33, 36})
    public void onlyTheHeadingCarriesHeadingSemanticsThroughThePlatformMetadataFactory() {
        open(true);
        assertThat(isLegacyItemHeading(at(0).createAccessibilityNodeInfo().getCollectionItemInfo()))
                .isTrue();
        assertThat(isLegacyItemHeading(at(1).createAccessibilityNodeInfo().getCollectionItemInfo()))
                .isFalse();
    }

    @Test
    @Config(sdk = 35)
    public void stoppingAChapterJumpBeforeLayoutDoesNotAnnounceAnAlreadyVisibleHeading() {
        checkReplacedChapter(false);
    }

    @Test
    @Config(sdk = 35)
    public void anAcceptedStableSeekReplacesAChapterJumpBeforeItAnnouncesTheOldHeading() {
        checkReplacedChapter(true);
    }

    private void checkReplacedChapter(final boolean stableSeek) {
        open(true);
        mView.setSectionLayoutLookup(new AllChapterLayouts());
        layout();
        scroll(177);
        final View heading = at(5);
        assertThat(heading).isNotNull();
        assertThat(heading.getTop()).isGreaterThan(mView.getPaddingTop());
        final TargetEvents events = new TargetEvents();
        heading.setAccessibilityDelegate(events);
        assertThat(
                        mView.performAccessibilityAction(
                                mobi.parchment.R.id.parchment_next_chapter, null))
                .isTrue();
        if (stableSeek) {
            final long target = mSections.getItemId(21);
            assertThat(mView.smoothScrollToItemId(target, null)).isTrue();
        } else {
            mView.stopScroll();
        }
        mView.forceLayout();
        layout();
        assertThat(at(5)).isSameAs(heading);
        assertThat(events.mAnnouncements).isZero();

        final List<String> receipts = new ArrayList<>();
        assertThat(mView.smoothScrollToPosition(20, new Receipt(receipts, "moving"))).isTrue();
        assertThat(
                        mView.performAccessibilityAction(
                                mobi.parchment.R.id.parchment_next_chapter, null))
                .isTrue();
        layout();
        assertThat(at(5)).isSameAs(heading);
        assertThat(heading.getTop()).isEqualTo(mView.getPaddingTop());
        assertThat(events.mAnnouncements).isOne();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(receipts).containsExactly("moving REPLACED");
    }

    private static final class AllChapterLayouts implements SectionLayoutLookup<Adapter> {
        @Override
        public SectionLayout layoutFor(final Adapter child) {
            return SectionLayout.grid(2).withPinnedHeader(48);
        }
    }

    private static final class TargetEvents extends View.AccessibilityDelegate {
        private int mAnnouncements;

        @Override
        public void sendAccessibilityEvent(final View host, final int eventType) {
            if (eventType == AccessibilityEvent.TYPE_VIEW_TARGETED_BY_SCROLL) mAnnouncements++;
            super.sendAccessibilityEvent(host, eventType);
        }
    }

    @Test
    public void aRealVerticalHeadingPinsPushesAndReleasesIntoAHeaderlessSection() {
        boundsAndActions(true);
    }

    @Test
    public void aRealHorizontalHeadingPinsPushesAndReleasesIntoAHeaderlessSection() {
        boundsAndActions(false);
    }

    @SuppressWarnings("deprecation") // CollectionItemInfo.isHeading is available from API 21.
    private static boolean isLegacyItemHeading(
            final AccessibilityNodeInfo.CollectionItemInfo info) {
        return info.isHeading();
    }

    private void boundsAndActions(final boolean vertical) {
        open(vertical);
        final View heading = at(0);
        final View button = heading.findViewById(android.R.id.button2);
        assertThat(extent(heading)).isEqualTo(48);
        assertThat(start(heading)).isEqualTo(7);
        assertThat(start(at(1))).isEqualTo(63);
        final AccessibilityNodeInfo node = heading.createAccessibilityNodeInfo();
        assertThat(isLegacyItemHeading(node.getCollectionItemInfo())).isTrue();
        assertThat(
                        vertical
                                ? node.getCollectionItemInfo().getColumnSpan()
                                : node.getCollectionItemInfo().getRowSpan())
                .isEqualTo(2);
        assertThat(button.requestFocus()).isTrue();
        scroll(16);
        assertThat(start(heading)).isEqualTo(7);
        scroll(160);
        assertThat(start(heading)).isEqualTo(7);
        assertThat(at(0)).isSameAs(heading);
        assertThat(mView.getFirstVisiblePosition()).isZero();
        tap(vertical ? 140 : 42, vertical ? 20 : 70);
        assertThat(mAlbum.mClicks).isOne();
        assertThat(button.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
                .isTrue();
        assertThat(mAlbum.mClicks).isEqualTo(2);
        mView.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER));
        mView.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER));
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertThat(mAlbum.mClicks).isEqualTo(3);
        assertThat(mAlbum.mBodyClicks).isZero();
        scroll(24);
        assertThat(start(heading)).isEqualTo(-9);
        assertThat(start(at(5))).isEqualTo(47);
        scroll(32);
        assertThat(mView.getFirstVisiblePosition()).isGreaterThan(0);
        assertThat(start(heading) + extent(heading)).isLessThanOrEqualTo(7);
        scroll(-56);
        assertThat(at(0)).isSameAs(heading);
        assertThat(start(heading)).isEqualTo(7);
        assertThat(mView.findFocus()).isSameAs(button);
        scroll(-176);
        assertThat(start(heading)).isEqualTo(7);
        assertThat(mAlbum.mHeaderBinds).isOne();
    }

    @Test
    public void immediateRevealPlacesTheBodyInFrontOfTheVisibleHeadingEdge() {
        mAlbum.mCount = 500;
        open(true);
        mView.scrollToPosition(301);
        layout();
        final int headingEnd = start(at(0)) + extent(at(0));
        assertThat(start(at(301))).isEqualTo(headingEnd);
        scroll(19);
        mView.scrollToPosition(301);
        layout();
        assertThat(start(at(301))).isEqualTo(headingEnd);
        mView.scrollToPosition(0);
        layout();
        assertThat(start(at(301))).isEqualTo(headingEnd);
    }

    @Test
    public void aDistantBodyJumpObtainsOneHeadingWithoutVisitingTheSkippedCards() {
        mAlbum.mCount = 100000000;
        open(true);
        final AbstractAdapterView<?, ?> host = mView;
        final int group = host.sceneLayout().getCellPosition(60000000);
        host.onRestoreInstanceState(
                new LayoutManagerState<>(View.BaseSavedState.EMPTY_STATE, 7, group));
        layout();
        assertThat(at(0)).isNotNull();
        assertThat(start(at(0))).isEqualTo(7);
        assertThat(at(60000000)).isNotNull();
        assertThat(mAlbum.mBinds).isLessThan(30);
        assertThat(mView.getChildCount()).isLessThan(12);
    }

    @Test
    public void removingThePinnedSectionReleasesItsHeading() {
        open(true);
        scroll(176);
        final View heading = at(0);
        assertThat(start(heading)).isEqualTo(7);
        mSections.removeSection(0);
        layout();
        assertThat(at(0)).isNotSameAs(heading);
        assertThat(heading.getParent()).isNull();
        assertThat(at(mView.getFirstVisiblePosition()).createAccessibilityNodeInfo().isHeading())
                .isFalse();
    }

    @Test
    public void aPinnedHeadingReceivesPayloadAndFollowsItsSectionAcrossAnEarlierInsert() {
        open(true);
        scroll(176);
        final View heading = at(0);
        final View button = heading.findViewById(android.R.id.button2);
        assertThat(button.requestFocus()).isTrue();
        final int bodyStart = start(at(3));
        mAlbum.notifyItemRangeChanged(0, 1, "New title");
        layout();
        assertThat(at(0).getContentDescription()).isEqualTo("New title");
        assertThat(at(0)).isSameAs(heading);
        assertThat(start(at(3))).isEqualTo(bodyStart);
        mSections.insertSection(0, new Cards(3, 1000, false));
        layout();
        assertThat(start(at(6))).isEqualTo(bodyStart);
        assertThat(mView.getFirstVisiblePosition()).isEqualTo(3);
        assertThat(at(3)).isSameAs(heading);
        assertThat(mAlbum.mHeaderBinds).isOne();
        assertThat(start(heading)).isEqualTo(7);
        assertThat(mView.findFocus()).isSameAs(button);
    }

    @Test
    public void savedStateKeepsBodyOffsetAndRestoresThePinnedButtonIndependently() {
        open(true);
        scroll(176);
        assertThat(at(0).findViewById(android.R.id.button2).requestFocus()).isTrue();
        final AbstractAdapterView<?, ?> host = mView;
        final int bodyStart = start(at(3));
        final android.os.Parcelable state = host.onSaveInstanceState();
        scroll(300);
        host.onRestoreInstanceState(state);
        layout();
        assertThat(start(at(3))).isEqualTo(bodyStart);
        assertThat(start(at(0))).isEqualTo(7);
        assertThat(mView.findFocus()).isSameAs(at(0).findViewById(android.R.id.button2));
    }

    @Test
    public void anElevatedCardCannotInterceptThePinnedButtonAndHeadingZReturnsOnRelease() {
        mAlbum.mCardElevation = 8;
        open(true);
        final View heading = at(0);
        final View button = heading.findViewById(android.R.id.button2);
        heading.setElevation(2);
        heading.setTranslationZ(1);
        assertThat(button.requestFocus()).isTrue();
        assertThat(heading.getElevation()).isEqualTo(2);
        scroll(176);
        assertThat(heading.getZ()).isGreaterThanOrEqualTo(8);
        assertThat(heading.getTranslationZ()).isEqualTo(1);
        tap(140, 20);
        assertThat(mAlbum.mClicks).isOne();
        assertThat(mAlbum.mBodyClicks).isZero();
        scroll(56);
        assertThat(heading.getElevation()).isEqualTo(2);
        assertThat(heading.getTranslationZ()).isEqualTo(1);
        scroll(-56);
        final View overlappingCard = at(4);
        overlappingCard.setTranslationZ(15);
        heading.setElevation(5);
        heading.setTranslationZ(3);
        mView.getViewTreeObserver().dispatchOnPreDraw();
        assertThat(heading.getZ()).isGreaterThanOrEqualTo(overlappingCard.getZ());
        assertThat(heading.getTranslationZ()).isEqualTo(3);
        mSections.removeSection(0);
        layout();
        assertThat(heading.getElevation()).isEqualTo(5);
        assertThat(heading.getTranslationZ()).isEqualTo(3);
    }

    @Test
    public void movingAcrossTheCircularSeamKeepsTheHeadingAtItsCurrentOccurrence() {
        open(true, R.layout.sticky_pattern_circular);
        final View heading = at(0);
        assertThat(heading.findViewById(android.R.id.button2).requestFocus()).isTrue();
        scroll(-16);
        assertThat(start(heading)).isEqualTo(23);
        assertThat(mView.getFirstVisiblePosition()).isGreaterThanOrEqualTo(5);
        scroll(32);
        assertThat(at(0)).isSameAs(heading);
        assertThat(start(heading)).isEqualTo(7);
        scroll(160);
        assertThat(start(heading)).isEqualTo(7);
        assertThat(mAlbum.mHeaderBinds).isOne();
    }

    private void open(final boolean vertical) {
        open(
                vertical,
                vertical ? R.layout.sticky_pattern_vertical : R.layout.sticky_pattern_horizontal);
    }

    private void open(final boolean vertical, final int layout) {
        mVertical = vertical;
        mController = Robolectric.buildActivity(Activity.class);
        final Activity activity = mController.setup().get();
        mView = View.inflate(activity, layout, null).findViewById(R.id.sticky_pattern);
        mView.setPadding(
                vertical ? 9 : 7, vertical ? 7 : 9, vertical ? 11 : 13, vertical ? 13 : 11);
        mView.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        mSections.insertSection(0, mAlbum);
        mSections.insertSection(1, new Cards(0, 500, false));
        mSections.insertSection(2, mTail);
        mView.setAdapter(mSections);
        mView.setSectionLayoutLookup(new Layouts(mAlbum));
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        root.addView(
                mView, new FrameLayout.LayoutParams(vertical ? 196 : 172, vertical ? 172 : 196));
        layout();
    }

    private void layout() {
        final int width = mVertical ? 196 : 172;
        final int height = mVertical ? 172 : 196;
        mView.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        mView.layout(0, 0, width, height);
    }

    private void scroll(final int distance) {
        final AbstractAdapterView<?, ?> host = mView;
        host.scrollForInput(-distance);
    }

    private void tap(final int x, final int y) {
        for (final int action : new int[] {MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
            final MotionEvent event = MotionEvent.obtain(1, 1 + action, action, x, y, 0);
            try {
                mView.dispatchTouchEvent(event);
            } finally {
                event.recycle();
            }
        }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
    }

    private int start(final View view) {
        return mVertical ? view.getTop() : view.getLeft();
    }

    private int extent(final View view) {
        return mVertical ? view.getHeight() : view.getWidth();
    }

    private View at(final int position) {
        View found = null;
        for (int i = 0; i < mView.getChildCount(); i++) {
            final View child = mView.getChildAt(i);
            if (mView.getPositionForView(child) == position) {
                assertThat(found).isNull();
                found = child;
            }
        }
        return found;
    }

    private static final class Layouts implements SectionLayoutLookup<Adapter> {
        final Cards mAlbum;

        Layouts(final Cards album) {
            mAlbum = album;
        }

        @Override
        public SectionLayout layoutFor(final Adapter child) {
            return child == mAlbum
                    ? SectionLayout.grid(2).withPinnedHeader(48)
                    : SectionLayout.rows();
        }
    }

    private static final class Cards extends IncrementalAdapter implements View.OnClickListener {
        int mCount;
        boolean mChangeDuringBind;
        float mCardElevation;
        final long mOffset;
        final boolean mHeader;
        int mBinds, mHeaderBinds, mClicks, mBodyClicks;

        Cards(final int count, final long offset, final boolean header) {
            mCount = count;
            mOffset = offset;
            mHeader = header;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return getItemId(position);
        }

        @Override
        public long getItemId(final int position) {
            return mOffset + position;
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
            return mHeader && position == 0 ? 1 : 0;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            mBinds++;
            if (mChangeDuringBind && position == 5) {
                mChangeDuringBind = false;
                notifyItemRangeChanged(49, 1, "New title");
            }
            if (getItemViewType(position) == 0) {
                final View body = recycled == null ? new TextView(parent.getContext()) : recycled;
                body.setElevation(mCardElevation);
                body.setOnClickListener(this);
                return body;
            }
            mHeaderBinds++;
            if (recycled != null) return recycled;
            final LinearLayout header = new LinearLayout(parent.getContext());
            final Button button = new Button(parent.getContext());
            button.setId(android.R.id.button2);
            button.setFocusableInTouchMode(true);
            button.setOnClickListener(this);
            header.addView(button, new LinearLayout.LayoutParams(-1, -1));
            return header;
        }

        @Override
        public View getView(
                final int position, final View view, final ViewGroup parent, final Object payload) {
            view.setContentDescription((String) payload);
            return view;
        }

        @Override
        public void onClick(final View view) {
            if (view.getId() == android.R.id.button2) mClicks++;
            else mBodyClicks++;
        }
    }
}
