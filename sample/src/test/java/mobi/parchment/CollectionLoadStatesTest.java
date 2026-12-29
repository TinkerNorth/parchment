// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;
import android.widget.Spinner;
import android.widget.TextView;
import java.time.Duration;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.CoastAdapter;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;

@RunWith(RobolectricTestRunner.class)
public final class CollectionLoadStatesTest {

    @Test
    public void theCatalogOpensTheExampleAndRetryLoadsTheFailedRequest() {
        final CatalogActivity menu = GalleryDriver.topic("Data & recycling");
        GalleryDriver.card(menu, "Collection load states").performClick();
        final ActivityController<CollectionLoadStatesActivity> screen =
                Robolectric.buildActivity(
                                CollectionLoadStatesActivity.class,
                                shadowOf(menu).getNextStartedActivity())
                        .setup();
        assertEmpty(screen.get(), R.string.load_empty);
        request(screen.get(), 2);
        assertEmpty(screen.get(), R.string.load_loading);
        assertThat(screen.get().findViewById(R.id.load_request).isEnabled()).isFalse();
        finishRequest();
        assertEmpty(screen.get(), R.string.load_failed);
        assertThat(screen.get().findViewById(R.id.load_retry).isShown()).isTrue();
        screen.get().<Spinner>findViewById(R.id.load_response).setSelection(1);
        screen.get().findViewById(R.id.load_retry).performClick();
        assertEmpty(screen.get(), R.string.load_loading);
        assertThat(screen.get().findViewById(R.id.load_retry).isShown()).isFalse();
        finishRequest();
        assertPrints(screen.get());
    }

    @Test
    public void refreshingKeepsTheRowsAndOnlyASuccessfulEmptyResponseRemovesThem() {
        final CollectionLoadStatesActivity screen =
                Robolectric.buildActivity(CollectionLoadStatesActivity.class).setup().get();
        request(screen, 0);
        finishRequest();
        assertPrints(screen);
        final ListView<?> list = screen.findViewById(R.id.parchment_view);
        final Object oldAdapter = list.getAdapter();
        request(screen, 2);
        assertRetained(screen, oldAdapter, R.string.load_refreshing);
        finishRequest();
        assertRetained(screen, oldAdapter, R.string.load_refresh_failed);
        request(screen, 1);
        assertRetained(screen, oldAdapter, R.string.load_refreshing);
        finishRequest();
        assertEmpty(screen, R.string.load_empty);
        assertThat(screen.findViewById(R.id.load_retry).isShown()).isFalse();
    }

    @Test
    public void rotatingWithAnOutstandingRetryRestartsTheSameAttempt() {
        final ActivityController<CollectionLoadStatesActivity> screen =
                Robolectric.buildActivity(CollectionLoadStatesActivity.class).setup();
        request(screen.get(), 2);
        finishRequest();
        screen.recreate();
        assertEmpty(screen.get(), R.string.load_failed);
        screen.get().findViewById(R.id.load_retry).performClick();
        screen.recreate();
        assertEmpty(screen.get(), R.string.load_loading);
        finishRequest();
        assertPrints(screen.get());
        screen.recreate();
        assertPrints(screen.get());
    }

    private static void request(final CollectionLoadStatesActivity screen, final int response) {
        screen.<Spinner>findViewById(R.id.load_response).setSelection(response);
        screen.findViewById(R.id.load_request).performClick();
    }

    private static void finishRequest() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
    }

    private static void assertEmpty(final CollectionLoadStatesActivity screen, final int message) {
        final ListView<?> list = screen.findViewById(R.id.parchment_view);
        assertThat(list.getCount()).isZero();
        assertThat(list.isShown()).isFalse();
        final TextView empty = screen.findViewById(R.id.load_empty_status);
        assertThat(empty.isShown()).isTrue();
        assertThat(empty.getText().toString()).isEqualTo(screen.getString(message));
        assertThat(screen.findViewById(R.id.load_banner).isShown()).isFalse();
    }

    private static void assertPrints(final CollectionLoadStatesActivity screen) {
        final ListView<?> list = screen.findViewById(R.id.parchment_view);
        assertThat(list.isShown()).isTrue();
        assertThat(list.getCount()).isEqualTo(CoastAdapter.itemCount());
        assertThat(screen.findViewById(R.id.load_empty_status).isShown()).isFalse();
        assertThat(screen.findViewById(R.id.load_banner).isShown()).isFalse();
        assertThat(screen.findViewById(R.id.load_retry).isShown()).isFalse();
    }

    private static void assertRetained(
            final CollectionLoadStatesActivity screen, final Object adapter, final int message) {
        final ListView<?> list = screen.findViewById(R.id.parchment_view);
        assertThat(list.isShown()).isTrue();
        assertThat(list.getAdapter()).isSameAs(adapter);
        assertThat(list.getCount()).isEqualTo(CoastAdapter.itemCount());
        final TextView banner = screen.findViewById(R.id.load_banner);
        assertThat(banner.isShown()).isTrue();
        assertThat(banner.getText().toString()).isEqualTo(screen.getString(message));
        assertThat(screen.findViewById(R.id.load_empty_status).isShown()).isFalse();
    }
}
