// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.test.core.app.ApplicationProvider;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class AdapterViewObtainAndRecycleTest {

    private static final int SPEC_100 =
            View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY);

    private Context mContext;
    private FrameLayout mParent;

    @Before
    public void setUp() {
        mContext = ApplicationProvider.getApplicationContext();
        mParent = new FrameLayout(mContext);
    }

    private static AdapterUpdate insertUpdate(final int at, final int count) {
        return new AdapterUpdate() {
            @Override
            public boolean changesStructure() {
                return true;
            }

            @Override
            public int mapPosition(final int previous) {
                return previous >= at ? previous + count : previous;
            }

            @Override
            public Object payloadAt(final int position) {
                return UNCHANGED;
            }
        };
    }

    private static AdapterUpdate removeUpdate(final int at, final int count) {
        return new AdapterUpdate() {
            @Override
            public boolean changesStructure() {
                return true;
            }

            @Override
            public int mapPosition(final int previous) {
                if (previous >= at && previous < at + count) return LayoutManager.INVALID_POSITION;
                return previous >= at + count ? previous - count : previous;
            }

            @Override
            public Object payloadAt(final int position) {
                return UNCHANGED;
            }
        };
    }

    private static final class StagedPoolAdapter extends IncrementalAdapter
            implements StagedAdapter, SharedRowPoolProvider {
        int mCount = 12;
        int mViewTypeCount = 2;
        boolean mStableIds = true;
        int mIdOffset;
        boolean mReturnNullOnCreate;
        boolean mThrowOnBind;
        boolean mReturnDifferentOnRebind;
        boolean mIgnoreTypeForZero;
        final SharedRowPool mSharedPool = new SharedRowPool(4);
        final AtomicInteger mCreateCalls = new AtomicInteger();
        final AtomicInteger mBindCalls = new AtomicInteger();
        final AtomicInteger mRebindCalls = new AtomicInteger();

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return 1000L + position + mIdOffset;
        }

        @Override
        public boolean hasStableIds() {
            return mStableIds;
        }

        @Override
        public int getViewTypeCount() {
            return mViewTypeCount;
        }

        @Override
        public int getItemViewType(final int position) {
            if (mIgnoreTypeForZero && position == 0) return IGNORE_ITEM_VIEW_TYPE;
            return position % mViewTypeCount;
        }

        @Override
        public SharedRowPool getSharedRowPool(final int viewType) {
            return viewType == 0 ? mSharedPool : null;
        }

        @Override
        public View createView(
                @NonNull final Context context, final ViewGroup parent, final int viewType) {
            mCreateCalls.incrementAndGet();
            if (mReturnNullOnCreate) return null;
            final TextView tv = new TextView(context);
            tv.setLayoutParams(new ViewGroup.LayoutParams(100, 100));
            return tv;
        }

        @Override
        public void bindView(
                final int position, @NonNull final View view, @NonNull final ViewGroup parent) {
            bindView(position, view, parent, null);
        }

        @Override
        public void bindView(
                final int position,
                @NonNull final View view,
                @NonNull final ViewGroup parent,
                final Object prepared) {
            mBindCalls.incrementAndGet();
            if (mThrowOnBind) throw new IllegalStateException("bind boom");
            ((TextView) view).setText("staged:" + position + ":" + prepared);
        }

        @Override
        public View getView(
                final int position,
                final View convertView,
                final ViewGroup parent,
                final Object payload) {
            mRebindCalls.incrementAndGet();
            if (mReturnDifferentOnRebind) {
                return new TextView(parent.getContext());
            }
            ((TextView) convertView).setText("rebound:" + position + ":" + payload);
            return convertView;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            if (mThrowOnBind) throw new IllegalStateException("legacy boom");
            final TextView tv =
                    convertView instanceof TextView
                            ? (TextView) convertView
                            : new TextView(parent.getContext());
            tv.setLayoutParams(new ViewGroup.LayoutParams(100, 100));
            tv.setText("legacy:" + position);
            return tv;
        }
    }

    @Test
    public void recyclePassiveOutgoingProtectsVictimWhenRequestedOrInIncomingRange() {
        final AdapterViewManager manager = new AdapterViewManager();
        final SharedTestAdapters.FixedRows rows = new SharedTestAdapters.FixedRows(20, 100, 100);
        manager.setAdapter(rows);
        manager.setItemViewCacheSize(2);

        final View v0 = manager.getView(mParent, 0, SPEC_100, SPEC_100);
        final View v1 = manager.getView(mParent, 1, SPEC_100, SPEC_100);
        final View v2 = manager.getView(mParent, 2, SPEC_100, SPEC_100);
        final View v3 = manager.getView(mParent, 3, SPEC_100, SPEC_100);
        final View v4 = manager.getView(mParent, 4, SPEC_100, SPEC_100);

        // Fill bound cache to capacity (2) with positions 0 and 1.
        manager.recycleDetached(v0);
        manager.recycleDetached(v1);
        assertEquals(2, manager.boundCount());

        // protectVictim=true routes outgoing directly to scrap instead of evicting bound cache.
        manager.recyclePassiveOutgoing(v2, -1, -1, false, true);
        assertEquals(2, manager.boundCount());
        assertNull(manager.peekBoundView(2));

        // Non-wrapping incoming range covering bound positions 0..1 protects victim.
        manager.recyclePassiveOutgoing(v3, 0, 1, false, false);
        assertEquals(2, manager.boundCount());
        assertNull(manager.peekBoundView(3));

        // Wrapping incoming range covering victim (e.g., incomingFirst=10, incomingLast=1 wraps
        // around).
        final View v5 = manager.getView(mParent, 5, SPEC_100, SPEC_100);
        manager.recyclePassiveOutgoing(v5, 10, 1, true, false);
        assertEquals(2, manager.boundCount());
        assertNull(manager.peekBoundView(5));

        // Non-matching incoming range allows recycleDetached to admit v4 into bound cache.
        manager.recyclePassiveOutgoing(v4, 10, 15, false, false);
        assertNotNull(manager.peekBoundView(4));

        // Zero capacity falls straight through to recycleDetached.
        manager.setItemViewCacheSize(0);
        final View v6 = manager.getView(mParent, 6, SPEC_100, SPEC_100);
        manager.recyclePassiveOutgoing(v6, 0, 10, false, true);
        assertEquals(0, manager.boundCount());
    }

    @Test
    public void stagedCreationFallbackExceptionAndIgnoreViewTypeAreHandled() {
        final AdapterViewManager manager = new AdapterViewManager();
        final StagedPoolAdapter adapter = new StagedPoolAdapter();
        manager.setAdapter(adapter);
        manager.setItemViewCacheSize(2);

        // Normal staged creation + bind.
        final View v0 = manager.getView(mParent, 0, SPEC_100, SPEC_100);
        assertEquals("staged:0:null", ((TextView) v0).getText().toString());
        assertEquals(1, adapter.mCreateCalls.get());

        // Returning null from createView violates @NonNull TypedViewFactory contract.
        adapter.mReturnNullOnCreate = true;
        assertThrows(
                NullPointerException.class, () -> manager.getView(mParent, 1, SPEC_100, SPEC_100));
        adapter.mReturnNullOnCreate = false;

        // IGNORE_ITEM_VIEW_TYPE skips pools and staged create.
        adapter.mIgnoreTypeForZero = true;
        final View ignored = manager.getView(mParent, 0, SPEC_100, SPEC_100);
        assertEquals("legacy:0", ((TextView) ignored).getText().toString());
        adapter.mIgnoreTypeForZero = false;

        // Exception during staged bind releases unbound convert and rethrows.
        adapter.mThrowOnBind = true;
        assertThrows(
                IllegalStateException.class, () -> manager.getView(mParent, 2, SPEC_100, SPEC_100));
        adapter.mThrowOnBind = false;

        // Exception during legacy bind also releases convert and rethrows.
        final AdapterViewManager legacyMgr = new AdapterViewManager();
        legacyMgr.setAdapter(
                new SharedTestAdapters.FixedRows(4, 100, 100) {
                    @Override
                    public View getView(
                            final int position, final View convertView, final ViewGroup parent) {
                        throw new IllegalStateException("legacy boom");
                    }
                });
        assertThrows(
                IllegalStateException.class,
                () -> legacyMgr.getView(mParent, 0, SPEC_100, SPEC_100));
    }

    @Test
    public void rebindAndReflowPositionCoverAllValidAndFallbackPaths() {
        final AdapterViewManager manager = new AdapterViewManager();
        final StagedPoolAdapter adapter = new StagedPoolAdapter();
        manager.setAdapter(adapter);

        final View v0 = manager.getView(mParent, 0, SPEC_100, SPEC_100);
        final View v1 = manager.getView(mParent, 1, SPEC_100, SPEC_100);
        manager.markInViewport(v0, 0);
        assertEquals(0, manager.viewportPosition(v0));
        assertTrue(manager.bindGenerationForView(v0) > 0L);
        assertEquals(0L, manager.bindGenerationForView(new View(mContext)));
        assertEquals(LayoutManager.INVALID_POSITION, manager.viewportPosition(new View(mContext)));

        // Re-marking same view at a new position exercises markInViewport update path.
        manager.markInViewport(v0, 2);
        assertEquals(2, manager.viewportPosition(v0));
        manager.markInViewport(v0, 0);

        final long genBefore = manager.viewportBindGeneration();
        assertTrue(manager.rebind(mParent, v0, 0, "payload"));
        assertTrue(manager.viewportBindGeneration() > genBefore);
        assertEquals("rebound:0:payload", ((TextView) v0).getText().toString());

        // Type mismatch or unattached returns false.
        assertFalse(manager.rebind(mParent, v0, 1, "bad-type"));
        assertFalse(manager.rebind(mParent, new View(mContext), 0, "unattached"));

        // Rebind returning a different view instance releases it and returns false.
        adapter.mReturnDifferentOnRebind = true;
        assertFalse(manager.rebind(mParent, v0, 0, "diff"));
        adapter.mReturnDifferentOnRebind = false;

        // reflowPosition: unattached -> INVALID_POSITION.
        assertEquals(
                LayoutManager.INVALID_POSITION,
                manager.reflowPosition(mParent, new View(mContext), null, false));

        // reflowPosition: refresh=false keeps current position.
        assertEquals(0, manager.reflowPosition(mParent, v0, null, false));

        // reflowPosition: update!=null remaps unchanged position or invalidates removed position.
        adapter.mIdOffset = -2;
        final AdapterUpdate inserted = insertUpdate(0, 2);
        assertEquals(2, manager.reflowPosition(mParent, v0, inserted, false));
        adapter.mIdOffset = 0;
        final AdapterUpdate removed = removeUpdate(1, 1);
        assertEquals(
                LayoutManager.INVALID_POSITION,
                manager.reflowPosition(mParent, v1, removed, false));

        // reflowPosition: refresh=true rebinds via stable ID lookup, fails when OOB.
        final View v2 = manager.getView(mParent, 2, SPEC_100, SPEC_100);
        assertEquals(2, manager.reflowPosition(mParent, v2, null, true));
        adapter.mCount = 1;
        assertEquals(
                LayoutManager.INVALID_POSITION, manager.reflowPosition(mParent, v2, null, true));
    }

    @Test
    public void configChangeUpdateBoundViewsJumpAndSwapPreserveOrClearPools() {
        final AdapterViewManager manager = new AdapterViewManager();
        final StagedPoolAdapter adapter = new StagedPoolAdapter();
        manager.setAdapter(adapter);
        manager.setItemViewCacheSize(3);

        final View v0 = manager.getView(mParent, 0, SPEC_100, SPEC_100);
        final View v2 = manager.getView(mParent, 2, SPEC_100, SPEC_100);
        final View v4 = manager.getView(mParent, 4, SPEC_100, SPEC_100);
        final View v6 = manager.getView(mParent, 6, SPEC_100, SPEC_100);

        // Offer view to shared pool and verify onConfigurationChanged clears it and invalidates
        // measurement.
        adapter.mSharedPool.offer(mContext, new TextView(mContext));
        final int configBefore = manager.configGeneration();
        manager.onConfigurationChanged();
        assertEquals(configBefore + 1, manager.configGeneration());
        assertNull(adapter.mSharedPool.take(mContext));
        assertTrue(v0.isLayoutRequested());

        // Populate jump target, bound entries during jump, and update scrap AFTER config change.
        final View f0 = manager.getView(mParent, 0, SPEC_100, SPEC_100);
        final View f2 = manager.getView(mParent, 2, SPEC_100, SPEC_100);
        final View f4 = manager.getView(mParent, 4, SPEC_100, SPEC_100);
        final View f6 = manager.getView(mParent, 6, SPEC_100, SPEC_100);
        manager.beginJump(2, true, 0);
        manager.keepJumpTarget(f0);
        manager.recycleOutgoing(f2);
        manager.recycleDetached(f4);
        manager.scrapForUpdate(f6, insertUpdate(10, 1));

        // Update that keeps f0 (pos 0) and removes pos 4.
        manager.updateBoundViews(removeUpdate(4, 1));
        final View obtainedJump = manager.getView(mParent, 0, SPEC_100, SPEC_100);
        assertSame(f0, obtainedJump);
        manager.finishJump();

        // invalidateBoundViews with active jump state & jump target.
        manager.beginJump(2, true, 0);
        manager.keepJumpTarget(obtainedJump);
        manager.invalidateBoundViews();
        assertEquals(0, manager.boundCount());

        // clearRecycledViews inside vs outside layout pass.
        final View v1 = manager.getView(mParent, 1, SPEC_100, SPEC_100);
        manager.recycleDetached(v1);
        manager.beginLayoutPass();
        manager.clearRecycledViews();
        manager.endLayoutPass();
        assertEquals(0, manager.boundCount());

        // swapAdapter preserving recycled views across same-typeCount adapter, with jump target &
        // bound views.
        final View a0 = manager.getView(mParent, 0, SPEC_100, SPEC_100);
        final View a2 = manager.getView(mParent, 2, SPEC_100, SPEC_100);
        manager.beginJump(1, true, 0);
        manager.keepJumpTarget(a0);
        manager.recycleDetached(a2);
        final StagedPoolAdapter replacement = new StagedPoolAdapter();
        assertTrue(manager.setAdapter(replacement, true));
        assertEquals(0, manager.boundCount());

        // Non-preserving swap & null swap.
        final View r0 = manager.getView(mParent, 0, SPEC_100, SPEC_100);
        manager.recycleDetached(r0);
        assertTrue(manager.setAdapter(new StagedPoolAdapter(), false));
        assertTrue(manager.setAdapter(null, false));
        assertEquals(0, manager.getAdapterCount());
    }

    @Test
    public void boundCacheUpdateScrapStaleConfigAndEntryMeasurementOverflowHandled() {
        final AdapterViewManager manager = new AdapterViewManager();
        final StagedPoolAdapter adapter = new StagedPoolAdapter();
        manager.setAdapter(adapter);
        manager.setItemViewCacheSize(2);

        // Stale configGeneration in updateScrap is rejected and scrapped instead of returned.
        final View v0 = manager.getView(mParent, 0, SPEC_100, SPEC_100);
        final int gen = manager.bindingGeneration();
        manager.scrapForUpdate(v0, insertUpdate(5, 1));
        manager.onConfigurationChanged();
        final View fresh0 = manager.getView(mParent, 0, SPEC_100, SPEC_100);
        assertNotSame(v0, fresh0);
        assertTrue(manager.bindingGeneration() > gen);

        // Entry.beginMeasurement overflow guard throws at Byte.MAX_VALUE.
        final AdapterViewManager.Entry entry = new AdapterViewManager.Entry(new View(mContext), 0);
        entry.mMeasurementDepth = Byte.MAX_VALUE;
        assertThrows(IllegalStateException.class, entry::beginMeasurement);

        // measureAfterAttachment and recycleMeasured cover measured scrap branches.
        final View v1 = manager.getView(mParent, 1, SPEC_100, SPEC_100, true);
        manager.measureAfterAttachment(v1, SPEC_100, SPEC_100);
        manager.recycleMeasured(v1, manager.bindingGeneration());
        manager.finishUpdateLayout(false);
        manager.detach();
    }
}
