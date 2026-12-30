// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.host;

import android.app.ActionBar;
import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.util.SparseBooleanArray;
import android.view.KeyEvent;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.LayoutRes;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.core.graphics.Insets;
import androidx.core.view.OnApplyWindowInsetsListener;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import com.bumptech.glide.Glide;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.AsyncPoolWarmer;
import mobi.parchment.widget.adapterview.SharedRowPool;

/** Owns screen resources for both the phone and television versions of each sample. */
public abstract class BaseSampleActivity extends Activity {
    // Android 21–33 sends these levels while the application is still in the foreground.
    private static final int RUNNING_LOW = 10;
    private static final int RUNNING_CRITICAL = 15;

    private final SparseBooleanArray mHandledKeys = new SparseBooleanArray();
    private final List<SharedRowPool> mPools = new ArrayList<>();
    @Nullable private AsyncPoolWarmer mPoolWarmer;
    @Nullable private SampleTvHost mTvHost;
    @Nullable private ViewGroup mContent;

    @Override
    protected void onCreate(final Bundle state) {
        super.onCreate(state);
        if (TvMode.isTelevision(this)) {
            final SampleApplication application = (SampleApplication) getApplication();
            mTvHost = new SampleTvHost(application.tvAudio());
        }
        configureActionBar();
    }

    private void configureActionBar() {
        final ActionBar bar = getActionBar();
        if (bar == null) {
            return;
        }
        if (isTv()) {
            bar.hide();
        } else {
            bar.setDisplayHomeAsUpEnabled(true);
        }
    }

    @Override
    public final void setContentView(@LayoutRes final int layout) {
        super.setContentView(R.layout.sample_screen_scaffold);
        final ViewGroup scaffold = findViewById(R.id.sample_scaffold);
        ViewCompat.setOnApplyWindowInsetsListener(scaffold, new ScreenInsets());
        mContent = scaffold.findViewById(R.id.sample_content);
        getLayoutInflater().inflate(layout, mContent);
        if (mTvHost != null) {
            mTvHost.attach(scaffold, CaptureHooks.shouldHideChrome(this));
        }
    }

    @Override
    protected void onPostCreate(final Bundle state) {
        super.onPostCreate(state);
        if (mTvHost != null && mContent != null) {
            mTvHost.applyContentOverscan(mContent.getChildAt(0));
        }
    }

    protected final boolean isTv() {
        return mTvHost != null;
    }

    @Nullable
    public final TvAudioEngine tvAudio() {
        return mTvHost == null ? null : mTvHost.audio();
    }

    protected final void setTvHint(@StringRes final int hint) {
        if (isTv()) {
            setTvHint(hint == 0 ? null : getText(hint));
        }
    }

    protected final void setTvHint(@Nullable final CharSequence hint) {
        if (mTvHost != null) {
            mTvHost.setHint(hint);
        }
    }

    protected final void suppressTvSounds(final View view) {
        if (mTvHost != null) {
            mTvHost.applySoundPolicy(view);
        }
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public final boolean dispatchKeyEvent(final KeyEvent event) {
        final int code = event.getKeyCode();
        final int action = event.getAction();
        if (action == KeyEvent.ACTION_UP && mHandledKeys.get(code)) {
            mHandledKeys.delete(code);
            return true;
        }
        if (action == KeyEvent.ACTION_DOWN
                && event.hasNoModifiers()
                && handleKeyDown(code, event)) {
            mHandledKeys.put(code, true);
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private boolean handleKeyDown(final int code, final KeyEvent event) {
        if (code == KeyEvent.KEYCODE_M && mTvHost != null) {
            final View focused = getWindow().getDecorView().findFocus();
            return mTvHost.handleSoundKey(focused, event.getRepeatCount());
        }
        return onSampleKeyDown(code, event);
    }

    protected boolean onSampleKeyDown(final int keyCode, final KeyEvent event) {
        return false;
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (mTvHost != null) {
            mTvHost.onStart();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (mTvHost != null) {
            mTvHost.onResume();
        }
    }

    @Override
    protected void onStop() {
        mHandledKeys.clear();
        if (mTvHost != null) {
            mTvHost.onStop();
        }
        super.onStop();
    }

    protected final AsyncPoolWarmer poolWarmer() {
        return poolWarmer(this);
    }

    // A shared pool matches donors by context identity, including the playground theme wrapper.
    protected final AsyncPoolWarmer poolWarmer(final Context context) {
        if (mPoolWarmer == null) {
            mPoolWarmer = new AsyncPoolWarmer(context);
        }
        return mPoolWarmer;
    }

    protected final void managePool(final SharedRowPool pool) {
        mPools.add(pool);
    }

    @Override
    public final void onTrimMemory(final int level) {
        super.onTrimMemory(level);
        if (level == RUNNING_LOW || level == RUNNING_CRITICAL || level >= TRIM_MEMORY_UI_HIDDEN) {
            releaseCachedRows();
        }
        Glide.get(this).trimMemory(level);
    }

    @Override
    public final void onLowMemory() {
        super.onLowMemory();
        releaseCachedRows();
        Glide.get(this).clearMemory();
    }

    private void releaseCachedRows() {
        if (mPoolWarmer != null) {
            mPoolWarmer.cancel();
        }
        onSampleMemoryPressure();
        if (mContent != null) {
            clearCollections(mContent);
        }
        for (final SharedRowPool pool : mPools) {
            pool.clear();
        }
    }

    private static void clearCollections(final ViewGroup group) {
        if (group instanceof AbstractAdapterView) {
            final AbstractAdapterView<?, ?> collection = (AbstractAdapterView<?, ?>) group;
            collection.clearRecycledViews();
        }
        for (int index = 0; index < group.getChildCount(); index++) {
            final View child = group.getChildAt(index);
            if (child instanceof ViewGroup) {
                clearCollections((ViewGroup) child);
            }
        }
    }

    protected void onSampleMemoryPressure() {}

    @Override
    protected void onDestroy() {
        if (mTvHost != null) {
            mTvHost.detach();
            mTvHost = null;
        }
        if (mPoolWarmer != null) {
            mPoolWarmer.close();
            mPoolWarmer = null;
        }
        for (final SharedRowPool pool : mPools) {
            pool.close();
        }
        mPools.clear();
        super.onDestroy();
    }

    private static final class ScreenInsets implements OnApplyWindowInsetsListener {
        @Override
        public WindowInsetsCompat onApplyWindowInsets(
                final View view, final WindowInsetsCompat insets) {
            final int sources =
                    WindowInsetsCompat.Type.systemBars()
                            | WindowInsetsCompat.Type.displayCutout()
                            | WindowInsetsCompat.Type.ime();
            final Insets edges = insets.getInsets(sources);
            view.setPadding(edges.left, edges.top, edges.right, edges.bottom);
            return insets;
        }
    }
}
