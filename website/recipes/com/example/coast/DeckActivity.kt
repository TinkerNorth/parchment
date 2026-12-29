// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast

import android.app.Activity
import android.os.Bundle
import android.widget.ArrayAdapter
import mobi.parchment.widget.adapterview.CardDeckTouchController
import mobi.parchment.widget.adapterview.CardTransformPresets
import mobi.parchment.widget.adapterview.listview.ListView

class DeckActivity : Activity() {
    private var deck: CardDeckTouchController? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContentView(R.layout.motion_deck)
        val prints = findViewById<ListView<ArrayAdapter<String>>>(R.id.prints)
        val cards =
            mutableListOf(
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
                "Sound",
            )
        val dismissed = ArrayDeque<String>()
        val adapter = ArrayAdapter(this, R.layout.motion_card, cards)
        prints.setItemMotionPolicy(CardTransformPresets.cardDeckStack())
        prints.adapter = adapter

        val controller = CardDeckTouchController()
        controller.setAllowedDirections(true, true, true, false)
        controller.isTapBackgroundToFocusEnabled = true
        controller.setOnCardDismissedListener { position, _, _ ->
            if (position in cards.indices) {
                dismissed.addLast(cards.removeAt(position))
                adapter.notifyDataSetChanged()
            }
        }
        controller.setOnCardUndoListener { _, _, _ ->
            if (dismissed.isNotEmpty()) {
                cards.add(0, dismissed.removeLast())
                adapter.notifyDataSetChanged()
            }
        }
        controller.attach(prints)
        deck = controller
    }

    override fun onDestroy() {
        deck?.detach()
        deck = null
        super.onDestroy()
    }
}
