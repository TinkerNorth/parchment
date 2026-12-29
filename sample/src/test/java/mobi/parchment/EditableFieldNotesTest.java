// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.content.res.Configuration;
import android.os.Bundle;
import android.os.Looper;
import android.os.Parcel;
import android.text.Editable;
import android.text.InputType;
import android.text.Selection;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.Adapter;
import android.widget.EditText;
import java.time.Duration;
import mobi.parchment.data.SampleDestination;
import mobi.parchment.host.SampleNavigator;
import mobi.parchment.playground.Preset;
import mobi.parchment.sample.R;
import mobi.parchment.ui.feature.demo.FieldNotes;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "w320dp-h480dp-port-mdpi")
public final class EditableFieldNotesTest {

    @Test
    public void aReusedEditorKeepsEachFieldsDraftAndBothSelectionEndpoints() {
        final ListView<?> list = open().get().findViewById(R.id.parchment_view);
        final Adapter adapter = list.getAdapter();
        final View row = adapter.getView(0, null, list);
        final EditText editor = row.findViewById(R.id.field_note_text);
        editor.setText("Incoming tide");
        editor.setSelection(9, 2);
        assertThat(adapter.getView(1, row, list)).isSameAs(row);
        assertThat(editor.getText().toString()).isEmpty();
        editor.setText("Gulls");
        editor.setSelection(3);
        assertThat(adapter.getView(0, row, list)).isSameAs(row);
        assertDraft(editor, "Incoming tide", 9, 2);
        adapter.getView(1, row, list);
        assertDraft(editor, "Gulls", 3, 3);
        editor.setText("");
        adapter.getView(0, row, list);
        adapter.getView(1, row, list);
        assertDraft(editor, "", 0, 0);
    }

    @Test
    public void rebindingAnUnchangedFieldPreservesItsLiveEditorBuffer() {
        final ListView<?> parent = open().get().findViewById(R.id.parchment_view);
        final Adapter adapter = parent.getAdapter();
        final View row = adapter.getView(0, null, parent);
        final EditText editor = row.findViewById(R.id.field_note_text);
        editor.setText("Fog");
        editor.setSelection(2);
        final Editable live = editor.getText();
        adapter.getView(0, row, parent);
        assertThat(editor.getText()).isSameAs(live);
        assertDraft(editor, "Fog", 2, 2);
        Selection.removeSelection(live);
        adapter.getView(1, row, parent);
        adapter.getView(0, row, parent);
        assertDraft(editor, "Fog", 2, 2);
    }

    @Test
    public void restoringAFieldClampsEachEndpointToTheDisplayedText() {
        final ListView<?> parent = open().get().findViewById(R.id.parchment_view);
        final FieldNotes.Field shortened = new FieldNotes.Field(5, "Note");
        shortened.mText = "Fog";
        shortened.mStart = 10;
        shortened.mEnd = -2;
        final FieldNotes adapter = new FieldNotes(null, shortened);
        final View row = adapter.getView(0, null, parent);
        assertDraft(row.findViewById(R.id.field_note_text), "Fog", 3, 0);
    }

    @Test
    public void aSavedDraftFollowsItsFieldKeyAcrossInsertedAndReorderedRows() {
        final ListView<?> parent = open().get().findViewById(R.id.parchment_view);
        final FieldNotes before =
                new FieldNotes(
                        null, new FieldNotes.Field(90, "Note"), new FieldNotes.Field(12, "Note"));
        final View row = before.getView(0, null, parent);
        final EditText editor = row.findViewById(R.id.field_note_text);
        editor.setText("Wind shifted");
        editor.setSelection(10, 4);
        final Bundle saved = before.saveState();
        editor.setText("Later edit");
        final Parcel parcel = Parcel.obtain();
        try {
            parcel.writeBundle(saved);
            parcel.setDataPosition(0);
            final Bundle copied = parcel.readBundle(FieldNotes.class.getClassLoader());
            final FieldNotes after =
                    new FieldNotes(
                            copied,
                            new FieldNotes.Field(7, "Note"),
                            new FieldNotes.Field(12, "Note"),
                            new FieldNotes.Field(90, "Note"));
            after.getView(0, row, parent);
            assertDraft(editor, "", 0, 0);
            after.getView(1, row, parent);
            assertDraft(editor, "", 0, 0);
            after.getView(2, row, parent);
            assertDraft(editor, "Wind shifted", 10, 4);
        } finally {
            parcel.recycle();
        }
    }

    @Test
    public void anOffscreenEditedRowReturnsAfterTheActivityIsRecreated() {
        final ActivityController<DemoActivity> screen = open();
        final ListView<?> list = screen.get().findViewById(R.id.parchment_view);
        final EditText first = list.getChildAt(0).findViewById(R.id.field_note_text);
        first.setText("Brisk wind");
        first.setSelection(2, 7);
        list.smoothScrollToPosition(list.getCount() - 1);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3));
        assertThat(list.getFirstVisiblePosition()).isGreaterThan(0);
        screen.recreate();
        final ListView<?> restored = screen.get().findViewById(R.id.parchment_view);
        assertThat(restored.getFirstVisiblePosition()).isGreaterThan(0);
        restored.smoothScrollToPosition(0);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3));
        assertThat(restored.getFirstVisiblePosition()).isZero();
        assertDraft(restored.getChildAt(0).findViewById(R.id.field_note_text), "Brisk wind", 2, 7);
    }

    @Test
    public void fieldNoteEditorExcludesAutofillAcceptsKeyboardInputAndRestoresAcrossRotation() {
        final ActivityController<DemoActivity> screen = open();
        final ListView<?> list = screen.get().findViewById(R.id.parchment_view);
        final EditText before = list.getChildAt(0).findViewById(R.id.field_note_text);
        final int expectedInputType =
                InputType.TYPE_CLASS_TEXT
                        | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                        | InputType.TYPE_TEXT_FLAG_MULTI_LINE;

        assertThat(before.getImportantForAutofill()).isEqualTo(View.IMPORTANT_FOR_AUTOFILL_NO);
        assertThat(before.getInputType()).isEqualTo(expectedInputType);
        final EditorInfo editorInfo = new EditorInfo();
        final InputConnection connection = before.onCreateInputConnection(editorInfo);
        assertThat(connection).isNotNull();
        assertThat(editorInfo.inputType).isEqualTo(expectedInputType);

        assertThat(connection.commitText("Low tide\nClear sky", 1)).isTrue();
        before.setSelection(3, 8);
        assertDraft(before, "Low tide\nClear sky", 3, 8);

        RuntimeEnvironment.setQualifiers("w480dp-h320dp-land-mdpi");
        screen.recreate();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(screen.get().getResources().getConfiguration().orientation)
                .isEqualTo(Configuration.ORIENTATION_LANDSCAPE);

        final ListView<?> restoredList = screen.get().findViewById(R.id.parchment_view);
        final EditText after = restoredList.getChildAt(0).findViewById(R.id.field_note_text);
        assertThat(after.getImportantForAutofill()).isEqualTo(View.IMPORTANT_FOR_AUTOFILL_NO);
        assertDraft(after, "Low tide\nClear sky", 3, 8);
    }

    private static ActivityController<DemoActivity> open() {
        return Robolectric.buildActivity(
                        DemoActivity.class,
                        SampleNavigator.intent(
                                RuntimeEnvironment.getApplication(),
                                SampleDestination.demo(Preset.editableFieldNotes)))
                .setup();
    }

    private static void assertDraft(
            final EditText editor, final String text, final int start, final int end) {
        assertThat(editor.getText().toString()).isEqualTo(text);
        assertThat(editor.getSelectionStart()).isEqualTo(start);
        assertThat(editor.getSelectionEnd()).isEqualTo(end);
    }
}
