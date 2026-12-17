/*
 * ZenX Launcher — original gaming launcher.
 * Copyright 2025 ZenX Launcher contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package id.zenx.launcher.ui

import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.widget.OverScroller
import android.view.ViewGroup
import id.zenx.launcher.model.HomeItem
import id.zenx.launcher.util.Ui
import kotlin.math.abs

/**
 * Horizontally paged workspace. Children are [HomeCellLayout] pages laid
 * out flush, one per screen width. Handles fling + snap scrolling; item
 * views receive touches first, so page scrolling happens via interception.
 * Also acts as a [DropRegion] for drag & drop.
 */
class WorkspaceView(context: Context) : ViewGroup(context), DropRegion {

    private val scroller = OverScroller(context)
    private var velocityTracker: VelocityTracker? = null
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFlingPx = Ui.dp(context, 520f)

    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var draggingPage = false

    var currentPage: Int = 0
        private set

    var onPageChanged: ((Int) -> Unit)? = null

    private val pageCount: Int
        get() = childCount

    fun pageLayout(index: Int): HomeCellLayout? =
        if (index in 0 until childCount) getChildAt(index) as HomeCellLayout else null

    fun scrollToPage(index: Int, immediate: Boolean = false) {
        val target = index.coerceIn(0, (childCount - 1).coerceAtLeast(0))
        val x = target * width
        if (immediate) {
            scroller.abortAnimation()
            scrollTo(x, 0)
            setCurrent(target)
        } else {
            scroller.abortAnimation()
            scroller.startScroll(scrollX, 0, x - scrollX, 0, SNAP_DURATION_MS)
            postInvalidateOnAnimation()
        }
    }

    private fun setCurrent(page: Int) {
        val changed = page != currentPage
        currentPage = page
        if (changed) onPageChanged?.invoke(page)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                lastX = ev.x
                draggingPage = false
                scroller.abortAnimation()
                obtainTracker(ev)
                return false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.x - downX
                val dy = ev.y - downY
                if (!draggingPage && abs(dx) > slop && abs(dx) > abs(dy)) {
                    draggingPage = true
                }
                return draggingPage
            }
        }
        return draggingPage
    }

    private fun obtainTracker(ev: MotionEvent) {
        velocityTracker?.recycle()
        velocityTracker = VelocityTracker.obtain()
        velocityTracker?.addMovement(ev)
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        velocityTracker?.addMovement(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (velocityTracker == null) obtainTracker(ev)
                downX = ev.x
                downY = ev.y
                lastX = ev.x
                scroller.abortAnimation()
            }
            MotionEvent.ACTION_MOVE -> {
                if (draggingPage || abs(ev.x - downX) > slop) draggingPage = true
                if (draggingPage) {
                    val dx = lastX - ev.x
                    lastX = ev.x
                    val target = (scrollX + dx).toInt().coerceIn(0, maxScroll())
                    scrollTo(target, 0)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (draggingPage) {
                    val tracker = velocityTracker
                    tracker?.computeCurrentVelocity(1000)
                    val vx = tracker?.xVelocity ?: 0f
                    val nearest = Math.round(scrollX.toFloat() / width)
                    val target = when {
                        vx < -minFlingPx && nearest <= currentPage -> currentPage + 1
                        vx > minFlingPx && nearest >= currentPage -> currentPage - 1
                        else -> nearest
                    }.coerceIn(0, (childCount - 1).coerceAtLeast(0))
                    scrollToPage(target)
                }
                draggingPage = false
                velocityTracker?.recycle()
                velocityTracker = null
            }
        }
        return true
    }

    private fun maxScroll(): Int = (childCount - 1).coerceAtLeast(0) * width

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollTo(scroller.currX.coerceIn(0, maxScroll()), scroller.currY)
            postInvalidateOnAnimation()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            child.measure(
                MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY),
            )
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            child.layout(i * width, 0, (i + 1) * width, height)
        }
        if (width > 0) scrollToPage(currentPage, immediate = true)
    }

    // ---- DropRegion -------------------------------------------------------

    override fun hit(rootX: Float, rootY: Float): Boolean {
        val localX = rootX - x
        val localY = rootY - y
        return localX >= 0 && localX < width && localY >= 0 && localY < height
    }

    override fun slotAt(rootX: Float, rootY: Float, cs: Int, rs: Int): Slot? {
        val localX = rootX - x
        val localY = rootY - y
        if (localX < 0 || localX >= width || localY < 0 || localY >= height) return null
        val contentX = localX + scrollX
        val pageIdx = (contentX / width).toInt().coerceIn(0, (childCount - 1).coerceAtLeast(0))
        val page = pageLayout(pageIdx) ?: return null
        val inPageX = contentX - pageIdx * width
        val slot = page.slotFromPoint(inPageX, localY, cs, rs)
        return slot.copy(page = pageIdx)
    }

    override fun occupantAt(slot: Slot): HomeItem? {
        val page = pageLayout(slot.page) ?: return null
        return page.itemAt(slot.col, slot.row)
    }

    override fun highlight(slot: Slot?) {
        for (index in 0 until childCount) {
            val page = getChildAt(index) as HomeCellLayout
            page.setHighlight(if (slot != null && slot.page == index) slot else null)
        }
    }

    override fun clearHighlight() {
        for (index in 0 until childCount) {
            (getChildAt(index) as HomeCellLayout).setHighlight(null)
        }
    }

    private companion object {
        const val SNAP_DURATION_MS = 320
    }
}
