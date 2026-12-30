// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.data;

import mobi.parchment.sample.R;

public enum Topic {
    LAYOUTS(R.string.topic_layouts, R.string.topic_layouts_detail, R.drawable.gallery_layouts),
    SECTIONS(R.string.topic_sections, R.string.topic_sections_detail, R.drawable.gallery_sections),
    PARALLAX(R.string.topic_parallax, R.string.topic_parallax_detail, R.drawable.gallery_parallax),
    MOTION(R.string.topic_motion, R.string.topic_motion_detail, R.drawable.gallery_motion),
    INPUT(R.string.topic_input, R.string.topic_input_detail, R.drawable.gallery_input),
    DATA(R.string.topic_data, R.string.topic_data_detail, R.drawable.gallery_data),
    GUIDES(R.string.topic_guides, R.string.topic_guides_detail, R.drawable.gallery_code);

    public final int mTitle;
    public final int mDetail;
    public final int mIcon;

    Topic(final int title, final int detail, final int icon) {
        mTitle = title;
        mDetail = detail;
        mIcon = icon;
    }
}
