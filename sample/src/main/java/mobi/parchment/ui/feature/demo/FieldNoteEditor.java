// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.demo;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.EditText;

public final class FieldNoteEditor extends EditText {
    private FieldNotes.Field mField;

    public FieldNoteEditor(final Context context, final AttributeSet attrs) {
        super(context, attrs);
    }

    public void bind(final FieldNotes.Field field) {
        if (mField == field) return;
        mField = null;
        setText(field.mText);
        final int length = length();
        setSelection(clamp(field.mStart, length), clamp(field.mEnd, length));
        mField = field;
    }

    private static int clamp(final int offset, final int length) {
        return Math.max(0, Math.min(offset, length));
    }

    @Override
    protected void onTextChanged(
            final CharSequence text, final int start, final int before, final int count) {
        super.onTextChanged(text, start, before, count);
        if (mField != null) mField.mText = text.toString();
    }

    @Override
    protected void onSelectionChanged(final int start, final int end) {
        super.onSelectionChanged(start, end);
        if (mField == null || start < 0 || end < 0) return;
        mField.mStart = start;
        mField.mEnd = end;
    }
}
