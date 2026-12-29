// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.demo;

import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import android.widget.TextView;
import mobi.parchment.playground.Preset;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.CoastAdapter;
import mobi.parchment.widget.adapterview.SectionAdapter;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.SectionDecoration;
import mobi.parchment.widget.adapterview.gridpatternview.SectionDrawBounds;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayoutLookup;

public final class GalleryChapters implements SectionLayoutLookup<Adapter> {
    private final SectionLayout mLayout;

    private GalleryChapters(final SectionLayout layout) {
        mLayout = layout;
    }

    static SectionAdapter attach(
            final Preset preset,
            final CoastAdapter prints,
            final GridPatternView<?> gallery,
            final PrintNoteListener listener) {
        final Resources resources = gallery.getResources();
        final String[] titles = resources.getStringArray(R.array.gallery_chapter_titles);
        final String[] notes = resources.getStringArray(R.array.gallery_chapter_notes);
        final boolean fieldGuide = preset == Preset.chapterFieldGuide;
        final int types = fieldGuide ? 3 : 2;
        final SectionAdapter sections =
                new SectionAdapter(
                        types,
                        SectionAdapter.StableIdMode.SHARED,
                        SectionAdapter.ViewTypeMode.SHARED);
        final int actionHeight = measuredHeight(gallery, R.layout.pinned_gallery_title, titles[0]);
        final SectionLayout layout =
                fieldGuide
                        ? SectionLayout.grid(4)
                                .withHeader(
                                        measuredHeight(
                                                gallery,
                                                R.layout.gallery_chapter_heading,
                                                titles[0]))
                                .withFooter(actionHeight)
                                .withDecoration(
                                        new Paper(
                                                gallery.getContext()
                                                        .getDrawable(R.color.suite_raised),
                                                gallery.getContext()
                                                        .getDrawable(R.color.suite_outline)))
                        : SectionLayout.grid(2).withPinnedHeader(actionHeight);
        for (int i = 0; i < titles.length; i++) {
            final SectionAdapter chapter =
                    new SectionAdapter(
                            types,
                            SectionAdapter.StableIdMode.SHARED,
                            SectionAdapter.ViewTypeMode.ISOLATED);
            final String actionLabel =
                    resources.getString(R.string.gallery_chapter_action, titles[i]);
            final FieldNotes action =
                    new FieldNotes(
                            -2L - i,
                            fieldGuide ? actionLabel : titles[i],
                            actionLabel,
                            notes[i],
                            listener);
            final ChapterRow title =
                    fieldGuide ? new ChapterRow(-2L - titles.length - i, titles[i]) : action;
            chapter.insertSection(0, title);
            chapter.insertSection(
                    1,
                    new GallerySections.PrintRange(
                            prints,
                            i * prints.getCount() / titles.length,
                            (i + 1) * prints.getCount() / titles.length));
            if (fieldGuide) chapter.insertSection(2, action);
            sections.insertSection(i, chapter);
        }
        gallery.setSectionLayoutLookup(new GalleryChapters(layout));
        return sections;
    }

    private static int measuredHeight(
            final ViewGroup gallery, final int layout, final String label) {
        final TextView row = inflate(gallery, layout);
        row.setText(label);
        final int unspecified = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        row.measure(unspecified, unspecified);
        return row.getMeasuredHeight();
    }

    private static TextView inflate(final ViewGroup parent, final int layout) {
        return (TextView) LayoutInflater.from(parent.getContext()).inflate(layout, parent, false);
    }

    @Override
    public SectionLayout layoutFor(final Adapter section) {
        return mLayout;
    }

    private static final class Paper implements SectionDecoration {
        private final Drawable mPaper;

        private final Drawable mRule;

        Paper(final Drawable paper, final Drawable rule) {
            mPaper = paper;
            mRule = rule;
        }

        @Override
        public void drawBackground(final Canvas canvas, final SectionDrawBounds bounds) {
            mPaper.setBounds(
                    bounds.getLeft(), bounds.getTop(), bounds.getRight(), bounds.getBottom());
            mPaper.draw(canvas);
        }

        @Override
        public void drawOverlay(final Canvas canvas, final SectionDrawBounds bounds) {
            final int left = bounds.getLeft();
            final int top = bounds.getTop();
            final int right = bounds.isVertical() ? left + 1 : bounds.getRight();
            final int bottom = bounds.isVertical() ? bounds.getBottom() : top + 1;
            mRule.setBounds(left, top, right, bottom);
            mRule.draw(canvas);
        }
    }

    private static class ChapterRow extends BaseAdapter {
        private final long mId;
        private final String mLabel;

        ChapterRow(final long id, final String label) {
            mId = id;
            mLabel = label;
        }

        @Override
        public int getCount() {
            return 1;
        }

        @Override
        public String getItem(final int position) {
            return mLabel;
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
            return bind(recycled, parent, R.layout.gallery_chapter_heading);
        }

        final TextView bind(final View recycled, final ViewGroup parent, final int layout) {
            final TextView row = recycled == null ? inflate(parent, layout) : (TextView) recycled;
            row.setText(mLabel);
            return row;
        }
    }

    private static final class FieldNotes extends ChapterRow implements View.OnClickListener {
        private final String mDescription;
        private final String mNote;
        private final PrintNoteListener mListener;

        FieldNotes(
                final long id,
                final String label,
                final String description,
                final String note,
                final PrintNoteListener listener) {
            super(id, label);
            mDescription = description;
            mNote = note;
            mListener = listener;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final TextView button = bind(recycled, parent, R.layout.pinned_gallery_title);
            button.setContentDescription(mDescription);
            button.setOnClickListener(this);
            return button;
        }

        @Override
        public void onClick(final View row) {
            mListener.onPrintSelected(mNote);
        }
    }
}
