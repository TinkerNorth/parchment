// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.FrameLayout;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.BenchmarkInspection;
import mobi.parchment.widget.adapterview.justifiedgridview.JustifiedGridView;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView;
import org.json.JSONException;
import org.json.JSONObject;

final class ViewsGridWorkload extends ViewsWorkload {
    private static final int SCROLL_FRAMES = 180;
    private static final int INITIAL_COUNT = 10_000;
    private static final int APPEND_COUNT = 1_000;
    private static final int WIDE = 1080;
    private static final int NARROW = 840;

    private final boolean mMasonry;
    private final ViewsCards mCards = new ViewsCards(INITIAL_COUNT, -1, -1, 0, false);
    private final long[] mStarts = new long[2];
    private final long[] mEnds = new long[2];

    private AbstractAdapterView<ViewsCards, View> mGrid;
    private int mStep;
    private int mScrollFrames;
    private long mTravel;
    private int mLayouts;
    private int mReflows;
    private int mAnchor;
    private int mTop;
    private int mDrift;
    private long mIndexTime;
    private boolean mAppended;

    ViewsGridWorkload(final String arm) {
        mMasonry = "masonry".equals(arm);
    }

    @Override
    void install(final FrameLayout root) {
        final LayoutInflater inflater = LayoutInflater.from(root.getContext());
        mGrid =
                mMasonry
                        ? (Masonry) inflater.inflate(R.layout.bench32_masonry, root, false)
                        : (Justified) inflater.inflate(R.layout.bench32_justified, root, false);
        mGrid.setAdapter(mCards);
        mStep = dp(root, 18);
        root.addView(
                mGrid, new FrameLayout.LayoutParams(WIDE, FrameLayout.LayoutParams.MATCH_PARENT));
    }

    @Override
    boolean ready() {
        return mGrid.getChildCount() > 0;
    }

    @Override
    boolean advance(final long vsync) {
        if (mScrollFrames == 0) {
            final long start = System.nanoTime();
            final int indexed = BenchmarkInspection.ensureFullIndex(mGrid);
            mIndexTime = System.nanoTime() - start;
            require(indexed == INITIAL_COUNT, "Partial initial index");
            mLayouts = mCards.mUnchangedLayouts;
        }
        if (mScrollFrames < SCROLL_FRAMES) {
            mTravel += Math.abs(mGrid.scrollByPixels(mStep));
            mScrollFrames++;
            return false;
        }
        if (mReflows == 0) {
            mLayouts = mCards.mUnchangedLayouts - mLayouts;
            require(mLayouts == 0, "Unchanged tiles laid out during scroll");
            require(mTravel == (long) SCROLL_FRAMES * mStep, "Scroll clamped before completion");
        }
        if (mReflows > 0 && !mAppended) {
            final int previous = mReflows - 1;
            if (mGrid.getWidth() != (previous == 0 ? NARROW : WIDE) || mGrid.isLayoutRequested()) {
                return false;
            }
            mEnds[previous] = vsync;
            checkAnchor();
        }
        if (mReflows < 2) {
            if (!mMasonry || mReflows == 0) {
                mAnchor = mGrid.getFirstVisiblePosition();
                mTop = BenchmarkInspection.item(mGrid, mAnchor).getTop();
            }
            mStarts[mReflows] = vsync;
            mGrid.getLayoutParams().width = mReflows == 0 ? NARROW : WIDE;
            mGrid.requestLayout();
            mReflows++;
            return false;
        }
        if (!mAppended) {
            mAppended = true;
            mCards.append(APPEND_COUNT);
            return false;
        }
        if (mGrid.isLayoutRequested()) return false;
        checkAnchor();
        require(
                BenchmarkInspection.ensureFullIndex(mGrid) == INITIAL_COUNT + APPEND_COUNT,
                "Appended items missing from index");
        return true;
    }

    private void checkAnchor() {
        final int current = BenchmarkInspection.anchorTop(mGrid, mAnchor);
        mDrift = Math.max(mDrift, Math.abs(mTop - current));
        require(mDrift <= 2, "Reflow moved anchor");
    }

    @Override
    void report(final JSONObject result, final Phase14FrameCollector frames) throws JSONException {
        result.put("scrollFrames", mScrollFrames);
        result.put("scrollDistancePx", mTravel);
        result.put("unchangedTileLayouts", mLayouts);
        result.put("anchorDriftPx", mDrift);
        result.put("itemCount", mGrid.getCount());
        result.put("reflowCount", mReflows);
        result.put("indexBuildMs", mIndexTime / 1_000_000.0);
        frames.writeIntervalMetrics(result, "reflow", mStarts, mEnds, mReflows);
        result.put("singleFrameMaxMs", result.get("reflowTotalMsMax"));
    }

    public static final class Masonry extends MasonryGridView<ViewsCards> {
        public Masonry(final Context context, final AttributeSet attrs) {
            super(context, attrs);
        }
    }

    public static final class Justified extends JustifiedGridView<ViewsCards> {
        public Justified(final Context context, final AttributeSet attrs) {
            super(context, attrs);
        }
    }
}
