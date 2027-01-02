// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.UiAutomation;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction;
import android.view.accessibility.AccessibilityNodeInfo.CollectionItemInfo;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeoutException;
import mobi.parchment.harness.FixedSizeAdapter;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.test.R;
import mobi.parchment.testing.rules.AccessibilitySyncRule;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class PatternAccessibilityServiceInstrumentedTest {
    @Rule public final AccessibilitySyncRule mAccessibility = new AccessibilitySyncRule();

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mActivity =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Test
    public void serviceCanReachTheSparseTailAndReverseAtTheFiniteEdge() throws TimeoutException {
        final UiAutomation service = open(R.layout.instrumented_finite_square_pattern);
        AccessibilityNodeInfo group = collection(service);
        assertGroup(group, 0, 0, true);
        assertFalse(group.getActionList().contains(AccessibilityAction.ACTION_SCROLL_BACKWARD));
        group = scroll(service, group, AccessibilityAction.ACTION_SCROLL_FORWARD);
        assertGroup(group, 2, 2, true);
        group = scroll(service, group, AccessibilityAction.ACTION_SCROLL_FORWARD);
        assertGroup(group, 4, 4, false);
        assertFalse(group.getActionList().contains(AccessibilityAction.ACTION_SCROLL_FORWARD));
        group = scroll(service, group, AccessibilityAction.ACTION_SCROLL_BACKWARD);
        assertGroup(group, 2, 2, true);
    }

    @Test
    public void serviceCanCrossTheCircularSeamInBothDirectionsWithRealItemCoordinates()
            throws TimeoutException {
        final UiAutomation service = open(R.layout.instrumented_parallax_circular_pattern);
        AccessibilityNodeInfo group = collection(service);
        assertGroup(group, 0, 0, true);
        group = scroll(service, group, AccessibilityAction.ACTION_SCROLL_BACKWARD);
        assertGroup(group, 4, 4, false);
        group = scroll(service, group, AccessibilityAction.ACTION_SCROLL_FORWARD);
        assertGroup(group, 0, 0, true);
    }

    @Test
    public void centeredLoopExposesTheSparseFinalGroupToServiceScrollInBothDirections()
            throws TimeoutException {
        final UiAutomation service = open(R.layout.instrumented_centered_circular_sparse_pattern);
        AccessibilityNodeInfo group = collection(service);
        assertGroup(group, 0, 0, true);
        group = scroll(service, group, AccessibilityAction.ACTION_SCROLL_BACKWARD);
        assertGroup(group, 4, 4, false);
        group = scroll(service, group, AccessibilityAction.ACTION_SCROLL_FORWARD);
        assertGroup(group, 0, 0, true);
    }

    private UiAutomation open(final int layout) {
        final UiAutomation service = InstrumentationRegistry.getInstrumentation().getUiAutomation();
        AccessibilitySyncRule.awaitAccessibilityEnabled(
                InstrumentationRegistry.getInstrumentation().getTargetContext(),
                AccessibilitySyncRule.DEFAULT_TIMEOUT_MS);
        mActivity.getScenario().onActivity(new OpenPattern(layout));
        return service;
    }

    private static final class OpenPattern implements ActivityAction<HarnessActivity> {
        private final int mLayout;

        OpenPattern(final int layout) {
            mLayout = layout;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            final View root =
                    activity.getLayoutInflater().inflate(mLayout, activity.content(), false);
            final GridPatternView<BaseAdapter> grid = root.findViewById(R.id.parchment_view);
            grid.addGridPatternGroupDefinition(
                    Arrays.asList(
                            new GridPatternItemDefinition(0, 0, 2, 1),
                            new GridPatternItemDefinition(1, 2, 1, 1)));
            final int fill = ViewGroup.LayoutParams.MATCH_PARENT;
            grid.setAdapter(new FixedSizeAdapter(activity, 5, fill, fill));
            activity.content().addView(grid, new FrameLayout.LayoutParams(240, 160));
        }
    }

    private static AccessibilityNodeInfo scroll(
            final UiAutomation service,
            final AccessibilityNodeInfo group,
            final AccessibilityAction action)
            throws TimeoutException {
        assertTrue(group.getActionList().contains(action));
        assertTrue(group.performAction(action.getId()));
        return collection(service);
    }

    private static AccessibilityNodeInfo collection(final UiAutomation service)
            throws TimeoutException {
        service.waitForIdle(100, 5_000);
        final String app =
                InstrumentationRegistry.getInstrumentation().getTargetContext().getPackageName();
        final long deadline = SystemClock.uptimeMillis() + 5_000;
        do {
            AccessibilitySyncRule.clearCacheIfSupported(service);
            final AccessibilityNodeInfo root = service.getRootInActiveWindow();
            if (root != null
                    && root.refresh()
                    && android.text.TextUtils.equals(app, root.getPackageName())) {
                final AccessibilityNodeInfo group = findCollection(root);
                if (group != null && group.refresh()) return group;
            }
            SystemClock.sleep(16);
        } while (SystemClock.uptimeMillis() < deadline);
        throw new AssertionError("No attached pattern collection in the active test window");
    }

    private static AccessibilityNodeInfo findCollection(final AccessibilityNodeInfo node) {
        if (node.getCollectionInfo() != null) return node;
        for (int index = 0; index < node.getChildCount(); index++) {
            final AccessibilityNodeInfo child = node.getChild(index);
            if (child == null) continue;
            final AccessibilityNodeInfo match = findCollection(child);
            if (match != null) return match;
        }
        return null;
    }

    private static void assertGroup(
            final AccessibilityNodeInfo group,
            final int first,
            final int row,
            final boolean hasDetail) {
        assertEquals(3, group.getCollectionInfo().getColumnCount());
        final Set<String> photos = new HashSet<>();
        for (int index = 0; index < group.getChildCount(); index++) {
            final AccessibilityNodeInfo child = group.getChild(index);
            if (child == null || !child.refresh() || !child.isVisibleToUser()) continue;
            final CollectionItemInfo item = child.getCollectionItemInfo();
            assertNotNull("accessible tile " + child.getText(), item);
            assertNotNull(child.getText());
            final String label = child.getText().toString();
            assertTrue("Duplicate photo " + label, photos.add(label));
            if (Integer.toString(first).equals(label)) {
                assertEquals(row, item.getRowIndex());
                assertEquals(0, item.getColumnIndex());
                assertEquals(2, item.getRowSpan());
            } else {
                assertTrue("Unexpected detail in a partial group", hasDetail);
                assertEquals(Integer.toString(first + 1), label);
                assertEquals(row + 1, item.getRowIndex());
                assertEquals(2, item.getColumnIndex());
                assertEquals(1, item.getRowSpan());
            }
            assertEquals(1, item.getColumnSpan());
        }
        assertEquals("Visible photos", hasDetail ? 2 : 1, photos.size());
    }
}
