/*
 * ZenX Launcher — original gaming launcher.
 * Copyright 2025 ZenX Launcher contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package id.zenx.launcher.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageView
import android.view.ViewGroup
import id.zenx.launcher.model.HomeItem

/**
 * A drop slot. [page] indexes the workspace pages; [page] == [DOCK_PAGE]
 * means the dock, with [col] as the dock cell index.
 */
data class Slot(
    val page: Int,
    val col: Int,
    val row: Int,
    val cs: Int,
    val rs: Int,
) {
    companion object {
        const val DOCK_PAGE = -1
        fun dock(index: Int) = Slot(DOCK_PAGE, index, 0, 1, 1)
    }
}

/** Where dragged items can land. Coordinates are root-view local. */
interface DropRegion {
    fun hit(rootX: Float, rootY: Float): Boolean
    fun slotAt(rootX: Float, rootY: Float, cs: Int, rs: Int): Slot?
    fun occupantAt(slot: Slot): HomeItem?
    fun highlight(slot: Slot?)
    fun clearHighlight()
}

/**
 * Long-press initiated drag & drop with a bitmap "ghost" of the dragged
 * view. A release without movement is reported through [Callbacks.onDragNoMove]
 * so the caller can show the item context menu instead.
 *
 * Because a long-press callback carries no pointer coordinates, the drag
 * start position is reconstructed as (origin view screen offset + stored
 * touch offset inside that view). Everything after that uses MotionEvent.rawX/rawY.
 */
class DragController(
    private val context: Context,
    private val root: ViewGroup,
    private val overlay: ViewGroup,
    private val callbacks: Callbacks,
) {

    interface Callbacks {
        fun dragRegions(): List<DropRegion>
        fun onDrop(item: HomeItem, from: Slot, to: Slot)
        fun onDragNoMove(item: HomeItem, from: Slot)
        fun onDragCancelled(item: HomeItem, from: Slot)
    }

    private class Session(
        val item: HomeItem,
        val from: Slot,
        val originView: View,
        val dragView: ImageView,
        val rootOffX: Float,
        val rootOffY: Float,
        val startRawX: Float,
        val startRawY: Float,
        val offX: Float,
        val offY: Float,
        var moved: Boolean = false,
    )

    private var session: Session? = null
    private var lastEndTime = 0L
    private val slop: Int = ViewConfiguration.get(context).scaledTouchSlop

    val isDragging: Boolean
        get() = session != null

    /** True shortly after a drag ended — lets click listeners swallow the
     * stale UP that can arrive after a long-press drag. */
    fun recentlyEnded(): Boolean =
        SystemClock.elapsedRealtime() - lastEndTime < 400L

    fun startDrag(originView: View, item: HomeItem, from: Slot, touchX: Float, touchY: Float) {
        if (session != null) return
        val w = originView.width
        val h = originView.height
        if (w <= 0 || h <= 0) return
        originView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)

        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        originView.draw(canvas)

        val dragView = ImageView(context)
        dragView.setImageBitmap(bmp)
        dragView.layoutParams = FrameLayout.LayoutParams(w, h)

        val rootOffset = screenOffset(root)
        val viewOffset = screenOffset(originView)
        val startRawX = viewOffset.first + touchX
        val startRawY = viewOffset.second + touchY

        dragView.translationX = viewOffset.first - rootOffset.first
        dragView.translationY = viewOffset.second - rootOffset.second

        originView.visibility = View.INVISIBLE
        overlay.addView(dragView)
        session = Session(
            item, from, originView, dragView,
            rootOffset.first, rootOffset.second,
            startRawX, startRawY, touchX, touchY,
        )
    }

    /**
     * Called from the root view's [ViewGroup.dispatchTouchEvent] while a
     * drag session is active — the original view owns the touch stream, so
     * the root must forward it here (rawX/rawY make this space-independent).
     */
    fun onTouchEvent(ev: MotionEvent): Boolean {
        if (session == null) return false
        handleTouch(ev)
        return true
    }

    private fun handleTouch(ev: MotionEvent) {
        val s = session ?: return
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.rawX - s.startRawX
                val dy = ev.rawY - s.startRawY
                if (!s.moved && dx * dx + dy * dy > slop.toFloat() * slop) s.moved = true
                if (s.moved) {
                    s.dragView.translationX = (ev.rawX - s.offX) - s.rootOffX
                    s.dragView.translationY = (ev.rawY - s.offY) - s.rootOffY
                    updateHighlight(ev.rawX - s.rootOffX, ev.rawY - s.rootOffY, s.item)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val item = s.item
                val from = s.from
                val moved = s.moved
                val isUp = ev.actionMasked == MotionEvent.ACTION_UP
                var target: Slot? = null
                if (moved && isUp) {
                    target = slotUnder(ev.rawX - s.rootOffX, ev.rawY - s.rootOffY, item)
                }
                endDrag()
                when {
                    moved && isUp && target != null && target != from ->
                        callbacks.onDrop(item, from, target)
                    !moved ->
                        callbacks.onDragNoMove(item, from)
                    else ->
                        callbacks.onDragCancelled(item, from)
                }
            }
        }
    }

    private fun endDrag() {
        val s = session ?: return
        session = null
        lastEndTime = SystemClock.elapsedRealtime()
        callbacks.dragRegions().forEach { it.clearHighlight() }
        overlay.removeView(s.dragView)
        s.dragView.setImageDrawable(null)
        s.originView.visibility = View.VISIBLE
    }

    private fun updateHighlight(rootX: Float, rootY: Float, item: HomeItem) {
        callbacks.dragRegions().forEach { region ->
            region.highlight(region.slotAt(rootX, rootY, item.colSpan, item.rowSpan))
        }
    }

    private fun slotUnder(rootX: Float, rootY: Float, item: HomeItem): Slot? {
        for (region in callbacks.dragRegions()) {
            val slot = region.slotAt(rootX, rootY, item.colSpan, item.rowSpan)
            if (slot != null) return slot
        }
        return null
    }

    private fun screenOffset(view: View): Pair<Float, Float> {
        val location = IntArray(2)
        view.getLocationOnScreen(location)
        return location[0].toFloat() to location[1].toFloat()
    }
}
