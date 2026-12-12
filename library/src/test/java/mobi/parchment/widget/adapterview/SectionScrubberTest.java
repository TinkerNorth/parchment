// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import android.app.Activity;
import android.os.Bundle;
import android.os.Parcel;
import android.os.Parcelable;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.SeekBar;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import mobi.parchment.widget.adapterview.SectionScrubber.Section;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "mdpi")
public final class SectionScrubberTest {
    private final Activity mActivity = Robolectric.buildActivity(Activity.class).setup().get();
    private final SectionScrubber mBar = new SectionScrubber(mActivity);
    private final Requests mRequests = new Requests();
    private final Section mFirst = new Section(-70, "Autumn", 0);
    private final Section mMiddle = new Section(40, "Winter", 19000000);
    private final Section mLast = new Section(7, "Spring", 41000000);

    @Test
    public void distantKeysAndVisiblePositionsUseSeparateJumpAndFollowPaths() {
        configure();
        mBar.showPosition(19000007);
        assertThat(mBar.getCurrentSection()).isSameAs(mMiddle);
        assertThat(mRequests.mPositions).isEmpty();
        assertThat(mBar.scrubToKey(7)).isTrue();
        assertThat(mBar.scrubToKey(900)).isFalse();
        assertThat(mBar.scrubToKey(-70)).isTrue();
        assertThat(mRequests.mPositions).containsExactly(41000000, 0);
    }

    @Test
    public void invalidReplacementLeavesTheExistingSnapshotIntact() {
        configure();
        final List<Section> entries = new ArrayList<>(Arrays.asList(mFirst, mLast));
        mBar.setSections(entries);
        entries.clear();
        rejects(Arrays.asList(mFirst, new Section(-70, "Again", 3)));
        rejects(Arrays.asList(mLast, mFirst));
        rejects(Arrays.asList(mFirst, new Section(8, "Overlap", 0)));
        assertThat(mBar.scrubToKey(7)).isTrue();
        assertThat(mRequests.mPositions).containsExactly(41000000);
    }

    @Test
    public void aStationaryFingerFollowsItsKeyThroughReorderAndSkipsAnEmptiedTarget() {
        configure();
        touch(MotionEvent.ACTION_DOWN, 150);
        assertThat(mRequests.mPositions).containsExactly(19000000);
        mBar.setSections(Arrays.asList(new Section(40, "Winter", 0), new Section(7, "Spring", 22)));
        assertThat(mRequests.mPositions).containsExactly(19000000, 0);
        touch(MotionEvent.ACTION_UP, 150);
        assertThat(mBar.getCurrentSection().getKey()).isEqualTo(40);
        assertThat(mBar.getProgress()).isZero();
        touch(MotionEvent.ACTION_DOWN, 280);
        mBar.setSections(Arrays.asList(new Section(40, "Winter", 0), new Section(7, "Spring", -1)));
        touch(MotionEvent.ACTION_UP, 280);
        assertThat(mRequests.mPositions).containsExactly(19000000, 0, 22);
        assertThat(mBar.scrubToKey(7)).isFalse();
        mBar.setSections(Collections.emptyList());
        assertThat(mBar.isEnabled()).isFalse();
        assertThat(mBar.getCurrentSection()).isNull();
    }

    @Test
    public void disablingDuringADragStopsFollowingTheTouchedKeyAcrossEdits() {
        configure();
        touch(MotionEvent.ACTION_DOWN, 150);
        assertThat(mRequests.mPositions).containsExactly(19000000);
        mBar.setEnabled(false);
        assertThat(mBar.isPressed()).isFalse();
        mBar.setSections(Arrays.asList(new Section(40, "Winter", 0), new Section(7, "Spring", 22)));
        assertThat(mRequests.mPositions).containsExactly(19000000);
        mBar.setEnabled(true);
        mBar.showPosition(25);
        assertThat(mBar.getCurrentSection().getKey()).isEqualTo(7);
        assertThat(mBar.getProgress()).isOne();
        final MotionEvent release = MotionEvent.obtain(0, 20, MotionEvent.ACTION_UP, 20, 20, 0);
        try {
            assertThat(mBar.dispatchTouchEvent(release)).isFalse();
        } finally {
            release.recycle();
        }
        assertThat(mRequests.mPositions).containsExactly(19000000);
        touch(MotionEvent.ACTION_DOWN, 20);
        touch(MotionEvent.ACTION_UP, 20);
        assertThat(mRequests.mPositions).containsExactly(19000000, 0);
    }

    @Test
    public void resettingTheControlInsideTheStopCallbackDoesNotClickTheChapterTwice() {
        configure();
        mBar.setOnSeekBarChangeListener(new ResetOnStop(false));
        touch(MotionEvent.ACTION_DOWN, 150);
        touch(MotionEvent.ACTION_UP, 150);
        assertThat(mRequests.mPositions).containsExactly(19000000);
    }

    @Test
    public void aNewDragStartedByTheStopCallbackOwnsTheNextMoveAndRelease() {
        configure();
        mBar.setOnSeekBarChangeListener(new ResetOnStop(true));
        touch(MotionEvent.ACTION_DOWN, 150);
        touch(MotionEvent.ACTION_UP, 150);
        assertThat(mRequests.mPositions).containsExactly(19000000);
        touch(MotionEvent.ACTION_MOVE, 280);
        touch(MotionEvent.ACTION_UP, 280);
        assertThat(mRequests.mPositions).containsExactly(19000000, 41000000);
    }

    @Test
    public void clickingTheCurrentChapterCanStartAnotherDrag() {
        configure();
        mBar.setOnClickListener(new DragOnClick());
        touch(MotionEvent.ACTION_DOWN, 20);
        touch(MotionEvent.ACTION_UP, 20);
        touch(MotionEvent.ACTION_MOVE, 280);
        touch(MotionEvent.ACTION_UP, 280);
        assertThat(mRequests.mPositions).containsExactly(0, 19000000, 41000000);
    }

    private final class DragOnClick implements View.OnClickListener {
        @Override
        public void onClick(final View view) {
            view.setOnClickListener(null);
            touch(MotionEvent.ACTION_DOWN, 150);
        }
    }

    private final class ResetOnStop implements SeekBar.OnSeekBarChangeListener {
        private final boolean mStartDrag;

        ResetOnStop(final boolean startDrag) {
            mStartDrag = startDrag;
        }

        @Override
        public void onProgressChanged(
                final SeekBar bar, final int progress, final boolean fromUser) {}

        @Override
        public void onStartTrackingTouch(final SeekBar bar) {}

        @Override
        public void onStopTrackingTouch(final SeekBar bar) {
            bar.setOnSeekBarChangeListener(null);
            bar.setEnabled(false);
            bar.setEnabled(true);
            if (mStartDrag) touch(MotionEvent.ACTION_DOWN, 150);
        }
    }

    @Test
    public void accessibilityAndKeysVisitOneNamedChapterAndCanRevisitTheFirst() {
        final List<Section> sections = new ArrayList<>();
        for (int i = 0; i < 55; i++) sections.add(new Section(i, "Chapter " + i, i * 100));
        mBar.setSections(sections);
        mBar.setOnSectionScrubListener(mRequests);
        assertThat(
                        mBar.performAccessibilityAction(
                                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null))
                .isTrue();
        assertThat(
                        mBar.onKeyDown(
                                KeyEvent.KEYCODE_DPAD_RIGHT,
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
                .isTrue();
        final Bundle value = new Bundle();
        value.putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 0);
        assertThat(
                        mBar.performAccessibilityAction(
                                android.R.id.accessibilityActionSetProgress, value))
                .isTrue();
        assertThat(
                        mBar.performAccessibilityAction(
                                android.R.id.accessibilityActionSetProgress, value))
                .isTrue();
        assertThat(mRequests.mPositions).containsExactly(100, 200, 0, 0);
        final AccessibilityNodeInfo info = mBar.createAccessibilityNodeInfo();
        assertThat(info.getRangeInfo().getMax()).isEqualTo(54);
        assertThat(info.getStateDescription().toString()).isEqualTo("Chapter 0");
    }

    @Test
    public void savedKeySurvivesParcelAndALaterDifferentlyOrderedSnapshotWithoutJumping() {
        configure();
        mBar.scrubToKey(7);
        final Parcel parcel = Parcel.obtain();
        final SectionScrubber restored = new SectionScrubber(mActivity);
        try {
            parcel.writeParcelable(mBar.onSaveInstanceState(), 0);
            parcel.setDataPosition(0);
            restored.onRestoreInstanceState(
                    parcel.readParcelable(
                            SectionScrubber.class.getClassLoader(), Parcelable.class));
        } finally {
            parcel.recycle();
        }
        restored.setOnSectionScrubListener(mRequests);
        restored.setSections(Collections.emptyList());
        restored.setSections(
                Arrays.asList(new Section(7, "Spring", 0), new Section(-70, "Autumn", 3)));
        assertThat(restored.getCurrentSection().getKey()).isEqualTo(7);
        assertThat(restored.getProgress()).isZero();
        assertThat(mRequests.mPositions).containsExactly(41000000);
    }

    @Test
    public void aSingleChapterCanBeRevisitedAndOwnerDisablingSurvivesSnapshotChanges() {
        configure();
        mBar.setSections(Collections.singletonList(mMiddle));
        assertThat(mBar.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
                .isTrue();
        assertThat(mRequests.mPositions).containsExactly(19000000);
        mBar.setEnabled(false);
        mBar.setSections(Collections.emptyList());
        mBar.setSections(Collections.singletonList(mFirst));
        assertThat(mBar.isEnabled()).isFalse();
        assertThat(mBar.scrubToKey(mFirst.getKey())).isFalse();
        assertThat(mRequests.mPositions).containsExactly(19000000);
    }

    @Test
    public void callbackCanRemoveTheTouchedTargetWithoutSelectingAReplacementOnRelease() {
        configure();
        mBar.setOnSectionScrubListener(new RemoveOnJump(mBar, mRequests, mFirst));
        touch(MotionEvent.ACTION_DOWN, 150);
        touch(MotionEvent.ACTION_UP, 150);
        assertThat(mRequests.mPositions).containsExactly(19000000);
        assertThat(mBar.getCurrentSection()).isSameAs(mFirst);
        assertThat(mBar.getProgress()).isZero();
        assertThat(mBar.getMax()).isZero();
    }

    private static final class RemoveOnJump implements SectionScrubber.OnSectionScrubListener {
        private final SectionScrubber mBar;
        private final Requests mRequests;
        private final Section mRemaining;

        RemoveOnJump(final SectionScrubber bar, final Requests requests, final Section remaining) {
            mBar = bar;
            mRequests = requests;
            mRemaining = remaining;
        }

        @Override
        public void onScrubTo(final Section target) {
            mRequests.onScrubTo(target);
            mBar.setSections(Collections.singletonList(mRemaining));
        }
    }

    @Test
    @Config(sdk = 24)
    public void olderAccessibilityNodesNameTheNextChapter() {
        configure();
        assertThat(
                        mBar.performAccessibilityAction(
                                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null))
                .isTrue();
        final AccessibilityNodeInfo node = mBar.createAccessibilityNodeInfo();
        assertThat(node.getText().toString()).isEqualTo("Winter");
        assertThat(node.getRangeInfo().getCurrent()).isEqualTo(1);
        assertThat(mRequests.mPositions).containsExactly(19000000);
    }

    private void configure() {
        mActivity.setContentView(mBar);
        mBar.setPadding(0, 0, 0, 0);
        final int width = View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY);
        final int height = View.MeasureSpec.makeMeasureSpec(50, View.MeasureSpec.EXACTLY);
        mBar.measure(width, height);
        mBar.layout(0, 0, 300, 50);
        mBar.setOnSectionScrubListener(mRequests);
        mBar.setSections(Arrays.asList(mFirst, mMiddle, mLast));
    }

    private void rejects(final List<Section> entries) {
        assertThatThrownBy(new InvalidSnapshot(mBar, entries))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private void touch(final int action, final int x) {
        final MotionEvent event = MotionEvent.obtain(0, 12, action, x, 20, 0);
        try {
            assertThat(mBar.dispatchTouchEvent(event)).isTrue();
        } finally {
            event.recycle();
        }
    }

    private static final class InvalidSnapshot
            implements org.assertj.core.api.ThrowableAssert.ThrowingCallable {
        private final SectionScrubber mBar;
        private final List<Section> mSections;

        InvalidSnapshot(final SectionScrubber bar, final List<Section> sections) {
            mBar = bar;
            mSections = sections;
        }

        @Override
        public void call() {
            mBar.setSections(mSections);
        }
    }

    private static final class Requests implements SectionScrubber.OnSectionScrubListener {
        private final List<Integer> mPositions = new ArrayList<>();

        @Override
        public void onScrubTo(final Section section) {
            mPositions.add(section.getFirstPosition());
        }
    }
}
