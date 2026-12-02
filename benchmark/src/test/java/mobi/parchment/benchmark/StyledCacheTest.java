// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import static org.assertj.core.api.Assertions.assertThat;

import android.content.res.Configuration;
import android.graphics.Color;
import java.util.Locale;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

@RunWith(RobolectricTestRunner.class)
public final class StyledCacheTest {
    @Test
    public void hitsReuseOnlyTheSameItemRevisionWidthStyleAndConfiguration() {
        final StyledListing.Cache cache = new StyledListing.Cache(6);
        final Configuration config =
                new Configuration(
                        RuntimeEnvironment.getApplication().getResources().getConfiguration());
        final StyledListing.Style normal = StyledListing.DEFAULT_STYLE;
        final Object original = cache.obtain(900, 0, 128, normal, config);
        assertThat(cache.obtain(900, 0, 128, normal, config)).isSameAs(original);
        assertThat(cache.obtain(60, 0, 128, normal, config)).isNotSameAs(original);
        assertThat(cache.obtain(900, 1, 128, normal, config)).isNotSameAs(original);
        assertThat(cache.obtain(900, 0, 64, normal, config)).isNotSameAs(original);
        final StyledListing.Style alternate =
                new StyledListing.Style(12, Color.BLACK, Locale.FRENCH);
        assertThat(cache.obtain(900, 0, 128, alternate, config)).isNotSameAs(original);
        config.fontScale += .25f;
        assertThat(cache.obtain(900, 0, 128, normal, config)).isNotSameAs(original);
        assertThat(cache.size()).isEqualTo(1);
    }

    @Test
    public void leastRecentlyUsedLayoutIsEvictedAndZeroCapacityBuildsEveryTime() {
        final Configuration config =
                RuntimeEnvironment.getApplication().getResources().getConfiguration();
        final StyledListing.Style style = StyledListing.DEFAULT_STYLE;
        final StyledListing.Cache cache = new StyledListing.Cache(2);
        final Object first = cache.obtain(0, 0, 64, style, config);
        final Object second = cache.obtain(1, 0, 64, style, config);
        assertThat(cache.obtain(0, 0, 64, style, config)).isSameAs(first);
        cache.obtain(2, 0, 64, style, config);
        assertThat(cache.obtain(1, 0, 64, style, config)).isNotSameAs(second);
        assertThat(cache.size()).isEqualTo(2);
        final StyledListing.Cache off = new StyledListing.Cache(0);
        final Object once = off.obtain(0, 0, 64, style, config);
        assertThat(off.obtain(0, 0, 64, style, config)).isNotSameAs(once);
        assertThat(off.size()).isZero();
    }
}
