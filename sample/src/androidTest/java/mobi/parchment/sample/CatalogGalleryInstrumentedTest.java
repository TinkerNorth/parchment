// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.sample;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.concurrent.TimeoutException;
import mobi.parchment.CatalogActivity;
import mobi.parchment.DemoActivity;
import mobi.parchment.data.SampleDestination;
import mobi.parchment.data.Topic;
import mobi.parchment.host.SampleNavigator;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class CatalogGalleryInstrumentedTest {
    private static final long TIMEOUT = 5000;

    @Test
    public void switchingChaptersFromTheCatalogKeepsAccessibilityFocusOnTheSamePrint()
            throws TimeoutException {
        final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        final UiAutomation reader = instrumentation.getUiAutomation();
        final Context app = ApplicationProvider.getApplicationContext();
        final AccessibilityManager manager =
                (AccessibilityManager) app.getSystemService(Context.ACCESSIBILITY_SERVICE);
        final AccessibilityServiceInfo info = reader.getServiceInfo();
        final int flags = info.flags;
        final boolean wasExploring = manager.isTouchExplorationEnabled();
        try {
            info.flags |= AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE;
            reader.setServiceInfo(info);
            awaitExploration(manager, true);
            switchLayouts(instrumentation, reader, app);
        } finally {
            info.flags = flags;
            reader.setServiceInfo(info);
            awaitExploration(manager, wasExploring);
        }
    }

    private static void awaitExploration(
            final AccessibilityManager manager, final boolean enabled) {
        final long deadline = SystemClock.uptimeMillis() + TIMEOUT;
        while (manager.isTouchExplorationEnabled() != enabled
                && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(16);
        assertEquals("Touch exploration mode", enabled, manager.isTouchExplorationEnabled());
    }

    private static void switchLayouts(
            final Instrumentation instrumentation, final UiAutomation reader, final Context app)
            throws TimeoutException {
        final Intent sections =
                SampleNavigator.intent(app, SampleDestination.catalog(Topic.SECTIONS));
        try (ActivityScenario<CatalogActivity> catalog = ActivityScenario.launch(sections)) {
            assertEquals(Lifecycle.State.RESUMED, catalog.getState());
            final DemoActivity gallery = openGallery(instrumentation, reader, app);
            try {
                // A short sheet can be centered in the viewport. Start there so the print's
                // screen position is reachable in both layouts, even on tall phones.
                click(reader, app.getString(R.string.gallery_use_contact_sheet));
                final RevealPrint reveal = new RevealPrint(gallery);
                instrumentation.runOnMainSync(reveal);
                final AccessibilityNodeInfo print = visibleNode(reader, reveal.mLabel, false);
                assertTrue(
                        print.isAccessibilityFocused()
                                || print.performAction(
                                        AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS));
                final Rect sheet = focusedPrint(reader, reveal.mLabel, 0);

                click(reader, app.getString(R.string.gallery_use_chapters));
                final Rect chapters = focusedPrint(reader, reveal.mLabel, sheet.width());
                assertTrue("The chapter tile must expand", chapters.width() > sheet.width());
                assertEquals(sheet.top, chapters.top);

                click(reader, app.getString(R.string.gallery_use_contact_sheet));
                final Rect restored = focusedPrint(reader, reveal.mLabel, chapters.width());
                assertEquals(sheet.width(), restored.width());
                assertEquals(sheet.top, restored.top);
            } finally {
                gallery.finish();
                instrumentation.waitForIdleSync();
            }
        }
    }

    private static DemoActivity openGallery(
            final Instrumentation instrumentation, final UiAutomation reader, final Context app)
            throws TimeoutException {
        final Instrumentation.ActivityMonitor monitor =
                instrumentation.addMonitor(DemoActivity.class.getName(), null, false);
        try {
            click(reader, app.getString(R.string.preset_gallery_sections));
            final Activity gallery = monitor.waitForActivityWithTimeout(TIMEOUT);
            assertNotNull("The catalog must open the gallery demo", gallery);
            return (DemoActivity) gallery;
        } finally {
            instrumentation.removeMonitor(monitor);
        }
    }

    private static void click(final UiAutomation reader, final String label)
            throws TimeoutException {
        assertTrue(
                label,
                visibleNode(reader, label, true).performAction(AccessibilityNodeInfo.ACTION_CLICK));
        reader.waitForIdle(100, TIMEOUT);
    }

    private static AccessibilityNodeInfo visibleNode(
            final UiAutomation reader, final String label, final boolean clickable)
            throws TimeoutException {
        reader.waitForIdle(100, TIMEOUT);
        final long deadline = SystemClock.uptimeMillis() + TIMEOUT;
        do {
            final AccessibilityNodeInfo root = reader.getRootInActiveWindow();
            if (root != null && root.refresh()) {
                for (final AccessibilityNodeInfo node :
                        root.findAccessibilityNodeInfosByText(label)) {
                    if (node.refresh()
                            && node.isVisibleToUser()
                            && (!clickable || node.isClickable())) return node;
                }
            }
            SystemClock.sleep(16);
        } while (SystemClock.uptimeMillis() < deadline);
        throw new AssertionError("Missing accessible control or print " + label);
    }

    private static Rect focusedPrint(
            final UiAutomation reader, final String label, final int previousWidth) {
        final Rect bounds = new Rect();
        final long deadline = SystemClock.uptimeMillis() + TIMEOUT;
        do {
            final AccessibilityNodeInfo focused =
                    reader.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY);
            if (focused != null
                    && focused.refresh()
                    && focused.isVisibleToUser()
                    && TextUtils.equals(label, focused.getContentDescription())) {
                focused.getBoundsInScreen(bounds);
                if (!bounds.isEmpty() && bounds.width() != previousWidth) return bounds;
            }
            SystemClock.sleep(16);
        } while (SystemClock.uptimeMillis() < deadline);
        throw new AssertionError("No focused " + label + " after layout. Last bounds " + bounds);
    }

    private static final class RevealPrint implements Runnable {
        private static final int POSITION = 8;
        private final DemoActivity mGallery;
        private String mLabel;

        RevealPrint(final DemoActivity gallery) {
            mGallery = gallery;
        }

        @Override
        public void run() {
            final GridPatternView<?> grid = mGallery.findViewById(R.id.parchment_view);
            mLabel =
                    mGallery.getString(
                            R.string.demo_plate_description,
                            POSITION,
                            grid.getAdapter().getItem(POSITION));
            // Scroll without selecting. Only the accessibility service chooses the anchor.
            grid.scrollToPositionWithOffset(POSITION, grid.getHeight() / 2);
        }
    }
}
