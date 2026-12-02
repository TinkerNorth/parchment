// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;

import android.content.Context;
import android.database.DataSetObserver;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.test.core.app.ApplicationProvider;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public class SectionAdapterTest {
    private final SectionAdapter mSections = new SectionAdapter(4, true);
    private final Rows mHeader = new Rows(100);
    private final Rows mBody = new Rows(20, 21, 22, 23);
    private final Changes mChanges = new Changes();
    private FrameLayout mParent;

    @Before
    public void install() {
        final Context context = ApplicationProvider.getApplicationContext();
        mParent = new FrameLayout(context);
        mHeader.mTypes = 1;
        mSections.insertSection(0, mBody);
        mSections.registerDataSetObserver(mChanges);
    }

    @Test
    public void insertingAndRemovingHeader_remapsBodyAsOneTransaction() {
        mSections.insertSection(0, mHeader);
        assertThat(mSections.getCount()).isEqualTo(5);
        assertThat(mSections.getItem(0)).isEqualTo(100);
        assertThat(mSections.getItem(3)).isEqualTo(22);
        assertThat(mSections.getItemId(3)).isEqualTo(22);
        assertThat(mSections.hasStableIds()).isTrue();
        assertThat(mChanges.mUpdate.mapPosition(0)).isEqualTo(1);
        mSections.removeSection(0);
        assertThat(mSections.getCount()).isEqualTo(4);
        assertThat(mChanges.mUpdate.mapPosition(0)).isEqualTo(-1);
        assertThat(mChanges.mUpdate.mapPosition(1)).isZero();
        assertThat(mChanges.mEdits).isEqualTo(2);
        mHeader.notifyItemRangeChanged(0, 1, null);
        assertThat(mChanges.mEdits).isEqualTo(2);
    }

    @Test
    public void childChangesTranslateOffsetsWhileOtherSectionsKeepTheirRows() {
        mSections.insertSection(0, mHeader);
        final Rows footer = new Rows(500);
        footer.mTypes = 1;
        mSections.insertSection(2, footer);
        mBody.notifyItemRangeChanged(1, 1, "label");
        assertThat(mChanges.mUpdate.payloadAt(0)).isSameAs(AdapterUpdate.UNCHANGED);
        assertThat(mChanges.mUpdate.payloadAt(2)).isEqualTo("label");
        assertThat(mChanges.mUpdate.payloadAt(5)).isSameAs(AdapterUpdate.UNCHANGED);
        mBody.mIds.add(0, 33);
        mBody.notifyItemRangeInserted(0, 1);
        assertThat(mChanges.mUpdate.mapPosition(0)).isZero();
        assertThat(mChanges.mUpdate.mapPosition(1)).isEqualTo(2);
        assertThat(mChanges.mUpdate.mapPosition(5)).isEqualTo(6);
        mBody.mIds.remove(1);
        mBody.notifyItemRangeRemoved(1, 1);
        assertThat(mChanges.mUpdate.mapPosition(2)).isEqualTo(-1);
        assertThat(mChanges.mUpdate.mapPosition(6)).isEqualTo(5);
    }

    @Test
    public void everySectionGetsDistinctTypesAndKeepsItsLocalPayloadBinder() {
        mSections.insertSection(0, mHeader);
        final int headerType = mSections.getItemViewType(0);
        final int bodyType = mSections.getItemViewType(1);
        assertThat(headerType).isNotEqualTo(bodyType);
        assertThat(mSections.getViewTypeCount()).isEqualTo(4);
        final View header = mSections.getView(0, null, mParent);
        final View body = mSections.getView(1, header, mParent);
        assertThat(mBody.mConvert).isNull();
        assertThat(body).isNotSameAs(header);
        assertThat(mSections.getView(1, body, mParent, "label")).isSameAs(body);
        assertThat(mBody.mPayload).isEqualTo("label");
        assertThat(mBody.mBoundPosition).isZero();
    }

    @Test
    public void recycledTypeSlotFromRemovedSectionRejectsOldView() {
        mSections.insertSection(0, mHeader);
        final View old = mSections.getView(0, null, mParent);
        assertThat(old).isNotNull();
        mSections.removeSection(0);
        final Rows replacement = new Rows(700);
        mSections.insertSection(0, replacement);
        mSections.getView(0, old, mParent);
        assertThat(replacement.mConvert).isNull();
        mSections.getView(0, old, mParent, "payload");
        assertThat(replacement.mPayload).isNull();
    }

    @Test
    public void negativeTypesAndDisabledItemsReachPlatformCaller() {
        mBody.mIgnore = true;
        assertThat(mSections.getItemViewType(0)).isEqualTo(AdapterView.ITEM_VIEW_TYPE_IGNORE);
        final View first = mSections.getView(0, null, mParent);
        mSections.getView(0, first, mParent);
        assertThat(mBody.mConvert).isNull();
        assertThat(mSections.areAllItemsEnabled()).isFalse();
        assertThat(mSections.isEnabled(0)).isFalse();
        assertThat(mSections.isEnabled(1)).isTrue();
    }

    @Test
    public void platformChangesAndInvalidationRefreshTheWholeComposite() {
        mBody.notifyDataSetChanged();
        mBody.notifyDataSetInvalidated();
        assertThat(mChanges.mFull).isEqualTo(2);
        mSections.unregisterDataSetObserver(mChanges);
        assertThat(mBody.mRegistrations).isZero();
        mBody.mIds.add(99);
        mBody.notifyItemRangeInserted(4, 1);
        mSections.registerDataSetObserver(mChanges);
        mBody.mIds.add(77);
        mBody.notifyItemRangeInserted(5, 1);
        assertThat(mChanges.mUpdate.mapPosition(4)).isEqualTo(4);
        assertThat(mSections.getCount()).isEqualTo(6);
    }

    @Test
    public void unstableIdPolicyAcceptsOrdinaryAdaptersAndUsesTheirFullBinder() {
        final PlainRows rows = new PlainRows();
        final SectionAdapter sections = new SectionAdapter(1, false);
        sections.insertSection(0, rows);
        assertThat(sections.hasStableIds()).isFalse();
        assertThat(sections.areAllItemsEnabled()).isTrue();
        final View regular = sections.getView(0, null, mParent);
        assertThat(sections.getView(0, regular, mParent, "ignored")).isSameAs(regular);
        assertThat(rows.mBinds).isEqualTo(2);
    }

    @Test
    public void emptySectionsConsumeNoPositions() {
        final Rows empty = new Rows();
        mSections.insertSection(0, empty);
        assertThat(mSections.getItem(0)).isEqualTo(20);
        assertThat(mChanges.mEdits).isZero();
        mSections.removeSection(0);
        assertThat(mChanges.mEdits).isZero();
    }

    @Test
    public void unsupportedInputsLeaveExistingSectionsAndObserversIntact() {
        assertThatIllegalArgumentException().isThrownBy(this::noCapacity);
        assertThatIllegalArgumentException().isThrownBy(this::insertUnstable);
        assertThatIllegalArgumentException().isThrownBy(this::insertDuplicate);
        mSections.insertSection(0, mHeader);
        assertThatIllegalArgumentException().isThrownBy(this::exceedCapacity);
        assertThatIndexOutOfBoundsException().isThrownBy(this::badIndex);
        assertThatIndexOutOfBoundsException().isThrownBy(this::rowBeforeStart);
        assertThatIndexOutOfBoundsException().isThrownBy(this::rowPastEnd);
        assertThat(mSections.getCount()).isEqualTo(5);
        assertThat(mBody.mRegistrations).isEqualTo(1);
    }

    @Test
    public void nestedCompositionRejectsCyclesAndReusesCompatibleChildren() {
        final SectionAdapter parent = new SectionAdapter(4, true);
        parent.insertSection(0, mSections);
        final View first = parent.getView(0, null, mParent);
        assertThat(parent.getView(0, first, mParent)).isSameAs(first);
        assertThatIllegalArgumentException().isThrownBy(this::makeCycle);
    }

    @Test
    public void observedQueriesUseIndexedStartsForEveryRowOperation() {
        mSections.insertSection(0, mHeader);
        mHeader.mCountReads = 0;
        mBody.mCountReads = 0;
        assertThat(mSections.getCount()).isEqualTo(5);
        assertThat(mSections.getItem(4)).isEqualTo(23);
        assertThat(mSections.getItemId(4)).isEqualTo(23);
        assertThat(mSections.getItemViewType(4)).isEqualTo(1);
        assertThat(mSections.isEnabled(4)).isTrue();
        mSections.getView(4, null, mParent);
        assertThat(mBody.mBoundPosition).isEqualTo(3);
        assertThat(mHeader.mCountReads).isZero();
        assertThat(mBody.mCountReads).isZero();
    }

    @Test
    public void oneObserverKeepsCountsIndexedAndLastDetachRestoresLiveLookup() {
        mSections.insertSection(0, mHeader);
        final Changes second = new Changes();
        mSections.registerDataSetObserver(second);
        mSections.unregisterDataSetObserver(mChanges);
        mHeader.mIds.add(101);
        mHeader.notifyDataSetChanged();
        mBody.mCountReads = 0;
        assertThat(mSections.getItem(2)).isEqualTo(20);
        assertThat(mBody.mCountReads).isZero();
        mSections.unregisterDataSetObserver(second);
        mHeader.mIds.add(102);
        assertThat(mSections.getCount()).isEqualTo(7);
        assertThat(mSections.getItem(2)).isEqualTo(102);
        mSections.registerDataSetObserver(mChanges);
        assertThat(mSections.getItem(3)).isEqualTo(20);
        assertThat(mSections.getCount()).isEqualTo(7);
    }

    @Test
    public void nestedEditsReindexEmptySectionsAndShiftTheFollowingSibling() {
        final SectionAdapter root = new SectionAdapter(5, true);
        root.insertSection(0, mSections);
        root.insertSection(1, mHeader);
        root.registerDataSetObserver(new Changes());
        final Rows empty = new Rows();
        mSections.insertSection(0, empty);
        empty.mIds.add(1000);
        empty.notifyItemRangeInserted(0, 1);
        assertThat(root.getItem(0)).isEqualTo(1000);
        assertThat(root.getItem(5)).isEqualTo(100);
        empty.mIds.clear();
        empty.notifyDataSetInvalidated();
        assertThat(root.getItem(0)).isEqualTo(20);
        assertThat(root.getItem(4)).isEqualTo(100);
        mSections.removeSection(1);
        assertThat(root.getCount()).isOne();
        assertThat(root.getItem(0)).isEqualTo(100);
    }

    @Test
    public void explicitCompositeNotificationsReconcileLiveCountsThroughoutTheTree() {
        final SectionAdapter root = new SectionAdapter(5, true);
        root.insertSection(0, mSections);
        root.insertSection(1, mHeader);
        root.registerDataSetObserver(mChanges);
        assertThat(root.getCount()).isEqualTo(5);
        mBody.mIds.add(24);
        root.notifyDataSetChanged();
        assertThat(root.getItem(4)).isEqualTo(24);
        mBody.mIds.add(25);
        root.notifyDataSetInvalidated();
        assertThat(root.getItem(5)).isEqualTo(25);
        mBody.mIds.add(26);
        root.notifyItemRangeInserted(6, 1);
        assertThat(root.getCount()).isEqualTo(8);
        assertThat(root.getItem(6)).isEqualTo(26);
        mBody.mIds.remove(6);
        root.notifyItemRangeRemoved(6, 1);
        assertThat(root.getItem(6)).isEqualTo(100);
        mBody.mIds.add(26);
        mBody.notifyItemRangeInserted(6, 1);
        assertThat(mChanges.mUpdate.mapPosition(6)).isEqualTo(7);
    }

    @Test
    public void childRegistrationCanReadTheWholeCompositeBeforeLaterSectionsAttach() {
        final SectionAdapter composite = new SectionAdapter(4, true);
        composite.insertSection(0, mHeader);
        composite.insertSection(1, mBody);
        mHeader.mCompositeDuringRegistration = composite;
        composite.registerDataSetObserver(new Changes());
        assertThat(mHeader.mCountDuringRegistration).isEqualTo(5);
        assertThat(composite.getCount()).isEqualTo(5);
    }

    private void makeCycle() {
        final SectionAdapter nested = new SectionAdapter(4, true);
        nested.insertSection(0, mSections);
        mSections.removeSection(0);
        mSections.insertSection(0, nested);
    }

    private void noCapacity() {
        new SectionAdapter(0, false);
    }

    private void insertUnstable() {
        mSections.insertSection(0, new PlainRows());
    }

    private void insertDuplicate() {
        mSections.insertSection(0, mBody);
    }

    private void exceedCapacity() {
        mSections.insertSection(0, new Rows(1));
    }

    private void badIndex() {
        mSections.removeSection(5);
    }

    private void rowBeforeStart() {
        mSections.getItem(-1);
    }

    private void rowPastEnd() {
        mSections.getItem(5);
    }

    private static final class Changes extends ItemUpdateObserver {
        private AdapterUpdate mUpdate;
        private int mEdits;
        private int mFull;

        @Override
        void onItemsUpdated(final AdapterUpdate update) {
            mUpdate = update;
            mEdits++;
        }

        @Override
        public void onChanged() {
            mFull++;
        }
    }

    private static final class PlainRows extends BaseAdapter {
        private int mBinds;

        @Override
        public int getCount() {
            return 1;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View view, final ViewGroup parent) {
            mBinds++;
            return view == null ? new View(parent.getContext()) : view;
        }
    }

    private static final class Rows extends IncrementalAdapter {
        private final List<Integer> mIds;
        private int mRegistrations;
        private int mCountReads;
        private SectionAdapter mCompositeDuringRegistration;
        private int mCountDuringRegistration;
        private int mTypes = 2;
        private boolean mIgnore;
        private View mConvert;
        private Object mPayload;
        private int mBoundPosition;

        private Rows(final Integer... ids) {
            mIds = new ArrayList<>(Arrays.asList(ids));
        }

        @Override
        public int getCount() {
            mCountReads++;
            return mIds.size();
        }

        @Override
        public Integer getItem(final int position) {
            return mIds.get(position);
        }

        @Override
        public long getItemId(final int position) {
            return getItem(position);
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int getViewTypeCount() {
            return mTypes;
        }

        @Override
        public int getItemViewType(final int position) {
            return mIgnore ? AdapterView.ITEM_VIEW_TYPE_IGNORE : position % 2;
        }

        @Override
        public boolean areAllItemsEnabled() {
            return false;
        }

        @Override
        public boolean isEnabled(final int position) {
            return position != 0;
        }

        @Override
        public void registerDataSetObserver(final DataSetObserver observer) {
            super.registerDataSetObserver(observer);
            mRegistrations++;
            if (mCompositeDuringRegistration != null) {
                mCountDuringRegistration = mCompositeDuringRegistration.getCount();
            }
        }

        @Override
        public void unregisterDataSetObserver(final DataSetObserver observer) {
            super.unregisterDataSetObserver(observer);
            mRegistrations--;
        }

        @Override
        public View getView(final int position, final View view, final ViewGroup parent) {
            mConvert = view;
            mBoundPosition = position;
            return view == null ? new View(parent.getContext()) : view;
        }

        @Override
        public View getView(
                final int position, final View view, final ViewGroup parent, final Object payload) {
            mPayload = payload;
            return getView(position, view, parent);
        }
    }
}
