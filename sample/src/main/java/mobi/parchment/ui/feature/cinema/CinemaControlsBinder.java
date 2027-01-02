// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.cinema;

import android.app.Activity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import mobi.parchment.host.TvMode;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.TvFocusHelper;
import mobi.parchment.widget.adapterview.SnapAlignment;
import mobi.parchment.widget.adapterview.listview.ListView;

final class CinemaControlsBinder {
    interface Callbacks {
        void onActionClick(int viewId);

        void onOfflineToggled(boolean checked);
    }

    private final CheckBox mOfflineToggle;
    private final View mErrorPanel;
    private final View mEmptyPanel;
    private final ListView<CinemaAdapter> mList;

    CinemaControlsBinder(
            final Activity activity,
            final boolean tvMode,
            final boolean initialOfflineCache,
            final Callbacks callbacks) {
        mOfflineToggle = activity.findViewById(R.id.cinema_offline);
        mErrorPanel = activity.findViewById(R.id.cinema_error_panel);
        mEmptyPanel = activity.findViewById(R.id.cinema_empty_panel);
        mList = activity.findViewById(R.id.parchment_view);

        final ActionClickListener clicks = new ActionClickListener(callbacks);
        activity.findViewById(R.id.cinema_next_page).setOnClickListener(clicks);
        activity.findViewById(R.id.cinema_seek_15).setOnClickListener(clicks);
        activity.findViewById(R.id.cinema_seek_30).setOnClickListener(clicks);
        activity.findViewById(R.id.cinema_flush_seek).setOnClickListener(clicks);
        activity.findViewById(R.id.cinema_replace_src).setOnClickListener(clicks);
        activity.findViewById(R.id.cinema_simulate_error).setOnClickListener(clicks);
        activity.findViewById(R.id.cinema_retry).setOnClickListener(clicks);
        activity.findViewById(R.id.cinema_restore).setOnClickListener(clicks);
        final View clearButton = activity.findViewById(R.id.cinema_clear_playlist);
        if (clearButton != null) {
            clearButton.setOnClickListener(clicks);
            if (tvMode) {
                clearButton.setVisibility(View.VISIBLE);
            }
        }
        if (tvMode) {
            final View root = activity.findViewById(R.id.cinema_root);
            TvFocusHelper.disableClippingForFocus(mList);
            mList.setFocusAlignment(SnapAlignment.keyline(0.25, 0));
            TvMode.applyTopAndHorizontalOverscanPadding(root);
        }

        mOfflineToggle.setChecked(initialOfflineCache);
        mOfflineToggle.setOnCheckedChangeListener(new OfflineToggleListener(callbacks));
    }

    ListView<CinemaAdapter> listView() {
        return mList;
    }

    void setOfflineChecked(final boolean checked) {
        mOfflineToggle.setChecked(checked);
    }

    void updatePanels(final boolean ready, final boolean error, final boolean empty) {
        mList.setVisibility(ready ? View.VISIBLE : View.GONE);
        mErrorPanel.setVisibility(error ? View.VISIBLE : View.GONE);
        mEmptyPanel.setVisibility(empty ? View.VISIBLE : View.GONE);
    }

    void requestInitialFocus() {
        TvFocusHelper.requestInitialContentFocus(mList);
    }

    private static final class ActionClickListener implements View.OnClickListener {
        private final Callbacks mCallbacks;

        private ActionClickListener(final Callbacks callbacks) {
            mCallbacks = callbacks;
        }

        @Override
        public void onClick(final View view) {
            mCallbacks.onActionClick(view.getId());
        }
    }

    private static final class OfflineToggleListener
            implements CompoundButton.OnCheckedChangeListener {
        private final Callbacks mCallbacks;

        private OfflineToggleListener(final Callbacks callbacks) {
            mCallbacks = callbacks;
        }

        @Override
        public void onCheckedChanged(final CompoundButton buttonView, final boolean isChecked) {
            mCallbacks.onOfflineToggled(isChecked);
        }
    }
}
