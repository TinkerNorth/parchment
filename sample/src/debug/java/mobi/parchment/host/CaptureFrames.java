// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.host;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.PixelCopy;
import androidx.annotation.MainThread;
import androidx.annotation.Nullable;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Locale;
import java.util.concurrent.ExecutorService;

/** The main looper lends one bitmap first to PixelCopy and then to the JPEG writer. */
@MainThread
final class CaptureFrames {
    private static final int JPEG_QUALITY = 92;
    private static final String LOG_TAG = "CAP";

    private final File mOutputDir;
    private final ExecutorService mWriter;
    private final Runnable mAdvance;
    private final Handler mMain = new Handler(Looper.getMainLooper());
    @Nullable private Bitmap mBitmap;
    private boolean mInFlight;
    private boolean mClosed;
    private int mFrameCount;

    CaptureFrames(final File outputDir, final ExecutorService writer, final Runnable advance) {
        mOutputDir = outputDir;
        mWriter = writer;
        mAdvance = advance;
    }

    int frameCount() {
        return mFrameCount;
    }

    Bitmap begin(final int width, final int height) {
        if (mClosed || mInFlight) {
            throw new IllegalStateException("A capture target is unavailable");
        }
        if (mBitmap == null || mBitmap.getWidth() != width || mBitmap.getHeight() != height) {
            recycle();
            mBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        }
        mInFlight = true;
        return mBitmap;
    }

    void copied(final int result) {
        if (mClosed) {
            complete(false);
            return;
        }
        if (result != PixelCopy.SUCCESS) {
            Log.w(LOG_TAG, "PixelCopy failed (" + result + ") at frame " + mFrameCount);
            complete(false);
            return;
        }
        final File frame = new File(mOutputDir, String.format(Locale.US, "%04d.jpg", mFrameCount));
        mWriter.execute(new WriteFrame(frame, mBitmap, mMain, this));
    }

    void close() {
        mClosed = true;
        if (!mInFlight) {
            recycle();
            mWriter.shutdown();
        }
    }

    private void complete(final boolean written) {
        mInFlight = false;
        if (mClosed) {
            close();
            return;
        }
        if (written) {
            mFrameCount++;
        }
        mAdvance.run();
    }

    private void recycle() {
        if (mBitmap != null) {
            mBitmap.recycle();
            mBitmap = null;
        }
    }

    private static final class WriteFrame implements Runnable {
        private final File mFile;
        private final Bitmap mTarget;
        private final Handler mMain;
        private final CaptureFrames mOwner;

        WriteFrame(
                final File file,
                final Bitmap target,
                final Handler main,
                final CaptureFrames owner) {
            mFile = file;
            mTarget = target;
            mMain = main;
            mOwner = owner;
        }

        @Override
        public void run() {
            final boolean written = write();
            mMain.post(new WriteFinished(mOwner, written));
        }

        private boolean write() {
            try (FileOutputStream out = new FileOutputStream(mFile)) {
                return mTarget.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out);
            } catch (final IOException error) {
                Log.e(LOG_TAG, "Failed writing " + mFile.getName(), error);
                return false;
            }
        }
    }

    private static final class WriteFinished implements Runnable {
        private final CaptureFrames mOwner;
        private final boolean mWritten;

        WriteFinished(final CaptureFrames owner, final boolean written) {
            mOwner = owner;
            mWritten = written;
        }

        @Override
        public void run() {
            mOwner.complete(mWritten);
        }
    }
}
