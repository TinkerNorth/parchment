// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.content.res.Resources;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;
import mobi.parchment.sample.R;

final class FieldNotes extends BaseAdapter {
    private static final long[] SITE_IDS = {87, 24, 103, 45, 68};
    private final Field[] mFields;

    FieldNotes(final Bundle saved, final Field... fields) {
        mFields = fields;
        if (saved != null) {
            for (final Field field : fields) field.restore(saved);
        }
    }

    Bundle saveState() {
        final Bundle drafts = new Bundle();
        for (final Field field : mFields) field.save(drafts);
        return drafts;
    }

    static FieldNotes forCoast(final Resources resources, final Bundle saved) {
        final String[] places = resources.getStringArray(R.array.atlas_places);
        final Field[] fields = new Field[SITE_IDS.length * 2];
        for (int site = 0; site < SITE_IDS.length; site++) {
            final long observation = SITE_IDS[site] * 2;
            fields[site * 2] =
                    new Field(
                            observation,
                            resources.getString(R.string.field_note_observation, places[site]));
            fields[site * 2 + 1] =
                    new Field(
                            observation + 1,
                            resources.getString(R.string.field_note_conditions, places[site]));
        }
        return new FieldNotes(saved, fields);
    }

    @Override
    public int getCount() {
        return mFields.length;
    }

    @Override
    public Field getItem(final int position) {
        return mFields[position];
    }

    @Override
    public long getItemId(final int position) {
        return getItem(position).mId;
    }

    @Override
    public boolean hasStableIds() {
        return true;
    }

    @Override
    public View getView(final int position, final View convertView, final ViewGroup parent) {
        final View row =
                convertView == null
                        ? LayoutInflater.from(parent.getContext())
                                .inflate(R.layout.field_note_row, parent, false)
                        : convertView;
        final Field field = getItem(position);
        final TextView title = row.findViewById(R.id.field_note_title);
        title.setText(field.mTitle);
        final FieldNoteEditor editor = row.findViewById(R.id.field_note_text);
        editor.bind(field);
        return row;
    }

    static final class Field {
        private static final String TEXT = "text";
        private static final String START = "start";
        private static final String END = "end";
        private final long mId;
        private final String mTitle;
        String mText = "";
        int mStart;
        int mEnd;

        Field(final long id, final String title) {
            mId = id;
            mTitle = title;
        }

        private void save(final Bundle drafts) {
            if (mText.isEmpty()) return;
            final Bundle draft = new Bundle();
            draft.putString(TEXT, mText);
            draft.putInt(START, mStart);
            draft.putInt(END, mEnd);
            drafts.putBundle(Long.toString(mId), draft);
        }

        private void restore(final Bundle drafts) {
            final Bundle draft = drafts.getBundle(Long.toString(mId));
            if (draft == null) return;
            mText = draft.getString(TEXT, "");
            mStart = draft.getInt(START);
            mEnd = draft.getInt(END);
        }
    }
}
