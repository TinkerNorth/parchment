// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;

@RunWith(RobolectricTestRunner.class)
public final class AtlasFieldLogTest {
    @Test
    @Config(qualifiers = "w360dp-h640dp-port-mdpi")
    public void menuToFieldNoteRestoresTheScrolledRouteAndItsMappedPrint() {
        final MenuActivity menu = Robolectric.buildActivity(MenuActivity.class).setup().get();
        menu.findViewById(R.id.open_atlas).performClick();
        final Intent atlas = shadowOf(menu).getNextStartedActivity();
        final ActivityController<ParallaxGalleryActivity> gallery =
                Robolectric.buildActivity(ParallaxGalleryActivity.class, atlas).setup();
        gallery.get().findViewById(R.id.atlas_navigate).performClick();
        final AlertDialog chooser = ShadowAlertDialog.getLatestAlertDialog();
        final List<String> names = new ArrayList<>();
        for (int i = 0; i < chooser.getListView().getCount(); i++)
            names.add(chooser.getListView().getItemAtPosition(i).toString());
        assertThat(names).contains("Shoreline field log");
        shadowOf(chooser).clickOnItem(names.indexOf("Shoreline field log"));
        frame(gallery.get());
        final RecyclerView front = gallery.get().findViewById(R.id.atlas_foreground);
        assertThat(front.getLayoutManager()).isInstanceOf(PatternLayoutManager.class);
        assertThat(front.getAdapter().hasStableIds()).isTrue();
        assertPrint(gallery.get(), 3);
        assertThat(button(front, 0).getText().toString()).isEqualTo("Read note on Red Wharf");

        front.scrollToPosition(3);
        frame(gallery.get());
        front.scrollBy(0, 13);
        frame(gallery.get());
        final int rowTop = front.findViewHolderForAdapterPosition(3).itemView.getTop();
        assertThat(rowTop).isEqualTo(-13);
        assertPrint(gallery.get(), 1);
        final Button fogArch = button(front, 3);
        assertThat(fogArch.requestFocusFromTouch()).isTrue();
        assertThat(fogArch.performClick()).isTrue();
        final Intent note = shadowOf(gallery.get()).getNextStartedActivity();
        assertThat(note.getComponent().getClassName()).isEqualTo(FieldNoteActivity.class.getName());
        final ActivityController<FieldNoteActivity> detail =
                Robolectric.buildActivity(FieldNoteActivity.class, note).setup();
        detail.recreate();
        assertThat(detail.get().getTitle().toString()).isEqualTo("Fog Arch");
        assertThat(
                        detail.get()
                                .<TextView>findViewById(R.id.field_note_details)
                                .getText()
                                .toString())
                .contains("Stone vault", "Cresting wave");
        detail.get().finish();

        gallery.recreate();
        frame(gallery.get());
        final RecyclerView restored = gallery.get().findViewById(R.id.atlas_foreground);
        assertThat(restored.findViewHolderForAdapterPosition(3).itemView.getTop())
                .isEqualTo(rowTop);
        assertPrint(gallery.get(), 1);
        assertThat(button(restored, 3).getText().toString()).isEqualTo("Read note on Fog Arch");
    }

    private static Button button(final RecyclerView front, final int row) {
        return front.findViewHolderForAdapterPosition(row)
                .itemView
                .findViewById(R.id.open_field_note);
    }

    private static void assertPrint(final ParallaxGalleryActivity gallery, final int position) {
        final AbstractAdapterView<?, ?> prints = gallery.findViewById(R.id.atlas_background);
        assertThat(prints.getChildCount()).isOne();
        assertThat(prints.getPositionForView(prints.getChildAt(0))).isEqualTo(position);
        assertThat(prints.getImportantForAccessibility())
                .isEqualTo(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    }

    private static void frame(final ParallaxGalleryActivity gallery) {
        shadowOf(Looper.getMainLooper()).idle();
        gallery.findViewById(R.id.atlas_stage).getViewTreeObserver().dispatchOnPreDraw();
    }
}
