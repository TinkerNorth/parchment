// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.data

import android.graphics.Bitmap
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import mobi.parchment.showcase.R
import mobi.parchment.showcase.domain.CoastFraming
import mobi.parchment.showcase.domain.CoastalDecodeKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.coroutines.CoroutineContext

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class CoastalArtworkCacheTest {
    @Test
    fun foregroundPressureAndLegacyLowMemoryDropCacheWithoutRecyclingDrawnPixels() {
        runBlocking {
            val cache = cacheFor(this, Dispatchers.Unconfined, Decoder())
            for (level in listOf(10, 15)) {
                val plate = requireNotNull(cache.load(light, 1))
                val epoch = cache.trimEpoch
                assertTrue(cache.sizeKb > 0)
                cache.onTrimMemory(5)
                cache.onTrimMemory(9)
                assertEquals(epoch, cache.trimEpoch)
                assertSame(plate, cache.peek(light, 8))
                cache.onTrimMemory(level)
                assertEquals(epoch + 1, cache.trimEpoch)
                assertEquals(0, cache.sizeKb)
                assertFalse(plate.isRecycled)
            }
            assertNotNull(cache.load(light, 2))
            cache.clear()
            assertNull(cache.peek(light, 2))
            assertNotNull(cache.load(light, 2))
            cache.close()
        }
    }

    @Test
    fun hiddenOrBackgroundCacheBlocksDemandAndPrefetchUntilResume() {
        runBlocking {
            val decoder = Decoder()
            val cache = cacheFor(this, Dispatchers.Unconfined, decoder)
            for (level in listOf(20, 40, 60, 80)) {
                assertNotNull(cache.load(light, 1))
                val visible = cache.cacheEpoch.value
                cache.onTrimMemory(level)
                assertTrue(cache.cacheEpoch.value > visible)
                val hidden = cache.cacheEpoch.value
                val calls = decoder.calls
                cache.prewarmHomePlates(2f)
                assertNull(cache.load(light, 1))
                assertEquals(calls, decoder.calls)
                assertEquals(0, cache.sizeKb)
                cache.resume()
                assertTrue(cache.cacheEpoch.value > hidden)
            }
            assertNotNull(cache.load(light, 1))
            cache.close()
            cache.resume()
            assertNull(cache.load(light, 1))
            assertEquals(0, cache.sizeKb)
        }
    }

    @Test
    fun cancellingOneWaiterDoesNotCancelTheSharedNormalizedDecode() {
        runBlocking {
            val queue = DecodeQueue()
            val decoder = Decoder()
            val cache = cacheFor(this, queue, decoder)
            val first = async(start = CoroutineStart.UNDISPATCHED) { cache.load(light, 3) }
            val second = async(start = CoroutineStart.UNDISPATCHED) { cache.load(light, 2) }
            first.cancel()
            assertEquals(1, queue.pending)
            queue.drain()
            val result = requireNotNull(second.await())
            assertSame(result, cache.peek(light, 4))
            assertNull(cache.peek(light, 1))
            assertEquals(1, decoder.calls)
            cache.close()
        }
    }

    @Test
    fun clearingQueuedPrefetchCancelsTheDecodeAndDetachesAllWaiters() {
        runBlocking {
            val queue = DecodeQueue()
            val decoder = Decoder()
            val cache = cacheFor(this, queue, decoder)
            cache.prewarm(light, CoastFraming.Center, 480, 724)
            val demand = async(start = CoroutineStart.UNDISPATCHED) { cache.load(light, 1) }
            assertEquals(1, queue.pending)
            cache.onTrimMemory(20)
            queue.drain()
            demand.join()
            assertTrue(demand.isCancelled)
            assertEquals(0, decoder.calls)
            assertNull(cache.peek(light, 1))
        }
    }

    @Test
    fun decodeFinishingAcrossTrimCannotStoreOrRemoveANewerRequestForTheSameKey() {
        runBlocking {
            val queue = DecodeQueue()
            val decoder = Decoder()
            val cache = cacheFor(this, queue, decoder)
            decoder.onFirstDecode = {
                cache.clear()
                cache.prewarm(light, CoastFraming.Center, 480, 724)
            }
            val stale = async(start = CoroutineStart.UNDISPATCHED) { cache.load(light, 1) }
            queue.next()
            stale.join()
            assertTrue(stale.isCancelled)
            assertNull(cache.peek(light, 1))
            val fresh = async(start = CoroutineStart.UNDISPATCHED) { cache.load(light, 1) }
            assertEquals(1, queue.pending)
            queue.drain()
            assertNotNull(fresh.await())
            assertSame(fresh.await(), cache.peek(light, 1))
            assertEquals(2, decoder.calls)
            cache.close()
        }
    }

    @Test
    fun failedDecodeIsRemovedSoTheNextCallCanRetry() {
        runBlocking {
            val decoder = Decoder()
            val cache = cacheFor(this, Dispatchers.Unconfined, decoder)
            decoder.returnNull = true
            assertNull(cache.load(light, 1))
            decoder.returnNull = false
            assertNotNull(cache.load(light, 1))
            assertEquals(2, decoder.calls)
            cache.close()
        }
    }

    @Test
    fun partialTrimPreservesTheMostRecentlyUsedPlateAndNegativeTargetsClear() {
        runBlocking {
            val cache = cacheFor(this, Dispatchers.Unconfined, Decoder())
            val first = requireNotNull(cache.load(light, 1))
            val singleSize = cache.sizeKb
            val arch = R.drawable.atlas_arch
            assertNotNull(cache.load(arch, 1))
            assertSame(first, cache.peek(light, 1))
            cache.trimToSize(singleSize)
            assertNull(cache.peek(arch, 1))
            assertSame(first, cache.peek(light, 1))
            cache.trimToSize(-1)
            assertEquals(0, cache.sizeKb)
            assertFalse(first.isRecycled)
        }
    }

    @Test
    fun ownerCancellationStopsQueuedWorkAndPreventsNewLoads() {
        runBlocking {
            val queue = DecodeQueue()
            val decoder = Decoder()
            val owner = CoroutineScope(Dispatchers.Unconfined)
            val cache = cacheFor(owner, queue, decoder)
            cache.prewarmHomePlates(3f)
            assertTrue(queue.pending > 0)
            owner.cancel()
            queue.drain()
            assertNull(cache.load(light, 1))
            assertEquals(0, decoder.calls)
        }
    }

    private val light: Int
        get() = R.drawable.atlas_light

    private fun cacheFor(
        scope: CoroutineScope,
        dispatcher: CoroutineDispatcher,
        decoder: Decoder,
    ): CoastalArtworkCache = CoastalArtworkCache(RuntimeEnvironment.getApplication(), scope, dispatcher, decoder)

    private class DecodeQueue : CoroutineDispatcher() {
        private val jobs = ArrayDeque<Runnable>()

        val pending: Int
            get() = jobs.size

        override fun dispatch(
            context: CoroutineContext,
            block: Runnable,
        ) {
            jobs.addLast(block)
        }

        fun next() = jobs.removeFirst().run()

        fun drain() {
            while (jobs.isNotEmpty()) next()
        }
    }

    private class Decoder : CoastalPlateDecoder {
        var calls = 0
        var onFirstDecode: (() -> Unit)? = null
        var returnNull = false

        override fun decode(key: CoastalDecodeKey): Bitmap? {
            calls++
            if (calls == 1) onFirstDecode?.invoke()
            return if (returnNull) null else createBitmap(16, 16, Bitmap.Config.RGB_565)
        }
    }
}
