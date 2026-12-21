// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.runner

import android.app.Activity
import android.app.Application
import android.os.Bundle
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock

internal class RecreationTracker<T : Activity>(
    private val mOriginal: T,
    private val mType: Class<T>,
) : Application.ActivityLifecycleCallbacks {
    private val mLock = ReentrantLock()
    private val mCondition = mLock.newCondition()
    private var mOriginalDestroyed = false
    private var mCreated: T? = null
    private var mResumed: T? = null
    private var mRecreatedWithNullState = false
    private var mIgnoredOriginalEvents = 0

    override fun onActivityCreated(
        activity: Activity,
        savedInstanceState: Bundle?,
    ) {
        if (!mType.isInstance(activity)) return
        mLock.lock()
        try {
            if (activity === mOriginal) {
                mIgnoredOriginalEvents += 1
                return
            }
            if (savedInstanceState == null) {
                mRecreatedWithNullState = true
            } else {
                mCreated = mType.cast(activity)
                mResumed = null
            }
            mCondition.signalAll()
        } finally {
            mLock.unlock()
        }
    }

    override fun onActivityStarted(activity: Activity) = Unit

    override fun onActivityResumed(activity: Activity) {
        if (!mType.isInstance(activity)) return
        mLock.lock()
        try {
            if (activity === mOriginal) {
                mIgnoredOriginalEvents += 1
                return
            }
            if (activity === mCreated) {
                mResumed = mCreated
                mCondition.signalAll()
            }
        } finally {
            mLock.unlock()
        }
    }

    override fun onActivityPaused(activity: Activity) = Unit

    override fun onActivityStopped(activity: Activity) = Unit

    override fun onActivitySaveInstanceState(
        activity: Activity,
        outState: Bundle,
    ) = Unit

    override fun onActivityDestroyed(activity: Activity) {
        if (!mType.isInstance(activity)) return
        mLock.lock()
        try {
            if (activity === mOriginal) {
                mOriginalDestroyed = true
                mCondition.signalAll()
            } else if (activity === mCreated) {
                mCreated = null
                if (activity === mResumed) {
                    mResumed = null
                }
                mCondition.signalAll()
            }
        } finally {
            mLock.unlock()
        }
    }

    fun await(timeoutMillis: Long): T {
        require(timeoutMillis > 0L) { "timeoutMillis must be positive: $timeoutMillis" }
        val deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
        mLock.lock()
        try {
            while (true) {
                check(!mRecreatedWithNullState) {
                    "Recreated ${mType.simpleName} received null savedInstanceState"
                }
                val resumed = mResumed
                if (resumed != null && mOriginalDestroyed) {
                    return resumed
                }
                val remainingNanos = deadlineNanos - System.nanoTime()
                check(remainingNanos > 0L) {
                    "Timed out after ${timeoutMillis}ms waiting for recreated ${mType.simpleName} " +
                        "(originalDestroyed=$mOriginalDestroyed, created=${mCreated != null}, " +
                        "resumed=${mResumed != null}, ignoredOriginalEvents=$mIgnoredOriginalEvents)"
                }
                try {
                    mCondition.awaitNanos(remainingNanos)
                } catch (interrupted: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw IllegalStateException(
                        "Interrupted waiting for recreated ${mType.simpleName}",
                        interrupted,
                    )
                }
            }
        } finally {
            mLock.unlock()
        }
    }
}
