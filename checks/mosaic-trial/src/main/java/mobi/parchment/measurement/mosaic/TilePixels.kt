// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.measurement.mosaic

import android.graphics.Bitmap
import android.graphics.Rect
import android.view.PixelCopy
import android.view.View
import android.view.Window
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

private const val WIDTH = 96
private const val HEIGHT = 48
private const val HOME = 0xff326ab5
private const val DISTANT = 0xff329090

internal fun matchesTile(
    stop: String,
    pixels: IntArray,
): Boolean {
    val expected =
        when (stop) {
            "start", "return" -> HOME
            "jump", "restore" -> DISTANT
            else -> return false
        }
    return pixels.size == WIDTH * HEIGHT && pixels.all { it == expected.toInt() }
}

internal suspend fun Window.checkTile(
    host: View,
    stop: String,
): Boolean {
    awaitCommit()
    if (!host.isAttachedToWindow || host.width != WIDTH || host.height != HEIGHT) return false
    val origin = IntArray(2)
    host.getLocationInWindow(origin)
    val source = Rect(0, 0, WIDTH, HEIGHT).apply { offsetTo(origin[0], origin[1]) }
    val image = createBitmap(WIDTH, HEIGHT)
    val result =
        suspendCancellableCoroutine { continuation ->
            PixelCopy.request(this, source, image, { continuation.resume(it) }, host.handler)
        }
    return result == PixelCopy.SUCCESS && image.matches(stop)
}

private fun Bitmap.matches(stop: String): Boolean {
    val pixels = IntArray(WIDTH * HEIGHT)
    getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT)
    return matchesTile(stop, pixels)
}

internal suspend fun Window.awaitCommit() {
    val observer = decorView.viewTreeObserver
    suspendCancellableCoroutine { continuation ->
        val frame = Runnable { continuation.resume(Unit) }
        observer.registerFrameCommitCallback(frame)
        continuation.invokeOnCancellation {
            if (observer.isAlive) observer.unregisterFrameCommitCallback(frame)
        }
        // Request a window frame without invalidating the tile's own display list.
        decorView.invalidate()
    }
}
