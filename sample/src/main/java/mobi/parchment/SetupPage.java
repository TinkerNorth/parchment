// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.view.View;
import android.view.ViewGroup;
import mobi.parchment.playground.PlaygroundOptions;
import mobi.parchment.playground.Preset;
import mobi.parchment.sample.R;

enum SetupPage {
    GRID(
            R.string.configure_grid,
            R.string.configure_grid_detail,
            Preset.adaptiveGrid.getOptions(),
            R.id.playground_grid_view_section),
    MOSAIC(
            R.string.configure_mosaic,
            R.string.configure_mosaic_detail,
            Preset.gridPatternView.getOptions(),
            R.id.playground_grid_pattern_view_section),
    PAGING(
            R.string.configure_paging,
            R.string.configure_paging_detail,
            Preset.viewPager.getOptions(),
            R.id.setup_paging,
            R.id.setup_snapping),
    DIRECTION(
            R.string.configure_direction,
            R.string.configure_direction_detail,
            new PlaygroundOptions.Builder().useLogicalDirection(true).stackFromEnd(true).build(),
            R.id.setup_scrolling),
    SELECTION(
            R.string.configure_select,
            R.string.configure_select_detail,
            Preset.selection.getOptions(),
            R.id.setup_selection,
            R.id.setup_snapping);

    final int mTitle;
    final int mDetail;
    final PlaygroundOptions mOptions;
    private final int[] mPanels;

    SetupPage(
            final int title,
            final int detail,
            final PlaygroundOptions options,
            final int... panels) {
        mTitle = title;
        mDetail = detail;
        mOptions = options;
        mPanels = panels.clone();
    }

    void bringForward(final ViewGroup form, final ViewGroup otherSettings) {
        for (int i = 0; i < mPanels.length; i++) {
            final View panel = otherSettings.findViewById(mPanels[i]);
            otherSettings.removeView(panel);
            form.addView(panel, i);
        }
    }
}
