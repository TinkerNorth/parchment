// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.ListLayoutManagerUpdatesTestSupport.SIZE;
import static org.assertj.core.api.Assertions.assertThat;

import android.os.Build;
import android.os.Parcel;
import android.os.Parcelable;
import android.util.SparseArray;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import java.util.Collections;
import mobi.parchment.test.R;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {24, 33, 35, 36})
public final class ListMultiSelectApiCompatibilityTest {

    private final ListLayoutManagerUpdatesTestSupport mHost =
            new ListLayoutManagerUpdatesTestSupport();

    @Before
    public void attach() {
        mHost.attach();
    }

    @Test
    public void selectionActionsExposeIndependentCheckedStateToAService() {
        mHost.mList.setMultiSelectEnabled(true);
        final View row = mHost.mList.findViewWithTag(12);
        assertThat(mHost.mList.createAccessibilityNodeInfo().getCollectionInfo().getSelectionMode())
                .isEqualTo(AccessibilityNodeInfo.CollectionInfo.SELECTION_MODE_MULTIPLE);
        assertThat(row.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SELECT, null))
                .isTrue();
        final AccessibilityNodeInfo info = row.createAccessibilityNodeInfo();
        assertThat(isNodeChecked(info)).isTrue();
        assertThat(info.getCollectionItemInfo().isSelected()).isTrue();
        assertThat(
                        row.performAccessibilityAction(
                                AccessibilityNodeInfo.ACTION_CLEAR_SELECTION, null))
                .isTrue();
        assertThat(mHost.mList.getCheckedItemIds()).isEmpty();
    }

    @Test
    public void checkedStateSurvivesRecreationBeforeTheAdapterArrives() {
        mHost.mList.setMultiSelectEnabled(true);
        mHost.mList.setItemChecked(1, true);
        mHost.mList.setItemChecked(5, true);
        final SparseArray<Parcelable> state = new SparseArray<>();
        mHost.mList.saveHierarchyState(state);
        final Parcel parcel = Parcel.obtain();
        try {
            final CheckedItemsState checked = (CheckedItemsState) state.get(mHost.mList.getId());
            checked.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            state.put(mHost.mList.getId(), CheckedItemsState.CREATOR.createFromParcel(parcel));
        } finally {
            parcel.recycle();
        }
        mHost.mContent.removeView(mHost.mList);
        final View inflated =
                View.inflate(
                        mHost.mContent.getContext(), R.layout.surface_vertical_list_view, null);
        mHost.mList = inflated.findViewById(R.id.surface_vertical_list_view);
        mHost.mContent.addView(mHost.mList, new FrameLayout.LayoutParams(SIZE, SIZE));
        mHost.mList.restoreHierarchyState(state);
        Collections.swap(mHost.mRows.mIds, 1, 4);
        mHost.mList.setAdapter(mHost.mRows);
        mHost.layout();
        assertThat(mHost.mList.getCheckedItemIds()).containsExactly(11, 15);
        assertThat(mHost.mList.isItemChecked(4)).isTrue();
        assertThat(mHost.mList.isItemChecked(1)).isFalse();
    }

    private static boolean isNodeChecked(final AccessibilityNodeInfo info) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            return info.getChecked() == AccessibilityNodeInfo.CHECKED_STATE_TRUE;
        }
        return Boolean.TRUE.equals(ReflectionHelpers.callInstanceMethod(info, "isChecked"));
    }
}
