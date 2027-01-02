// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.os.Bundle;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import androidx.annotation.NonNull;
import mobi.parchment.adpf.AdpfWorkloadHintSink;
import mobi.parchment.host.BaseSampleActivity;
import mobi.parchment.sample.R;
import mobi.parchment.ui.feature.selection.PrintSelectionController;
import mobi.parchment.widget.adapterview.DragRangeSelectController;
import mobi.parchment.widget.adapterview.GridPinchZoomController;

public final class PrintSelectionActivity extends BaseSampleActivity {
    private PrintSelectionController mController;

    @Override
    protected void onCreate(final Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_print_selection);
        final boolean tvMode = isTv();
        if (tvMode) {
            setTvHint(R.string.tv_hint_selection);
        }
        mController = new PrintSelectionController(this, poolWarmer(), tvMode, tvAudio(), state);
    }

    @Override
    protected void onRestoreInstanceState(@NonNull final Bundle state) {
        super.onRestoreInstanceState(state);
        if (mController != null) {
            mController.refreshCheckedStatus();
        }
    }

    @Override
    protected void onSaveInstanceState(@NonNull final Bundle state) {
        super.onSaveInstanceState(state);
        if (mController != null) {
            mController.saveState(state);
        }
    }

    @Override
    protected boolean onSampleKeyDown(final int keyCode, final KeyEvent event) {
        return mController != null && mController.handleKeyDown(keyCode, event);
    }

    @Override
    public boolean onCreateOptionsMenu(final Menu menu) {
        getMenuInflater().inflate(R.menu.print_selection, menu);
        if (mController != null) {
            mController.syncMenuChecks(menu);
        }
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(final Menu menu) {
        if (mController != null) {
            mController.syncMenuChecks(menu);
        }
        return super.onPrepareOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        if (mController != null && mController.onOptionsItemSelected(item)) {
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    protected void onDestroy() {
        if (mController != null) {
            mController.close();
        }
        super.onDestroy();
    }

    void showTvOptionsDialog() {
        mController.showTvOptionsDialog();
    }

    GridPinchZoomController pinchZoomController() {
        return mController.pinchZoomController();
    }

    DragRangeSelectController dragRangeSelectController() {
        return mController.dragRangeSelectController();
    }

    boolean isLassoEnabled() {
        return mController.isLassoEnabled();
    }

    boolean isHingeEnabled() {
        return mController.isHingeEnabled();
    }

    AdpfWorkloadHintSink adpfSink() {
        return mController == null ? null : mController.adpfSink();
    }
}
