// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.RecyclerViewAccessibilityDelegate;
import java.util.Collections;
import mobi.parchment.R;
import mobi.parchment.engine.PatternViewportEngine;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class PatternAccessibilityBridgeTest {

    @Test
    public void resolveScrollActionInvertsForwardAndBackwardOnlyWhenReversed() {
        assertThat(
                        PatternAccessibilityBridge.resolveScrollAction(
                                AccessibilityNodeInfoCompat.ACTION_SCROLL_FORWARD, false))
                .isEqualTo(AccessibilityNodeInfoCompat.ACTION_SCROLL_FORWARD);
        assertThat(
                        PatternAccessibilityBridge.resolveScrollAction(
                                AccessibilityNodeInfoCompat.ACTION_SCROLL_BACKWARD, false))
                .isEqualTo(AccessibilityNodeInfoCompat.ACTION_SCROLL_BACKWARD);
        assertThat(
                        PatternAccessibilityBridge.resolveScrollAction(
                                AccessibilityNodeInfoCompat.ACTION_CLICK, false))
                .isEqualTo(AccessibilityNodeInfoCompat.ACTION_CLICK);

        assertThat(
                        PatternAccessibilityBridge.resolveScrollAction(
                                AccessibilityNodeInfoCompat.ACTION_SCROLL_FORWARD, true))
                .isEqualTo(AccessibilityNodeInfoCompat.ACTION_SCROLL_BACKWARD);
        assertThat(
                        PatternAccessibilityBridge.resolveScrollAction(
                                AccessibilityNodeInfoCompat.ACTION_SCROLL_BACKWARD, true))
                .isEqualTo(AccessibilityNodeInfoCompat.ACTION_SCROLL_FORWARD);
        assertThat(
                        PatternAccessibilityBridge.resolveScrollAction(
                                AccessibilityNodeInfoCompat.ACTION_CLICK, true))
                .isEqualTo(AccessibilityNodeInfoCompat.ACTION_CLICK);
    }

    @Test
    public void attachStateChangeAndObtainCoverDelegateHydrationAndGuards() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final AccessibilityManager manager =
                (AccessibilityManager) activity.getSystemService(Context.ACCESSIBILITY_SERVICE);
        shadowOf(manager).setEnabled(false);

        final PatternAccessibilityBridge bridge = new PatternAccessibilityBridge();
        // State change while detached is a no-op.
        bridge.onAccessibilityStateChanged(true);
        bridge.onAccessibilityStateChanged(false);

        // Context with null AccessibilityManager attaches and detaches cleanly.
        final Context noA11yContext =
                new ContextWrapper(activity) {
                    @Override
                    public Object getSystemService(final String name) {
                        if (Context.ACCESSIBILITY_SERVICE.equals(name)) return null;
                        return super.getSystemService(name);
                    }
                };
        final RecyclerView noA11yHost = new RecyclerView(noA11yContext);
        bridge.attach(noA11yHost);
        bridge.detach();

        // Mount real host and attach twice to cover re-attach listener removal.
        final RecyclerView host = new RecyclerView(activity);
        final ObtainLayoutManager layout = new ObtainLayoutManager(bridge);
        final SimpleAdapter adapter = new SimpleAdapter(4);
        activity.setContentView(host);
        host.setLayoutManager(layout);
        host.setAdapter(adapter);
        bridge.attach(host);
        bridge.attach(host);

        // State change enabled=true while manager reports disabled is ignored.
        bridge.onAccessibilityStateChanged(true);
        assertThat(host.isLayoutRequested()).isTrue();

        // Enable accessibility and fire state change to trigger custom delegate refresh.
        shadowOf(manager).setEnabled(true);
        bridge.onAccessibilityStateChanged(false);
        bridge.onAccessibilityStateChanged(true);

        // Test obtain branches during real layout pass:
        // 1) host delegate null
        host.setAccessibilityDelegateCompat(null);
        layout(host);
        assertThat(host.getChildCount()).isEqualTo(4);

        // 2) itemDelegate null
        host.setAccessibilityDelegateCompat(
                new RecyclerViewAccessibilityDelegate(host) {
                    @Override
                    public AccessibilityDelegateCompat getItemDelegate() {
                        return null;
                    }
                });
        layout(host);

        // 3) real itemDelegate with:
        //    - pos 0: auto importance, no delegate -> sets YES + itemDelegate
        //    - pos 1: explicit NO importance, no delegate -> keeps NO + itemDelegate
        //    - pos 2: custom app delegate with refresh enabled -> rebinds via bindViewToPosition
        //    - pos 3: preLayout=true -> untouched
        final RecyclerViewAccessibilityDelegate realDelegate =
                new RecyclerViewAccessibilityDelegate(host);
        host.setAccessibilityDelegateCompat(realDelegate);
        bridge.onAccessibilityStateChanged(true);
        adapter.mConfigureCustomDelegates = true;
        adapter.notifyDataSetChanged();
        layout.mPreLayoutLastChild = true;
        layout(host);

        final View v0 = layout.findViewByPosition(0);
        final View v1 = layout.findViewByPosition(1);
        final View v2 = layout.findViewByPosition(2);
        assertThat(v0.getImportantForAccessibility())
                .isEqualTo(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        assertThat(ViewCompat.getAccessibilityDelegate(v0))
                .isSameAs(realDelegate.getItemDelegate());
        assertThat(v1.getImportantForAccessibility())
                .isEqualTo(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        assertThat(ViewCompat.getAccessibilityDelegate(v1))
                .isSameAs(realDelegate.getItemDelegate());
        assertThat(v2).isNotNull();

        // Re-attaching when children exist and accessibility is already enabled requests layout.
        bridge.finishLayout();
        bridge.attach(host);

        // Calling obtain again when custom delegate exists and refresh is false skips rebind.
        bridge.finishLayout();
        layout(host);
        bridge.detach();
    }

    @Test
    public void chapterActionsCollectionSizeItemInfoAndEventBoundsCoverAllBranches() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final RecyclerView host = new RecyclerView(activity);
        activity.setContentView(host);
        final PatternAccessibilityBridge bridge = new PatternAccessibilityBridge();

        // handlesChapterAction checks.
        assertThat(PatternAccessibilityBridge.handlesChapterAction(R.id.parchment_next_chapter))
                .isTrue();
        assertThat(PatternAccessibilityBridge.handlesChapterAction(R.id.parchment_previous_chapter))
                .isTrue();
        assertThat(
                        PatternAccessibilityBridge.handlesChapterAction(
                                AccessibilityNodeInfoCompat.ACTION_CLICK))
                .isFalse();

        // collectionSize null / empty / non-empty along & across.
        final PatternViewportEngine empty = engineForSections(false, new int[] {0}, false);
        final PatternViewportEngine nonEmpty = engineForSections(false, new int[] {3, 3}, true);
        assertThat(PatternAccessibilityBridge.collectionSize(null, true)).isZero();
        assertThat(PatternAccessibilityBridge.collectionSize(empty, true)).isZero();
        assertThat(PatternAccessibilityBridge.collectionSize(nonEmpty, true)).isPositive();
        assertThat(PatternAccessibilityBridge.collectionSize(nonEmpty, false)).isPositive();

        // describeCollection: disabled host, null host, null engine, and reverseLayout scroll
        // flags.
        final AccessibilityNodeInfoCompat info = AccessibilityNodeInfoCompat.obtain();
        host.setEnabled(false);
        bridge.describeCollection(host, info, nonEmpty, 1L, 0, false, 0L, 100L);
        bridge.describeCollection(null, info, nonEmpty, 1L, 0, true, 50L, 100L);
        assertThat(info.getActionList())
                .contains(
                        AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_FORWARD,
                        AccessibilityNodeInfoCompat.AccessibilityActionCompat
                                .ACTION_SCROLL_BACKWARD);

        final AccessibilityNodeInfoCompat atEnd = AccessibilityNodeInfoCompat.obtain();
        bridge.describeCollection(host, atEnd, null, 1L, 0, true, 100L, 100L);
        assertThat(atEnd.getActionList())
                .doesNotContain(
                        AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_FORWARD)
                .contains(
                        AccessibilityNodeInfoCompat.AccessibilityActionCompat
                                .ACTION_SCROLL_BACKWARD);

        final AccessibilityNodeInfoCompat atStart = AccessibilityNodeInfoCompat.obtain();
        bridge.describeCollection(host, atStart, null, 1L, 0, true, 0L, 100L);
        assertThat(atStart.getActionList())
                .contains(
                        AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_FORWARD)
                .doesNotContain(
                        AccessibilityNodeInfoCompat.AccessibilityActionCompat
                                .ACTION_SCROLL_BACKWARD);

        // Chapter actions: no headings engine returns -1; previous from first heading returns -1.
        final PatternViewportEngine noHeadings = engineForSections(true, new int[] {4}, false);
        assertThat(bridge.requestChapterAction(null, 1L, 0, R.id.parchment_next_chapter))
                .isEqualTo(-1);
        assertThat(bridge.requestChapterAction(noHeadings, 1L, 0, R.id.parchment_next_chapter))
                .isEqualTo(-1);
        assertThat(bridge.requestChapterAction(nonEmpty, 1L, 0, R.id.parchment_previous_chapter))
                .isEqualTo(-1);
        assertThat(bridge.requestChapterAction(nonEmpty, 1L, 0, R.id.parchment_next_chapter))
                .isEqualTo(3);
        assertThat(bridge.pendingChapterHeading(1L)).isEqualTo(3);

        // onChapterArrived with null heading or hidden heading clears without announcing.
        final int[] announced = new int[1];
        bridge.onChapterArrived(3, null, (first, heading) -> announced[0]++);
        assertThat(announced[0]).isZero();

        final View hidden = new View(activity);
        hidden.setVisibility(View.GONE);
        assertThat(bridge.requestChapterAction(nonEmpty, 1L, 0, R.id.parchment_next_chapter))
                .isEqualTo(3);
        bridge.onChapterArrived(3, hidden, (first, heading) -> announced[0]++);
        assertThat(announced[0]).isZero();

        // Visible heading announces and remembers arrival cursor; token mismatch clears.
        final View shown = new View(activity);
        activity.setContentView(shown);
        assertThat(bridge.requestChapterAction(nonEmpty, 1L, 0, R.id.parchment_next_chapter))
                .isEqualTo(3);
        bridge.onChapterArrived(3, shown, (first, heading) -> announced[0]++);
        assertThat(announced[0]).isEqualTo(1);
        assertThat(bridge.pendingChapterHeading(2L)).isEqualTo(-1);

        // populateItemInfo guards & horizontal + heading/body coverage.
        final PatternPrefetchPlanner.GroupUnitsProvider provider =
                group -> PatternGroupUnits.fullBand(false, 1);
        final AccessibilityNodeInfoCompat itemInfo = AccessibilityNodeInfoCompat.obtain();
        PatternAccessibilityBridge.populateItemInfo(null, provider, 0, false, shown, itemInfo);
        PatternAccessibilityBridge.populateItemInfo(nonEmpty, provider, -1, false, shown, itemInfo);
        PatternAccessibilityBridge.populateItemInfo(nonEmpty, provider, 99, false, shown, itemInfo);
        PatternAccessibilityBridge.populateItemInfo(nonEmpty, provider, 0, false, shown, itemInfo);
        assertThat(itemInfo.isHeading()).isTrue();
        assertThat(itemInfo.getCollectionItemInfo()).isNotNull();

        final AccessibilityNodeInfoCompat bodyInfo = AccessibilityNodeInfoCompat.obtain();
        PatternAccessibilityBridge.populateItemInfo(nonEmpty, provider, 1, false, shown, bodyInfo);
        assertThat(bodyInfo.isHeading()).isFalse();

        // populateEventBounds skips null children.
        final AccessibilityEvent event = new AccessibilityEvent();
        PatternAccessibilityBridge.populateEventBounds(
                new NullChildLayoutManager(), pos -> true, event);
        assertThat(event.getFromIndex()).isEqualTo(RecyclerView.NO_POSITION);
        assertThat(event.getToIndex()).isEqualTo(RecyclerView.NO_POSITION);
    }

    private static void layout(final RecyclerView host) {
        host.measure(
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY));
        host.layout(0, 0, 200, 200);
    }

    private static PatternViewportEngine engineForSections(
            final boolean vertical, final int[] counts, final boolean withHeaders) {
        final PatternViewportEngine.TileSpec tile = new PatternViewportEngine.TileSpec(0, 0, 1, 1);
        final PatternViewportEngine.GroupSpec group =
                PatternViewportEngine.GroupSpec.of(vertical, Collections.singletonList(tile));
        final PatternViewportEngine.Template template =
                PatternViewportEngine.Template.of(vertical, Collections.singletonList(group));
        final PatternViewportEngine.SectionSpec[] specs =
                new PatternViewportEngine.SectionSpec[counts.length];
        for (int i = 0; i < counts.length; i++) {
            specs[i] = PatternViewportEngine.SectionSpec.grid(1, withHeaders ? 40 : 0, false, 0);
        }
        return PatternViewportEngine.forSections(template, counts, specs, 100, 0, 1f);
    }

    private static final class ObtainLayoutManager extends RecyclerView.LayoutManager {
        private final PatternAccessibilityBridge mBridge;
        boolean mPreLayoutLastChild;

        ObtainLayoutManager(final PatternAccessibilityBridge bridge) {
            mBridge = bridge;
        }

        @Override
        public RecyclerView.LayoutParams generateDefaultLayoutParams() {
            return new RecyclerView.LayoutParams(100, 40);
        }

        @Override
        public void onLayoutChildren(
                final RecyclerView.Recycler recycler, final RecyclerView.State state) {
            detachAndScrapAttachedViews(recycler);
            for (int i = 0; i < state.getItemCount(); i++) {
                final boolean pre = mPreLayoutLastChild && i == state.getItemCount() - 1;
                final View child = mBridge.obtain(recycler, i, pre);
                addView(child);
                measureChildWithMargins(child, 0, 0);
                layoutDecoratedWithMargins(child, 0, i * 40, 100, (i + 1) * 40);
            }
        }
    }

    private static final class NullChildLayoutManager extends RecyclerView.LayoutManager {
        @Override
        public RecyclerView.LayoutParams generateDefaultLayoutParams() {
            return new RecyclerView.LayoutParams(-2, -2);
        }

        @Override
        public int getChildCount() {
            return 1;
        }

        @Override
        public View getChildAt(final int index) {
            return null;
        }
    }

    private static final class SimpleHolder extends RecyclerView.ViewHolder {
        SimpleHolder(final View itemView) {
            super(itemView);
        }
    }

    private static final class SimpleAdapter extends RecyclerView.Adapter<SimpleHolder> {
        private final int mCount;
        boolean mConfigureCustomDelegates;

        SimpleAdapter(final int count) {
            mCount = count;
        }

        @Override
        public int getItemCount() {
            return mCount;
        }

        @Override
        public SimpleHolder onCreateViewHolder(final ViewGroup parent, final int viewType) {
            return new SimpleHolder(new View(parent.getContext()));
        }

        @Override
        public void onBindViewHolder(final SimpleHolder holder, final int position) {
            if (!mConfigureCustomDelegates) return;
            if (position == 1) {
                holder.itemView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                ViewCompat.setAccessibilityDelegate(holder.itemView, null);
            } else if (position == 2) {
                ViewCompat.setAccessibilityDelegate(
                        holder.itemView, new AccessibilityDelegateCompat());
            } else if (position == 0) {
                holder.itemView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
                ViewCompat.setAccessibilityDelegate(holder.itemView, null);
            }
        }
    }
}
