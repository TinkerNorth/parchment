// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.editorial;

import android.app.Activity;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Adapter;
import android.widget.AdapterView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.List;
import mobi.parchment.adpf.AdpfWorkloadHintSink;
import mobi.parchment.data.EditorialIssueModels;
import mobi.parchment.domain.editorial.EditorialSectionIndex;
import mobi.parchment.generated.EditorialArticleRowFactory;
import mobi.parchment.generated.EditorialChapterHeaderFactory;
import mobi.parchment.generated.EditorialSurveyRowFactory;
import mobi.parchment.host.TvAudioEngine;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.AsyncPoolWarmer;
import mobi.parchment.widget.adapterview.CollapsingChromeTracker;
import mobi.parchment.widget.adapterview.HapticDetentConfig;
import mobi.parchment.widget.adapterview.OnViewportChangedListener;
import mobi.parchment.widget.adapterview.SectionAdapter;
import mobi.parchment.widget.adapterview.SectionScrubber;
import mobi.parchment.widget.adapterview.ViewportState;
import mobi.parchment.widget.adapterview.listview.ListView;

public final class EditorialIssueController
        implements EditorialIssueChrome.Callbacks, AutoCloseable {
    public static final int JUMP_750K_POSITION = 750_000;
    private static final int WARM_ROW_COUNT = 6;
    private static final int WARM_HEADER_COUNT = 2;
    private static final int ITEM_CACHE_SIZE = 6;
    private static final int ITEM_PREFETCH_COUNT = 2;
    private static final long SURVEY_SCRUB_KEY_BASE = 1_000L;
    private static final int[] SURVEY_MILESTONE_POSITIONS = {
        0, 250_000, 500_000, JUMP_750K_POSITION, EditorialMillionAdapter.SURVEY_COUNT - 1
    };
    private static final String STATE_HAS_PREFACE = "editorialHasPreface";
    private static final String STATE_EXPANDED = "editorialExpanded";
    private static final String STATE_MILLION_MODE = "editorialMillionMode";
    private static final EditorialSectionIndex SURVEY_INDEX =
            EditorialSectionIndex.milestones(SURVEY_MILESTONE_POSITIONS);

    private final EditorialChapterStore mChapters;
    @Nullable private final TvAudioEngine mAudio;
    private final RowItemClickListener mRowItemClickListener = new RowItemClickListener(this);
    private final ViewportListener mViewportListener = new ViewportListener(this);
    private final EditorialMillionAdapter mMillionAdapter;
    private final ListView<Adapter> mList;
    private final EditorialIssueChrome mChrome;

    private EditorialSectionIndex mSections;
    private AsyncPoolWarmer mAsyncWarmer;
    private AdpfWorkloadHintSink mAdpfSink;
    private boolean mMillionMode;

    public EditorialIssueController(
            final Activity activity,
            final AsyncPoolWarmer warmer,
            final boolean tvMode,
            @Nullable final TvAudioEngine audio,
            @Nullable final Bundle savedState) {
        mAudio = audio;
        mList = activity.findViewById(R.id.parchment_view);
        mChrome = new EditorialIssueChrome(activity, mList, tvMode, this);
        mChapters =
                new EditorialChapterStore(activity.getResources(), new HeaderToggleListener(this));

        if (savedState != null) {
            mChapters.restoreState(
                    savedState.getBoolean(STATE_HAS_PREFACE, false),
                    savedState.getBundle(STATE_EXPANDED));
            mMillionMode = savedState.getBoolean(STATE_MILLION_MODE, false);
        }

        mMillionAdapter = new EditorialMillionAdapter(activity.getResources());

        mList.setItemViewCacheSize(ITEM_CACHE_SIZE);
        mList.setItemPrefetchEnabled(true);
        mList.setItemPrefetchCount(ITEM_PREFETCH_COUNT);
        mList.setTouchPredictionEnabled(true);
        mList.setHapticDetentConfig(HapticDetentConfig.defaults());
        mAdpfSink = AdpfWorkloadHintSink.create();
        mList.setWorkloadHintSink(mAdpfSink);
        mList.setOnItemClickListener(mRowItemClickListener);
        mList.addOnViewportChangedListener(mViewportListener);

        mAsyncWarmer = warmer;
        applyMode(mMillionMode, false);
    }

    public boolean handleKeyDown(final int keyCode, final KeyEvent event) {
        final boolean repeating = event.getRepeatCount() > 0;
        if (keyCode == KeyEvent.KEYCODE_BUTTON_L1 || keyCode == KeyEvent.KEYCODE_CHANNEL_DOWN) {
            if (!repeating) {
                stepSectionJump(-1);
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_R1 || keyCode == KeyEvent.KEYCODE_CHANNEL_UP) {
            if (!repeating) {
                stepSectionJump(1);
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_Y) {
            if (!repeating) {
                applyMode(!mMillionMode, true);
                if (mAudio != null) {
                    mAudio.playSelectChime();
                }
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_X) {
            if (!repeating) {
                if (mMillionMode) {
                    jumpTo750k();
                } else {
                    jumpToFeature();
                }
                if (mAudio != null) {
                    mAudio.playSelectChime();
                }
            }
            return true;
        }
        return false;
    }

    public void saveState(@NonNull final Bundle outState) {
        outState.putBoolean(STATE_HAS_PREFACE, mChapters.hasPreface());
        outState.putBundle(STATE_EXPANDED, mChapters.saveExpandedState());
        outState.putBoolean(STATE_MILLION_MODE, mMillionMode);
    }

    @Override
    public void close() {
        mChrome.close();
        mAsyncWarmer = null;
        if (mList != null) {
            mList.removeOnViewportChangedListener(mViewportListener);
            mList.setWorkloadHintSink(null);
        }
        if (mAdpfSink != null) {
            mAdpfSink.close();
            mAdpfSink = null;
        }
    }

    public SectionAdapter issueAdapter() {
        return mChapters.adapter();
    }

    public EditorialMillionAdapter millionAdapter() {
        return mMillionAdapter;
    }

    public CollapsingChromeTracker chromeTracker() {
        return mChrome.chromeTracker();
    }

    public boolean isMillionMode() {
        return mMillionMode;
    }

    public boolean hasPreface() {
        return mChapters.hasPreface();
    }

    @Nullable
    public AdpfWorkloadHintSink adpfSink() {
        return mAdpfSink;
    }

    @Override
    public void onControlClicked(final View control) {
        final int id = control.getId();
        if (id == R.id.editorial_add_preface) {
            togglePreface();
        } else if (id == R.id.editorial_toggle_all) {
            toggleAllChapters();
        } else if (id == R.id.editorial_jump_feature) {
            jumpToFeature();
        } else if (id == R.id.editorial_million_toggle) {
            applyMode(!mMillionMode, true);
        } else if (id == R.id.editorial_jump_750k) {
            jumpTo750k();
        } else if (id == R.id.editorial_floating_top) {
            scrollBackToTop();
        }
    }

    @Override
    public void onScrubbedTo(final SectionScrubber.Section section) {
        final int target = section.getFirstPosition();
        if (target >= 0) {
            mList.scrollToPositionWithOffset(target, 0);
            updateStatus();
        }
    }

    private void stepSectionJump(final int delta) {
        final int current = Math.max(0, mList.getFirstVisiblePosition());
        final int target = mSections.step(current, delta);
        if (target < 0) {
            return;
        }
        mList.scrollToPositionWithOffset(target, 0);
        mChrome.showPosition(target);
        updateStatus();
        if (mAudio != null) {
            mAudio.playFocusTick();
        }
    }

    void onChapterHeaderClicked(final int chapterKey) {
        if (mMillionMode) {
            return;
        }
        mChapters.setChapterExpanded(chapterKey, !mChapters.isChapterExpanded(chapterKey));
        refreshChrome();
    }

    void onListItemClicked(final int position) {
        final SectionAdapter issueAdapter = mChapters.adapter();
        if (mMillionMode || position < 0 || position >= issueAdapter.getCount()) {
            return;
        }
        final Object item = issueAdapter.getItem(position);
        if (item instanceof EditorialIssueModels.Chapter) {
            onChapterHeaderClicked(((EditorialIssueModels.Chapter) item).mKey);
        } else if (item instanceof EditorialIssueModels.Article) {
            final EditorialIssueModels.Article article = (EditorialIssueModels.Article) item;
            mChrome.showArticleSelected(article.mTitle, article.mMeta);
        }
    }

    private void togglePreface() {
        if (mMillionMode) {
            applyMode(false, true);
        }
        if (!mChapters.hasPreface()) {
            if (mChapters.insertPreface() && mList != null) {
                mList.scrollToPositionWithOffset(0, 0);
            }
        } else {
            mChapters.removePreface();
        }
        refreshChrome();
    }

    private void toggleAllChapters() {
        if (mMillionMode) {
            applyMode(false, true);
        }
        mChapters.toggleAllChapters();
        refreshChrome();
    }

    private void jumpToFeature() {
        if (mMillionMode) {
            applyMode(false, true);
        }
        if (!mChapters.isChapterExpanded(EditorialIssueModels.FEATURE_CHAPTER_KEY)) {
            mChapters.setChapterExpanded(EditorialIssueModels.FEATURE_CHAPTER_KEY, true);
            refreshScrubberSections();
            updateControlLabels();
        }
        final int chapterStart = mSections.startForKey(EditorialIssueModels.FEATURE_CHAPTER_KEY);
        if (chapterStart < 0) {
            return;
        }
        final int targetPosition =
                chapterStart + EditorialIssueModels.FEATURE_ARTICLE_LOCAL_POSITION;
        if (targetPosition < mChapters.adapter().getCount()) {
            mList.scrollToPositionWithOffset(targetPosition, 0);
            mChrome.showPosition(targetPosition);
            updateStatus();
        }
    }

    private void applyMode(final boolean millionMode, final boolean resetChrome) {
        mMillionMode = millionMode;
        if (millionMode) {
            mList.setItemAnimationsEnabled(false);
            mList.setFlingLayerCachingEnabled(true);
            mList.setAdapter(mMillionAdapter);
            if (mAsyncWarmer != null) {
                mAsyncWarmer.warm(mList, EditorialSurveyRowFactory.INSTANCE, 0, WARM_ROW_COUNT);
            }
        } else {
            mList.setFlingLayerCachingEnabled(false);
            mList.setItemAnimationsEnabled(true);
            mList.setAdapter(mChapters.adapter());
            if (mAsyncWarmer != null) {
                mAsyncWarmer.warm(
                        mList,
                        EditorialChapterHeaderFactory.INSTANCE,
                        EditorialChapterAdapter.VIEW_TYPE_HEADER,
                        WARM_HEADER_COUNT);
                mAsyncWarmer.warm(
                        mList,
                        EditorialArticleRowFactory.INSTANCE,
                        EditorialChapterAdapter.VIEW_TYPE_ARTICLE,
                        WARM_ROW_COUNT);
            }
        }
        if (resetChrome) {
            mChrome.resetChrome();
        }
        refreshChrome();
    }

    private void jumpTo750k() {
        if (!mMillionMode) {
            applyMode(true, true);
        }
        mList.scrollToPositionWithOffset(JUMP_750K_POSITION, 0);
        mChrome.showPosition(JUMP_750K_POSITION);
        mChrome.showSurveyStatusWithFallback(
                JUMP_750K_POSITION,
                EditorialMillionAdapter.SURVEY_COUNT,
                mList.getScrollOffsetPixels(),
                mMillionAdapter.getRowHeight());
    }

    private void scrollBackToTop() {
        mList.scrollToPositionWithOffset(0, 0);
        mChrome.resetChrome();
        mChrome.showPosition(0);
        updateStatus();
    }

    private void refreshChrome() {
        refreshScrubberSections();
        updateControlLabels();
        updateStatus();
    }

    private void refreshScrubberSections() {
        if (mMillionMode) {
            mSections = SURVEY_INDEX;
            mChrome.showSurveyMilestones(
                    SURVEY_INDEX, SURVEY_MILESTONE_POSITIONS, SURVEY_SCRUB_KEY_BASE);
        } else {
            final List<SectionScrubber.Section> sections = mChapters.createSectionList();
            mSections = mChapters.buildScrubberSections(sections);
            mChrome.setSections(sections);
        }
    }

    private void updateControlLabels() {
        mChrome.updateControlLabels(
                mChapters.hasPreface(), mChapters.hasAnyExpandedChapter(), mMillionMode);
    }

    private void updateStatus() {
        if (mMillionMode) {
            final int position = Math.max(0, mList.getFirstVisiblePosition());
            mChrome.showSurveyStatusWithFallback(
                    position,
                    EditorialMillionAdapter.SURVEY_COUNT,
                    mList.getScrollOffsetPixels(),
                    mMillionAdapter.getRowHeight());
            return;
        }
        final SectionAdapter issueAdapter = mChapters.adapter();
        mChrome.showIssueStatus(
                issueAdapter.getSectionCount(),
                issueAdapter.getCount(),
                mList.getScrollOffsetPixels());
    }

    void onViewportUpdated(final ViewportState state) {
        final int firstVisible = state.getFirstVisiblePosition();
        if (firstVisible >= 0) {
            mChrome.showPosition(firstVisible);
        }
        if (mMillionMode) {
            final long offset = state.getScrollOffsetPixels();
            if (offset != AbstractAdapterView.UNKNOWN_SCROLL_OFFSET) {
                mChrome.showSurveyStatus(Math.max(0, firstVisible), state.getItemCount(), offset);
            }
        } else {
            updateStatus();
        }
    }

    private static final class HeaderToggleListener
            implements EditorialChapterAdapter.OnHeaderClickListener {
        private final EditorialIssueController mOwner;

        private HeaderToggleListener(final EditorialIssueController owner) {
            mOwner = owner;
        }

        @Override
        public void onChapterHeaderClicked(final int chapterKey) {
            mOwner.onChapterHeaderClicked(chapterKey);
        }
    }

    private static final class RowItemClickListener implements AdapterView.OnItemClickListener {
        private final EditorialIssueController mOwner;

        private RowItemClickListener(final EditorialIssueController owner) {
            mOwner = owner;
        }

        @Override
        public void onItemClick(
                final AdapterView<?> parent, final View view, final int position, final long id) {
            mOwner.onListItemClicked(position);
        }
    }

    private static final class ViewportListener implements OnViewportChangedListener {
        private final EditorialIssueController mOwner;

        private ViewportListener(final EditorialIssueController owner) {
            mOwner = owner;
        }

        @Override
        public void onViewportChanged(final View host, final ViewportState state) {
            mOwner.onViewportUpdated(state);
        }
    }
}
