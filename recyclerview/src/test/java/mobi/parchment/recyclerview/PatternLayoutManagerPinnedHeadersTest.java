// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview;

import static mobi.parchment.recyclerview.PatternLayoutTestFixture.Clicks;
import static mobi.parchment.recyclerview.PatternLayoutTestFixture.FocusRows;
import static mobi.parchment.recyclerview.PatternLayoutTestFixture.HeadingRows;
import static mobi.parchment.recyclerview.PatternLayoutTestFixture.Insets;
import static mobi.parchment.recyclerview.PatternLayoutTestFixture.ItemState;
import static mobi.parchment.recyclerview.PatternLayoutTestFixture.RecordingLookup;
import static mobi.parchment.recyclerview.PatternLayoutTestFixture.Rows;
import static mobi.parchment.recyclerview.PatternLayoutTestFixture.manager;
import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.DefaultItemAnimator;
import androidx.recyclerview.widget.RecyclerView;
import java.util.concurrent.TimeUnit;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;

@RunWith(RobolectricTestRunner.class)
public final class PatternLayoutManagerPinnedHeadersTest {
    private final PatternLayoutTestFixture mF = new PatternLayoutTestFixture();

    @Test
    public void verticalSectionPinsTheRealHeadingThroughPushOffAndReverse() {
        verifyPinnedHeader(true);
    }

    @Test
    public void horizontalSectionPinsTheRealHeadingThroughPushOffAndReverse() {
        verifyPinnedHeader(false);
    }

    @Test
    public void coldJumpBindsOnlyTheOwningHeadingAndUpdatesItsRealHolder() {
        final HeadingRows first = new HeadingRows(60_000_001);
        final HeadingRows skipped = new HeadingRows(501);
        final HeadingRows active = new HeadingRows(1000);
        final Rows plain = new Rows();
        plain.mCount = 8;
        final ConcatAdapter collection = new ConcatAdapter(first, skipped, active, plain);
        final RecordingLookup lookup = new RecordingLookup(SectionLayout.rows());
        final SectionLayout grid = SectionLayout.grid(2).withPinnedHeader(48);
        lookup.mLayouts.put(first, grid);
        lookup.mLayouts.put(skipped, grid);
        lookup.mLayouts.put(active, grid);
        mF.mountPinned(true, collection, lookup);
        final int start = first.getItemCount() + skipped.getItemCount();
        mF.mView.scrollToPosition(start + 401);
        mF.layout(196, 172);
        final View header = mF.mLayout.findViewByPosition(start);
        assertThat(header.getTop()).isEqualTo(7);
        assertThat(mF.mLayout.findViewByPosition(start + 401).getTop()).isEqualTo(7);
        assertThat(mF.mView.getChildCount()).isLessThanOrEqualTo(7);
        assertThat(first.mHeaderBinds).isOne();
        assertThat(skipped.mHeaderBinds).isZero();
        assertThat(active.mHeaderBinds).isOne();

        final Button button = header.findViewById(android.R.id.button1);
        active.mLabel = "Updated";
        active.notifyItemChanged(0, "label");
        mF.layout(196, 172);
        assertThat(mF.mLayout.findViewByPosition(start)).isSameAs(header);
        assertThat(button.getText().toString()).isEqualTo("Updated");
        final Rows leading = new Rows();
        leading.mCount = 3;
        collection.addAdapter(0, leading);
        mF.layout(196, 172);
        assertThat(mF.mLayout.findViewByPosition(start + 3)).isSameAs(header);
        assertThat(mF.mLayout.findViewByPosition(start + 404).getTop()).isEqualTo(7);
        assertThat(button.createAccessibilityNodeInfo().isHeading()).isFalse();

        lookup.mLayouts.put(active, SectionLayout.rows());
        mF.mLayout.setSectionLayoutLookup(lookup);
        final AccessibilityNodeInfoCompat displayed =
                AccessibilityNodeInfoCompat.wrap(new AccessibilityNodeInfo());
        mF.mLayout.onInitializeAccessibilityNodeInfoForItem(
                null, new ItemState(collection.getItemCount()), header, displayed);
        assertThat(displayed.isHeading()).isTrue();
        collection.removeAdapter(active);
        mF.layout(196, 172);
        assertThat(mF.mView.findContainingViewHolder(button)).isNull();
        assertThat(
                        mF.mLayout
                                .findViewByPosition(start + 3)
                                .createAccessibilityNodeInfo()
                                .isHeading())
                .isFalse();
    }

    @Test
    public void anElevatedBodyCardDoesNotReceiveTouchesInsideThePinnedButton() {
        final HeadingRows section = new HeadingRows(30);
        final RecordingLookup lookup =
                new RecordingLookup(SectionLayout.grid(2).withPinnedHeader(48));
        mF.mountPinned(true, section, lookup);
        final Clicks bodyClicks = new Clicks();
        final Clicks headingClicks = new Clicks();
        final View header = mF.mLayout.findViewByPosition(0);
        header.setElevation(1f);
        header.setTranslationZ(0.5f);
        final View action = header.findViewById(android.R.id.button1);
        action.setOnClickListener(headingClicks);
        assertThat(action.requestFocus()).isTrue();
        mF.scrollAlong(true, 176);
        for (int i = 0; i < mF.mView.getChildCount(); i++) {
            final View child = mF.mView.getChildAt(i);
            if (child != header) {
                child.setOnClickListener(bodyClicks);
                child.setElevation(4f);
            }
        }
        mF.scrollAlong(true, 1);
        tap(24, 24);
        assertThat(headingClicks.mCount).isOne();
        assertThat(bodyClicks.mCount).isZero();
        assertThat(header.getTranslationZ()).isEqualTo(0.5f);
        header.setElevation(2f);
        mF.mView.getViewTreeObserver().dispatchOnPreDraw();
        tap(24, 24);
        assertThat(headingClicks.mCount).isEqualTo(2);
        mF.scrollAlong(true, -177);
        assertThat(header.getElevation()).isEqualTo(2f);
        assertThat(header.getTranslationZ()).isEqualTo(0.5f);
    }

    @Test
    public void aHeaderLeavingThePinReturnsToItsOwnNaturalSlotOnReverse() {
        final HeadingRows first = new HeadingRows(5);
        final HeadingRows next = new HeadingRows(8);
        final RecordingLookup lookup =
                new RecordingLookup(SectionLayout.grid(2).withPinnedHeader(48));
        mF.mountPinned(true, new ConcatAdapter(first, next), lookup);
        mF.scrollAlong(true, 240);
        final View second = mF.mLayout.findViewByPosition(5);
        assertThat(second.getTop()).isEqualTo(7);
        second.setTranslationX(2f);
        mF.scrollAlong(true, -40);
        assertThat(mF.mLayout.findViewByPosition(5)).isSameAs(second);
        assertThat(second.getTop()).isEqualTo(47);
        assertThat(second.getTranslationX()).isEqualTo(2f);
        mF.assertHeader(mF.mLayout.findViewByPosition(0), true, -9);
        assertThat(next.mHeaderBinds).isOne();

        mF.mView.scrollToPosition(6);
        mF.layout(244, 172);
        assertThat(mF.mLayout.findViewByPosition(5)).isSameAs(second);
        assertThat(second.getWidth()).isEqualTo(224);
        assertThat(second.getHeight()).isEqualTo(48);
        assertThat(second.getTop()).isEqualTo(7);

        final DefaultItemAnimator animator = new DefaultItemAnimator();
        mF.mView.setItemAnimator(animator);
        mF.mView.addItemDecoration(new Insets());
        final RecyclerView.LayoutParams params =
                (RecyclerView.LayoutParams) second.getLayoutParams();
        params.setMargins(2, 2, 2, 2);
        mF.layout(244, 172);
        mF.scrollAlong(true, 12);
        assertThat(mF.mLayout.findViewByPosition(5)).isSameAs(second);
        assertThat(second.getTop()).isEqualTo(7 + 4 + 2);
        assertThat(second.getHeight()).isEqualTo(48 - 4 - 6 - 4);
        assertThat(second.getTranslationX()).isEqualTo(2f);
        assertThat(mF.mView.getItemAnimator()).isSameAs(animator);
    }

    @Test
    public void pinnedSectionRestoresItsFocusedButtonAcrossActivityRecreation() {
        recreateFocusedHeading(true);
    }

    @Test
    public void ordinarySectionRestoresItsFocusedButtonAcrossActivityRecreation() {
        recreateFocusedHeading(false);
    }

    private void verifyPinnedHeader(final boolean vertical) {
        final HeadingRows first = new HeadingRows(5);
        final Rows ordinary = new Rows();
        ordinary.mCount = 8;
        final RecordingLookup lookup = new RecordingLookup(SectionLayout.rows());
        lookup.mLayouts.put(first, SectionLayout.grid(2).withPinnedHeader(48));
        mF.mountPinned(vertical, new ConcatAdapter(first, ordinary), lookup);
        final View header = mF.mLayout.findViewByPosition(0);
        final Button button = header.findViewById(android.R.id.button1);
        assertThat(button.requestFocus()).isTrue();
        final int pad = vertical ? 7 : 9;
        mF.assertHeader(header, vertical, pad);
        mF.scrollAlong(vertical, 16);
        mF.assertHeader(header, vertical, pad);
        mF.scrollAlong(vertical, 160);
        mF.assertHeader(header, vertical, pad);
        mF.scrollAlong(vertical, 24);
        mF.assertHeader(header, vertical, pad - 16);
        assertThat(mF.mView.findFocus()).isSameAs(button);
        assertThat(first.mHeaderBinds).isOne();
        final float x = vertical ? 15 : 10;
        final float y = vertical ? 8 : 15;
        assertThat(mF.mView.findChildViewUnder(x, y)).isSameAs(header);
        assertThat(mF.mView.getChildViewHolder(header).getBindingAdapter()).isSameAs(first);
        final AccessibilityNodeInfo heading = header.createAccessibilityNodeInfo();
        assertThat(heading.isHeading()).isTrue();
        assertThat(heading.getCollectionItemInfo().getRowIndex()).isZero();
        assertThat(heading.getCollectionItemInfo().getColumnIndex()).isZero();
        assertThat(heading.getCollectionItemInfo().getColumnSpan()).isEqualTo(vertical ? 2 : 1);
        assertThat(heading.getCollectionItemInfo().getRowSpan()).isEqualTo(vertical ? 1 : 2);
        final AccessibilityEvent pinned = new AccessibilityEvent();
        mF.mLayout.onInitializeAccessibilityEvent(pinned);
        assertThat(pinned.getFromIndex()).isZero();
        assertThat(pinned.getToIndex()).isGreaterThanOrEqualTo(5);
        mF.scrollAlong(vertical, 32);
        assertThat(mF.mLayout.findViewByPosition(0)).isNull();
        final View next = mF.mLayout.findViewByPosition(5);
        assertThat(vertical ? next.getTop() : next.getLeft()).isEqualTo(pad + 8);
        final AccessibilityEvent departed = new AccessibilityEvent();
        mF.mLayout.onInitializeAccessibilityEvent(departed);
        assertThat(departed.getFromIndex()).isEqualTo(5);
        mF.scrollAlong(vertical, -32);
        mF.assertHeader(mF.mLayout.findViewByPosition(0), vertical, pad - 16);
        mF.scrollAlong(vertical, -200);
        mF.assertHeader(mF.mLayout.findViewByPosition(0), vertical, pad);
    }

    private void tap(final float x, final float y) {
        final long down = SystemClock.uptimeMillis();
        for (final int action : new int[] {MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
            final MotionEvent event = MotionEvent.obtain(down, down + action, action, x, y, 0);
            try {
                mF.mView.dispatchTouchEvent(event);
            } finally {
                event.recycle();
            }
        }
        shadowOf(Looper.getMainLooper()).idleFor(100, TimeUnit.MILLISECONDS);
    }

    private void recreateFocusedHeading(final boolean pin) {
        final Intent intent = new Intent(mF.mActivity, FocusScreen.class).putExtra("pin", pin);
        try (ActivityController<FocusScreen> screen =
                Robolectric.buildActivity(FocusScreen.class, intent).setup()) {
            screen.get().size();
            final RecyclerView initial = screen.get().mCollection;
            initial.scrollBy(0, pin ? 176 : 16);
            final Button button =
                    initial.getLayoutManager()
                            .findViewByPosition(0)
                            .findViewById(android.R.id.button1);
            assertThat(button.requestFocus()).isTrue();
            assertThat(initial.findFocus()).isSameAs(button);
            assertThat(initial.getChildCount()).isGreaterThan(2);
            final int offset = initial.computeVerticalScrollOffset();
            assertThat(offset).isEqualTo(pin ? 176 : 16);
            screen.recreate();
            screen.get().size();
            final RecyclerView restored = screen.get().mCollection;
            assertThat(restored).isNotSameAs(initial);
            if (pin) assertThat(restored.computeVerticalScrollOffset()).isEqualTo(offset);
            final View header = restored.getLayoutManager().findViewByPosition(0);
            assertThat(restored.findFocus()).isNotSameAs(button);
            assertThat(restored.findFocus()).isSameAs(header.findViewById(android.R.id.button1));
            assertThat(restored.getChildViewHolder(header).getItemId()).isZero();
        }
    }

    public static final class FocusScreen extends Activity {
        RecyclerView mCollection;

        @Override
        protected void onCreate(final Bundle state) {
            super.onCreate(state);
            final boolean pin = getIntent().getBooleanExtra("pin", false);
            final FocusRows cards = new FocusRows();
            cards.setHasStableIds(true);
            mCollection = new RecyclerView(this);
            mCollection.setId(android.R.id.list);
            mCollection.setPadding(9, 7, 11, 13);
            mCollection.setItemAnimator(null);
            final PatternLayoutManager manager = manager(true);
            final SectionLayout grid = SectionLayout.grid(2);
            manager.setSectionLayoutLookup(
                    new RecordingLookup(pin ? grid.withPinnedHeader(48) : grid));
            mCollection.setLayoutManager(manager);
            mCollection.setAdapter(cards);
            setContentView(mCollection, new ViewGroup.LayoutParams(196, 172));
        }

        void size() {
            mCollection.measure(
                    View.MeasureSpec.makeMeasureSpec(196, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(172, View.MeasureSpec.EXACTLY));
            mCollection.layout(0, 0, 196, 172);
        }
    }
}
