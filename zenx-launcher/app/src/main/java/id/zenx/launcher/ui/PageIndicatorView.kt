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

/** Slim page dots; the active page is an elongated accent pill. */
class PageIndicatorView(context: Context) : View(context) {

    var count: Int = 1
        set(value) {
            field = value.coerceAtLeast(1)
            invalidate()
        }

    var active: Int = 0
        set(value) {
            field = value.coerceIn(0, count - 1)
            invalidate()
        }

    var accentColor: Int = 0xFFFF3B4E.toInt()
        set(value) {
            field = value
            invalidate()
        }

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x66FFFFFF
    }

    private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (count <= 0) return
        val dot = height / 3f
        val gap = dot * 1.6f
        val pillExtra = dot * 1.4f
        val totalW = count * dot + (count - 1) * gap + pillExtra
        var x = (width - totalW) / 2f
        val cy = height / 2f
        activePaint.color = accentColor
        for (i in 0 until count) {
            if (i == active) {
                canvas.drawRoundRect(x, cy - dot / 2, x + dot + pillExtra, cy + dot / 2, dot / 2, dot / 2, activePaint)
                x += dot + pillExtra + gap
            } else {
                canvas.drawCircle(x + dot / 2, cy, dot / 2, dotPaint)
                x += dot + gap
            }
        }
    }
}
