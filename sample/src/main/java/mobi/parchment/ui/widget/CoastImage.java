// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.widget;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.util.Size;
import android.widget.ImageView;
import com.bumptech.glide.Glide;
import com.bumptech.glide.RequestManager;
import com.bumptech.glide.request.target.Target;
import mobi.parchment.data.CoastalCatalog;
import mobi.parchment.data.CoastalCatalog.Framing;
import mobi.parchment.data.CoastalImageLoader;
import mobi.parchment.domain.atlas.AtlasFramingMath;
import mobi.parchment.host.ArtworkReadiness;
import mobi.parchment.host.TvMode;
import mobi.parchment.sample.R;

public final class CoastImage extends ImageView implements ArtworkReadiness {
    public static final int MAX_CARD_DIMENSION_PX = AtlasFramingMath.MAX_CARD_DIMENSION_PX;
    public static final int MAX_BACKDROP_WIDTH_PX = AtlasFramingMath.MAX_BACKDROP_WIDTH_PX;
    public static final int MAX_BACKDROP_HEIGHT_PX = AtlasFramingMath.MAX_BACKDROP_HEIGHT_PX;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private final Matrix mCrop = new Matrix();
    private final Drawable mPlaceholder;
    private Framing mFraming = CoastalCatalog.standard(0);
    private int mArtwork;
    private int mRequestedArtwork;
    private int mRequestedSample;
    private boolean mBackdrop;
    private RequestManager mRequests;
    private final Runnable mClearDetached = new ClearDetached(this);
    private boolean mMeasuredFlexibly;
    private boolean mChangingFixedArtwork;

    public CoastImage(final Context context, final AttributeSet attrs) {
        super(context, attrs);
        mPlaceholder = context.getDrawable(R.drawable.coast_print_placeholder);
        setScaleType(ScaleType.MATRIX);
    }

    public void show(final int resource, final int member) {
        mBackdrop = false;
        show(resource, CoastalCatalog.standard(member));
    }

    public void showCentered(final int resource) {
        mBackdrop = false;
        show(resource, CoastalCatalog.CENTER);
    }

    public void showBackdrop(final int resource) {
        mBackdrop = true;
        show(resource, CoastalCatalog.CENTER);
    }

    public void showTop(final int resource) {
        mBackdrop = false;
        show(resource, CoastalCatalog.TOP);
    }

    @Override
    public boolean isArtworkLoaded() {
        if (mArtwork == 0) {
            return true;
        }
        final Drawable drawable = getDrawable();
        return drawable != null
                && drawable != mPlaceholder
                && drawable.getIntrinsicWidth() > 0
                && drawable.getIntrinsicHeight() > 0;
    }

    public static Size sourceSize(final int resource) {
        return CoastalCatalog.sourceSize(resource);
    }

    public void showScene(final int scene, final int member) {
        mBackdrop = false;
        final Framing framing = CoastalCatalog.framing(scene, member);
        show(CoastalCatalog.artwork(scene), framing);
    }

    private void show(final int resource, final Framing framing) {
        mArtwork = resource;
        mFraming = framing;
        requestArtwork(getWidth(), getHeight());
        crop();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (mRequests != null) MAIN.removeCallbacks(mClearDetached);
        // A recycled pattern tile has its new measurement before its old layout bounds change.
        requestArtwork(getMeasuredWidth(), getMeasuredHeight());
    }

    @Override
    protected void onDetachedFromWindow() {
        if (mRequests != null) MAIN.post(mClearDetached);
        super.onDetachedFromWindow();
    }

    private static final class ClearDetached implements Runnable {
        private final CoastImage mImage;

        ClearDetached(final CoastImage image) {
            mImage = image;
        }

        @Override
        public void run() {
            if (mImage.isAttachedToWindow() || mImage.mRequests == null) return;
            mImage.mRequests.clear(mImage);
            mImage.mRequests = null;
            mImage.mRequestedArtwork = 0;
        }
    }

    @Override
    protected void onSizeChanged(
            final int width, final int height, final int oldWidth, final int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        requestArtwork(width, height);
        crop();
    }

    private void requestArtwork(final int width, final int height) {
        if (mArtwork == 0 || !isAttachedToWindow() || width <= 0 || height <= 0) return;
        final int sample = decodeSample(mArtwork, mFraming, width, height, mBackdrop);
        if (mRequestedArtwork == mArtwork && mRequestedSample <= sample) return;
        mRequestedArtwork = mArtwork;
        mRequestedSample = sample;
        if (mRequests == null) mRequests = Glide.with(this);
        CoastalImageLoader.artworkRequest(
                        getContext(),
                        mRequests,
                        mArtwork,
                        sample,
                        mPlaceholder,
                        mBackdrop,
                        TvMode.isTelevision(getContext()))
                .into(this);
    }

    public static Target<Bitmap> preload(
            final Context context,
            final RequestManager requests,
            final int artwork,
            final int crop,
            final int width,
            final int height) {
        final int sample =
                decodeSample(artwork, CoastalCatalog.standard(crop), width, height, false);
        return CoastalImageLoader.artworkRequest(
                        context,
                        requests,
                        artwork,
                        sample,
                        null,
                        false,
                        TvMode.isTelevision(context))
                .preload();
    }

    public static int[] computeDecodeDimensions(
            final Context context,
            final int artwork,
            final int viewWidth,
            final int viewHeight,
            final boolean backdrop) {
        final int sample =
                decodeSample(
                        artwork,
                        backdrop ? CoastalCatalog.CENTER : CoastalCatalog.standard(0),
                        viewWidth,
                        viewHeight,
                        backdrop);
        final Size size = sourceSize(artwork);
        return AtlasFramingMath.cappedOverrideDimensions(
                TvMode.isTelevision(context), size.getWidth(), size.getHeight(), sample, backdrop);
    }

    private static int decodeSample(
            final int artwork,
            final Framing framing,
            final int width,
            final int height,
            final boolean backdrop) {
        final Size size = sourceSize(artwork);
        return AtlasFramingMath.decodeSample(
                size.getWidth(), size.getHeight(), framing.mZoom, width, height, backdrop);
    }

    @Override
    protected void onMeasure(final int widthSpec, final int heightSpec) {
        // A parent can first ask for an intrinsic size and then measure the same child exactly.
        if (MeasureSpec.getMode(widthSpec) != MeasureSpec.EXACTLY
                || MeasureSpec.getMode(heightSpec) != MeasureSpec.EXACTLY) {
            mMeasuredFlexibly = true;
        }
        super.onMeasure(widthSpec, heightSpec);
    }

    @Override
    public void setImageDrawable(final Drawable drawable) {
        mChangingFixedArtwork =
                mArtwork != 0
                        && !mMeasuredFlexibly
                        && getMeasuredWidth() > 0
                        && getMeasuredHeight() > 0;
        try {
            super.setImageDrawable(drawable);
        } finally {
            mChangingFixedArtwork = false;
        }
        crop();
    }

    @Override
    public void requestLayout() {
        if (!mChangingFixedArtwork) super.requestLayout();
    }

    private void crop() {
        final Drawable print = getDrawable();
        if (mArtwork == 0 || print == null || getWidth() == 0 || getHeight() == 0) return;
        final int width = print.getIntrinsicWidth();
        final int height = print.getIntrinsicHeight();
        // ImageView already fits an intrinsic-size-free placeholder to the content bounds.
        if (width <= 0 || height <= 0) {
            setImageMatrix(null);
            return;
        }
        final float cover = Math.max((float) getWidth() / width, (float) getHeight() / height);
        final float scale = cover * mFraming.mZoom;
        final float offsetX = (getWidth() - width * scale) * mFraming.mAcross;
        final float offsetY = (getHeight() - height * scale) * mFraming.mDown;
        mCrop.setScale(scale, scale);
        mCrop.postTranslate(offsetX, offsetY);
        setImageMatrix(mCrop);
    }
}
