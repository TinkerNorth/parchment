// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import androidx.test.core.app.ApplicationProvider;
import java.util.Arrays;
import mobi.parchment.data.ArtworkSource;
import mobi.parchment.sample.BuildConfig;
import mobi.parchment.sample.R;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class ArtworkSourceTest {
    @Test
    public void onlyUsbBuildsRequestNetworkAccessAndUseTheLocalServer() throws Exception {
        final Context context = ApplicationProvider.getApplicationContext();
        final String[] permissions =
                context.getPackageManager()
                        .getPackageInfo(
                                context.getPackageName(),
                                PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS))
                        .requestedPermissions;
        final boolean internet =
                permissions != null
                        && Arrays.asList(permissions).contains(Manifest.permission.INTERNET);
        assertThat(internet).isEqualTo(BuildConfig.USB_ARTWORK);
        assertThat(ArtworkSource.model(context, R.drawable.atlas_pool))
                .isEqualTo(
                        BuildConfig.USB_ARTWORK
                                ? "http://127.0.0.1:8734/atlas_pool.webp"
                                : (Object) R.drawable.atlas_pool);
    }
}
