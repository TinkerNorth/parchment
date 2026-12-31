// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.sample;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import mobi.parchment.CoastalCinemaActivity;
import mobi.parchment.data.CinemaClip;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class CinemaRotationInstrumentedTest {
    private static final long TIMEOUT_MS = 10_000L;

    @Test
    public void portraitScrollViewsRestoreTheLandscapePlaylistAndOfflineChoice() {
        try (ActivityScenario<CoastalCinemaActivity> screen =
                ActivityScenario.launch(CoastalCinemaActivity.class)) {
            rotate(screen, Configuration.ORIENTATION_LANDSCAPE);
            screen.onActivity(new PreparePlaylist());
            rotate(screen, Configuration.ORIENTATION_PORTRAIT);
            screen.onActivity(new CheckPlaylist());
        }
    }

    private static void rotate(
            final ActivityScenario<CoastalCinemaActivity> screen, final int orientation) {
        final Instrumentation device = InstrumentationRegistry.getInstrumentation();
        final Instrumentation.ActivityMonitor monitor =
                device.addMonitor(CoastalCinemaActivity.class.getName(), null, false);
        try {
            final Rotate rotate = new Rotate(orientation);
            screen.onActivity(rotate);
            if (rotate.mOriginal != null) {
                final Activity replacement = monitor.waitForActivityWithTimeout(TIMEOUT_MS);
                assertNotNull("Rotation must recreate the cinema", replacement);
                assertNotSame(rotate.mOriginal, replacement);
            }
            device.waitForIdleSync();
        } finally {
            device.removeMonitor(monitor);
        }
    }

    private static final class Rotate implements ActivityAction<CoastalCinemaActivity> {
        private final int mOrientation;
        private CoastalCinemaActivity mOriginal;

        private Rotate(final int orientation) {
            mOrientation = orientation;
        }

        @Override
        public void perform(final CoastalCinemaActivity activity) {
            if (activity.getResources().getConfiguration().orientation != mOrientation) {
                mOriginal = activity;
            }
            activity.setRequestedOrientation(
                    mOrientation == Configuration.ORIENTATION_LANDSCAPE
                            ? ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                            : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        }
    }

    private static final class PreparePlaylist implements ActivityAction<CoastalCinemaActivity> {
        @Override
        public void perform(final CoastalCinemaActivity activity) {
            final LinearLayout root = activity.findViewById(R.id.cinema_root);
            assertEquals(LinearLayout.HORIZONTAL, root.getOrientation());
            final CheckBox offline = activity.findViewById(R.id.cinema_offline);
            offline.performClick();
            assertTrue(offline.isChecked());
            assertTrue(activity.findViewById(R.id.cinema_next_page).performClick());
            final ListView<?> list = activity.findViewById(R.id.parchment_view);
            assertEquals(CinemaClip.INITIAL_PAGE_SIZE + CinemaClip.NEXT_PAGE_SIZE, list.getCount());
        }
    }

    private static final class CheckPlaylist implements ActivityAction<CoastalCinemaActivity> {
        @Override
        public void perform(final CoastalCinemaActivity activity) {
            final LinearLayout root = activity.findViewById(R.id.cinema_root);
            assertEquals(LinearLayout.VERTICAL, root.getOrientation());
            assertTrue(activity.<CheckBox>findViewById(R.id.cinema_offline).isChecked());
            final ListView<?> list = activity.findViewById(R.id.parchment_view);
            assertEquals(CinemaClip.INITIAL_PAGE_SIZE + CinemaClip.NEXT_PAGE_SIZE, list.getCount());
            assertTrue(activity.findViewById(R.id.cinema_simulate_error).performClick());
            assertEquals(View.GONE, activity.findViewById(R.id.cinema_error_panel).getVisibility());
            assertTrue(list.isShown());
            assertTrue(activity.findViewById(R.id.cinema_next_page).performClick());
            assertEquals(
                    CinemaClip.INITIAL_PAGE_SIZE + 2 * CinemaClip.NEXT_PAGE_SIZE, list.getCount());
        }
    }
}
