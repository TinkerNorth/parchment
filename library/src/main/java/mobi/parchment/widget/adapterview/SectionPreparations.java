// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.os.CancellationSignal;
import android.view.View;
import android.view.ViewGroup;
import java.util.concurrent.Executor;

final class SectionPreparations
        implements ItemPreparations.Source<
                SectionPreparations.Input<?, ?>, SectionPreparations.Result<?>> {
    private final SectionAdapter mSections;

    SectionPreparations(final SectionAdapter sections) {
        mSections = sections;
    }

    @Override
    public Input<?, ?> key(final int position, final int width, final int height) {
        return mSections.preparationInput(position, width, height);
    }

    @Override
    public Object lane(final Input<?, ?> input) {
        return input.mSection;
    }

    @Override
    public Executor executor(final Input<?, ?> input) {
        return input.mAdapter.getItemPreparationExecutor();
    }

    @Override
    public boolean matches(final Input<?, ?> previous, final Input<?, ?> current) {
        return previous.mTopology == current.mTopology
                && previous.mSection == current.mSection
                && previous.mLocal == current.mLocal
                && previous.mKey.equals(current.mKey);
    }

    @Override
    public Result<?> prepare(final Input<?, ?> input, final CancellationSignal cancellation) {
        return input.prepare(cancellation);
    }

    @Override
    public View bind(
            final int position,
            final Input<?, ?> input,
            final View convert,
            final ViewGroup parent,
            final Result<?> result,
            final CancellationSignal cancellation) {
        return mSections.bindPrepared(position, convert, parent, input, result, cancellation);
    }

    static final class Input<K, V> {
        private final SectionAdapter mRoot;
        private final long mTopology;
        private final Object mSection;
        private final ItemContentAdapter<K, V> mAdapter;
        private final int mLocal;
        private final K mKey;

        private Input(
                final SectionAdapter root,
                final long topology,
                final Object section,
                final ItemContentAdapter<K, V> adapter,
                final int local,
                final K key) {
            mRoot = root;
            mTopology = topology;
            mSection = section;
            mAdapter = adapter;
            mLocal = local;
            mKey = key;
        }

        static <K, V> Input<K, V> capture(
                final SectionAdapter root,
                final long topology,
                final Object section,
                final ItemContentAdapter<K, V> adapter,
                final int local,
                final int width,
                final int height) {
            final K key = adapter.getItemPreparationKey(local, width, height);
            return key == null ? null : new Input<>(root, topology, section, adapter, local, key);
        }

        boolean belongsTo(final Object section, final int local) {
            return mSection == section && mLocal == local && mRoot.hasTopology(mTopology);
        }

        private Result<V> prepare(final CancellationSignal cancellation) {
            final V content = mAdapter.prepareItemContent(mKey, cancellation);
            return content == null ? null : new Result<>(mAdapter, content);
        }
    }

    static final class Result<V> {
        private final ItemContentAdapter<?, V> mAdapter;
        private final V mContent;

        private Result(final ItemContentAdapter<?, V> adapter, final V content) {
            mAdapter = adapter;
            mContent = content;
        }

        View bind(final int local, final View convert, final ViewGroup parent) {
            return mAdapter.bindPreparedItem(local, convert, parent, mContent);
        }
    }
}
