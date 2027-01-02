// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.SnapSettleTest.SettleListView;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class ShelfLayoutManagerTest {
    private static final int BUTTON = 0x10010;
    private final Cards mCards = new Cards(true);
    private final ShelfStateStore mStore = new ShelfStateStore();
    private FrameLayout mRoot;
    private SettleListView mShelf;
    private View mOther;

    @Before
    public void attach() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        mRoot = new FrameLayout(activity);
        activity.setContentView(mRoot);
        mOther = new View(activity);
        mOther.setFocusableInTouchMode(true);
        mRoot.addView(mOther, new FrameLayout.LayoutParams(10, 10));
        mOther.requestFocus();
        mShelf = createShelf();
        mStore.bind(7, mShelf, mCards);
        layout();
    }

    private SettleListView createShelf() {
        final SettleListView view =
                (SettleListView)
                        View.inflate(
                                mRoot.getContext(),
                                R.layout.settle_list_start_within_content_horizontal,
                                null);
        view.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        mRoot.addView(view, new FrameLayout.LayoutParams(200, 80));
        return view;
    }

    @Test
    public void aNewKeyWithTheSameNonemptyAdapterRestartsOffsetAndSelection() {
        moveToSecondPage();
        mStore.bind(19, mShelf, mCards);
        layout();
        assertThat(mShelf.getFirstVisiblePosition()).isZero();
        assertThat(card(0).getLeft()).isZero();
        assertThat(mShelf.getSelectedItemPosition()).isEqualTo(-1);
        mStore.bind(7, mShelf, mCards);
        layout();
        assertThat(card(4).getLeft()).isEqualTo(-17);
        assertThat(mShelf.getSelectedItemPosition()).isEqualTo(5);
    }

    @Test
    public void focusMemoryIsScopedToTheCardAndWaitsForRealShelfEntry() {
        moveToSecondPage();
        assertThat(card(5).findViewById(BUTTON).requestFocus()).isTrue();
        assertThat(mOther.requestFocus()).isTrue();
        final StableLayoutManagerState state = host().sceneLayout().mState.captureShelfState();
        assertThat(state.focus()).isNotNull();
        assertThat(state.focus().getId()).isEqualTo(5L);
        assertThat(state.descendantId()).isEqualTo(BUTTON);
        mStore.bind(9, mShelf, new Cards(true));
        layout();
        mCards.mShift = 1;
        mStore.bind(7, mShelf, mCards);
        layout();
        assertThat(mRoot.findFocus()).isSameAs(mOther);
        assertThat(card(5).getLeft()).isEqualTo(-17);
        mShelf.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
        assertThat(mShelf.requestFocus(View.FOCUS_FORWARD)).isTrue();
        assertThat(mShelf.findFocus()).isSameAs(card(6).findViewById(BUTTON));
        assertThat(mOther.requestFocus()).isTrue();
        mShelf.setFocusableInTouchMode(true);
        mShelf.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        assertThat(card(6).findViewById(BUTTON).requestFocus()).isFalse();
        assertThat(mShelf.requestFocus(View.FOCUS_FORWARD)).isTrue();
        assertThat(mShelf.findFocus()).isSameAs(mShelf);
    }

    @Test
    public void detachingTheHolderCapturesRowsBeforeTheManagerReleasesThem() {
        moveToSecondPage();
        assertThat(card(5).findViewById(BUTTON).requestFocus()).isTrue();
        assertThat(mOther.requestFocus()).isTrue();
        mRoot.removeView(mShelf);
        mShelf = createShelf();
        mStore.bind(7, mShelf, mCards);
        layout();
        assertThat(card(4).getLeft()).isEqualTo(-17);
        assertThat(mShelf.getSelectedItemPosition()).isEqualTo(5);
        assertThat(mRoot.findFocus()).isSameAs(mOther);
        assertThat(mShelf.requestFocus(View.FOCUS_FORWARD)).isTrue();
        assertThat(mRoot.findFocus()).isSameAs(card(5).findViewById(BUTTON));
    }

    @Test
    public void rememberedPositionalFocusMovesWithAnInsertionWhileAnotherViewHasFocus() {
        final Cards positional = new Cards(false);
        mStore.bind(11, mShelf, positional);
        layout();
        moveToSecondPage();
        assertThat(card(5).findViewById(BUTTON).requestFocus()).isTrue();
        assertThat(mOther.requestFocus()).isTrue();
        positional.mShift = 1;
        positional.notifyItemRangeInserted(0, 1);
        layout();
        assertThat(mRoot.findFocus()).isSameAs(mOther);
        assertThat(mShelf.requestFocus(View.FOCUS_FORWARD)).isTrue();
        assertThat(mRoot.findFocus()).isSameAs(card(6).findViewById(BUTTON));
    }

    @Test
    public void unstableCardsRetainTheirPositionalAnchorAndSelection() {
        final Cards positional = new Cards(false);
        mStore.bind(11, mShelf, positional);
        layout();
        moveToSecondPage();
        mStore.bind(12, mShelf, new Cards(false));
        layout();
        host().scrollForInput(-200);
        mStore.bind(11, mShelf, positional);
        layout();
        assertThat(card(4).getLeft()).isEqualTo(-17);
        assertThat(mShelf.getSelectedItemPosition()).isEqualTo(5);
    }

    @Test
    public void pendingEmptyRestorationCanBeCapturedAndRestoredAgain() {
        moveToSecondPage();
        assertThat(card(5).findViewById(BUTTON).requestFocus()).isTrue();
        mOther.requestFocus();
        final Cards empty = new Cards(true);
        empty.mSize = 0;
        mStore.bind(7, mShelf, empty);
        layout();
        final StableLayoutManagerState pending = host().sceneLayout().mState.captureShelfState();
        assertThat(pending).as("snapshot while the shelf is empty").isNotNull();
        assertThat(pending.anchor()).as("pending leading card").isNotNull();
        assertThat(pending.anchor().getId()).isEqualTo(4L);
        assertThat(pending.focus()).as("remembered card while the shelf is empty").isNotNull();
        assertThat(pending.focus().getId()).isEqualTo(5L);
        mStore.bind(21, mShelf, new Cards(true));
        layout();
        mStore.bind(7, mShelf, empty);
        layout();
        empty.mSize = 30;
        empty.mShift = 2;
        empty.notifyDataSetChanged();
        layout();
        assertThat(card(6).getLeft()).isEqualTo(-17);
        assertThat(mShelf.getSelectedItemPosition()).isEqualTo(7);
        assertThat(mRoot.findFocus()).isSameAs(mOther);
    }

    @Test
    public void temporarilyClearingALiveAdapterPreservesTheShelfUntilRowsReturn() {
        moveToSecondPage();
        assertThat(card(5).findViewById(BUTTON).requestFocus()).isTrue();
        assertThat(mOther.requestFocus()).isTrue();
        mCards.mSize = 0;
        mCards.notifyDataSetChanged();
        layout();
        final StableLayoutManagerState pending = host().sceneLayout().mState.captureShelfState();
        assertThat(pending.anchor()).as("leading card after empty refresh").isNotNull();
        assertThat(pending.focus()).as("remembered card after empty refresh").isNotNull();
        mCards.mSize = 30;
        mCards.mShift = 2;
        mCards.notifyDataSetChanged();
        layout();
        assertThat(card(6).getLeft()).isEqualTo(-17);
        assertThat(mShelf.getSelectedItemPosition()).isEqualTo(7);
        assertThat(mRoot.findFocus()).isSameAs(mOther);
        assertThat(mShelf.requestFocus(View.FOCUS_FORWARD)).isTrue();
        assertThat(mRoot.findFocus()).isSameAs(card(7).findViewById(BUTTON));
    }

    @Test
    public void ordinaryAdapterReplacementLeavesThePreviousShelfHistoryWithItsStore() {
        moveToSecondPage();
        assertThat(card(5).findViewById(BUTTON).requestFocus()).isTrue();
        assertThat(mOther.requestFocus()).isTrue();
        mShelf.setAdapter(new Cards(true));
        layout();
        host().scrollForInput(-300);
        assertThat(host().mShelfBinding).isNull();
        mStore.bind(7, mShelf, mCards);
        layout();
        assertThat(card(4).getLeft()).isEqualTo(-17);
        assertThat(mShelf.getSelectedItemPosition()).isEqualTo(5);
        assertThat(mShelf.requestFocus(View.FOCUS_FORWARD)).isTrue();
        assertThat(mRoot.findFocus()).isSameAs(card(5).findViewById(BUTTON));
    }

    @Test
    public void ordinaryNullAdapterRetiresTheBindingBeforeSavingTheScreen() {
        moveToSecondPage();
        mShelf.setAdapter(null);
        layout();
        assertThat(host().mShelfBinding).isNull();
        mStore.bind(7, mShelf, mCards);
        layout();
        assertThat(card(4).getLeft()).isEqualTo(-17);
        assertThat(mShelf.getSelectedItemPosition()).isEqualTo(5);
    }

    @Test
    public void storeBindingHonorsPublicOverridesAndAnAdapterInstalledByTheOverride() {
        final RedirectingShelf shelf = new RedirectingShelf(mRoot.getContext());
        mRoot.addView(shelf, new FrameLayout.LayoutParams(200, 80));
        mStore.bind(13, shelf, mCards);
        assertThat(shelf.mInstalls).isEqualTo(1);
        assertThat(shelf.getAdapter()).isSameAs(mCards);
        final Cards ordinary = new Cards(true);
        shelf.mRedirect = ordinary;
        mStore.bind(17, shelf, new Cards(true));
        assertThat(shelf.mInstalls).isEqualTo(3);
        assertThat(shelf.getAdapter()).isSameAs(ordinary);
        final AbstractAdapterView<?, ?> host = shelf;
        assertThat(host.mShelfBinding).isNull();
    }

    @Test
    public void changingCardIdentitySupportUsesTheSavedPositionWhenMatchingIdsAreUnavailable() {
        moveToSecondPage();
        assertThat(card(5).findViewById(BUTTON).requestFocus()).isTrue();
        assertThat(mOther.requestFocus()).isTrue();
        mStore.bind(7, mShelf, new Cards(false));
        layout();
        assertThat(mShelf.requestFocus(View.FOCUS_FORWARD)).isTrue();
        assertThat(mRoot.findFocus()).isSameAs(card(5).findViewById(BUTTON));
        assertThat(mOther.requestFocus()).isTrue();
        mStore.bind(7, mShelf, new Cards(true));
        layout();
        assertThat(mShelf.requestFocus(View.FOCUS_FORWARD)).isTrue();
        assertThat(mRoot.findFocus()).isSameAs(card(5).findViewById(BUTTON));
    }

    @Test
    public void losingTheRememberedButtonFallsBackWithinTheSameCard() {
        moveToSecondPage();
        card(5).findViewById(BUTTON).requestFocus();
        mOther.requestFocus();
        mStore.bind(9, mShelf, new Cards(true));
        layout();
        mCards.mSecondary = false;
        mStore.bind(7, mShelf, mCards);
        layout();
        assertThat(mShelf.requestFocus(View.FOCUS_DOWN)).isTrue();
        assertThat(mShelf.getPositionForView(mShelf.findFocus())).isEqualTo(5);
    }

    @Test
    public void aPendingFocusRequestCannotStealFocusAfterAnotherViewIsFocused() {
        moveToSecondPage();
        card(5).findViewById(BUTTON).requestFocus();
        final StableLayoutManagerState state = host().sceneLayout().mState.captureShelfState();
        final Cards loading = new Cards(true);
        loading.mSize = 0;
        mStore.bind(7, mShelf, loading);
        host().restoreShelfState(state, true);
        layout();
        mOther.requestFocus();
        loading.mSize = 30;
        loading.notifyDataSetChanged();
        layout();
        assertThat(mRoot.findFocus()).isSameAs(mOther);
        assertThat(mShelf.requestFocus(View.FOCUS_DOWN)).isTrue();
        assertThat(mRoot.findFocus()).isSameAs(card(5).findViewById(BUTTON));
    }

    private void moveToSecondPage() {
        host().scrollForInput(-417);
        assertThat(card(4).getLeft()).isEqualTo(-17);
        host().sceneLayout().mRequests.selectPosition(5);
    }

    private AbstractAdapterView<BaseAdapter, View> host() {
        return mShelf;
    }

    private View card(final int position) {
        final View item = host().sceneLayout().getViewForPosition(position);
        assertThat(item).as("drawn card at adapter position %d", position).isNotNull();
        return item;
    }

    private void layout() {
        mShelf.measure(
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(80, View.MeasureSpec.EXACTLY));
        mShelf.layout(0, 0, 200, 80);
    }

    private static final class RedirectingShelf extends ListView<BaseAdapter> {
        BaseAdapter mRedirect;
        int mInstalls;

        RedirectingShelf(final Context context) {
            super(context);
        }

        @Override
        public void setAdapter(final BaseAdapter adapter) {
            mInstalls++;
            final BaseAdapter replacement = mRedirect;
            if (replacement != null) {
                mRedirect = null;
                setAdapter(replacement);
            }
            super.setAdapter(adapter);
        }
    }

    private static final class Cards extends IncrementalAdapter {
        final boolean mStable;
        int mSize = 30;
        int mShift;
        boolean mSecondary = true;

        Cards(final boolean stable) {
            mStable = stable;
        }

        @Override
        public int getCount() {
            return mSize + mShift;
        }

        @Override
        public Object getItem(final int position) {
            return getItemId(position);
        }

        @Override
        public boolean hasStableIds() {
            return mStable;
        }

        @Override
        public long getItemId(final int position) {
            return position - mShift;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final Context context = parent.getContext();
            final LinearLayout tile = new LinearLayout(context);
            tile.setLayoutParams(new ViewGroup.LayoutParams(100, 80));
            tile.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            final View first = new View(context);
            first.setFocusableInTouchMode(true);
            tile.addView(first, new LinearLayout.LayoutParams(40, 60));
            if (mSecondary) {
                final View button = new View(context);
                button.setId(BUTTON);
                button.setFocusableInTouchMode(true);
                tile.addView(button, new LinearLayout.LayoutParams(40, 60));
            }
            return tile;
        }
    }
}
