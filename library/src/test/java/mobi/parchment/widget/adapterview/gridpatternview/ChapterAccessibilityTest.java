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
import android.widget.FrameLayout;
import java.util.Collections;
import mobi.parchment.R;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
public final class ChapterAccessibilityTest {
    private final ChapterAccessibility mChapters = new ChapterAccessibility();

    @Test
    @Config(sdk = 35)
    public void quickActionsAdvanceFromTheRequestedChapterAndReverseFromAClampedLastTitle() {
        final PatternChapterIndex index = sections(4, 3, 1);
        assertEquals(4, mChapters.request(index, 0, R.id.parchment_next_chapter));
        assertEquals(7, mChapters.request(index, 0, R.id.parchment_next_chapter));
        assertEquals(-1, mChapters.request(index, 0, R.id.parchment_next_chapter));
        assertEquals(7, mChapters.pending(index));
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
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
    @Config(sdk = 24)
    public void earlierReadersReceiveTheReachedHeadingsRealLabel() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final Heading heading = new Heading(activity);
        final Announcements parent = new Announcements(activity);
        activity.setContentView(parent);
        parent.addView(heading);
        shadowOf((AccessibilityManager) activity.getSystemService(Context.ACCESSIBILITY_SERVICE))
                .setEnabled(true);
        heading.setContentDescription("Winter field notes");
        mChapters.arrived(0, heading);
        assertEquals("Winter field notes", parent.mAnnouncement);
        assertEquals(0, heading.mTargetEvents);
    }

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

        Heading(final Activity activity) {
            super(activity);
        }

        @Override
        public void sendAccessibilityEvent(final int event) {
            if (event == AccessibilityEvent.TYPE_VIEW_TARGETED_BY_SCROLL) mTargetEvents++;
            super.sendAccessibilityEvent(event);
        }
    }

    private static final class Announcements extends FrameLayout {
        private CharSequence mAnnouncement;

        Announcements(final Context context) {
            super(context);
        }

        @Override
        @SuppressWarnings("deprecation")
        public boolean requestSendAccessibilityEvent(
                final View child, final AccessibilityEvent event) {
            if (event.getEventType() == AccessibilityEvent.TYPE_ANNOUNCEMENT)
                mAnnouncement = event.getText().get(0);
            return super.requestSendAccessibilityEvent(child, event);
        }
    }
}
