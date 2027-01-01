// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import mobi.parchment.widget.adapterview.ProfileViews.OperationCounters;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.SectionDecoration;
import mobi.parchment.widget.adapterview.gridpatternview.SectionDrawBounds;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "mdpi")
public final class ParallaxPipelinePerformanceTest {
    private static final int VIEWPORT = 200;
    private static final int CARD_CHILD_ID = 0x2090a01;

    private static final ParallaxOptions CONTINUOUS_START =
            new ParallaxOptions.Builder()
                    .alignment(ParallaxOptions.Alignment.START)
                    .presentation(ParallaxOptions.Presentation.STRIP)
                    .build();

    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mActivity =
                Robolectric.buildActivity(Activity.class)
                        .setup()
                        .visible()
                        .windowFocusChanged(true)
                        .get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
        shadowOf(Looper.getMainLooper()).idle();
    }

    @Test
    public void
            continuousPureOffsetSkipsParentInvalidateWhileIsolatedClipEntryOrderDividerDecorationAndPreMInvalidate() {
        final ParallaxView stage = new ParallaxView(mActivity);
        stage.setOptions(CONTINUOUS_START);
        final CountingPassiveListView background = new CountingPassiveListView(mActivity);
        final VerticalOnScreenListView foreground = new VerticalOnScreenListView(mActivity);
        background.setAdapter(new LifecycleRows(20, 100, background.mCounters));
        foreground.setAdapter(new LifecycleRows(20, 200, null));
        stage.addView(background);
        stage.addView(foreground);
        mountAndLayout(stage);

        // Advance from q = 0 ([0, 1]) to q = 20 ([0, 1, 2]) so child 2 enters -> must invalidate.
        background.resetCounters();
        assertThat(host(foreground).scrollForInput(-20)).isEqualTo(-20);
        assertThat(background.getChildCount()).isEqualTo(3);
        assertThat(background.mCounters.mInvalidates).isPositive();

        // Pure child-offset frame within [0, 1, 2] on API 23+ -> 0 parent invalidate, child moves.
        final int topBefore = background.getChildAt(0).getTop();
        background.resetCounters();
        assertThat(host(foreground).scrollForInput(-20)).isEqualTo(-20);
        assertThat(background.getChildCount()).isEqualTo(3);
        assertThat(background.getChildAt(0).getTop()).isEqualTo(topBefore - 10);
        assertThat(background.mCounters.mInvalidates).isZero();
        assertThat(background.mDescendantInvalidations).isPositive();
        assertThat(childMutationCount(background.mCounters)).isZero();

        // API < 23 boundary check: pre-Marshmallow always requires parent redraw on move.
        assertThat(
                        host(background)
                                .mFramePipeline
                                .needsParentRedrawOnMove(Build.VERSION_CODES.LOLLIPOP))
                .isTrue();
        assertThat(
                        host(background)
                                .mFramePipeline
                                .needsParentRedrawOnMove(Build.VERSION_CODES.LOLLIPOP_MR1))
                .isTrue();
        assertThat(host(background).mFramePipeline.needsParentRedrawOnMove(Build.VERSION_CODES.M))
                .isFalse();

        // Clip change on continuous plane -> must invalidate parent.
        background.setPadding(0, 10, 0, 10);
        ProfileViews.layoutExact(stage, VIEWPORT, VIEWPORT);
        background.setClipToPadding(false);
        background.resetCounters();
        assertThat(host(foreground).scrollForInput(-10)).isEqualTo(-10);
        assertThat(background.mCounters.mInvalidates).isPositive();
        background.setPadding(0, 0, 0, 0);
        background.setClipToPadding(true);

        // ONE_SCENE (isolated) moving -> clip rect moves, must invalidate parent even with 0 child
        // mutations.
        host(background).placeScene(0, -10, true, false, 100);
        assertPositions(background, 0);
        background.resetCounters();
        host(background).placeScene(0, -20, true, false, 100);
        assertPositions(background, 0);
        assertThat(background.getChildAt(0).getTop()).isEqualTo(-20);
        assertThat(childMutationCount(background.mCounters)).isZero();
        assertThat(background.mCounters.mInvalidates).isPositive();
        assertThat(host(background).mFramePipeline.needsParentRedrawOnMove(Build.VERSION_CODES.M))
                .isTrue();
        mRoot.removeView(stage);

        // Circular seam reorder without child add/remove -> must invalidate parent.
        final CircularPassiveListView circular = new CircularPassiveListView(mActivity);
        host(circular).setSceneHost(null, true);
        circular.setAdapter(new LifecycleRows(2, 120, circular.mCounters));
        mountAndLayout(circular);
        host(circular).placeScene(0, -80, false, true, 100);
        assertThat(circular.getChildCount()).isEqualTo(2);
        circular.resetCounters();
        host(circular).placeScene(0, -81, false, true, 100);
        assertThat(circular.getPositionForView(circular.getChildAt(0))).isOne();
        assertThat(circular.getPositionForView(circular.getChildAt(1))).isZero();
        assertThat(childMutationCount(circular.mCounters)).isZero();
        assertThat(circular.mCounters.mInvalidates).isPositive();
        mRoot.removeView(circular);

        // Background with divider -> pure offset still invalidates parent to repaint dividers.
        final ParallaxView dividerStage = new ParallaxView(mActivity);
        dividerStage.setOptions(CONTINUOUS_START);
        final DividerPassiveListView dividerBackground = new DividerPassiveListView(mActivity);
        final VerticalOnScreenListView dividerForeground = new VerticalOnScreenListView(mActivity);
        dividerBackground.setAdapter(new LifecycleRows(20, 100, dividerBackground.mCounters));
        dividerForeground.setAdapter(new LifecycleRows(20, 200, null));
        dividerStage.addView(dividerBackground);
        dividerStage.addView(dividerForeground);
        mountAndLayout(dividerStage);
        host(dividerForeground).scrollForInput(-20);
        dividerBackground.resetCounters();
        host(dividerForeground).scrollForInput(-10);
        assertThat(childMutationCount(dividerBackground.mCounters)).isZero();
        assertThat(dividerBackground.mCounters.mInvalidates).isPositive();
        mRoot.removeView(dividerStage);

        // GridPatternView with visible SectionDecoration invalidates while visible, 0 once off.
        final CountingPassiveGridPatternView decorated =
                new CountingPassiveGridPatternView(mActivity);
        host(decorated).setSceneHost(null, true);
        final SectionAdapter sections = new SectionAdapter(4, false);
        final LifecycleRows decoratedSection = new LifecycleRows(2, 0, decorated.mCounters);
        final LifecycleRows plainSection = new LifecycleRows(24, 0, decorated.mCounters);
        sections.insertSection(0, decoratedSection);
        sections.insertSection(1, plainSection);
        final SectionDecoration decoration =
                new SectionDecoration() {
                    @Override
                    public void drawBackground(
                            final Canvas canvas, final SectionDrawBounds bounds) {}
                };
        decorated.setSectionLayoutLookup(child ->
                child == decoratedSection
                        ? SectionLayout.grid(2).withDecoration(decoration)
                        : SectionLayout.grid(2));
        decorated.setAdapter(sections);
        mountAndLayout(decorated);
        host(decorated).placeScene(0, -10, false, false, 100);
        decorated.resetCounters();
        host(decorated).placeScene(0, -14, false, false, 100);
        assertThat(childMutationCount(decorated.mCounters)).isZero();
        assertThat(decorated.mCounters.mInvalidates).isPositive();

        // Move past the decorated section so only undecorated groups remain visible.
        host(decorated).placeScene(2, -10, false, false, 100);
        decorated.resetCounters();
        host(decorated).placeScene(2, -14, false, false, 100);
        assertThat(childMutationCount(decorated.mCounters)).isZero();
        assertThat(decorated.mCounters.mInvalidates).isZero();
        mRoot.removeView(decorated);
    }

    @Test
    @Config(sdk = 24)
    public void continuousPureOffsetSkipsParentInvalidateOnApi24() {
        final ParallaxView stage = new ParallaxView(mActivity);
        stage.setOptions(CONTINUOUS_START);
        final CountingPassiveListView background = new CountingPassiveListView(mActivity);
        final VerticalOnScreenListView foreground = new VerticalOnScreenListView(mActivity);
        background.setAdapter(new LifecycleRows(20, 100, background.mCounters));
        foreground.setAdapter(new LifecycleRows(20, 200, null));
        stage.addView(background);
        stage.addView(foreground);
        mountAndLayout(stage);

        host(foreground).scrollForInput(-20);
        final int topBefore = background.getChildAt(0).getTop();
        background.resetCounters();
        host(foreground).scrollForInput(-20);
        assertThat(background.getChildAt(0).getTop()).isEqualTo(topBefore - 10);
        assertThat(childMutationCount(background.mCounters)).isZero();
        assertThat(background.mCounters.mInvalidates).isZero();
        mRoot.removeView(stage);
    }

    @Test
    public void
            sceneTransitionsReuseViewsViaTemporaryDetachAttachWithZeroWindowTeardownAndNoDetachedLeaks() {
        final ParallaxView stage = new ParallaxView(mActivity);
        stage.setOptions(CONTINUOUS_START);
        final CountingPassiveListView background = new CountingPassiveListView(mActivity);
        final VerticalOnScreenListView foreground = new VerticalOnScreenListView(mActivity);
        final LifecycleRows backAdapter = new LifecycleRows(30, 100, background.mCounters);
        background.setAdapter(backAdapter);
        foreground.setAdapter(new LifecycleRows(30, 200, null));
        stage.addView(background);
        stage.addView(foreground);
        mountAndLayout(stage);

        // Position background at backScroll = 95 ([0, 1, 2]).
        host(foreground).scrollForInput(-190);
        assertPositions(background, 0, 1, 2);
        final LifecycleCard outgoing0 = (LifecycleCard) background.getChildAt(0);
        final LifecycleCard retained1 = (LifecycleCard) background.getChildAt(1);
        final LifecycleCard retained2 = (LifecycleCard) background.getChildAt(2);
        outgoing0.resetEvents();
        background.resetCounters();

        // Scroll -20 -> backScroll = 105: [0, 1, 2] -> [1, 2, 3].
        // Outgoing scene 0 is temporarily detached, rebound to 3, and reattached via
        // attachViewToParent with 0 onDetachedFromWindow and 0 onAttachedToWindow callbacks.
        host(foreground).scrollForInput(-20);
        assertPositions(background, 1, 2, 3);
        assertThat(background.getChildAt(0)).isSameAs(retained1);
        assertThat(background.getChildAt(1)).isSameAs(retained2);
        assertThat(background.getChildAt(2)).isSameAs(outgoing0);
        assertThat(background.mCounters.mDetachViewFromParents).isOne();
        assertThat(background.mCounters.mAttachViewToParents).isOne();
        assertThat(background.mCounters.mRemoveViewInLayouts).isZero();
        assertThat(background.mCounters.mAddViewInLayouts).isZero();
        assertThat(background.mCounters.mRemoveDetachedViews).isZero();
        assertThat(background.mCounters.mChildDetachedFromWindow).isZero();
        assertThat(background.mCounters.mChildAttachedToWindow).isZero();
        assertThat(background.mCounters.mCreates).isZero();
        assertThat(background.mCounters.mBinds).isOne();
        assertThat(outgoing0.isAttachedToWindow()).isTrue();
        assertThat(outgoing0.mEvents).containsExactly("unbound", "bind 3");
        assertThat(detachedViews(background)).isEmpty();

        // Advance across 6 more scene transitions and confirm zero window teardown throughout.
        background.resetCounters();
        for (int step = 0; step < 6; step++) {
            host(foreground).scrollForInput(-200);
            assertThat(detachedViews(background)).isEmpty();
        }
        assertThat(background.mCounters.mDetachViewFromParents).isEqualTo(6);
        assertThat(background.mCounters.mAttachViewToParents).isEqualTo(6);
        assertThat(background.mCounters.mRemoveViewInLayouts).isZero();
        assertThat(background.mCounters.mAddViewInLayouts).isZero();
        assertThat(background.mCounters.mRemoveDetachedViews).isZero();
        assertThat(background.mCounters.mChildDetachedFromWindow).isZero();
        assertThat(background.mCounters.mChildAttachedToWindow).isZero();
        assertThat(background.mCounters.mCreates).isZero();

        // Disjoint jump from 3 scenes ([7, 8, 9]) to 2 scenes ([15, 16]):
        // 3 outgoing temporarily detached -> 2 reused via attachViewToParent, 1 leftover
        // finalized via PFLAG4_DETACHED-safe attachViewToParent + removeViewInLayout.
        assertPositions(background, 7, 8, 9);
        final LifecycleCard[] previousThree = {
            (LifecycleCard) background.getChildAt(0),
            (LifecycleCard) background.getChildAt(1),
            (LifecycleCard) background.getChildAt(2)
        };
        background.resetCounters();
        host(background).placeScene(15, 0, false, false, 100);
        assertPositions(background, 15, 16);
        assertThat(detachedViews(background)).isEmpty();
        assertThat(background.mCounters.mDetachViewFromParents).isEqualTo(3);
        assertThat(background.mCounters.mAttachViewToParents).isEqualTo(3);
        assertThat(background.mCounters.mRemoveViewInLayouts).isOne();
        assertThat(background.mCounters.mRemoveDetachedViews).isZero();
        assertThat(background.mCounters.mChildDetachedFromWindow).isOne();
        assertThat(background.mCounters.mChildAttachedToWindow).isZero();

        LifecycleCard finalizedLeftover = null;
        for (final LifecycleCard card : previousThree) {
            if (card.getParent() == null) {
                finalizedLeftover = card;
            }
        }
        assertThat(finalizedLeftover).isNotNull();
        assertThat(finalizedLeftover.isAttachedToWindow()).isFalse();

        // Even with 1 cold view (finalizedLeftover) already sitting in mScrap, a 1-for-1 scene
        // transition prefers the warm temporarily-detached outgoing view (0 window detach/attach).
        final LifecycleCard warmOutgoing = (LifecycleCard) background.getChildAt(0);
        background.resetCounters();
        host(background).placeScene(16, 0, false, false, 100);
        assertPositions(background, 16, 17);
        assertThat(background.getChildAt(1)).isSameAs(warmOutgoing);
        assertThat(background.mCounters.mDetachViewFromParents).isOne();
        assertThat(background.mCounters.mAttachViewToParents).isOne();
        assertThat(background.mCounters.mChildDetachedFromWindow).isZero();
        assertThat(background.mCounters.mChildAttachedToWindow).isZero();
        assertThat(detachedViews(background)).isEmpty();

        // Rejected convertView on scene transition is finalized and released cleanly.
        final LifecycleCard rejectedDonor = (LifecycleCard) background.getChildAt(0);
        rejectedDonor.resetEvents();
        backAdapter.mRejectConvert = true;
        background.resetCounters();
        host(background).placeScene(17, 0, false, false, 100);
        backAdapter.mRejectConvert = false;
        assertThat(rejectedDonor.getParent()).isNull();
        assertThat(rejectedDonor.isAttachedToWindow()).isFalse();
        assertThat(rejectedDonor.mEvents).containsExactly("unbound", "detached", "released");
        assertThat(detachedViews(background)).isEmpty();
        mRoot.removeView(stage);
    }

    @Test
    public void
            finalizedPassiveTemporarilyDetachedViewDispatchesFocusAccessibilityEventSynchronouslyAfterReuse() {
        final AccessibilityManager accessibilityManager =
                (AccessibilityManager) mActivity.getSystemService(Context.ACCESSIBILITY_SERVICE);
        shadowOf(accessibilityManager).setEnabled(true);

        final ParallaxView stage = new ParallaxView(mActivity);
        stage.setOptions(CONTINUOUS_START);
        final CountingPassiveListView background = new CountingPassiveListView(mActivity);
        background.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        final VerticalOnScreenListView foreground = new VerticalOnScreenListView(mActivity);
        background.setAdapter(new FocusableRows(20, 100));
        foreground.setAdapter(new LifecycleRows(20, 200, null));
        stage.addView(background);
        stage.addView(foreground);
        mountAndLayout(stage);

        // Populate 3 scenes ([0, 1, 2]) then jump to 2 scenes ([5, 6]) so 1 temporarily detached
        // view is finalized via attachViewToParent + removeViewInLayout and kept in scrap.
        host(background).placeScene(0, -10, false, false, 100);
        assertPositions(background, 0, 1, 2);
        final View[] previousThree = {
            background.getChildAt(0), background.getChildAt(1), background.getChildAt(2)
        };
        background.resetCounters();
        host(background).placeScene(5, 0, false, false, 100);
        assertPositions(background, 5, 6);
        assertThat(background.mCounters.mDetachViewFromParents).isEqualTo(3);
        assertThat(background.mCounters.mAttachViewToParents).isEqualTo(3);
        assertThat(background.mCounters.mRemoveViewInLayouts).isOne();
        assertThat(background.mCounters.mRemoveDetachedViews).isZero();
        assertThat(detachedViews(background)).isEmpty();

        View finalizedLeftover = null;
        for (final View candidate : previousThree) {
            if (candidate.getParent() == null) {
                finalizedLeftover = candidate;
            }
        }
        assertThat(finalizedLeftover).isNotNull();
        assertThat(finalizedLeftover.isAttachedToWindow()).isFalse();

        // Remove the background from ParallaxView (restoring active focusability while preserving
        // non-RowLifecycle scrap) and mount it tall enough to reuse all 3 pooled views including
        // finalizedLeftover.
        stage.removeView(background);
        mRoot.removeView(stage);
        mRoot.addView(background, new FrameLayout.LayoutParams(VIEWPORT, 300));
        shadowOf(Looper.getMainLooper()).idle();
        ProfileViews.layoutExact(background, VIEWPORT, 300);
        assertThat(background.getChildCount()).isEqualTo(3);
        assertThat(finalizedLeftover.getParent()).isSameAs(background);
        assertThat(finalizedLeftover.isAttachedToWindow()).isTrue();

        background.mFocusedAccessibilityEvents = 0;
        assertThat(finalizedLeftover.findViewById(CARD_CHILD_ID).requestFocus()).isTrue();
        assertThat(background.mFocusedAccessibilityEvents).isOne();
        mRoot.removeView(background);
    }

    @Test
    public void
            multiSceneCircularReconciliationPreservesPhysicalOrderAndHandlesReentrantMutations() {
        final CircularPassiveListView plane = new CircularPassiveListView(mActivity);
        host(plane).setSceneHost(null, true);
        final LifecycleRows rows = new LifecycleRows(5, 80, plane.mCounters);
        plane.setAdapter(rows);
        mountAndLayout(plane);

        // Forward, seam-crossing, backward, and disjoint circular transitions preserve child order.
        host(plane).placeScene(0, 0, false, true, 100);
        assertPositions(plane, 0, 1, 2);
        final LayoutManager<?> layout = plane.sceneLayout();
        final List<?> scratchAfterFirst = layout.mPassive.passiveScratchForTest();
        final List<?> outgoingAfterFirst = layout.mPassive.passiveOutgoingForTest();
        assertThat(scratchAfterFirst).isNotNull();
        assertThat(outgoingAfterFirst).isNotNull().isEmpty();
        assertAllNull(scratchAfterFirst);

        host(plane).placeScene(1, -10, false, true, 100);
        assertPositions(plane, 1, 2, 3);
        host(plane).placeScene(3, -10, false, true, 100);
        assertPositions(plane, 3, 4, 0);
        host(plane).placeScene(4, -10, false, true, 100);
        assertPositions(plane, 4, 0, 1);
        host(plane).placeScene(3, -10, false, true, 100);
        assertPositions(plane, 3, 4, 0);
        host(plane).placeScene(2, 0, false, true, 100);
        assertPositions(plane, 2, 3, 4);

        // Scratch containers are reused across frames with zero retained references.
        final List<?> scratchAfterLoop = layout.mPassive.passiveScratchForTest();
        final List<?> outgoingAfterLoop = layout.mPassive.passiveOutgoingForTest();
        assertThat(scratchAfterLoop).isSameAs(scratchAfterFirst);
        assertThat(outgoingAfterLoop).isSameAs(outgoingAfterFirst);
        assertThat(outgoingAfterFirst).isEmpty();
        assertAllNull(scratchAfterFirst);
        assertThat(detachedViews(plane)).isEmpty();

        // Re-entrant OnHierarchyChangeListener.onChildViewRemoved calling clearScene() while
        // multiple outgoing cells are retiring must drain every remaining cell with zero leaks.
        for (int index = 0; index < plane.getChildCount(); index++) {
            plane.getChildAt(index).setHasTransientState(true);
        }
        final int[] listenerCalls = new int[1];
        plane.setOnHierarchyChangeListener(
                new ViewGroup.OnHierarchyChangeListener() {
                    @Override
                    public void onChildViewAdded(final View parent, final View child) {}

                    @Override
                    public void onChildViewRemoved(final View parent, final View child) {
                        if (listenerCalls[0]++ == 0) {
                            host(plane).clearScene();
                        }
                    }
                });
        host(plane).placeScene(4, 0, false, true, 100);
        plane.setOnHierarchyChangeListener(null);
        assertThat(listenerCalls[0]).isPositive();
        assertThat(plane.getChildCount()).isZero();
        assertThat(detachedViews(plane)).isEmpty();
        assertThat(layout.mPassive.passiveOutgoingForTest()).isEmpty();
        assertAllNull(layout.mPassive.passiveScratchForTest());

        // Re-entrant adapter replacement inside getView mid-placeScene drops the stale frame
        // with zero leaked views or detached entries.
        host(plane).placeScene(0, 0, false, true, 100);
        assertPositions(plane, 0, 1, 2);
        final LifecycleRows replacement = new LifecycleRows(5, 80, plane.mCounters);
        rows.mReplaceOnBind = replacement;
        rows.mReplaceTarget = plane;
        host(plane).placeScene(2, -10, false, true, 100);
        assertThat(plane.getAdapter()).isSameAs(replacement);
        assertThat(plane.getChildCount()).isZero();
        assertThat(detachedViews(plane)).isEmpty();
        assertThat(layout.mPassive.passiveOutgoingForTest()).isEmpty();
        assertAllNull(layout.mPassive.passiveScratchForTest());

        // Exception thrown mid-placeScene after temporarily detaching an outgoing view still
        // finalizes all detached views and clears scratch state in finally.
        host(plane).placeScene(0, -45, false, true, 100);
        assertPositions(plane, 0, 1, 2, 3);
        final LifecycleCard exitingBeforeThrow = (LifecycleCard) plane.getChildAt(0);
        replacement.mThrowOnBind = true;
        assertThatIllegalStateException()
                .isThrownBy(() -> host(plane).placeScene(1, -45, false, true, 100));
        replacement.mThrowOnBind = false;
        assertThat(detachedViews(plane)).isEmpty();
        assertThat(exitingBeforeThrow.isAttachedToWindow()).isFalse();
        assertThat(exitingBeforeThrow.getParent()).isNull();
        assertThat(layout.mPassive.passiveOutgoingForTest()).isEmpty();
        assertAllNull(layout.mPassive.passiveScratchForTest());
        mRoot.removeView(plane);
    }

    @Test
    public void
            gridPatternPassiveBackgroundReusesTilesViaTemporaryDetachAttachAndSelectivelyInvalidates() {
        // 1. Cross-group transitions in a ParallaxView with a 2-column GridPatternView background.
        final ParallaxView stage = new ParallaxView(mActivity);
        stage.setOptions(CONTINUOUS_START);
        final CountingPassiveGridPatternView background =
                new CountingPassiveGridPatternView(mActivity);
        background.add(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 1, 1),
                        new GridPatternItemDefinition(0, 1, 1, 1)));
        final VerticalOnScreenListView foreground = new VerticalOnScreenListView(mActivity);
        background.setAdapter(new LifecycleRows(40, 0, background.mCounters));
        foreground.setAdapter(new LifecycleRows(20, 200, null));
        stage.addView(background);
        stage.addView(foreground);
        mountAndLayout(stage);

        // Advance to q = 20 (backScroll = 10 -> groups [0, 1, 2], 6 tiles visible).
        host(foreground).scrollForInput(-20);
        assertThat(background.getChildCount()).isEqualTo(6);

        // Pure child-offset frame inside the same pattern groups -> 0 parent invalidates.
        final int tileTopBefore = background.getChildAt(0).getTop();
        background.resetCounters();
        host(foreground).scrollForInput(-20);
        assertThat(background.getChildAt(0).getTop()).isEqualTo(tileTopBefore - 10);
        assertThat(childMutationCount(background.mCounters)).isZero();
        assertThat(background.mCounters.mInvalidates).isZero();
        assertThat(background.mDescendantInvalidations).isPositive();

        // Advance to q = 190 (backScroll = 95, groups [0, 1, 2]), then cross into [1, 2, 3].
        // Group 0's 2 tiles are temporarily detached and immediately reused for group 3's 2 tiles.
        host(foreground).scrollForInput(-150);
        assertPositions(background, 0, 1, 2, 3, 4, 5);
        background.resetCounters();
        host(foreground).scrollForInput(-20);
        assertPositions(background, 2, 3, 4, 5, 6, 7);
        assertThat(background.mCounters.mDetachViewFromParents).isEqualTo(2);
        assertThat(background.mCounters.mAttachViewToParents).isEqualTo(2);
        assertThat(background.mCounters.mRemoveViewInLayouts).isZero();
        assertThat(background.mCounters.mAddViewInLayouts).isZero();
        assertThat(background.mCounters.mRemoveDetachedViews).isZero();
        assertThat(background.mCounters.mChildDetachedFromWindow).isZero();
        assertThat(background.mCounters.mChildAttachedToWindow).isZero();
        assertThat(background.mCounters.mCreates).isZero();
        assertThat(background.mCounters.mInvalidates).isPositive();
        assertThat(detachedViews(background)).isEmpty();
        mRoot.removeView(stage);

        // 2. Intra-group tile transition inside a single retained 6-row tall GridPatternGroup:
        // synchronizeViewportChildren detaches tile 0 and immediately reuses it for tile 5.
        final CountingPassiveGridPatternView tallPattern =
                new CountingPassiveGridPatternView(mActivity);
        tallPattern.add(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 1, 4),
                        new GridPatternItemDefinition(1, 0, 1, 4),
                        new GridPatternItemDefinition(2, 0, 1, 4),
                        new GridPatternItemDefinition(3, 0, 1, 4),
                        new GridPatternItemDefinition(4, 0, 1, 4),
                        new GridPatternItemDefinition(5, 0, 1, 4)));
        host(tallPattern).setSceneHost(null, true);
        tallPattern.setAdapter(new LifecycleRows(6, 0, tallPattern.mCounters));
        mountAndLayout(tallPattern);
        host(tallPattern).placeScene(0, -10, false, false, 100);
        assertPositions(tallPattern, 0, 1, 2, 3, 4);
        final LifecycleCard exitingTile = (LifecycleCard) tallPattern.getChildAt(0);
        tallPattern.resetCounters();
        host(tallPattern).placeScene(0, -55, false, false, 100);
        assertPositions(tallPattern, 1, 2, 3, 4, 5);
        assertThat(tallPattern.getChildAt(4)).isSameAs(exitingTile);
        assertThat(tallPattern.mCounters.mDetachViewFromParents).isOne();
        assertThat(tallPattern.mCounters.mAttachViewToParents).isOne();
        assertThat(tallPattern.mCounters.mRemoveViewInLayouts).isZero();
        assertThat(tallPattern.mCounters.mAddViewInLayouts).isZero();
        assertThat(tallPattern.mCounters.mRemoveDetachedViews).isZero();
        assertThat(tallPattern.mCounters.mChildDetachedFromWindow).isZero();
        assertThat(tallPattern.mCounters.mChildAttachedToWindow).isZero();
        assertThat(tallPattern.mCounters.mCreates).isZero();
        assertThat(detachedViews(tallPattern)).isEmpty();
        mRoot.removeView(tallPattern);
    }

    @Test
    public void
            escapingExceptionsInBackwardShiftCircularWrapAndNonIseCleanPartialStateAndRecoverOrder() {
        final CircularPassiveListView plane = new CircularPassiveListView(mActivity);
        host(plane).setSceneHost(null, true);
        final LifecycleRows rows = new LifecycleRows(5, 80, plane.mCounters);
        plane.setAdapter(rows);
        mountAndLayout(plane);
        final LayoutManager<?> layout = plane.sceneLayout();

        // 1. Backward shift ([0, 1, 2, 3] -> [4, 0, 1, 2]) throwing on entering cell 4 at index 0.
        host(plane).placeScene(0, -45, false, true, 100);
        assertPositions(plane, 0, 1, 2, 3);
        rows.mThrowOnBind = true;
        assertThatIllegalStateException()
                .isThrownBy(() -> host(plane).placeScene(4, -45, false, true, 100));
        rows.mThrowOnBind = false;
        assertThat(plane.getChildCount()).isZero();
        assertThat(detachedViews(plane)).isEmpty();
        assertThat(attachedEntries(plane)).isEmpty();
        assertThat(layout.mPassive.passiveOutgoingForTest()).isEmpty();
        assertAllNull(layout.mPassive.passiveScratchForTest());
        host(plane).placeScene(4, -45, false, true, 100);
        assertPositions(plane, 4, 0, 1, 2);
        assertThat(plane.getChildAt(0).getTop()).isEqualTo(-45);
        assertThat(plane.getChildAt(1).getTop()).isEqualTo(35);
        assertThat(plane.getChildAt(2).getTop()).isEqualTo(115);
        assertThat(plane.getChildAt(3).getTop()).isEqualTo(195);

        // 2. Circular wrap ([4, 0, 1, 2] -> [1, 2, 3, 4], mSceneOrderChanged == true) throwing on
        // entering cell 3 must clear partial reordered state so physical child order stays exact.
        rows.mThrowOnBind = true;
        assertThatIllegalStateException()
                .isThrownBy(() -> host(plane).placeScene(1, -45, false, true, 100));
        rows.mThrowOnBind = false;
        assertThat(plane.getChildCount()).isZero();
        assertThat(detachedViews(plane)).isEmpty();
        assertThat(attachedEntries(plane)).isEmpty();
        assertThat(layout.mPassive.passiveOutgoingForTest()).isEmpty();
        assertAllNull(layout.mPassive.passiveScratchForTest());
        host(plane).placeScene(1, -45, false, true, 100);
        assertPositions(plane, 1, 2, 3, 4);
        assertThat(plane.getChildAt(0).getTop()).isEqualTo(-45);
        assertThat(plane.getChildAt(3).getTop()).isEqualTo(195);

        // 3. Uncaught non-ISE/IOOBE RuntimeException escaping getView cleans partial state before
        // propagating and recovers cleanly on the next placeScene.
        rows.mBindException = new IllegalArgumentException("Simulated non-ISE bind failure");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> host(plane).placeScene(0, -45, false, true, 100));
        rows.mBindException = null;
        assertThat(plane.getChildCount()).isZero();
        assertThat(detachedViews(plane)).isEmpty();
        assertThat(attachedEntries(plane)).isEmpty();
        assertThat(layout.mPassive.passiveOutgoingForTest()).isEmpty();
        assertAllNull(layout.mPassive.passiveScratchForTest());
        host(plane).placeScene(0, -45, false, true, 100);
        assertPositions(plane, 0, 1, 2, 3);
        assertThat(plane.getChildAt(0).getTop()).isEqualTo(-45);
        mRoot.removeView(plane);
    }

    @Test
    public void
            reentrantNotifyDataSetChangedDuringRemovePassiveCellDoesNotCacheStaleViewsInBound() {
        final CountingPassiveListView plane = new CountingPassiveListView(mActivity);
        host(plane).setSceneHost(null, true);
        plane.setItemViewCacheSize(4);
        final LifecycleRows adapter = new LifecycleRows(10, 80, plane.mCounters);
        plane.setAdapter(adapter);
        mountAndLayout(plane);

        host(plane).placeScene(0, 0, false, false, 100);
        assertPositions(plane, 0, 1, 2);
        for (int index = 0; index < 3; index++) {
            assertThat(((LifecycleCard) plane.getChildAt(index)).mBoundRevision).isZero();
        }

        // Only mark the last outgoing view transient so removeViewInLayout fires onChildViewRemoved
        // first while the remaining two outgoing views stay non-transient and eligible for mBound.
        plane.getChildAt(2).setHasTransientState(true);
        final int[] listenerCalls = new int[1];
        plane.setOnHierarchyChangeListener(
                new ViewGroup.OnHierarchyChangeListener() {
                    @Override
                    public void onChildViewAdded(final View parent, final View child) {}

                    @Override
                    public void onChildViewRemoved(final View parent, final View child) {
                        if (listenerCalls[0]++ == 0) {
                            adapter.mRevision = 1;
                            adapter.notifyDataSetChanged();
                        }
                    }
                });
        host(plane).placeScene(5, 0, false, false, 100);
        plane.setOnHierarchyChangeListener(null);

        assertThat(listenerCalls[0]).isPositive();
        assertThat(plane.getChildCount()).isZero();
        assertThat(detachedViews(plane)).isEmpty();
        assertThat(boundCache(plane)).isEmpty();

        // Re-placing the original positions must bind fresh revision-1 data rather than hitting
        // stale revision-0 views in mBound.
        host(plane).placeScene(0, 0, false, false, 100);
        assertPositions(plane, 0, 1, 2);
        for (int index = 0; index < 3; index++) {
            assertThat(((LifecycleCard) plane.getChildAt(index)).mBoundRevision).isOne();
        }
        mRoot.removeView(plane);
    }

    @Test
    public void
            reentrantDestroyDuringRemovePassiveCellReleasesEveryRowLifecycleOnceAndDropsScratch() {
        // 1. stage.removeView(background) inside onChildViewRemoved (triggers destroy +
        // setPassive(false)).
        verifyReentrantDestroyDuringRemovePassiveCell(true);
        // 2. mRoot.removeView(stage) inside onChildViewRemoved (triggers destroy while still
        // passive, specifically guarding mDetached on scratch/outgoing release).
        verifyReentrantDestroyDuringRemovePassiveCell(false);
    }

    private void verifyReentrantDestroyDuringRemovePassiveCell(final boolean removeFromStage) {
        final ParallaxView stage = new ParallaxView(mActivity);
        stage.setOptions(CONTINUOUS_START);
        final CountingPassiveListView background = new CountingPassiveListView(mActivity);
        final VerticalOnScreenListView foreground = new VerticalOnScreenListView(mActivity);
        background.setAdapter(new LifecycleRows(10, 80, background.mCounters));
        foreground.setAdapter(new LifecycleRows(10, 200, null));
        stage.addView(background);
        stage.addView(foreground);
        mountAndLayout(stage);

        host(background).placeScene(0, 0, false, false, 100);
        assertPositions(background, 0, 1, 2);
        final LifecycleCard[] cards = {
            (LifecycleCard) background.getChildAt(0),
            (LifecycleCard) background.getChildAt(1),
            (LifecycleCard) background.getChildAt(2)
        };
        for (final LifecycleCard card : cards) {
            card.resetEvents();
        }

        // Transition [0, 1, 2] -> [2, 3, 4]: card 2 is retained, cards [0, 1] are outgoing.
        // Mark card 1 transient so popping card 1 first fires onChildViewRemoved while card 0 is
        // still in outgoing and card 2 is still in mCells.
        cards[1].setHasTransientState(true);
        final int[] listenerCalls = new int[1];
        background.setOnHierarchyChangeListener(
                new ViewGroup.OnHierarchyChangeListener() {
                    @Override
                    public void onChildViewAdded(final View parent, final View child) {}

                    @Override
                    public void onChildViewRemoved(final View parent, final View child) {
                        if (listenerCalls[0]++ == 0) {
                            if (removeFromStage) {
                                stage.removeView(background);
                            } else {
                                mRoot.removeView(stage);
                            }
                        }
                    }
                });
        host(background).placeScene(2, 0, false, false, 100);
        background.setOnHierarchyChangeListener(null);

        final LayoutManager<?> layout = background.sceneLayout();
        assertThat(listenerCalls[0]).isPositive();
        assertThat(background.getChildCount()).isZero();
        assertThat(detachedViews(background)).isEmpty();
        assertThat(attachedEntries(background)).isEmpty();
        assertThat(boundCache(background)).isEmpty();
        final List<?> scratch = layout.mPassive.passiveScratchForTest();
        final List<?> outgoing = layout.mPassive.passiveOutgoingForTest();
        assertThat(scratch).isNull();
        assertThat(outgoing).isNull();
        for (final LifecycleCard card : cards) {
            assertThat(card.getParent()).isNull();
            assertThat(card.isAttachedToWindow()).isFalse();
            assertThat(countEvents(card, "unbound")).isOne();
            assertThat(countEvents(card, "released")).isOne();
        }
        if (removeFromStage) {
            mRoot.removeView(stage);
        }
    }

    @Test
    public void reentrantClearSceneDuringLayoutCellAbortsCleanlyWithoutNullPointer() {
        final CountingPassiveListView plane = new CountingPassiveListView(mActivity);
        host(plane).setSceneHost(null, true);
        final LifecycleRows rows = new LifecycleRows(10, 80, plane.mCounters);
        plane.setAdapter(rows);
        mountAndLayout(plane);

        host(plane).placeScene(0, 0, false, false, 100);
        assertPositions(plane, 0, 1, 2);

        final int[] layoutCalls = new int[1];
        rows.mLayoutListener =
                new View.OnLayoutChangeListener() {
                    @Override
                    public void onLayoutChange(
                            final View view,
                            final int left,
                            final int top,
                            final int right,
                            final int bottom,
                            final int oldLeft,
                            final int oldTop,
                            final int oldRight,
                            final int oldBottom) {
                        view.removeOnLayoutChangeListener(this);
                        layoutCalls[0]++;
                        host(plane).clearScene();
                    }
                };
        host(plane).placeScene(1, 0, false, false, 100);
        rows.mLayoutListener = null;

        assertThat(layoutCalls[0]).isPositive();
        assertThat(plane.getChildCount()).isZero();
        assertThat(detachedViews(plane)).isEmpty();
        assertThat(attachedEntries(plane)).isEmpty();

        host(plane).placeScene(1, 0, false, false, 100);
        assertPositions(plane, 1, 2, 3);
        mRoot.removeView(plane);
    }

    @Test
    public void gridPatternPassiveSynchronizeViewportChildrenHandlesReentrantClearScene() {
        final CountingPassiveGridPatternView tallPattern =
                new CountingPassiveGridPatternView(mActivity);
        tallPattern.add(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 1, 4),
                        new GridPatternItemDefinition(1, 0, 1, 4),
                        new GridPatternItemDefinition(2, 0, 1, 4),
                        new GridPatternItemDefinition(3, 0, 1, 4),
                        new GridPatternItemDefinition(4, 0, 1, 4),
                        new GridPatternItemDefinition(5, 0, 1, 4)));
        host(tallPattern).setSceneHost(null, true);
        final LifecycleRows rows = new LifecycleRows(6, 0, tallPattern.mCounters);
        tallPattern.setAdapter(rows);
        mountAndLayout(tallPattern);

        // 1. Re-entrant clearScene() inside detachViewportView (onChildViewRemoved).
        host(tallPattern).placeScene(0, -10, false, false, 100);
        assertPositions(tallPattern, 0, 1, 2, 3, 4);
        tallPattern.getChildAt(0).setHasTransientState(true);
        final int[] removeCalls = new int[1];
        tallPattern.setOnHierarchyChangeListener(
                new ViewGroup.OnHierarchyChangeListener() {
                    @Override
                    public void onChildViewAdded(final View parent, final View child) {}

                    @Override
                    public void onChildViewRemoved(final View parent, final View child) {
                        if (removeCalls[0]++ == 0) {
                            host(tallPattern).clearScene();
                        }
                    }
                });
        host(tallPattern).placeScene(0, -55, false, false, 100);
        tallPattern.setOnHierarchyChangeListener(null);
        assertThat(removeCalls[0]).isPositive();
        assertThat(tallPattern.getChildCount()).isZero();
        assertThat(detachedViews(tallPattern)).isEmpty();
        assertThat(attachedEntries(tallPattern)).isEmpty();

        // 2. Re-entrant clearScene() inside obtainTile / getView (bindingGeneration unchanged,
        // passiveClearCount incremented) must recycle the obtained tile with zero mAttached leak.
        host(tallPattern).placeScene(0, -10, false, false, 100);
        assertPositions(tallPattern, 0, 1, 2, 3, 4);
        final int[] bindCalls = new int[1];
        rows.mOnBind =
                () -> {
                    bindCalls[0]++;
                    host(tallPattern).clearScene();
                };
        host(tallPattern).placeScene(0, -55, false, false, 100);
        rows.mOnBind = null;
        assertThat(bindCalls[0]).isOne();
        assertThat(tallPattern.getChildCount()).isZero();
        assertThat(detachedViews(tallPattern)).isEmpty();
        assertThat(attachedEntries(tallPattern)).isEmpty();

        // 3. Re-entrant clearScene() inside attachViewportView (onChildViewAdded) must remove and
        // recycle the newly attached tile with zero leaks.
        host(tallPattern).placeScene(0, -10, false, false, 100);
        assertPositions(tallPattern, 0, 1, 2, 3, 4);
        tallPattern.getChildAt(0).setHasTransientState(true);
        final int[] addCalls = new int[1];
        tallPattern.setOnHierarchyChangeListener(
                new ViewGroup.OnHierarchyChangeListener() {
                    @Override
                    public void onChildViewAdded(final View parent, final View child) {
                        if (addCalls[0]++ == 0) {
                            host(tallPattern).clearScene();
                        }
                    }

                    @Override
                    public void onChildViewRemoved(final View parent, final View child) {}
                });
        host(tallPattern).placeScene(0, -55, false, false, 100);
        tallPattern.setOnHierarchyChangeListener(null);
        assertThat(addCalls[0]).isPositive();
        assertThat(tallPattern.getChildCount()).isZero();
        assertThat(detachedViews(tallPattern)).isEmpty();
        assertThat(attachedEntries(tallPattern)).isEmpty();

        // Subsequent placeScene recovers cleanly.
        host(tallPattern).placeScene(0, -55, false, false, 100);
        assertPositions(tallPattern, 1, 2, 3, 4, 5);
        mRoot.removeView(tallPattern);
    }

    @Test
    public void passiveSharedRowPoolDetachesFromWindowBeforeOfferingToPool() {
        final SharedRowPool pool = new SharedRowPool(4);
        final CountingPassiveListView plane = new CountingPassiveListView(mActivity);
        host(plane).setSceneHost(null, true);
        final LifecycleRows rows = new LifecycleRows(10, 100, plane.mCounters);
        rows.mSharedPool = pool;
        plane.setAdapter(rows);
        mountAndLayout(plane);

        host(plane).placeScene(0, -10, false, false, 100);
        assertPositions(plane, 0, 1, 2);
        final LifecycleCard[] previousThree = {
            (LifecycleCard) plane.getChildAt(0),
            (LifecycleCard) plane.getChildAt(1),
            (LifecycleCard) plane.getChildAt(2)
        };
        for (final LifecycleCard card : previousThree) {
            card.resetEvents();
        }
        plane.resetCounters();

        // Jump from 3 scenes ([0, 1, 2]) to 2 scenes ([5, 6]): SharedRowPool-backed views must
        // detach from window before offering to the shared pool rather than using temporary detach.
        host(plane).placeScene(5, 0, false, false, 100);
        assertPositions(plane, 5, 6);
        assertThat(plane.mCounters.mDetachViewFromParents).isZero();
        assertThat(plane.mCounters.mAttachViewToParents).isZero();
        assertThat(plane.mCounters.mRemoveViewInLayouts).isEqualTo(3);
        assertThat(plane.mCounters.mAddViewInLayouts).isEqualTo(2);
        assertThat(plane.mCounters.mCreates).isZero();
        assertThat(detachedViews(plane)).isEmpty();

        LifecycleCard pooledLeftover = null;
        for (final LifecycleCard card : previousThree) {
            if (card.getParent() == null) {
                pooledLeftover = card;
            }
        }
        assertThat(pooledLeftover).isNotNull();
        assertThat(pooledLeftover.isAttachedToWindow()).isFalse();
        assertThat(pooledLeftover.mEvents).containsExactly("detached", "unbound");
        assertThat(poolSize(pool)).isOne();

        // Normal destroy via mRoot.removeView(plane) must return the 2 drawn passive views to the
        // SharedRowPool rather than discarding them immediately.
        final LifecycleCard[] drawnOnDetach = {
            (LifecycleCard) plane.getChildAt(0), (LifecycleCard) plane.getChildAt(1)
        };
        for (final LifecycleCard card : drawnOnDetach) {
            card.resetEvents();
        }
        mRoot.removeView(plane);
        assertThat(plane.getChildCount()).isZero();
        assertThat(detachedViews(plane)).isEmpty();
        assertThat(attachedEntries(plane)).isEmpty();
        assertThat(viewportEntries(plane)).isEmpty();
        assertThat(poolSize(pool)).isEqualTo(3);
        for (final LifecycleCard card : drawnOnDetach) {
            assertThat(card.getParent()).isNull();
            assertThat(card.isAttachedToWindow()).isFalse();
            assertThat(card.mEvents).containsExactly("detached", "unbound");
        }

        pool.close();
        assertThat(poolSize(pool)).isZero();
        assertThat(pooledLeftover.mEvents).containsExactly("detached", "unbound", "released");
        for (final LifecycleCard card : drawnOnDetach) {
            assertThat(card.mEvents).containsExactly("detached", "unbound", "released");
        }
    }

    @Test
    public void nonLifecyclePassiveViewsArePreservedInScrapAcrossDetachAndReusedOnRemount() {
        final ParallaxView stage = new ParallaxView(mActivity);
        stage.setOptions(CONTINUOUS_START);
        final CountingPassiveListView background = new CountingPassiveListView(mActivity);
        final VerticalOnScreenListView foreground = new VerticalOnScreenListView(mActivity);
        final FocusableRows backRows = new FocusableRows(10, 100);
        background.setAdapter(backRows);
        foreground.setAdapter(new LifecycleRows(10, 200, null));
        stage.addView(background);
        stage.addView(foreground);
        mountAndLayout(stage);

        assertPositions(background, 0, 1);
        final View[] original = {background.getChildAt(0), background.getChildAt(1)};
        assertThat(backRows.mCreates).isEqualTo(2);

        stage.removeView(background);
        assertThat(background.getChildCount()).isZero();
        assertThat(detachedViews(background)).isEmpty();
        assertThat(attachedEntries(background)).isEmpty();
        assertThat(viewportEntries(background)).isEmpty();
        assertThat(scrapSize(background, 0)).isEqualTo(2);

        mRoot.removeView(stage);
        backRows.mCreates = 0;
        mountAndLayout(background);
        assertPositions(background, 0, 1);
        assertThat(backRows.mCreates).isZero();
        assertThat(background.getChildAt(0)).isIn((Object[]) original);
        assertThat(background.getChildAt(1)).isIn((Object[]) original);
        mRoot.removeView(background);
    }

    @Test
    public void
            reentrantClearSceneInsideAdmitPassiveMembersOnChildViewAddedLeavesNoZombieEntries() {
        final CountingPassiveListView plane = new CountingPassiveListView(mActivity);
        host(plane).setSceneHost(null, true);
        plane.setAdapter(new LifecycleRows(10, 80, plane.mCounters));
        mountAndLayout(plane);

        final int[] addCalls = new int[1];
        plane.setOnHierarchyChangeListener(
                new ViewGroup.OnHierarchyChangeListener() {
                    @Override
                    public void onChildViewAdded(final View parent, final View child) {
                        if (addCalls[0]++ == 0) {
                            host(plane).clearScene();
                        }
                    }

                    @Override
                    public void onChildViewRemoved(final View parent, final View child) {}
                });
        host(plane).placeScene(0, 0, false, false, 100);
        plane.setOnHierarchyChangeListener(null);

        assertThat(addCalls[0]).isPositive();
        assertThat(plane.getChildCount()).isZero();
        assertThat(detachedViews(plane)).isEmpty();
        assertThat(attachedEntries(plane)).isEmpty();
        assertThat(viewportEntries(plane)).isEmpty();

        host(plane).placeScene(0, 0, false, false, 100);
        assertPositions(plane, 0, 1, 2);
        assertThat(plane.getChildAt(0).getTop()).isZero();
        assertThat(plane.getChildAt(1).getTop()).isEqualTo(80);
        assertThat(plane.getChildAt(2).getTop()).isEqualTo(160);
        assertThat(viewportEntries(plane)).hasSize(3);
        mRoot.removeView(plane);
    }

    @Test
    public void gridPatternPassiveSetAdapterInsideOnChildViewAddedReleasesObtainedTileOnce() {
        final CountingPassiveGridPatternView tallPattern =
                new CountingPassiveGridPatternView(mActivity);
        tallPattern.add(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 1, 4),
                        new GridPatternItemDefinition(1, 0, 1, 4),
                        new GridPatternItemDefinition(2, 0, 1, 4),
                        new GridPatternItemDefinition(3, 0, 1, 4),
                        new GridPatternItemDefinition(4, 0, 1, 4),
                        new GridPatternItemDefinition(5, 0, 1, 4)));
        host(tallPattern).setSceneHost(null, true);
        tallPattern.setAdapter(new LifecycleRows(6, 0, tallPattern.mCounters));
        mountAndLayout(tallPattern);

        host(tallPattern).placeScene(0, -10, false, false, 100);
        assertPositions(tallPattern, 0, 1, 2, 3, 4);
        tallPattern.getChildAt(0).setHasTransientState(true);

        final LifecycleRows replacement = new LifecycleRows(6, 0, tallPattern.mCounters);
        final int[] addCalls = new int[1];
        final LifecycleCard[] addedTile = new LifecycleCard[1];
        tallPattern.setOnHierarchyChangeListener(
                new ViewGroup.OnHierarchyChangeListener() {
                    @Override
                    public void onChildViewAdded(final View parent, final View child) {
                        if (addCalls[0]++ == 0) {
                            addedTile[0] = (LifecycleCard) child;
                            tallPattern.setAdapter(replacement);
                        }
                    }

                    @Override
                    public void onChildViewRemoved(final View parent, final View child) {}
                });
        host(tallPattern).placeScene(0, -55, false, false, 100);
        tallPattern.setOnHierarchyChangeListener(null);

        assertThat(addCalls[0]).isOne();
        assertThat(tallPattern.getAdapter()).isSameAs(replacement);
        assertThat(addedTile[0]).isNotNull();
        assertThat(addedTile[0].getParent()).isNull();
        assertThat(addedTile[0].isAttachedToWindow()).isFalse();
        assertThat(countEvents(addedTile[0], "unbound")).isOne();
        assertThat(countEvents(addedTile[0], "released")).isOne();
        assertThat(tallPattern.getChildCount()).isZero();
        assertThat(detachedViews(tallPattern)).isEmpty();
        assertThat(attachedEntries(tallPattern)).isEmpty();
        assertThat(viewportEntries(tallPattern)).isEmpty();

        host(tallPattern).placeScene(0, -55, false, false, 100);
        assertPositions(tallPattern, 1, 2, 3, 4, 5);
        mRoot.removeView(tallPattern);
    }

    @Test
    public void passiveScrapLimitOverflowEvictsAndFinalizesTailViewsWithoutLeaks() {
        final CountingPassiveListView plane = new CountingPassiveListView(mActivity);
        host(plane).setSceneHost(null, true);
        plane.setAdapter(new LifecycleRows(20, 25, plane.mCounters));
        mountAndLayout(plane);

        host(plane).placeScene(0, 0, false, false, 100);
        assertPositions(plane, 0, 1, 2, 3, 4, 5, 6, 7);
        final LifecycleCard[] previousEight = new LifecycleCard[8];
        for (int index = 0; index < 8; index++) {
            previousEight[index] = (LifecycleCard) plane.getChildAt(index);
            previousEight[index].resetEvents();
        }
        plane.resetCounters();

        // Disjoint jump from 8 scenes ([0..7]) to isolated single scene [10]:
        // outgoing pops [7..0] into a 5-slot passive scrap, evicting and releasing [7, 6, 5],
        // warm-reusing [0] for scene 10, and finalizing [1..4] via attachViewToParent +
        // removeViewInLayout at end of pass.
        host(plane).placeScene(10, 0, true, false, 100);
        assertPositions(plane, 10);
        assertThat(plane.getChildAt(0)).isSameAs(previousEight[0]);
        assertThat(previousEight[0].isAttachedToWindow()).isTrue();
        assertThat(previousEight[0].mEvents).containsExactly("unbound", "bind 10");
        for (int index = 1; index <= 4; index++) {
            assertThat(previousEight[index].getParent()).isNull();
            assertThat(previousEight[index].isAttachedToWindow()).isFalse();
            assertThat(previousEight[index].mEvents).containsExactly("unbound", "detached");
        }
        for (int index = 5; index <= 7; index++) {
            assertThat(previousEight[index].getParent()).isNull();
            assertThat(previousEight[index].isAttachedToWindow()).isFalse();
            assertThat(previousEight[index].mEvents)
                    .containsExactly("unbound", "detached", "released");
        }
        assertThat(detachedViews(plane)).isEmpty();
        assertThat(scrapSize(plane, 0)).isEqualTo(4);
        assertThat(plane.mCounters.mRemoveDetachedViews).isZero();
        mRoot.removeView(plane);
    }

    @Test
    public void passivePlaneWithEnabledScrollBarInvalidatesParentOnPureOffset() {
        final ParallaxView stage = new ParallaxView(mActivity);
        stage.setOptions(CONTINUOUS_START);
        final CountingPassiveListView background = new CountingPassiveListView(mActivity);
        background.setVerticalScrollBarEnabled(true);
        final VerticalOnScreenListView foreground = new VerticalOnScreenListView(mActivity);
        background.setAdapter(new LifecycleRows(20, 100, background.mCounters));
        foreground.setAdapter(new LifecycleRows(20, 200, null));
        stage.addView(background);
        stage.addView(foreground);
        mountAndLayout(stage);

        host(foreground).scrollForInput(-20);
        assertPositions(background, 0, 1, 2);

        final int topBefore = background.getChildAt(0).getTop();
        background.resetCounters();
        host(foreground).scrollForInput(-20);
        assertThat(background.getChildAt(0).getTop()).isEqualTo(topBefore - 10);
        assertThat(childMutationCount(background.mCounters)).isZero();
        assertThat(host(background).mFramePipeline.needsParentRedrawOnMove(Build.VERSION_CODES.M))
                .isTrue();
        assertThat(background.mCounters.mInvalidates).isPositive();

        background.setVerticalScrollBarEnabled(false);
        background.resetCounters();
        host(foreground).scrollForInput(-20);
        assertThat(childMutationCount(background.mCounters)).isZero();
        assertThat(host(background).mFramePipeline.needsParentRedrawOnMove(Build.VERSION_CODES.M))
                .isFalse();
        assertThat(background.mCounters.mInvalidates).isZero();
        mRoot.removeView(stage);
    }

    private void mountAndLayout(final View view) {
        mRoot.addView(view, new FrameLayout.LayoutParams(VIEWPORT, VIEWPORT));
        shadowOf(Looper.getMainLooper()).idle();
        ProfileViews.layoutExact(view, VIEWPORT, VIEWPORT);
    }

    private static AbstractAdapterView<?, ?> host(final AbstractAdapterView<?, ?> view) {
        return view;
    }

    private static List<?> detachedViews(final AbstractAdapterView<?, ?> view) {
        return view.mDetachedHost.detachedViewsForTest();
    }

    private static Map<?, ?> attachedEntries(final AbstractAdapterView<?, ?> view) {
        final Object cache =
                ReflectionHelpers.getField(view.sceneLayout().getAdapterViewManager(), "mCache");
        return ReflectionHelpers.getField(cache, "mAttached");
    }

    private static List<?> boundCache(final AbstractAdapterView<?, ?> view) {
        return view.sceneLayout().getAdapterViewManager().boundEntriesForTest();
    }

    private static List<?> viewportEntries(final AbstractAdapterView<?, ?> view) {
        return view.sceneLayout().getAdapterViewManager().viewportEntriesForTest();
    }

    private static int poolSize(final SharedRowPool pool) {
        final List<?> rows = ReflectionHelpers.getField(pool, "mRows");
        return rows.size();
    }

    private static int scrapSize(final AbstractAdapterView<?, ?> view, final int viewType) {
        final List<?> pools = view.sceneLayout().getAdapterViewManager().scrapPoolsForTest();
        final ArrayDeque<?> views = ReflectionHelpers.getField(pools.get(viewType), "mViews");
        return views.size();
    }

    private static int countEvents(final LifecycleCard card, final String event) {
        int count = 0;
        for (int index = 0; index < card.mEvents.size(); index++) {
            if (event.equals(card.mEvents.get(index))) {
                count++;
            }
        }
        return count;
    }

    private static void assertAllNull(final List<?> list) {
        for (int index = 0; index < list.size(); index++) {
            assertThat(list.get(index)).isNull();
        }
    }

    private static void assertPositions(
            final AbstractAdapterView<?, ?> view, final int... expectedPositions) {
        assertThat(view.getChildCount()).isEqualTo(expectedPositions.length);
        for (int index = 0; index < expectedPositions.length; index++) {
            assertThat(view.getPositionForView(view.getChildAt(index)))
                    .isEqualTo(expectedPositions[index]);
        }
    }

    private static int childMutationCount(final OperationCounters counters) {
        return counters.mAddViewInLayouts
                + counters.mRemoveViewInLayouts
                + counters.mDetachViewFromParents
                + counters.mAttachViewToParents;
    }

    private static final class VerticalOnScreenListView extends ListView<Adapter> {
        VerticalOnScreenListView(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributeSet) {
            final LayoutManagerAttributes attributes =
                    new LayoutManagerAttributes(
                            false,
                            false,
                            false,
                            0,
                            SnapPosition.onScreen,
                            true,
                            0,
                            false,
                            false,
                            true);
            final AdapterViewManager recycler = new AdapterViewManager();
            final ListLayoutManager layout =
                    new ListLayoutManager(this, this, recycler, attributes);
            return createAdapterViewInitializer(context, false, recycler, layout, true, null, 0);
        }
    }

    private static class CountingPassiveListView extends ListView<Adapter> {
        final OperationCounters mCounters = new OperationCounters();
        int mDescendantInvalidations;
        int mFocusedAccessibilityEvents;

        CountingPassiveListView(final Context context) {
            super(context);
        }

        void resetCounters() {
            mCounters.reset();
            mDescendantInvalidations = 0;
        }

        @Override
        public boolean onRequestSendAccessibilityEvent(
                final View child, final AccessibilityEvent event) {
            if (event.getEventType() == AccessibilityEvent.TYPE_VIEW_FOCUSED) {
                mFocusedAccessibilityEvents++;
            }
            return super.onRequestSendAccessibilityEvent(child, event);
        }

        @Override
        public void invalidate() {
            if (mCounters != null) mCounters.mInvalidates++;
            super.invalidate();
        }

        @Override
        public void onDescendantInvalidated(final View child, final View target) {
            mDescendantInvalidations++;
            super.onDescendantInvalidated(child, target);
        }

        @Override
        protected boolean addViewInLayout(
                final View child,
                final int index,
                final LayoutParams params,
                final boolean preventRequestLayout) {
            if (mCounters != null) mCounters.mAddViewInLayouts++;
            return super.addViewInLayout(child, index, params, preventRequestLayout);
        }

        @Override
        public void removeViewInLayout(final View view) {
            if (mCounters != null) mCounters.mRemoveViewInLayouts++;
            super.removeViewInLayout(view);
        }

        @Override
        protected void detachViewFromParent(final View child) {
            if (mCounters != null) mCounters.mDetachViewFromParents++;
            super.detachViewFromParent(child);
        }

        @Override
        protected void attachViewToParent(
                final View child, final int index, final LayoutParams params) {
            if (mCounters != null) mCounters.mAttachViewToParents++;
            super.attachViewToParent(child, index, params);
        }

        @Override
        protected void removeDetachedView(final View child, final boolean animate) {
            if (mCounters != null) mCounters.mRemoveDetachedViews++;
            super.removeDetachedView(child, animate);
        }
    }

    private static final class CircularPassiveListView extends CountingPassiveListView {
        CircularPassiveListView(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributeSet) {
            final LayoutManagerAttributes attributes =
                    new LayoutManagerAttributes(
                            true,
                            false,
                            false,
                            0,
                            SnapPosition.onScreen,
                            false,
                            0,
                            false,
                            false,
                            true);
            final AdapterViewManager recycler = new AdapterViewManager();
            final ListLayoutManager layout =
                    new ListLayoutManager(this, this, recycler, attributes);
            return createAdapterViewInitializer(context, false, recycler, layout, true, null, 0);
        }
    }

    private static final class DividerPassiveListView extends CountingPassiveListView {
        DividerPassiveListView(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributeSet) {
            final LayoutManagerAttributes attributes =
                    new LayoutManagerAttributes(
                            false,
                            false,
                            false,
                            0,
                            SnapPosition.onScreen,
                            true,
                            4,
                            false,
                            false,
                            true);
            final AdapterViewManager recycler = new AdapterViewManager();
            final ListLayoutManager layout =
                    new ListLayoutManager(this, this, recycler, attributes);
            return createAdapterViewInitializer(
                    context, false, recycler, layout, true, new ColorDrawable(0xFF00FF00), 4);
        }
    }

    private static final class CountingPassiveGridPatternView extends GridPatternView<Adapter> {
        final OperationCounters mCounters = new OperationCounters();
        int mDescendantInvalidations;

        CountingPassiveGridPatternView(final Context context) {
            super(context);
        }

        void resetCounters() {
            mCounters.reset();
            mDescendantInvalidations = 0;
        }

        @Override
        public void invalidate() {
            if (mCounters != null) mCounters.mInvalidates++;
            super.invalidate();
        }

        @Override
        public void onDescendantInvalidated(final View child, final View target) {
            mDescendantInvalidations++;
            super.onDescendantInvalidated(child, target);
        }

        @Override
        protected boolean addViewInLayout(
                final View child,
                final int index,
                final LayoutParams params,
                final boolean preventRequestLayout) {
            if (mCounters != null) mCounters.mAddViewInLayouts++;
            return super.addViewInLayout(child, index, params, preventRequestLayout);
        }

        @Override
        public void removeViewInLayout(final View view) {
            if (mCounters != null) mCounters.mRemoveViewInLayouts++;
            super.removeViewInLayout(view);
        }

        @Override
        protected void detachViewFromParent(final View child) {
            if (mCounters != null) mCounters.mDetachViewFromParents++;
            super.detachViewFromParent(child);
        }

        @Override
        protected void attachViewToParent(
                final View child, final int index, final LayoutParams params) {
            if (mCounters != null) mCounters.mAttachViewToParents++;
            super.attachViewToParent(child, index, params);
        }

        @Override
        protected void removeDetachedView(final View child, final boolean animate) {
            if (mCounters != null) mCounters.mRemoveDetachedViews++;
            super.removeDetachedView(child, animate);
        }
    }

    private static final class LifecycleCard extends FrameLayout implements RowLifecycle {
        private final OperationCounters mCounters;
        private final List<String> mEvents = new ArrayList<>();
        private int mBoundRevision;

        LifecycleCard(
                final Context context, final boolean focusable, final OperationCounters counters) {
            super(context);
            mCounters = counters;
            final View child = new View(context);
            child.setId(CARD_CHILD_ID);
            child.setFocusable(focusable);
            child.setFocusableInTouchMode(focusable);
            addView(child, new FrameLayout.LayoutParams(16, 16));
        }

        void resetEvents() {
            mEvents.clear();
        }

        @Override
        protected void onAttachedToWindow() {
            if (mCounters != null) mCounters.mChildAttachedToWindow++;
            super.onAttachedToWindow();
        }

        @Override
        protected void onDetachedFromWindow() {
            if (mCounters != null) mCounters.mChildDetachedFromWindow++;
            mEvents.add("detached");
            super.onDetachedFromWindow();
        }

        @Override
        public void onRowUnbound() {
            mEvents.add("unbound");
        }

        @Override
        public void onRowReleased() {
            mEvents.add("released");
        }
    }

    private static final class LifecycleRows extends BaseAdapter
            implements FixedItemExtentProvider, SharedRowPoolProvider {
        private final int mCount;
        private final int mSize;
        private final OperationCounters mCounters;
        private boolean mRejectConvert;
        private boolean mThrowOnBind;
        private RuntimeException mBindException;
        private int mRevision;
        private Runnable mOnBind;
        private View.OnLayoutChangeListener mLayoutListener;
        private SharedRowPool mSharedPool;
        private LifecycleRows mReplaceOnBind;
        private AbstractAdapterView<Adapter, ?> mReplaceTarget;

        LifecycleRows(final int count, final int size, final OperationCounters counters) {
            mCount = count;
            mSize = size;
            mCounters = counters;
        }

        @Override
        public SharedRowPool getSharedRowPool(final int viewType) {
            return mSharedPool;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public int getFixedItemExtent(final ViewGroup viewport, final boolean vertical) {
            return mSize;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            if (mBindException != null) {
                throw mBindException;
            }
            if (mThrowOnBind) {
                throw new IllegalStateException("Simulated bind failure");
            }
            if (mCounters != null) mCounters.mBinds++;
            final LifecycleCard card;
            if (convertView == null || mRejectConvert) {
                if (mCounters != null) mCounters.mCreates++;
                card = new LifecycleCard(parent.getContext(), false, mCounters);
                if (mSize > 0) {
                    card.setLayoutParams(
                            new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, mSize));
                }
            } else {
                card = (LifecycleCard) convertView;
            }
            card.mBoundRevision = mRevision;
            card.mEvents.add("bind " + position);
            if (mLayoutListener != null) {
                card.addOnLayoutChangeListener(mLayoutListener);
            }
            if (mOnBind != null) {
                final Runnable callback = mOnBind;
                mOnBind = null;
                callback.run();
            }
            if (mReplaceOnBind != null) {
                final LifecycleRows replacement = mReplaceOnBind;
                mReplaceOnBind = null;
                mReplaceTarget.setAdapter(replacement);
            }
            return card;
        }
    }

    private static final class FocusableRows extends BaseAdapter
            implements FixedItemExtentProvider {
        private final int mCount;
        private final int mSize;
        private int mCreates;

        FocusableRows(final int count, final int size) {
            mCount = count;
            mSize = size;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public int getFixedItemExtent(final ViewGroup viewport, final boolean vertical) {
            return mSize;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            if (convertView != null) {
                return convertView;
            }
            mCreates++;
            final FrameLayout card = new FrameLayout(parent.getContext());
            card.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, mSize));
            final View child = new View(parent.getContext());
            child.setId(CARD_CHILD_ID);
            child.setFocusable(true);
            child.setFocusableInTouchMode(true);
            card.addView(child, new FrameLayout.LayoutParams(16, 16));
            return card;
        }
    }
}
