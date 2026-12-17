/*
 * ZenX Launcher — original gaming launcher.
 * Copyright 2025 ZenX Launcher contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package id.zenx.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import android.view.ViewGroup
import id.zenx.launcher.model.HomeItem
import id.zenx.launcher.util.Ui

/**
 * One workspace page: a cols x rows cell grid that positions item views by
 * (col,row,span). Cell math lives here; the item model stays in MainActivity.
 */
class HomeCellLayout(
    context: Context,
    val cols: Int,
    val rows: Int,
) : ViewGroup(context) {

    /** Gap between cells, px. */
    var gap: Float = Ui.dp(context, 6f)
        set(value) {
            field = value
            requestLayout()
        }

    /** Highlight state for drag & drop feedback. */
    private var highlight: Slot? = null
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val highlightFill = Paint(Paint.ANTI_ALIAS_FLAG)

    var cellW: Float = 0f
        private set
    var cellH: Float = 0f
        private set

    class CellParams(
        val col: Int,
        val row: Int,
        val cs: Int,
        val rs: Int,
    ) : LayoutParams(WRAP_CONTENT, WRAP_CONTENT)

    override fun generateDefaultLayoutParams(): LayoutParams = CellParams(0, 0, 1, 1)

    override fun checkLayoutParams(p: LayoutParams): Boolean = p is CellParams

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        cellW = (w - paddingLeft - paddingRight - gap * (cols - 1)) / cols
        cellH = (h - paddingTop - paddingBottom - gap * (rows - 1)) / rows
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val p = child.layoutParams
            if (p is CellParams) {
                val cw = (cellW * p.cs + gap * (p.cs - 1)).toInt()
                val chh = (cellH * p.rs + gap * (p.rs - 1)).toInt()
                child.measure(
                    MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(chh, MeasureSpec.EXACTLY),
                )
            } else {
                measureChild(child, widthMeasureSpec, heightMeasureSpec)
            }
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val p = child.layoutParams
            if (p is CellParams) {
                val left = paddingLeft + (p.col * (cellW + gap)).toInt()
                val top = paddingTop + (p.row * (cellH + gap)).toInt()
                val right = left + (cellW * p.cs + gap * (p.cs - 1)).toInt()
                val bottom = top + (cellH * p.rs + gap * (p.rs - 1)).toInt()
                child.layout(left, top, right.coerceAtMost(width), bottom.coerceAtMost(height))
            } else {
                child.layout(0, 0, child.measuredWidth, child.measuredHeight)
            }
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        drawHighlight(canvas)
    }

    private fun drawHighlight(canvas: Canvas) {
        val slot = highlight ?: return
        val accent = Ui.accent(context)
        val left = paddingLeft + slot.col * (cellW + gap)
        val top = paddingTop + slot.row * (cellH + gap)
        val right = left + slot.cs * cellW + (slot.cs - 1) * gap
        val bottom = top + slot.rs * cellH + (slot.rs - 1) * gap
        highlightPaint.color = accent
        highlightPaint.style = Paint.Style.STROKE
        highlightPaint.strokeWidth = Ui.dp(context, 2f)
        highlightFill.color = (0x40 shl 24) or (accent and 0xFFFFFF)
        highlightFill.style = Paint.Style.FILL
        canvas.drawRoundRect(left, top, right, bottom, Ui.dp(context, 10f), Ui.dp(context, 10f), highlightFill)
        canvas.drawRoundRect(left, top, right, bottom, Ui.dp(context, 10f), Ui.dp(context, 10f), highlightPaint)
    }

    fun setHighlight(slot: Slot?) {
        if (highlight != slot) {
            highlight = slot
            invalidate()
        }
    }

    /** Item view occupying the given cell (top-left anchored), if any. */
    fun itemAt(col: Int, row: Int): HomeItem? {
        for (i in 0 until childCount) {
            val p = getChildAt(i).layoutParams as? CellParams ?: continue
            val tag = getChildAt(i).tag as? HomeItem ?: continue
            if (col >= p.col && col < p.col + p.cs && row >= p.row && row < p.row + p.rs) return tag
        }
        return null
    }

    /**
     * Clamps the pointer position to a valid placement slot for an item of
     * size (cs, rs). Always returns a slot for coordinates inside the page.
     */
    fun slotFromPoint(x: Float, y: Float, cs: Int, rs: Int): Slot {
        val stepX = cellW + gap
        val stepY = cellH + gap
        val col = (((x - paddingLeft) / stepX).toInt()).coerceIn(0, (cols - cs).coerceAtLeast(0))
        val row = (((y - paddingTop) / stepY).toInt()).coerceIn(0, (rows - rs).coerceAtLeast(0))
        return Slot(-1, col, row, cs, rs)
    }

    /** First free (col,row) for an item of size (cs,rs), or null. */
    fun firstFree(cs: Int, rs: Int): Pair<Int, Int>? {
        for (row in 0..(rows - rs)) {
            for (col in 0..(cols - cs)) {
                if (canPlace(col, row, cs, rs, ignoreTag = null)) return col to row
            }
        }
        return null
    }

    /** True when the region is inside the grid and unoccupied. */
    fun canPlace(col: Int, row: Int, cs: Int, rs: Int, ignoreTag: HomeItem?): Boolean {
        if (col < 0 || row < 0 || col + cs > cols || row + rs > rows) return false
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val p = child.layoutParams as? CellParams ?: continue
            if (ignoreTag != null && child.tag === ignoreTag) continue
            val overlap = p.col < col + cs && col < p.col + p.cs &&
                p.row < row + rs && row < p.row + p.rs
            if (overlap) return false
        }
        return true
    }
}
