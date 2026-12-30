// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.labs;

import mobi.parchment.widget.adapterview.CardDeckTouchController;
import mobi.parchment.widget.adapterview.CardTransformPresets;
import mobi.parchment.widget.adapterview.listview.ListView;

public final class SpatialGallerySetup {
    public static void bindGallery(ListView<?> gallery) {
        gallery.setItemMotionPolicy(CardTransformPresets.coverFlow3D());
    }

    // Keep the controller for undoLastDismiss() and close it with the screen.
    public static CardDeckTouchController bindDeck(
            ListView<?> deckView, CardDeckTouchController.OnCardDismissedListener listener) {
        deckView.setItemMotionPolicy(CardTransformPresets.cardDeckStack());
        CardDeckTouchController deck = new CardDeckTouchController();
        deck.setOnCardDismissedListener(listener);
        deck.attach(deckView);
        return deck;
    }
}
