// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Looper;
import android.util.SparseArray;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import mobi.parchment.widget.adapterview.OnTileExposureListener;
import mobi.parchment.widget.adapterview.TileExposure;
import mobi.parchment.widget.adapterview.TileExposureSubscription;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.RecyclerTileExposure;
import mobi.parchment.widget.adapterview.gridpatternview.SectionDecoration;
import mobi.parchment.widget.adapterview.gridpatternview.SectionDrawBounds;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayoutLookup;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class SectionDecorationTest {
    private static final int LEFT = 9, TOP = 7;
    private final Activity mActivity = Robolectric.buildActivity(Activity.class).setup().get();
    private final FrameLayout mRoot = new FrameLayout(mActivity);
    private final RecyclerView mHost = new RecyclerView(mActivity);
    private final Treatment mTreatment = new Treatment();
    private final Cards mCards = new Cards();
    private final Cards mFollowing = new Cards();
    private PatternLayoutManager mLayout;

    @Test
    public void verticalPixelsIncludeAnEmptyLaneAndExcludePaddingAndTheSectionGap() {
        verifyPixels(true);
    }

    @Test
    public void horizontalPixelsIncludeAnEmptyLaneAndExcludePaddingAndTheSectionGap() {
        verifyPixels(false);
    }

    @Test
    public void verticalTileExposureSubtractsThePinnedHeadingFromBodyArea() {
        verifyPinnedExposure(true);
    }

    @Test
    public void horizontalTileExposureSubtractsThePinnedHeadingFromBodyArea() {
        verifyPinnedExposure(false);
    }

    private void verifyPinnedExposure(final boolean vertical) {
        mount(vertical, true);
        final Object info = ReflectionHelpers.getField(mHost, "mAttachInfo");
        ReflectionHelpers.setField(info, "mWindowVisibility", View.VISIBLE);
        ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
        mHost.scrollBy(vertical ? 0 : 16, vertical ? 16 : 0);
        final View heading = mLayout.findViewByPosition(0);
        final View body = mLayout.findViewByPosition(1);
        final ExposureEvents events = new ExposureEvents();
        final TileExposureSubscription watch = RecyclerTileExposure.observe(mHost, 0, 0, events);
        ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
        final TileExposure bodyEvent = events.mTiles.get(1);
        assertThat(bodyEvent).isNotNull();
        final int edge = vertical ? heading.getBottom() : heading.getRight();
        final int tileStart = vertical ? body.getTop() : body.getLeft();
        final int tileEnd = vertical ? body.getBottom() : body.getRight();
        final int size = vertical ? body.getHeight() : body.getWidth();
        assertThat(edge).isGreaterThan(tileStart).isLessThan(tileEnd);
        assertThat(vertical ? bodyEvent.getVisibleBounds().top : bodyEvent.getVisibleBounds().left)
                .isEqualTo(edge);
        assertThat(bodyEvent.getVisibleFraction()).isEqualTo((double) (tileEnd - edge) / size);
        assertThat(events.mTiles.get(0).getVisibleFraction()).isEqualTo(1d);
        watch.close();
    }

    private static final class ExposureEvents implements OnTileExposureListener {
        private final SparseArray<TileExposure> mTiles = new SparseArray<>();

        @Override
        public void onTileEntered(final TileExposure tile) {
            mTiles.put(tile.getPosition(), tile);
        }

        @Override
        public void onTileExited(final TileExposure tile) {
            mTiles.remove(tile.getPosition());
        }
    }

    private void verifyPixels(final boolean vertical) {
        mount(vertical, true);
        Bitmap frame = draw(mHost);
        assertThat(pixel(frame, vertical, 0, 0)).isEqualTo(Color.YELLOW);
        assertThat(pixel(frame, vertical, 32, 16)).isEqualTo(Color.RED);
        assertThat(pixel(frame, vertical, 100, 100)).isEqualTo(Color.GREEN);
        assertThat(pixel(frame, vertical, 170, 16)).isEqualTo(Color.BLUE);
        assertThat(pixel(frame, vertical, 190, 16)).isEqualTo(Color.BLACK);
        assertThat(frame.getPixel(0, 0)).isEqualTo(Color.BLACK);
        assertThat(pixel(frame, vertical, 36, 9)).isEqualTo(Color.CYAN);
        assertThat(pixel(frame, vertical, 10, 9)).isEqualTo(Color.YELLOW);
        assertThat(mTreatment.mBackgrounds).hasSize(1);
        final SectionDrawBounds before = mTreatment.mBackgrounds.get(0);
        assertThat(mTreatment.mOverlays).containsExactly(before);
        assertThat(before.getFirstPosition()).isZero();
        assertThat(before.getItemCount()).isEqualTo(5);
        assertThat(before.isVertical()).isEqualTo(vertical);
        assertThat(before.getSectionStart()).isZero();
        assertThat(before.getSectionEnd()).isEqualTo(188);
        assertThat(before.getViewportStart()).isZero();
        assertThat(before.getLeft()).isEqualTo(LEFT);
        assertThat(before.getTop()).isEqualTo(TOP);
        assertThat(before.getRight()).isEqualTo(LEFT + (vertical ? 126 : 188));
        assertThat(before.getBottom()).isEqualTo(TOP + (vertical ? 188 : 126));

        mTreatment.reset();
        mHost.scrollBy(vertical ? 0 : 72, vertical ? 72 : 0);
        frame = draw(mHost);
        final SectionDrawBounds scrolled = mTreatment.mBackgrounds.get(0);
        assertThat(scrolled.getSectionEnd()).isEqualTo(188);
        assertThat(scrolled.getViewportStart()).isEqualTo(72);
        assertThat(pixel(frame, vertical, 8, 9)).isEqualTo(Color.YELLOW);
        assertThat(pixel(frame, vertical, 30, 9)).isEqualTo(Color.CYAN);
        assertThat(pixel(frame, vertical, 118, 9)).isEqualTo(Color.BLACK);
        assertThat(before.getViewportStart()).isZero();
    }

    @Test
    public void flowingHeaderFooterAndPaintTrackEditsAndBreadth() {
        mount(true, false);
        final View heading = mLayout.findViewByPosition(0);
        assertThat(heading.getHeight()).isEqualTo(20);
        final View footer = mLayout.findViewByPosition(4);
        assertThat(footer.getTop()).isEqualTo(TOP + 158);
        assertThat(footer.getHeight()).isEqualTo(30);
        assertThat(heading.createAccessibilityNodeInfo().isHeading()).isTrue();
        assertThat(footer.createAccessibilityNodeInfo().isHeading()).isFalse();
        assertThat(footer.requestFocus()).isTrue();
        mCards.mCount++;
        mCards.notifyItemInserted(4);
        size(mHost, 146, 240);
        assertThat(mLayout.findViewByPosition(5)).isSameAs(footer);
        assertThat(footer.getTop()).isEqualTo(TOP + 158);
        assertThat(footer.hasFocus()).isTrue();
        mCards.mCount++;
        mCards.notifyItemInserted(5);
        size(mHost, 166, 360);
        assertThat(mLayout.findViewByPosition(6)).isSameAs(footer);
        assertThat(footer.getWidth()).isEqualTo(146);
        assertThat(footer.getTop()).isEqualTo(TOP + 254);
        mTreatment.reset();
        draw(mHost);
        assertThat(mTreatment.mBackgrounds.get(0).getSectionEnd()).isEqualTo(284);
        assertThat(mTreatment.mBackgrounds.get(0).getItemCount()).isEqualTo(7);
    }

    @Test
    public void onlyTheManagersOwnDecorationMovesWithTheManager() {
        final RecyclerView.ItemDecoration app = new Edges();
        mHost.addItemDecoration(app);
        mount(true, false);
        assertThat(mHost.getItemDecorationCount()).isEqualTo(2);
        draw(mHost);
        assertThat(mTreatment.mBackgrounds).hasSize(1);
        mHost.setLayoutManager(null);
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertThat(mHost.getItemDecorationCount()).isOne();
        assertThat(mHost.getItemDecorationAt(0)).isSameAs(app);
        final RecyclerView other = new RecyclerView(mActivity);
        mRoot.addView(other);
        other.setAdapter(new ConcatAdapter(mCards, mFollowing));
        other.setLayoutManager(mLayout);
        size(other, 146, 240);
        mTreatment.reset();
        draw(other);
        assertThat(mTreatment.mBackgrounds).hasSize(1);
        assertThat(other.getItemDecorationCount()).isOne();
        mRoot.removeView(other);
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertThat(other.getItemDecorationCount()).isZero();
        mRoot.addView(other);
        size(other, 146, 240);
        assertThat(other.getItemDecorationCount()).isOne();
        mTreatment.reset();
        draw(other);
        assertThat(mTreatment.mBackgrounds).hasSize(1);
    }

    @Test
    public void detachingDuringTheBackgroundPassRetiresTheSnapshotBeforeOverlays() {
        mount(true, false);
        final Edges app = new Edges();
        mHost.addItemDecoration(app);
        mTreatment.mDuringBackground = new Detach(mHost);
        draw(mHost);
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertThat(mTreatment.mBackgrounds).hasSize(1);
        assertThat(mTreatment.mOverlays).isEmpty();
        assertThat(mHost.getItemDecorationCount()).isOne();
        assertThat(mHost.getItemDecorationAt(0)).isSameAs(app);
        mHost.setLayoutManager(mLayout);
        size(mHost, 146, 240);
        mTreatment.reset();
        draw(mHost);
        assertThat(mTreatment.mBackgrounds).hasSize(1);
        assertThat(mTreatment.mOverlays).hasSize(1);
    }

    @Test
    public void anApplicationBackgroundCanRemoveTheManagerBeforeSectionDrawing() {
        verifyAppDetach(false);
    }

    @Test
    public void anApplicationOverlayCanRemoveTheManagerBeforeSectionDrawing() {
        verifyAppDetach(true);
    }

    private void verifyAppDetach(final boolean overlay) {
        final AppDetach app = new AppDetach(overlay);
        mHost.addItemDecoration(app);
        mount(true, false);
        app.mArmed = true;
        draw(mHost);
        assertThat(mHost.getLayoutManager()).isNull();
        assertThat(mTreatment.mOverlays).isEmpty();
        assertThat(mTreatment.mBackgrounds.size()).isEqualTo(overlay ? 1 : 0);
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertThat(mHost.getItemDecorationCount()).isOne();
        assertThat(mHost.getItemDecorationAt(0)).isSameAs(app);
    }

    @Test
    public void reattachingBeforeTheLoopReturnsKeepsExactlyOneSectionDecoration() {
        mount(true, false);
        mHost.setLayoutManager(null);
        mHost.setLayoutManager(mLayout);
        size(mHost, 146, 240);
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();
        mTreatment.reset();
        draw(mHost);
        assertThat(mHost.getItemDecorationCount()).isOne();
        assertThat(mTreatment.mBackgrounds).hasSize(1);
        assertThat(mTreatment.mOverlays).hasSize(1);
    }

    private static final class AppDetach extends RecyclerView.ItemDecoration {
        private final boolean mOverlay;
        private boolean mArmed;

        AppDetach(final boolean overlay) {
            mOverlay = overlay;
        }

        @Override
        public void onDraw(
                final Canvas canvas, final RecyclerView host, final RecyclerView.State state) {
            if (!mOverlay) detach(host);
        }

        @Override
        public void onDrawOver(
                final Canvas canvas, final RecyclerView host, final RecyclerView.State state) {
            if (mOverlay) detach(host);
        }

        private void detach(final RecyclerView host) {
            if (mArmed) {
                mArmed = false;
                host.setLayoutManager(null);
            }
        }
    }

    private static final class Detach implements Runnable {
        final RecyclerView mHost;

        Detach(final RecyclerView host) {
            mHost = host;
        }

        @Override
        public void run() {
            mHost.setLayoutManager(null);
        }
    }

    @Test
    public void jumpingAcrossThousandsOfChaptersPaintsOnlyTheVisibleLongRange() {
        mount(true, false);
        final List<Cards> chapters = new ArrayList<>();
        final List<RecyclerView.Adapter<? extends RecyclerView.ViewHolder>> adapters =
                new ArrayList<>();
        for (int index = 0; index < 2048; index++) {
            final Cards child = new Cards();
            child.mCount = 20_000;
            chapters.add(child);
            adapters.add(child);
        }
        final ConcatAdapter.Config stable =
                new ConcatAdapter.Config.Builder()
                        .setStableIdMode(ConcatAdapter.Config.StableIdMode.ISOLATED_STABLE_IDS)
                        .build();
        mHost.setAdapter(new ConcatAdapter(stable, adapters));
        mLayout.setSectionLayoutLookup(
                new AllSections(SectionLayout.rows().withDecoration(mTreatment)));
        final int first = 2047 * 20_000;
        mHost.scrollToPosition(first + 4);
        size(mHost, 146, 240);
        mTreatment.reset();
        draw(mHost);
        assertThat(mTreatment.mBackgrounds).hasSize(1);
        final SectionDrawBounds bounds = mTreatment.mBackgrounds.get(0);
        assertThat(bounds.getFirstPosition()).isEqualTo(first);
        assertThat(bounds.getSectionStart()).isEqualTo(132L * first);
        assertThat(bounds.getViewportStart()).isEqualTo(132L * (first + 4));
        int binds = 0;
        for (final Cards chapter : chapters) binds += chapter.mBinds;
        assertThat(binds).isLessThanOrEqualTo(4);
    }

    private static final class AllSections implements SectionLayoutLookup<RecyclerView.Adapter<?>> {
        final SectionLayout mLayout;

        AllSections(final SectionLayout layout) {
            mLayout = layout;
        }

        @Override
        public SectionLayout layoutFor(final RecyclerView.Adapter<?> child) {
            return mLayout;
        }
    }

    private static final class Edges extends RecyclerView.ItemDecoration {}

    private void mount(final boolean vertical, final boolean pinned) {
        org.robolectric.Shadows.shadowOf(
                        (android.view.accessibility.AccessibilityManager)
                                mActivity.getSystemService(Activity.ACCESSIBILITY_SERVICE))
                .setEnabled(true);
        final GridPatternGroupDefinition group =
                new GridPatternGroupDefinition(
                        vertical,
                        Collections.singletonList(new GridPatternItemDefinition(0, 0, 1, 1)));
        mLayout =
                new PatternLayoutManager(
                        vertical ? RecyclerView.VERTICAL : RecyclerView.HORIZONTAL,
                        6,
                        1f,
                        Collections.singletonList(group));
        final SectionLayout grid = SectionLayout.grid(2).withFooter(30).withDecoration(mTreatment);
        mLayout.setSectionLayoutLookup(
                new Lookup(mCards, pinned ? grid.withPinnedHeader(20) : grid.withHeader(20)));
        mActivity.setContentView(mRoot);
        final int width = vertical ? 146 : 240;
        final int height = vertical ? 240 : 146;
        mRoot.addView(mHost, new FrameLayout.LayoutParams(width, height));
        mHost.setBackgroundColor(Color.BLACK);
        mHost.setPadding(LEFT, TOP, 11, 13);
        mHost.setItemAnimator(null);
        mHost.setLayoutManager(mLayout);
        mHost.setAdapter(new ConcatAdapter(mCards, mFollowing));
        size(mHost, width, height);
    }

    private static Bitmap draw(final View view) {
        final Bitmap bitmap =
                Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(bitmap));
        return bitmap;
    }

    private static int pixel(
            final Bitmap frame, final boolean vertical, final int along, final int across) {
        return frame.getPixel(
                LEFT + (vertical ? across : along), TOP + (vertical ? along : across));
    }

    private static void size(final View view, final int width, final int height) {
        view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
    }

    private static final class Lookup implements SectionLayoutLookup<RecyclerView.Adapter<?>> {
        final Cards mOwner;
        final SectionLayout mLayout;

        Lookup(final Cards owner, final SectionLayout layout) {
            mOwner = owner;
            mLayout = layout;
        }

        @Override
        public SectionLayout layoutFor(final RecyclerView.Adapter<?> child) {
            return child == mOwner ? mLayout : SectionLayout.rows();
        }
    }

    private static final class Treatment implements SectionDecoration {
        final List<SectionDrawBounds> mBackgrounds = new ArrayList<>();
        final List<SectionDrawBounds> mOverlays = new ArrayList<>();
        final Paint mPaint = new Paint();
        Runnable mDuringBackground;

        void reset() {
            mBackgrounds.clear();
            mOverlays.clear();
        }

        @Override
        public void drawBackground(final Canvas canvas, final SectionDrawBounds bounds) {
            mBackgrounds.add(bounds);
            if (mDuringBackground != null) {
                final Runnable change = mDuringBackground;
                mDuringBackground = null;
                change.run();
            }
            canvas.drawColor(Color.GREEN);
            canvas.translate(500, 500);
        }

        @Override
        public void drawOverlay(final Canvas canvas, final SectionDrawBounds bounds) {
            mOverlays.add(bounds);
            mPaint.setColor(Color.CYAN);
            if (bounds.isVertical())
                canvas.drawRect(
                        bounds.getLeft() + 8,
                        bounds.getTop(),
                        bounds.getLeft() + 12,
                        bounds.getBottom(),
                        mPaint);
            else
                canvas.drawRect(
                        bounds.getLeft(),
                        bounds.getTop() + 8,
                        bounds.getRight(),
                        bounds.getTop() + 12,
                        mPaint);
        }
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        Holder(final View view) {
            super(view);
        }
    }

    private static final class Cards extends RecyclerView.Adapter<Holder> {
        int mCount = 5;
        int mBinds;

        Cards() {
            setHasStableIds(true);
        }

        @Override
        public int getItemCount() {
            return mCount;
        }

        @Override
        public long getItemId(final int position) {
            return position == mCount - 1 ? Long.MAX_VALUE : position;
        }

        @Override
        public int getItemViewType(final int pos) {
            return pos == 0 ? 1 : pos == mCount - 1 ? 2 : 0;
        }

        @Override
        public Holder onCreateViewHolder(final ViewGroup parent, final int type) {
            final View view = new View(parent.getContext());
            view.setFocusableInTouchMode(true);
            view.setBackgroundColor(type == 1 ? Color.YELLOW : type == 2 ? Color.BLUE : Color.RED);
            return new Holder(view);
        }

        @Override
        public void onBindViewHolder(final Holder holder, final int position) {
            mBinds++;
        }
    }
}
