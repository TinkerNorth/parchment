// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.runner

import android.app.Activity
import android.os.Bundle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import test.parchment.upgrade.UpgradeActivity
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24, 35, 37])
class RecreationTrackerTest {
    private class OtherActivity : Activity()

    private class AwaitRunner(
        private val mTracker: RecreationTracker<UpgradeActivity>,
        private val mTimeoutMillis: Long,
        private val mStarted: CountDownLatch,
        private val mResult: AtomicReference<UpgradeActivity>,
        private val mFailure: AtomicReference<Throwable>,
        private val mInterruptedAfterCatch: AtomicBoolean = AtomicBoolean(false),
    ) : Runnable {
        override fun run() {
            mStarted.countDown()
            try {
                mResult.set(mTracker.await(mTimeoutMillis))
            } catch (error: Throwable) {
                mInterruptedAfterCatch.set(Thread.currentThread().isInterrupted)
                mFailure.set(error)
            }
        }
    }

    @Test
    fun tracksRealRobolectricRecreation() {
        val controller = Robolectric.buildActivity(UpgradeActivity::class.java)
        try {
            val original = controller.setup().get()
            val application = original.application
            val tracker = RecreationTracker(original, UpgradeActivity::class.java)
            application.registerActivityLifecycleCallbacks(tracker)
            val recreated =
                try {
                    controller.recreate()
                    tracker.await(1_000L)
                } finally {
                    application.unregisterActivityLifecycleCallbacks(tracker)
                }
            assertNotSame(original, recreated)
            assertSame(controller.get(), recreated)
        } finally {
            controller.close()
        }
    }

    @Test
    fun ignoresOriginalActivityEventsAndWaitsForDistinctResumedInstance() {
        val original = UpgradeActivity()
        val replacement = UpgradeActivity()
        val tracker = RecreationTracker(original, UpgradeActivity::class.java)
        val started = CountDownLatch(1)
        val result = AtomicReference<UpgradeActivity>()
        val failure = AtomicReference<Throwable>()
        val waiter = Thread(AwaitRunner(tracker, 5_000L, started, result, failure))
        waiter.start()
        assertTrue(started.await(2L, TimeUnit.SECONDS))
        awaitThreadBlocked(waiter, "Waiter should block awaiting recreation")

        // API 21/23 Instrumentation.callActivityOnDestroy notified ActivityMonitors with original.
        tracker.onActivityResumed(original)
        tracker.onActivityDestroyed(original)
        awaitThreadBlocked(waiter, "Waiter must not complete on original activity events")

        tracker.onActivityCreated(replacement, Bundle())
        awaitThreadBlocked(waiter, "Waiter must wait until replacement reaches onActivityResumed")

        tracker.onActivityResumed(replacement)
        waiter.join(5_000L)
        assertFalse("Waiter thread should have exited", waiter.isAlive)
        assertEquals(null, failure.get())
        assertSame(replacement, result.get())
        assertNotSame(original, result.get())
    }

    @Test
    fun ignoresOriginalActivityCreatedEvent() {
        val original = UpgradeActivity()
        val tracker = RecreationTracker(original, UpgradeActivity::class.java)

        tracker.onActivityCreated(original, Bundle())
        tracker.onActivityDestroyed(original)
        try {
            tracker.await(30L)
            fail("Expected timeout after ignoring original onActivityCreated")
        } catch (expected: IllegalStateException) {
            val message = expected.message.orEmpty()
            assertTrue(message, message.contains("originalDestroyed=true"))
            assertTrue(message, message.contains("created=false"))
            assertTrue(message, message.contains("ignoredOriginalEvents=1"))
        }
    }

    @Test
    fun wakesBlockedWaiterFastWhenRecreatedWithNullSavedState() {
        val original = UpgradeActivity()
        val replacement = UpgradeActivity()
        val tracker = RecreationTracker(original, UpgradeActivity::class.java)
        val started = CountDownLatch(1)
        val result = AtomicReference<UpgradeActivity>()
        val failure = AtomicReference<Throwable>()
        val waiter = Thread(AwaitRunner(tracker, 5_000L, started, result, failure))
        waiter.start()
        assertTrue(started.await(2L, TimeUnit.SECONDS))
        awaitThreadBlocked(waiter, "Waiter should be blocked awaiting recreation")

        tracker.onActivityDestroyed(original)
        tracker.onActivityCreated(replacement, null)
        waiter.join(5_000L)
        assertFalse("Waiter thread should have woken and exited", waiter.isAlive)
        val error = failure.get()
        assertTrue("Expected IllegalStateException, got $error", error is IllegalStateException)
        assertTrue(error!!.message.orEmpty().contains("null savedInstanceState"))
    }

    @Test
    fun ignoresUnrelatedActivityClasses() {
        val original = UpgradeActivity()
        val unrelated = OtherActivity()
        val replacement = UpgradeActivity()
        val tracker = RecreationTracker(original, UpgradeActivity::class.java)

        tracker.onActivityCreated(unrelated, null)
        tracker.onActivityResumed(unrelated)
        tracker.onActivityDestroyed(unrelated)
        tracker.onActivityDestroyed(original)
        tracker.onActivityCreated(replacement, Bundle())
        tracker.onActivityResumed(replacement)

        assertSame(replacement, tracker.await(1_000L))
    }

    @Test
    fun ignoresResumedForUntrackedInstanceOfTrackedType() {
        val original = UpgradeActivity()
        val untracked = UpgradeActivity()
        val tracker = RecreationTracker(original, UpgradeActivity::class.java)

        tracker.onActivityDestroyed(original)
        tracker.onActivityResumed(untracked)
        try {
            tracker.await(30L)
            fail("Expected timeout after ignoring untracked resume")
        } catch (expected: IllegalStateException) {
            val message = expected.message.orEmpty()
            assertTrue(message, message.contains("originalDestroyed=true"))
            assertTrue(message, message.contains("created=false"))
            assertTrue(message, message.contains("resumed=false"))
        }
    }

    @Test
    fun ignoresDestroyedForUnrelatedInstanceOfTrackedType() {
        val original = UpgradeActivity()
        val replacement = UpgradeActivity()
        val stray = UpgradeActivity()
        val tracker = RecreationTracker(original, UpgradeActivity::class.java)

        tracker.onActivityCreated(replacement, Bundle())
        tracker.onActivityResumed(replacement)
        tracker.onActivityDestroyed(stray)
        tracker.onActivityDestroyed(original)

        assertSame(replacement, tracker.await(1_000L))
    }

    @Test
    fun failsFastWhenRecreatedWithNullSavedState() {
        val original = UpgradeActivity()
        val replacement = UpgradeActivity()
        val tracker = RecreationTracker(original, UpgradeActivity::class.java)

        tracker.onActivityDestroyed(original)
        tracker.onActivityCreated(replacement, null)
        try {
            tracker.await(5_000L)
            fail("Expected null savedInstanceState failure")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message.orEmpty().contains("null savedInstanceState"))
        }
    }

    @Test
    fun waitsForOriginalDestroyEvenWhenReplacementResumesFirst() {
        val original = UpgradeActivity()
        val replacement = UpgradeActivity()
        val tracker = RecreationTracker(original, UpgradeActivity::class.java)
        val started = CountDownLatch(1)
        val result = AtomicReference<UpgradeActivity>()
        val failure = AtomicReference<Throwable>()
        val waiter = Thread(AwaitRunner(tracker, 5_000L, started, result, failure))
        waiter.start()
        assertTrue(started.await(2L, TimeUnit.SECONDS))
        awaitThreadBlocked(waiter, "Waiter should block awaiting recreation")

        tracker.onActivityCreated(replacement, Bundle())
        tracker.onActivityResumed(replacement)
        awaitThreadBlocked(waiter, "Waiter must also wait for original destruction")

        tracker.onActivityDestroyed(original)
        waiter.join(5_000L)
        assertFalse("Waiter thread should have exited", waiter.isAlive)
        assertEquals(null, failure.get())
        assertSame(replacement, result.get())
    }

    @Test
    fun clearsResumedReplacementIfDestroyedBeforeOriginalDestroys() {
        val original = UpgradeActivity()
        val dead = UpgradeActivity()
        val tracker = RecreationTracker(original, UpgradeActivity::class.java)

        tracker.onActivityCreated(dead, Bundle())
        tracker.onActivityResumed(dead)
        tracker.onActivityDestroyed(dead)
        tracker.onActivityDestroyed(original)
        try {
            tracker.await(30L)
            fail("Expected timeout because resumed replacement was destroyed before original")
        } catch (expected: IllegalStateException) {
            val message = expected.message.orEmpty()
            assertTrue(message, message.contains("originalDestroyed=true"))
            assertTrue(message, message.contains("created=false"))
            assertTrue(message, message.contains("resumed=false"))
        }
    }

    @Test
    fun discardsReplacementDestroyedBeforeResumeAndAcceptsNext() {
        val original = UpgradeActivity()
        val aborted = UpgradeActivity()
        val replacement = UpgradeActivity()
        val tracker = RecreationTracker(original, UpgradeActivity::class.java)

        tracker.onActivityDestroyed(original)
        tracker.onActivityCreated(aborted, Bundle())
        tracker.onActivityDestroyed(aborted)
        tracker.onActivityResumed(aborted)
        tracker.onActivityCreated(replacement, Bundle())
        tracker.onActivityResumed(replacement)

        assertSame(replacement, tracker.await(1_000L))
    }

    @Test
    fun timeoutIncludesDiagnosticLifecycleState() {
        val original = UpgradeActivity()
        val tracker = RecreationTracker(original, UpgradeActivity::class.java)

        tracker.onActivityResumed(original)
        tracker.onActivityDestroyed(original)
        try {
            tracker.await(30L)
            fail("Expected recreation timeout")
        } catch (expected: IllegalStateException) {
            val message = expected.message.orEmpty()
            assertTrue(message, message.contains("originalDestroyed=true"))
            assertTrue(message, message.contains("created=false"))
            assertTrue(message, message.contains("resumed=false"))
            assertTrue(message, message.contains("ignoredOriginalEvents=1"))
        }
    }

    @Test
    fun propagatesInterruptionAndPreservesInterruptFlag() {
        val original = UpgradeActivity()
        val tracker = RecreationTracker(original, UpgradeActivity::class.java)
        val started = CountDownLatch(1)
        val result = AtomicReference<UpgradeActivity>()
        val failure = AtomicReference<Throwable>()
        val interruptedAfterCatch = AtomicBoolean(false)
        val waiter =
            Thread(
                AwaitRunner(
                    tracker,
                    5_000L,
                    started,
                    result,
                    failure,
                    interruptedAfterCatch,
                ),
            )
        waiter.start()
        assertTrue(started.await(2L, TimeUnit.SECONDS))
        awaitThreadBlocked(waiter, "Waiter should be blocked awaiting recreation")

        waiter.interrupt()
        waiter.join(5_000L)
        assertFalse("Waiter thread should have exited on interruption", waiter.isAlive)
        val error = failure.get()
        assertTrue("Expected IllegalStateException, got $error", error is IllegalStateException)
        assertTrue("Expected InterruptedException cause", error!!.cause is InterruptedException)
        assertTrue("Expected interrupt flag to be preserved", interruptedAfterCatch.get())
    }

    private fun awaitThreadBlocked(
        thread: Thread,
        message: String,
    ) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2L)
        while (System.nanoTime() < deadline) {
            val state = thread.state
            if (state == Thread.State.TIMED_WAITING || state == Thread.State.WAITING) {
                assertTrue(message, thread.isAlive)
                return
            }
            if (state == Thread.State.TERMINATED) {
                fail("$message (thread terminated prematurely)")
            }
            Thread.yield()
        }
        fail("$message (timed out waiting for blocked state; state=${thread.state})")
    }

    @Test
    fun rejectsNonPositiveTimeout() {
        val original = UpgradeActivity()
        val tracker = RecreationTracker(original, UpgradeActivity::class.java)
        for (timeout in longArrayOf(0L, -1L)) {
            try {
                tracker.await(timeout)
                fail("Expected IllegalArgumentException for timeout $timeout")
            } catch (expected: IllegalArgumentException) {
                assertTrue(expected.message.orEmpty().contains("positive"))
            }
        }
    }
}
