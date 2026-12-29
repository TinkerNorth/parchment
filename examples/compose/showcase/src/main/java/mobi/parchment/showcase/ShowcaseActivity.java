// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase;

import android.os.Bundle;
import android.util.SparseBooleanArray;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import androidx.activity.ComponentActivity;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import mobi.parchment.showcase.data.CoastalArtworkCache;

/** Platform entry point. The activity owns the cache for exactly one window lifetime. */
public final class ShowcaseActivity extends ComponentActivity {
    public static final String EXTRA_SCREEN = "showcase_screen";
    public static final String EXTRA_ENGINE = "showcase_engine";
    public static final String EXTRA_LOAD_STATE = "showcase_load_state";
    public static final String EXTRA_SPATIAL_MODE = "showcase_spatial_mode";
    public static final String EXTRA_PHOTO_MODE = "showcase_photo_mode";
    public static final String EXTRA_CAROUSEL_PRESET = "showcase_carousel_preset";
    public static final String EXTRA_CAROUSEL_VERTICAL = "showcase_carousel_vertical";
    public static final String EXTRA_CAROUSEL_CIRCULAR = "showcase_carousel_circular";
    public static final String EXTRA_CAROUSEL_AUTOPLAY = "showcase_carousel_autoplay";
    public static final String EXTRA_FOLD_POSTURE = "showcase_fold_posture";
    public static final String EXTRA_STAGE_ONLY = "showcase_stage_only";
    public static final String EXTRA_TV_MODE = "showcase_tv_mode";

    private final SparseBooleanArray mHandledBackKeys = new SparseBooleanArray();
    private CoastalArtworkCache mArtworkCache;

    @Override
    protected void onCreate(@Nullable final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mArtworkCache = ShowcaseContent.install(this);
    }

    @NonNull
    CoastalArtworkCache getArtworkCache() {
        return mArtworkCache;
    }

    @Override
    public void onWindowFocusChanged(final boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus) {
            mHandledBackKeys.clear();
        }
    }

    void installRoot(@NonNull final View root) {
        final InputHost host = new InputHost();
        host.addView(root);
        setContentView(host);
    }

    private static boolean isBackKey(final int code) {
        return code == KeyEvent.KEYCODE_ESCAPE || code == KeyEvent.KEYCODE_BUTTON_B;
    }

    /** Handle unclaimed shortcuts even when focus is between the stage and the drawer. */
    @Override
    public boolean onKeyDown(final int code, @NonNull final KeyEvent event) {
        if (!isBackKey(code)) {
            return super.onKeyDown(code, event);
        }
        if (event.getRepeatCount() > 0) {
            return mHandledBackKeys.get(code);
        }
        mHandledBackKeys.delete(code);
        if (!getOnBackPressedDispatcher().hasEnabledCallbacks()) {
            return super.onKeyDown(code, event);
        }
        getOnBackPressedDispatcher().onBackPressed();
        mHandledBackKeys.put(code, true);
        return true;
    }

    @Override
    public boolean onKeyUp(final int code, @NonNull final KeyEvent event) {
        return finishBackKey(code) || super.onKeyUp(code, event);
    }

    private boolean finishBackKey(final int code) {
        if (!mHandledBackKeys.get(code)) {
            return false;
        }
        mHandledBackKeys.delete(code);
        return true;
    }

    /** Keep a matched pair consumed when a focused card or modal vanishes on key down. */
    private final class InputHost extends FrameLayout {
        InputHost() {
            super(ShowcaseActivity.this);
        }

        @Override
        public boolean dispatchKeyEvent(@NonNull final KeyEvent event) {
            final int code = event.getKeyCode();
            if (!isBackKey(code)) {
                return super.dispatchKeyEvent(event);
            }
            if (event.getAction() == KeyEvent.ACTION_UP) {
                return finishBackKey(code) || super.dispatchKeyEvent(event);
            }
            if (event.getAction() != KeyEvent.ACTION_DOWN) {
                return super.dispatchKeyEvent(event);
            }
            if (event.getRepeatCount() > 0 && mHandledBackKeys.get(code)) {
                return true;
            }
            final boolean handled = super.dispatchKeyEvent(event);
            mHandledBackKeys.put(code, handled);
            return handled;
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        mArtworkCache.resume();
    }

    @Override
    public void onTrimMemory(final int level) {
        super.onTrimMemory(level);
        mArtworkCache.onTrimMemory(level);
    }

    /** API 34 and earlier can deliver this callback in place of a trim notification. */
    @Deprecated
    @Override
    public void onLowMemory() {
        super.onLowMemory();
        mArtworkCache.clear();
    }

    @Override
    protected void onDestroy() {
        getWindow().getDecorView().setTag(R.id.showcase_artwork_cache, null);
        getWindow().getDecorView().setTag(R.id.showcase_audio, null);
        mArtworkCache.close();
        super.onDestroy();
    }
}
