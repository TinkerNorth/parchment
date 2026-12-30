// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.os.Bundle;
import android.util.SparseArray;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Adapter;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.adpf.AdpfWorkloadHintSink;
import mobi.parchment.data.EditorialIssueModels;
import mobi.parchment.domain.editorial.EditorialSectionIndex;
import mobi.parchment.generated.EditorialArticleRowFactory;
import mobi.parchment.generated.EditorialChapterHeaderFactory;
import mobi.parchment.generated.EditorialSurveyRowFactory;
import mobi.parchment.host.BaseSampleActivity;
import mobi.parchment.host.TvMode;
import mobi.parchment.sample.R;
import mobi.parchment.ui.feature.editorial.EditorialChapterAdapter;
import mobi.parchment.ui.feature.editorial.EditorialMillionAdapter;
import mobi.parchment.ui.widget.CoastImage;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.AsyncPoolWarmer;
import mobi.parchment.widget.adapterview.CollapsingChromeTracker;
import mobi.parchment.widget.adapterview.HapticDetentConfig;
import mobi.parchment.widget.adapterview.OnViewportChangedListener;
import mobi.parchment.widget.adapterview.SectionAdapter;
import mobi.parchment.widget.adapterview.SectionScrubber;
import mobi.parchment.widget.adapterview.ViewportState;
import mobi.parchment.widget.adapterview.listview.ListView;

public final class EditorialIssueActivity extends BaseSampleActivity {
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

    private final SparseArray<EditorialChapterAdapter> mChapterAdapters = new SparseArray<>();
    private static final EditorialSectionIndex SURVEY_INDEX =
            EditorialSectionIndex.milestones(SURVEY_MILESTONE_POSITIONS);
    private EditorialSectionIndex mSections;

    private final SectionAdapter mIssueAdapter =
            new SectionAdapter(
                    EditorialChapterAdapter.VIEW_TYPE_COUNT,
                    SectionAdapter.StableIdMode.ISOLATED,
                    SectionAdapter.ViewTypeMode.SHARED);
    private final ControlClickListener mControlClickListener = new ControlClickListener(this);
    private final HeaderToggleListener mHeaderToggleListener = new HeaderToggleListener(this);
    private final RowItemClickListener mRowItemClickListener = new RowItemClickListener(this);
    private final ChromeStateListener mChromeStateListener = new ChromeStateListener(this);
    private final ScrubListener mScrubListener = new ScrubListener(this);
    private final ViewportListener mViewportListener = new ViewportListener(this);

    private EditorialMillionAdapter mMillionAdapter;
    private ListView<Adapter> mList;
    private TextView mStatus;
    private View mHeroSlot;
    private View mHeroBanner;
    private View mFloatingBar;
    private SectionScrubber mScrubber;
    private Button mAddPrefaceButton;
    private Button mToggleAllButton;
    private Button mMillionToggleButton;
    private CollapsingChromeTracker mChromeTracker;
    private AsyncPoolWarmer mAsyncWarmer;
    private AdpfWorkloadHintSink mAdpfSink;
    private float mHeroCollapseRangePx;
    private int mHeroBottomMarginPx;
    private float mFloatingHideOffsetPx;
    private int mCellSpacingPx;
    private boolean mHasPreface;
    private boolean mMillionMode;

    @Override
    protected void onCreate(final Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_editorial_issue);
        setTitle(R.string.editorial_issue_title);
        final boolean tvMode = isTv();

        mStatus = findViewById(R.id.editorial_status);
        mList = findViewById(R.id.parchment_view);
        mHeroSlot = findViewById(R.id.editorial_hero_slot);
        mHeroBanner = findViewById(R.id.editorial_hero_banner);
        mHeroBanner.setClipToOutline(true);
        mFloatingBar = findViewById(R.id.editorial_floating_bar);
        mScrubber = findViewById(R.id.editorial_scrubber);
        mAddPrefaceButton = findViewById(R.id.editorial_add_preface);
        mToggleAllButton = findViewById(R.id.editorial_toggle_all);
        mMillionToggleButton = findViewById(R.id.editorial_million_toggle);
        final CoastImage heroArt = findViewById(R.id.editorial_hero_art);
        heroArt.showCentered(R.drawable.atlas_stacks);

        mHeroCollapseRangePx = getResources().getDimensionPixelSize(R.dimen.editorial_hero_height);
        mHeroBottomMarginPx = getResources().getDimensionPixelSize(R.dimen.suite_space_xs);
        final float hideThresholdPx =
                getResources().getDimensionPixelSize(R.dimen.editorial_chrome_hide_threshold);
        final float showThresholdPx =
                getResources().getDimensionPixelSize(R.dimen.editorial_chrome_show_threshold);
        mFloatingHideOffsetPx =
                getResources().getDimensionPixelSize(R.dimen.editorial_floating_hide_offset);
        mCellSpacingPx = getResources().getDimensionPixelSize(R.dimen.suite_space_xs);

        final List<EditorialIssueModels.Chapter> chapters =
                EditorialIssueModels.defaultChapters(getResources());
        for (int index = 0; index < chapters.size(); index++) {
            installChapter(index, chapters.get(index));
        }

        if (state != null) {
            if (state.getBoolean(STATE_HAS_PREFACE, false)) {
                insertPrefaceInternal(false);
            }
            final Bundle expandedState = state.getBundle(STATE_EXPANDED);
            if (expandedState != null) {
                mIssueAdapter.restoreExpandedState(expandedState);
                syncChapterExpandedFlags();
            }
            mMillionMode = state.getBoolean(STATE_MILLION_MODE, false);
        }

        mMillionAdapter = new EditorialMillionAdapter(getResources());

        mList.setItemViewCacheSize(ITEM_CACHE_SIZE);
        mList.setItemPrefetchEnabled(true);
        mList.setItemPrefetchCount(ITEM_PREFETCH_COUNT);
        mList.setTouchPredictionEnabled(true);
        mList.setHapticDetentConfig(HapticDetentConfig.defaults());
        mAdpfSink = AdpfWorkloadHintSink.create();
        mList.setWorkloadHintSink(mAdpfSink);
        mList.setOnItemClickListener(mRowItemClickListener);
        mList.addOnViewportChangedListener(mViewportListener);

        mScrubber.setHapticHost(mList);
        mScrubber.setOnSectionScrubListener(mScrubListener);

        mChromeTracker =
                CollapsingChromeTracker.attach(
                        mList,
                        mHeroCollapseRangePx,
                        hideThresholdPx,
                        showThresholdPx,
                        mChromeStateListener);
        mChromeTracker.setSnapHeaderToNearestEdge(true);
        applyChromeState(mChromeTracker.getCollapseProgress(), mChromeTracker.isChromeVisible());

        mAsyncWarmer = poolWarmer();
        applyMode(mMillionMode, false);

        mAddPrefaceButton.setOnClickListener(mControlClickListener);
        mToggleAllButton.setOnClickListener(mControlClickListener);
        findViewById(R.id.editorial_jump_feature).setOnClickListener(mControlClickListener);
        mMillionToggleButton.setOnClickListener(mControlClickListener);
        findViewById(R.id.editorial_jump_750k).setOnClickListener(mControlClickListener);
        findViewById(R.id.editorial_floating_top).setOnClickListener(mControlClickListener);

        if (tvMode) {
            final LinearLayout root = findViewById(R.id.editorial_root);
            root.setPadding(0, 0, 0, 0);
            final int overscanH = TvMode.overscanHorizontalPx(this);
            final int overscanV = TvMode.overscanVerticalPx(this);
            mStatus.setPadding(overscanH, overscanV, overscanH, TvMode.dpPx(this, 2));
            for (int index = 1; index < root.getChildCount(); index++) {
                TvMode.applyHorizontalOverscanPadding(root.getChildAt(index));
            }
            setTvHint(R.string.tv_hint_editorial);
        }
    }

    @Override
    protected boolean onSampleKeyDown(final int keyCode, final KeyEvent event) {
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
                if (tvAudio() != null) {
                    tvAudio().playSelectChime();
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
                if (tvAudio() != null) {
                    tvAudio().playSelectChime();
                }
            }
            return true;
        }
        return false;
    }

    private void stepSectionJump(final int delta) {
        final int current = Math.max(0, mList.getFirstVisiblePosition());
        final int target = mSections.step(current, delta);
        if (target < 0) {
            return;
        }
        mList.scrollToPositionWithOffset(target, 0);
        mScrubber.showPosition(target);
        updateStatus();
        if (tvAudio() != null) {
            tvAudio().playFocusTick();
        }
    }

    @Override
    protected void onSaveInstanceState(@NonNull final Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_HAS_PREFACE, mHasPreface);
        outState.putBundle(STATE_EXPANDED, mIssueAdapter.saveExpandedState());
        outState.putBoolean(STATE_MILLION_MODE, mMillionMode);
    }

    @Override
    protected void onDestroy() {
        if (mChromeTracker != null) {
            mChromeTracker.close();
            mChromeTracker = null;
        }
        mAsyncWarmer = null;
        if (mList != null) {
            mList.removeOnViewportChangedListener(mViewportListener);
            mList.setWorkloadHintSink(null);
        }
        if (mAdpfSink != null) {
            mAdpfSink.close();
            mAdpfSink = null;
        }
        super.onDestroy();
    }

    SectionAdapter issueAdapter() {
        return mIssueAdapter;
    }

    EditorialMillionAdapter millionAdapter() {
        return mMillionAdapter;
    }

    CollapsingChromeTracker chromeTracker() {
        return mChromeTracker;
    }

    boolean isMillionMode() {
        return mMillionMode;
    }

    boolean hasPreface() {
        return mHasPreface;
    }

    AdpfWorkloadHintSink adpfSink() {
        return mAdpfSink;
    }

    private void installChapter(final int index, final EditorialIssueModels.Chapter chapter) {
        final EditorialChapterAdapter adapter =
                new EditorialChapterAdapter(getResources(), chapter, mHeaderToggleListener);
        mIssueAdapter.insertSection(index, adapter, chapter.mKey);
        mIssueAdapter.setSectionCollapseMode(
                chapter.mKey, SectionAdapter.CollapseMode.KEEP_FIRST_ROW_HEADER);
        mChapterAdapters.put(chapter.mKey, adapter);
    }

    private void syncChapterExpandedFlags() {
        for (int index = 0; index < mIssueAdapter.getSectionCount(); index++) {
            final EditorialChapterAdapter adapter =
                    (EditorialChapterAdapter) mIssueAdapter.getSectionAdapter(index);
            adapter.syncExpandedWithoutNotify(
                    mIssueAdapter.isSectionExpanded(adapter.getChapterKey()));
        }
    }

    private void onControlClicked(final View control) {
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

    private void onChapterHeaderClicked(final int chapterKey) {
        if (mMillionMode) {
            return;
        }
        final boolean expanded = mIssueAdapter.isSectionExpanded(chapterKey);
        setChapterExpanded(chapterKey, !expanded);
        refreshScrubberSections();
        updateControlLabels();
        updateStatus();
    }

    private void onListItemClicked(final int position) {
        if (mMillionMode) {
            return;
        }
        if (position < 0 || position >= mIssueAdapter.getCount()) {
            return;
        }
        final Object item = mIssueAdapter.getItem(position);
        if (item instanceof EditorialIssueModels.Chapter) {
            onChapterHeaderClicked(((EditorialIssueModels.Chapter) item).mKey);
        } else if (item instanceof EditorialIssueModels.Article) {
            final EditorialIssueModels.Article article = (EditorialIssueModels.Article) item;
            mStatus.setText(
                    getString(
                            R.string.editorial_status_article_selected,
                            article.mTitle,
                            article.mMeta));
        }
    }

    private void setChapterExpanded(final int chapterKey, final boolean expanded) {
        mIssueAdapter.setSectionExpanded(chapterKey, expanded);
        final EditorialChapterAdapter adapter = mChapterAdapters.get(chapterKey);
        if (adapter != null) {
            adapter.setExpanded(expanded);
        }
    }

    private void togglePreface() {
        if (mMillionMode) {
            applyMode(false, true);
        }
        if (!mHasPreface) {
            insertPrefaceInternal(true);
        } else {
            removePrefaceInternal();
        }
        refreshScrubberSections();
        updateControlLabels();
        updateStatus();
    }

    private void insertPrefaceInternal(final boolean scrollToTop) {
        if (mHasPreface) {
            return;
        }
        installChapter(0, EditorialIssueModels.prefaceChapter(getResources()));
        mHasPreface = true;
        if (scrollToTop && mList != null) {
            mList.scrollToPositionWithOffset(0, 0);
        }
    }

    private void removePrefaceInternal() {
        if (!mHasPreface) {
            return;
        }
        if (mIssueAdapter.getSectionCount() > 0) {
            final EditorialChapterAdapter first =
                    (EditorialChapterAdapter) mIssueAdapter.getSectionAdapter(0);
            if (first.getChapterKey() == EditorialIssueModels.CH_PREFACE) {
                mIssueAdapter.removeSection(0);
                mChapterAdapters.remove(EditorialIssueModels.CH_PREFACE);
            }
        }
        mHasPreface = false;
    }

    private void toggleAllChapters() {
        if (mMillionMode) {
            applyMode(false, true);
        }
        final boolean targetExpanded = !hasAnyExpandedChapter();
        for (int index = 0; index < mIssueAdapter.getSectionCount(); index++) {
            final EditorialChapterAdapter adapter =
                    (EditorialChapterAdapter) mIssueAdapter.getSectionAdapter(index);
            setChapterExpanded(adapter.getChapterKey(), targetExpanded);
        }
        refreshScrubberSections();
        updateControlLabels();
        updateStatus();
    }

    private boolean hasAnyExpandedChapter() {
        for (int index = 0; index < mIssueAdapter.getSectionCount(); index++) {
            final EditorialChapterAdapter adapter =
                    (EditorialChapterAdapter) mIssueAdapter.getSectionAdapter(index);
            if (mIssueAdapter.isSectionExpanded(adapter.getChapterKey())) {
                return true;
            }
        }
        return false;
    }

    private void jumpToFeature() {
        if (mMillionMode) {
            applyMode(false, true);
        }
        if (!mIssueAdapter.isSectionExpanded(EditorialIssueModels.FEATURE_CHAPTER_KEY)) {
            setChapterExpanded(EditorialIssueModels.FEATURE_CHAPTER_KEY, true);
            refreshScrubberSections();
            updateControlLabels();
        }
        final int chapterStart = mSections.startForKey(EditorialIssueModels.FEATURE_CHAPTER_KEY);
        if (chapterStart < 0) {
            return;
        }
        final int targetPosition =
                chapterStart + EditorialIssueModels.FEATURE_ARTICLE_LOCAL_POSITION;
        if (targetPosition < mIssueAdapter.getCount()) {
            mList.scrollToPositionWithOffset(targetPosition, 0);
            mScrubber.showPosition(targetPosition);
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
            mList.setAdapter(mIssueAdapter);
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
        if (resetChrome && mChromeTracker != null) {
            mChromeTracker.reset();
        }
        refreshScrubberSections();
        updateControlLabels();
        updateStatus();
    }

    private void jumpTo750k() {
        if (!mMillionMode) {
            applyMode(true, true);
        }
        mList.scrollToPositionWithOffset(JUMP_750K_POSITION, 0);
        mScrubber.showPosition(JUMP_750K_POSITION);
        final long liveOffset = mList.getScrollOffsetPixels();
        final long expectedOffset =
                (long) JUMP_750K_POSITION
                        * ((long) mMillionAdapter.getRowHeight() + mCellSpacingPx);
        final long displayedOffset =
                liveOffset != AbstractAdapterView.UNKNOWN_SCROLL_OFFSET
                        ? liveOffset
                        : expectedOffset;
        mStatus.setText(
                getString(
                        R.string.editorial_status_survey,
                        JUMP_750K_POSITION,
                        EditorialMillionAdapter.SURVEY_COUNT,
                        displayedOffset));
    }

    private void scrollBackToTop() {
        mList.scrollToPositionWithOffset(0, 0);
        if (mChromeTracker != null) {
            mChromeTracker.reset();
        }
        mScrubber.showPosition(0);
        updateStatus();
    }

    private void refreshScrubberSections() {
        if (mMillionMode) {
            showSurveyMilestones();
        } else {
            showChapterSections();
        }
    }

    private void showSurveyMilestones() {
        mSections = SURVEY_INDEX;
        final String[] labels = getResources().getStringArray(R.array.editorial_survey_milestones);
        final int count = Math.min(labels.length, SURVEY_MILESTONE_POSITIONS.length);
        final List<SectionScrubber.Section> milestones = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            milestones.add(
                    new SectionScrubber.Section(
                            SURVEY_SCRUB_KEY_BASE + index,
                            labels[index],
                            mSections.startAt(index)));
        }
        mScrubber.setSections(milestones);
    }

    private void showChapterSections() {
        final int count = mIssueAdapter.getSectionCount();
        final int[] keys = new int[count];
        final int[] rows = new int[count];
        final String[] titles = new String[count];
        for (int index = 0; index < count; index++) {
            final EditorialChapterAdapter adapter =
                    (EditorialChapterAdapter) mIssueAdapter.getSectionAdapter(index);
            final int key = adapter.getChapterKey();
            keys[index] = key;
            titles[index] = adapter.getChapterTitle();
            rows[index] = mIssueAdapter.isSectionExpanded(key) ? adapter.getCount() : 1;
        }
        mSections = EditorialSectionIndex.chapters(keys, rows);
        final List<SectionScrubber.Section> sections = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            sections.add(
                    new SectionScrubber.Section(
                            keys[index], titles[index], mSections.startAt(index)));
        }
        mScrubber.setSections(sections);
    }

    private void updateControlLabels() {
        mAddPrefaceButton.setText(
                mHasPreface ? R.string.editorial_remove_preface : R.string.editorial_add_preface);
        mToggleAllButton.setText(
                hasAnyExpandedChapter()
                        ? R.string.editorial_collapse_all
                        : R.string.editorial_expand_all);
        mMillionToggleButton.setText(
                mMillionMode ? R.string.editorial_issue_mode : R.string.editorial_million_mode);
    }

    private void updateStatus() {
        if (mMillionMode) {
            final int position = Math.max(0, mList.getFirstVisiblePosition());
            final long offset = mList.getScrollOffsetPixels();
            final long displayedOffset =
                    offset != AbstractAdapterView.UNKNOWN_SCROLL_OFFSET
                            ? offset
                            : (long) position
                                    * ((long) mMillionAdapter.getRowHeight() + mCellSpacingPx);
            mStatus.setText(
                    getString(
                            R.string.editorial_status_survey,
                            position,
                            EditorialMillionAdapter.SURVEY_COUNT,
                            displayedOffset));
            return;
        }
        final int chapters = mIssueAdapter.getSectionCount();
        final int rows = mIssueAdapter.getCount();
        final long offset = mList.getScrollOffsetPixels();
        if (offset != AbstractAdapterView.UNKNOWN_SCROLL_OFFSET) {
            mStatus.setText(
                    getString(R.string.editorial_status_issue_offset, chapters, rows, offset));
        } else {
            mStatus.setText(getString(R.string.editorial_status_issue, chapters, rows));
        }
    }

    private void applyChromeState(final float collapseProgress, final boolean chromeVisible) {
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

    private void onViewportUpdated(final ViewportState state) {
        final int firstVisible = state.getFirstVisiblePosition();
        if (firstVisible >= 0) {
            mScrubber.showPosition(firstVisible);
        }
        if (mMillionMode) {
            final long offset = state.getScrollOffsetPixels();
            if (offset != AbstractAdapterView.UNKNOWN_SCROLL_OFFSET) {
                mStatus.setText(
                        getString(
                                R.string.editorial_status_survey,
                                Math.max(0, firstVisible),
                                state.getItemCount(),
                                offset));
            }
        } else {
            updateStatus();
        }
    }

    private void onScrubbedTo(final SectionScrubber.Section section) {
        final int target = section.getFirstPosition();
        if (target >= 0) {
            mList.scrollToPositionWithOffset(target, 0);
            updateStatus();
        }
    }

    private static final class ControlClickListener implements View.OnClickListener {
        private final EditorialIssueActivity mActivity;

        private ControlClickListener(final EditorialIssueActivity activity) {
            mActivity = activity;
        }

        @Override
        public void onClick(final View view) {
            mActivity.onControlClicked(view);
        }
    }

    private static final class HeaderToggleListener
            implements EditorialChapterAdapter.OnHeaderClickListener {
        private final EditorialIssueActivity mActivity;

        private HeaderToggleListener(final EditorialIssueActivity activity) {
            mActivity = activity;
        }

        @Override
        public void onChapterHeaderClicked(final int chapterKey) {
            mActivity.onChapterHeaderClicked(chapterKey);
        }
    }

    private static final class RowItemClickListener implements AdapterView.OnItemClickListener {
        private final EditorialIssueActivity mActivity;

        private RowItemClickListener(final EditorialIssueActivity activity) {
            mActivity = activity;
        }

        @Override
        public void onItemClick(
                final AdapterView<?> parent, final View view, final int position, final long id) {
            mActivity.onListItemClicked(position);
        }
    }

    private static final class ChromeStateListener
            implements CollapsingChromeTracker.OnChromeStateChangedListener {
        private final EditorialIssueActivity mActivity;

        private ChromeStateListener(final EditorialIssueActivity activity) {
            mActivity = activity;
        }

        @Override
        public void onChromeStateChanged(
                final float collapseProgress, final boolean chromeVisible) {
            mActivity.applyChromeState(collapseProgress, chromeVisible);
        }
    }

    private static final class ScrubListener implements SectionScrubber.OnSectionScrubListener {
        private final EditorialIssueActivity mActivity;

        private ScrubListener(final EditorialIssueActivity activity) {
            mActivity = activity;
        }

        @Override
        public void onScrubTo(final SectionScrubber.Section section) {
            mActivity.onScrubbedTo(section);
        }
    }

    private static final class ViewportListener implements OnViewportChangedListener {
        private final EditorialIssueActivity mActivity;

        private ViewportListener(final EditorialIssueActivity activity) {
            mActivity = activity;
        }

        @Override
        public void onViewportChanged(final View host, final ViewportState state) {
            mActivity.onViewportUpdated(state);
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
