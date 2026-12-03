// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.widget.ImageView;

public final class CoastImage extends ImageView {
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
    private Framing mFraming = STANDARD[0];

    public CoastImage(final Context context, final AttributeSet attrs) {
        super(context, attrs);
        setScaleType(ScaleType.MATRIX);
    }

    void show(final int resource, final int member) {
        show(resource, STANDARD[member]);
    }

    void showScene(final int scene, final int member) {
        final Framing framing =
                member < STANDARD.length
                        ? STANDARD[member]
                        : CLOSEUPS[scene][member - STANDARD.length];
        show(AtlasAdapter.PRINTS[scene], framing);
    }

    private void show(final int resource, final Framing framing) {
        mFraming = framing;
        setImageResource(resource);
        crop();
    }

    @Override
    protected void onSizeChanged(
            final int width, final int height, final int oldWidth, final int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        crop();
    }

    private void crop() {
        final Drawable print = getDrawable();
        if (print == null || getWidth() == 0 || getHeight() == 0) return;
        final int width = print.getIntrinsicWidth();
        final int height = print.getIntrinsicHeight();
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
