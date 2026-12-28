// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.DefaultItemAnimator;
import androidx.recyclerview.widget.RecyclerView;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayoutLookup;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class PredictiveItemAnimationsTest {
    private static final int GRID_WIDTH = 200;
    private static final int GRID_HEIGHT = 200;
    private static final int LIST_WIDTH = 100;
    private static final int LIST_HEIGHT = 300;
    private static final int INITIAL_COUNT = 12;

    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mActivity =
                Robolectric.buildActivity(Activity.class)
                        .setup()
                        .visible()
                        .windowFocusChanged(true)
                        .get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @Test
    public void
            notifyItemRemoved_withDefaultItemAnimator_animatesEnteringTileFromPreLayoutBounds() {
        final Mounted mounted = mountTwoColumnGrid(INITIAL_COUNT);
        assertThat(mounted.mLayout.supportsPredictiveItemAnimations()).isTrue();
        final long removedId = mounted.mAdapter.idAt(0);
        final long enteringId = mounted.mAdapter.idAt(4);
        final long shiftedId = mounted.mAdapter.idAt(1);
        mounted.mAnimator.clear();

        mounted.mAdapter.removeAt(0);
        layout(mounted.mHost, GRID_WIDTH, GRID_HEIGHT);

        final AnimationRecord entering = mounted.mAnimator.findRecord(enteringId);
        assertThat(entering).isNotNull();
        assertThat(entering.mKind).isEqualTo(AnimationKind.APPEARANCE);
        assertThat(entering.mHasPre).isTrue();
        assertThat(entering.mPreLeft).isEqualTo(0);
        assertThat(entering.mPreTop).isEqualTo(200);
        assertThat(entering.mPostLeft).isEqualTo(100);
        assertThat(entering.mPostTop).isEqualTo(100);

        final AnimationRecord shifted = mounted.mAnimator.findRecord(shiftedId);
        assertThat(shifted).isNotNull();
        assertThat(shifted.mKind).isEqualTo(AnimationKind.PERSISTENCE);
        assertThat(shifted.mPreLeft).isEqualTo(100);
        assertThat(shifted.mPreTop).isEqualTo(0);
        assertThat(shifted.mPostLeft).isEqualTo(0);
        assertThat(shifted.mPostTop).isEqualTo(0);

        final AnimationRecord removed = mounted.mAnimator.findRecord(removedId);
        assertThat(removed).isNotNull();
        assertThat(removed.mKind).isEqualTo(AnimationKind.DISAPPEARANCE);

        finishAnimations(mounted.mHost, GRID_WIDTH, GRID_HEIGHT);
        assertVisibleTileIds(mounted, 0, 4);
    }

    @Test
    public void
            notifyItemInserted_withDefaultItemAnimator_laysOutPushedOffscreenDisappearingTiles() {
        final Mounted mounted = mountTwoColumnGrid(INITIAL_COUNT);
        assertThat(mounted.mLayout.supportsPredictiveItemAnimations()).isTrue();
        final long pushedTwoId = mounted.mAdapter.idAt(2);
        final long pushedThreeId = mounted.mAdapter.idAt(3);
        mounted.mAnimator.clear();

        mounted.mAdapter.insertTwoAt(1, 900L, 901L);
        layout(mounted.mHost, GRID_WIDTH, GRID_HEIGHT);

        final AnimationRecord pushedTwo = mounted.mAnimator.findRecord(pushedTwoId);
        assertThat(pushedTwo).isNotNull();
        assertThat(pushedTwo.mKind).isEqualTo(AnimationKind.DISAPPEARANCE);
        assertThat(pushedTwo.mHasPost).isTrue();
        assertThat(pushedTwo.mPreLeft).isEqualTo(0);
        assertThat(pushedTwo.mPreTop).isEqualTo(100);
        assertThat(pushedTwo.mPostLeft).isEqualTo(0);
        assertThat(pushedTwo.mPostTop).isEqualTo(200);

        final AnimationRecord pushedThree = mounted.mAnimator.findRecord(pushedThreeId);
        assertThat(pushedThree).isNotNull();
        assertThat(pushedThree.mKind).isEqualTo(AnimationKind.DISAPPEARANCE);
        assertThat(pushedThree.mHasPost).isTrue();
        assertThat(pushedThree.mPreLeft).isEqualTo(100);
        assertThat(pushedThree.mPreTop).isEqualTo(100);
        assertThat(pushedThree.mPostLeft).isEqualTo(100);
        assertThat(pushedThree.mPostTop).isEqualTo(200);

        final AnimationRecord addedFirst = mounted.mAnimator.findRecord(900L);
        assertThat(addedFirst).isNotNull();
        assertThat(addedFirst.mKind).isEqualTo(AnimationKind.APPEARANCE);
        assertThat(addedFirst.mHasPre).isFalse();

        finishAnimations(mounted.mHost, GRID_WIDTH, GRID_HEIGHT);
        assertVisibleTileIds(mounted, 0, 4);
    }

    @Test
    public void notifyItemMoved_withDefaultItemAnimator_animatesMovedAndPushedOffscreenTiles() {
        final Mounted mounted = mountSingleColumnList(INITIAL_COUNT);
        assertThat(mounted.mLayout.supportsPredictiveItemAnimations()).isTrue();
        final long movedUpId = mounted.mAdapter.idAt(2);
        final long shiftedDownId = mounted.mAdapter.idAt(1);
        mounted.mAnimator.clear();

        mounted.mAdapter.moveItem(2, 1);
        layout(mounted.mHost, LIST_WIDTH, LIST_HEIGHT);

        final AnimationRecord movedUp = mounted.mAnimator.findRecord(movedUpId);
        assertThat(movedUp).isNotNull();
        assertThat(movedUp.mKind).isEqualTo(AnimationKind.PERSISTENCE);
        assertThat(movedUp.mPreTop).isEqualTo(200);
        assertThat(movedUp.mPostTop).isEqualTo(100);

        final AnimationRecord shiftedDown = mounted.mAnimator.findRecord(shiftedDownId);
        assertThat(shiftedDown).isNotNull();
        assertThat(shiftedDown.mKind).isEqualTo(AnimationKind.PERSISTENCE);
        assertThat(shiftedDown.mPreTop).isEqualTo(100);
        assertThat(shiftedDown.mPostTop).isEqualTo(200);

        finishAnimations(mounted.mHost, LIST_WIDTH, LIST_HEIGHT);

        final long pushedOffscreenId = mounted.mAdapter.idAt(2);
        mounted.mAnimator.clear();
        mounted.mAdapter.moveItem(5, 1);
        layout(mounted.mHost, LIST_WIDTH, LIST_HEIGHT);

        final AnimationRecord pushed = mounted.mAnimator.findRecord(pushedOffscreenId);
        assertThat(pushed).isNotNull();
        assertThat(pushed.mKind).isEqualTo(AnimationKind.DISAPPEARANCE);
        assertThat(pushed.mHasPost).isTrue();
        assertThat(pushed.mPreTop).isEqualTo(200);
        assertThat(pushed.mPostTop).isEqualTo(300);

        finishAnimations(mounted.mHost, LIST_WIDTH, LIST_HEIGHT);
        assertVisibleTileIds(mounted, 0, 3);
    }

    @Test
    public void rapidOverlappingEdits_finishCleanlyWithExactFinalLayoutAndNoOrphanedViews() {
        final Mounted mounted = mountTwoColumnGrid(INITIAL_COUNT);
        assertThat(mounted.mLayout.supportsPredictiveItemAnimations()).isTrue();

        mounted.mAdapter.removeAt(0);
        layout(mounted.mHost, GRID_WIDTH, GRID_HEIGHT);
        assertThat(mounted.mAnimator.isRunning()).isTrue();

        mounted.mAdapter.insertTwoAt(1, 500L, 501L);
        layout(mounted.mHost, GRID_WIDTH, GRID_HEIGHT);

        mounted.mAdapter.moveItem(3, 1);
        layout(mounted.mHost, GRID_WIDTH, GRID_HEIGHT);

        mounted.mAdapter.removeAt(2);
        layout(mounted.mHost, GRID_WIDTH, GRID_HEIGHT);

        finishAnimations(mounted.mHost, GRID_WIDTH, GRID_HEIGHT);
        assertThat(mounted.mAnimator.isRunning()).isFalse();
        assertThat(mounted.mLayout.getChildCount()).isEqualTo(4);
        assertVisibleTileIds(mounted, 0, 4);

        final View tile0 = mounted.mLayout.findViewByPosition(0);
        final View tile1 = mounted.mLayout.findViewByPosition(1);
        final View tile2 = mounted.mLayout.findViewByPosition(2);
        final View tile3 = mounted.mLayout.findViewByPosition(3);
        assertThat(tile0).isNotNull();
        assertThat(tile1).isNotNull();
        assertThat(tile2).isNotNull();
        assertThat(tile3).isNotNull();
        assertThat(tile0.getLeft()).isEqualTo(0);
        assertThat(tile0.getTop()).isEqualTo(0);
        assertThat(tile1.getLeft()).isEqualTo(100);
        assertThat(tile1.getTop()).isEqualTo(0);
        assertThat(tile2.getLeft()).isEqualTo(0);
        assertThat(tile2.getTop()).isEqualTo(100);
        assertThat(tile3.getLeft()).isEqualTo(100);
        assertThat(tile3.getTop()).isEqualTo(100);
    }

    @Test
    public void sectionLayoutLookupAndPendingJump_disablePredictiveAnimationsSafely() {
        final Mounted mounted = mountTwoColumnGrid(INITIAL_COUNT);
        assertThat(mounted.mLayout.supportsPredictiveItemAnimations()).isTrue();

        mounted.mLayout.scrollToPosition(4);
        assertThat(mounted.mLayout.supportsPredictiveItemAnimations()).isFalse();
        layout(mounted.mHost, GRID_WIDTH, GRID_HEIGHT);
        assertThat(mounted.mLayout.supportsPredictiveItemAnimations()).isTrue();

        mounted.mLayout.scrollToPosition(0);
        layout(mounted.mHost, GRID_WIDTH, GRID_HEIGHT);

        mounted.mLayout.setSectionLayoutLookup(new FixedGridLookup(2));
        assertThat(mounted.mLayout.supportsPredictiveItemAnimations()).isFalse();
        layout(mounted.mHost, GRID_WIDTH, GRID_HEIGHT);
        assertThat(mounted.mLayout.supportsPredictiveItemAnimations()).isFalse();

        mounted.mAdapter.removeAt(0);
        layout(mounted.mHost, GRID_WIDTH, GRID_HEIGHT);
        mounted.mAdapter.insertTwoAt(1, 700L, 701L);
        layout(mounted.mHost, GRID_WIDTH, GRID_HEIGHT);
        finishAnimations(mounted.mHost, GRID_WIDTH, GRID_HEIGHT);
        assertVisibleTileIds(mounted, 0, 4);

        mounted.mLayout.setSectionLayoutLookup(null);
        layout(mounted.mHost, GRID_WIDTH, GRID_HEIGHT);
        assertThat(mounted.mLayout.supportsPredictiveItemAnimations()).isTrue();
    }

    @Test
    public void directionFlipDuringAdapterEdit_preservesAnchorWithoutCorruptingLayout() {
        mActivity.getApplicationInfo().flags |=
                android.content.pm.ApplicationInfo.FLAG_SUPPORTS_RTL;
        mRoot.removeAllViews();
        final RecyclerView host = new RecyclerView(mActivity);
        final RecordingDefaultItemAnimator animator = new RecordingDefaultItemAnimator();
        final GridPatternGroupDefinition group =
                new GridPatternGroupDefinition(
                        false,
                        Collections.singletonList(new GridPatternItemDefinition(0, 0, 1, 1)));
        final PatternLayoutManager layoutManager =
                new PatternLayoutManager(
                        RecyclerView.HORIZONTAL, 0, 1f, Collections.singletonList(group));
        final StableTileAdapter adapter = new StableTileAdapter(INITIAL_COUNT);
        host.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        host.setItemAnimator(animator);
        host.setLayoutManager(layoutManager);
        host.setAdapter(adapter);
        mRoot.addView(host, new FrameLayout.LayoutParams(LIST_HEIGHT, LIST_WIDTH));
        layout(host, LIST_HEIGHT, LIST_WIDTH);

        layoutManager.scrollToPositionWithOffset(4, -20);
        layout(host, LIST_HEIGHT, LIST_WIDTH);
        assertThat(layoutManager.findViewByPosition(4).getLeft()).isEqualTo(-20);
        assertThat(layoutManager.supportsPredictiveItemAnimations()).isTrue();

        layoutManager.setUseLogicalDirection(true);
        assertThat(layoutManager.supportsPredictiveItemAnimations()).isFalse();
        adapter.removeAt(0);
        layout(host, LIST_HEIGHT, LIST_WIDTH);
        finishAnimations(host, LIST_HEIGHT, LIST_WIDTH);

        // Position 4 shifted to position 3 after removal of 0 and mirrored to RTL right edge.
        final View anchored = layoutManager.findViewByPosition(3);
        assertThat(anchored).isNotNull();
        assertThat(anchored.getRight()).isEqualTo(LIST_HEIGHT + 20);
        assertThat(layoutManager.supportsPredictiveItemAnimations()).isTrue();
    }

    private Mounted mountTwoColumnGrid(final int count) {
        final List<GridPatternItemDefinition> items = new ArrayList<>();
        items.add(new GridPatternItemDefinition(0, 0, 1, 1));
        items.add(new GridPatternItemDefinition(0, 1, 1, 1));
        final GridPatternGroupDefinition group = new GridPatternGroupDefinition(true, items);
        return mount(group, count, GRID_WIDTH, GRID_HEIGHT);
    }

    private Mounted mountSingleColumnList(final int count) {
        final GridPatternGroupDefinition group =
                new GridPatternGroupDefinition(
                        true, Collections.singletonList(new GridPatternItemDefinition(0, 0, 1, 1)));
        return mount(group, count, LIST_WIDTH, LIST_HEIGHT);
    }

    private Mounted mount(
            final GridPatternGroupDefinition group,
            final int count,
            final int width,
            final int height) {
        mRoot.removeAllViews();
        final RecyclerView host = new RecyclerView(mActivity);
        final RecordingDefaultItemAnimator animator = new RecordingDefaultItemAnimator();
        final PatternLayoutManager layout =
                new PatternLayoutManager(
                        RecyclerView.VERTICAL, 0, 1f, Collections.singletonList(group));
        final StableTileAdapter adapter = new StableTileAdapter(count);
        host.setItemAnimator(animator);
        host.setLayoutManager(layout);
        host.setAdapter(adapter);
        mRoot.addView(host, new FrameLayout.LayoutParams(width, height));
        layout(host, width, height);
        return new Mounted(host, layout, adapter, animator);
    }

    private static void layout(final RecyclerView host, final int width, final int height) {
        final int widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY);
        final int heightSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY);
        host.measure(widthSpec, heightSpec);
        host.layout(0, 0, width, height);
    }

    private static void finishAnimations(
            final RecyclerView host, final int width, final int height) {
        final RecyclerView.ItemAnimator animator = host.getItemAnimator();
        if (animator != null) {
            animator.endAnimations();
        }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500));
        layout(host, width, height);
    }

    private static void assertVisibleTileIds(
            final Mounted mounted, final int startPosition, final int count) {
        for (int offset = 0; offset < count; offset++) {
            final int position = startPosition + offset;
            final View tile = mounted.mLayout.findViewByPosition(position);
            assertThat(tile).isNotNull();
            final RecyclerView.ViewHolder holder = mounted.mHost.getChildViewHolder(tile);
            assertThat(holder.getItemId()).isEqualTo(mounted.mAdapter.idAt(position));
        }
    }

    private enum AnimationKind {
        APPEARANCE,
        DISAPPEARANCE,
        PERSISTENCE
    }

    private static final class Mounted {
        private final RecyclerView mHost;
        private final PatternLayoutManager mLayout;
        private final StableTileAdapter mAdapter;
        private final RecordingDefaultItemAnimator mAnimator;

        private Mounted(
                final RecyclerView host,
                final PatternLayoutManager layout,
                final StableTileAdapter adapter,
                final RecordingDefaultItemAnimator animator) {
            mHost = host;
            mLayout = layout;
            mAdapter = adapter;
            mAnimator = animator;
        }
    }

    private static final class AnimationRecord {
        private final long mItemId;
        private final AnimationKind mKind;
        private final boolean mHasPre;
        private final int mPreLeft;
        private final int mPreTop;
        private final boolean mHasPost;
        private final int mPostLeft;
        private final int mPostTop;

        private AnimationRecord(
                final long itemId,
                final AnimationKind kind,
                @Nullable final RecyclerView.ItemAnimator.ItemHolderInfo pre,
                @Nullable final RecyclerView.ItemAnimator.ItemHolderInfo post) {
            mItemId = itemId;
            mKind = kind;
            mHasPre = pre != null;
            mPreLeft = pre != null ? pre.left : 0;
            mPreTop = pre != null ? pre.top : 0;
            mHasPost = post != null;
            mPostLeft = post != null ? post.left : 0;
            mPostTop = post != null ? post.top : 0;
        }
    }

    private static final class RecordingDefaultItemAnimator extends DefaultItemAnimator {
        private final List<AnimationRecord> mRecords = new ArrayList<>();

        private void clear() {
            mRecords.clear();
        }

        private AnimationRecord findRecord(final long itemId) {
            for (int index = mRecords.size() - 1; index >= 0; index--) {
                final AnimationRecord record = mRecords.get(index);
                if (record.mItemId == itemId) {
                    return record;
                }
            }
            return null;
        }

        @Override
        public boolean animateDisappearance(
                @NonNull final RecyclerView.ViewHolder viewHolder,
                @NonNull final ItemHolderInfo preLayoutInfo,
                @Nullable final ItemHolderInfo postLayoutInfo) {
            mRecords.add(
                    new AnimationRecord(
                            viewHolder.getItemId(),
                            AnimationKind.DISAPPEARANCE,
                            preLayoutInfo,
                            postLayoutInfo));
            return super.animateDisappearance(viewHolder, preLayoutInfo, postLayoutInfo);
        }

        @Override
        public boolean animateAppearance(
                @NonNull final RecyclerView.ViewHolder viewHolder,
                @Nullable final ItemHolderInfo preLayoutInfo,
                @NonNull final ItemHolderInfo postLayoutInfo) {
            mRecords.add(
                    new AnimationRecord(
                            viewHolder.getItemId(),
                            AnimationKind.APPEARANCE,
                            preLayoutInfo,
                            postLayoutInfo));
            return super.animateAppearance(viewHolder, preLayoutInfo, postLayoutInfo);
        }

        @Override
        public boolean animatePersistence(
                @NonNull final RecyclerView.ViewHolder viewHolder,
                @NonNull final ItemHolderInfo preInfo,
                @NonNull final ItemHolderInfo postInfo) {
            mRecords.add(
                    new AnimationRecord(
                            viewHolder.getItemId(), AnimationKind.PERSISTENCE, preInfo, postInfo));
            return super.animatePersistence(viewHolder, preInfo, postInfo);
        }
    }

    private static final class FixedGridLookup
            implements SectionLayoutLookup<RecyclerView.Adapter<?>> {
        private final SectionLayout mLayout;

        private FixedGridLookup(final int columns) {
            mLayout = SectionLayout.grid(columns);
        }

        @Override
        public SectionLayout layoutFor(final RecyclerView.Adapter<?> child) {
            return mLayout;
        }
    }

    private static final class TileHolder extends RecyclerView.ViewHolder {
        private TileHolder(final View itemView) {
            super(itemView);
        }
    }

    private static final class StableTileAdapter extends RecyclerView.Adapter<TileHolder> {
        private final List<Long> mIds = new ArrayList<>();

        private StableTileAdapter(final int count) {
            setHasStableIds(true);
            for (int index = 0; index < count; index++) {
                mIds.add(100L + index);
            }
        }

        private long idAt(final int position) {
            return mIds.get(position);
        }

        private void removeAt(final int position) {
            mIds.remove(position);
            notifyItemRemoved(position);
        }

        private void insertTwoAt(final int position, final long firstId, final long secondId) {
            mIds.add(position, secondId);
            mIds.add(position, firstId);
            notifyItemRangeInserted(position, 2);
        }

        private void moveItem(final int fromPosition, final int toPosition) {
            final Long moved = mIds.remove(fromPosition);
            mIds.add(toPosition, moved);
            notifyItemMoved(fromPosition, toPosition);
        }

        @NonNull
        @Override
        public TileHolder onCreateViewHolder(@NonNull final ViewGroup parent, final int viewType) {
            return new TileHolder(new View(parent.getContext()));
        }

        @Override
        public void onBindViewHolder(@NonNull final TileHolder holder, final int position) {}

        @Override
        public int getItemCount() {
            return mIds.size();
        }

        @Override
        public long getItemId(final int position) {
            return mIds.get(position);
        }
    }
}
