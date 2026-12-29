// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.time.Duration;
import java.util.Locale;
import mobi.parchment.adpf.AdpfWorkloadHintSink;
import mobi.parchment.data.EditorialIssueModels;
import mobi.parchment.generated.EditorialArticleRowFactory;
import mobi.parchment.generated.EditorialChapterHeaderFactory;
import mobi.parchment.generated.EditorialSurveyRowFactory;
import mobi.parchment.sample.R;
import mobi.parchment.ui.feature.editorial.EditorialMillionAdapter;
import mobi.parchment.ui.widget.CoastImage;
import mobi.parchment.widget.adapterview.CollapsingChromeTracker;
import mobi.parchment.widget.adapterview.SectionAdapter;
import mobi.parchment.widget.adapterview.SectionScrubber;
import mobi.parchment.widget.adapterview.TypedViewFactory;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.fakes.RoboMenuItem;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "en-rUS-w360dp-h720dp-mdpi")
public final class EditorialIssueTest {
    private static final int INITIAL_CHAPTERS = 4;
    private static final int ROWS_PER_DEFAULT_CHAPTER = 6;
    private static final int INITIAL_TOTAL_ROWS = INITIAL_CHAPTERS * ROWS_PER_DEFAULT_CHAPTER;
    private static final int PREFACE_ROWS = 4;

    private ActivityController<EditorialIssueActivity> mScreen;
    private ListView<?> mList;

    @Before
    public void openIssue() {
        mScreen = Robolectric.buildActivity(EditorialIssueActivity.class).setup();
        settle();
    }

    @After
    public void closeIssue() {
        mScreen.close();
    }

    @Test
    public void chapterHeaderTapCollapsesAndExpandsKeepingFirstRowHeader() {
        final EditorialIssueActivity activity = mScreen.get();
        final SectionAdapter issue = activity.issueAdapter();
        assertThat(issue.getSectionCount()).isEqualTo(INITIAL_CHAPTERS);
        assertThat(mList.getCount()).isEqualTo(INITIAL_TOTAL_ROWS);
        assertThat(issue.getSectionCollapseMode(EditorialIssueModels.CH_TIDES))
                .isEqualTo(SectionAdapter.CollapseMode.KEEP_FIRST_ROW_HEADER);
        assertThat(issue.isSectionExpanded(EditorialIssueModels.CH_TIDES)).isTrue();

        final View firstHeader = mList.getChildAt(0);
        assertThat(
                        firstHeader
                                .<TextView>findViewById(R.id.editorial_chapter_header_state)
                                .getText()
                                .toString())
                .isEqualTo(activity.getString(R.string.editorial_chapter_state_expanded, 5));

        firstHeader.performClick();
        settle();

        assertThat(issue.isSectionExpanded(EditorialIssueModels.CH_TIDES)).isFalse();
        assertThat(mList.getCount()).isEqualTo(INITIAL_TOTAL_ROWS - 5);
        assertThat(
                        mList.getChildAt(0)
                                .<TextView>findViewById(R.id.editorial_chapter_header_state)
                                .getText()
                                .toString())
                .isEqualTo(activity.getString(R.string.editorial_chapter_state_collapsed, 5));
        assertThat(
                        mList.getChildAt(1)
                                .<TextView>findViewById(R.id.editorial_chapter_header_title)
                                .getText()
                                .toString())
                .isEqualTo(activity.getString(R.string.editorial_chapter_headlands_title));

        mList.getChildAt(0).performClick();
        settle();

        assertThat(issue.isSectionExpanded(EditorialIssueModels.CH_TIDES)).isTrue();
        assertThat(mList.getCount()).isEqualTo(INITIAL_TOTAL_ROWS);

        activity.findViewById(R.id.editorial_toggle_all).performClick();
        settle();
        assertThat(mList.getCount()).isEqualTo(INITIAL_CHAPTERS);
        assertThat(issue.isSectionExpanded(EditorialIssueModels.CH_HARBOURS)).isFalse();

        activity.findViewById(R.id.editorial_toggle_all).performClick();
        settle();
        assertThat(mList.getCount()).isEqualTo(INITIAL_TOTAL_ROWS);
        assertThat(issue.isSectionExpanded(EditorialIssueModels.CH_HARBOURS)).isTrue();
    }

    @Test
    public void expandedStateAndDynamicPrefaceSurviveRecreation() {
        final EditorialIssueActivity activity = mScreen.get();
        activity.findViewById(R.id.editorial_add_preface).performClick();
        settle();
        assertThat(activity.hasPreface()).isTrue();
        assertThat(mList.getCount()).isEqualTo(INITIAL_TOTAL_ROWS + PREFACE_ROWS);

        final SectionAdapter issue = activity.issueAdapter();
        issue.setSectionExpanded(EditorialIssueModels.CH_TIDES, false);
        issue.setSectionExpanded(EditorialIssueModels.CH_LIGHTHOUSES, false);
        settle();
        final int expectedCount = PREFACE_ROWS + 1 + 6 + 1 + 6;
        assertThat(mList.getCount()).isEqualTo(expectedCount);

        mScreen.recreate();
        settle();

        final EditorialIssueActivity restored = mScreen.get();
        final SectionAdapter restoredIssue = restored.issueAdapter();
        assertThat(restored.hasPreface()).isTrue();
        assertThat(restoredIssue.isSectionExpanded(EditorialIssueModels.CH_PREFACE)).isTrue();
        assertThat(restoredIssue.isSectionExpanded(EditorialIssueModels.CH_TIDES)).isFalse();
        assertThat(restoredIssue.isSectionExpanded(EditorialIssueModels.CH_HEADLANDS)).isTrue();
        assertThat(restoredIssue.isSectionExpanded(EditorialIssueModels.CH_LIGHTHOUSES)).isFalse();
        assertThat(restoredIssue.isSectionExpanded(EditorialIssueModels.CH_HARBOURS)).isTrue();
        assertThat(mList.getCount()).isEqualTo(expectedCount);
    }

    @Test
    public void collapsingChromeDrivesHeroBannerAndFloatingBarVisibility() {
        final EditorialIssueActivity activity = mScreen.get();
        final CollapsingChromeTracker tracker = activity.chromeTracker();
        final View heroBanner = activity.findViewById(R.id.editorial_hero_banner);
        final View floatingBar = activity.findViewById(R.id.editorial_floating_bar);

        assertThat(tracker.isSnapHeaderToNearestEdge()).isTrue();
        assertThat(tracker.getCollapseProgress()).isZero();
        assertThat(tracker.isChromeVisible()).isTrue();
        assertThat(heroBanner.getAlpha()).isEqualTo(1f);
        assertThat(heroBanner.getTranslationY()).isZero();
        assertThat(floatingBar.getVisibility()).isEqualTo(View.VISIBLE);

        assertThat(mList.scrollByPixels(140)).isEqualTo(140);
        settle();

        assertThat(tracker.getCollapseProgress()).isEqualTo(1f);
        assertThat(tracker.isChromeVisible()).isFalse();
        assertThat(heroBanner.getAlpha()).isZero();
        assertThat(heroBanner.getTranslationY()).isNegative();
        assertThat(floatingBar.getVisibility()).isEqualTo(View.GONE);

        assertThat(mList.scrollByPixels(-40)).isEqualTo(-40);
        settle();

        assertThat(tracker.isChromeVisible()).isTrue();
        assertThat(floatingBar.getVisibility()).isEqualTo(View.VISIBLE);
        assertThat(floatingBar.getAlpha()).isEqualTo(1f);

        activity.findViewById(R.id.editorial_floating_top).performClick();
        settle();

        assertThat(mList.getFirstVisiblePosition()).isZero();
        assertThat(tracker.getCollapseProgress()).isZero();
        assertThat(heroBanner.getAlpha()).isEqualTo(1f);
        assertThat(heroBanner.getTranslationY()).isZero();
        assertThat(floatingBar.getVisibility()).isEqualTo(View.VISIBLE);
    }

    @Test
    public void sectionScrubberTracksPrefaceInsertAndJumpFeatureAutoExpandsCollapsedChapter() {
        final EditorialIssueActivity activity = mScreen.get();
        final SectionScrubber scrubber = activity.findViewById(R.id.editorial_scrubber);
        assertThat(mList.getHapticDetentConfig()).isNotNull();
        assertThat(mList.getHapticDetentConfig().isEnabled()).isTrue();

        assertThat(scrubber.scrubToKey(EditorialIssueModels.CH_LIGHTHOUSES)).isTrue();
        settle();
        assertThat(mList.getFirstVisiblePosition()).isEqualTo(12);

        activity.findViewById(R.id.editorial_add_preface).performClick();
        settle();
        assertThat(activity.hasPreface()).isTrue();
        assertThat(scrubber.scrubToKey(EditorialIssueModels.CH_LIGHTHOUSES)).isTrue();
        settle();
        assertThat(mList.getFirstVisiblePosition()).isEqualTo(PREFACE_ROWS + 12);

        activity.issueAdapter().setSectionExpanded(EditorialIssueModels.CH_LIGHTHOUSES, false);
        mList.scrollToPositionWithOffset(0, 0);
        settle();
        assertThat(activity.issueAdapter().isSectionExpanded(EditorialIssueModels.CH_LIGHTHOUSES))
                .isFalse();

        activity.findViewById(R.id.editorial_jump_feature).performClick();
        settle();

        assertThat(activity.issueAdapter().isSectionExpanded(EditorialIssueModels.CH_LIGHTHOUSES))
                .isTrue();
        assertThat(mList.getFirstVisiblePosition())
                .isEqualTo(PREFACE_ROWS + 12 + EditorialIssueModels.FEATURE_ARTICLE_LOCAL_POSITION);
    }

    @Test
    public void millionRowSurveyModeAndJump750kReportExact64BitPixelOffset() {
        final EditorialIssueActivity activity = mScreen.get();
        final EditorialMillionAdapter million = activity.millionAdapter();
        assertThat(million.getCount()).isEqualTo(1_000_000);
        assertThat(million.hasStableIds()).isTrue();
        assertThat(million.positionForStableId(750_000L)).isEqualTo(750_000);
        assertThat(million.positionForStableId(-1L)).isEqualTo(-1);
        assertThat(million.positionForStableId(1_000_000L)).isEqualTo(-1);
        assertThat(million.getFixedItemExtent(mList, false)).isZero();
        assertThat(million.getFixedItemExtent(mList, true)).isEqualTo(million.getRowHeight());

        activity.findViewById(R.id.editorial_jump_750k).performClick();
        settle();

        assertThat(activity.isMillionMode()).isTrue();
        assertThat(mList.isFlingLayerCachingEnabled()).isTrue();
        assertThat(mList.getCount()).isEqualTo(1_000_000);
        assertThat(mList.getFirstVisiblePosition())
                .isEqualTo(EditorialIssueActivity.JUMP_750K_POSITION);

        final int spacing = activity.getResources().getDimensionPixelSize(R.dimen.suite_space_xs);
        final long expectedOffset =
                (long) EditorialIssueActivity.JUMP_750K_POSITION
                        * ((long) million.getRowHeight() + spacing);
        assertThat(mList.getScrollOffsetPixels()).isEqualTo(expectedOffset);

        final TextView status = activity.findViewById(R.id.editorial_status);
        final String formattedOffset = String.format(Locale.US, "%,d px", expectedOffset);
        assertThat(status.getText().toString()).contains("750,000", "1,000,000", formattedOffset);
        final TextView firstIndex = mList.getChildAt(0).findViewById(R.id.editorial_survey_index);
        assertThat(firstIndex.getText().toString()).isEqualTo("#750,000");

        activity.findViewById(R.id.editorial_million_toggle).performClick();
        settle();

        assertThat(activity.isMillionMode()).isFalse();
        assertThat(mList.isFlingLayerCachingEnabled()).isFalse();
        assertThat(mList.getCount()).isEqualTo(INITIAL_TOTAL_ROWS);
    }

    @Test
    public void compiledFactoriesMatchInflatedEditorialLayouts() {
        final EditorialIssueActivity activity = mScreen.get();
        assertFactoryParity(
                activity,
                R.layout.editorial_chapter_header,
                EditorialChapterHeaderFactory.INSTANCE);
        assertFactoryParity(
                activity, R.layout.editorial_article_row, EditorialArticleRowFactory.INSTANCE);
        assertFactoryParity(
                activity, R.layout.editorial_survey_row, EditorialSurveyRowFactory.INSTANCE);

        final View compiledArticle =
                EditorialArticleRowFactory.INSTANCE.createView(activity, mList, 0);
        final View inflatedArticle =
                LayoutInflater.from(activity).inflate(R.layout.editorial_article_row, mList, false);
        assertThat(
                        compiledArticle
                                .<CoastImage>findViewById(R.id.editorial_article_art)
                                .getScaleType())
                .isEqualTo(ImageView.ScaleType.MATRIX)
                .isEqualTo(
                        inflatedArticle
                                .<CoastImage>findViewById(R.id.editorial_article_art)
                                .getScaleType());

        final View detachedHeader =
                EditorialChapterHeaderFactory.INSTANCE.createView(activity, null, 0);
        final View detachedArticle =
                EditorialArticleRowFactory.INSTANCE.createView(activity, null, 0);
        final View detachedSurvey =
                EditorialSurveyRowFactory.INSTANCE.createView(activity, null, 0);
        assertThat(detachedHeader).isInstanceOf(LinearLayout.class);
        assertThat(detachedArticle).isInstanceOf(LinearLayout.class);
        assertThat(detachedSurvey).isInstanceOf(LinearLayout.class);
    }

    @Test
    public void adpfWorkloadHintSinkDetachesAndClosesOnDestroy() {
        final EditorialIssueActivity activity = mScreen.get();
        final AdpfWorkloadHintSink sink = activity.adpfSink();
        assertThat(sink).isNotNull();
        assertThat(mList.getWorkloadHintSink()).isSameAs(sink);

        mScreen.pause().stop().destroy();

        assertThat(mList.getWorkloadHintSink()).isNull();
        assertThat(activity.adpfSink()).isNull();
        assertThat(sink.isActive()).isFalse();
    }

    @Test
    public void largeFontScaleLeavesRoomForEditorialListAndSurveyJump() {
        RuntimeEnvironment.setFontScale(2f);
        mScreen.recreate();
        settle();

        final EditorialIssueActivity activity = mScreen.get();
        assertThat(activity.getResources().getConfiguration().fontScale).isEqualTo(2f);
        assertThat(mList.getHeight()).isGreaterThan(160);
        assertThat(mList.getChildCount()).isGreaterThanOrEqualTo(2);
        assertThat(activity.findViewById(R.id.editorial_add_preface).getHeight())
                .isGreaterThanOrEqualTo(48);
        assertThat(activity.findViewById(R.id.editorial_toggle_all).getHeight())
                .isGreaterThanOrEqualTo(48);
        assertThat(activity.findViewById(R.id.editorial_jump_feature).getHeight())
                .isGreaterThanOrEqualTo(48);
        assertThat(activity.findViewById(R.id.editorial_million_toggle).getHeight())
                .isGreaterThanOrEqualTo(48);
        assertThat(activity.findViewById(R.id.editorial_jump_750k).getHeight())
                .isGreaterThanOrEqualTo(48);

        activity.findViewById(R.id.editorial_jump_750k).performClick();
        settle();
        assertThat(mList.getFirstVisiblePosition())
                .isEqualTo(EditorialIssueActivity.JUMP_750K_POSITION);
        assertThat(mList.getScrollOffsetPixels()).isPositive();
    }

    @Test
    public void onlyUpClosesEditorialIssue() {
        final EditorialIssueActivity activity = mScreen.get();
        assertThat(activity.onOptionsItemSelected(new RoboMenuItem(android.R.id.copy))).isFalse();
        assertThat(activity.isFinishing()).isFalse();
        assertThat(activity.onOptionsItemSelected(new RoboMenuItem(android.R.id.home))).isTrue();
        assertThat(activity.isFinishing()).isTrue();
    }

    private void assertFactoryParity(
            final EditorialIssueActivity activity,
            final int layoutRes,
            final TypedViewFactory factory) {
        final View inflated = LayoutInflater.from(activity).inflate(layoutRes, mList, false);
        final View compiled = factory.createView(activity, mList, 0);
        assertTreeParity(compiled, inflated);
        final int widthSpec = View.MeasureSpec.makeMeasureSpec(336, View.MeasureSpec.EXACTLY);
        final int heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        inflated.measure(widthSpec, heightSpec);
        compiled.measure(widthSpec, heightSpec);
        assertThat(compiled.getMeasuredWidth()).isEqualTo(inflated.getMeasuredWidth());
        assertThat(compiled.getMeasuredHeight()).isEqualTo(inflated.getMeasuredHeight());
    }

    private static void assertTreeParity(final View compiled, final View inflated) {
        assertThat(compiled.getClass()).isEqualTo(inflated.getClass());
        assertThat(compiled.getId()).isEqualTo(inflated.getId());
        assertThat(compiled.getPaddingLeft()).isEqualTo(inflated.getPaddingLeft());
        assertThat(compiled.getPaddingTop()).isEqualTo(inflated.getPaddingTop());
        assertThat(compiled.getPaddingRight()).isEqualTo(inflated.getPaddingRight());
        assertThat(compiled.getPaddingBottom()).isEqualTo(inflated.getPaddingBottom());
        assertThat(compiled.getImportantForAccessibility())
                .isEqualTo(inflated.getImportantForAccessibility());
        if (compiled instanceof TextView) {
            final TextView compiledText = (TextView) compiled;
            final TextView inflatedText = (TextView) inflated;
            assertThat(compiledText.getTextSize()).isEqualTo(inflatedText.getTextSize());
            assertThat(compiledText.getCurrentTextColor())
                    .isEqualTo(inflatedText.getCurrentTextColor());
            assertThat(compiledText.getMaxLines()).isEqualTo(inflatedText.getMaxLines());
        }
        if (compiled instanceof ViewGroup) {
            final ViewGroup compiledGroup = (ViewGroup) compiled;
            final ViewGroup inflatedGroup = (ViewGroup) inflated;
            assertThat(compiledGroup.getChildCount()).isEqualTo(inflatedGroup.getChildCount());
            for (int index = 0; index < compiledGroup.getChildCount(); index++) {
                assertTreeParity(compiledGroup.getChildAt(index), inflatedGroup.getChildAt(index));
            }
        }
    }

    private void settle() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
        mList = mScreen.get().findViewById(R.id.parchment_view);
    }
}
