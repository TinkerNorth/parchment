// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.robolectric.Shadows.shadowOf;

import android.content.Intent;
import android.view.View;
import mobi.parchment.data.AtlasPair;
import mobi.parchment.data.SampleDestination;
import mobi.parchment.playground.PlaygroundOptions;
import mobi.parchment.playground.Preset;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;

@RunWith(RobolectricTestRunner.class)
public final class SampleNavigatorTest {
    @Test
    public void incompleteCustomDestinationsAreRejectedBeforeNavigation() {
        assertThatThrownBy(() -> SampleDestination.atlasSetup(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("options");
        assertThatThrownBy(() -> SampleDestination.demo((PlaygroundOptions) null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("options");
        assertThatThrownBy(() -> SampleDestination.atlas((AtlasPair) null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("pair");
    }

    @Test
    public void onlyConfiguredDestinationsExposeOptions() {
        final PlaygroundOptions options = Preset.listView.getOptions();
        assertThat(SampleDestination.atlasSetup(options).requireOptions()).isSameAs(options);
        assertThat(SampleDestination.demo(options).requireOptions()).isSameAs(options);
        assertThatThrownBy(() -> SampleDestination.demo(Preset.listView).requireOptions())
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    public void repeatedLaunchesOfOneCatalogCardHaveIndependentExtras() {
        final ActivityController<CatalogActivity> controller = GalleryDriver.search();
        try {
            final CatalogActivity catalog = controller.get();
            final Preset preset = Preset.viewPager;
            final String title = catalog.getString(preset.getTitleResourceId());
            final View card = GalleryDriver.card(catalog, title);
            assertThat(card.performClick()).isTrue();
            final Intent first = shadowOf(catalog).getNextStartedActivity();
            first.putExtra("preset", Preset.gridView.name());

            assertThat(card.performClick()).isTrue();
            final Intent second = shadowOf(catalog).getNextStartedActivity();
            assertThat(second.getStringExtra("preset")).isEqualTo(preset.name());
            assertThat(second.getComponent().getClassName())
                    .isEqualTo(DemoActivity.class.getName());
            assertThat(second).isNotSameAs(first);
        } finally {
            controller.pause().stop().destroy();
        }
    }
}
