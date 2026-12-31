// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import java.util.Objects;
import java.util.concurrent.Executor;

/**
 * Immutable adapter capability strategy resolved once per {@code setAdapter()} call.
 *
 * <p>Eliminates repeated {@code instanceof} capability cascades across view obtaining, rebinding,
 * staged creation, async preparation, shared row pooling, and stable-ID lookup.
 */
final class AdapterBindingStrategy {
    static final AdapterBindingStrategy EMPTY = new AdapterBindingStrategy(null);

    final Adapter mAdapter;
    final TypedViewFactory mTypedFactory;
    final SectionAdapter mSectionAdapter;
    final StagedAdapter mStagedAdapter;
    final ItemContentAdapter<?, ?> mItemContentAdapter;
    final SharedRowPoolProvider mSharedPoolProvider;
    final StableIdLookup mStableIdLookup;
    final IncrementalAdapter mIncrementalAdapter;
    final boolean mHasStableIds;

    private AdapterBindingStrategy(final Adapter adapter) {
        mAdapter = adapter;
        mTypedFactory = adapter instanceof TypedViewFactory ? (TypedViewFactory) adapter : null;
        mSectionAdapter = adapter instanceof SectionAdapter ? (SectionAdapter) adapter : null;
        mStagedAdapter = adapter instanceof StagedAdapter ? (StagedAdapter) adapter : null;
        mItemContentAdapter =
                adapter instanceof ItemContentAdapter ? (ItemContentAdapter<?, ?>) adapter : null;
        mSharedPoolProvider =
                adapter instanceof SharedRowPoolProvider ? (SharedRowPoolProvider) adapter : null;
        mStableIdLookup = adapter instanceof StableIdLookup ? (StableIdLookup) adapter : null;
        mIncrementalAdapter =
                adapter instanceof IncrementalAdapter ? (IncrementalAdapter) adapter : null;
        mHasStableIds = adapter != null && adapter.hasStableIds();
    }

    static AdapterBindingStrategy forAdapter(final Adapter adapter) {
        return adapter == null ? EMPTY : new AdapterBindingStrategy(adapter);
    }

    int count() {
        return mAdapter == null ? 0 : mAdapter.getCount();
    }

    boolean hasStableIds() {
        return mAdapter != null && mAdapter.hasStableIds();
    }

    int itemViewType(final int position) {
        return mAdapter.getItemViewType(position);
    }

    long itemId(final int position) {
        return mAdapter.getItemId(position);
    }

    SharedRowPool sharedPool(final int viewType) {
        return mSharedPoolProvider == null ? null : mSharedPoolProvider.getSharedRowPool(viewType);
    }

    void registerWarmedDonor(final View view, final int viewType) {
        if (mSectionAdapter != null) {
            mSectionAdapter.registerWarmedDonor(view, viewType);
        }
    }

    boolean supportsStagedViewCreation(final int position) {
        if (mTypedFactory != null) return true;
        if (mSectionAdapter != null) {
            return mSectionAdapter.supportsStagedViewCreation(position);
        }
        return false;
    }

    boolean supportsStagedAsyncPreparation(final int position) {
        if (mSectionAdapter != null) {
            return mSectionAdapter.supportsAsyncPreparation(position);
        }
        if (mItemContentAdapter != null) {
            return false;
        }
        return mStagedAdapter != null && mStagedAdapter.supportsAsyncPreparation();
    }

    View createStagedView(final ViewGroup parent, final int position, final int viewType) {
        if (mTypedFactory != null) {
            return Objects.requireNonNull(
                    mTypedFactory.createView(parent.getContext(), parent, viewType));
        }
        if (mSectionAdapter != null) {
            return mSectionAdapter.createSectionView(parent.getContext(), parent, position);
        }
        return null;
    }

    View bindView(
            final int position,
            final View convert,
            final ViewGroup parent,
            final int width,
            final int height,
            final AdapterViewManager.BindingGeneration generation,
            final AdapterViewManager.BindingMode mode,
            final Object stagedPrepared,
            final ItemPreparations<?, ?> preparations) {
        if (preparations != null) {
            final View prepared =
                    preparations.bindIfReady(position, width, height, convert, parent);
            if (prepared != null) return prepared;
            if (!generation.isCurrent()) return null;
        }
        final boolean hasStagedPrepared = mode == AdapterViewManager.BindingMode.PREPARED;
        if (mode != AdapterViewManager.BindingMode.LEGACY && mSectionAdapter != null) {
            return mSectionAdapter.bindSectionView(
                    position, convert, parent, hasStagedPrepared, stagedPrepared);
        }
        if (mode != AdapterViewManager.BindingMode.LEGACY && mStagedAdapter != null) {
            if (hasStagedPrepared) {
                mStagedAdapter.bindView(position, convert, parent, stagedPrepared);
            } else {
                mStagedAdapter.bindView(position, convert, parent);
            }
            return convert;
        }
        return Objects.requireNonNull(mAdapter.getView(position, convert, parent));
    }

    View rebindView(
            final ViewGroup parent, final View content, final int position, final Object payload) {
        if (payload == null) {
            if (mStagedAdapter != null) {
                mStagedAdapter.bindView(position, content, parent);
                return content;
            }
            if (mSectionAdapter != null && mSectionAdapter.supportsStagedBind(position)) {
                return mSectionAdapter.bindSectionView(position, content, parent, false, null);
            }
            return mAdapter.getView(position, content, parent);
        }
        return mIncrementalAdapter.getView(position, content, parent, payload);
    }

    boolean dispatchStagedAsyncPrepare(
            final PreparedRowJob job, final int position, final Executor executor) {
        if (mSectionAdapter != null) {
            final SectionAdapter.AsyncPreparation captured =
                    mSectionAdapter.captureAsyncPreparation(position);
            if (captured == null) {
                job.mStage = PreparedRowJob.STAGE_S0_DONE;
                return false;
            }
            return job.startAsyncPrepare(null, captured, position, executor);
        }
        if (mStagedAdapter != null) {
            return job.startAsyncPrepare(mStagedAdapter, null, position, executor);
        }
        job.mStage = PreparedRowJob.STAGE_S0_DONE;
        return false;
    }

    int findStableId(
            final long id, final int count, final AdapterViewManager.BindingGeneration generation) {
        return findStableId(mAdapter, mStableIdLookup, id, count, generation, null, 0);
    }

    /** A row lookup is valid only while the binding or section tree that supplied it is current. */
    abstract static class LookupGuard {
        abstract boolean isCurrent();
    }

    static int findStableId(
            final SectionAdapterEntry section,
            final long id,
            final int count,
            final LookupGuard generation,
            final SectionAdapterEntry live,
            final int revision) {
        final Adapter adapter = section.mAdapter;
        final StableIdLookup lookup =
                adapter instanceof StableIdLookup ? (StableIdLookup) adapter : null;
        return findStableId(adapter, lookup, id, count, generation, live, revision);
    }

    static boolean stillCurrent(
            final LookupGuard generation, final SectionAdapterEntry live, final int revision) {
        if (!generation.isCurrent()) return false;
        if (live == null) return true;
        if (live.lookupRevision() != revision) live.mParent.invalidateIndex();
        return generation.isCurrent();
    }

    private static int findStableId(
            final Adapter adapter,
            final StableIdLookup lookup,
            final long id,
            final int count,
            final LookupGuard generation,
            final SectionAdapterEntry live,
            final int revision) {
        if (lookup != null) {
            final int indexed = lookup.positionForStableId(id);
            if (!stillCurrent(generation, live, revision)) {
                return LayoutManager.INVALID_POSITION;
            }
            if (indexed == LayoutManager.INVALID_POSITION) return indexed;
            if (indexed >= 0 && indexed < count) {
                final long current = adapter.getItemId(indexed);
                if (!stillCurrent(generation, live, revision)) {
                    return LayoutManager.INVALID_POSITION;
                }
                if (current == id) return indexed;
            }
        }
        for (int position = 0; position < count; position++) {
            final long current = adapter.getItemId(position);
            if (!stillCurrent(generation, live, revision)) {
                return LayoutManager.INVALID_POSITION;
            }
            if (current == id) return position;
        }
        return LayoutManager.INVALID_POSITION;
    }
}
