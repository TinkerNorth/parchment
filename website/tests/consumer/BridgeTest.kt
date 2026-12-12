// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast

import GalleryLayout
import android.view.LayoutInflater
import androidx.recyclerview.widget.RecyclerView
import installGallery
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BridgeTest {
    @Test
    fun switchingInstallersReleasesTheFlingListener() {
        val inflater = LayoutInflater.from(RuntimeEnvironment.getApplication())
        val gallery = inflater.inflate(R.layout.gallery, null) as RecyclerView
        val kotlinSnap = installGallery(gallery)
        assertTrue(gallery.layoutManager is PatternLayoutManager)
        assertSame(kotlinSnap, gallery.onFlingListener)
        kotlinSnap.attachToRecyclerView(null)
        assertNull(gallery.onFlingListener)
        val javaSnap = GalleryLayout.install(gallery)
        assertTrue(gallery.layoutManager is PatternLayoutManager)
        assertSame(javaSnap, gallery.onFlingListener)
        javaSnap.attachToRecyclerView(null)
        assertNull(gallery.onFlingListener)
    }
}
