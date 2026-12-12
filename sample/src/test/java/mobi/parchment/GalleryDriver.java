// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.sample.R;
import org.robolectric.Robolectric;
import org.robolectric.android.controller.ActivityController;

final class GalleryDriver {
    private GalleryDriver() {}

    static CatalogActivity topic(final String title) {
        final MenuActivity home = Robolectric.buildActivity(MenuActivity.class).setup().get();
        return follow(home, card(home, title)).get();
    }

    static ActivityController<CatalogActivity> search() {
        final MenuActivity home = Robolectric.buildActivity(MenuActivity.class).setup().get();
        return follow(home, home.findViewById(R.id.menu_search));
    }

    private static ActivityController<CatalogActivity> follow(
            final MenuActivity home, final View control) {
        assertThat(control.performClick()).isTrue();
        final Intent intent = shadowOf(home).getNextStartedActivity();
        assertThat(intent.getComponent().getClassName()).isEqualTo(CatalogActivity.class.getName());
        return Robolectric.buildActivity(CatalogActivity.class, intent).setup();
    }

    static List<String> titles(final Activity screen) {
        final List<String> titles = new ArrayList<>();
        final ViewGroup items = screen.findViewById(R.id.menu_items);
        for (int i = 0; i < items.getChildCount(); i++) {
            final View row = items.getChildAt(i);
            final TextView title = row.findViewById(R.id.menu_row_title);
            if (title != null && row.getVisibility() == View.VISIBLE)
                titles.add(title.getText().toString());
        }
        return titles;
    }

    static View card(final Activity screen, final String title) {
        final ViewGroup items = screen.findViewById(R.id.menu_items);
        for (int i = 0; i < items.getChildCount(); i++) {
            final View row = items.getChildAt(i);
            final TextView heading = row.findViewById(R.id.menu_row_title);
            if (heading != null
                    && title.contentEquals(heading.getText())
                    && row.getVisibility() == View.VISIBLE) return row;
        }
        throw new AssertionError("Missing catalog entry " + title);
    }
}
