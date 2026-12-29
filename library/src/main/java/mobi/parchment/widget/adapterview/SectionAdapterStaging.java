// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.os.CancellationSignal;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Staged view creation, binding, async item-content preparation, and warmed-donor tracking helpers
 * for {@link SectionAdapter}.
 */
final class SectionAdapterStaging {
    private SectionAdapterStaging() {}

    static SectionPreparations.Input<?, ?> preparationInput(
            final SectionAdapter owner,
            final int position,
            final int width,
            final int height,
            final SectionAdapter.Topology topology) {
        final SectionAdapterEntry section = owner.findSection(position);
        if (section == null) return null;
        final int local = section.localPosition(position);
        final Adapter adapter = section.mAdapter;
        final SectionPreparations.Input<?, ?> input;
        if (adapter instanceof SectionAdapter) {
            input = preparationInput((SectionAdapter) adapter, local, width, height, topology);
        } else if (adapter instanceof ItemContentAdapter) {
            input =
                    SectionPreparations.Input.capture(
                            topology,
                            section,
                            (ItemContentAdapter<?, ?>) adapter,
                            local,
                            width,
                            height);
        } else {
            return null;
        }
        return topology.isCurrent() ? input : null;
    }

    static View bindPrepared(
            final SectionAdapter owner,
            final Map<View, SectionAdapterEntry.Type> bindings,
            final SectionAdapter.ViewTypeMode viewTypeMode,
            final int position,
            final View view,
            final ViewGroup parent,
            final SectionPreparations.Input<?, ?> input,
            final SectionPreparations.Result<?> result,
            final CancellationSignal cancellation) {
        final SectionAdapterEntry section = owner.findSection(position);
        if (section == null) return null;
        final int local = section.localPosition(position);
        final SectionAdapterEntry.Type type = section.typeAt(local);
        final View recycled = recycledFor(viewTypeMode, type, view, bindings.get(view));
        if (cancellation.isCanceled() || !input.isCurrent()) return null;
        final View bound;
        if (section.mAdapter instanceof SectionAdapter) {
            bound =
                    ((SectionAdapter) section.mAdapter)
                            .bindPrepared(local, recycled, parent, input, result, cancellation);
        } else if (input.belongsTo(section, local)) {
            bound = result.bind(local, recycled, parent);
        } else {
            return null;
        }
        if (bound != null) bindings.put(bound, type);
        return bound;
    }

    static View createSectionView(
            final SectionAdapter owner,
            final Map<View, SectionAdapterEntry.Type> bindings,
            final Context context,
            final ViewGroup parent,
            final int position,
            final SectionAdapter.Topology topology) {
        final SectionAdapterEntry section = owner.findSection(position);
        if (section == null || !topology.isCurrent()) return null;
        final int local = section.localPosition(position);
        final int localType = section.mAdapter.getItemViewType(local);
        if (localType < 0 || !topology.isCurrent()) return null;
        final SectionAdapterEntry.Type type = section.mTypes[localType];
        final View created;
        if (section.mAdapter instanceof SectionAdapter) {
            created = ((SectionAdapter) section.mAdapter).createSectionView(context, parent, local);
        } else if (section.mAdapter instanceof TypedViewFactory) {
            created =
                    Objects.requireNonNull(
                            ((TypedViewFactory) section.mAdapter)
                                    .createView(context, parent, localType));
        } else {
            return null;
        }
        if (created != null && topology.isCurrent()) {
            bindings.put(created, type);
        }
        return created;
    }

    static View bindSectionView(
            final SectionAdapter owner,
            final Map<View, SectionAdapterEntry.Type> bindings,
            final SectionAdapter.ViewTypeMode viewTypeMode,
            final int position,
            final View convert,
            final ViewGroup parent,
            final boolean hasPrepared,
            final Object prepared) {
        final SectionAdapterEntry section = owner.sectionAt(position);
        final int local = section.localPosition(position);
        final SectionAdapterEntry.Type type = section.typeAt(local);
        final SectionAdapterEntry.Type previous = bindings.get(convert);
        final View recycled = recycledFor(viewTypeMode, type, convert, previous);
        final Adapter adapter = section.mAdapter;
        final View bound;
        if (adapter instanceof SectionAdapter) {
            bound =
                    ((SectionAdapter) adapter)
                            .bindSectionView(local, recycled, parent, hasPrepared, prepared);
        } else if (adapter instanceof StagedAdapter) {
            final StagedAdapter staged = (StagedAdapter) adapter;
            final View target;
            final boolean createdFresh;
            if (recycled != null) {
                target = recycled;
                createdFresh = false;
            } else {
                final int localType = adapter.getItemViewType(local);
                target =
                        Objects.requireNonNull(
                                staged.createView(parent.getContext(), parent, localType));
                createdFresh = true;
            }
            try {
                if (hasPrepared) {
                    staged.bindView(local, target, parent, prepared);
                } else {
                    staged.bindView(local, target, parent);
                }
            } catch (final RuntimeException | Error failure) {
                if (createdFresh) {
                    SharedRowPool.release(target);
                }
                throw failure;
            }
            bound = target;
        } else {
            bound = Objects.requireNonNull(adapter.getView(local, recycled, parent));
        }
        bindings.put(bound, type);
        return bound;
    }

    static SectionAdapter.AsyncPreparation captureAsyncPreparation(
            final SectionAdapter owner,
            final int position,
            final SectionAdapter.Topology topology) {
        final SectionAdapterEntry section = owner.findSection(position);
        if (section == null || !topology.isCurrent()) return null;
        final int local = section.localPosition(position);
        final Adapter adapter = section.mAdapter;
        if (adapter instanceof SectionAdapter) {
            return captureAsyncPreparation((SectionAdapter) adapter, local, topology);
        }
        if (adapter instanceof ItemContentAdapter || !(adapter instanceof StagedAdapter)) {
            return null;
        }
        final StagedAdapter staged = (StagedAdapter) adapter;
        if (!staged.supportsAsyncPreparation() || !topology.isCurrent()) {
            return null;
        }
        return new SectionAdapter.AsyncPreparation(topology, staged, local);
    }

    static View getView(
            final SectionAdapter owner,
            final Map<View, SectionAdapterEntry.Type> bindings,
            final SectionAdapter.ViewTypeMode viewTypeMode,
            final int position,
            final View view,
            final ViewGroup parent,
            final Object payload) {
        final SectionAdapterEntry section = owner.sectionAt(position);
        final int local = section.localPosition(position);
        final SectionAdapterEntry.Type type = section.typeAt(local);
        final SectionAdapterEntry.Type previous = bindings.get(view);
        final View recycled = recycledFor(viewTypeMode, type, view, previous);
        final Adapter adapter = section.mAdapter;
        final View bound;
        if (payload != null
                && type != null
                && type == previous
                && adapter instanceof IncrementalAdapter) {
            bound = ((IncrementalAdapter) adapter).getView(local, recycled, parent, payload);
        } else {
            bound = adapter.getView(local, recycled, parent);
        }
        bindings.put(bound, type);
        return bound;
    }

    static void registerWarmedDonor(
            final List<SectionAdapterEntry> sections,
            final Map<View, SectionAdapterEntry.Type> bindings,
            final SectionAdapter.ViewTypeMode viewTypeMode,
            final int capacity,
            final View view,
            final int viewType) {
        if (view == null || viewType < 0 || viewType >= capacity) return;
        if (viewTypeMode == SectionAdapter.ViewTypeMode.SHARED) {
            bindings.put(view, new SectionAdapterEntry.Type(viewType, null));
            for (int index = 0; index < sections.size(); index++) {
                final Adapter child = sections.get(index).mAdapter;
                if (child instanceof SectionAdapter
                        && ((SectionAdapter) child).viewTypeMode()
                                == SectionAdapter.ViewTypeMode.SHARED) {
                    ((SectionAdapter) child).registerWarmedDonor(view, viewType);
                }
            }
            return;
        }
        for (int index = 0; index < sections.size(); index++) {
            final SectionAdapterEntry section = sections.get(index);
            for (int local = 0; local < section.mTypes.length; local++) {
                final SectionAdapterEntry.Type ownerType = section.mTypes[local];
                if (ownerType.mIndex == viewType) {
                    bindings.put(view, new SectionAdapterEntry.Type(viewType, ownerType));
                    if (section.mAdapter instanceof SectionAdapter) {
                        ((SectionAdapter) section.mAdapter).registerWarmedDonor(view, local);
                    }
                    return;
                }
            }
        }
    }

    static View recycledFor(
            final SectionAdapter.ViewTypeMode viewTypeMode,
            final SectionAdapterEntry.Type type,
            final View view,
            final SectionAdapterEntry.Type previous) {
        if (type == null || previous == null) return null;
        if (type == previous || previous.mWarmedTarget == type) return view;
        final boolean shared =
                viewTypeMode == SectionAdapter.ViewTypeMode.SHARED
                        && type.mIndex == previous.mIndex;
        return shared ? view : null;
    }
}
