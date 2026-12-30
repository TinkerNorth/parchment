// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.spatial;

import android.app.Activity;
import androidx.annotation.NonNull;
import mobi.parchment.domain.spatial.SpatialMode;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.SpatialHostViews;
import mobi.parchment.widget.adapterview.CardDeckTouchController;
import mobi.parchment.widget.adapterview.CardTransformPresets;
import mobi.parchment.widget.adapterview.SpatialMotionPolicy;

final class SpatialPresentation {
    private SpatialPresentation() {}

    static int chip(final SpatialMode mode) {
        switch (mode) {
            case COVER_FLOW_3D:
                return R.id.spatial_mode_cover_flow;
            case CYLINDRICAL_WHEEL:
                return R.id.spatial_mode_cylinder;
            case CARD_CUBE:
                return R.id.spatial_mode_cube;
            case BOOK_FLIP:
                return R.id.spatial_mode_book;
            case ACCORDION_FOLD:
                return R.id.spatial_mode_accordion;
            case HELIX_DEPTH:
                return R.id.spatial_mode_helix;
            case CARD_DECK:
                return R.id.spatial_mode_deck;
            default:
                throw new IllegalArgumentException(mode.name());
        }
    }

    static int label(final SpatialMode mode) {
        switch (mode) {
            case COVER_FLOW_3D:
                return R.string.spatial_mode_cover_flow;
            case CYLINDRICAL_WHEEL:
                return R.string.spatial_mode_cylinder;
            case CARD_CUBE:
                return R.string.spatial_mode_cube;
            case BOOK_FLIP:
                return R.string.spatial_mode_book;
            case ACCORDION_FOLD:
                return R.string.spatial_mode_accordion;
            case HELIX_DEPTH:
                return R.string.spatial_mode_helix;
            case CARD_DECK:
                return R.string.spatial_mode_deck;
            default:
                throw new IllegalArgumentException(mode.name());
        }
    }

    static SpatialHostViews.BaseSpatialHostView createHostForMode(
            final Activity activity, final SpatialMode mode) {
        switch (mode) {
            case CYLINDRICAL_WHEEL:
                return new SpatialHostViews.CircularWheelHostView(activity);
            case CARD_CUBE:
            case BOOK_FLIP:
                return new SpatialHostViews.PagerHostView(activity);
            case ACCORDION_FOLD:
                return new SpatialHostViews.AccordionHostView(activity);
            case CARD_DECK:
                return new SpatialHostViews.DeckHostView(activity);
            case COVER_FLOW_3D:
            case HELIX_DEPTH:
            default:
                return new SpatialHostViews.ShelfHostView(activity);
        }
    }

    static SpatialMotionPolicy policyForMode(final SpatialMode mode) {
        switch (mode) {
            case CYLINDRICAL_WHEEL:
                return CardTransformPresets.cylindricalWheel();
            case CARD_CUBE:
                return CardTransformPresets.cardCube();
            case BOOK_FLIP:
                return CardTransformPresets.bookFlip();
            case ACCORDION_FOLD:
                return CardTransformPresets.accordionFold();
            case HELIX_DEPTH:
                return CardTransformPresets.helixDepthWheel();
            case CARD_DECK:
                return CardTransformPresets.cardDeckStack();
            case COVER_FLOW_3D:
            default:
                return CardTransformPresets.coverFlow3D();
        }
    }

    static int dismissActionLabel(@NonNull final CardDeckTouchController.SwipeDirection direction) {
        switch (direction) {
            case LEFT:
                return R.string.spatial_action_dismiss_left;
            case UP:
                return R.string.spatial_action_dismiss_up;
            case DOWN:
                return R.string.spatial_action_dismiss_down;
            case RIGHT:
            case NONE:
            default:
                return R.string.spatial_action_dismiss_right;
        }
    }
}
