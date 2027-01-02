// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.os.Bundle;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import mobi.parchment.domain.cinema.CinemaSeekCoalescer;
import mobi.parchment.host.BaseSampleActivity;
import mobi.parchment.sample.R;
import mobi.parchment.ui.feature.cinema.CinemaAdapter;
import mobi.parchment.ui.feature.cinema.CoastalCinemaController;
import mobi.parchment.widget.adapterview.ActivePlaybackFocusController;

public final class CoastalCinemaActivity extends BaseSampleActivity {
    private static final int MENU_CLEAR_PLAYLIST_ID = 1001;

    private CoastalCinemaController mController;

    @Override
    protected void onCreate(final Bundle savedState) {
        super.onCreate(savedState);
        setContentView(R.layout.activity_coastal_cinema);
        setTitle(R.string.coastal_cinema_title);
        final boolean tvMode = isTv();
        if (tvMode) {
            setTvHint(R.string.tv_hint_cinema);
        }
        mController =
                new CoastalCinemaController(this, poolWarmer(), tvMode, tvAudio(), savedState);
    }

    @Override
    public boolean onCreateOptionsMenu(final Menu menu) {
        menu.add(Menu.NONE, MENU_CLEAR_PLAYLIST_ID, Menu.NONE, R.string.cinema_clear_playlist)
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        if (item.getItemId() == MENU_CLEAR_PLAYLIST_ID) {
            enterEmptyState();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    protected void onSaveInstanceState(final Bundle outState) {
        super.onSaveInstanceState(outState);
        if (mController != null) {
            mController.saveState(outState);
        }
    }

    @Override
    protected boolean onSampleKeyDown(final int keyCode, final KeyEvent event) {
        return mController != null && mController.handleKeyDown(keyCode, event);
    }

    @Override
    protected void onSampleMemoryPressure() {
        if (mController != null) {
            mController.onMemoryPressure();
        }
    }

    @Override
    protected void onDestroy() {
        if (mController != null) {
            mController.close();
        }
        super.onDestroy();
    }

    void enterEmptyState() {
        mController.enterEmptyState();
    }

    boolean isManuallyPausedForTest() {
        return mController.isManuallyPaused();
    }

    int prefetchTargetCountForTest() {
        return mController.prefetchTargetCount();
    }

    ActivePlaybackFocusController playbackFocusForTest() {
        return mController.playbackFocus();
    }

    CinemaSeekCoalescer seekCoalescerForTest() {
        return mController.seekCoalescer();
    }

    CinemaAdapter adapterForTest() {
        return mController.adapter();
    }

    int impressionCountForTest() {
        return mController.impressionCount();
    }

    int prefetchCountForTest() {
        return mController.prefetchCount();
    }

    boolean isTornDownForTest() {
        return mController == null || mController.isTornDown();
    }
}
