// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Adapter
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.EdgeEffect
import android.widget.FrameLayout
import android.widget.TextView
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.CollectionEdgeEffectFactory
import mobi.parchment.widget.adapterview.IncrementalAdapter
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.MaskedCarouselView
import mobi.parchment.widget.adapterview.SectionAdapter
import mobi.parchment.widget.adapterview.SectionScrubber
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView
import mobi.parchment.widget.adapterview.gridpatternview.SectionDecoration
import mobi.parchment.widget.adapterview.gridpatternview.SectionDrawBounds
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayoutLookup
import mobi.parchment.widget.adapterview.gridview.GridView
import mobi.parchment.widget.adapterview.justifiedgridview.JustifiedGridView
import mobi.parchment.widget.adapterview.listview.ListView
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-mdpi")
class PreviewMotionTest {
    @Test
    fun adaptiveXmlCrossesThresholdInEachDirectionAndAppliesSpans() {
        val context = RuntimeEnvironment.getApplication()
        val inflater = LayoutInflater.from(context)
        for (id in listOf(R.layout.adaptive, R.layout.threshold)) {
            val host = FrameLayout(context)
            val inflated = inflater.inflate(id, host, false)
            inflated.id = R.id.parchment_view
            host.addView(inflated)
            val grid: GridView<ArrayAdapter<String>> = host.findViewById(R.id.parchment_view)
            grid.adapter = ArrayAdapter(
                context,
                android.R.layout.simple_list_item_1,
                List(12) { "Item $it" },
            )
            for ((width, expected) in listOf(283 to 1, 284 to 2, 415 to 2, 416 to 3, 283 to 1)) {
                grid.measure(
                    View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
                )
                grid.layout(0, 0, width, 480)
                assertEquals("width $width", expected, grid.resolvedLaneCount)
                assertEquals(expected, PreviewFragments.spans().getSpanSize(0, expected))
            }

            grid.setSpanSizeLookup(PreviewFragments.spans())
            grid.measure(
                View.MeasureSpec.makeMeasureSpec(416, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
            )
            grid.layout(0, 0, 416, 480)
            assertEquals(3, grid.resolvedLaneCount)
            val banner = grid.getChildAt(0)
            val lead = grid.getChildAt(1)
            val regular = grid.getChildAt(2)
            assertEquals(416 - grid.paddingLeft - grid.paddingRight, banner.width)
            assertTrue(lead.width > regular.width)
            assertEquals(lead.top, regular.top)
            assertEquals(lead.right + 12, regular.left)
        }

        // Verify R.layout.masonry with PreviewFragments.Dimensions: 2 columns, portrait taller than landscape, 3rd item under shorter column.
        val masonryHost = FrameLayout(context)
        inflater.inflate(R.layout.masonry, masonryHost, true)
        val masonry: MasonryGridView<BaseAdapter> = masonryHost.findViewById(R.id.prints)
        val masonryPhotos = listOf(
            PreviewFragments.Photo(400, 200),
            PreviewFragments.Photo(200, 400),
            PreviewFragments.Photo(300, 300),
            PreviewFragments.Photo(300, 300),
        )
        masonry.adapter = PhotoAspectAdapter(PreviewFragments.Dimensions(masonryPhotos))
        layoutView(masonry, 360, 800)
        val m0 = masonry.getChildAt(0)
        val m1 = masonry.getChildAt(1)
        val m2 = masonry.getChildAt(2)
        assertEquals(m0.top, m1.top)
        assertEquals(m0.right + 8, m1.left)
        assertTrue("Portrait tile must be taller than landscape tile", m1.height > m0.height)
        assertEquals("Third tile must land in shorter first column", m0.left, m2.left)
        assertEquals(m0.bottom + 8, m2.top)

        // Verify R.layout.justified with PreviewFragments.Dimensions: rows group across full width with shared height.
        val justifiedHost = FrameLayout(context)
        val justifiedView = inflater.inflate(R.layout.justified, justifiedHost, false)
        justifiedView.id = R.id.parchment_view
        justifiedHost.addView(justifiedView)
        val justified: JustifiedGridView<BaseAdapter> = justifiedHost.findViewById(R.id.parchment_view)
        val justifiedPhotos = listOf(
            PreviewFragments.Photo(200, 100),
            PreviewFragments.Photo(100, 100),
            PreviewFragments.Photo(150, 100),
            PreviewFragments.Photo(150, 100),
        )
        justified.adapter = PhotoAspectAdapter(PreviewFragments.Dimensions(justifiedPhotos))
        layoutView(justified, 360, 600)
        val j0 = justified.getChildAt(0)
        val j1 = justified.getChildAt(1)
        val j2 = justified.getChildAt(2)
        val j3 = justified.getChildAt(3)
        assertEquals(j0.top, j1.top)
        assertEquals(j0.height, j1.height)
        assertEquals(j0.right + 8, j1.left)
        assertEquals(360, j1.right)
        assertEquals(j0.bottom + 8, j2.top)
        assertEquals(j2.top, j3.top)
        assertEquals(j2.height, j3.height)

        val carousel = inflater.inflate(R.layout.carousel, null)
        assertTrue(carousel is MaskedCarouselView<*>)
        assertEquals(
            MaskedCarouselView.Preset.MULTI_BROWSE,
            (carousel as MaskedCarouselView<*>).preset,
        )
        val circular = inflater.inflate(R.layout.circular, null) as ViewGroup
        assertTrue(circular.getChildAt(0) is ListView<*>)
    }

    @Test
    fun stretchGridFillsVerticalLanesAndActivatesTopEdgeEffect() {
        for (activity in listOf(StretchActivity::class.java, StretchJavaActivity::class.java)) {
            render(activity) { screen ->
                val grid = screen.findViewById<GridView<*>>(R.id.prints)
                assertEquals(View.OVER_SCROLL_ALWAYS, grid.overScrollMode)

                val cove = findLabel(grid, "Cove")
                val fogArch = findLabel(grid, "Fog Arch")
                val haven = findLabel(grid, "Haven")
                assertNotNull(cove)
                assertNotNull(fogArch)
                assertNotNull(haven)

                // 360dp viewport with 2 columns and 8dp gap => each lane is 176dp wide, tile height is 120dp.
                assertEquals(0, cove!!.top)
                assertEquals(0, fogArch!!.top)
                assertEquals(176, cove.width)
                assertEquals(176, fogArch.width)
                assertEquals(cove.right + 8, fogArch.left)
                assertEquals(grid.width, fogArch.right)
                assertEquals(120, cove.height)
                assertEquals(cove.bottom + 8, haven!!.top)

                // Install a spy factory to prove the top EdgeEffect receives pull + release at the finite edge.
                val factory = SpyEdgeEffectFactory()
                grid.setEdgeEffectFactory(factory)
                drag(grid, dx = 0f, dy = 120f, steps = 8, durationMs = 400L)
                assertEquals(0, findLabel(grid, "Cove")!!.top)
                val topEdge = factory.edgeFor(Gravity.TOP)
                assertNotNull(
                    "${activity.simpleName}: top EdgeEffect must be requested on downward pull",
                    topEdge,
                )
                assertTrue(
                    "${activity.simpleName}: top EdgeEffect must record positive pull (pulls=${topEdge!!.pullCount}, distance=${topEdge.totalPull})",
                    topEdge.pullCount > 0 && topEdge.totalPull > 0f,
                )
                assertTrue(
                    "${activity.simpleName}: top EdgeEffect must release on touch up (releases=${topEdge.releaseCount})",
                    topEdge.releaseCount > 0,
                )

                // Scrolling forward moves through the finite 2-column grid.
                val moved = grid.scrollByPixels(150)
                assertTrue("${activity.simpleName}: grid must scroll vertically", moved > 0)
                assertTrue(findLabel(grid, "Haven")!!.top < 128)
            }
        }
    }

    @Test
    fun carouselClipsPreviewWithoutReflowAndExpandsItIntoHeroOnScroll() {
        for (activity in listOf(CarouselActivity::class.java, CarouselJavaActivity::class.java)) {
            render(activity) { screen ->
                val gallery = screen.findViewById<MaskedCarouselView<*>>(R.id.prints)
                assertEquals(MaskedCarouselView.Preset.HERO, gallery.preset)
                assertTrue(gallery.childCount >= 2)

                val initialHero = gallery.getChildAt(0)
                val initialPreview = gallery.getChildAt(1)
                val heroWidth = initialHero.width
                val previewWidth = initialPreview.width
                assertTrue(
                    "${activity.simpleName}: preview ($previewWidth) must be masked narrower than hero ($heroWidth)",
                    previewWidth < heroWidth,
                )

                // Verify the inner TextView inside the masked preview CarouselWindow retains full hero width (no reflow).
                val innerPreview = findInnerTextView(initialPreview, "Fog Arch")
                assertNotNull(
                    "${activity.simpleName}: inner Fog Arch TextView must exist inside preview window",
                    innerPreview,
                )
                assertEquals(
                    "${activity.simpleName}: masked preview inner TextView must retain full hero width",
                    heroWidth,
                    innerPreview!!.width,
                )
                assertEquals(
                    "${activity.simpleName}: masked preview inner TextView measuredWidth must retain full hero width",
                    heroWidth,
                    innerPreview.measuredWidth,
                )

                // Scroll Fog Arch (adapter position 1) into the hero slot.
                val moved = gallery.scrollByPixels(heroWidth + 8)
                assertTrue("${activity.simpleName}: carousel must scroll horizontally", moved > 0)

                val expandedChild = findChildContainingText(gallery, "Fog Arch")
                assertNotNull(
                    "${activity.simpleName}: Fog Arch must remain attached after scroll",
                    expandedChild,
                )
                assertTrue(
                    "${activity.simpleName}: Fog Arch width (${expandedChild!!.width}) must expand beyond initial preview ($previewWidth)",
                    expandedChild.width > previewWidth,
                )
                assertEquals(
                    "${activity.simpleName}: Fog Arch must reach full hero width",
                    heroWidth,
                    expandedChild.width,
                )
            }
        }
    }

    @Test
    fun pinnedHeaderStaysAtTopDuringChapterThenPushesOffForNextChapter() {
        for (activity in listOf(PinnedActivity::class.java, PinnedJavaActivity::class.java)) {
            render(activity) { screen ->
                val gallery = screen.findViewById<GridPatternView<*>>(R.id.prints)
                assertEquals(14, gallery.count)
                assertEquals("East coast", gallery.getItemAtPosition(0))
                assertEquals("West coast", gallery.getItemAtPosition(7))

                val eastInitial = findLabel(gallery, "East coast")
                assertNotNull(eastInitial)
                assertEquals(gallery.width, eastInitial!!.width)
                assertTrue(
                    "${activity.simpleName}: heading height (${eastInitial.height}) must match motion_heading.xml",
                    eastInitial.height in 48..100,
                )
                assertEquals(0, eastInitial.top)

                // Scroll partway through East coast body tiles: heading stays pinned at top == 0.
                val coveInitialTop = findLabel(gallery, "Cove")!!.top
                gallery.scrollByPixels(140)
                val eastPinned = findLabel(gallery, "East coast")
                assertNotNull(
                    "${activity.simpleName}: East coast must stay pinned while scrolling chapter",
                    eastPinned,
                )
                assertEquals(0, eastPinned!!.top)
                val coveScrolled = findLabel(gallery, "Cove")
                assertTrue(
                    "${activity.simpleName}: body tiles must scroll underneath pinned heading",
                    coveScrolled == null || coveScrolled.top < coveInitialTop,
                )

                // Scroll until West coast arrives near the top and pushes East coast upward.
                var sawPushOff = false
                for (step in 0 until 20) {
                    gallery.scrollByPixels(36)
                    val east = findLabel(gallery, "East coast")
                    val west = findLabel(gallery, "West coast")
                    if (east != null && west != null && east.top < 0 && east.bottom <= west.top) {
                        sawPushOff = true
                        break
                    }
                }
                assertTrue(
                    "${activity.simpleName}: West coast must push East coast off top edge",
                    sawPushOff,
                )

                // Continue scrolling into West coast: West coast pins at top == 0.
                gallery.scrollByPixels(120)
                val westPinned = findLabel(gallery, "West coast")
                assertNotNull(
                    "${activity.simpleName}: West coast must become the pinned heading",
                    westPinned,
                )
                assertEquals(0, westPinned!!.top)
            }
        }
    }

    @Test
    fun nextGridGuideActivitiesProduceThreeColumnsAndRepeatingMosaic() {
        for (activity in listOf(NextGridActivity::class.java, NextGridJavaActivity::class.java)) {
            Robolectric.buildActivity(activity).use { controller ->
                val screen = controller.setup().get()
                val root = screen.findViewById<ViewGroup>(R.id.places)
                root.measure(
                    View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                )
                root.layout(0, 0, 360, 800)
                assertEquals(8, root.childCount)
                assertEquals(findLabel(root, "Arch")!!.top, findLabel(root, "Cove")!!.top)
                assertEquals(findLabel(root, "Arch")!!.left, findLabel(root, "Dock")!!.left)
                assertTrue(findLabel(root, "Gulf")!!.top > findLabel(root, "Dock")!!.bottom)
            }
        }
        for (activity in listOf(NextPatternActivity::class.java, NextPatternJavaActivity::class.java)) {
            Robolectric.buildActivity(activity).use { controller ->
                val screen = controller.setup().get()
                val root = screen.findViewById<ViewGroup>(R.id.places)
                root.measure(
                    View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                )
                root.layout(0, 0, 360, 800)
                assertEquals(8, root.childCount)
                val arch = findLabel(root, "Arch")!!
                val bay = findLabel(root, "Bay")!!
                val fort = findLabel(root, "Fort")!!
                assertEquals(bay.width * 2 + 8, arch.width)
                assertEquals(arch.width, fort.width)
            }
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun previewFragmentsExecuteChaptersLayoutsPinAndDecorations() {
        val photos = listOf(PreviewFragments.Photo(400, 200), PreviewFragments.Photo(300, 600))
        val dimensions = PreviewFragments.Dimensions(photos)
        assertEquals(2.0f, dimensions.getItemAspectRatio(0), 0.0001f)
        assertEquals(0.5f, dimensions.getItemAspectRatio(1), 0.0001f)

        Robolectric.buildActivity(PreviewFragments::class.java).use { controller ->
            val screen = controller.setup().get()

            // chapters(): inserts into Autumn and restarts the mosaic cleanly at index 5.
            val chapterView = GridPatternView<Adapter>(screen)
            val heroGroup = listOf(
                GridPatternItemDefinition(0, 0, 2, 2),
                GridPatternItemDefinition(0, 2, 1, 1),
                GridPatternItemDefinition(1, 2, 1, 1),
            )
            chapterView.addGridPatternGroupDefinition(heroGroup)
            val prints = MutablePrints(
                mutableListOf(
                    PreviewFragments.Photo(100, 100),
                    PreviewFragments.Photo(100, 100),
                    PreviewFragments.Photo(100, 100),
                    PreviewFragments.Photo(100, 100),
                    PreviewFragments.Photo(100, 100),
                    PreviewFragments.Photo(100, 100),
                ),
            )
            screen.chapters(chapterView, prints, PreviewFragments.Photo(200, 100))
            layoutView(chapterView, 360, 1200)
            assertEquals(7, chapterView.count)
            val autumnHero = chapterView.getChildAt(0)
            val winterHero = chapterView.getChildAt(5)
            assertEquals(autumnHero.width, winterHero.width)
            assertEquals(autumnHero.height, winterHero.height)

            // bind(): mixes mosaic highlights with 2-column contacts via SectionLayoutLookup.
            val mixedGallery = GridPatternView<Adapter>(screen)
            val highlights = ArrayAdapter(
                screen,
                android.R.layout.simple_list_item_1,
                listOf("H0", "H1", "H2"),
            )
            val contacts = ArrayAdapter(
                screen,
                android.R.layout.simple_list_item_1,
                listOf("C0", "C1", "C2", "C3"),
            )
            val mixedSections = SectionAdapter(2, false)
            mixedSections.insertSection(0, highlights)
            mixedSections.insertSection(1, contacts)
            val featuredGroup = GridPatternGroupDefinition(true, heroGroup)
            screen.bind(mixedGallery, highlights, featuredGroup, mixedSections)
            layoutView(mixedGallery, 360, 1000)
            val h0 = findLabel(mixedGallery, "H0")!!
            val h1 = findLabel(mixedGallery, "H1")!!
            val c0 = findLabel(mixedGallery, "C0")!!
            val c1 = findLabel(mixedGallery, "C1")!!
            assertTrue(h0.width > h1.width)
            assertEquals(c0.width, c1.width)
            assertEquals(c0.top, c1.top)
            assertEquals(c0.right, c1.left)

            // pin(): pins the section heading at top == 0 while scrolling chapter body tiles.
            val pinnedLayout = screen.pin(screen.resources)
            screen.setContentView(R.layout.motion_pinned)
            val pinnedGallery: GridPatternView<Adapter> = screen.findViewById(R.id.prints)
            val chapterAdapter = ArrayAdapter(
                screen,
                android.R.layout.simple_list_item_1,
                listOf("Autumn") + List(10) { "Leaf $it" },
            )
            val pinnedSections = SectionAdapter(1, false)
            pinnedSections.insertSection(0, chapterAdapter)
            pinnedGallery.setSectionLayoutLookup(ConstantLayoutLookup(pinnedLayout))
            pinnedGallery.adapter = pinnedSections
            layoutView(pinnedGallery, 360, 400)
            assertEquals(0, findLabel(pinnedGallery, "Autumn")!!.top)
            val movedPinned = pinnedGallery.scrollByPixels(160)
            assertTrue("Pinned gallery must scroll vertically", movedPinned > 0)
            assertEquals(0, findLabel(pinnedGallery, "Autumn")!!.top)

            // decorate(): builds a 4-column decorated section and invokes drawBackground on draw.
            val paper = RecordingDecoration()
            val decoratedLayout = screen.decorate(48, 36, paper)
            screen.setContentView(R.layout.motion_pinned)
            val decoratedGallery: GridPatternView<Adapter> = screen.findViewById(R.id.prints)
            val decoratedAdapter = ArrayAdapter(
                screen,
                android.R.layout.simple_list_item_1,
                listOf("Header") + List(4) { "Tile $it" } + listOf("Footer"),
            )
            val decoratedSections = SectionAdapter(1, false)
            decoratedSections.insertSection(0, decoratedAdapter)
            decoratedGallery.setSectionLayoutLookup(ConstantLayoutLookup(decoratedLayout))
            decoratedGallery.adapter = decoratedSections
            layoutView(decoratedGallery, 360, 600)
            val bitmap = Bitmap.createBitmap(360, 600, Bitmap.Config.ARGB_8888)
            decoratedGallery.draw(Canvas(bitmap))
            assertTrue("SectionDecoration.drawBackground must be invoked", paper.drawCalls > 0)
            assertEquals(
                findLabel(decoratedGallery, "Tile 0")!!.top,
                findLabel(decoratedGallery, "Tile 3")!!.top,
            )
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun previewFragmentsExecuteShelfRestoreScrubRevealSeekDragAndTail() {
        val saved = Bundle()
        var savedPosition = 0
        val albumAdapter = FixedSizeAdapter(List(20) { "Photo $it" }, 120, 120)
        val album = object : PreviewFragments.Album {
            override fun getId(): Long = 42L

            override fun getPhotoAdapter(): Adapter = albumAdapter
        }

        Robolectric.buildActivity(PreviewFragments::class.java).use { controller ->
            val screen = controller.setup().get()

            // bindRow() + restore() saves a scrolled shelf position into a Bundle.
            screen.setContentView(R.layout.coast)
            val shelf: ListView<Adapter> = screen.findViewById(R.id.coast)
            screen.bindRow(PreviewFragments.ShelfRow(shelf), album)
            layoutView(shelf, 360, 120)
            val movedShelf = shelf.scrollByPixels(300)
            assertTrue("Shelf must scroll pixels forward before save", movedShelf > 0)
            savedPosition = shelf.firstVisiblePosition
            assertTrue("Shelf must advance firstVisiblePosition before save", savedPosition > 0)
            screen.restore(saved, null)
            assertNotNull(saved.getBundle("albumShelves"))

            // scrub(): scrubs a GridPatternView to the Winter chapter start.
            screen.setContentView(R.layout.motion_pinned)
            val scrubGallery: GridPatternView<Adapter> = screen.findViewById(R.id.prints)
            scrubGallery.addGridPatternGroupDefinition(listOf(GridPatternItemDefinition(0, 0, 1, 1)))
            scrubGallery.adapter = FixedSizeAdapter(List(20) { "Print $it" }, 360, 120)
            layoutView(scrubGallery, 360, 360)
            val scrubber = SectionScrubber(screen)
            screen.scrub(scrubber, scrubGallery, 10)
            assertTrue(scrubber.scrubToKey(12L))
            layoutView(scrubGallery, 360, 360)
            assertEquals(10, scrubGallery.firstVisiblePosition)

            // reveal(): scrolls ListView directly to item 42.
            val revealList = ListView<Adapter>(screen)
            screen.setContentView(revealList)
            revealList.adapter = FixedSizeAdapter(List(60) { "Row $it" }, 360, 60)
            layoutView(revealList, 360, 300)
            screen.reveal(revealList)
            layoutView(revealList, 360, 300)
            assertTrue(
                "Item 42 must be visible after reveal()",
                42 in revealList.firstVisiblePosition..revealList.lastVisiblePosition,
            )

            // seek(): sets SnapAlignment and smoothly scrolls to an existing stable ID (and rejects missing IDs).
            screen.setContentView(R.layout.motion_pinned)
            val seekGallery: GridPatternView<Adapter> = screen.findViewById(R.id.prints)
            seekGallery.addGridPatternGroupDefinition(listOf(GridPatternItemDefinition(0, 0, 1, 1)))
            seekGallery.adapter = StableRangeAdapter(100L, 30)
            layoutView(seekGallery, 360, 360)
            assertTrue(screen.seek(seekGallery, 115L))
            settle()
            layoutView(seekGallery, 360, 360)
            assertTrue(
                "Target stable ID 115 (position 15) must become visible after seek()",
                15 in seekGallery.firstVisiblePosition..seekGallery.lastVisiblePosition,
            )
            assertFalse(screen.seek(seekGallery, 999L))

            // Gesture: returns R.id.grip handle and draws top vs bottom drop indicators for upward vs downward moves.
            val gesture = TestGesture()
            val row = FrameLayout(screen)
            val grip = View(screen)
            grip.id = R.id.grip
            row.addView(grip)
            assertSame(grip, gesture.getDragHandle(row, 0))
            layoutView(row, 200, 60)
            val topBitmap = Bitmap.createBitmap(200, 60, Bitmap.Config.ARGB_8888)
            gesture.onDrawDropTarget(Canvas(topBitmap), row, 2, 0)
            assertNotEquals("Upward move must paint top edge", 0, topBitmap.getPixel(100, 0))
            assertEquals("Upward move must leave bottom edge empty", 0, topBitmap.getPixel(100, 59))
            val bottomBitmap = Bitmap.createBitmap(200, 60, Bitmap.Config.ARGB_8888)
            gesture.onDrawDropTarget(Canvas(bottomBitmap), row, 0, 2)
            assertEquals("Downward move must leave top edge empty", 0, bottomBitmap.getPixel(100, 0))
            assertNotEquals("Downward move must paint bottom edge", 0, bottomBitmap.getPixel(100, 59))

            // append() + stopFollowing(): follows tail on insertion, then stops following once cleared.
            screen.setContentView(R.layout.divider)
            val messagesRoot = screen.findViewById<ViewGroup>(android.R.id.content)
            val dividerChild = messagesRoot.getChildAt(0)
            dividerChild.id = R.id.parchment_view
            val messages: ListView<Adapter> = messagesRoot.findViewById(R.id.parchment_view)
            val tailAdapter = MutableListAdapter(MutableList(12) { "Msg $it" })
            messages.adapter = tailAdapter
            layoutView(messages, 360, 300)
            val previousCount = tailAdapter.count
            tailAdapter.addAll(listOf("Msg 12", "Msg 13", "Msg 14"))
            screen.append(messages, tailAdapter, previousCount, 3)
            layoutView(messages, 360, 300)
            assertEquals(15, messages.count)
            messages.scrollByPixels(2000)
            assertEquals(14, messages.lastVisiblePosition)

            // With follow-tail active from append(), appending at the tail keeps the newest row visible.
            tailAdapter.addAll(listOf("Msg 15", "Msg 16", "Msg 17"))
            tailAdapter.notifyItemRangeInserted(15, 3)
            layoutView(messages, 360, 300)
            assertEquals(18, messages.count)
            assertEquals(17, messages.lastVisiblePosition)

            // Once stopFollowing() clears the threshold, later appends no longer move the viewport.
            screen.stopFollowing(messages)
            tailAdapter.addAll(listOf("Msg 18", "Msg 19", "Msg 20"))
            tailAdapter.notifyItemRangeInserted(18, 3)
            layoutView(messages, 360, 300)
            assertEquals(21, messages.count)
            assertEquals(17, messages.lastVisiblePosition)
        }

        // Verify saved shelf state restores exact scrolled position in a fresh Activity instance.
        Robolectric.buildActivity(PreviewFragments::class.java).use { controller ->
            val restoredScreen = controller.setup().get()
            restoredScreen.restore(Bundle(), saved)
            restoredScreen.setContentView(R.layout.coast)
            val restoredShelf: ListView<Adapter> = restoredScreen.findViewById(R.id.coast)
            restoredScreen.bindRow(PreviewFragments.ShelfRow(restoredShelf), album)
            layoutView(restoredShelf, 360, 120)
            assertEquals(savedPosition, restoredShelf.firstVisiblePosition)
        }
    }

    private fun layoutView(view: View, width: Int, height: Int) {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, width, height)
    }

    private fun findChildContainingText(parent: ViewGroup, label: String): View? {
        for (i in 0 until parent.childCount) {
            val child = parent.getChildAt(i)
            if (findInnerTextView(child, label) != null) return child
        }
        return null
    }

    private fun findInnerTextView(view: View, label: String): TextView? {
        if (view is TextView && view.text.toString() == label) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                val match = findInnerTextView(view.getChildAt(i), label)
                if (match != null) return match
            }
        }
        return null
    }

    private class PhotoAspectAdapter(private val dimensions: PreviewFragments.Dimensions) :
        BaseAdapter(), ItemAspectRatios {
        override fun getCount(): Int = dimensions.photos.size

        override fun getItem(position: Int): PreviewFragments.Photo = dimensions.photos[position]

        override fun getItemId(position: Int): Long = position.toLong()

        override fun getItemAspectRatio(position: Int): Float =
            dimensions.getItemAspectRatio(position)

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = (convertView as? TextView) ?: TextView(parent.context)
            view.text = "Photo $position"
            return view
        }
    }

    private class MutablePrints(private val items: MutableList<PreviewFragments.Photo>) :
        PreviewFragments.Prints() {
        override fun insertAutumnPrint(position: Int, print: PreviewFragments.Photo) {
            items.add(position, print)
        }

        override fun getCount(): Int = items.size

        override fun getItem(position: Int): PreviewFragments.Photo = items[position]

        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = (convertView as? TextView) ?: TextView(parent.context)
            view.text = "Print $position"
            return view
        }
    }

    private class ConstantLayoutLookup(private val layout: SectionLayout) :
        SectionLayoutLookup<Adapter> {
        override fun layoutFor(section: Adapter): SectionLayout = layout
    }

    private class RecordingDecoration : SectionDecoration {
        var drawCalls: Int = 0

        override fun drawBackground(canvas: Canvas, bounds: SectionDrawBounds) {
            drawCalls += 1
        }
    }

    private class FixedSizeAdapter(
        private val items: List<String>,
        private val widthPx: Int,
        private val heightPx: Int,
    ) : BaseAdapter() {
        override fun getCount(): Int = items.size

        override fun getItem(position: Int): String = items[position]

        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = (convertView as? TextView) ?: TextView(parent.context)
            view.text = items[position]
            view.layoutParams = ViewGroup.LayoutParams(widthPx, heightPx)
            return view
        }
    }

    private class StableRangeAdapter(private val firstId: Long, private val total: Int) :
        BaseAdapter() {
        override fun getCount(): Int = total

        override fun getItem(position: Int): Long = firstId + position

        override fun hasStableIds(): Boolean = true

        override fun getItemId(position: Int): Long = firstId + position

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = (convertView as? TextView) ?: TextView(parent.context)
            view.text = "ID ${firstId + position}"
            return view
        }
    }

    private class MutableListAdapter(private val items: MutableList<String>) :
        IncrementalAdapter() {
        fun addAll(extra: List<String>) {
            items.addAll(extra)
        }

        override fun getCount(): Int = items.size

        override fun getItem(position: Int): String = items[position]

        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = (convertView as? TextView) ?: TextView(parent.context)
            view.text = items[position]
            view.layoutParams = ViewGroup.LayoutParams(360, 60)
            return view
        }
    }

    private class TestGesture : PreviewFragments.Gesture() {
        override fun canDrag(position: Int): Boolean = true

        override fun canSwipe(position: Int, direction: Int): Boolean = false

        override fun onMove(from: Int, to: Int): Boolean = true

        override fun onSwipe(position: Int, direction: Int): Boolean = false
    }

    private class SpyEdgeEffect(context: Context) : EdgeEffect(context) {
        var pullCount: Int = 0
        var totalPull: Float = 0f
        var releaseCount: Int = 0

        override fun onPull(deltaDistance: Float) {
            recordPull(deltaDistance)
            super.onPull(deltaDistance)
        }

        override fun onPull(deltaDistance: Float, displacement: Float) {
            recordPull(deltaDistance)
            super.onPull(deltaDistance, displacement)
        }

        override fun onPullDistance(deltaDistance: Float, displacement: Float): Float {
            recordPull(deltaDistance)
            return super.onPullDistance(deltaDistance, displacement)
        }

        override fun onRelease() {
            releaseCount += 1
            super.onRelease()
        }

        private fun recordPull(deltaDistance: Float) {
            if (deltaDistance > 0f) {
                pullCount += 1
                totalPull += deltaDistance
            }
        }
    }

    private class SpyEdgeEffectFactory : CollectionEdgeEffectFactory {
        private val edges = mutableMapOf<Int, SpyEdgeEffect>()

        override fun createEdgeEffect(host: AbstractAdapterView<*, *>, edge: Int): EdgeEffect {
            val effect = SpyEdgeEffect(host.context)
            edges[edge] = effect
            return effect
        }

        fun edgeFor(edge: Int): SpyEdgeEffect? = edges[edge]
    }
}
