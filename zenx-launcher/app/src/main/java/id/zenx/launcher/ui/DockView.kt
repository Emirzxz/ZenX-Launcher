/*
 * ZenX Launcher — original gaming launcher.
 * Copyright 2025 ZenX Launcher contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package id.zenx.launcher.ui

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import id.zenx.launcher.model.AppEntry
import id.zenx.launcher.model.HomeItem
import id.zenx.launcher.util.Ui

/**
 * Fixed dock row. Each cell is a FrameLayout so drag highlights and empty
 * slots are easy to manage. Implements [DropRegion] for dock drops.
 */
class DockView(context: Context) : LinearLayout(context), DropRegion {

    private val cells = ArrayList<FrameLayout>()
    private var highlightIndex: Int? = null
    private var normalCellBg: GradientDrawable? = null
    private var highlightCellBg: GradientDrawable? = null
    private var accentColor: Int = 0xFFFF3B4E.toInt()

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        orientation = HORIZONTAL
    }

    /**
     * Rebuilds the dock cells. [onLongPress] receives (view, index, touchX, touchY).
     */
    fun render(
        keys: List<String?>,
        cellCount: Int,
        accent: Int,
        showLabels: Boolean,
        resolver: (String) -> AppEntry?,
        onClick: (AppEntry) -> Unit,
        onLongPress: (View, Int, Float, Float) -> Unit,
    ) {
        accentColor = accent
        cells.clear()
        removeAllViews()
        normalCellBg = GradientDrawable().apply {
            cornerRadius = Ui.dp(context, 14f)
            setColor(0x00000000)
        }
        highlightCellBg = GradientDrawable().apply {
            cornerRadius = Ui.dp(context, 14f)
            setColor((0x40 shl 24) or (accent and 0xFFFFFF))
            setStroke(Ui.px(context, 2), (0xCC shl 24) or (accent and 0xFFFFFF))
        }

        val safeKeys = List(cellCount) { keys.getOrNull(it) }
        for (i in 0 until cellCount) {
            val cell = FrameLayout(context)
            cell.isClickable = true
            cell.background = normalCellBg
            val key = safeKeys[i]
            if (key != null) {
                val entry = resolver(key)
                if (entry != null) {
                    val icon = AppIconView(context)
                    icon.tag = key
                    icon.bind(entry.label, entry.icon, showLabels, accent)
                    icon.setPadding(Ui.px(context, 4), 0, Ui.px(context, 4), 0)
                    icon.setOnClickListener { onClick(entry) }
                    var lx = 0f
                    var ly = 0f
                    icon.setOnTouchListener { v, ev ->
                        if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
                            lx = ev.x
                            ly = ev.y
                            v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(80).start()
                        } else if (ev.actionMasked == android.view.MotionEvent.ACTION_UP ||
                            ev.actionMasked == android.view.MotionEvent.ACTION_CANCEL
                        ) {
                            v.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                        }
                        false
                    }
                    icon.setOnLongClickListener {
                        onLongPress(icon, i, lx, ly)
                        true
                    }
                    cell.addView(
                        icon,
                        LayoutParams(
                            LayoutParams.MATCH_PARENT,
                            LayoutParams.MATCH_PARENT,
                        ),
                    )
                }
            }
            addView(
                cell,
                LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply {
                    marginEnd = Ui.px(context, 4)
                },
            )
            cells.add(cell)
        }
        highlightIndex = null
    }

    private fun indexOfRootPoint(rootX: Float, rootY: Float): Int? {
        val localX = rootX - x
        val localY = rootY - y
        if (localX < 0 || localX >= width || localY < 0 || localY >= height) return null
        for (i in cells.indices) {
            val c = cells[i]
            if (localX >= c.x && localX < c.x + c.width) return i
        }
        return null
    }

    // ---- DropRegion -------------------------------------------------------

    override fun hit(rootX: Float, rootY: Float): Boolean =
        indexOfRootPoint(rootX, rootY) != null

    override fun slotAt(rootX: Float, rootY: Float, cs: Int, rs: Int): Slot? {
        val index = indexOfRootPoint(rootX, rootY) ?: return null
        return Slot.dock(index)
    }

    override fun occupantAt(slot: Slot): HomeItem? {
        if (slot.page != Slot.DOCK_PAGE) return null
        val cell = cells.getOrNull(slot.col) ?: return null
        if (cell.childCount == 0) return null
        val tag = (cell.getChildAt(0) as? AppIconView)?.tag as? String ?: return null
        return HomeItem.App(tag, 0, 0, 1, 1)
    }

    override fun highlight(slot: Slot?) {
        val index = if (slot != null && slot.page == Slot.DOCK_PAGE) slot.col else null
        if (index == highlightIndex) return
        highlightIndex = index
        cells.forEachIndexed { i, cell ->
            cell.background = if (i == index) highlightCellBg else normalCellBg
        }
    }

    override fun clearHighlight() {
        highlight(null)
    }

    companion object {
        /** Preferred dock apps, tried in order, matched by package prefix. */
        val DOCK_PREFS = listOf(
            "com.android.dialer",
            "com.google.android.dialer",
            "com.android.mms",
            "com.google.android.apps.messaging",
            "com.android.messaging",
            "com.android.chrome",
            "com.google.android.googlequicksearchbox",
            "com.google.android.apps.photos",
            "com.android.camera2",
            "com.google.android.GoogleCamera",
            "com.sec.android.app.camera",
            "com.mediatek.camera",
        )
    }
}
