// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.host;

import android.app.Application;
import androidx.annotation.Nullable;

/** Provides one shared audio engine for the lifetime of overlapping TV screens. */
public final class SampleApplication extends Application {
    @Nullable private TvAudioEngine mAudio;

    TvAudioEngine tvAudio() {
        if (mAudio == null || mAudio.isReleased()) {
            mAudio = new TvAudioEngine(this);
        }
        return mAudio;
    }
}
