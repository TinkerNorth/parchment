// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.upgrade

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import mobi.parchment.widget.adapterview.ParallaxOptions
import mobi.parchment.widget.adapterview.ParallaxView
import mobi.parchment.widget.adapterview.StableLayoutManagerState
import mobi.parchment.widget.adapterview.listview.ListView

private const val LONG_EDGE_PX = 360
private const val SHORT_EDGE_PX = 256
private const val FOREGROUND_ROW_HEIGHT_PX = 60
private const val BACKGROUND_ROW_HEIGHT_PX = 80
private const val CELL_SPACING_PX = 4
private const val PRE_SCROLL_DIVISOR = 4
private const val DRAG_START_Y = 220f
private const val DRAG_END_Y = 40f
private const val DRAG_STEPS = 6
private const val DRAG_STEP_MS = 16L

private class NestedHost(
    context: Context,
) : FrameLayout(context) {
    var startCalls = 0
        private set
    var preScrollCalls = 0
        private set
    var scrollCalls = 0
        private set
    var stopCalls = 0
        private set

    override fun onStartNestedScroll(
        child: View,
        target: View,
        axes: Int,
    ): Boolean {
        val accepts = axes == View.SCROLL_AXIS_VERTICAL
        if (accepts) startCalls += 1
        return accepts
    }

    override fun onNestedPreScroll(
        target: View,
        dx: Int,
        dy: Int,
        consumed: IntArray,
    ) {
        preScrollCalls += 1
        if (dy != 0) {
            consumed[1] = dy / PRE_SCROLL_DIVISOR
        }
    }

    override fun onNestedScroll(
        target: View,
        dxConsumed: Int,
        dyConsumed: Int,
        dxUnconsumed: Int,
        dyUnconsumed: Int,
    ) {
        scrollCalls += 1
    }

    override fun onStopNestedScroll(child: View) {
        stopCalls += 1
    }
}

class UpgradeActivity : Activity() {
    private val mRows = Rows(FOREGROUND_ROW_HEIGHT_PX)
    private val mJavaProbe = JavaContractProbe()
    private lateinit var mContainer: NestedHost

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        mContainer = NestedHost(this)
        setContentView(mContainer)
        attach()
    }

    private fun attach(): ListView<Rows> {
        val stage = layoutInflater.inflate(R.layout.planes, mContainer, false) as ParallaxView
        stage.layoutDirection = View.LAYOUT_DIRECTION_RTL
        val front = stage.findViewById<ListView<Rows>>(R.id.foreground)
        val back = stage.findViewById<ListView<Rows>>(R.id.background)
        back.adapter = Rows(BACKGROUND_ROW_HEIGHT_PX)
        front.adapter = mRows
        front.setOnScrollListener(mRows)
        val options =
            ParallaxOptions
                .Builder()
                .presentation(ParallaxOptions.Presentation.STRIP)
                .build()
        stage.options = options
        check(stage.options === options)
        mContainer.addView(stage)
        return front
    }

    fun prepare(): Int {
        val front = findViewById<ListView<Rows>>(R.id.foreground)
        val stage = findViewById<ParallaxView>(R.id.stage)
        size(stage)
        check(front.isAttachedToWindow && front.childCount > 1)
        check(front.layoutDirection == View.LAYOUT_DIRECTION_RTL)
        check(front.isNestedScrollingEnabled)
        check(front.startNestedScroll(View.SCROLL_AXIS_VERTICAL))
        check(front.hasNestedScrollingParent())
        front.stopNestedScroll()
        check(!front.hasNestedScrollingParent())
        check(front.getChildAt(1).top - front.getChildAt(0).bottom == CELL_SPACING_PX)
        val back = stage.findViewById<ListView<Rows>>(R.id.background)
        check(back.childCount > 0)

        verifyAccessibility(stage, front, back)

        val backBeforePosition = back.firstVisiblePosition
        val backBeforeTop = back.getChildAt(0).top
        val startsBeforeDrag = mContainer.startCalls
        val stopsBeforeDrag = mContainer.stopCalls
        Touches.drag(front, true, DRAG_START_Y, DRAG_END_Y, DRAG_STEPS, DRAG_STEP_MS)
        check(mContainer.startCalls > startsBeforeDrag) { "Expected real nested scroll start" }
        check(mContainer.preScrollCalls > 0) { "Expected real nested pre-scroll callbacks" }
        check(mContainer.scrollCalls > 0) { "Expected real nested scroll callbacks" }
        check(mContainer.stopCalls > stopsBeforeDrag) { "Expected real nested scroll stop" }
        check(mRows.scrolled()) { "Expected foreground list to scroll on touch drag" }

        val action = AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        check(front.performAccessibilityAction(action, null))
        val position = front.firstVisiblePosition
        check(position > 0)
        check(back.childCount > 0)
        val backProjected =
            back.firstVisiblePosition != backBeforePosition || back.getChildAt(0).top != backBeforeTop
        check(backProjected) {
            "Expected parallax background to project when foreground scrolled to $position"
        }

        size(stage, SHORT_EDGE_PX, LONG_EDGE_PX)
        check(stage.width == SHORT_EDGE_PX && stage.height == LONG_EDGE_PX)
        check(front.width == SHORT_EDGE_PX && front.height == LONG_EDGE_PX)
        check(front.childCount > 1 && front.getChildAt(0).width == SHORT_EDGE_PX)
        check(front.firstVisiblePosition == position) {
            "Lost anchor $position across rotation resize, found ${front.firstVisiblePosition}"
        }

        val state = Parcels.roundTripView(front, classLoader)
        check(state[front.id] is StableLayoutManagerState) {
            "Expected stable-ID list state to be StableLayoutManagerState"
        }
        mContainer.removeView(stage)
        check(!stage.isAttachedToWindow)
        val restored = attach()
        restored.restoreHierarchyState(state)
        size(findViewById(R.id.stage), SHORT_EDGE_PX, LONG_EDGE_PX)
        check(restored.firstVisiblePosition == position) {
            "Lost anchor $position, restored ${restored.firstVisiblePosition}"
        }
        return position
    }

    private fun verifyAccessibility(
        stage: ParallaxView,
        front: ListView<Rows>,
        back: ListView<Rows>,
    ) {
        check(back.importantForAccessibility == View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS) {
            "Expected passive parallax background to hide descendants from accessibility"
        }
        check(back.descendantFocusability == ViewGroup.FOCUS_BLOCK_DESCENDANTS) {
            "Expected passive parallax background to block descendant focus"
        }
        val children = ArrayList<View>()
        stage.addChildrenForAccessibility(children)
        check(children.contains(front)) { "Expected foreground plane in accessibility traversal" }
        check(!children.contains(back)) { "Expected passive background hidden from accessibility traversal" }

        val listNode = front.createAccessibilityNodeInfo()
        val collectionInfo =
            checkNotNull(listNode.collectionInfo) {
                "Expected AccessibilityNodeInfo.CollectionInfo on foreground list"
            }
        check(collectionInfo.rowCount == mRows.count && collectionInfo.columnCount == 1) {
            "Unexpected CollectionInfo ${collectionInfo.rowCount}x${collectionInfo.columnCount}"
        }

        val firstRow = front.getChildAt(0)
        val rowNode = firstRow.createAccessibilityNodeInfo()
        val itemInfo =
            checkNotNull(rowNode.collectionItemInfo) {
                "Expected AccessibilityNodeInfo.CollectionItemInfo on visible row"
            }
        check(itemInfo.rowIndex == 0 && itemInfo.rowSpan == 1 && itemInfo.columnSpan == 1) {
            "Unexpected CollectionItemInfo row=${itemInfo.rowIndex} span=${itemInfo.rowSpan}x${itemInfo.columnSpan}"
        }
        val accessibility = getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        check(firstRow.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)) {
            "Expected ACTION_ACCESSIBILITY_FOCUS to succeed on visible row " +
                "(enabled=${accessibility.isEnabled}, " +
                "touchExploration=${accessibility.isTouchExplorationEnabled}, " +
                "visibility=${firstRow.visibility}, focused=${firstRow.isAccessibilityFocused})"
        }
        check(firstRow.isAccessibilityFocused) {
            "Expected visible row to hold accessibility focus"
        }
    }

    fun verifyRotatedAnchor(expected: Int) {
        val stage = findViewById<ParallaxView>(R.id.stage)
        val front = findViewById<ListView<Rows>>(R.id.foreground)
        size(stage, SHORT_EDGE_PX, LONG_EDGE_PX)
        check(front.width == SHORT_EDGE_PX && front.height == LONG_EDGE_PX && front.childCount > 1)
        check(front.firstVisiblePosition == expected) {
            "Expected anchor $expected after configuration rotation, found ${front.firstVisiblePosition}"
        }
    }

    fun verifyRestoration(expected: Int) {
        verifyRotatedAnchor(expected)
        verifySurface(this)
        CandidateProbes.verifyCore(this)
        CandidateSurfaceProbes.verify(this)
        verify310Surface()
        verifySelectionInvalidation()
        mJavaProbe.verifyCoreContracts(this)
    }

    fun isAsyncVerificationReady(): Boolean = mJavaProbe.isAsyncVerificationReady()

    fun finishAsyncVerification() {
        mJavaProbe.finishAsyncContracts()
    }
}

internal fun size(
    view: View,
    width: Int = LONG_EDGE_PX,
    height: Int = SHORT_EDGE_PX,
) {
    val exact = View.MeasureSpec.EXACTLY
    view.measure(
        View.MeasureSpec.makeMeasureSpec(width, exact),
        View.MeasureSpec.makeMeasureSpec(height, exact),
    )
    view.layout(0, 0, width, height)
}
