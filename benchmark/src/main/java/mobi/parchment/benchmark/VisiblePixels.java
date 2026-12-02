// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.ColorDrawable;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

final class VisiblePixels {
    private VisiblePixels() {}

    static String digest(final Surface surface) {
        final int width = surface.view().getWidth();
        final int height = surface.view().getHeight();
        final Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        try {
            final Canvas canvas = new Canvas(bitmap);
            for (int index = 0; index < surface.cardCount(); index++) {
                final Cards.Card card = surface.cardAt(index);
                final int left = surface.cardLeft(card);
                final int top = surface.cardTop(card);
                if (left >= width || left + card.getWidth() <= 0) continue;
                final int save = canvas.save();
                canvas.translate(left, top);
                card.draw(canvas);
                canvas.restoreToCount(save);
                requireRenderedText(bitmap, card, left, top);
            }
            final int[] pixels = new int[width * height];
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height);
            final ByteBuffer bytes = ByteBuffer.allocate(pixels.length * Integer.BYTES);
            bytes.asIntBuffer().put(pixels);
            return hexadecimal(MessageDigest.getInstance("SHA-256").digest(bytes.array()));
        } catch (final NoSuchAlgorithmException failure) {
            throw new IllegalStateException(failure);
        } finally {
            bitmap.recycle();
        }
    }

    private static void requireRenderedText(
            final Bitmap bitmap, final Cards.Card card, final int left, final int top) {
        final int background = ((ColorDrawable) card.getBackground()).getColor();
        final int start = Math.max(0, left);
        final int end = Math.min(bitmap.getWidth(), left + card.getWidth());
        final int bottom = Math.min(bitmap.getHeight(), top + card.getHeight());
        for (int y = Math.max(0, top); y < bottom; y++) {
            for (int x = start; x < end; x++) {
                if (bitmap.getPixel(x, y) != background) return;
            }
        }
        throw new IllegalStateException("Visible tile has no rendered text at " + card.mPosition);
    }

    private static String hexadecimal(final byte[] bytes) {
        final StringBuilder result = new StringBuilder(bytes.length * 2);
        for (final byte value : bytes) {
            result.append(Character.forDigit((value & 0xff) >>> 4, 16));
            result.append(Character.forDigit(value & 0x0f, 16));
        }
        return result.toString();
    }
}
