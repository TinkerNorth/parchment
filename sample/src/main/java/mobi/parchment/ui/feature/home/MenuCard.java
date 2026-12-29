// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.home;

import android.os.Build;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import mobi.parchment.data.SampleDestination;
import mobi.parchment.host.SampleNavigator;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.CoastImage;

public final class MenuCard implements View.OnClickListener {
    private final SampleDestination mDestination;

    public MenuCard(final SampleDestination destination) {
        mDestination = destination;
    }

    public static void heading(final View label) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) label.setAccessibilityHeading(true);
    }

    public static View add(
            final ViewGroup items,
            final int title,
            final int detail,
            final int art,
            final SampleDestination destination) {
        final View row =
                LayoutInflater.from(items.getContext()).inflate(R.layout.menu_button, items, false);
        final CoastImage icon = row.findViewById(R.id.menu_thumbnail);
        if (CoastImage.sourceSize(art) != null) {
            icon.showCentered(art);
        } else {
            icon.setScaleType(ImageView.ScaleType.CENTER);
            icon.setImageResource(art);
        }
        icon.setClipToOutline(true);
        final TextView label = row.findViewById(R.id.menu_row_title);
        final TextView description = row.findViewById(R.id.menu_row_description);
        label.setText(title);
        description.setText(detail);
        row.setContentDescription(
                items.getContext()
                        .getString(
                                R.string.menu_card_description,
                                label.getText(),
                                description.getText()));
        row.setOnClickListener(new MenuCard(destination));
        items.addView(row);
        return row;
    }

    @Override
    public void onClick(final View view) {
        SampleNavigator.open(view.getContext(), mDestination);
    }
}
