// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.graphics.Rect;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

/**
 * Empirical tests for IME viewport shrink tail-pinning ({@code mStackFromEnd} / {@link
 * TailFollow}), {@link AbstractAdapterView#requestChildRectangleOnScreen(View, Rect, boolean)}
 * bring-into-view honoring pinned headings and TV non-interference, {@code update == null}
 * non-spurious prepend guards, and {@code NativeFocusKeyline} {@code reverseLayout} symmetry.
 */
@RunWith(RobolectricTestRunner.class)
@Config(
        sdk = {35, 36},
        qualifiers = "mdpi")
public final class ImeResizeAndEditTextBringIntoViewTest {
    private static final int WIDTH = 400;
    private static final int FULL_HEIGHT = 600;
    private static final int IME_HEIGHT = 300;
    private static final int ROW_HEIGHT = 100;

    private ActivityController<Activity> mController;
    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mController = Robolectric.buildActivity(Activity.class).setup();
        mActivity = mController.get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @After
    public void tearDown() {
        if (mController != null) {
            mController.destroy();
        }
    }

    @Test
    public void editTextRequestChildRectangleOnScreenScrollsAboveImeInListAndGrid() {
        // 1. ListView: row 4 sits at [400..500]; IME shrinks viewport to 300px -> row 4 is
        // partially/fully below the IME edge. Calling requestChildRectangleOnScreen brings it
        // cleanly into [0..300].
        final ListView<EditTextAdapter> list = new ListView<>(mActivity);
        list.setSnapAlignment(SnapAlignment.START);
        list.setAdapter(new EditTextAdapter(mActivity, 20, ROW_HEIGHT));
        mRoot.addView(list, new FrameLayout.LayoutParams(WIDTH, FULL_HEIGHT));
        layoutExact(list, WIDTH, FULL_HEIGHT);

        final View row4 = list.sceneLayout().getViewForPosition(4);
        assertThat(row4).isNotNull();
        assertThat(row4.requestFocusFromTouch()).isTrue();
        assertThat(row4.isFocused()).isTrue();

        // Simulate IME shrinking the list from 600px -> 300px, then scroll slightly so row 4
        // straddles the bottom IME edge.
        layoutExact(list, WIDTH, IME_HEIGHT);
        list.scrollByPixels(150);
        final View editor = list.sceneLayout().getViewForPosition(4);
        assertThat(editor).isNotNull();
        assertThat(editor.getBottom()).isGreaterThan(IME_HEIGHT);

        final Rect rect = new Rect(0, 0, editor.getWidth(), editor.getHeight());
        final boolean scrolled = list.requestChildRectangleOnScreen(editor, rect, true);
        assertThat(scrolled).isTrue();
        assertThat(editor.getBottom()).isLessThanOrEqualTo(IME_HEIGHT);
        assertThat(editor.getTop()).isGreaterThanOrEqualTo(0);

        // 2. GridView: same bring-into-view contract on multi-column grid.
        final GridView<EditTextAdapter> grid = new GridView<>(mActivity);
        grid.setSnapAlignment(SnapAlignment.START);
        grid.setAdapter(new EditTextAdapter(mActivity, 20, ROW_HEIGHT));
        mRoot.addView(grid, new FrameLayout.LayoutParams(WIDTH, IME_HEIGHT));
        layoutExact(grid, WIDTH, IME_HEIGHT);
        grid.scrollByPixels(40);
        final View partiallyHidden = grid.sceneLayout().getViewForPosition(3);
        assertThat(partiallyHidden).isNotNull();
        assertThat(partiallyHidden.getBottom()).isGreaterThan(IME_HEIGHT);
        final boolean gridScrolled =
                grid.requestChildRectangleOnScreen(
                        partiallyHidden,
                        new Rect(0, 0, partiallyHidden.getWidth(), partiallyHidden.getHeight()),
                        true);
        assertThat(gridScrolled).isTrue();
        assertThat(partiallyHidden.getBottom()).isLessThanOrEqualTo(IME_HEIGHT);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void requestChildRectangleOnScreenHonorsPinnedHeadingInGridPatternView() {
        final GridPatternView<Adapter> pattern =
                (GridPatternView<Adapter>)
                        View.inflate(mActivity, R.layout.sticky_pattern_vertical, null);
        final SectionAdapter sections = new SectionAdapter(4, false);
        final EditTextAdapter sectionA = new EditTextAdapter(mActivity, 12, 80);
        sections.insertSection(0, sectionA);
        pattern.setAdapter(sections);
        pattern.setSectionLayoutLookup(child -> SectionLayout.rows().withPinnedHeader(60));
        mRoot.addView(pattern, new FrameLayout.LayoutParams(WIDTH, 400));
        layoutExact(pattern, WIDTH, 400);

        // Scroll down so item 0 is pinned at [0..60] and a body item overlaps behind the header.
        pattern.scrollByPixels(100);
        final View pinned = pattern.sceneLayout().getPinnedHeading();
        assertThat(pinned).isNotNull();
        final int pinnedBottom = pinned.getBottom();
        assertThat(pinnedBottom).isGreaterThan(0);

        // Find a child currently overlapping behind the pinned heading.
        View obscured = null;
        for (int i = 0; i < pattern.getChildCount(); i++) {
            final View child = pattern.getChildAt(i);
            if (child != pinned && child.getTop() < pinnedBottom && child.getBottom() > 0) {
                obscured = child;
                break;
            }
        }
        assertThat(obscured).isNotNull();
        final boolean moved =
                pattern.requestChildRectangleOnScreen(
                        obscured, new Rect(0, 0, obscured.getWidth(), obscured.getHeight()), true);
        assertThat(moved).isTrue();
        assertThat(obscured.getTop()).isGreaterThanOrEqualTo(pinnedBottom);
    }

    @Test
    public void nonTouchNonTextEditorYieldsToTvFocusKeylineWhileEditTextStillBringsIntoView() {
        final ListView<MixedControlAdapter> list = new ListView<>(mActivity);
        list.setSnapAlignment(SnapAlignment.START);
        list.setAdapter(new MixedControlAdapter(mActivity, 20, ROW_HEIGHT));
        list.setFocusAlignment(new SnapAlignment(0.5, 0.5));
        mRoot.addView(list, new FrameLayout.LayoutParams(WIDTH, IME_HEIGHT));
        layoutExact(list, WIDTH, IME_HEIGHT);
        list.scrollByPixels(40);

        // Position 3 sits at [260..360], straddling the 300px bottom edge.
        final View buttonRow = list.sceneLayout().getViewForPosition(3);
        assertThat(buttonRow).isNotNull();
        assertThat(buttonRow.onCheckIsTextEditor()).isFalse();
        assertThat(buttonRow.getBottom()).isGreaterThan(IME_HEIGHT);
        mRoot.setFocusableInTouchMode(false);
        buttonRow.requestFocus();
        assertThat(list.isInTouchMode()).isFalse();
        final boolean handled =
                list.requestChildRectangleOnScreen(
                        buttonRow,
                        new Rect(0, 0, buttonRow.getWidth(), buttonRow.getHeight()),
                        true);
        assertThat(handled).isFalse();

        // Scroll slightly further so EditText at position 4 straddles bottom edge.
        list.scrollByPixels(100);
        final View editRow = list.sceneLayout().getViewForPosition(4);
        assertThat(editRow).isNotNull();
        assertThat(editRow.onCheckIsTextEditor()).isTrue();
        assertThat(editRow.getBottom()).isGreaterThan(IME_HEIGHT);
        final boolean editorHandled =
                list.requestChildRectangleOnScreen(
                        editRow, new Rect(0, 0, editRow.getWidth(), editRow.getHeight()), true);
        assertThat(editorHandled).isTrue();
        assertThat(editRow.getBottom()).isLessThanOrEqualTo(IME_HEIGHT);
    }

    @Test
    public void stackFromEndAndTailFollowPinTailOnIdleImeShrinkButNotWhenScrolledUpOrDragging() {
        // 1. stackFromEnd chat list: idle at tail pins last item on IME shrink.
        final ListView<LabelAdapter> chat = new ListView<>(mActivity);
        chat.setStackFromEnd(true);
        chat.setAdapter(new LabelAdapter(mActivity, 20, ROW_HEIGHT));
        mRoot.addView(chat, new FrameLayout.LayoutParams(WIDTH, FULL_HEIGHT));
        layoutExact(chat, WIDTH, FULL_HEIGHT);

        assertThat(chat.getLastVisiblePosition()).isEqualTo(19);
        final View lastBefore = chat.sceneLayout().getViewForPosition(19);
        assertThat(lastBefore).isNotNull();
        assertThat(lastBefore.getBottom()).isEqualTo(FULL_HEIGHT);

        // IME opens (600 -> 300): item 19 stays pinned flush to bottom (300).
        layoutExact(chat, WIDTH, IME_HEIGHT);
        assertThat(chat.getLastVisiblePosition()).isEqualTo(19);
        final View lastAfterIme = chat.sceneLayout().getViewForPosition(19);
        assertThat(lastAfterIme).isNotNull();
        assertThat(lastAfterIme.getBottom()).isEqualTo(IME_HEIGHT);

        // 2. User scrolled up reading older messages: IME shrink must NOT yank to tail.
        layoutExact(chat, WIDTH, FULL_HEIGHT);
        chat.scrollByPixels(-500);
        final int firstBeforeShrink = chat.getFirstVisiblePosition();
        assertThat(chat.getLastVisiblePosition()).isLessThan(19);
        layoutExact(chat, WIDTH, IME_HEIGHT);
        assertThat(chat.getFirstVisiblePosition()).isEqualTo(firstBeforeShrink);
        assertThat(chat.getLastVisiblePosition()).isLessThan(19);

        // 3. TailFollow list: idle at tail pins on shrink, but active pointer-down drag suppresses.
        final ListView<LabelAdapter> feed = new ListView<>(mActivity);
        feed.setFollowTailThreshold(ROW_HEIGHT);
        feed.setAdapter(new LabelAdapter(mActivity, 20, ROW_HEIGHT));
        mRoot.addView(feed, new FrameLayout.LayoutParams(WIDTH, FULL_HEIGHT));
        layoutExact(feed, WIDTH, FULL_HEIGHT);
        feed.scrollToPositionWithOffset(14, 0);
        layoutExact(feed, WIDTH, FULL_HEIGHT);
        assertThat(feed.getLastVisiblePosition()).isEqualTo(19);

        // Active finger down during IME resize must NOT yank tail.
        final MotionEvent down = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 100f, 200f, 0);
        try {
            feed.dispatchTouchEvent(down);
            final int firstDuringDrag = feed.getFirstVisiblePosition();
            layoutExact(feed, WIDTH, IME_HEIGHT);
            assertThat(feed.getFirstVisiblePosition()).isEqualTo(firstDuringDrag);
        } finally {
            final MotionEvent cancel =
                    MotionEvent.obtain(0L, 16L, MotionEvent.ACTION_CANCEL, 100f, 200f, 0);
            feed.dispatchTouchEvent(cancel);
            cancel.recycle();
            down.recycle();
        }
    }

    @Test
    public void readingHistoryInATailStartedFeedKeepsTheClippedRowDuringKeyboardResize() {
        final int clipped = 17;
        final int history = 45;
        for (final boolean reverse : new boolean[] {false, true}) {
            final ListView<LabelAdapter> chat = new ListView<>(mActivity);
            chat.setPadding(0, 11, 0, 9);
            chat.setStackFromEnd(true);
            chat.setReverseLayout(reverse);
            chat.setFollowTailThreshold(32);
            chat.setAdapter(new LabelAdapter(mActivity, 180, ROW_HEIGHT));
            mRoot.addView(chat, new FrameLayout.LayoutParams(WIDTH, FULL_HEIGHT));
            layoutExact(chat, WIDTH, FULL_HEIGHT);
            assertThat(chat.getLastVisiblePosition()).isEqualTo(179);

            final int available = FULL_HEIGHT - chat.getPaddingTop() - chat.getPaddingBottom();
            chat.scrollToPositionWithOffset(
                    history, reverse ? available - ROW_HEIGHT + clipped : -clipped);
            for (final int height : new int[] {FULL_HEIGHT, IME_HEIGHT, FULL_HEIGHT}) {
                layoutExact(chat, WIDTH, height);
                final View message = chat.sceneLayout().getViewForPosition(history);
                assertThat(message).isNotNull();
                final int edge =
                        reverse
                                ? height - chat.getPaddingBottom() - message.getBottom()
                                : message.getTop() - chat.getPaddingTop();
                assertThat(edge).isEqualTo(-clipped);
                assertThat(chat.getFirstVisiblePosition()).isEqualTo(history);
            }
        }
    }

    @Test
    public void notifyDataSetChangedResortDoesNotSpuriouslyFireOnPrependAnchorListener() {
        final ListView<StableListAdapter> list = new ListView<>(mActivity);
        final List<Long> ids = new ArrayList<>();
        for (long id = 1L; id <= 20L; id++) {
            ids.add(id);
        }
        final StableListAdapter adapter = new StableListAdapter(mActivity, ids, ROW_HEIGHT);
        final List<Integer> prependedCounts = new ArrayList<>();
        list.setPrependAnchorPolicy(PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR);
        list.setOnPrependAnchorListener((count, firstNew) -> prependedCounts.add(count));
        list.setAdapter(adapter);
        mRoot.addView(list, new FrameLayout.LayoutParams(WIDTH, FULL_HEIGHT));
        layoutExact(list, WIDTH, FULL_HEIGHT);

        // Scroll to position 3 (id=4) so drawn cells are [3, 4, 5, ...].
        list.scrollToPositionWithOffset(3, 0);
        layoutExact(list, WIDTH, FULL_HEIGHT);

        // Re-sort / reverse the backing list and notifyDataSetChanged (update == null):
        // item id=4 moves forward from 3 -> 16, but its neighbor id=5 moves to 15 (not 17!).
        // Witness check must suppress spurious OnPrependAnchorListener notification.
        Collections.reverse(ids);
        adapter.notifyDataSetChanged();
        layoutExact(list, WIDTH, FULL_HEIGHT);
        assertThat(prependedCounts).isEmpty();

        // Now perform a genuine top-prepend of 4 new items via notifyDataSetChanged:
        // both anchor and witness shift uniformly by +4, firing OnPrependAnchorListener(4).
        ids.add(0, 1004L);
        ids.add(0, 1003L);
        ids.add(0, 1002L);
        ids.add(0, 1001L);
        adapter.notifyDataSetChanged();
        layoutExact(list, WIDTH, FULL_HEIGHT);
        assertThat(prependedCounts).containsExactly(4);
    }

    @Test
    public void focusKeylineStartAlignsToTrailingEdgeInReverseVerticalLayout() {
        final ListView<LabelAdapter> list = new ListView<>(mActivity);
        list.setReverseLayout(true);
        list.setAdapter(new LabelAdapter(mActivity, 20, ROW_HEIGHT));
        list.setPadding(0, 10, 0, 20);
        mRoot.addView(list, new FrameLayout.LayoutParams(WIDTH, FULL_HEIGHT));
        layoutExact(list, WIDTH, FULL_HEIGHT);
        list.scrollToPositionWithOffset(6, 0);
        layoutExact(list, WIDTH, FULL_HEIGHT);

        final View item6 = list.sceneLayout().getViewForPosition(6);
        assertThat(item6).isNotNull();
        list.setFocusAlignment(SnapAlignment.START);
        item6.setFocusableInTouchMode(true);
        item6.requestFocusFromTouch();
        shadowOf(Looper.getMainLooper()).idle();

        // In reverseLayout=true vertical list, SnapAlignment.START aligns item 6's bottom edge to
        // the trailing (bottom) padded edge (FULL_HEIGHT - 20 = 580).
        assertThat(item6.getBottom()).isEqualTo(FULL_HEIGHT - 20);
    }

    private static void layoutExact(final View view, final int width, final int height) {
        final int widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY);
        final int heightSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY);
        view.forceLayout();
        view.measure(widthSpec, heightSpec);
        view.layout(0, 0, width, height);
    }

    private static final class EditTextAdapter extends BaseAdapter {
        private final Context mContext;
        private final int mCount;
        private final int mHeight;

        EditTextAdapter(final Context context, final int count, final int height) {
            mContext = context;
            mCount = count;
            mHeight = height;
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
            return position + 1L;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final FixedEditText edit =
                    convertView instanceof FixedEditText
                            ? (FixedEditText) convertView
                            : new FixedEditText(mContext, mHeight);
            edit.setText("Field " + position);
            edit.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, mHeight));
            return edit;
        }
    }

    private static final class FixedEditText extends EditText {
        private final int mHeight;

        FixedEditText(final Context context, final int height) {
            super(context);
            mHeight = height;
        }

        @Override
        protected void onMeasure(final int widthMeasureSpec, final int heightMeasureSpec) {
            final int w = View.MeasureSpec.getSize(widthMeasureSpec);
            setMeasuredDimension(w, mHeight);
        }
    }

    private static final class FixedButton extends Button {
        private final int mHeight;

        FixedButton(final Context context, final int height) {
            super(context);
            mHeight = height;
        }

        @Override
        protected void onMeasure(final int widthMeasureSpec, final int heightMeasureSpec) {
            final int w = View.MeasureSpec.getSize(widthMeasureSpec);
            setMeasuredDimension(w, mHeight);
        }
    }

    private static final class MixedControlAdapter extends BaseAdapter {
        private final Context mContext;
        private final int mCount;
        private final int mHeight;

        MixedControlAdapter(final Context context, final int count, final int height) {
            mContext = context;
            mCount = count;
            mHeight = height;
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
            return position + 1L;
        }

        @Override
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(final int position) {
            return position == 4 ? 1 : 0;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            if (position == 4) {
                final FixedEditText edit =
                        convertView instanceof FixedEditText
                                ? (FixedEditText) convertView
                                : new FixedEditText(mContext, mHeight);
                edit.setText("Input");
                edit.setLayoutParams(
                        new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, mHeight));
                return edit;
            }
            final FixedButton button =
                    convertView instanceof FixedButton
                            ? (FixedButton) convertView
                            : new FixedButton(mContext, mHeight);
            button.setText("Btn " + position);
            button.setFocusable(true);
            button.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, mHeight));
            return button;
        }
    }

    private static final class LabelAdapter extends BaseAdapter {
        private final Context mContext;
        private final int mCount;
        private final int mHeight;

        LabelAdapter(final Context context, final int count, final int height) {
            mContext = context;
            mCount = count;
            mHeight = height;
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
            return position + 1L;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final TextView row =
                    convertView instanceof TextView
                            ? (TextView) convertView
                            : new TextView(mContext);
            row.setText("Msg " + position);
            row.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, mHeight));
            return row;
        }
    }

    private static final class StableListAdapter extends BaseAdapter {
        private final Context mContext;
        private final List<Long> mIds;
        private final int mHeight;

        StableListAdapter(final Context context, final List<Long> ids, final int height) {
            mContext = context;
            mIds = ids;
            mHeight = height;
        }

        @Override
        public int getCount() {
            return mIds.size();
        }

        @Override
        public Object getItem(final int position) {
            return mIds.get(position);
        }

        @Override
        public long getItemId(final int position) {
            return mIds.get(position);
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final TextView row =
                    convertView instanceof TextView
                            ? (TextView) convertView
                            : new TextView(mContext);
            row.setText("Id " + mIds.get(position));
            row.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, mHeight));
            return row;
        }
    }
}
