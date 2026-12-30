// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.data;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.util.Size;
import com.bumptech.glide.RequestBuilder;
import com.bumptech.glide.RequestManager;
import com.bumptech.glide.load.DecodeFormat;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.load.resource.bitmap.DownsampleStrategy;
import mobi.parchment.domain.atlas.AtlasFramingMath;

public final class CoastalImageLoader {
    private CoastalImageLoader() {}

    public static RequestBuilder<Bitmap> artworkRequest(
            final Context context,
            final RequestManager requests,
            final int artwork,
            final int sample,
            final Drawable placeholder,
            final boolean backdrop,
            final boolean isTv) {
        final Size size = CoastalCatalog.sourceSize(artwork);
        final int[] override =
                AtlasFramingMath.cappedOverrideDimensions(
                        isTv, size.getWidth(), size.getHeight(), sample, backdrop);
        final RequestBuilder<Bitmap> request =
                requests.asBitmap()
                        .format(DecodeFormat.PREFER_RGB_565)
                        .placeholder(placeholder)
                        .override(override[0], override[1])
                        .downsample(DownsampleStrategy.AT_LEAST)
                        .dontTransform()
                        .diskCacheStrategy(DiskCacheStrategy.NONE);
        if (ArtworkSource.isHosted()) {
            final RequestBuilder<Bitmap> bundled = request.clone().load(artwork);
            request.diskCacheStrategy(DiskCacheStrategy.DATA).error(bundled);
        }
        return request.load(ArtworkSource.model(context, artwork));
    }
}
