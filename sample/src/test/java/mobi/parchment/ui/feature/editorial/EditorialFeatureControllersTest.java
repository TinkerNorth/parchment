// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.editorial;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Bundle;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.time.Duration;
import java.util.List;
import mobi.parchment.data.EditorialIssueModels;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.AsyncPoolWarmer;
import mobi.parchment.widget.adapterview.SectionScrubber;
import mobi.parchment.widget.adapterview.ViewportState;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "en-rUS-w360dp-h720dp-mdpi")
public final class EditorialFeatureControllersTest {

    @Test
    public void chapterAdapterCoversXmlFallbackStableIdsPayloadBindAndHeaderClicks() {
        try (final ActivityController<Activity> host =
                Robolectric.buildActivity(Activity.class).setup()) {
            final Activity activity = host.get();
            final List<EditorialIssueModels.Chapter> chapters =
                    EditorialIssueModels.defaultChapters(activity.getResources());
            final EditorialIssueModels.Chapter chapter = chapters.get(0);
            final RecordingHeaderClick listener = new RecordingHeaderClick();

            // Null view factories exercise XML inflation fallback cleanly.
            final EditorialChapterAdapter adapter =
                    new EditorialChapterAdapter(
                            activity.getResources(), chapter, null, null, listener);
            assertThat(adapter.getChapterKey()).isEqualTo(chapter.mKey);
            assertThat(adapter.getChapterTitle()).isEqualTo(chapter.mTitle);
            assertThat(adapter.isExpanded()).isTrue();
            assertThat(adapter.getViewTypeCount())
                    .isEqualTo(EditorialChapterAdapter.VIEW_TYPE_COUNT);
            assertThat(adapter.getItem(0)).isSameAs(chapter);
            assertThat(adapter.getItem(1)).isSameAs(chapter.mArticles.get(0));
            assertThat(adapter.getItemId(0)).isEqualTo(EditorialChapterAdapter.HEADER_STABLE_ID);
            assertThat(adapter.getItemId(1)).isEqualTo(chapter.mArticles.get(0).mId);
            assertThat(adapter.positionForStableId(EditorialChapterAdapter.HEADER_STABLE_ID))
                    .isZero();
            assertThat(adapter.positionForStableId(chapter.mArticles.get(0).mId)).isEqualTo(1);
            assertThat(adapter.positionForStableId(999_999L)).isEqualTo(-1);

            final FrameLayout parent = new FrameLayout(activity);
            assertThatThrownBy(() -> adapter.createView(activity, parent, 99))
                    .isInstanceOf(IllegalArgumentException.class);

            // Header bind + click relay + partial Boolean payload rebind.
            final View header = adapter.getView(0, null, parent);
            assertThat(header.performClick()).isTrue();
            assertThat(listener.mLastKey).isEqualTo(chapter.mKey);

            // Same expanded state is a no-op; toggling updates state.
            adapter.setExpanded(true);
            adapter.setExpanded(false);
            assertThat(adapter.isExpanded()).isFalse();
            final View partial = adapter.getView(0, header, parent, Boolean.FALSE);
            assertThat(partial).isSameAs(header);
            assertThat(
                            partial.<TextView>findViewById(R.id.editorial_chapter_header_state)
                                    .getText()
                                    .toString())
                    .isEqualTo(
                            activity.getString(
                                    R.string.editorial_chapter_state_collapsed,
                                    chapter.mArticles.size()));

            // Non-Boolean payload, null convertView, and article position fall through to full
            // bind.
            assertThat(adapter.getView(0, null, parent, Boolean.TRUE)).isNotSameAs(header);
            assertThat(adapter.getView(0, header, parent, "ignored")).isSameAs(header);
            final View article = adapter.getView(1, null, parent);
            assertThat(adapter.getView(1, article, parent, Boolean.TRUE)).isSameAs(article);

            // Null header listener clicks safely without throwing.
            final EditorialChapterAdapter silent =
                    new EditorialChapterAdapter(activity.getResources(), chapter, null, null, null);
            final View silentHeader = silent.getView(0, null, parent);
            assertThat(silentHeader.performClick()).isTrue();
        }
    }

    @Test
    public void chapterStoreHandlesDuplicatePrefaceRemovalUnknownKeysAndAllCollapsed() {
        try (final ActivityController<Activity> host =
                Robolectric.buildActivity(Activity.class).setup()) {
            final Activity activity = host.get();
            final EditorialChapterStore store =
                    new EditorialChapterStore(activity.getResources(), new RecordingHeaderClick());
            assertThat(store.hasPreface()).isFalse();
            assertThat(store.hasAnyExpandedChapter()).isTrue();

            // removePreface when absent is a no-op.
            store.removePreface();
            assertThat(store.hasPreface()).isFalse();

            // insertPreface returns true first time, false on duplicate call.
            assertThat(store.insertPreface()).isTrue();
            assertThat(store.insertPreface()).isFalse();
            assertThat(store.hasPreface()).isTrue();
            assertThat(store.adapter().getSectionCount()).isEqualTo(5);

            // removePreface removes the preface section cleanly.
            store.removePreface();
            assertThat(store.hasPreface()).isFalse();
            assertThat(store.adapter().getSectionCount()).isEqualTo(4);

            // Unknown chapter key throws IllegalArgumentException from SectionAdapter.
            assertThatThrownBy(() -> store.setChapterExpanded(999_999, false))
                    .isInstanceOf(IllegalArgumentException.class);

            // toggleAllChapters collapses all (hasAnyExpandedChapter -> false), then re-expands.
            assertThat(store.toggleAllChapters()).isFalse();
            assertThat(store.hasAnyExpandedChapter()).isFalse();
            assertThat(store.toggleAllChapters()).isTrue();
            assertThat(store.hasAnyExpandedChapter()).isTrue();

            // restoreState with false + null bundle is a clean no-op.
            store.restoreState(false, null);
            assertThat(store.hasPreface()).isFalse();
        }
    }

    @Test
    public void issueControllerCoversKeysItemClicksMillionTransitionsViewportAndClose() {
        try (final ActivityController<Activity> host =
                Robolectric.buildActivity(Activity.class).setup()) {
            final Activity activity = host.get();
            activity.setContentView(R.layout.activity_editorial_issue);
            final AsyncPoolWarmer warmer = new AsyncPoolWarmer(activity);
            final EditorialIssueController controller =
                    new EditorialIssueController(activity, warmer, false, null, null);
            try {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
                final ListView<?> list = activity.findViewById(R.id.parchment_view);
                final TextView status = activity.findViewById(R.id.editorial_status);

                // Repeating keys are consumed without side effects.
                assertThat(
                                controller.handleKeyDown(
                                        KeyEvent.KEYCODE_BUTTON_L1,
                                        repeat(KeyEvent.KEYCODE_BUTTON_L1)))
                        .isTrue();
                assertThat(
                                controller.handleKeyDown(
                                        KeyEvent.KEYCODE_BUTTON_R1,
                                        repeat(KeyEvent.KEYCODE_BUTTON_R1)))
                        .isTrue();
                assertThat(
                                controller.handleKeyDown(
                                        KeyEvent.KEYCODE_BUTTON_Y,
                                        repeat(KeyEvent.KEYCODE_BUTTON_Y)))
                        .isTrue();
                assertThat(
                                controller.handleKeyDown(
                                        KeyEvent.KEYCODE_BUTTON_X,
                                        repeat(KeyEvent.KEYCODE_BUTTON_X)))
                        .isTrue();
                assertThat(controller.isMillionMode()).isFalse();
                // Unhandled key returns false.
                assertThat(
                                controller.handleKeyDown(
                                        KeyEvent.KEYCODE_MENU, down(KeyEvent.KEYCODE_MENU)))
                        .isFalse();

                // CHANNEL_UP steps forward, CHANNEL_DOWN steps back, extra L1 at 0 hits step < 0.
                assertThat(
                                controller.handleKeyDown(
                                        KeyEvent.KEYCODE_CHANNEL_UP,
                                        down(KeyEvent.KEYCODE_CHANNEL_UP)))
                        .isTrue();
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
                assertThat(list.getFirstVisiblePosition()).isGreaterThan(0);
                assertThat(
                                controller.handleKeyDown(
                                        KeyEvent.KEYCODE_CHANNEL_DOWN,
                                        down(KeyEvent.KEYCODE_CHANNEL_DOWN)))
                        .isTrue();
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
                assertThat(list.getFirstVisiblePosition()).isZero();
                assertThat(
                                controller.handleKeyDown(
                                        KeyEvent.KEYCODE_BUTTON_L1,
                                        down(KeyEvent.KEYCODE_BUTTON_L1)))
                        .isTrue();
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
                assertThat(list.getFirstVisiblePosition()).isZero();

                // Clicking out-of-bounds positions is ignored; clicking chapter collapses; clicking
                // article updates status text.
                controller.onListItemClicked(-1);
                controller.onListItemClicked(controller.issueAdapter().getCount());
                controller.onListItemClicked(1);
                assertThat(status.getText().toString()).isNotEmpty();
                controller.onListItemClicked(0);
                assertThat(
                                controller
                                        .issueAdapter()
                                        .isSectionExpanded(EditorialIssueModels.CH_TIDES))
                        .isFalse();
                controller.onListItemClicked(0);
                assertThat(
                                controller
                                        .issueAdapter()
                                        .isSectionExpanded(EditorialIssueModels.CH_TIDES))
                        .isTrue();

                // BUTTON_X in issue mode jumps to feature; BUTTON_Y switches to million mode;
                // BUTTON_X in million mode jumps to 750K.
                assertThat(
                                controller.handleKeyDown(
                                        KeyEvent.KEYCODE_BUTTON_X, down(KeyEvent.KEYCODE_BUTTON_X)))
                        .isTrue();
                assertThat(controller.isMillionMode()).isFalse();
                assertThat(
                                controller.handleKeyDown(
                                        KeyEvent.KEYCODE_BUTTON_Y, down(KeyEvent.KEYCODE_BUTTON_Y)))
                        .isTrue();
                assertThat(controller.isMillionMode()).isTrue();
                assertThat(
                                controller.handleKeyDown(
                                        KeyEvent.KEYCODE_BUTTON_X, down(KeyEvent.KEYCODE_BUTTON_X)))
                        .isTrue();
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
                assertThat(list.getFirstVisiblePosition())
                        .isEqualTo(EditorialIssueController.JUMP_750K_POSITION);

                // Chapter header and item clicks in million mode are safely ignored.
                controller.onChapterHeaderClicked(EditorialIssueModels.CH_TIDES);
                controller.onListItemClicked(0);

                // onControlClicked while in million mode switches back for preface / toggleAll /
                // jumpFeature, and ignores unknown control id.
                activity.findViewById(R.id.editorial_add_preface).performClick();
                assertThat(controller.isMillionMode()).isFalse();
                assertThat(controller.hasPreface()).isTrue();
                // Clicking add_preface again removes preface.
                activity.findViewById(R.id.editorial_add_preface).performClick();
                assertThat(controller.hasPreface()).isFalse();

                activity.findViewById(R.id.editorial_million_toggle).performClick();
                assertThat(controller.isMillionMode()).isTrue();
                activity.findViewById(R.id.editorial_toggle_all).performClick();
                assertThat(controller.isMillionMode()).isFalse();

                activity.findViewById(R.id.editorial_million_toggle).performClick();
                assertThat(controller.isMillionMode()).isTrue();
                activity.findViewById(R.id.editorial_jump_feature).performClick();
                assertThat(controller.isMillionMode()).isFalse();

                final View unknown = new View(activity);
                unknown.setId(999_999);
                controller.onControlClicked(unknown);

                // onScrubbedTo with negative target is ignored.
                controller.onScrubbedTo(new SectionScrubber.Section(1L, "Invalid", -1));

                // Viewport updates handle EMPTY state in both issue and million modes.
                controller.onViewportUpdated(ViewportState.EMPTY);
                activity.findViewById(R.id.editorial_million_toggle).performClick();
                controller.onViewportUpdated(ViewportState.EMPTY);

                final Bundle saved = new Bundle();
                controller.saveState(saved);
                assertThat(saved.getBoolean("editorialMillionMode")).isTrue();

                // Double close is idempotent.
                controller.close();
                controller.close();
                assertThat(controller.adpfSink()).isNull();
            } finally {
                controller.close();
                warmer.close();
            }
        }
    }

    @Test
    public void editorialIssueChromeCoversUnknownOffsetFallbacksAndIdempotentClose() {
        try (final ActivityController<Activity> host =
                Robolectric.buildActivity(Activity.class).setup()) {
            final Activity activity = host.get();
            activity.setContentView(R.layout.activity_editorial_issue);
            final ListView<android.widget.Adapter> list =
                    activity.findViewById(R.id.parchment_view);
            final TextView status = activity.findViewById(R.id.editorial_status);
            final EditorialIssueChrome chrome =
                    new EditorialIssueChrome(activity, list, false, new NoOpChromeCallbacks());
            chrome.showIssueStatus(4, 24, AbstractAdapterView.UNKNOWN_SCROLL_OFFSET);
            assertThat(status.getText().toString()).contains("4", "24");

            chrome.showSurveyStatusWithFallback(
                    10, 1_000_000, AbstractAdapterView.UNKNOWN_SCROLL_OFFSET, 80);
            assertThat(status.getText().toString()).contains("10");

            chrome.close();
            chrome.resetChrome();
            chrome.close();
        }
    }

    private static KeyEvent down(final int keyCode) {
        return new KeyEvent(KeyEvent.ACTION_DOWN, keyCode);
    }

    private static KeyEvent repeat(final int keyCode) {
        return new KeyEvent(0L, 10L, KeyEvent.ACTION_DOWN, keyCode, 1);
    }

    private static final class RecordingHeaderClick
            implements EditorialChapterAdapter.OnHeaderClickListener {
        private int mLastKey = -1;

        @Override
        public void onChapterHeaderClicked(final int chapterKey) {
            mLastKey = chapterKey;
        }
    }

    private static final class NoOpChromeCallbacks implements EditorialIssueChrome.Callbacks {
        @Override
        public void onControlClicked(final View control) {}

        @Override
        public void onScrubbedTo(final SectionScrubber.Section section) {}
    }
}
