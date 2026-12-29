// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.demo;

import android.content.res.Resources;
import android.view.View;
import android.widget.AdapterView;
import android.widget.TextView;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.OnScrollListener;
import mobi.parchment.widget.adapterview.ScrollItemState;
import mobi.parchment.widget.adapterview.ScrollState;

public final class DemoStatus
        implements OnScrollListener,
                AdapterView.OnItemSelectedListener,
                AdapterView.OnItemClickListener {

    private final TextView mSelection;
    private final TextView mMotion;
    private final boolean mShowItems;
    private int mCount;
    private ScrollState mScrollState = ScrollState.idle;
    private int mLastDisplacement;
    private long mTotalDisplacement;
    private int mSelectedPosition = AdapterView.INVALID_POSITION;
    private int mTappedPosition = AdapterView.INVALID_POSITION;

    public DemoStatus(
            final TextView selection,
            final TextView motion,
            final boolean showMotion,
            final boolean showItems,
            final int count) {
        mSelection = selection;
        mMotion = motion;
        mCount = count;
        mShowItems = showItems;
        motion.setVisibility(showMotion || showItems ? View.VISIBLE : View.GONE);
        if (showMotion) renderMotion();
        renderSelection();
    }

    @Override
    public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {
        if (mShowItems) return;
        mLastDisplacement = displacement;
        mTotalDisplacement += displacement;
        renderMotion();
    }

    @Override
    public void onScrollStateChanged(
            final AbstractAdapterView<?, ?> view, final ScrollState state) {
        if (mShowItems) return;
        mScrollState = state;
        renderMotion();
    }

    @Override
    public void onScrollItemsChanged(
            final AbstractAdapterView<?, ?> view, final ScrollItemState state) {
        if (!mShowItems) return;
        final Resources resources = view.getResources();
        mMotion.setText(
                resources.getString(
                        R.string.demo_scroll_items,
                        ordinal(resources, state.getCurrentPosition()),
                        ordinal(resources, state.getTargetPosition()),
                        ordinal(resources, state.getSettledPosition())));
    }

    private static String ordinal(final Resources resources, final int position) {
        return position == AdapterView.INVALID_POSITION
                ? resources.getString(R.string.demo_nothing)
                : Integer.toString(position);
    }

    @Override
    public void onItemSelected(
            final AdapterView<?> parent, final View view, final int position, final long id) {
        mSelectedPosition = position;
        renderSelection();
    }

    @Override
    public void onNothingSelected(final AdapterView<?> parent) {
        mSelectedPosition = AdapterView.INVALID_POSITION;
        renderSelection();
    }

    @Override
    public void onItemClick(
            final AdapterView<?> parent, final View view, final int position, final long id) {
        mTappedPosition = position;
        renderSelection();
    }

    public void refreshAfterEdit(final int count, final int selectedPosition) {
        mCount = count;
        mSelectedPosition = selectedPosition;
        mTappedPosition = AdapterView.INVALID_POSITION;
        renderSelection();
    }

    private void renderSelection() {
        final Resources resources = mSelection.getResources();
        if (mSelectedPosition == AdapterView.INVALID_POSITION
                && mTappedPosition == AdapterView.INVALID_POSITION) {
            mSelection.setText(resources.getQuantityString(R.plurals.demo_plates, mCount, mCount));
            return;
        }
        mSelection.setText(
                resources.getString(
                        R.string.demo_status,
                        positionText(resources, mSelectedPosition),
                        positionText(resources, mTappedPosition)));
    }

    private void renderMotion() {
        mMotion.setText(
                mMotion.getResources()
                        .getString(
                                R.string.demo_motion,
                                mScrollState.name(),
                                mLastDisplacement,
                                mTotalDisplacement));
    }

    private static String positionText(final Resources resources, final int position) {
        return position == AdapterView.INVALID_POSITION
                ? resources.getString(R.string.demo_nothing)
                : resources.getString(R.string.demo_index, position);
    }
}
