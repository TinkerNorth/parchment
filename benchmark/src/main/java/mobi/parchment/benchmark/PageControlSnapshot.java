// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.view.accessibility.AccessibilityNodeInfo;
import androidx.recyclerview.widget.RecyclerView;
import java.lang.reflect.Field;
import java.util.Collection;
import mobi.parchment.widget.adapterview.AdapterViewManager;
import org.json.JSONException;
import org.json.JSONObject;

final class PageControlSnapshot {
    private PageControlSnapshot() {}

    static void record(final Surface surface, final JSONObject result) throws JSONException {
        result.put("visible_accessible_cards", visibleAccessibleCards(surface));
        try {
            if (surface instanceof PageSurface) {
                recordPages(((PageSurface) surface).view(), result);
            } else {
                final BenchmarkActivity.BenchPattern grid =
                        (BenchmarkActivity.BenchPattern) surface.view();
                recordCache(grid.mRecycler, result);
            }
        } catch (final ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot inspect the benchmark recycler", failure);
        }
    }

    static int visibleAccessibleCards(final Surface surface) {
        final int width = surface.view().getWidth();
        int count = 0;
        for (int index = 0; index < surface.cardCount(); index++) {
            final Cards.Card tile = surface.cardAt(index);
            final int left = surface.cardLeft(tile);
            if (left >= width || left + tile.getWidth() <= 0) continue;
            final AccessibilityNodeInfo node = tile.createAccessibilityNodeInfo();
            final String label =
                    surface.mCards.mStyled
                            ? StyledListing.listingText(tile.mPosition, tile.mRevision)
                            : Integer.toString(tile.mPosition);
            if (tile.isImportantForAccessibility()
                    && node.isScreenReaderFocusable()
                    && label.contentEquals(node.getContentDescription())) count++;
        }
        return count;
    }

    private static void recordPages(final RecyclerView list, final JSONObject result)
            throws ReflectiveOperationException, JSONException {
        final Object recycler = field(list, "mRecycler");
        final int cached = entries(recycler, "mCachedViews").size();
        final int pooled = list.getRecycledViewPool().getRecycledViewCount(0);
        result.put("bound_cards", cached * Cards.TILES_PER_PAGE);
        result.put("scrap_cards", pooled * Cards.TILES_PER_PAGE);
        for (int index = 0; index < list.getChildCount(); index++) {
            if (list.getChildAt(index).isImportantForAccessibility()) {
                throw new IllegalStateException("A page wrapper exposed an additional node");
            }
        }
    }

    static void recordCache(final AdapterViewManager manager, final JSONObject result)
            throws ReflectiveOperationException, JSONException {
        // Through 3.1 the manager held both lists. Newer builds split their ownership
        // across the bound cache and scrap registry. A supplied AAR can use either layout.
        final Object scrap = field(manager, "mScrap");
        final boolean direct = scrap instanceof Collection<?>;
        final Object cache = direct ? manager : field(manager, "mCache");
        final Collection<?> pools = direct ? (Collection<?>) scrap : entries(scrap, "mScrap");
        int count = 0;
        for (final Object pool : pools) {
            count += entries(pool, "mViews").size();
        }
        result.put("bound_cards", entries(cache, "mBound").size());
        result.put("scrap_cards", count);
    }

    private static Collection<?> entries(final Object instance, final String name)
            throws ReflectiveOperationException {
        return (Collection<?>) field(instance, name);
    }

    private static Object field(final Object instance, final String name)
            throws ReflectiveOperationException {
        // The pattern bridge inherits the manager's fields.
        final Class<?> owner =
                instance instanceof AdapterViewManager
                        ? AdapterViewManager.class
                        : instance.getClass();
        final Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(instance);
    }
}
