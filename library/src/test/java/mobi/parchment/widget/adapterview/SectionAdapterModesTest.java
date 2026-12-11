// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import android.app.Activity;
import android.os.Parcelable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.FrameLayout;
import androidx.test.core.app.ApplicationProvider;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class SectionAdapterModesTest {
    private final FrameLayout mParent =
            new FrameLayout(ApplicationProvider.getApplicationContext());
    private final Rows mHeader = new Rows("header");
    private final Rows mBody = new Rows("body");
    private final SectionAdapter mIsolated = isolatedIds();
    private final SectionAdapter mShared = new SectionAdapter(4, true);
    private final SectionAdapter mLimited = sharedTypes(1);

    @Test
    public void sharedTypesNeedCapacityOnlyForTheLargestChildAndKeepTheLocalTypeNumber() {
        final SectionAdapter sections = sharedTypes(2);
        mHeader.mType = 1;
        sections.insertSection(0, mHeader);
        sections.insertSection(1, mBody);
        assertThat(sections.getViewTypeCount()).isEqualTo(2);
        assertThat(sections.getItemViewType(0)).isOne();
        assertThat(sections.getItemViewType(1)).isZero();
        mBody.mType = 1;
        assertThat(sections.getItemViewType(1)).isOne();
        sections.removeSection(0);
        assertThat(sections.getItemViewType(0)).isOne();
    }

    @Test
    public void aSharedRowIsFullyBoundByItsNewOwnerBeforeReceivingThatOwnersPayload() {
        final SectionAdapter sections = sharedTypes(4);
        sections.insertSection(0, mHeader);
        sections.insertSection(1, mBody);
        final Row row = (Row) sections.getView(0, null, mParent);
        assertThat(sections.getView(1, row, mParent, "delta")).isSameAs(row);
        assertThat(row.mEvents).containsExactly("bind header", "bind body");
        assertThat(sections.getView(1, row, mParent, "delta")).isSameAs(row);
        assertThat(row.mEvents).containsExactly("bind header", "bind body", "payload body");
        sections.removeSection(1);
        sections.insertSection(1, mBody);
        assertThat(sections.getView(1, row, mParent, "delta")).isSameAs(row);
        assertThat(row.mEvents).endsWith("bind body");
    }

    @Test
    public void differentUnknownAndIgnoredTypesNeverCrossASectionBoundary() {
        final SectionAdapter sections = sharedTypes(4);
        sections.insertSection(0, mHeader);
        sections.insertSection(1, mBody);
        final Row row = (Row) sections.getView(0, null, mParent);
        mBody.mType = 1;
        assertThat(sections.getView(1, row, mParent)).isNotSameAs(row);
        final Row foreign = new Row(mParent);
        assertThat(sections.getView(1, foreign, mParent)).isNotSameAs(foreign);
        mBody.mType = Adapter.IGNORE_ITEM_VIEW_TYPE;
        assertThat(sections.getItemViewType(1)).isEqualTo(Adapter.IGNORE_ITEM_VIEW_TYPE);
        assertThat(sections.getView(1, row, mParent)).isNotSameAs(row);
        final View ignored = sections.getView(1, null, mParent);
        assertThat(sections.getView(1, ignored, mParent, "delta")).isNotSameAs(ignored);
    }

    @Test
    public void thePoolUnbindsTheOldOwnerAndReleasesTheFinalOwnerOnce() {
        final SectionAdapter sections = sharedTypes(4);
        sections.insertSection(0, mHeader);
        sections.insertSection(1, mBody);
        final AdapterViewManager recycler = new AdapterViewManager();
        recycler.setAdapter(sections);
        final Row row = (Row) recycler.getView(mParent, 0, 0, 0);
        recycler.recycle(row);
        assertThat(recycler.getView(mParent, 1, 0, 0)).isSameAs(row);
        recycler.discard(row);
        assertThat(row.mEvents)
                .containsExactly(
                        "bind header", "unbind header", "bind body", "unbind body", "release body");
    }

    @Test
    public void rejectingASharedDonorReleasesItsOriginalResources() {
        final SectionAdapter sections = sharedTypes(4);
        sections.insertSection(0, mHeader);
        sections.insertSection(1, mBody);
        final AdapterViewManager recycler = new AdapterViewManager();
        recycler.setAdapter(sections);
        final Row row = (Row) recycler.getView(mParent, 0, 0, 0);
        recycler.recycle(row);
        mBody.mReject = true;
        final View replacement = recycler.getView(mParent, 1, 0, 0);
        assertThat(mBody.mOffered).isSameAs(row);
        assertThat(replacement).isNotSameAs(row);
        assertThat(row.mEvents).containsExactly("bind header", "unbind header", "release header");
    }

    @Test
    public void namedSectionsCanKeepSharedRowIdsAndUnstableRowIds() {
        for (final SectionAdapter.StableIdMode mode :
                new SectionAdapter.StableIdMode[] {
                    SectionAdapter.StableIdMode.SHARED, SectionAdapter.StableIdMode.NONE
                }) {
            final SectionAdapter sections =
                    new SectionAdapter(2, mode, SectionAdapter.ViewTypeMode.SHARED);
            sections.insertSection(0, mHeader, 71);
            assertThat(sections.hasStableIds())
                    .isEqualTo(mode == SectionAdapter.StableIdMode.SHARED);
            assertThat(sections.getItemId(0)).isEqualTo(mHeader.getItemId(0));
        }
    }

    @Test
    public void sectionLookupUsesImmediateIdentityAndLetsAnotherChildReuseARemovedKey() {
        final SectionAdapter root = sharedTypes(4);
        final SectionAdapter nested = sharedTypes(2);
        final Rows first = new EqualRows("first");
        final Rows second = new EqualRows("second");
        nested.insertSection(0, first, 7);
        root.insertSection(0, nested, 7);
        root.insertSection(1, second, 8);
        assertThat(root.getSectionKey(first)).isEqualTo(SectionAdapter.NO_SECTION_KEY);
        assertThat(root.getSectionKey(second)).isEqualTo(8);
        assertThat(root.getSectionKey(nested)).isEqualTo(7);
        assertThat(nested.getSectionKey(second)).isEqualTo(SectionAdapter.NO_SECTION_KEY);
        assertThat(root.getSectionKey(null)).isEqualTo(SectionAdapter.NO_SECTION_KEY);
        root.removeSection(1);
        root.removeSection(0);
        root.insertSection(0, second, 7);
        root.insertSection(1, first, 8);
        assertThat(root.getSectionKey(nested)).isEqualTo(SectionAdapter.NO_SECTION_KEY);
        assertThat(root.getSectionKey(first)).isEqualTo(8);
        assertThat(root.getSectionKey(second)).isEqualTo(7);
    }

    @Test
    public void childInstallingAnotherSectionDuringValidationCannotReplaceItsKeyOrLeakRowTypes() {
        assertThatIllegalStateException().isThrownBy(this::installReentrantSection);
        assertThat(mShared.getSectionCount()).isOne();
        assertThat(mShared.getSectionKey(mBody)).isEqualTo(15);
        assertThat(mShared.getSectionAdapter(0)).isSameAs(mBody);
        assertThatIllegalArgumentException().isThrownBy(this::installDuplicateSharedKey);
        mShared.insertSection(1, mHeader, 16);
        assertThat(mShared.getSectionKey(mHeader)).isEqualTo(16);
    }

    private void installReentrantSection() {
        mShared.insertSection(0, new InstallingRows(mShared, mBody), 15);
    }

    private void installDuplicateSharedKey() {
        mShared.insertSection(1, mHeader, 15);
    }

    @Test
    public void isolatedStableIdsSurviveReorderedSectionsAndRecreatedAdapters() {
        final SectionAdapter first = isolatedIds();
        first.insertSection(0, mHeader, 10);
        first.insertSection(1, mBody, 20);
        final long header = first.getItemId(0);
        final long body = first.getItemId(1);
        assertThat(first.hasStableIds()).isTrue();
        assertThat(header).isNotEqualTo(body);
        first.removeSection(0);
        first.insertSection(1, mHeader, 10);
        assertThat(first.getItemId(0)).isEqualTo(body);
        assertThat(first.getItemId(1)).isEqualTo(header);

        final SectionAdapter restored = isolatedIds();
        restored.insertSection(0, new Rows("body"), 20);
        restored.insertSection(1, new Rows("header"), 10);
        assertThat(restored.getItemId(1)).isEqualTo(header);
        assertThat(restored.getItemId(0)).isEqualTo(body);
    }

    @Test
    public void isolatedIdsEncodeEverySignedIntBitAndNeverReturnThePlatformInvalidId() {
        final SectionAdapter sections = mIsolated;
        sections.insertSection(0, mHeader, 0);
        sections.insertSection(1, mBody, Integer.MAX_VALUE);
        mHeader.mLocalId = Integer.MIN_VALUE;
        mBody.mLocalId = -1;
        assertThat(sections.getItemId(0)).isEqualTo(0x80000000L);
        assertThat(sections.getItemId(1)).isEqualTo(Long.MAX_VALUE);
        mBody.mLocalId = Integer.MAX_VALUE;
        assertThat(sections.getItemId(1)).isEqualTo(0x7fffffff7fffffffL);
        mHeader.mLocalId = (long) Integer.MIN_VALUE - 1;
        assertThatIllegalArgumentException().isThrownBy(this::readIsolatedLocalId);
        mHeader.mLocalId = (long) Integer.MAX_VALUE + 1;
        assertThatIllegalArgumentException().isThrownBy(this::readIsolatedLocalId);
    }

    @Test
    public void invalidNamespaceAndStabilityPoliciesFailWithoutInstallingASection() {
        mIsolated.insertSection(0, mHeader, 0);
        assertThatIllegalArgumentException().isThrownBy(this::addDuplicateKey);
        assertThatIllegalArgumentException().isThrownBy(this::addNegativeKey);
        assertThatIllegalArgumentException().isThrownBy(this::omitKey);
        mBody.mStable = false;
        assertThatIllegalArgumentException().isThrownBy(this::addUnstable);
        assertThat(mIsolated.getCount()).isOne();
        assertThatIllegalArgumentException().isThrownBy(this::addNegativeKeyToShared);
        assertThat(mShared.getCount()).isZero();
        mShared.insertSection(0, mHeader);
        mHeader.mLocalId = Long.MAX_VALUE;
        assertThat(mShared.getItemId(0)).isEqualTo(Long.MAX_VALUE);
    }

    @Test
    public void savedSelectionFollowsItsSectionWhenNewAdaptersUseTheSameLocalId() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout content = new FrameLayout(activity);
        activity.setContentView(content);
        mIsolated.insertSection(0, mHeader, 10);
        mIsolated.insertSection(1, mBody, 20);
        final ListView<SectionAdapter> before = attach(content, mIsolated);
        before.setSelection(0);
        layout(before);
        final Parcelable saved = before.onSaveInstanceState();
        content.removeView(before);
        final SectionAdapter recreated = isolatedIds();
        recreated.insertSection(0, new Rows("body"), 20);
        recreated.insertSection(1, new Rows("header"), 10);
        final ListView<SectionAdapter> after = attach(content, recreated);
        after.onRestoreInstanceState(saved);
        layout(after);
        assertThat(after.getSelectedItem()).isEqualTo("header");
        assertThat(after.getSelectedItemPosition()).isOne();
    }

    @Test
    public void aNestedCompositeRetainsItsOwnTypeIsolation() {
        final SectionAdapter nested = new SectionAdapter(2, false);
        nested.insertSection(0, mBody);
        final SectionAdapter root = sharedTypes(2);
        root.insertSection(0, mHeader);
        root.insertSection(1, nested);
        final View header = root.getView(0, null, mParent);
        final View body = root.getView(1, header, mParent);
        assertThat(body).isNotSameAs(header);
        assertThat(mBody.mOffered).isNull();
    }

    @Test
    public void sharedTypesRejectAChildThatExceedsTheReservedNamespace() {
        assertThatIllegalArgumentException().isThrownBy(this::installTooManyTypes);
        assertThat(mLimited.getCount()).isZero();
    }

    private void installTooManyTypes() {
        mLimited.insertSection(0, mBody);
    }

    private static ListView<SectionAdapter> attach(
            final FrameLayout content, final SectionAdapter adapter) {
        final View inflated =
                View.inflate(content.getContext(), R.layout.surface_vertical_list_view, null);
        final ListView<SectionAdapter> list =
                inflated.findViewById(R.id.surface_vertical_list_view);
        list.setAdapter(adapter);
        content.addView(list, 300, 300);
        layout(list);
        return list;
    }

    private static void layout(final View list) {
        final int spec = View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY);
        list.measure(spec, spec);
        list.layout(0, 0, 300, 300);
    }

    private void addDuplicateKey() {
        mIsolated.insertSection(1, mBody, 0);
    }

    private void addNegativeKey() {
        mIsolated.insertSection(1, mBody, -1);
    }

    private void omitKey() {
        mIsolated.insertSection(1, mBody);
    }

    private void addUnstable() {
        mIsolated.insertSection(1, mBody, 1);
    }

    private void addNegativeKeyToShared() {
        mShared.insertSection(0, mHeader, -1);
    }

    private void readIsolatedLocalId() {
        mIsolated.getItemId(0);
    }

    private static SectionAdapter isolatedIds() {
        return new SectionAdapter(
                4, SectionAdapter.StableIdMode.ISOLATED, SectionAdapter.ViewTypeMode.ISOLATED);
    }

    private static SectionAdapter sharedTypes(final int capacity) {
        return new SectionAdapter(
                capacity, SectionAdapter.StableIdMode.NONE, SectionAdapter.ViewTypeMode.SHARED);
    }

    private static final class Row extends View implements RowLifecycle {
        final List<String> mEvents = new ArrayList<>();
        private String mOwner;

        Row(final ViewGroup parent) {
            super(parent.getContext());
            setLayoutParams(new ViewGroup.LayoutParams(100, 100));
        }

        @Override
        public void onRowUnbound() {
            mEvents.add("unbind " + mOwner);
        }

        @Override
        public void onRowReleased() {
            mEvents.add("release " + mOwner);
        }
    }

    private static final class InstallingRows extends Rows {
        private final SectionAdapter mParent;
        private final Rows mInner;

        InstallingRows(final SectionAdapter parent, final Rows inner) {
            super("outer");
            mParent = parent;
            mInner = inner;
        }

        @Override
        public int getViewTypeCount() {
            mParent.insertSection(0, mInner, 15);
            return super.getViewTypeCount();
        }
    }

    private static final class EqualRows extends Rows {
        EqualRows(final String name) {
            super(name);
        }

        @Override
        public boolean equals(final Object other) {
            return other instanceof EqualRows;
        }

        @Override
        public int hashCode() {
            return EqualRows.class.hashCode();
        }
    }

    private static class Rows extends IncrementalAdapter {
        private final String mName;
        private int mType;
        private boolean mReject;
        private boolean mStable = true;
        private View mOffered;
        private long mLocalId = -7L;

        Rows(final String name) {
            mName = name;
        }

        @Override
        public int getCount() {
            return 1;
        }

        @Override
        public String getItem(final int position) {
            return mName;
        }

        @Override
        public long getItemId(final int position) {
            return mLocalId;
        }

        @Override
        public boolean hasStableIds() {
            return mStable;
        }

        @Override
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(final int position) {
            return mType;
        }

        @Override
        public View getView(final int position, final View view, final ViewGroup parent) {
            mOffered = view;
            final Row row = view == null || mReject ? new Row(parent) : (Row) view;
            row.mOwner = mName;
            row.mEvents.add("bind " + mName);
            return row;
        }

        @Override
        public View getView(
                final int position, final View view, final ViewGroup parent, final Object payload) {
            final Row row = (Row) view;
            row.mEvents.add("payload " + mName);
            return row;
        }
    }
}
