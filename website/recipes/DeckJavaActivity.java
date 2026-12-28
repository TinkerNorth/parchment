// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast;

import android.app.Activity;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import mobi.parchment.widget.adapterview.CardDeckTouchController;
import mobi.parchment.widget.adapterview.CardTransformPresets;
import mobi.parchment.widget.adapterview.listview.ListView;

public final class DeckJavaActivity extends Activity {
    private static final String[] PLACES =
            new String[] {
                "Cove",
                "Fog Arch",
                "Haven",
                "Moss Bay",
                "Ledge",
                "Pier",
                "Inlet",
                "Shoal",
                "Estuary",
                "Point",
                "Kelp",
                "Sound"
            };

    private CardDeckTouchController mDeck;

    @Override
    protected void onCreate(final Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.motion_deck);
        final ListView<ArrayAdapter<String>> prints = findViewById(R.id.prints);
        final List<String> cards = new ArrayList<>(Arrays.asList(PLACES));
        final Deque<String> dismissed = new ArrayDeque<>();
        final ArrayAdapter<String> adapter = new ArrayAdapter<>(this, R.layout.motion_card, cards);
        prints.setItemMotionPolicy(CardTransformPresets.cardDeckStack());
        prints.setAdapter(adapter);

        mDeck = new CardDeckTouchController();
        mDeck.setAllowedDirections(true, true, true, false);
        mDeck.setTapBackgroundToFocusEnabled(true);
        mDeck.setOnCardDismissedListener((position, itemId, direction) -> {
            if (position >= 0 && position < cards.size()) {
                dismissed.push(cards.remove(position));
                adapter.notifyDataSetChanged();
            }
        });
        mDeck.setOnCardUndoListener((position, itemId, previousDirection) -> {
            if (!dismissed.isEmpty()) {
                cards.add(0, dismissed.pop());
                adapter.notifyDataSetChanged();
            }
        });
        mDeck.attach(prints);
    }

    @Override
    protected void onDestroy() {
        if (mDeck != null) {
            mDeck.detach();
            mDeck = null;
        }
        super.onDestroy();
    }
}
