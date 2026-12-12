// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.*;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.graphics.Rect;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.TimeoutException;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayoutLookup;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class RuntimeLayoutInstrumentedTest {
    private static final int CONTROL = android.R.id.button2;
    private static final int PADDING = 5;
    private static final int EDGE = 103;

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mActivity =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Test
    public void nativeVerticalRetainsTheActivePrintInLtr() throws TimeoutException {
        exercise(false, true, false);
    }

    @Test
    public void nativeVerticalRetainsTheActivePrintInRtl() throws TimeoutException {
        exercise(false, true, true);
    }

    @Test
    public void nativeHorizontalRetainsTheActivePrintInLtr() throws TimeoutException {
        exercise(false, false, false);
    }

    @Test
    public void nativeHorizontalRetainsTheActivePrintInRtl() throws TimeoutException {
        exercise(false, false, true);
    }

    @Test
    public void recyclerVerticalRetainsTheActivePrintInLtr() throws TimeoutException {
        exercise(true, true, false);
    }

    @Test
    public void recyclerVerticalRetainsTheActivePrintInRtl() throws TimeoutException {
        exercise(true, true, true);
    }

    @Test
    public void recyclerHorizontalRetainsTheActivePrintInLtr() throws TimeoutException {
        exercise(true, false, false);
    }

    @Test
    public void recyclerHorizontalRetainsTheActivePrintInRtl() throws TimeoutException {
        exercise(true, false, true);
    }

    @Test
    public void aLayoutRequestedByAnAttachingChildAppearsAtTheOriginalPrintEdge()
            throws TimeoutException {
        final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        final UiAutomation service = instrumentation.getUiAutomation();
        final AccessibilityManager access =
                (AccessibilityManager)
                        instrumentation
                                .getTargetContext()
                                .getSystemService(Context.ACCESSIBILITY_SERVICE);
        final long deadline = SystemClock.uptimeMillis() + 5000;
        while (!access.isEnabled() && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(10);
        assertTrue("Accessibility is enabled before the gallery binds", access.isEnabled());
        final Gallery gallery = new Gallery(true, true, false);
        mActivity.getScenario().onActivity(gallery);
        mActivity.getScenario().onActivity(new SwitchDuringAttach(gallery));
        service.waitForIdle(100, 5000);
        final AccessibilityNodeInfo print = node(service, "Print 111");
        final AccessibilityNodeInfo.CollectionItemInfo item = print.getCollectionItemInfo();
        assertNotNull(item);
        assertEquals(11, item.getRowIndex());
        assertEquals(1, item.getColumnIndex());
        final Rect bounds = new Rect();
        print.getBoundsInScreen(bounds);
        assertEquals(gallery.mScreenStart + PADDING + EDGE, bounds.top);
        final AccessibilityNodeInfo focused = service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        assertNotNull(focused);
        assertEquals("Open print 111", focused.getContentDescription());
    }

    private static final class SwitchDuringAttach
            implements ActivityAction<HarnessActivity>,
                    RecyclerView.OnChildAttachStateChangeListener {
        private final Gallery mGallery;

        SwitchDuringAttach(final Gallery gallery) {
            mGallery = gallery;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            final int[] origin = new int[2];
            mGallery.mHost.getLocationOnScreen(origin);
            mGallery.mScreenStart = origin[1];
            mGallery.mRecycler.addOnChildAttachStateChangeListener(this);
            mGallery.change(SectionLayout.grid(2));
        }

        @Override
        public void onChildViewAttachedToWindow(final View view) {
            mGallery.mRecycler.removeOnChildAttachStateChangeListener(this);
            mGallery.change(mGallery.diagonal());
        }

        @Override
        public void onChildViewDetachedFromWindow(final View view) {}
    }

    private void exercise(final boolean recycler, final boolean vertical, final boolean rtl)
            throws TimeoutException {
        final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        final UiAutomation service = instrumentation.getUiAutomation();
        final AccessibilityManager access =
                (AccessibilityManager)
                        instrumentation
                                .getTargetContext()
                                .getSystemService(Context.ACCESSIBILITY_SERVICE);
        final AccessibilityServiceInfo info = service.getServiceInfo();
        final int flags = info.flags;
        info.flags |= AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE;
        service.setServiceInfo(info);
        try {
            final long deadline = SystemClock.uptimeMillis() + 5000;
            while (!access.isTouchExplorationEnabled() && SystemClock.uptimeMillis() < deadline)
                SystemClock.sleep(10);
            assertTrue(access.isTouchExplorationEnabled());
            final Gallery gallery = new Gallery(recycler, vertical, rtl);
            mActivity.getScenario().onActivity(gallery);
            service.waitForIdle(100, 5000);
            focusService(service, 110);
            switchTo(gallery, SectionLayout.grid(2), service, 5, 1, 110, true);
            switchTo(gallery, gallery.diagonal(), service, 11, 1, 110, true);
            switchTo(gallery, SectionLayout.rows(), service, 11, 0, 110, true);
            mActivity.getScenario().onActivity(new FocusOutside(gallery));
            service.waitForIdle(100, 5000);
            focusService(service, 111);
            switchTo(gallery, gallery.diagonal(), service, 11, 1, 111, false);
            mActivity.getScenario().onActivity(new FocusPrint(gallery));
            switchTo(gallery, SectionLayout.grid(2), service, 5, 1, 111, true);
            final int key = vertical ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_UP;
            service.executeAndWaitForEvent(
                    new PressDirection(instrumentation, key),
                    RuntimeLayoutInstrumentedTest::neighborFocused,
                    5000);
            final AccessibilityNodeInfo neighbor =
                    service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
            assertNotNull(neighbor);
            assertEquals("Open print 110", neighbor.getContentDescription());
        } finally {
            info.flags = flags;
            service.setServiceInfo(info);
        }
    }

    private static boolean neighborFocused(final AccessibilityEvent event) {
        if (event.getEventType() != AccessibilityEvent.TYPE_VIEW_FOCUSED) return false;
        final AccessibilityNodeInfo source = event.getSource();
        return source != null && TextUtils.equals("Open print 110", source.getContentDescription());
    }

    private static final class PressDirection implements Runnable {
        private final Instrumentation mInstrumentation;
        private final int mKey;

        PressDirection(final Instrumentation instrumentation, final int key) {
            mInstrumentation = instrumentation;
            mKey = key;
        }

        @Override
        public void run() {
            mInstrumentation.sendKeyDownUpSync(mKey);
        }
    }

    private void switchTo(
            final Gallery gallery,
            final SectionLayout layout,
            final UiAutomation service,
            final int along,
            final int cross,
            final int accessiblePrint,
            final boolean keyboard)
            throws TimeoutException {
        mActivity.getScenario().onActivity(new SwitchPolicy(gallery, layout, keyboard));
        service.waitForIdle(100, 5000);
        final AccessibilityNodeInfo keyboardNode =
                service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        assertNotNull(keyboardNode);
        assertEquals(
                keyboard ? "Open print 111" : "Outside gallery",
                keyboardNode.getContentDescription());
        final AccessibilityNodeInfo accessible =
                service.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY);
        assertNotNull(accessible);
        assertEquals("Open print " + accessiblePrint, accessible.getContentDescription());
        final AccessibilityNodeInfo print = node(service, "Print 111");
        if (gallery.mNative != null) {
            assertTrue("Print 111 should still be checkable", print.isCheckable());
            assertTrue(
                    print.getActionList()
                            .contains(
                                    AccessibilityNodeInfo.AccessibilityAction
                                            .ACTION_CLEAR_SELECTION));
        }
        final AccessibilityNodeInfo.CollectionItemInfo item = print.getCollectionItemInfo();
        assertNotNull(item);
        assertEquals(gallery.mVertical ? along : cross, item.getRowIndex());
        assertEquals(gallery.mVertical ? cross : along, item.getColumnIndex());
        assertEquals(1, item.getRowSpan());
        assertEquals(1, item.getColumnSpan());
        final Rect bounds = new Rect();
        print.getBoundsInScreen(bounds);
        assertEquals(
                gallery.mScreenStart + PADDING + EDGE,
                gallery.mVertical ? bounds.top : bounds.left);
    }

    private static void focusService(final UiAutomation service, final int print)
            throws TimeoutException {
        final AccessibilityNodeInfo target = node(service, "Open print " + print);
        assertTrue(
                target.isAccessibilityFocused()
                        || target.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS));
        service.waitForIdle(100, 5000);
    }

    private static AccessibilityNodeInfo node(final UiAutomation service, final String label) {
        final AccessibilityNodeInfo root = service.getRootInActiveWindow();
        assertNotNull(root);
        AccessibilityNodeInfo result = null;
        for (final AccessibilityNodeInfo node : root.findAccessibilityNodeInfosByText(label)) {
            if (node.refresh()
                    && node.isVisibleToUser()
                    && TextUtils.equals(label, node.getContentDescription())) {
                assertNull("Duplicate " + label, result);
                result = node;
            }
        }
        assertNotNull(label, result);
        return result;
    }

    private static final class SwitchPolicy implements ActivityAction<HarnessActivity> {
        final Gallery mGallery;
        final SectionLayout mPolicy;
        final boolean mKeyboard;

        SwitchPolicy(final Gallery gallery, final SectionLayout policy, final boolean keyboard) {
            mGallery = gallery;
            mPolicy = policy;
            mKeyboard = keyboard;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            assertEquals("Print edge before the switch", EDGE, mGallery.edge(mGallery.row(11)));
            mGallery.change(mPolicy);
            mGallery.size();
            final View tile = mGallery.row(11);
            assertEquals(EDGE, mGallery.edge(tile));
            if (mKeyboard) assertSame(tile.findViewById(CONTROL), mGallery.mHost.findFocus());
            else assertTrue(mGallery.mOutside.isFocused());
            if (mGallery.mNative != null) {
                assertEquals(110, mGallery.mNative.getSelectedItemId());
                assertTrue("Checked print 111 lost its highlight", tile.isActivated());
                assertTrue(mGallery.mNative.isItemChecked(11));
                assertTrue(mGallery.mNative.isItemChecked(61));
                assertFalse(mGallery.mNative.isItemChecked(10));
                final long[] checked = mGallery.mNative.getCheckedItemIds();
                Arrays.sort(checked);
                assertArrayEquals(new long[] {111, 161}, checked);
            }
            final int[] screen = new int[2];
            mGallery.mHost.getLocationOnScreen(screen);
            mGallery.mScreenStart = screen[mGallery.mVertical ? 1 : 0];
        }
    }

    private static final class FocusPrint implements ActivityAction<HarnessActivity> {
        private final Gallery mGallery;

        FocusPrint(final Gallery gallery) {
            mGallery = gallery;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            assertTrue(mGallery.row(11).findViewById(CONTROL).requestFocus());
        }
    }

    private static final class FocusOutside implements ActivityAction<HarnessActivity> {
        private final Gallery mGallery;

        FocusOutside(final Gallery gallery) {
            mGallery = gallery;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            assertTrue(mGallery.mOutside.requestFocus());
        }
    }

    private static final class Gallery
            implements ActivityAction<HarnessActivity>, SectionLayoutLookup<Object> {
        final boolean mBridge, mVertical, mRtl;
        ViewGroup mHost;
        View mOutside;
        RecyclerView mRecycler;
        PatternLayoutManager mManager;
        GridPatternView<BaseAdapter> mNative;
        SectionLayout mPolicy;
        int mScreenStart;

        Gallery(final boolean bridge, final boolean vertical, final boolean rtl) {
            mBridge = bridge;
            mVertical = vertical;
            mRtl = rtl;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            mOutside = new Button(activity);
            mOutside.setContentDescription("Outside gallery");
            mOutside.setFocusableInTouchMode(true);
            activity.content().addView(mOutside, new FrameLayout.LayoutParams(14, 14));
            final GridPatternItemDefinition square = new GridPatternItemDefinition(0, 0, 1, 1);
            if (mBridge) {
                mRecycler = new RecyclerView(activity);
                mRecycler.setItemAnimator(null);
                mManager =
                        new PatternLayoutManager(
                                mVertical ? RecyclerView.VERTICAL : RecyclerView.HORIZONTAL,
                                0,
                                1f,
                                Collections.singletonList(
                                        new GridPatternGroupDefinition(
                                                mVertical, Collections.singletonList(square))));
                mRecycler.setLayoutManager(mManager);
                mRecycler.setAdapter(new RecyclerPhotos());
                mHost = mRecycler;
            } else {
                final int resource =
                        mVertical
                                ? R.layout.instrumented_finite_square_pattern
                                : R.layout.instrumented_runtime_horizontal;
                final View inflated =
                        activity.getLayoutInflater().inflate(resource, activity.content(), false);
                mNative = inflated.findViewById(R.id.parchment_view);
                mNative.addGridPatternGroupDefinition(Collections.singletonList(square));
                mNative.setAdapter(new NativePhotos());
                mHost = mNative;
            }
            change(SectionLayout.rows());
            mHost.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            mHost.setLayoutDirection(mRtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
            mHost.setPadding(
                    mVertical ? 7 : PADDING,
                    mVertical ? PADDING : 7,
                    mVertical ? 11 : 13,
                    mVertical ? 13 : 11);
            activity.content()
                    .addView(
                            mHost,
                            new FrameLayout.LayoutParams(
                                    mVertical ? 138 : 198, mVertical ? 198 : 138));
            size();
            if (mRecycler != null) mRecycler.scrollBy(mVertical ? 0 : 1217, mVertical ? 1217 : 0);
            else ((AbstractAdapterView<?, ?>) mNative).scrollForInput(-1217);
            final View tile = row(11);
            assertEquals(EDGE, edge(tile));
            assertTrue(tile.findViewById(CONTROL).requestFocus());
            if (mNative != null) {
                mNative.setSelection(10);
                mNative.setItemAnimationsEnabled(true);
                mNative.setMultiSelectEnabled(true);
                mNative.setItemChecked(11, true);
                mNative.setItemChecked(61, true);
            }
        }

        @Override
        public SectionLayout layoutFor(final Object adapter) {
            return mPolicy;
        }

        void change(final SectionLayout policy) {
            mPolicy = policy;
            if (mNative == null) mManager.setSectionLayoutLookup(this);
            else mNative.setSectionLayoutLookup(this);
        }

        SectionLayout diagonal() {
            return SectionLayout.mosaic(
                    new GridPatternGroupDefinition(
                            mVertical,
                            Arrays.asList(
                                    new GridPatternItemDefinition(0, 0, 1, 1),
                                    new GridPatternItemDefinition(1, 1, 1, 1))));
        }

        void size() {
            final int w = mVertical ? 138 : 198, h = mVertical ? 198 : 138;
            mHost.measure(
                    View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
            mHost.layout(0, 0, w, h);
        }

        int edge(final View tile) {
            return (mVertical ? tile.getTop() : tile.getLeft()) - PADDING;
        }

        View row(final int pos) {
            for (int i = 0; i < mHost.getChildCount(); i++) {
                final View child = mHost.getChildAt(i);
                if ((mNative != null
                                ? mNative.getPositionForView(child)
                                : mRecycler.getChildAdapterPosition(child))
                        == pos) return child;
            }
            throw new AssertionError("Missing print " + pos);
        }
    }

    private static View tile(final ViewGroup host) {
        final FrameLayout row = new FrameLayout(host.getContext());
        row.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        final Button button = new Button(host.getContext());
        button.setId(CONTROL);
        button.setFocusableInTouchMode(true);
        final FrameLayout.LayoutParams bounds =
                new FrameLayout.LayoutParams(24, 24, Gravity.TOP | Gravity.LEFT);
        bounds.setMargins(24, 24, 0, 0);
        row.addView(button, bounds);
        return row;
    }

    private static void bind(final View row, final int position) {
        row.setContentDescription("Print " + (100 + position));
        row.findViewById(CONTROL).setContentDescription("Open print " + (100 + position));
    }

    private static final class NativePhotos extends BaseAdapter {
        @Override
        public int getCount() {
            return 80;
        }

        @Override
        public Long getItem(final int position) {
            return getItemId(position);
        }

        @Override
        public long getItemId(final int position) {
            return 100L + position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View previous, final ViewGroup host) {
            final View row = previous == null ? tile(host) : previous;
            bind(row, position);
            return row;
        }
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        Holder(final View row) {
            super(row);
        }
    }

    private static final class RecyclerPhotos extends RecyclerView.Adapter<Holder> {
        RecyclerPhotos() {
            setHasStableIds(true);
        }

        @Override
        public int getItemCount() {
            return 80;
        }

        @Override
        public long getItemId(final int position) {
            return 100L + position;
        }

        @Override
        public Holder onCreateViewHolder(final ViewGroup host, final int type) {
            return new Holder(tile(host));
        }

        @Override
        public void onBindViewHolder(final Holder holder, final int position) {
            bind(holder.itemView, position);
        }
    }
}
