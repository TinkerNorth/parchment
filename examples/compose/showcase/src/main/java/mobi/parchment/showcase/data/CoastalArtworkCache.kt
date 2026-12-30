// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.data

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.Stable
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import mobi.parchment.showcase.domain.CoastFraming
import mobi.parchment.showcase.domain.CoastalDecodeKey
import mobi.parchment.showcase.domain.normalizeSampleSize
import mobi.parchment.showcase.domain.sampleFor

private const val MAX_CACHE_KB: Int = 16_384
private const val LOW_RAM_MAX_CACHE_KB: Int = 8_192
private const val MIN_CACHE_KB: Int = 2_048
private const val HEAP_CACHE_DIVISOR: Int = 8
private const val BYTES_PER_KB: Int = 1024

// Foreground pressure callbacks used through API 33. The SDK deprecated their names in API 34.
private const val RUNNING_LOW: Int = 10
private const val RUNNING_CRITICAL: Int = 15

internal interface CoastalPlateDecoder {
    fun decode(key: CoastalDecodeKey): Bitmap?
}

private class ResourcePlateDecoder(
    private val resources: Resources,
) : CoastalPlateDecoder {
    override fun decode(key: CoastalDecodeKey): Bitmap? {
        val options =
            BitmapFactory.Options().apply {
                inScaled = false
                inSampleSize = key.sampleSize
                inPreferredConfig = Bitmap.Config.RGB_565
            }
        return BitmapFactory.decodeResource(resources, key.resId, options)
    }
}

private class PlateMemoryCache(
    budgetKb: Int,
    private val decoder: CoastalPlateDecoder,
) : LruCache<CoastalDecodeKey, Bitmap>(budgetKb) {
    @Volatile
    var trimEpoch = 0L
        private set

    fun trim(maxSizeKb: Int) {
        trimEpoch++
        // Display lists can outlive eviction. Leave reclamation of shared pixels to Android.
        trimToSize(maxSizeKb.coerceAtLeast(0))
    }

    suspend fun decodeAndStore(
        key: CoastalDecodeKey,
        epoch: Long,
    ): Bitmap? {
        val bitmap = decoder.decode(key) ?: return null
        val job = currentCoroutineContext()
        // BitmapFactory can outlive cancellation. Check and publish under the same lock as trim.
        return synchronized(this) {
            if (epoch == trimEpoch && job.isActive) {
                put(key, bitmap)
                bitmap
            } else {
                null
            }
        }
    }

    override fun sizeOf(
        key: CoastalDecodeKey,
        value: Bitmap,
    ): Int = ((value.allocationByteCount - 1) / BYTES_PER_KB) + 1
}

@Stable
internal class CoastalArtworkCache(
    appContext: Context,
    private val ownerScope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    decoder: CoastalPlateDecoder = ResourcePlateDecoder(appContext.applicationContext.resources),
) {
    private val resources = appContext.applicationContext.resources
    private val memoryCache = PlateMemoryCache(computeCacheBudgetKb(appContext.applicationContext), decoder)
    private val inFlight = mutableMapOf<CoastalDecodeKey, Deferred<Bitmap?>>()
    private val epochs = MutableStateFlow(0L)
    private var hidden = false
    private var closed = false

    val cacheEpoch: StateFlow<Long> = epochs
    val sizeKb: Int
        get() = memoryCache.size()

    val trimEpoch: Long
        get() = memoryCache.trimEpoch

    fun peek(
        resId: Int,
        requestedSample: Int,
    ): Bitmap? {
        var sample = normalizeSampleSize(requestedSample)
        while (sample > 0) {
            val hit = memoryCache.get(CoastalDecodeKey(resId, sample))
            if (hit != null) return hit
            sample = sample shr 1
        }
        return null
    }

    suspend fun load(
        resId: Int,
        sampleSize: Int,
    ): Bitmap? {
        val key = CoastalDecodeKey(resId, normalizeSampleSize(sampleSize))
        val request =
            synchronized(memoryCache) {
                val hit = peek(key.resId, key.sampleSize)
                if (hit != null) return hit
                requestDecode(key)
            }
        return request?.await()
    }

    fun prewarm(
        resId: Int,
        framing: CoastFraming,
        targetWidthPx: Int,
        targetHeightPx: Int,
    ) {
        val meta = CoastalPlates.metaFor(resId)
        val sample = meta.sampleFor(framing, targetWidthPx, targetHeightPx, resources.displayMetrics.density)
        val request =
            synchronized(memoryCache) {
                if (peek(resId, sample) != null) return
                requestDecode(CoastalDecodeKey(resId, sample))
            }
        request?.start()
    }

    fun onTrimMemory(level: Int) {
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> trim(hide = true)
            level == RUNNING_LOW || level == RUNNING_CRITICAL -> clear()
        }
    }

    fun clear() = trimToSize(0)

    fun trimToSize(maxSizeKb: Int) = trim(maxSizeKb = maxSizeKb)

    fun resume() {
        synchronized(memoryCache) {
            if (!hidden || closed) return
            hidden = false
        }
        epochs.update { it + 1 }
    }

    fun close() = trim(close = true)

    private fun trim(
        maxSizeKb: Int = 0,
        hide: Boolean = false,
        close: Boolean = false,
    ) {
        val pending =
            synchronized(memoryCache) {
                hidden = hidden || hide
                closed = closed || close
                memoryCache.trim(maxSizeKb)
                val requests = inFlight.values.toList()
                inFlight.clear()
                requests
            }
        for (request in pending) request.cancel()
        epochs.update { it + 1 }
    }

    private fun requestDecode(key: CoastalDecodeKey): Deferred<Bitmap?>? {
        if (hidden || closed || !ownerScope.isActive) return null
        return inFlight[key] ?: run {
            val epoch = memoryCache.trimEpoch
            val request =
                ownerScope.async(dispatcher, start = CoroutineStart.LAZY) {
                    memoryCache.decodeAndStore(key, epoch)
                }
            inFlight[key] = request
            request.invokeOnCompletion {
                synchronized(memoryCache) {
                    if (inFlight[key] === request) inFlight.remove(key)
                }
            }
            request
        }
    }
}

private fun computeCacheBudgetKb(appContext: Context): Int {
    val activityManager = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    val capKb = if (activityManager?.isLowRamDevice == true) LOW_RAM_MAX_CACHE_KB else MAX_CACHE_KB
    val maxMemoryKb = (Runtime.getRuntime().maxMemory() / BYTES_PER_KB).toInt()
    return minOf(capKb, (maxMemoryKb / HEAP_CACHE_DIVISOR).coerceAtLeast(MIN_CACHE_KB))
}
