// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.ChildTransformArbiter.FLAG_CULLED;
import static mobi.parchment.widget.adapterview.ChildTransformArbiter.FLAG_PARKED;
import static mobi.parchment.widget.adapterview.ChildTransformArbiter.OWNER_BASE_MOTION;
import static mobi.parchment.widget.adapterview.ChildTransformArbiter.OWNER_CARD_DECK;
import static mobi.parchment.widget.adapterview.ChildTransformArbiter.OWNER_ITEM_GESTURE;
import static mobi.parchment.widget.adapterview.ChildTransformArbiter.OWNER_NONE;
import static mobi.parchment.widget.adapterview.ChildTransformArbiter.PROP_ALL;
import static mobi.parchment.widget.adapterview.ChildTransformArbiter.PROP_SCALE;
import static mobi.parchment.widget.adapterview.ChildTransformArbiter.PROP_TRANSLATION;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import mobi.parchment.widget.adapterview.ChildTransformArbiter.Lease;
import org.junit.Test;

public final class ChildTransformArbiterTest {

    @Test
    public void plainListsDoNotAllocateFrameStorageAndDropOldFlags() {
        final ChildTransformArbiter arbiter = new ChildTransformArbiter();
        assertTrue(arbiter.isPlainListBypass());
        arbiter.beginFrame(Integer.MAX_VALUE);
        arbiter.setChildFlag(0, FLAG_PARKED, true);
        assertFalse(arbiter.isChildHiddenIndex(Integer.MAX_VALUE, 0));
        arbiter.setHasBaseMotionWriter(true);
        arbiter.beginFrame(3);
        arbiter.setChildOwner(1, OWNER_BASE_MOTION);
        arbiter.setChildFlag(1, FLAG_PARKED, true);
        arbiter.setChildFlag(2, FLAG_CULLED, true);
        assertEquals(OWNER_BASE_MOTION, arbiter.childOwner(1));
        assertTrue(arbiter.isChildHiddenIndex(3, 1));
        arbiter.setChildFlag(1, FLAG_PARKED, false);
        assertFalse(arbiter.isChildHiddenIndex(3, 1));
        assertEquals(OWNER_BASE_MOTION, arbiter.childOwner(1));
        assertTrue(arbiter.isChildHiddenIndex(3, 2));
        assertFalse(arbiter.isChildHiddenIndex(4, 1));
        arbiter.beginFrame(3);
        assertEquals(OWNER_NONE, arbiter.childOwner(1));
        assertFalse(arbiter.isChildHiddenIndex(3, 2));
        arbiter.setHasBaseMotionWriter(false);
        assertTrue(arbiter.isPlainListBypass());
    }

    @Test
    public void reclaimAcrossHostsMovesTheSameTokenAndReleasesOldTarget() {
        final ChildTransformArbiter first = new ChildTransformArbiter();
        final ChildTransformArbiter second = new ChildTransformArbiter();
        final Lease lease = new Lease();
        final Object row = new Object();
        final Object next = new Object();
        lease.claim(first, row, OWNER_CARD_DECK, PROP_ALL);
        lease.claim(first, next, OWNER_CARD_DECK, PROP_SCALE);
        assertEquals(OWNER_NONE, first.activeLeaseOwner(row));
        assertEquals(OWNER_CARD_DECK, first.activeLeaseOwner(next));
        assertEquals(OWNER_NONE, first.activeLeaseOwner(next, PROP_TRANSLATION));
        assertEquals(OWNER_CARD_DECK, first.activeLeaseOwner(next, PROP_SCALE));
        lease.claim(second, row, OWNER_ITEM_GESTURE, PROP_TRANSLATION);
        assertTrue(first.isPlainListBypass());
        first.clearAllLeases();
        assertEquals(OWNER_ITEM_GESTURE, second.activeLeaseOwner(row));
        lease.release();
        lease.release();
        assertTrue(second.isPlainListBypass());
    }

    @Test
    public void noActiveLeaseIsSilentlyDroppedAndRemovalIsScopedToItsRow() {
        final ChildTransformArbiter arbiter = new ChildTransformArbiter();
        final Object[] rows = new Object[12];
        for (int i = 0; i < rows.length; i++) {
            rows[i] = new Object();
            new Lease().claim(arbiter, rows[i], OWNER_ITEM_GESTURE, PROP_TRANSLATION);
            assertEquals(OWNER_ITEM_GESTURE, arbiter.activeLeaseOwner(rows[i]));
        }
        final Lease deck = new Lease();
        deck.claim(arbiter, rows[0], OWNER_CARD_DECK, PROP_ALL);
        assertEquals(OWNER_CARD_DECK, arbiter.activeLeaseOwner(rows[0]));
        deck.release();
        assertEquals(OWNER_ITEM_GESTURE, arbiter.activeLeaseOwner(rows[0]));
        arbiter.releaseLeasesForTarget(rows[0]);
        assertEquals(OWNER_NONE, arbiter.activeLeaseOwner(rows[0]));
        assertEquals(OWNER_ITEM_GESTURE, arbiter.activeLeaseOwner(rows[1]));
        arbiter.clearAllLeases();
        assertTrue(arbiter.isPlainListBypass());
    }
}
