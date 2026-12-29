// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.util.Size;
import android.util.SparseArray;
import android.widget.ImageView;
import com.bumptech.glide.Glide;
import com.bumptech.glide.RequestBuilder;
import com.bumptech.glide.RequestManager;
import com.bumptech.glide.load.DecodeFormat;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.load.resource.bitmap.DownsampleStrategy;
import com.bumptech.glide.request.target.Target;
import mobi.parchment.sample.R;

public final class CoastImage extends ImageView {
    static final int MAX_CARD_DIMENSION_PX = 1280;
    static final int MAX_BACKDROP_WIDTH_PX = 1920;
    static final int MAX_BACKDROP_HEIGHT_PX = 1080;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final SparseArray<Size> PRINT_SIZES = new SparseArray<>();

    static {
        PRINT_SIZES.put(R.drawable.atlas_light, new Size(480, 724));
        PRINT_SIZES.put(R.drawable.atlas_arch, new Size(510, 724));
        PRINT_SIZES.put(R.drawable.atlas_spruce, new Size(470, 724));
        PRINT_SIZES.put(R.drawable.atlas_wharf, new Size(570, 724));
        PRINT_SIZES.put(R.drawable.atlas_stacks, new Size(482, 724));
        PRINT_SIZES.put(R.drawable.atlas_pool, new Size(724, 2172));
    }

    private static final Framing CENTER = new Framing(1f, 0.5f, 0.5f);
    private static final Framing TOP = new Framing(1f, 0.5f, 0f);
    private static final Framing[] STANDARD = {
        new Framing(1f, 0.5f, 0.4f),
        new Framing(1.65f, 0.5f, 0.17f),
        new Framing(1.65f, 0.5f, 0.75f)
    };
    private static final Framing[][] CLOSEUPS = {
        // Cottage and cliff face at Signal Point.
        {new Framing(2.75f, 0.10f, 0.26f), new Framing(2.75f, 0.87f, 0.63f)},
        // Mist on the left cliff and a curling wave below Fog Arch.
        {new Framing(2.75f, 0.04f, 0.43f), new Framing(2.75f, 0.77f, 0.93f)},
        // Trunks above the headland and whitewater along the shore.
        {new Framing(2.75f, 0.10f, 0.44f), new Framing(2.75f, 0.65f, 0.95f)},
        // Lobster pots beside the red shed and the skiff below the wharf.
        {new Framing(2.75f, 0.10f, 0.56f), new Framing(2.75f, 0.78f, 0.74f)},
        // Landing posts along the left edge and spray at the foot of the spires.
        {new Framing(2.75f, 0f, 0.66f), new Framing(2.75f, 0.84f, 0.50f)}
    };
    private final Matrix mCrop = new Matrix();
    private final Drawable mPlaceholder;
    private Framing mFraming = STANDARD[0];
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

    void show(final int resource, final int member) {
        mBackdrop = false;
        show(resource, STANDARD[member]);
    }

    void showCentered(final int resource) {
        mBackdrop = false;
        show(resource, CENTER);
    }

    void showBackdrop(final int resource) {
        mBackdrop = true;
        show(resource, CENTER);
    }

    void showTop(final int resource) {
        mBackdrop = false;
        show(resource, TOP);
    }

    boolean isArtworkLoaded() {
        if (mArtwork == 0) {
            return true;
        }
        final Drawable drawable = getDrawable();
        return drawable != null
                && drawable != mPlaceholder
                && drawable.getIntrinsicWidth() > 0
                && drawable.getIntrinsicHeight() > 0;
    }

    static Size sourceSize(final int resource) {
        return PRINT_SIZES.get(resource);
    }

    void showScene(final int scene, final int member) {
        mBackdrop = false;
        final Framing framing =
                member < STANDARD.length
                        ? STANDARD[member]
                        : CLOSEUPS[scene][member - STANDARD.length];
        show(AtlasAdapter.PRINTS[scene], framing);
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
        artworkRequest(getContext(), mRequests, mArtwork, sample, mPlaceholder, mBackdrop)
                .into(this);
    }

    static Target<Bitmap> preload(
            final Context context,
            final RequestManager requests,
            final int artwork,
            final int crop,
            final int width,
            final int height) {
        final int sample = decodeSample(artwork, STANDARD[crop], width, height, false);
        return artworkRequest(context, requests, artwork, sample, null, false).preload();
    }

    static int[] computeDecodeDimensions(
            final Context context,
            final int artwork,
            final int viewWidth,
            final int viewHeight,
            final boolean backdrop) {
        final int sample =
                decodeSample(
                        artwork, backdrop ? CENTER : STANDARD[0], viewWidth, viewHeight, backdrop);
        return cappedOverrideDimensions(context, sourceSize(artwork), sample, backdrop);
    }

    private static int decodeSample(
            final int artwork,
            final Framing framing,
            final int width,
            final int height,
            final boolean backdrop) {
        final Size size = sourceSize(artwork);
        final int maxWidth = backdrop ? MAX_BACKDROP_WIDTH_PX : MAX_CARD_DIMENSION_PX;
        final int maxHeight = backdrop ? MAX_BACKDROP_HEIGHT_PX : MAX_CARD_DIMENSION_PX;
        final int boundedWidth = Math.max(1, Math.min(width, maxWidth));
        final int boundedHeight = Math.max(1, Math.min(height, maxHeight));
        final int fit =
                Math.min(
                        size.getWidth() / (int) Math.ceil(boundedWidth * framing.mZoom),
                        size.getHeight() / (int) Math.ceil(boundedHeight * framing.mZoom));
        return Math.max(1, Integer.highestOneBit(fit));
    }

    private static int[] cappedOverrideDimensions(
            final Context context, final Size size, final int sample, final boolean backdrop) {
        int targetWidth = Math.max(1, size.getWidth() / sample);
        int targetHeight = Math.max(1, size.getHeight() / sample);
        if (backdrop || TvMode.isTelevision(context)) {
            final int maxWidth = backdrop ? MAX_BACKDROP_WIDTH_PX : MAX_CARD_DIMENSION_PX;
            final int maxHeight = backdrop ? MAX_BACKDROP_HEIGHT_PX : MAX_CARD_DIMENSION_PX;
            if (targetWidth > maxWidth || targetHeight > maxHeight) {
                final float scale =
                        Math.min((float) maxWidth / targetWidth, (float) maxHeight / targetHeight);
                targetWidth = Math.max(1, Math.round(targetWidth * scale));
                targetHeight = Math.max(1, Math.round(targetHeight * scale));
            }
        }
        return new int[] {targetWidth, targetHeight};
    }

    private static RequestBuilder<Bitmap> artworkRequest(
            final Context context,
            final RequestManager requests,
            final int artwork,
            final int sample,
            final Drawable placeholder,
            final boolean backdrop) {
        final Size size = sourceSize(artwork);
        final int[] override = cappedOverrideDimensions(context, size, sample, backdrop);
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

    private static final class Framing {
        private final float mZoom;
        private final float mAcross;
        private final float mDown;

        private Framing(final float zoom, final float across, final float down) {
            mZoom = zoom;
            mAcross = across;
            mDown = down;
        }
    }
}
