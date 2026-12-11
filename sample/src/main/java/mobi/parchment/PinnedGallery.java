// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.content.res.Resources;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.TextView;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.SectionAdapter;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayoutLookup;

final class PinnedGallery implements SectionLayoutLookup<Adapter> {
    private final SectionLayout mLayout;

    private PinnedGallery(final int titleHeight) {
        mLayout = SectionLayout.grid(2).withPinnedHeader(titleHeight);
    }

    static SectionAdapter attach(
            final CoastAdapter prints, final GridPatternView<?> gallery, final TextView status) {
        final Resources resources = gallery.getResources();
        final String[] titles = resources.getStringArray(R.array.gallery_chapter_titles);
        final String[] notes = resources.getStringArray(R.array.gallery_chapter_notes);
        final Button title = Title.inflate(gallery);
        title.setText(titles[0]);
        final int unspecified = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        title.measure(unspecified, unspecified);
        final SectionAdapter gallerySections =
                new SectionAdapter(
                        2, SectionAdapter.StableIdMode.SHARED, SectionAdapter.ViewTypeMode.SHARED);
        final int places = prints.getCount() / titles.length;
        for (int i = 0; i < titles.length; i++) {
            final SectionAdapter chapter =
                    new SectionAdapter(
                            2,
                            SectionAdapter.StableIdMode.SHARED,
                            SectionAdapter.ViewTypeMode.ISOLATED);
            chapter.insertSection(0, new Title(-2L - i, titles[i], notes[i], status));
            chapter.insertSection(
                    1, new GallerySections.PrintRange(prints, i * places, (i + 1) * places));
            gallerySections.insertSection(i, chapter);
        }
        gallery.setSectionLayoutLookup(new PinnedGallery(title.getMeasuredHeight()));
        return gallerySections;
    }

    @Override
    public SectionLayout layoutFor(final Adapter section) {
        return mLayout;
    }

    private static final class Title extends BaseAdapter implements View.OnClickListener {
        private final long mId;
        private final String mTitle;
        private final String mNote;
        private final TextView mStatus;

        Title(final long id, final String title, final String note, final TextView status) {
            mId = id;
            mTitle = title;
            mNote = note;
            mStatus = status;
        }

        private static Button inflate(final ViewGroup parent) {
            return (Button)
                    LayoutInflater.from(parent.getContext())
                            .inflate(R.layout.pinned_gallery_title, parent, false);
        }

        @Override
        public int getCount() {
            return 1;
        }

        @Override
        public String getItem(final int position) {
            return mTitle;
        }

        @Override
        public long getItemId(final int position) {
            return mId;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final Button title = recycled == null ? inflate(parent) : (Button) recycled;
            title.setText(mTitle);
            title.setContentDescription(
                    parent.getResources().getString(R.string.gallery_chapter_action, mTitle));
            title.setOnClickListener(this);
            return title;
        }

        @Override
        public void onClick(final View title) {
            mStatus.setText(mNote);
        }
    }
}
