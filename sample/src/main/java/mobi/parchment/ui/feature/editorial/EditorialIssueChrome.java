// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.editorial;

import android.app.Activity;
import android.view.View;
import android.widget.Adapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.domain.editorial.EditorialSectionIndex;
import mobi.parchment.host.TvMode;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.CoastImage;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.CollapsingChromeTracker;
import mobi.parchment.widget.adapterview.SectionScrubber;
import mobi.parchment.widget.adapterview.listview.ListView;

final class EditorialIssueChrome implements AutoCloseable {
    interface Callbacks {
        void onControlClicked(View control);

        void onScrubbedTo(SectionScrubber.Section section);
    }

    private final Activity mActivity;
    private final ListView<Adapter> mList;
    private final TextView mStatus;
    private final View mHeroSlot;
    private final View mHeroBanner;
    private final View mFloatingBar;
    private final SectionScrubber mScrubber;
    private final Button mAddPrefaceButton;
    private final Button mToggleAllButton;
    private final Button mMillionToggleButton;
    private final float mHeroCollapseRangePx;
    private final int mHeroBottomMarginPx;
    private final float mFloatingHideOffsetPx;
    private final int mCellSpacingPx;

    private CollapsingChromeTracker mChromeTracker;

    EditorialIssueChrome(
            final Activity activity,
            final ListView<Adapter> list,
            final boolean tvMode,
            final Callbacks callbacks) {
        mActivity = activity;
        mList = list;
        mStatus = activity.findViewById(R.id.editorial_status);
        mHeroSlot = activity.findViewById(R.id.editorial_hero_slot);
        mHeroBanner = activity.findViewById(R.id.editorial_hero_banner);
        mHeroBanner.setClipToOutline(true);
        mFloatingBar = activity.findViewById(R.id.editorial_floating_bar);
        mScrubber = activity.findViewById(R.id.editorial_scrubber);
        mAddPrefaceButton = activity.findViewById(R.id.editorial_add_preface);
        mToggleAllButton = activity.findViewById(R.id.editorial_toggle_all);
        mMillionToggleButton = activity.findViewById(R.id.editorial_million_toggle);
        final CoastImage heroArt = activity.findViewById(R.id.editorial_hero_art);
        heroArt.showCentered(R.drawable.atlas_stacks);

        mHeroCollapseRangePx =
                activity.getResources().getDimensionPixelSize(R.dimen.editorial_hero_height);
        mHeroBottomMarginPx = activity.getResources().getDimensionPixelSize(R.dimen.suite_space_xs);
        final float hideThresholdPx =
                activity.getResources()
                        .getDimensionPixelSize(R.dimen.editorial_chrome_hide_threshold);
        final float showThresholdPx =
                activity.getResources()
                        .getDimensionPixelSize(R.dimen.editorial_chrome_show_threshold);
        mFloatingHideOffsetPx =
                activity.getResources()
                        .getDimensionPixelSize(R.dimen.editorial_floating_hide_offset);
        mCellSpacingPx = activity.getResources().getDimensionPixelSize(R.dimen.suite_space_xs);

        mScrubber.setHapticHost(mList);
        mScrubber.setOnSectionScrubListener(new ScrubListener(callbacks));

        mChromeTracker =
                CollapsingChromeTracker.attach(
                        mList,
                        mHeroCollapseRangePx,
                        hideThresholdPx,
                        showThresholdPx,
                        new ChromeStateListener(this));
        mChromeTracker.setSnapHeaderToNearestEdge(true);
        applyChromeState(mChromeTracker.getCollapseProgress(), mChromeTracker.isChromeVisible());

        final ControlClickListener clicks = new ControlClickListener(callbacks);
        mAddPrefaceButton.setOnClickListener(clicks);
        mToggleAllButton.setOnClickListener(clicks);
        activity.findViewById(R.id.editorial_jump_feature).setOnClickListener(clicks);
        mMillionToggleButton.setOnClickListener(clicks);
        activity.findViewById(R.id.editorial_jump_750k).setOnClickListener(clicks);
        activity.findViewById(R.id.editorial_floating_top).setOnClickListener(clicks);

        if (tvMode) {
            final LinearLayout root = activity.findViewById(R.id.editorial_root);
            root.setPadding(0, 0, 0, 0);
            final int overscanH = TvMode.overscanHorizontalPx(activity);
            final int overscanV = TvMode.overscanVerticalPx(activity);
            mStatus.setPadding(overscanH, overscanV, overscanH, TvMode.dpPx(activity, 2));
            for (int index = 1; index < root.getChildCount(); index++) {
                TvMode.applyHorizontalOverscanPadding(root.getChildAt(index));
            }
        }
    }

    CollapsingChromeTracker chromeTracker() {
        return mChromeTracker;
    }

    void resetChrome() {
        if (mChromeTracker != null) {
            mChromeTracker.reset();
        }
    }

    void showPosition(final int position) {
        mScrubber.showPosition(position);
    }

    void setSections(final List<SectionScrubber.Section> sections) {
        mScrubber.setSections(sections);
    }

    void showSurveyMilestones(
            final EditorialSectionIndex surveyIndex,
            final int[] milestonePositions,
            final long keyBase) {
        final String[] labels =
                mActivity.getResources().getStringArray(R.array.editorial_survey_milestones);
        final int count = Math.min(labels.length, milestonePositions.length);
        final List<SectionScrubber.Section> milestones = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            milestones.add(
                    new SectionScrubber.Section(
                            keyBase + index, labels[index], surveyIndex.startAt(index)));
        }
        mScrubber.setSections(milestones);
    }

    void updateControlLabels(
            final boolean hasPreface, final boolean anyExpanded, final boolean millionMode) {
        mAddPrefaceButton.setText(
                hasPreface ? R.string.editorial_remove_preface : R.string.editorial_add_preface);
        mToggleAllButton.setText(
                anyExpanded ? R.string.editorial_collapse_all : R.string.editorial_expand_all);
        mMillionToggleButton.setText(
                millionMode ? R.string.editorial_issue_mode : R.string.editorial_million_mode);
    }

    void showArticleSelected(final String title, final String meta) {
        mStatus.setText(
                mActivity.getString(R.string.editorial_status_article_selected, title, meta));
    }

    void showSurveyStatus(final int position, final int count, final long offset) {
        mStatus.setText(
                mActivity.getString(R.string.editorial_status_survey, position, count, offset));
    }

    void showSurveyStatusWithFallback(
            final int position, final int count, final long liveOffset, final int rowHeight) {
        final long displayedOffset =
                liveOffset != AbstractAdapterView.UNKNOWN_SCROLL_OFFSET
                        ? liveOffset
                        : (long) position * ((long) rowHeight + mCellSpacingPx);
        showSurveyStatus(position, count, displayedOffset);
    }

    void showIssueStatus(final int chapters, final int rows, final long offset) {
        if (offset != AbstractAdapterView.UNKNOWN_SCROLL_OFFSET) {
            mStatus.setText(
                    mActivity.getString(
                            R.string.editorial_status_issue_offset, chapters, rows, offset));
        } else {
            mStatus.setText(mActivity.getString(R.string.editorial_status_issue, chapters, rows));
        }
    }

    @Override
    public void close() {
        if (mChromeTracker != null) {
            mChromeTracker.close();
            mChromeTracker = null;
        }
    }

    void applyChromeState(final float collapseProgress, final boolean chromeVisible) {
        final float clamped = Math.max(0f, Math.min(1f, collapseProgress));
        mHeroBanner.setTranslationY(-clamped * mHeroCollapseRangePx);
        mHeroBanner.setAlpha(1f - clamped);
        final int targetHeight = Math.max(0, Math.round((1f - clamped) * mHeroCollapseRangePx));
        final int targetBottomMargin =
                Math.max(0, Math.round((1f - clamped) * mHeroBottomMarginPx));
        final LinearLayout.LayoutParams slotParams =
                (LinearLayout.LayoutParams) mHeroSlot.getLayoutParams();
        if (slotParams.height != targetHeight || slotParams.bottomMargin != targetBottomMargin) {
            slotParams.height = targetHeight;
            slotParams.bottomMargin = targetBottomMargin;
            if (mHeroSlot.isInLayout()) {
                mHeroSlot.post(new RequestHeroLayout(mHeroSlot));
            } else {
                mHeroSlot.setLayoutParams(slotParams);
            }
        }
        if (chromeVisible) {
            mFloatingBar.setVisibility(View.VISIBLE);
            mFloatingBar.setAlpha(1f);
            mFloatingBar.setTranslationY(0f);
        } else {
            // Hand off focus to the list before hiding so TV/D-pad focus never disappears.
            if (mFloatingBar.hasFocus()) {
                mList.requestFocus();
            }
            mFloatingBar.setAlpha(0f);
            mFloatingBar.setTranslationY(mFloatingHideOffsetPx);
            mFloatingBar.setVisibility(View.GONE);
        }
    }

    private static final class ControlClickListener implements View.OnClickListener {
        private final Callbacks mCallbacks;

        private ControlClickListener(final Callbacks callbacks) {
            mCallbacks = callbacks;
        }

        @Override
        public void onClick(final View view) {
            mCallbacks.onControlClicked(view);
        }
    }

    private static final class ChromeStateListener
            implements CollapsingChromeTracker.OnChromeStateChangedListener {
        private final EditorialIssueChrome mChrome;

        private ChromeStateListener(final EditorialIssueChrome chrome) {
            mChrome = chrome;
        }

        @Override
        public void onChromeStateChanged(
                final float collapseProgress, final boolean chromeVisible) {
            mChrome.applyChromeState(collapseProgress, chromeVisible);
        }
    }

    private static final class ScrubListener implements SectionScrubber.OnSectionScrubListener {
        private final Callbacks mCallbacks;

        private ScrubListener(final Callbacks callbacks) {
            mCallbacks = callbacks;
        }

        @Override
        public void onScrubTo(final SectionScrubber.Section section) {
            mCallbacks.onScrubbedTo(section);
        }
    }

    private static final class RequestHeroLayout implements Runnable {
        private final View mHero;

        private RequestHeroLayout(final View hero) {
            mHero = hero;
        }

        @Override
        public void run() {
            mHero.requestLayout();
        }
    }
}
