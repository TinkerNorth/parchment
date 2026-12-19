// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.os.Process;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Lazily initialized bounded daemon background executor shared by off-thread prefetch preparation
 * and asynchronous pool warming.
 */
final class PrefetchExecutors {
    private static final int MAX_THREADS = 2;
    private static final int MAX_QUEUE_CAPACITY = 64;
    private static final long KEEP_ALIVE_SECONDS = 30L;

    private PrefetchExecutors() {}

    static Executor workerExecutor() {
        return Holder.EXECUTOR;
    }

    private static final class Holder {
        private static final Executor EXECUTOR = createExecutor();

        private static Executor createExecutor() {
            final ThreadPoolExecutor executor =
                    new ThreadPoolExecutor(
                            MAX_THREADS,
                            MAX_THREADS,
                            KEEP_ALIVE_SECONDS,
                            TimeUnit.SECONDS,
                            new LinkedBlockingQueue<>(MAX_QUEUE_CAPACITY),
                            new PrefetchThreadFactory(),
                            new ThreadPoolExecutor.AbortPolicy());
            executor.allowCoreThreadTimeOut(true);
            return executor;
        }
    }

    private static final class PrefetchThreadFactory implements ThreadFactory {
        private final AtomicInteger mNextId = new AtomicInteger(1);

        @Override
        public Thread newThread(final Runnable runnable) {
            final Thread thread =
                    new Thread(
                            new BackgroundPriorityRunnable(runnable),
                            "parchment-prefetch-" + mNextId.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        }
    }

    private static final class BackgroundPriorityRunnable implements Runnable {
        private final Runnable mDelegate;

        private BackgroundPriorityRunnable(final Runnable delegate) {
            mDelegate = delegate;
        }

        @Override
        public void run() {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
            mDelegate.run();
        }
    }
}
