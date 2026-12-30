// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import static org.junit.Assert.assertEquals;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeProvider;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import mobi.parchment.R;
import mobi.parchment.widget.adapterview.ParchmentViewTestFixtures;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
public final class ChapterAccessibilityTest {
    private final ChapterAccessibility mChapters = new ChapterAccessibility();
    private ActivityController<Activity> mController;

    @After
    public void tearDown() {
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    @Test
    @Config(sdk = 35)
    public void quickActionsAdvanceFromTheRequestedChapterAndReverseFromAClampedLastTitle() {
        final PatternChapterIndex index = sections(4, 3, 1);
        assertEquals(4, mChapters.request(index, 0, R.id.parchment_next_chapter));
        assertEquals(7, mChapters.request(index, 0, R.id.parchment_next_chapter));
        assertEquals(-1, mChapters.request(index, 0, R.id.parchment_next_chapter));
        assertEquals(7, mChapters.pending(index));
        final Activity activity = openActivity();
        final Heading heading = new Heading(activity);
        activity.setContentView(heading);
        mChapters.arrived(3, heading);
        assertEquals(1, heading.mTargetEvents);
        assertEquals(-1, mChapters.pending(index));
        assertEquals(-1, mChapters.request(index, 3, R.id.parchment_next_chapter));
        assertEquals(4, mChapters.request(index, 3, R.id.parchment_previous_chapter));
    }

    @Test
    public void anEditBetweenRequestAndLayoutDiscardsTheOldPositionAndResolvesNewChapters() {
        final PatternChapterIndex before = sections(4, 3, 1);
        final PatternChapterIndex after = sections(6, 0, 1);
        assertEquals(4, mChapters.request(before, 1, R.id.parchment_next_chapter));
        assertEquals(-1, mChapters.pending(after));
        assertEquals(6, mChapters.request(after, 1, R.id.parchment_next_chapter));
        mChapters.clear();
        assertEquals(-1, mChapters.pending(after));
        assertEquals(-1, mChapters.request(after, 1, R.id.parchment_previous_chapter));
    }

    @Test
    @Config(sdk = {24, 33})
    public void earlierReadersPreferTheAccessibleDescriptionThenTextAndSkipEmptyHeadings() {
        final Announcements parent = attachHeading();
        final Heading heading = parent.mHeading;
        heading.setContentDescription("Winter field notes");
        heading.mText = "Winter";
        mChapters.arrived(0, heading);
        heading.setContentDescription(null);
        heading.mText = "Autumn";
        mChapters.arrived(0, heading);
        heading.mText = "";
        mChapters.arrived(0, heading);
        assertEquals(Arrays.asList("Winter field notes", "Autumn"), parent.mAnnouncements);
        assertEquals(0, heading.mTargetEvents);
    }

    @Test
    @Config(sdk = 33)
    public void aProviderWithoutAHostNodeLeavesTheReachedHeadingSilent() {
        final Announcements parent = attachHeading();
        final Heading heading = parent.mHeading;
        heading.setAccessibilityDelegate(new MissingNode());
        mChapters.arrived(0, heading);
        assertEquals(Collections.emptyList(), parent.mAnnouncements);
        assertEquals(0, heading.mTargetEvents);
    }

    @Test
    @Config(sdk = {34, 35})
    public void readersWithTargetedScrollingReceiveOneTargetAndNoLegacySpeech() {
        final Announcements parent = attachHeading();
        final Heading heading = parent.mHeading;
        heading.setContentDescription("Winter field notes");
        mChapters.arrived(0, heading);
        assertEquals(Collections.emptyList(), parent.mAnnouncements);
        assertEquals(1, heading.mTargetEvents);
    }

    private Activity openActivity() {
        mController = Robolectric.buildActivity(Activity.class);
        return mController.setup().get();
    }

    private Announcements attachHeading() {
        final Activity activity = openActivity();
        final Announcements parent = new Announcements(activity);
        activity.setContentView(parent);
        shadowOf((AccessibilityManager) activity.getSystemService(Context.ACCESSIBILITY_SERVICE))
                .setEnabled(true);
        return parent;
    }

    private static final class MissingNode extends View.AccessibilityDelegate {
        @Override
        public AccessibilityNodeProvider getAccessibilityNodeProvider(final View host) {
            return new NoHostNodeProvider();
        }
    }

    private static final class NoHostNodeProvider extends AccessibilityNodeProvider {}

    private static PatternChapterIndex sections(final int a, final int b, final int c) {
        final GridPatternItemDefinition square = new GridPatternItemDefinition(0, 0, 1, 1);
        final GridPatternGroupDefinition group =
                new GridPatternGroupDefinition(true, Collections.singletonList(square));
        final SectionLayout heading = SectionLayout.rows().withHeader(20);
        return PatternChapterIndex.sections(
                new PatternChapterIndex.Template(true, Collections.singletonList(group)),
                new int[] {a, b, c},
                new SectionLayout[] {heading, heading, heading});
    }

    private static final class Heading extends View {
        private int mTargetEvents;
        private CharSequence mText;

        Heading(final Context context) {
            super(context);
        }

        @Override
        public void onInitializeAccessibilityNodeInfo(final AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setText(mText);
        }

        @Override
        public void sendAccessibilityEvent(final int event) {
            if (event == AccessibilityEvent.TYPE_VIEW_TARGETED_BY_SCROLL) mTargetEvents++;
            super.sendAccessibilityEvent(event);
        }
    }

    private static final class Announcements extends FrameLayout {
        private final List<String> mAnnouncements = new ArrayList<>();

        private final Heading mHeading;

        Announcements(final Context context) {
            super(context);
            mHeading = new Heading(context);
            addView(mHeading);
        }

        @Override
        public boolean requestSendAccessibilityEvent(
                final View child, final AccessibilityEvent event) {
            if (isLegacyAnnouncement(event)) mAnnouncements.add(event.getText().get(0).toString());
            return super.requestSendAccessibilityEvent(child, event);
        }

        @SuppressWarnings(
                "deprecation") // API 21–33 dispatch TYPE_ANNOUNCEMENT for chapter arrival.
        private static boolean isLegacyAnnouncement(final AccessibilityEvent event) {
            return event.getEventType() == AccessibilityEvent.TYPE_ANNOUNCEMENT;
        }
    }
}
