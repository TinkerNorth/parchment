// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.app.Activity;
import android.text.StaticLayout;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class HeavyCardParityTest {
    @Test
    public void allEnginesDrawSameThreeAccessibleListingsAtBothJumpDestinations() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final Surface parchment = new Surface.Parchment(activity, new Cards(true), 6);
        final Surface standard = new Surface.AndroidX(activity, new Cards(true));
        final Surface pages = new PageSurface(activity, new Cards(true));
        final String[] reference = snapshots(parchment, activity);
        final String[] grid = snapshots(standard, activity);
        final String[] page = snapshots(pages, activity);
        assertNotEquals(reference[0], reference[1]);
        for (int index = 0; index < 2; index++) {
            assertEquals(reference[index], grid[index]);
            assertEquals(reference[index], page[index]);
        }
    }

    private static String[] snapshots(final Surface surface, final Activity activity) {
        final FrameLayout host = new FrameLayout(activity);
        host.addView(surface.view(), new FrameLayout.LayoutParams(Cards.PAGE, Cards.BREADTH));
        activity.setContentView(host);
        layout(host);
        return new String[] {snapshot(surface, host, 900), snapshot(surface, host, 60)};
    }

    private static String snapshot(final Surface surface, final FrameLayout host, final int position) {
        surface.jump(position);
        layout(host);
        surface.checkGeometry();
        assertEquals(position * Cards.UNIT, surface.offset());
        assertEquals(3, PageControlSnapshot.visibleAccessibleCards(surface));
        assertTrue(surface.mCards.mBinds > 0);
        assertTrue(surface.mCards.mRichTextNs >= surface.mCards.mMaxRichTextNs);
        assertTrue(surface.mCards.mMaxRichTextNs > 0);
        return VisiblePixels.digest(surface);
    }

    @Test
    public void rebindingOneLiveTileReleasesItsPreviousTextLayouts() throws Exception {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout host = new FrameLayout(activity);
        final Cards cards = new Cards(true);
        final Cards.Card tile = cards.create(host, 0, false);
        final View listing = tile.getChildAt(0);
        final Field currentLayout = listing.getClass().getDeclaredField("mLayout");
        currentLayout.setAccessible(true);
        final List<WeakReference<StaticLayout>> previous = new ArrayList<>();
        for (int index = 0; index < 100; index++) {
            cards.bind(tile, index * 3);
            previous.add(new WeakReference<>((StaticLayout) currentLayout.get(listing)));
        }
        cards.bind(tile, 300);
        for (int attempt = 0; attempt < 8; attempt++) {
            System.gc();
            System.runFinalization();
            if (countLive(previous) == 0) break;
        }
        assertEquals(0, countLive(previous));
        final StaticLayout displayed = (StaticLayout) currentLayout.get(listing);
        assertEquals(Cards.listingText(300, 0), displayed.getText().toString());
    }

    private static int countLive(final List<WeakReference<StaticLayout>> layouts) {
        int live = 0;
        for (final WeakReference<StaticLayout> layout : layouts) {
            if (layout.get() != null) live++;
        }
        return live;
    }

    @Test
    public void hiddenTextOrWrongLabelIsDetected() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final Surface surface = new PageSurface(activity, new Cards(true));
        snapshots(surface, activity);
        final Cards.Card card = surface.firstVisible();
        card.setContentDescription("stale label");
        assertEquals(2, PageControlSnapshot.visibleAccessibleCards(surface));
        final View listing = ((ViewGroup) card).getChildAt(0);
        listing.setVisibility(View.INVISIBLE);
        try {
            VisiblePixels.digest(surface);
            fail("Hidden card contents produced a valid digest");
        } catch (final IllegalStateException expected) {
            assertTrue(expected.getMessage().startsWith("Visible tile has no rendered text"));
        }
    }

    private static void layout(final View view) {
        final int mode = View.MeasureSpec.EXACTLY;
        view.measure(View.MeasureSpec.makeMeasureSpec(Cards.PAGE, mode),
                View.MeasureSpec.makeMeasureSpec(Cards.BREADTH, mode));
        view.layout(0, 0, Cards.PAGE, Cards.BREADTH);
    }
}
