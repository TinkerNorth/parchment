// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.os.CancellationSignal;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.MainThread;
import androidx.annotation.WorkerThread;
import java.util.concurrent.Executor;

/** Optional immutable content preparation for adapters with item prefetch enabled. */
public interface ItemContentAdapter<K, V> {
    /** Returns the application's background executor. */
    @MainThread
    Executor getItemPreparationExecutor();

    /**
     * Captures an immutable input. Equal inputs must identify the same item content, revision and
     * relevant configuration. Return null to use the ordinary binder for this item.
     */
    @MainThread
    K getItemPreparationKey(int position, int widthMeasureSpec, int heightMeasureSpec);

    /** Computes content using only the captured input. Return null when no result is available. */
    @WorkerThread
    V prepareItemContent(K input, CancellationSignal cancellation);

    /** Runs on a full bind with a current, completed result and the usual recyclable view. */
    @MainThread
    View bindPreparedItem(int position, View convertView, ViewGroup parent, V content);
}
