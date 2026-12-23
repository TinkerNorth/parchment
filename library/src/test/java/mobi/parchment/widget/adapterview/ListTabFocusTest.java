// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import java.util.ArrayList;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {24, 28, 36})
public final class ListTabFocusTest {
    private static final int SIZE = 80;
    private FrameLayout mHost;
    private View mButton;

    @Before
    public void setUp() {
        final Context context = RuntimeEnvironment.getApplication();
        mHost = new FrameLayout(context);
        mHost.setFocusable(true);
        mHost.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        mButton = new View(context);
        mButton.setFocusableInTouchMode(true);
        mHost.addView(mButton, SIZE, SIZE);
    }

    @Test
    public void aCollapsedHostCannotBecomeAStopByClippingAChild() {
        assertTrue(clippedStops(0, SIZE, View.FOCUSABLES_ALL).isEmpty());
        assertTrue(clippedStops(SIZE, 0, View.FOCUSABLES_ALL).isEmpty());
    }

    @Test
    public void aDisabledHostCannotBecomeAStopByClippingAChild() {
        mHost.setFocusableInTouchMode(true);
        mHost.setEnabled(false);
        assertTrue(clippedStops(SIZE, SIZE, View.FOCUSABLES_TOUCH_MODE).isEmpty());
    }

    @Test
    public void aKeyboardOnlyDeviceIgnoresTouchscreenBlocking() {
        final PackageManager manager = mHost.getContext().getPackageManager();
        shadowOf(manager).setSystemFeature(PackageManager.FEATURE_TOUCHSCREEN, false);
        mHost.setTouchscreenBlocksFocus(true);
        check(SIZE, SIZE, View.FOCUSABLES_ALL, true);
    }

    @Test
    public void aTouchscreenHonorsTheBlockUnlessTheHostAllowsTouchFocus() {
        final PackageManager manager = mHost.getContext().getPackageManager();
        shadowOf(manager).setSystemFeature(PackageManager.FEATURE_TOUCHSCREEN, true);
        mHost.setTouchscreenBlocksFocus(true);
        check(SIZE, SIZE, View.FOCUSABLES_ALL, false);
        mHost.setFocusableInTouchMode(true);
        check(SIZE, SIZE, View.FOCUSABLES_ALL, true);
    }

    @Test
    @Config(sdk = {28, 36})
    public void aFocusedClusterAllowsKeyboardTraversalWithinIt() {
        final Context context = mHost.getContext();
        shadowOf(context.getPackageManager())
                .setSystemFeature(PackageManager.FEATURE_TOUCHSCREEN, true);
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setContentView(mHost);
        mHost.setTouchscreenBlocksFocus(true);
        mHost.setKeyboardNavigationCluster(true);
        mButton.setTranslationX(SIZE);
        ProfileViews.layoutExact(mHost, SIZE, SIZE);
        mHost.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
        assertTrue(mHost.requestFocusFromTouch());
        mHost.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        assertTrue(mHost.isFocused());
        final ArrayList<View> clipped = stops(View.FOCUSABLES_ALL);
        assertTrue(clipped.contains(mButton));
        assertFalse(clipped.contains(mHost));
        final ListTabFocus tabs = new ListTabFocus(mHost);
        tabs.filter(clipped, 0, View.FOCUSABLES_ALL);
        assertEquals(1, clipped.size());
        assertEquals(mHost, clipped.get(0));
    }

    @Test
    @Config(sdk = {28, 36})
    public void onlyClustersBelowTheRootCanOwnKeyboardNavigation() {
        final Context context = mHost.getContext();
        shadowOf(context.getPackageManager())
                .setSystemFeature(PackageManager.FEATURE_TOUCHSCREEN, true);
        mHost.setTouchscreenBlocksFocus(true);
        mHost.setKeyboardNavigationCluster(true);
        check(SIZE, SIZE, View.FOCUSABLES_ALL, true);
        final FrameLayout root = new FrameLayout(context);
        root.setKeyboardNavigationCluster(true);
        root.addView(mHost);
        check(SIZE, SIZE, View.FOCUSABLES_ALL, false);
    }

    @Test
    @Config(sdk = {28, 36})
    public void aNestedNavigationClusterUsesTheOuterTouchscreenPolicy() {
        final Context context = mHost.getContext();
        shadowOf(context.getPackageManager())
                .setSystemFeature(PackageManager.FEATURE_TOUCHSCREEN, true);
        final FrameLayout root = new FrameLayout(context);
        final FrameLayout outer = new FrameLayout(context);
        root.addView(outer);
        outer.addView(mHost);
        mHost.setTouchscreenBlocksFocus(true);
        mHost.setKeyboardNavigationCluster(true);
        check(SIZE, SIZE, View.FOCUSABLES_ALL, false);
        outer.setKeyboardNavigationCluster(true);
        check(SIZE, SIZE, View.FOCUSABLES_ALL, true);
    }

    @Test
    public void aTouchSearchRequiresATouchFocusableHost() {
        check(SIZE, SIZE, View.FOCUSABLES_ALL, true);
        check(SIZE, SIZE, View.FOCUSABLES_TOUCH_MODE, false);
        mHost.setFocusableInTouchMode(true);
        check(SIZE, SIZE, View.FOCUSABLES_TOUCH_MODE, true);
    }

    private void check(
            final int width, final int height, final int mode, final boolean acceptsHost) {
        mButton.setVisibility(View.INVISIBLE);
        ProfileViews.layoutExact(mHost, width, height);
        final ArrayList<View> expected = stops(mode);
        assertEquals(acceptsHost, expected.contains(mHost));
        assertEquals(expected, clippedStops(width, height, mode));
    }

    private ArrayList<View> clippedStops(final int width, final int height, final int mode) {
        mButton.setVisibility(View.VISIBLE);
        ProfileViews.layoutExact(mHost, width, height);
        mButton.setTranslationX(width);
        final ArrayList<View> clipped = stops(mode);
        assertTrue(clipped.contains(mButton));
        assertFalse(clipped.contains(mHost));
        final ListTabFocus tabs = new ListTabFocus(mHost);
        tabs.filter(clipped, 0, mode);
        return clipped;
    }

    private ArrayList<View> stops(final int mode) {
        final ArrayList<View> result = new ArrayList<>();
        mHost.addFocusables(result, View.FOCUS_FORWARD, mode);
        return result;
    }
}
