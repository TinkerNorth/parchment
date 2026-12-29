// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.app.ActionBar;
import android.app.Activity;
import android.os.Bundle;
import android.util.SparseArray;
import android.view.KeyEvent;
import android.view.MenuItem;
import android.view.View;
import android.widget.Adapter;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.bumptech.glide.Glide;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.adpf.AdpfWorkloadHintSink;
import mobi.parchment.generated.EditorialArticleRowFactory;
import mobi.parchment.generated.EditorialChapterHeaderFactory;
import mobi.parchment.generated.EditorialSurveyRowFactory;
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

public final class EditorialIssueActivity extends Activity {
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
    private boolean mTvMode;
    @Nullable private TvAudioFeedback mAudio;
    @Nullable private TvControllerHintBar mHintBar;
    private int mHandledKeyCode = KeyEvent.KEYCODE_UNKNOWN;

    @Override
    protected void onCreate(final Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_editorial_issue);
        setTitle(R.string.editorial_issue_title);
        mTvMode = TvMode.isTelevision(this);
        final ActionBar bar = getActionBar();
        if (bar != null) {
            if (mTvMode) {
                bar.hide();
            } else {
                bar.setDisplayHomeAsUpEnabled(true);
            }
        }
        mAudio = mTvMode ? new TvAudioFeedback(this) : null;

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

        mAsyncWarmer = new AsyncPoolWarmer(this);
        applyMode(mMillionMode, false);

        mAddPrefaceButton.setOnClickListener(mControlClickListener);
        mToggleAllButton.setOnClickListener(mControlClickListener);
        findViewById(R.id.editorial_jump_feature).setOnClickListener(mControlClickListener);
        mMillionToggleButton.setOnClickListener(mControlClickListener);
        findViewById(R.id.editorial_jump_750k).setOnClickListener(mControlClickListener);
        findViewById(R.id.editorial_floating_top).setOnClickListener(mControlClickListener);

        if (mTvMode) {
            applyTvCompactControlHeights();
            final LinearLayout root = findViewById(R.id.editorial_root);
            root.setPadding(0, 0, 0, 0);
            final int overscanH = TvMode.overscanHorizontalPx(this);
            final int overscanV = TvMode.overscanVerticalPx(this);
            mStatus.setPadding(overscanH, overscanV, overscanH, TvMode.dpPx(this, 2));
            for (int index = 1; index < root.getChildCount(); index++) {
                TvMode.applyHorizontalOverscanPadding(root.getChildAt(index));
            }
            if (mAudio != null) {
                mAudio.manageNavigationAudio(mList);
            }
            mHintBar = TvControllerHintBar.attachIfTv(root, R.string.tv_hint_editorial, mAudio);
        }
    }

    private void applyTvCompactControlHeights() {
        final int actionMinHeight = TvMode.dpPx(this, 36);
        final int[] actionIds = {
            R.id.editorial_add_preface,
            R.id.editorial_toggle_all,
            R.id.editorial_jump_feature,
            R.id.editorial_million_toggle,
            R.id.editorial_jump_750k
        };
        for (int index = 0; index < actionIds.length; index++) {
            final View button = findViewById(actionIds[index]);
            if (button instanceof Button) {
                ((Button) button).setMinHeight(actionMinHeight);
                button.setMinimumHeight(actionMinHeight);
            }
        }
        final int scrubberHeight = TvMode.dpPx(this, 32);
        mScrubber.setMinimumHeight(scrubberHeight);
        final android.view.ViewGroup.LayoutParams scrubberLp = mScrubber.getLayoutParams();
        if (scrubberLp != null) {
            scrubberLp.height = scrubberHeight;
            mScrubber.setLayoutParams(scrubberLp);
        }
        final View floatingTop = findViewById(R.id.editorial_floating_top);
        if (floatingTop instanceof Button) {
            final int floatingHeight = TvMode.dpPx(this, 44);
            ((Button) floatingTop).setMinHeight(floatingHeight);
            floatingTop.setMinimumHeight(floatingHeight);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (mAudio != null) {
            mAudio.onStart();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (mAudio != null) {
            mAudio.onResume();
        }
        if (mHintBar != null) {
            mHintBar.refreshSoundChip();
        }
    }

    @Override
    protected void onStop() {
        if (mAudio != null) {
            mAudio.onStop();
        }
        super.onStop();
    }

    @Override
    public void onTrimMemory(final int level) {
        super.onTrimMemory(level);
        Glide.get(this).trimMemory(level);
        if (level >= TRIM_MEMORY_UI_HIDDEN && mAsyncWarmer != null) {
            mAsyncWarmer.close();
            mAsyncWarmer = null;
        }
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        Glide.get(this).clearMemory();
    }

    @Override
    public boolean dispatchKeyEvent(final KeyEvent event) {
        final int keyCode = event.getKeyCode();
        final int action = event.getAction();
        if (action == KeyEvent.ACTION_UP && mHandledKeyCode == keyCode) {
            mHandledKeyCode = KeyEvent.KEYCODE_UNKNOWN;
            return true;
        }
        if (action == KeyEvent.ACTION_DOWN && event.hasNoModifiers()) {
            if (handleEditorialKeyDown(keyCode, event)) {
                mHandledKeyCode = keyCode;
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private boolean handleEditorialKeyDown(final int keyCode, final KeyEvent event) {
        final boolean repeating = event.getRepeatCount() > 0;
        if (keyCode == KeyEvent.KEYCODE_M) {
            if (!mTvMode || TvMode.isEditingText(this)) {
                return false;
            }
            if (!repeating && mAudio != null) {
                final boolean on = mAudio.toggleUserEnabled();
                if (mHintBar != null) {
                    mHintBar.refreshSoundChip();
                }
                if (on) {
                    mAudio.playSelectChime();
                }
            }
            return true;
        }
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

    private void stepSectionJump(final int delta) {
        final int currentPos = Math.max(0, mList.getFirstVisiblePosition());
        if (mMillionMode) {
            int currentIdx = 0;
            for (int index = 0; index < SURVEY_MILESTONE_POSITIONS.length; index++) {
                if (currentPos >= SURVEY_MILESTONE_POSITIONS[index]) {
                    currentIdx = index;
                }
            }
            final int nextIdx =
                    Math.max(
                            0, Math.min(SURVEY_MILESTONE_POSITIONS.length - 1, currentIdx + delta));
            final int target = SURVEY_MILESTONE_POSITIONS[nextIdx];
            mList.scrollToPositionWithOffset(target, 0);
            mScrubber.showPosition(target);
            updateStatus();
            if (mAudio != null) {
                mAudio.playFocusTick();
            }
            return;
        }
        final int sectionCount = mIssueAdapter.getSectionCount();
        if (sectionCount == 0) {
            return;
        }
        final int[] starts = new int[sectionCount];
        int offset = 0;
        int currentIdx = 0;
        for (int index = 0; index < sectionCount; index++) {
            starts[index] = offset;
            if (currentPos >= offset) {
                currentIdx = index;
            }
            final EditorialChapterAdapter adapter =
                    (EditorialChapterAdapter) mIssueAdapter.getSectionAdapter(index);
            final int key = adapter.getChapterKey();
            offset += mIssueAdapter.isSectionExpanded(key) ? adapter.getCount() : 1;
        }
        final int nextIdx = Math.max(0, Math.min(sectionCount - 1, currentIdx + delta));
        final int target = starts[nextIdx];
        mList.scrollToPositionWithOffset(target, 0);
        mScrubber.showPosition(target);
        updateStatus();
        if (mAudio != null) {
            mAudio.playFocusTick();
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
        if (mAudio != null) {
            mAudio.release();
            mAudio = null;
        }
        if (mChromeTracker != null) {
            mChromeTracker.close();
            mChromeTracker = null;
        }
        if (mAsyncWarmer != null) {
            mAsyncWarmer.close();
            mAsyncWarmer = null;
        }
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

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        return UpIsBack.handles(this, item) || super.onOptionsItemSelected(item);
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

    @Nullable
    TvAudioFeedback audioForTest() {
        return mAudio;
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
        final int chapterStart = chapterStartPosition(EditorialIssueModels.FEATURE_CHAPTER_KEY);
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
            final String[] labels =
                    getResources().getStringArray(R.array.editorial_survey_milestones);
            final int count = Math.min(labels.length, SURVEY_MILESTONE_POSITIONS.length);
            final List<SectionScrubber.Section> milestones = new ArrayList<>(count);
            for (int index = 0; index < count; index++) {
                milestones.add(
                        new SectionScrubber.Section(
                                SURVEY_SCRUB_KEY_BASE + index,
                                labels[index],
                                SURVEY_MILESTONE_POSITIONS[index]));
            }
            mScrubber.setSections(milestones);
            return;
        }
        final int sectionCount = mIssueAdapter.getSectionCount();
        final List<SectionScrubber.Section> sections = new ArrayList<>(sectionCount);
        int offset = 0;
        for (int index = 0; index < sectionCount; index++) {
            final EditorialChapterAdapter adapter =
                    (EditorialChapterAdapter) mIssueAdapter.getSectionAdapter(index);
            final int key = adapter.getChapterKey();
            sections.add(new SectionScrubber.Section(key, adapter.getChapterTitle(), offset));
            offset += mIssueAdapter.isSectionExpanded(key) ? adapter.getCount() : 1;
        }
        mScrubber.setSections(sections);
    }

    private int chapterStartPosition(final int chapterKey) {
        int offset = 0;
        for (int index = 0; index < mIssueAdapter.getSectionCount(); index++) {
            final EditorialChapterAdapter adapter =
                    (EditorialChapterAdapter) mIssueAdapter.getSectionAdapter(index);
            final int key = adapter.getChapterKey();
            if (key == chapterKey) {
                return offset;
            }
            offset += mIssueAdapter.isSectionExpanded(key) ? adapter.getCount() : 1;
        }
        return -1;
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
                mHeroSlot.post(mHeroSlot::requestLayout);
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
}
