// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import static org.assertj.core.api.Assertions.assertThat;

import android.content.Intent;
import android.view.View;
import android.widget.FrameLayout;
import mobi.parchment.widget.adapterview.AdapterViewManager;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.shadows.ShadowLog;

@RunWith(RobolectricTestRunner.class)
public final class BenchmarkCacheReportTest {
    @Test
    public void eachLayerReportsItsOwnRetainedCardsAfterScrolling() throws Exception {
        final boolean legacyStrip =
                "baseline-2.4.0".equals(BuildConfig.ARTIFACT_TRACK)
                        || "baseline-3.0.0".equals(BuildConfig.ARTIFACT_TRACK);
        for (final String arm : new String[] {"foreground", "static", "strip", "isolated"}) {
            final JSONObject row = run("parchment", arm);
            assertThat(row.getString("paired_arm")).isEqualTo(arm);
            checkCounts(row.getJSONObject("foreground_cache"), 2, 1);
            if ("foreground".equals(arm)) {
                assertThat(row.has("background_cache")).isFalse();
            } else if ("static".equals(arm)) {
                checkCounts(row.getJSONObject("background_cache"), 0, 0);
            } else if ("strip".equals(arm) && !legacyStrip) {
                checkCounts(row.getJSONObject("background_cache"), 1, 1);
            } else {
                checkCounts(row.getJSONObject("background_cache"), 2, 0);
            }
        }
    }

    @Test
    public void nativeAndRecyclerPagesReportCachesInCards() throws Exception {
        final JSONObject grid = run("parchment", null);
        final JSONObject pages = run("page", null);
        assertThat(grid.getInt("visible_accessible_cards")).isEqualTo(Cards.TILES_PER_PAGE);
        assertThat(pages.getInt("visible_accessible_cards")).isEqualTo(Cards.TILES_PER_PAGE);
        checkCounts(grid, 1, 0);
        // RecyclerView caches two pages and pools one. Each page holds three cards.
        checkCounts(pages, 2 * Cards.TILES_PER_PAGE, Cards.TILES_PER_PAGE);
    }

    @Test
    public void countingEveryScrapPoolLeavesBothTypesAvailableForReuse() throws Exception {
        final AdapterViewManager manager = new AdapterViewManager();
        final FrameLayout parent = new FrameLayout(RuntimeEnvironment.getApplication());
        final Cards cards = new Cards(true);
        manager.setAdapter(new Cards.PlatformAdapter(cards));
        final int spec = View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY);
        final View[] tiles = new View[6];
        for (int i = 0; i < tiles.length; i++) tiles[i] = manager.getView(parent, i, spec, spec);
        for (final View tile : tiles) manager.recycle(tile);

        // Two large and four small tiles occupy distinct pools.
        checkCounts(snapshot(manager), 0, 6);
        checkCounts(snapshot(manager), 0, 6);
        assertThat(manager.getView(parent, 6, spec, spec)).isIn(tiles[0], tiles[3]);
        checkCounts(snapshot(manager), 0, 5);
        assertThat(manager.getView(parent, 7, spec, spec))
                .isIn(tiles[1], tiles[2], tiles[4], tiles[5]);
        checkCounts(snapshot(manager), 0, 4);
        manager.clearRecycledViews();
        checkCounts(snapshot(manager), 0, 0);
    }

    private static JSONObject snapshot(final AdapterViewManager manager) throws Exception {
        final JSONObject result = new JSONObject();
        PageControlSnapshot.recordCache(manager, result);
        return result;
    }

    private static void checkCounts(final JSONObject cache, final int bound, final int scrap)
            throws Exception {
        assertThat(cache.getInt("bound_cards")).isEqualTo(bound);
        assertThat(cache.getInt("scrap_cards")).isEqualTo(scrap);
    }

    private static JSONObject run(final String engine, final String arm) throws Exception {
        final Intent intent =
                new Intent(RuntimeEnvironment.getApplication(), BenchmarkActivity.class)
                        .putExtra("engine", engine)
                        .putExtra("token", "counts")
                        .putExtra("workload", arm == null ? "jump" : "reverse");
        if (arm == null) intent.putExtra("page_control", true).putExtra("pattern", true);
        else intent.putExtra("paired_arm", arm);
        ShadowLog.clear();
        BenchmarkActivityDriver.run(intent);
        final String marker = "RESULT counts ";
        for (final ShadowLog.LogItem item : ShadowLog.getLogsForTag(TrialLog.TAG)) {
            if (item.msg.startsWith(marker)) {
                return new JSONObject(item.msg.substring(marker.length()));
            }
        }
        throw new AssertionError("Missing cache counts for " + engine + " " + arm);
    }
}
