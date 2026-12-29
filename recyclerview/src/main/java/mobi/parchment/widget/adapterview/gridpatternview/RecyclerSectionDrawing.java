// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import android.graphics.Canvas;
import android.view.View;
import androidx.recyclerview.widget.RecyclerView;
import mobi.parchment.recyclerview.internal.MainThreadPoster;

/** Projects the manager's committed section ranges into RecyclerView's two paint passes. */
final class RecyclerSectionDrawing extends RecyclerView.ItemDecoration {
    private final MainThreadPoster mPoster;
    private SectionDecorations mSections;
    private RecyclerView mHost;
    private View mHeading;

    RecyclerSectionDrawing() {
        this(MainThreadPoster.mainLooper());
    }

    RecyclerSectionDrawing(final MainThreadPoster poster) {
        mPoster = poster;
    }

    void attach(final RecyclerView host) {
        mHost = host;
        for (int i = 0; i < host.getItemDecorationCount(); i++) {
            if (host.getItemDecorationAt(i) == this) return;
        }
        host.addItemDecoration(this);
    }

    void detach(final RecyclerView host) {
        clear();
        mHost = null;
        // AndroidX snapshots the list size before any app or section drawing callback.
        mPoster.post(new RemoveDecoration(host, this));
    }

    private static final class RemoveDecoration implements Runnable {
        private final RecyclerView mHost;
        private final RecyclerSectionDrawing mDecoration;

        RemoveDecoration(final RecyclerView host, final RecyclerSectionDrawing decoration) {
            mHost = host;
            mDecoration = decoration;
        }

        @Override
        public void run() {
            if (mDecoration.mHost != mHost) mHost.removeItemDecoration(mDecoration);
        }
    }

    void clear() {
        mHeading = null;
        if (mSections != null) mSections.clear();
    }

    void commit(
            final PatternChapterIndex.Pixels pixels,
            final boolean vertical,
            final long leading,
            final View heading,
            final boolean reversed) {
        if (mHost == null) return;
        if (pixels == null) {
            clear();
            return;
        }
        mHeading = heading;
        if (mSections == null) mSections = new SectionDecorations();
        mSections.commit(
                mHost,
                pixels,
                vertical,
                leading,
                0,
                Integer.MIN_VALUE,
                Integer.MAX_VALUE,
                reversed);
    }

    @Override
    public void onDraw(
            final Canvas canvas, final RecyclerView parent, final RecyclerView.State state) {
        draw(canvas, parent, false);
    }

    @Override
    public void onDrawOver(
            final Canvas canvas, final RecyclerView parent, final RecyclerView.State state) {
        draw(canvas, parent, true);
    }

    private void draw(final Canvas canvas, final RecyclerView parent, final boolean overlay) {
        if (mHost == parent && mSections != null) mSections.draw(canvas, mHeading, overlay);
    }

    SectionDecorations sections() {
        return mSections;
    }
}
