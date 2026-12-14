// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.os.CancellationSignal;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.MainThread;
import androidx.annotation.WorkerThread;
import java.util.concurrent.Executor;

/**
 * Optional immutable content preparation for adapters with item prefetch enabled.
 *
 * @param <K> immutable preparation key capturing item inputs and configuration
 * @param <V> prepared immutable content produced off the main thread
 */
public interface ItemContentAdapter<K, V> {
    /**
     * Returns the application's background executor.
     *
     * @return worker executor used to prepare item content
     */
    @MainThread
    Executor getItemPreparationExecutor();

    /**
     * Captures an immutable input. Equal inputs must identify the same item content, revision and
     * relevant configuration. Return null to use the ordinary binder for this item.
     *
     * @param position adapter item position
     * @param widthMeasureSpec host width measure specification for the item
     * @param heightMeasureSpec host height measure specification for the item
     * @return immutable preparation key, or {@code null} to skip background preparation
     */
    @MainThread
    K getItemPreparationKey(int position, int widthMeasureSpec, int heightMeasureSpec);

    /**
     * Computes content using only the captured input. Return null when no result is available.
     *
     * @param input immutable key captured on the main thread
     * @param cancellation cancellation signal triggered if the request becomes obsolete
     * @return prepared content value, or {@code null}
     */
    @WorkerThread
    V prepareItemContent(K input, CancellationSignal cancellation);

    /**
     * Runs on a full bind with a current, completed result and the usual recyclable view.
     *
     * @param position adapter item position
     * @param convertView recycled view to reuse, or {@code null}
     * @param parent collection parent view
     * @param content completed prepared content value
     * @return bound child view
     */
    @MainThread
    View bindPreparedItem(int position, View convertView, ViewGroup parent, V content);
}
