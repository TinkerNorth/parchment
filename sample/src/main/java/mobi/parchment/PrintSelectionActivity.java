// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.app.ActionBar;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.DialogInterface;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.bumptech.glide.Glide;
import mobi.parchment.adpf.AdpfWorkloadHintSink;
import mobi.parchment.generated.PrintSelectionTileFactory;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.AsyncPoolWarmer;
import mobi.parchment.widget.adapterview.DragRangeSelectController;
import mobi.parchment.widget.adapterview.FoldHingeBounds;
import mobi.parchment.widget.adapterview.GridPinchZoomController;
import mobi.parchment.widget.adapterview.HapticDetentConfig;
import mobi.parchment.widget.adapterview.gridview.GridView;

public final class PrintSelectionActivity extends Activity
        implements View.OnClickListener, AbstractAdapterView.OnCheckedItemsChangedListener {
    private static final String HELP_OPEN = "helpOpen";
    private static final String STATE_ZOOM_COLUMNS = "zoomColumns";
    private static final String STATE_LASSO_ENABLED = "lassoEnabled";
    private static final String STATE_HINGE_ENABLED = "hingeEnabled";
    private static final int[] ZOOM_COLUMNS = {1, 2, 3, 4};
    private static final int ITEM_CACHE_SIZE = 6;
    private static final int WARM_TILE_COUNT = 8;

    private final HingeLayoutListener mHingeLayoutListener = new HingeLayoutListener(this);
    private final ColumnTierListener mColumnTierListener = new ColumnTierListener(this);
    private final RangeSelectListener mRangeSelectListener = new RangeSelectListener(this);

    private GridView<CoastAdapter> mPrints;
    private Dialog mHelp;
    private Dialog mTvOptionsDialog;
    private GridPinchZoomController mPinchZoom;
    private DragRangeSelectController mDragRangeSelect;
    private AsyncPoolWarmer mAsyncWarmer;
    private AdpfWorkloadHintSink mAdpfSink;
    private int mZoomColumns;
    private boolean mLassoEnabled;
    private boolean mHingeEnabled;
    private boolean mTvMode;
    @Nullable private TvAudioFeedback mAudio;
    @Nullable private TvControllerHintBar mHintBar;
    private int mHandledKeyCode = KeyEvent.KEYCODE_UNKNOWN;

    @Override
    protected void onCreate(final Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_print_selection);
        mTvMode = TvMode.isTelevision(this);
        final ActionBar bar = getActionBar();
        if (bar != null) {
            if (mTvMode) {
                bar.hide();
            } else {
                bar.setDisplayHomeAsUpEnabled(true);
            }
        }
        mAudio = mTvMode ? new TvAudioFeedback(this) : null;
        mPrints = findViewById(R.id.parchment_view);
        mPrints.setAdapter(
                new CoastAdapter(
                        getResources(),
                        R.layout.print_selection_tile,
                        PrintSelectionTileFactory.INSTANCE));
        mPrints.setMultiSelectEnabled(true);
        mPrints.setOnCheckedItemsChangedListener(this);
        mPrints.setOnItemLongClickListener(new AddRange(mPrints));
        mPrints.setHapticDetentConfig(HapticDetentConfig.defaults());
        mPrints.setItemViewCacheSize(ITEM_CACHE_SIZE);
        mPrints.setItemPrefetchEnabled(true);
        mPrints.setTouchPredictionEnabled(true);
        mAdpfSink = AdpfWorkloadHintSink.create();
        mPrints.setWorkloadHintSink(mAdpfSink);
        mAsyncWarmer = new AsyncPoolWarmer(this);
        mAsyncWarmer.warm(mPrints, PrintSelectionTileFactory.INSTANCE, 0, WARM_TILE_COUNT);

        mPinchZoom = GridPinchZoomController.attach(mPrints, ZOOM_COLUMNS, mColumnTierListener);
        mPinchZoom.installAccessibilityActions();
        mPrints.addOnLayoutChangeListener(mHingeLayoutListener);

        if (state != null) {
            mZoomColumns = state.getInt(STATE_ZOOM_COLUMNS, 0);
            if (mZoomColumns > 0) {
                mPinchZoom.setColumnCount(mZoomColumns);
            }
            mLassoEnabled = state.getBoolean(STATE_LASSO_ENABLED, false);
            mHingeEnabled = state.getBoolean(STATE_HINGE_ENABLED, false);
        }
        if (mLassoEnabled) {
            setLassoEnabled(true);
        }
        if (mHingeEnabled) {
            applyHingeBounds();
        }
        updateSubtitle();

        findViewById(R.id.print_selection_clear).setOnClickListener(this);
        findViewById(R.id.print_selection_help).setOnClickListener(this);
        final View tvOptions = findViewById(R.id.print_selection_tv_options);
        tvOptions.setOnClickListener(this);
        if (mTvMode) {
            tvOptions.setVisibility(View.VISIBLE);
            final View header = findViewById(R.id.print_selection_header);
            final View hint = findViewById(R.id.print_selection_hint_view);
            clearHorizontalMargins(header);
            clearHorizontalMargins(hint);
            clearHorizontalMargins(mPrints);
            TvMode.applyTopAndHorizontalOverscanPadding(header);
            TvMode.applyHorizontalOverscanPadding(hint);
            TvMode.applyHorizontalOverscanPadding(mPrints);
            TvFocusHelper.disableClippingForFocus(mPrints);
            if (mAudio != null) {
                mAudio.manageNavigationAudio(mPrints);
            }
            final LinearLayout root = findViewById(R.id.print_selection_root);
            mHintBar = TvControllerHintBar.attachIfTv(root, R.string.tv_hint_selection, mAudio);
        }
        mHelp =
                new AlertDialog.Builder(this)
                        .setTitle(R.string.print_selection_guide_title)
                        .setMessage(R.string.print_selection_guide)
                        .setPositiveButton(R.string.demo_close, null)
                        .create();
        if (state != null && state.getBoolean(HELP_OPEN)) {
            mHelp.show();
        } else if (mTvMode) {
            TvFocusHelper.requestInitialContentFocus(mPrints);
        }
        onCheckedItemsChanged(mPrints);
    }

    private static void clearHorizontalMargins(final View view) {
        if (view.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
            final ViewGroup.MarginLayoutParams lp =
                    (ViewGroup.MarginLayoutParams) view.getLayoutParams();
            lp.setMarginStart(0);
            lp.setMarginEnd(0);
            view.setLayoutParams(lp);
        }
    }

    @Override
    protected void onRestoreInstanceState(@NonNull final Bundle state) {
        super.onRestoreInstanceState(state);
        onCheckedItemsChanged(mPrints);
    }

    @Override
    protected void onSaveInstanceState(@NonNull final Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean(HELP_OPEN, mHelp != null && mHelp.isShowing());
        state.putInt(STATE_ZOOM_COLUMNS, mZoomColumns);
        state.putBoolean(STATE_LASSO_ENABLED, mLassoEnabled);
        state.putBoolean(STATE_HINGE_ENABLED, mHingeEnabled);
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (mAudio != null) {
            mAudio.onStart();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (mAudio != null) {
            mAudio.onResume();
        }
        if (mHintBar != null) {
            mHintBar.refreshSoundChip();
        }
    }

    @Override
    protected void onStop() {
        if (mAudio != null) {
            mAudio.onStop();
        }
        super.onStop();
    }

    @Override
    public void onTrimMemory(final int level) {
        super.onTrimMemory(level);
        Glide.get(this).trimMemory(level);
        if (level >= TRIM_MEMORY_UI_HIDDEN && mAsyncWarmer != null) {
            mAsyncWarmer.close();
            mAsyncWarmer = null;
        }
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        Glide.get(this).clearMemory();
    }

    @Override
    public boolean dispatchKeyEvent(final KeyEvent event) {
        final int keyCode = event.getKeyCode();
        final int action = event.getAction();
        if (action == KeyEvent.ACTION_UP && mHandledKeyCode == keyCode) {
            mHandledKeyCode = KeyEvent.KEYCODE_UNKNOWN;
            return true;
        }
        if (action == KeyEvent.ACTION_DOWN && event.hasNoModifiers()) {
            if (handleSelectionKeyDown(keyCode, event)) {
                mHandledKeyCode = keyCode;
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private boolean handleSelectionKeyDown(final int keyCode, final KeyEvent event) {
        final boolean repeating = event.getRepeatCount() > 0;
        final boolean editingText = TvMode.isEditingText(this);
        if (keyCode == KeyEvent.KEYCODE_M) {
            if (!mTvMode || editingText) {
                return false;
            }
            if (!repeating && mAudio != null) {
                final boolean on = mAudio.toggleUserEnabled();
                if (mHintBar != null) {
                    mHintBar.refreshSoundChip();
                }
                if (on) {
                    mAudio.playSelectChime();
                }
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_BUTTON_START) {
            if (!mTvMode || editingText) {
                return false;
            }
            if (!repeating) {
                showTvOptionsDialog();
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_L1 || keyCode == KeyEvent.KEYCODE_CHANNEL_DOWN) {
            if (!repeating && mPinchZoom != null) {
                syncPinchZoomToResolvedLanesIfUnset();
                mPinchZoom.zoomOut();
                if (mAudio != null) {
                    mAudio.playFocusTick();
                }
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_R1 || keyCode == KeyEvent.KEYCODE_CHANNEL_UP) {
            if (!repeating && mPinchZoom != null) {
                syncPinchZoomToResolvedLanesIfUnset();
                mPinchZoom.zoomIn();
                if (mAudio != null) {
                    mAudio.playFocusTick();
                }
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_X) {
            if (!repeating) {
                selectRangeToFocusedTile();
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_Y) {
            if (!repeating) {
                mPrints.clearChoices();
                if (mAudio != null) {
                    mAudio.playDeckUndo();
                }
            }
            return true;
        }
        return false;
    }

    private void selectRangeToFocusedTile() {
        if (mPrints == null || mPrints.getCount() == 0) {
            return;
        }
        int end = AdapterView.INVALID_POSITION;
        final View focused = mPrints.findFocus();
        if (focused != null && focused != mPrints) {
            end = mPrints.getPositionForView(focused);
        }
        if (end < 0 || end >= mPrints.getCount()) {
            end = Math.max(0, mPrints.getFirstVisiblePosition());
        }
        int start = end;
        final long[] ids = mPrints.getCheckedItemIds();
        if (ids.length > 0) {
            final long lastId = ids[ids.length - 1];
            for (int position = 0; position < mPrints.getCount(); position++) {
                if (mPrints.getItemIdAtPosition(position) == lastId) {
                    start = position;
                    break;
                }
            }
        }
        final int step = start <= end ? 1 : -1;
        for (int position = start; position != end + step; position += step) {
            mPrints.setItemChecked(position, true);
        }
        if (mAudio != null) {
            mAudio.playSelectChime();
        }
    }

    void showTvOptionsDialog() {
        if (mTvOptionsDialog != null) {
            mTvOptionsDialog.dismiss();
        }
        final String on = getString(R.string.tv_state_on);
        final String off = getString(R.string.tv_state_off);
        final CharSequence[] items = {
            getString(R.string.print_selection_zoom_in),
            getString(R.string.print_selection_zoom_out),
            getString(R.string.print_selection_lasso) + ": " + (mLassoEnabled ? on : off),
            getString(R.string.print_selection_hinge) + ": " + (mHingeEnabled ? on : off)
        };
        mTvOptionsDialog =
                new AlertDialog.Builder(this)
                        .setTitle(R.string.tv_options_title)
                        .setItems(items, new SelectionTvOptionChoice(this))
                        .setNegativeButton(R.string.demo_close, null)
                        .create();
        mTvOptionsDialog.show();
    }

    private void onTvOptionChosen(final int which) {
        if (which == 0 && mPinchZoom != null) {
            syncPinchZoomToResolvedLanesIfUnset();
            mPinchZoom.zoomIn();
        } else if (which == 1 && mPinchZoom != null) {
            syncPinchZoomToResolvedLanesIfUnset();
            mPinchZoom.zoomOut();
        } else if (which == 2) {
            setLassoEnabled(!mLassoEnabled);
        } else if (which == 3) {
            setHingeEnabled(!mHingeEnabled);
        }
    }

    @Override
    protected void onDestroy() {
        if (mAudio != null) {
            mAudio.release();
            mAudio = null;
        }
        if (mTvOptionsDialog != null) {
            mTvOptionsDialog.dismiss();
            mTvOptionsDialog = null;
        }
        if (mPrints != null) {
            mPrints.removeOnLayoutChangeListener(mHingeLayoutListener);
        }
        if (mDragRangeSelect != null) {
            mDragRangeSelect.close();
            mDragRangeSelect = null;
        }
        if (mPinchZoom != null) {
            mPinchZoom.close();
            mPinchZoom = null;
        }
        if (mAsyncWarmer != null) {
            mAsyncWarmer.close();
            mAsyncWarmer = null;
        }
        if (mPrints != null) {
            mPrints.setWorkloadHintSink(null);
        }
        if (mAdpfSink != null) {
            mAdpfSink.close();
            mAdpfSink = null;
        }
        if (mHelp != null) {
            mHelp.dismiss();
        }
        super.onDestroy();
    }

    @Override
    public boolean onCreateOptionsMenu(final Menu menu) {
        getMenuInflater().inflate(R.menu.print_selection, menu);
        syncMenuChecks(menu);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(final Menu menu) {
        syncMenuChecks(menu);
        return super.onPrepareOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        final int id = item.getItemId();
        if (id == R.id.print_selection_zoom_in) {
            syncPinchZoomToResolvedLanesIfUnset();
            mPinchZoom.zoomIn();
            return true;
        }
        if (id == R.id.print_selection_zoom_out) {
            syncPinchZoomToResolvedLanesIfUnset();
            mPinchZoom.zoomOut();
            return true;
        }
        if (id == R.id.print_selection_lasso) {
            setLassoEnabled(!mLassoEnabled);
            item.setChecked(mLassoEnabled);
            return true;
        }
        if (id == R.id.print_selection_hinge) {
            setHingeEnabled(!mHingeEnabled);
            item.setChecked(mHingeEnabled);
            return true;
        }
        return UpIsBack.handles(this, item) || super.onOptionsItemSelected(item);
    }

    @Override
    public void onClick(final View control) {
        if (control.getId() == R.id.print_selection_help) {
            mHelp.show();
        } else if (control.getId() == R.id.print_selection_tv_options) {
            showTvOptionsDialog();
        } else {
            mPrints.clearChoices();
        }
    }

    @Override
    public void onCheckedItemsChanged(final AbstractAdapterView<?, ?> prints) {
        final int count = prints.getCheckedItemIds().length;
        final TextView status = findViewById(R.id.print_selection_status);
        status.setText(getString(R.string.print_selection_count, count, prints.getCount()));
        status.setContentDescription(null);
        findViewById(R.id.print_selection_clear).setEnabled(count > 0);
    }

    GridPinchZoomController pinchZoomController() {
        return mPinchZoom;
    }

    DragRangeSelectController dragRangeSelectController() {
        return mDragRangeSelect;
    }

    boolean isLassoEnabled() {
        return mLassoEnabled;
    }

    boolean isHingeEnabled() {
        return mHingeEnabled;
    }

    @Nullable
    TvAudioFeedback audioForTest() {
        return mAudio;
    }

    AdpfWorkloadHintSink adpfSink() {
        return mAdpfSink;
    }

    private void syncMenuChecks(final Menu menu) {
        final MenuItem lasso = menu.findItem(R.id.print_selection_lasso);
        if (lasso != null) {
            lasso.setChecked(mLassoEnabled);
        }
        final MenuItem hinge = menu.findItem(R.id.print_selection_hinge);
        if (hinge != null) {
            hinge.setChecked(mHingeEnabled);
        }
    }

    private void syncPinchZoomToResolvedLanesIfUnset() {
        if (mZoomColumns > 0 || mPinchZoom == null || mPrints == null) {
            return;
        }
        final int resolved = mPrints.getResolvedLaneCount();
        final int clamped =
                Math.max(
                        ZOOM_COLUMNS[0], Math.min(ZOOM_COLUMNS[ZOOM_COLUMNS.length - 1], resolved));
        mPinchZoom.setColumnCount(clamped);
    }

    private void setLassoEnabled(final boolean enabled) {
        mLassoEnabled = enabled;
        if (enabled) {
            if (mDragRangeSelect == null && mPrints != null) {
                mDragRangeSelect =
                        DragRangeSelectController.attach(
                                mPrints, mPrints.getCheckedItems(), mRangeSelectListener);
            }
        } else if (mDragRangeSelect != null) {
            mDragRangeSelect.close();
            mDragRangeSelect = null;
        }
        updateSubtitle();
    }

    private void setHingeEnabled(final boolean enabled) {
        mHingeEnabled = enabled;
        if (enabled) {
            applyHingeBounds();
        } else if (mPrints != null) {
            mPrints.setFoldHingeBounds(FoldHingeBounds.NONE);
        }
        updateSubtitle();
    }

    private void applyHingeBounds() {
        if (!mHingeEnabled || mPrints == null) {
            return;
        }
        final int width =
                mPrints.getWidth() > 0
                        ? mPrints.getWidth()
                        : getResources().getDisplayMetrics().widthPixels;
        final int height =
                mPrints.getHeight() > 0
                        ? mPrints.getHeight()
                        : getResources().getDisplayMetrics().heightPixels;
        if (width <= 2 || height <= 0) {
            return;
        }
        final int hingeWidth =
                Math.min(
                        width / 4,
                        getResources().getDimensionPixelSize(R.dimen.print_selection_hinge_width));
        final int left = Math.max(1, (width - hingeWidth) / 2);
        final int right = Math.min(width - 1, left + Math.max(1, hingeWidth));
        final FoldHingeBounds hinge =
                new FoldHingeBounds(new Rect(left, 0, right, height), true, true);
        mPrints.setFoldHingeBounds(hinge);
    }

    private void onColumnTierChanged(
            final int columnCount,
            final int tierIndex,
            final long focalStableId,
            final int focalPosition) {
        mZoomColumns = columnCount;
        if (mHingeEnabled) {
            applyHingeBounds();
        }
        updateSubtitle();
        if (mPrints != null) {
            final int focusOrdinal =
                    focalPosition != AdapterView.INVALID_POSITION ? focalPosition + 1 : 0;
            final long stableId = focalStableId != AdapterView.INVALID_ROW_ID ? focalStableId : 0L;
            mPrints.setContentDescription(
                    getString(
                            R.string.print_selection_grid_zoom_description,
                            tierIndex + 1,
                            ZOOM_COLUMNS.length,
                            columnCount,
                            focusOrdinal,
                            stableId));
        }
    }

    private void onRangeSelectionChanged(
            final int anchorPosition, final int currentPosition, final int selectedCount) {
        if (mPrints == null) {
            return;
        }
        final int low = Math.min(anchorPosition, currentPosition);
        final int high = Math.max(anchorPosition, currentPosition);
        final TextView status = findViewById(R.id.print_selection_status);
        status.setText(
                getString(R.string.print_selection_count, selectedCount, mPrints.getCount()));
        if (low >= 0) {
            status.setContentDescription(
                    getString(
                            R.string.print_selection_range_description,
                            selectedCount,
                            mPrints.getCount(),
                            low + 1,
                            high + 1));
        } else {
            status.setContentDescription(null);
        }
        findViewById(R.id.print_selection_clear).setEnabled(selectedCount > 0);
    }

    private void updateSubtitle() {
        final ActionBar bar = getActionBar();
        if (bar == null) {
            return;
        }
        if (mZoomColumns == 0 && !mLassoEnabled && !mHingeEnabled) {
            bar.setSubtitle(null);
            return;
        }
        final int columns =
                mZoomColumns > 0
                        ? mZoomColumns
                        : (mPrints != null ? Math.max(1, mPrints.getResolvedLaneCount()) : 1);
        final int subtitleRes;
        if (mLassoEnabled && mHingeEnabled) {
            subtitleRes = R.plurals.print_selection_subtitle_lasso_hinge;
        } else if (mLassoEnabled) {
            subtitleRes = R.plurals.print_selection_subtitle_lasso;
        } else if (mHingeEnabled) {
            subtitleRes = R.plurals.print_selection_subtitle_hinge;
        } else {
            subtitleRes = R.plurals.print_selection_subtitle_columns;
        }
        bar.setSubtitle(getResources().getQuantityString(subtitleRes, columns, columns));
    }

    private static final class ColumnTierListener
            implements GridPinchZoomController.OnColumnTierChangedListener {
        private final PrintSelectionActivity mActivity;

        private ColumnTierListener(final PrintSelectionActivity activity) {
            mActivity = activity;
        }

        @Override
        public void onColumnTierChanged(
                final int columnCount,
                final int tierIndex,
                final long focalStableId,
                final int focalPosition) {
            mActivity.onColumnTierChanged(columnCount, tierIndex, focalStableId, focalPosition);
        }
    }

    private static final class RangeSelectListener
            implements DragRangeSelectController.OnRangeSelectListener {
        private final PrintSelectionActivity mActivity;

        private RangeSelectListener(final PrintSelectionActivity activity) {
            mActivity = activity;
        }

        @Override
        public void onRangeSelectionChanged(
                final int anchorPosition, final int currentPosition, final int selectedCount) {
            mActivity.onRangeSelectionChanged(anchorPosition, currentPosition, selectedCount);
        }
    }

    private static final class HingeLayoutListener implements View.OnLayoutChangeListener {
        private final PrintSelectionActivity mActivity;

        private HingeLayoutListener(final PrintSelectionActivity activity) {
            mActivity = activity;
        }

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
            if (mActivity.mHingeEnabled
                    && ((right - left) != (oldRight - oldLeft)
                            || (bottom - top) != (oldBottom - oldTop))) {
                mActivity.applyHingeBounds();
            }
        }
    }

    private static final class SelectionTvOptionChoice implements DialogInterface.OnClickListener {
        private final PrintSelectionActivity mActivity;

        private SelectionTvOptionChoice(final PrintSelectionActivity activity) {
            mActivity = activity;
        }

        @Override
        public void onClick(final DialogInterface dialog, final int which) {
            dialog.dismiss();
            mActivity.onTvOptionChosen(which);
        }
    }

    private static final class AddRange implements AdapterView.OnItemLongClickListener {
        private final GridView<?> mPrints;

        private AddRange(final GridView<?> prints) {
            mPrints = prints;
        }

        @Override
        public boolean onItemLongClick(
                final AdapterView<?> parent, final View view, final int end, final long id) {
            final int start = lastCheckOr(end);
            final int step = start <= end ? 1 : -1;
            for (int position = start; position != end + step; position += step) {
                mPrints.setItemChecked(position, true);
            }
            return true;
        }

        private int lastCheckOr(final int fallback) {
            final long[] ids = mPrints.getCheckedItemIds();
            if (ids.length == 0) {
                return fallback;
            }
            final long last = ids[ids.length - 1];
            for (int position = 0; position < mPrints.getCount(); position++) {
                if (mPrints.getItemIdAtPosition(position) == last) {
                    return position;
                }
            }
            return fallback;
        }
    }
}
