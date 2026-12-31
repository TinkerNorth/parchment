// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.database.DataSetObserver;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.util.SparseArray;
import android.util.SparseBooleanArray;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.ListAdapter;
import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider;

/** Presents a sequence of platform adapters as one adapter. */
public final class SectionAdapter extends IncrementalAdapter
        implements StableIdLookup, FixedItemExtentProvider, ItemExtentProvider {
    /** Determines how child item IDs identify rows in the composite. */
    public enum StableIdMode {
        /** The composite reports that its IDs are unstable. */
        NONE,
        /** Children provide full-width stable IDs that are unique throughout the composite. */
        SHARED,
        /** Children provide signed 32-bit stable IDs within explicit persistent section keys. */
        ISOLATED
    }

    /** Determines which child adapters can receive each other's recycled rows. */
    public enum ViewTypeMode {
        /** Each installed section owns a separate set of row types. */
        ISOLATED,
        /** Equal local type numbers across sections must describe interchangeable views. */
        SHARED
    }

    /** Determines how rows in a collapsed keyed section are exposed by the composite adapter. */
    public enum CollapseMode {
        /** Hides every row in the section while collapsed. */
        HIDE_ALL,
        /** Keeps the section's first row (local position {@code 0}) visible as a header row. */
        KEEP_FIRST_ROW_HEADER
    }

    /** Returned for an unkeyed child or an adapter outside this composite's immediate sections. */
    public static final int NO_SECTION_KEY = -1;

    /**
     * Default upper bound on collapsed section keys written by {@link #saveExpandedState()} so
     * large section counts stay safely within Android's Binder parcel budget.
     */
    public static final int DEFAULT_MAX_SAVED_COLLAPSED_KEYS =
            SectionAdapterUpdates.DEFAULT_MAX_SAVED_COLLAPSED_KEYS;

    private final boolean[] mUsedTypes;
    private final StableIdMode mStableIdMode;
    private final SparseArray<SectionAdapterEntry> mKeyedSections = new SparseArray<>(0);
    private final Map<Adapter, SectionAdapterEntry> mNamedChildren = new IdentityHashMap<>(0);
    private final ViewTypeMode mViewTypeMode;
    private final List<SectionAdapterEntry> mSections = new ArrayList<>();
    private final Map<View, SectionAdapterEntry.Type> mBindings = new WeakHashMap<>();
    private int mObservers;
    private WeakReference<SectionAdapter> mOwner = new WeakReference<>(null);
    private boolean mNeedsFullRefresh;
    private boolean mIndexValid;
    private Topology mTopology = new Topology();
    private long mExtentGeneration;
    private long mIndexedCount;

    /**
     * Reserves the maximum number of active row types. In shared-ID mode, all sections must supply
     * stable IDs that are unique across the entire composite.
     *
     * @param viewTypeCapacity positive maximum number of distinct view types
     * @param sharedStableIds {@code true} for {@link StableIdMode#SHARED}, {@code false} for {@link
     *     StableIdMode#NONE}
     */
    public SectionAdapter(final int viewTypeCapacity, final boolean sharedStableIds) {
        this(
                viewTypeCapacity,
                sharedStableIds ? StableIdMode.SHARED : StableIdMode.NONE,
                ViewTypeMode.ISOLATED);
    }

    /**
     * Reserves a fixed number of row types. Isolated types require the sum of the installed child
     * type counts. Shared types require the largest child type count.
     *
     * @param viewTypeCapacity positive view-type capacity
     * @param stableIdMode policy mapping child item IDs into the composite
     * @param viewTypeMode policy governing view-type isolation or sharing across sections
     */
    public SectionAdapter(
            final int viewTypeCapacity,
            final StableIdMode stableIdMode,
            final ViewTypeMode viewTypeMode) {
        if (viewTypeCapacity < 1) throw new IllegalArgumentException("Empty view type capacity");
        mUsedTypes = new boolean[viewTypeCapacity];
        mStableIdMode = Objects.requireNonNull(stableIdMode);
        mViewTypeMode = Objects.requireNonNull(viewTypeMode);
    }

    /**
     * Returns the number of immediate child adapters, including empty children.
     *
     * @return immediate section count
     */
    public int getSectionCount() {
        return mSections.size();
    }

    /**
     * Returns the immediate child adapter at its current section index.
     *
     * @param index zero-based section index
     * @return immediate child adapter
     */
    public Adapter getSectionAdapter(final int index) {
        return mSections.get(index).mAdapter;
    }

    /**
     * Returns the persistent key for this immediate child, or {@link #NO_SECTION_KEY}.
     *
     * @param child immediate child adapter
     * @return persistent section key, or {@link #NO_SECTION_KEY}
     */
    public int getSectionKey(final Adapter child) {
        final SectionAdapterEntry section = mNamedChildren.get(child);
        return section == null ? NO_SECTION_KEY : section.mKey;
    }

    /**
     * Expands or collapses an installed keyed section and emits exact incremental range deltas.
     *
     * @param sectionKey persistent key of an installed section
     * @param expanded {@code true} to expand the section, {@code false} to collapse it
     * @throws IllegalArgumentException if {@code sectionKey} does not match an installed keyed
     *     section
     */
    @MainThread
    public void setSectionExpanded(final int sectionKey, final boolean expanded) {
        final SectionAdapterEntry section = requireKeyedSection(sectionKey);
        if (section.mExpanded == expanded) return;
        final int offset = offsetOf(section);
        final int previousVisible = section.liveVisibleCount();
        section.mExpanded = expanded;
        final int nextVisible = section.liveVisibleCount();
        if (nextVisible > previousVisible && liveRowCountBefore(null) > Integer.MAX_VALUE) {
            section.mExpanded = !expanded;
            throw new IllegalStateException("Too many combined rows");
        }
        section.mPreviousCount = nextVisible;
        invalidateIndex();
        emitVisibilityDelta(offset, previousVisible, nextVisible);
    }

    /**
     * Returns whether an installed keyed section is currently expanded. Sections default to
     * expanded ({@code true}).
     *
     * @param sectionKey persistent key of an installed section
     * @return {@code true} if expanded, {@code false} if collapsed
     * @throws IllegalArgumentException if {@code sectionKey} does not match an installed keyed
     *     section
     */
    public boolean isSectionExpanded(final int sectionKey) {
        return requireKeyedSection(sectionKey).mExpanded;
    }

    /**
     * Configures how an installed keyed section behaves while collapsed. Defaults to {@link
     * CollapseMode#HIDE_ALL}. If the section is already collapsed and the visible row count
     * changes, emits an exact range delta.
     *
     * @param sectionKey persistent key of an installed section
     * @param mode non-null collapse visibility mode
     * @throws IllegalArgumentException if {@code sectionKey} does not match an installed keyed
     *     section
     * @throws NullPointerException if {@code mode} is {@code null}
     */
    @MainThread
    public void setSectionCollapseMode(final int sectionKey, @NonNull final CollapseMode mode) {
        Objects.requireNonNull(mode, "mode");
        final SectionAdapterEntry section = requireKeyedSection(sectionKey);
        if (section.mCollapseMode == mode) return;
        final CollapseMode previousMode = section.mCollapseMode;
        final int offset = offsetOf(section);
        final int previousVisible = section.liveVisibleCount();
        section.mCollapseMode = mode;
        final int nextVisible = section.liveVisibleCount();
        if (nextVisible > previousVisible && liveRowCountBefore(null) > Integer.MAX_VALUE) {
            section.mCollapseMode = previousMode;
            throw new IllegalStateException("Too many combined rows");
        }
        section.mPreviousCount = nextVisible;
        invalidateIndex();
        emitVisibilityDelta(offset, previousVisible, nextVisible);
    }

    /**
     * Returns the configured collapse mode for an installed keyed section.
     *
     * @param sectionKey persistent key of an installed section
     * @return active {@link CollapseMode}
     * @throws IllegalArgumentException if {@code sectionKey} does not match an installed keyed
     *     section
     */
    @NonNull
    public CollapseMode getSectionCollapseMode(final int sectionKey) {
        return requireKeyedSection(sectionKey).mCollapseMode;
    }

    /**
     * Saves up to {@link #DEFAULT_MAX_SAVED_COLLAPSED_KEYS} currently collapsed keyed sections into
     * a {@link Bundle} for state restoration across configuration changes.
     *
     * @return newly created {@link Bundle} encoding collapsed section keys
     */
    @NonNull
    public Bundle saveExpandedState() {
        return saveExpandedState(DEFAULT_MAX_SAVED_COLLAPSED_KEYS);
    }

    /**
     * Saves up to {@code maxSavedKeys} currently collapsed keyed sections into a {@link Bundle} for
     * state restoration across configuration changes, bounding parcel size against Binder limits.
     *
     * @param maxSavedKeys nonnegative maximum number of collapsed section keys to encode
     * @return newly created {@link Bundle} encoding collapsed section keys
     * @throws IllegalArgumentException if {@code maxSavedKeys < 0}
     */
    @NonNull
    public Bundle saveExpandedState(final int maxSavedKeys) {
        return SectionAdapterUpdates.saveCollapsedKeys(mSections, maxSavedKeys);
    }

    /**
     * Restores expanded and collapsed states for matching installed keyed sections from a bundle
     * previously returned by {@link #saveExpandedState()}.
     *
     * @param state saved state bundle, or {@code null} for a no-op
     */
    @MainThread
    public void restoreExpandedState(@Nullable final Bundle state) {
        final SparseBooleanArray collapsed = SectionAdapterUpdates.decodeCollapsedKeys(state);
        if (collapsed == null) return;
        for (int index = 0; index < mSections.size(); index++) {
            final SectionAdapterEntry section = mSections.get(index);
            if (section.mKey == NO_SECTION_KEY) continue;
            final boolean shouldBeExpanded = !collapsed.get(section.mKey, false);
            if (section.mExpanded != shouldBeExpanded) {
                setSectionExpanded(section.mKey, shouldBeExpanded);
            }
        }
    }

    private SectionAdapterEntry requireKeyedSection(final int sectionKey) {
        final SectionAdapterEntry section = mKeyedSections.get(sectionKey);
        if (section == null) {
            throw new IllegalArgumentException("Section key is not installed: " + sectionKey);
        }
        return section;
    }

    private void emitVisibilityDelta(
            final int offset, final int previousVisible, final int nextVisible) {
        if (nextVisible == previousVisible) return;
        if (nextVisible < previousVisible) {
            notifyItemRangeRemoved(offset + nextVisible, previousVisible - nextVisible);
        } else {
            notifyItemRangeInserted(offset + previousVisible, nextVisible - previousVisible);
        }
    }

    /**
     * Installs an unkeyed section in NONE or SHARED stable-ID mode.
     *
     * @param index insertion index among immediate sections
     * @param adapter child adapter to insert
     */
    @MainThread
    public void insertSection(final int index, final Adapter adapter) {
        if (mStableIdMode == StableIdMode.ISOLATED)
            throw new IllegalArgumentException("Isolated IDs require a section key");
        installSection(index, adapter, NO_SECTION_KEY);
    }

    /**
     * Installs a named section in any stable-ID mode. Keep the nonnegative key unique across
     * installed sections and stable for this logical section across removal and recreation.
     *
     * @param index insertion index among immediate sections
     * @param adapter child adapter to insert
     * @param sectionKey nonnegative persistent key unique across installed sections
     */
    @MainThread
    public void insertSection(final int index, final Adapter adapter, final int sectionKey) {
        if (sectionKey < 0) throw new IllegalArgumentException("Negative section key");
        if (mKeyedSections.get(sectionKey) != null)
            throw new IllegalArgumentException("Duplicate section key");
        installSection(index, adapter, sectionKey);
    }

    private void installSection(final int index, final Adapter adapter, final int sectionKey) {
        if (index < 0 || index > mSections.size()) throw new IndexOutOfBoundsException();
        final SectionAdapter root = root();
        final Topology topology = root.mTopology;
        final Set<Adapter> installed = Collections.newSetFromMap(new IdentityHashMap<>());
        addTree(root, installed);
        if (!addTree(adapter, installed))
            throw new IllegalArgumentException("Repeated section or cycle");
        if (adapter instanceof SectionAdapter && ((SectionAdapter) adapter).mOwner.get() != null) {
            throw new IllegalArgumentException("Nested composite already has a parent");
        }
        final long total = root.rowCountBefore(null) + rowCount(adapter);
        if (total > Integer.MAX_VALUE) throw new IllegalArgumentException("Too many combined rows");
        if (hasStableIds() && !adapter.hasStableIds()) {
            throw new IllegalArgumentException("Stable IDs require a stable adapter");
        }
        final int typeCount = adapter.getViewTypeCount();
        if (!topology.isCurrent())
            throw new IllegalStateException("Section tree changed during installation");
        final SectionAdapterEntry section =
                new SectionAdapterEntry(this, adapter, allocateTypes(typeCount), sectionKey);
        mSections.add(index, section);
        if (sectionKey != NO_SECTION_KEY) {
            mKeyedSections.put(sectionKey, section);
            mNamedChildren.put(adapter, section);
        }
        if (adapter instanceof SectionAdapter) {
            ((SectionAdapter) adapter).mOwner = new WeakReference<>(this);
        }
        invalidateIndex();
        if (mObservers > 0) section.observe();
        notifyItemRangeInserted(offsetOf(section), adapter.getCount());
    }

    /**
     * Removes the immediate section adapter at {@code index} and notifies observers.
     *
     * @param index zero-based section index to remove
     */
    @MainThread
    public void removeSection(final int index) {
        final SectionAdapterEntry section = mSections.get(index);
        final long previousTotal = rowCountBefore(null);
        final long start = rowCountBefore(section);
        final long count = section.liveVisibleRowCount();
        if (mObservers > 0) section.mAdapter.unregisterDataSetObserver(section);
        mSections.remove(index);
        if (section.mKey != NO_SECTION_KEY) {
            mKeyedSections.remove(section.mKey);
            mNamedChildren.remove(section.mAdapter);
        }
        invalidateIndex();
        if (section.mAdapter instanceof SectionAdapter) {
            ((SectionAdapter) section.mAdapter).mOwner.clear();
        }
        if (mViewTypeMode == ViewTypeMode.ISOLATED) {
            for (final SectionAdapterEntry.Type type : section.mTypes) {
                mUsedTypes[type.mIndex] = false;
            }
        }
        if (previousTotal > Integer.MAX_VALUE || mNeedsFullRefresh) {
            mNeedsFullRefresh = previousTotal - count > Integer.MAX_VALUE;
            if (!mNeedsFullRefresh) notifyDataSetChanged();
        } else {
            notifyItemRangeRemoved((int) start, (int) count);
        }
    }

    private SectionAdapter root() {
        SectionAdapter current = this;
        SectionAdapter owner = mOwner.get();
        while (owner != null) {
            current = owner;
            owner = current.mOwner.get();
        }
        return current;
    }

    private static boolean addTree(final Adapter adapter, final Set<Adapter> installed) {
        if (!installed.add(adapter)) return false;
        if (adapter instanceof SectionAdapter) {
            final SectionAdapter composite = (SectionAdapter) adapter;
            for (final SectionAdapterEntry section : composite.mSections) {
                if (!addTree(section.mAdapter, installed)) return false;
            }
        }
        return true;
    }

    private SectionAdapterEntry.Type[] allocateTypes(final int count) {
        if (count < 1 || count > mUsedTypes.length)
            throw new IllegalArgumentException("Insufficient view type capacity");
        if (mViewTypeMode == ViewTypeMode.SHARED) return sharedTypes(count);
        return allocateIsolatedTypes(count);
    }

    private static SectionAdapterEntry.Type[] sharedTypes(final int count) {
        final SectionAdapterEntry.Type[] types = new SectionAdapterEntry.Type[count];
        for (int index = 0; index < count; index++) {
            types[index] = new SectionAdapterEntry.Type(index);
        }
        return types;
    }

    private SectionAdapterEntry.Type[] allocateIsolatedTypes(final int count) {
        final SectionAdapterEntry.Type[] types = new SectionAdapterEntry.Type[count];
        int found = 0;
        for (int index = 0; index < mUsedTypes.length && found < count; index++) {
            if (!mUsedTypes[index]) types[found++] = new SectionAdapterEntry.Type(index);
        }
        if (found < count) throw new IllegalArgumentException("Insufficient view type capacity");
        for (final SectionAdapterEntry.Type type : types) mUsedTypes[type.mIndex] = true;
        return types;
    }

    @Override
    public void registerDataSetObserver(final DataSetObserver observer) {
        if (mObservers == 0) prepareObservation();
        super.registerDataSetObserver(observer);
        mObservers++;
        if (mObservers == 1) {
            for (final SectionAdapterEntry section : mSections) section.observe();
        }
    }

    private void prepareObservation() {
        long start = 0;
        for (final SectionAdapterEntry section : mSections) {
            section.mStart = start;
            section.mPreviousCount = section.liveVisibleCount();
            start += section.mPreviousCount;
        }
        mIndexedCount = checkedOffset(start);
        mIndexValid = true;
    }

    @Override
    public void unregisterDataSetObserver(final DataSetObserver observer) {
        super.unregisterDataSetObserver(observer);
        mObservers--;
        if (mObservers == 0) {
            invalidateIndex();
            for (final SectionAdapterEntry section : mSections) {
                section.mAdapter.unregisterDataSetObserver(section);
            }
        }
    }

    @Override
    public int getCount() {
        return offsetOf(null);
    }

    @Override
    int countForUpdate() {
        refreshObservedCounts();
        return getCount();
    }

    @Override
    public void notifyDataSetChanged() {
        refreshObservedCounts();
        super.notifyDataSetChanged();
    }

    @Override
    public void notifyDataSetInvalidated() {
        refreshObservedCounts();
        super.notifyDataSetInvalidated();
    }

    private void refreshObservedCounts() {
        if (mObservers == 0) return;
        invalidateIndex();
        for (final SectionAdapterEntry section : mSections) {
            if (section.mAdapter instanceof SectionAdapter) {
                ((SectionAdapter) section.mAdapter).refreshObservedCounts();
            }
            section.mPreviousCount = section.liveVisibleCount();
        }
    }

    int offsetOf(final SectionAdapterEntry target) {
        final long offset = rowCountBefore(target);
        return checkedOffset(offset);
    }

    private static int checkedOffset(final long offset) {
        if (offset > Integer.MAX_VALUE) throw new IllegalStateException("Too many combined rows");
        return (int) offset;
    }

    static long rowCount(final Adapter adapter) {
        if (adapter instanceof SectionAdapter) {
            return ((SectionAdapter) adapter).rowCountBefore(null);
        }
        return adapter.getCount();
    }

    private long rowCountBefore(final SectionAdapterEntry target) {
        if (mObservers == 0) return liveRowCountBefore(target);
        return indexedRowCountBefore(target);
    }

    private long liveRowCountBefore(final SectionAdapterEntry target) {
        for (int attempt = 0; attempt < 2; attempt++) {
            final Topology topology = mTopology;
            long offset = 0;
            for (int i = 0; i < mSections.size(); i++) {
                final SectionAdapterEntry section = mSections.get(i);
                if (section == target) break;
                offset += section.liveVisibleRowCount();
                if (!topology.isCurrent()) break;
            }
            if (topology.isCurrent()) return offset;
        }
        throw new IllegalStateException("Section tree changed repeatedly during counting");
    }

    private long indexedRowCountBefore(final SectionAdapterEntry target) {
        if (!mIndexValid) rebuildIndex();
        if (target == null) return mIndexedCount;
        return target.mStart;
    }

    private void rebuildIndex() {
        long start = 0;
        for (final SectionAdapterEntry section : mSections) {
            section.mStart = start;
            start += section.observedCount();
        }
        mIndexedCount = start;
        mIndexValid = true;
    }

    void invalidateIndex() {
        mTopology.mCurrent = false;
        mTopology = new Topology();
        mExtentGeneration++;
        mIndexValid = false;
        final SectionAdapter owner = mOwner.get();
        if (owner != null) owner.invalidateIndex();
    }

    boolean needsFullRefresh() {
        return mNeedsFullRefresh;
    }

    boolean consumePendingRefresh() {
        if (rowCountBefore(null) > Integer.MAX_VALUE) {
            mNeedsFullRefresh = true;
            throw new IllegalStateException("Too many combined rows");
        }
        final boolean refresh = mNeedsFullRefresh;
        mNeedsFullRefresh = false;
        return refresh;
    }

    ViewTypeMode viewTypeMode() {
        return mViewTypeMode;
    }

    static int prependedStart(final AdapterUpdate update) {
        return SectionAdapterUpdates.prependedStart(update);
    }

    static int sectionPrependedCount(final AdapterUpdate update) {
        return SectionAdapterUpdates.sectionPrependedCount(update);
    }

    SectionAdapterEntry sectionAt(final int position) {
        final SectionAdapterEntry section = findSection(position);
        if (section == null) throw new IndexOutOfBoundsException();
        return section;
    }

    SectionAdapterEntry findSection(final int position) {
        if (position < 0) return null;
        if (mObservers == 0) return liveSectionAt(position);
        return indexedSectionAt(position);
    }

    private SectionAdapterEntry liveSectionAt(final int position) {
        final Topology topology = mTopology;
        long start = 0;
        for (int index = 0; index < mSections.size(); index++) {
            final SectionAdapterEntry section = mSections.get(index);
            final int count = section.liveVisibleCount();
            if (!topology.mCurrent) return null;
            final long end = start + count;
            if (position < end) {
                section.mStart = start;
                return section;
            }
            start = end;
        }
        return null;
    }

    boolean isCollapsedHeaderAt(final int position) {
        if (position < 0) return false;
        final SectionAdapterEntry section = findSection(position);
        return section != null
                && !section.mExpanded
                && section.mCollapseMode == CollapseMode.KEEP_FIRST_ROW_HEADER
                && section.localPosition(position) == 0;
    }

    private SectionAdapterEntry indexedSectionAt(final int position) {
        final long total = indexedRowCountBefore(null);
        if (position >= total) return null;
        int low = 0;
        int high = mSections.size();
        while (low < high) {
            final int middle = (low + high) >>> 1;
            final SectionAdapterEntry section = mSections.get(middle);
            if (section.mStart <= position) low = middle + 1;
            else high = middle;
        }
        return mSections.get(low - 1);
    }

    static int fixedExtentOf(
            final Adapter adapter, final ViewGroup viewport, final boolean vertical) {
        if (!(adapter instanceof FixedItemExtentProvider)) return 0;
        return ((FixedItemExtentProvider) adapter).getFixedItemExtent(viewport, vertical);
    }

    static int itemExtentOf(
            final Adapter adapter,
            final int local,
            final ViewGroup viewport,
            final boolean vertical) {
        if (adapter instanceof ItemExtentProvider) {
            final int extent =
                    ((ItemExtentProvider) adapter).getItemExtent(local, viewport, vertical);
            if (extent > 0) return extent;
        }
        return fixedExtentOf(adapter, viewport, vertical);
    }

    static long extentGenerationOf(
            final Adapter adapter, final ViewGroup viewport, final boolean vertical) {
        if (!(adapter instanceof ItemExtentProvider)) return 0L;
        final ItemExtentProvider child = (ItemExtentProvider) adapter;
        return viewport == null
                ? child.getItemExtentGeneration()
                : child.getItemExtentGeneration(viewport, vertical);
    }

    static long extentPrefixOf(
            final Adapter adapter,
            final int end,
            final ViewGroup viewport,
            final boolean vertical,
            final Topology topology) {
        if (adapter instanceof ItemExtentProvider) {
            final long prefix =
                    ((ItemExtentProvider) adapter).getItemExtentPrefix(end, viewport, vertical);
            if (!topology.isCurrent() || prefix >= 0) return prefix;
        }
        final int fixed = fixedExtentOf(adapter, viewport, vertical);
        return fixed > 0 ? (long) end * fixed : -1L;
    }

    @Override
    public int getFixedItemExtent(final ViewGroup viewport, final boolean vertical) {
        final Topology topology = mTopology;
        int common = 0;
        for (int index = 0; index < mSections.size(); index++) {
            final SectionAdapterEntry section = mSections.get(index);
            final int count = section.liveVisibleCount();
            if (!topology.mCurrent) return 0;
            if (count == 0) continue;
            final int extent = section.fixedExtent(viewport, vertical);
            if (!topology.mCurrent || extent <= 0 || (common > 0 && extent != common)) return 0;
            common = extent;
        }
        return common;
    }

    @Override
    public int getItemExtent(final int position, final ViewGroup viewport, final boolean vertical) {
        final Topology topology = mTopology;
        final SectionAdapterEntry section = findSection(position);
        if (section == null) return 0;
        final int local = section.localPosition(position);
        final int extent = section.itemExtent(local, viewport, vertical);
        return topology.mCurrent ? Math.max(0, extent) : 0;
    }

    @Override
    public long getItemExtentPrefix(
            final int exclusiveEnd, final ViewGroup viewport, final boolean vertical) {
        if (exclusiveEnd < 0) return -1;
        final Topology topology = mTopology;
        int remaining = exclusiveEnd;
        long total = 0;
        for (int index = 0; remaining > 0 && index < mSections.size(); index++) {
            final SectionAdapterEntry section = mSections.get(index);
            final int count = section.liveVisibleCount();
            if (!topology.isCurrent()) return -1;
            final int included = Math.min(count, remaining);
            if (included == 0) continue;
            final long size = section.extentPrefix(included, viewport, vertical, topology);
            if (!topology.isCurrent()
                    || size < included
                    || size > (long) included * Integer.MAX_VALUE) return -1;
            remaining -= included;
            total += size;
        }
        return remaining == 0 ? total : -1;
    }

    @Override
    public long getItemExtentGeneration() {
        return extentGeneration(null, false);
    }

    @Override
    public long getItemExtentGeneration(final ViewGroup viewport, final boolean vertical) {
        return extentGeneration(viewport, vertical);
    }

    private long extentGeneration(final ViewGroup viewport, final boolean vertical) {
        final Topology topology = mTopology;
        for (int index = 0; index < mSections.size(); index++) {
            final SectionAdapterEntry section = mSections.get(index);
            if (section.refreshExtentGeneration(viewport, vertical, topology)) mExtentGeneration++;
            if (!topology.mCurrent) break;
        }
        return mExtentGeneration;
    }

    SectionPreparations.Input<?, ?> preparationInput(
            final int position, final int width, final int height) {
        return SectionAdapterStaging.preparationInput(this, position, width, height, mTopology);
    }

    static final class Topology extends AdapterBindingStrategy.LookupGuard {
        private volatile boolean mCurrent = true;

        @Override
        boolean isCurrent() {
            return mCurrent;
        }
    }

    View bindPrepared(
            final int position,
            final View view,
            final ViewGroup parent,
            final SectionPreparations.Input<?, ?> input,
            final SectionPreparations.Result<?> result,
            final CancellationSignal cancellation) {
        return SectionAdapterStaging.bindPrepared(
                this,
                mBindings,
                mViewTypeMode,
                position,
                view,
                parent,
                input,
                result,
                cancellation);
    }

    boolean supportsItemContentPreparation(final int position) {
        final SectionAdapterEntry section = findSection(position);
        if (section == null) return false;
        final int local = section.localPosition(position);
        if (section.mAdapter instanceof SectionAdapter) {
            return ((SectionAdapter) section.mAdapter).supportsItemContentPreparation(local);
        }
        return section.mAdapter instanceof ItemContentAdapter;
    }

    boolean supportsStagedViewCreation(final int position) {
        final SectionAdapterEntry section = findSection(position);
        if (section == null) return false;
        final int local = section.localPosition(position);
        if (section.mAdapter instanceof SectionAdapter) {
            return ((SectionAdapter) section.mAdapter).supportsStagedViewCreation(local);
        }
        return section.mAdapter instanceof TypedViewFactory;
    }

    boolean supportsStagedBind(final int position) {
        final SectionAdapterEntry section = findSection(position);
        if (section == null) return false;
        final int local = section.localPosition(position);
        if (section.mAdapter instanceof SectionAdapter) {
            return ((SectionAdapter) section.mAdapter).supportsStagedBind(local);
        }
        return section.mAdapter instanceof StagedAdapter;
    }

    View createSectionView(final Context context, final ViewGroup parent, final int position) {
        return SectionAdapterStaging.createSectionView(
                this, mBindings, context, parent, position, mTopology);
    }

    View bindSectionView(
            final int position,
            final View convert,
            final ViewGroup parent,
            final boolean hasPrepared,
            final Object prepared) {
        return SectionAdapterStaging.bindSectionView(
                this, mBindings, mViewTypeMode, position, convert, parent, hasPrepared, prepared);
    }

    boolean supportsAsyncPreparation(final int position) {
        final SectionAdapterEntry section = findSection(position);
        if (section == null) return false;
        final int local = section.localPosition(position);
        if (section.mAdapter instanceof SectionAdapter) {
            return ((SectionAdapter) section.mAdapter).supportsAsyncPreparation(local);
        }
        if (section.mAdapter instanceof ItemContentAdapter) {
            return false;
        }
        return section.mAdapter instanceof StagedAdapter
                && ((StagedAdapter) section.mAdapter).supportsAsyncPreparation();
    }

    AsyncPreparation captureAsyncPreparation(final int position) {
        return SectionAdapterStaging.captureAsyncPreparation(this, position, mTopology);
    }

    static final class AsyncPreparation {
        private final Topology mTopology;
        private final StagedAdapter mAdapter;
        private final int mLocalPosition;

        AsyncPreparation(
                final Topology topology, final StagedAdapter adapter, final int localPosition) {
            mTopology = topology;
            mAdapter = adapter;
            mLocalPosition = localPosition;
        }

        boolean isCurrent() {
            return mTopology.isCurrent();
        }

        Object prepare() {
            return mAdapter.prepareItem(mLocalPosition);
        }
    }

    @Override
    public Object getItem(final int position) {
        final SectionAdapterEntry section = sectionAt(position);
        return section.mAdapter.getItem(section.localPosition(position));
    }

    @Override
    public long getItemId(final int position) {
        final SectionAdapterEntry section = sectionAt(position);
        final long childId = section.mAdapter.getItemId(section.localPosition(position));
        if (mStableIdMode != StableIdMode.ISOLATED) return childId;
        if ((int) childId != childId)
            throw new IllegalArgumentException("Isolated child IDs must fit in a signed int");
        return ((long) section.mKey << Integer.SIZE) | (childId & 0xffffffffL);
    }

    @Override
    public boolean hasStableIds() {
        return mStableIdMode != StableIdMode.NONE;
    }

    @Override
    public int positionForStableId(final long id) {
        if (mStableIdMode == StableIdMode.NONE) return LayoutManager.INVALID_POSITION;
        if (mStableIdMode == StableIdMode.ISOLATED) return isolatedPosition(id);
        return sharedPosition(id);
    }

    private int isolatedPosition(final long id) {
        final int key = (int) (id >>> Integer.SIZE);
        final SectionAdapterEntry section = mKeyedSections.get(key);
        if (section == null) return LayoutManager.INVALID_POSITION;
        return positionInSection(section, (int) id);
    }

    private int sharedPosition(final long id) {
        final Topology topology = mTopology;
        final int indexed = searchSections(id, true, topology);
        if (indexed != LayoutManager.INVALID_POSITION || !topology.isCurrent()) return indexed;
        return searchSections(id, false, topology);
    }

    private int searchSections(final long id, final boolean indexed, final Topology topology) {
        for (int i = 0; i < mSections.size(); i++) {
            final SectionAdapterEntry section = mSections.get(i);
            if ((section.mAdapter instanceof StableIdLookup) != indexed) continue;
            final int position = positionInSection(section, id);
            if (position != LayoutManager.INVALID_POSITION || !topology.isCurrent())
                return position;
        }
        return LayoutManager.INVALID_POSITION;
    }

    private int positionInSection(final SectionAdapterEntry section, final long childId) {
        final Topology topology = mTopology;
        final SectionAdapterEntry live = mObservers == 0 ? section : null;
        final int revision = live == null ? 0 : live.lookupRevision();
        if (!topology.isCurrent()) return LayoutManager.INVALID_POSITION;
        final int visibleCount = section.liveVisibleCount();
        if (!AdapterBindingStrategy.stillCurrent(topology, live, revision) || visibleCount <= 0) {
            return LayoutManager.INVALID_POSITION;
        }
        final int local =
                AdapterBindingStrategy.findStableId(
                        section, childId, visibleCount, topology, live, revision);
        if (local == LayoutManager.INVALID_POSITION) return local;
        final long offset = rowCountBefore(section);
        return AdapterBindingStrategy.stillCurrent(topology, live, revision)
                ? checkedOffset(offset + local)
                : LayoutManager.INVALID_POSITION;
    }

    @Override
    public int getViewTypeCount() {
        return mUsedTypes.length;
    }

    @Override
    public int getItemViewType(final int position) {
        final SectionAdapterEntry section = sectionAt(position);
        final int local = section.localPosition(position);
        final int type = section.mAdapter.getItemViewType(local);
        return type < 0 ? type : section.mTypes[type].mIndex;
    }

    @Override
    public boolean areAllItemsEnabled() {
        for (final SectionAdapterEntry section : mSections) {
            final Adapter adapter = section.mAdapter;
            if (!(adapter instanceof ListAdapter)) continue;
            final ListAdapter listAdapter = (ListAdapter) adapter;
            if (section.mExpanded) {
                if (!listAdapter.areAllItemsEnabled()) return false;
            } else {
                final int visible = section.liveVisibleCount();
                if (visible > 0 && !listAdapter.isEnabled(0)) return false;
            }
        }
        return true;
    }

    @Override
    public boolean isEnabled(final int position) {
        final SectionAdapterEntry section = sectionAt(position);
        final Adapter adapter = section.mAdapter;
        if (!(adapter instanceof ListAdapter)) return true;
        return ((ListAdapter) adapter).isEnabled(section.localPosition(position));
    }

    @Override
    public View getView(final int position, final View view, final ViewGroup parent) {
        return getView(position, view, parent, null);
    }

    @Override
    public View getView(
            final int position, final View view, final ViewGroup parent, final Object payload) {
        return SectionAdapterStaging.getView(
                this, mBindings, mViewTypeMode, position, view, parent, payload);
    }

    void registerWarmedDonor(final View view, final int viewType) {
        SectionAdapterStaging.registerWarmedDonor(
                mSections, mBindings, mViewTypeMode, mUsedTypes.length, view, viewType);
    }
}
