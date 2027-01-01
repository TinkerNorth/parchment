// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.selection;

import android.app.Activity;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import mobi.parchment.adpf.AdpfWorkloadHintSink;
import mobi.parchment.generated.PrintSelectionTileFactory;
import mobi.parchment.host.TvAudioEngine;
import mobi.parchment.host.TvMode;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.CoastAdapter;
import mobi.parchment.ui.widget.TvFocusHelper;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.AsyncPoolWarmer;
import mobi.parchment.widget.adapterview.DragRangeSelectController;
import mobi.parchment.widget.adapterview.GridPinchZoomController;
import mobi.parchment.widget.adapterview.HapticDetentConfig;
import mobi.parchment.widget.adapterview.gridview.GridView;

public final class PrintSelectionController
        implements View.OnClickListener,
                AbstractAdapterView.OnCheckedItemsChangedListener,
                PrintSelectionDialogs.OptionCallback,
                AutoCloseable {
    private static final String HELP_OPEN = "helpOpen";
    private static final int ITEM_CACHE_SIZE = 6;
    private static final int WARM_TILE_COUNT = 8;

    private final Activity mActivity;
    @Nullable private final TvAudioEngine mAudio;
    private final GridView<CoastAdapter> mPrints;
    private final TextView mStatus;
    private final View mClearButton;
    private final PrintSelectionLayoutModes mLayoutModes;
    private final PrintSelectionDialogs mDialogs;
    private AdpfWorkloadHintSink mAdpfSink;

    public PrintSelectionController(
            final Activity activity,
            final AsyncPoolWarmer warmer,
            final boolean tvMode,
            @Nullable final TvAudioEngine audio,
            @Nullable final Bundle state) {
        mActivity = activity;
        mAudio = audio;
        mPrints = activity.findViewById(R.id.parchment_view);
        mStatus = activity.findViewById(R.id.print_selection_status);
        mClearButton = activity.findViewById(R.id.print_selection_clear);

        mPrints.setAdapter(
                new CoastAdapter(
                        activity.getResources(),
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
        warmer.warm(mPrints, PrintSelectionTileFactory.INSTANCE, 0, WARM_TILE_COUNT);

        mLayoutModes =
                new PrintSelectionLayoutModes(
                        activity, mPrints, new RangeSelectListener(this), state);

        mClearButton.setOnClickListener(this);
        activity.findViewById(R.id.print_selection_help).setOnClickListener(this);
        final View tvOptions = activity.findViewById(R.id.print_selection_tv_options);
        tvOptions.setOnClickListener(this);
        if (tvMode) {
            tvOptions.setVisibility(View.VISIBLE);
            final View header = activity.findViewById(R.id.print_selection_header);
            final View hint = activity.findViewById(R.id.print_selection_hint_view);
            clearHorizontalMargins(header);
            clearHorizontalMargins(hint);
            clearHorizontalMargins(mPrints);
            TvMode.applyTopAndHorizontalOverscanPadding(header);
            TvMode.applyHorizontalOverscanPadding(hint);
            TvMode.applyHorizontalOverscanPadding(mPrints);
            TvFocusHelper.disableClippingForFocus(mPrints);
        }
        final boolean openHelp = state != null && state.getBoolean(HELP_OPEN);
        mDialogs = new PrintSelectionDialogs(activity, this, openHelp);
        if (!openHelp && tvMode) {
            TvFocusHelper.requestInitialContentFocus(mPrints);
        }
        onCheckedItemsChanged(mPrints);
    }

    public void refreshCheckedStatus() {
        onCheckedItemsChanged(mPrints);
    }

    public void saveState(@NonNull final Bundle state) {
        state.putBoolean(HELP_OPEN, mDialogs.isHelpShowing());
        mLayoutModes.saveState(state);
    }

    public boolean handleKeyDown(final int keyCode, final KeyEvent event) {
        final boolean repeating = event.getRepeatCount() > 0;
        if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_BUTTON_START) {
            if (!repeating) {
                showTvOptionsDialog();
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_L1 || keyCode == KeyEvent.KEYCODE_CHANNEL_DOWN) {
            if (!repeating && mLayoutModes.pinchZoomController() != null) {
                mLayoutModes.applyOption(R.id.print_selection_zoom_out);
                if (mAudio != null) {
                    mAudio.playFocusTick();
                }
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_R1 || keyCode == KeyEvent.KEYCODE_CHANNEL_UP) {
            if (!repeating && mLayoutModes.pinchZoomController() != null) {
                mLayoutModes.applyOption(R.id.print_selection_zoom_in);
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

    public void showTvOptionsDialog() {
        mDialogs.showTvOptions(mLayoutModes.isLassoEnabled(), mLayoutModes.isHingeEnabled());
    }

    public void syncMenuChecks(final Menu menu) {
        mLayoutModes.syncMenuChecks(menu);
    }

    public boolean onOptionsItemSelected(final MenuItem item) {
        return mLayoutModes.onOptionsItemSelected(item);
    }

    @Override
    public void onOptionChosen(final int optionId) {
        mLayoutModes.applyOption(optionId);
    }

    @Override
    public void onClick(final View control) {
        if (control.getId() == R.id.print_selection_help) {
            mDialogs.showHelp();
        } else if (control.getId() == R.id.print_selection_tv_options) {
            showTvOptionsDialog();
        } else {
            mPrints.clearChoices();
        }
    }

    @Override
    public void onCheckedItemsChanged(final AbstractAdapterView<?, ?> prints) {
        final int count = prints.getCheckedItemIds().length;
        mStatus.setText(
                mActivity.getString(R.string.print_selection_count, count, prints.getCount()));
        mStatus.setContentDescription(null);
        mClearButton.setEnabled(count > 0);
    }

    @Override
    public void close() {
        mDialogs.dismissAll();
        mLayoutModes.close();
        mPrints.setWorkloadHintSink(null);
        if (mAdpfSink != null) {
            mAdpfSink.close();
            mAdpfSink = null;
        }
    }

    public GridPinchZoomController pinchZoomController() {
        return mLayoutModes.pinchZoomController();
    }

    public DragRangeSelectController dragRangeSelectController() {
        return mLayoutModes.dragRangeSelectController();
    }

    public boolean isLassoEnabled() {
        return mLayoutModes.isLassoEnabled();
    }

    public boolean isHingeEnabled() {
        return mLayoutModes.isHingeEnabled();
    }

    @Nullable
    public AdpfWorkloadHintSink adpfSink() {
        return mAdpfSink;
    }

    private void selectRangeToFocusedTile() {
        if (mPrints.getCount() == 0) {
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

    void onRangeSelectionChanged(
            final int anchorPosition, final int currentPosition, final int selectedCount) {
        final int low = Math.min(anchorPosition, currentPosition);
        final int high = Math.max(anchorPosition, currentPosition);
        mStatus.setText(
                mActivity.getString(
                        R.string.print_selection_count, selectedCount, mPrints.getCount()));
        if (low >= 0) {
            mStatus.setContentDescription(
                    mActivity.getString(
                            R.string.print_selection_range_description,
                            selectedCount,
                            mPrints.getCount(),
                            low + 1,
                            high + 1));
        } else {
            mStatus.setContentDescription(null);
        }
        mClearButton.setEnabled(selectedCount > 0);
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

    private static final class RangeSelectListener
            implements DragRangeSelectController.OnRangeSelectListener {
        private final PrintSelectionController mOwner;

        private RangeSelectListener(final PrintSelectionController owner) {
            mOwner = owner;
        }

        @Override
        public void onRangeSelectionChanged(
                final int anchorPosition, final int currentPosition, final int selectedCount) {
            mOwner.onRangeSelectionChanged(anchorPosition, currentPosition, selectedCount);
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
