// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Adapter;
import android.widget.EdgeEffect;
import androidx.test.core.app.ApplicationProvider;
import java.util.Arrays;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.SectionDecoration;
import mobi.parchment.widget.adapterview.gridpatternview.SectionDrawBounds;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayoutLookup;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class SectionDecorationPaintTest {
    private final Treatment mTreatment = new Treatment();
    private final Rows mAlbum = new Rows(5);
    private final Rows mTail = new Rows(5);
    private final SectionAdapter mSections = new SectionAdapter(8, false);
    private GridPatternView<Adapter> mHost;
    private boolean mVertical;

    @Test
    public void verticalSectionPaintsClippedBoundsAndKeepsFooterControls() {
        checkBands(true);
    }

    @Test
    public void horizontalSectionPaintsClippedBoundsAndKeepsFooterControls() {
        checkBands(false);
    }

    private void checkBands(final boolean vertical) {
        open(
                vertical,
                SectionLayout.grid(2).withDecoration(mTreatment).withFooter(30).withHeader(20),
                false);
        final Bitmap initial = draw();
        assertThat(pixel(initial, 10, 70)).isEqualTo(Color.RED);
        assertThat(pixel(initial, 40, 90)).isEqualTo(Color.GRAY);
        assertThat(pixel(initial, 105, 90)).isEqualTo(Color.BLUE);
        assertThat(pixel(initial, 167, 75)).isEqualTo(Color.GREEN);
        assertThat(pixel(initial, 105, 4)).isEqualTo(Color.YELLOW);
        assertThat(pixel(initial, 190, 75)).isZero();
        assertThat(pixel(initial, -2, 75)).isZero();
        assertThat(pixel(initial, 105, -2)).isZero();
        final SectionDrawBounds bounds = mTreatment.mLast;
        assertThat(bounds.getFirstPosition()).isZero();
        assertThat(bounds.getItemCount()).isEqualTo(5);
        assertThat(bounds.getSectionStart()).isZero();
        assertThat(bounds.getSectionEnd()).isEqualTo(186);
        assertThat(bounds.getViewportStart()).isZero();
        assertThat(bounds.isVertical()).isEqualTo(vertical);
        assertThat(vertical ? bounds.getBottom() : bounds.getRight()).isEqualTo(193);
        assertThat(at(0).createAccessibilityNodeInfo().isHeading()).isTrue();
        final View footer = at(4);
        assertThat(footer.createAccessibilityNodeInfo().isHeading()).isFalse();
        assertThat(footer.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
                .isTrue();
        assertThat(mAlbum.mClicks).isOne();
        mAlbum.notifyItemRangeChanged(4, 1, Color.MAGENTA);
        assertThat(pixel(draw(), 167, 75)).isEqualTo(Color.MAGENTA);
        assertThat(at(4)).isSameAs(footer);
        mTreatment.mColour = Color.CYAN;
        mHost.invalidate();
        assertThat(pixel(draw(), 105, 90)).isEqualTo(Color.CYAN);
        scroll(40);
        assertThat(pixel(draw(), 65, 90)).isEqualTo(Color.CYAN);
        assertThat(mTreatment.mLast.getViewportStart()).isEqualTo(40);
        assertThat(bounds.getViewportStart()).isZero();
        scroll(-40);
        mAlbum.mCount += 2;
        mAlbum.notifyItemRangeInserted(3, 2);
        layout();
        draw();
        assertThat(mTreatment.mLast.getSectionEnd()).isEqualTo(250);
        assertThat(bounds.getSectionEnd()).isEqualTo(186);
    }

    @Test
    public void verticalBackgroundFillsTheAuthoredMosaicHole() {
        checkMosaic(true);
    }

    @Test
    public void horizontalBackgroundFillsTheAuthoredMosaicHole() {
        checkMosaic(false);
    }

    private void checkMosaic(final boolean vertical) {
        mAlbum.mCount = 3;
        final GridPatternGroupDefinition group =
                new GridPatternGroupDefinition(
                        true,
                        Arrays.asList(
                                new GridPatternItemDefinition(0, 0, 1, 1),
                                new GridPatternItemDefinition(0, 0, 1, 1),
                                new GridPatternItemDefinition(
                                        vertical ? 2 : 1, vertical ? 1 : 2, 1, 1)));
        open(vertical, SectionLayout.mosaic(group).withDecoration(mTreatment), false);
        final Bitmap bitmap = draw();
        assertThat(pixel(bitmap, 10, 35)).isEqualTo(Color.GRAY);
        assertThat(pixel(bitmap, 80, 40)).isEqualTo(Color.BLUE);
        assertThat(pixel(bitmap, 130, 90)).isEqualTo(Color.GREEN);
    }

    @Test
    public void activeLeadingEdgePaintsOverTheSectionOverlay() {
        open(true, SectionLayout.grid(2).withDecoration(mTreatment), false);
        assertThat(pixel(draw(), 105, 4)).isEqualTo(Color.YELLOW);
        mHost.setClipToPadding(true);
        mHost.setOverScrollMode(View.OVER_SCROLL_ALWAYS);
        mHost.setEdgeEffectFactory(SectionDecorationPaintTest::leadingEdge);
        ((AbstractAdapterView<?, ?>) mHost).edges().pull(-32, null);
        final Bitmap bitmap = draw();
        assertThat(pixel(bitmap, 105, 4)).isEqualTo(Color.CYAN);
        assertThat(pixel(bitmap, 105, 6)).isEqualTo(Color.YELLOW);
    }

    private static EdgeEffect leadingEdge(final AbstractAdapterView<?, ?> host, final int gravity) {
        assertThat(gravity).isEqualTo(Gravity.TOP);
        return new PaintedEdge(host.getContext());
    }

    private static final class PaintedEdge extends EdgeEffect {
        private final Paint mPaint = new Paint();

        PaintedEdge(final Context context) {
            super(context);
            mPaint.setColor(Color.CYAN);
        }

        @Override
        public boolean isFinished() {
            return false;
        }

        @Override
        public boolean draw(final Canvas canvas) {
            canvas.drawRect(3, 0, 6, 120, mPaint);
            return false;
        }
    }

    @Test
    public void dividerUsesTheLogicalSharedEdgeBetweenPaintPasses() {
        open(
                true,
                SectionLayout.grid(2).withHeader(20).withFooter(30).withDecoration(mTreatment),
                R.layout.supplementary_divider);
        final Bitmap bitmap = draw();
        assertThat(pixel(bitmap, 88, 35)).isEqualTo(Color.MAGENTA);
        assertThat(pixel(bitmap, 86, 35)).isEqualTo(Color.BLUE);
        assertThat(pixel(bitmap, 88, 4)).isEqualTo(Color.YELLOW);
    }

    @Test
    public void overlayLeavesTheTransformedPinnedHeadingFootprintUnpainted() {
        open(
                true,
                SectionLayout.grid(2)
                        .withPinnedHeader(20)
                        .withFooter(30)
                        .withDecoration(mTreatment),
                false);
        scroll(40);
        final View heading = at(0);
        heading.setTranslationY(15);
        final Bitmap bitmap = draw();
        assertThat(pixel(bitmap, 17, 4)).isEqualTo(Color.RED);
        assertThat(pixel(bitmap, 4, 4)).isEqualTo(Color.YELLOW);
        heading.setTranslationY(0);
        heading.setPivotX(0);
        heading.setPivotY(0);
        heading.setRotation(30);
        final Bitmap rotated = draw();
        assertThat(pixel(rotated, 17, 4)).isEqualTo(Color.RED);
        assertThat(pixel(rotated, 38, 4)).isEqualTo(Color.YELLOW);
    }

    @Test
    public void aCircularSeamPaintsEachOccurrenceAtItsCommittedBounds() {
        mAlbum.mCount = 3;
        mTail.mCount = 1;
        final Treatment previous = new Treatment();
        final SectionLayout album = SectionLayout.rows().withHeader(20).withDecoration(mTreatment);
        final SectionLayout tail = SectionLayout.rows().withHeader(240).withDecoration(previous);
        open(true, album, R.layout.sticky_pattern_circular);
        mHost.setSectionLayoutLookup(new Policies(mAlbum, album, tail));
        layout();
        scroll(-16);
        draw();
        assertThat(mTreatment.mLast.getViewportStart()).isEqualTo(-16);
        assertThat(mTreatment.mLast.getTop()).isEqualTo(23);
        assertThat(previous.mLast.getViewportStart()).isEqualTo(516);
        assertThat(previous.mLast.getBottom()).isEqualTo(15);
        scroll(16);
        draw();
        assertThat(mTreatment.mLast.getTop()).isEqualTo(7);
    }

    @Test
    public void overlappingNativeRowsKeepTheirInFlowHeaderExtentAndActions() {
        open(true, SectionLayout.grid(2).withPinnedHeader(20).withFooter(30), true);
        final View heading = at(0);
        assertThat(heading.getHeight()).isEqualTo(20);
        assertThat(at(1).getTop()).isEqualTo(19);
        scroll(5);
        assertThat(heading.getTop()).isEqualTo(2);
        assertThat(heading.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
                .isTrue();
        assertThat(mAlbum.mClicks).isOne();
    }

    @Test
    public void aCallbackCanRetireItsAdapterWithoutInvokingMoreCallbacksFromThatLayout() {
        mAlbum.mCount = 1;
        final ClearingDecoration decoration = new ClearingDecoration();
        final SectionLayout policy = SectionLayout.rows().withHeader(20).withDecoration(decoration);
        open(true, policy, false);
        mHost.setSectionLayoutLookup(new Policies(mAlbum, policy, policy));
        layout();
        decoration.mHost = mHost;
        draw();
        assertThat(decoration.mBackgrounds).isOne();
        assertThat(decoration.mOverlays).isZero();
        assertThat(mHost.getAdapter()).isNull();
    }

    @Test
    public void repaintingADistantSectionReusesItsBoundsWithoutBindingRows() {
        mAlbum.mCount = 100000000;
        open(true, SectionLayout.rows().withDecoration(mTreatment), false);
        final AbstractAdapterView<?, ?> host = mHost;
        host.onRestoreInstanceState(
                new LayoutManagerState<>(View.BaseSavedState.EMPTY_STATE, 7, 60000000));
        layout();
        draw();
        final SectionDrawBounds bounds = mTreatment.mLast;
        assertThat(bounds.getViewportStart()).isGreaterThan(Integer.MAX_VALUE);
        assertThat(bounds.getSectionEnd()).isGreaterThan(bounds.getViewportStart());
        assertThat(mAlbum.mBinds).isLessThan(20);
        final int binds = mAlbum.mBinds;
        mTreatment.mBackgrounds = 0;
        mTreatment.mOverlays = 0;
        for (int frame = 0; frame < 12; frame++) {
            mHost.invalidate();
            draw();
        }
        assertThat(mTreatment.mLast).isSameAs(bounds);
        assertThat(mTreatment.mBackgrounds).isEqualTo(12);
        assertThat(mTreatment.mOverlays).isEqualTo(12);
        assertThat(mAlbum.mBinds).isEqualTo(binds);
    }

    @Test
    public void aPendingLookupKeepsCommittedPaintUntilTheNextLayout() {
        final SectionLayout decorated = SectionLayout.grid(2).withDecoration(mTreatment);
        open(true, decorated, false);
        final Bitmap initial = draw();
        assertThat(pixel(initial, 60, 70)).isEqualTo(Color.BLUE);
        mHost.setSectionLayoutLookup(new Policies(mAlbum, decorated.withDecoration(null)));
        assertThat(pixel(draw(), 60, 70)).isEqualTo(Color.BLUE);
        layout();
        assertThat(pixel(draw(), 60, 70)).isZero();
    }

    @Test
    public void rebuildingBothVisibleSectionsInsideAPaintCallbackEndsThatDrawPass() {
        final ClearingDecoration first = new ClearingDecoration();
        final SectionLayout old = SectionLayout.rows().withHeader(20).withDecoration(first);
        mAlbum.mCount = 1;
        open(true, old, false);
        mHost.setSectionLayoutLookup(new Policies(mAlbum, old, old));
        layout();
        first.mHost = mHost;
        first.mAfterClear = this::reinstallSections;
        draw();
        assertThat(first.mBackgrounds).isOne();
        assertThat(mTreatment.mBackgrounds).isZero();
        draw();
        assertThat(mTreatment.mBackgrounds).isEqualTo(2);
    }

    private void reinstallSections() {
        final SectionLayout current =
                SectionLayout.rows().withHeader(20).withDecoration(mTreatment);
        mHost.setAdapter(mSections);
        mHost.setSectionLayoutLookup(new Policies(mAlbum, current, current));
        layout();
    }

    private static final class ClearingDecoration implements SectionDecoration {
        int mBackgrounds, mOverlays;
        GridPatternView<Adapter> mHost;
        Runnable mAfterClear;

        @Override
        public void drawBackground(final Canvas canvas, final SectionDrawBounds bounds) {
            mBackgrounds++;
            if (mBackgrounds == 1) {
                mHost.setAdapter(null);
                if (mAfterClear != null) mAfterClear.run();
            }
        }

        @Override
        public void drawOverlay(final Canvas canvas, final SectionDrawBounds bounds) {
            mOverlays++;
        }
    }

    private void open(final boolean vertical, final SectionLayout policy, final boolean negative) {
        final int resource =
                negative
                        ? R.layout.supplementary_negative_spacing
                        : (vertical
                                ? R.layout.sticky_pattern_vertical
                                : R.layout.sticky_pattern_horizontal);
        open(vertical, policy, resource);
    }

    private void open(final boolean vertical, final SectionLayout policy, final int resource) {
        mVertical = vertical;
        final Context context = ApplicationProvider.getApplicationContext();
        mHost = View.inflate(context, resource, null).findViewById(R.id.sticky_pattern);
        mHost.setPadding(
                vertical ? 9 : 7, vertical ? 7 : 9, vertical ? 11 : 13, vertical ? 13 : 11);
        mSections.insertSection(0, mAlbum);
        mSections.insertSection(1, mTail);
        mHost.setAdapter(mSections);
        mHost.setSectionLayoutLookup(new Policies(mAlbum, policy));
        layout();
    }

    private void layout() {
        final int w = mVertical ? 140 : 220, h = mVertical ? 220 : 140;
        mHost.measure(
                View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        mHost.layout(0, 0, w, h);
    }

    private Bitmap draw() {
        final Bitmap bitmap =
                Bitmap.createBitmap(mHost.getWidth(), mHost.getHeight(), Bitmap.Config.ARGB_8888);
        mHost.draw(new Canvas(bitmap));
        return bitmap;
    }

    private int pixel(final Bitmap bitmap, final int main, final int cross) {
        return bitmap.getPixel(mVertical ? 9 + cross : 7 + main, mVertical ? 7 + main : 9 + cross);
    }

    private void scroll(final int displacement) {
        ((AbstractAdapterView<?, ?>) mHost).scrollForInput(-displacement);
    }

    private View at(final int position) {
        for (int i = 0; i < mHost.getChildCount(); i++)
            if (mHost.getPositionForView(mHost.getChildAt(i)) == position)
                return mHost.getChildAt(i);
        throw new AssertionError("Missing adapter position " + position);
    }

    private static final class Policies implements SectionLayoutLookup<Adapter> {
        final Adapter mAlbum;
        final SectionLayout mPolicy, mOther;

        Policies(final Adapter album, final SectionLayout policy) {
            this(album, policy, SectionLayout.rows());
        }

        Policies(final Adapter album, final SectionLayout policy, final SectionLayout other) {
            mAlbum = album;
            mPolicy = policy;
            mOther = other;
        }

        @Override
        public SectionLayout layoutFor(final Adapter child) {
            return child == mAlbum ? mPolicy : mOther;
        }
    }

    private static final class Treatment implements SectionDecoration {
        final Paint mPaint = new Paint();
        SectionDrawBounds mLast;
        int mColour = Color.BLUE;
        int mBackgrounds, mOverlays;

        @Override
        public void drawBackground(final Canvas canvas, final SectionDrawBounds bounds) {
            mBackgrounds++;
            canvas.drawColor(mColour);
            mLast = bounds;
            canvas.translate(1000, 1000);
        }

        @Override
        public void drawOverlay(final Canvas canvas, final SectionDrawBounds bounds) {
            mOverlays++;
            mPaint.setColor(Color.YELLOW);
            if (bounds.isVertical()) canvas.drawRect(12, 0, 16, 300, mPaint);
            else canvas.drawRect(0, 12, 300, 16, mPaint);
        }
    }

    private static final class Rows extends IncrementalAdapter implements View.OnClickListener {
        int mCount, mClicks, mBinds;

        Rows(final int count) {
            mCount = count;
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
            return position;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            mBinds++;
            final View view = recycled == null ? new View(parent.getContext()) : recycled;
            view.setBackgroundColor(
                    position == 0
                            ? Color.RED
                            : (position == mCount - 1 ? Color.GREEN : Color.GRAY));
            view.setOnClickListener(this);
            return view;
        }

        @Override
        public View getView(
                final int position, final View view, final ViewGroup parent, final Object payload) {
            view.setBackgroundColor((Integer) payload);
            return view;
        }

        @Override
        public void onClick(final View view) {
            mClicks++;
        }
    }
}
