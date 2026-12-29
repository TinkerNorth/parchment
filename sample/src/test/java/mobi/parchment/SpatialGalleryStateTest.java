// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import java.util.Random;
import mobi.parchment.domain.spatial.SpatialCardSizing;
import mobi.parchment.domain.spatial.SpatialGalleryState;
import mobi.parchment.domain.spatial.SpatialKeyRouter;
import mobi.parchment.domain.spatial.SpatialKeyRouter.Action;
import mobi.parchment.domain.spatial.SpatialKeyRouter.Key;
import mobi.parchment.domain.spatial.SpatialMode;
import org.junit.Test;

public final class SpatialGalleryStateTest {
    @Test
    public void restoredOrderAndPinsOnlyContainDistinctKnownIds() {
        final List<Long> catalog = Arrays.asList(101L, 102L, 103L);
        final SpatialGalleryState state = new SpatialGalleryState(catalog);
        state.restore(new long[] {103L, 13L, 103L, 101L}, new long[] {101L, 102L, 1L, 102L});
        assertThat(state.order()).containsExactly(103L, 101L);
        assertThat(state.pins()).containsExactlyInAnyOrder(101L, 102L);
        state.restore(new long[0], null);
        assertThat(state.order()).isEmpty();
        assertThat(state.pins()).isEmpty();
        state.restore(null, null);
        assertThat(state.order()).isEqualTo(catalog);
    }

    @Test
    public void staleIdsNeverDismissAnotherCardOrRestoreDuplicates() {
        final List<Long> catalog = Arrays.asList(101L, 102L, 103L, 104L);
        final SpatialGalleryState state = new SpatialGalleryState(catalog);
        final Random random = new Random(3082L);
        for (int step = 0; step < 5000; step++) {
            final Long id = Long.valueOf(100L + random.nextInt(6));
            if (random.nextBoolean()) {
                final int before = state.order().size();
                final boolean present = state.order().contains(id);
                assertThat(state.dismiss(id)).isEqualTo(present);
                assertThat(state.order()).hasSize(before - (present ? 1 : 0));
            } else {
                state.restoreToFront(id);
                if (catalog.contains(id)) assertThat(state.order().get(0)).isEqualTo(id);
            }
            state.togglePin(id);
            assertThat(state.order()).doesNotHaveDuplicates().isSubsetOf(catalog);
            assertThat(state.pins()).isSubsetOf(catalog);
        }
    }

    @Test
    public void deckNavigationKeepsAnExitAndConsumesRepeatsWithoutFurtherActions() {
        for (final boolean hasCard : new boolean[] {false, true}) {
            assertThat(SpatialKeyRouter.deck(Key.UP, false, false, hasCard, false, false))
                    .isEqualTo(Action.FOCUS_MODES);
            assertThat(SpatialKeyRouter.deck(Key.UP, true, false, hasCard, false, false))
                    .isEqualTo(Action.PASS);
        }
        assertThat(SpatialKeyRouter.deck(Key.SUPER, false, false, true, false, false))
                .isEqualTo(Action.UP);
        assertThat(SpatialKeyRouter.deck(Key.CONFIRM, false, true, true, true, false))
                .isEqualTo(Action.PASS);
        assertThat(SpatialKeyRouter.deck(Key.BACK, false, false, true, false, false))
                .isEqualTo(Action.PASS);
        for (final Key key : Key.values()) {
            assertThat(SpatialKeyRouter.deck(key, false, false, true, true, true))
                    .isIn(Action.PASS, Action.CONSUME);
        }
    }

    @Test
    public void measuredCardsStayInsideStageIncludingNarrowTelevisionSafeArea() {
        for (final boolean tv : new boolean[] {false, true}) {
            final SpatialCardSizing sizing = new SpatialCardSizing(2f, tv, 48);
            for (final SpatialMode mode : SpatialMode.values()) {
                for (final int width : new int[] {1, 64, 320, 1920}) {
                    for (final int height : new int[] {1, 160, 512, 1080}) {
                        final int cardWidth = sizing.computeCardWidthPx(mode, width, height);
                        if (mode == SpatialMode.CARD_DECK && !tv && width <= height) {
                            assertThat(cardWidth).isZero();
                        } else {
                            assertThat(cardWidth).isBetween(1, width);
                        }
                        assertThat(sizing.computeCardHeightPx(mode, height)).isBetween(1, height);
                    }
                }
            }
        }
    }
}
