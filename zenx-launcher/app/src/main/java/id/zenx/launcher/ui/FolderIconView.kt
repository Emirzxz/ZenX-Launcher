/*
 * ZenX Launcher — original gaming launcher.
 * Copyright 2025 ZenX Launcher contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package id.zenx.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.widget.LinearLayout
import android.widget.TextView
import id.zenx.launcher.util.Ui

/**
 * A folder tile on the workspace: rounded, red-tinted preview of up to
 * four contained app icons plus a label. 1x1 on the grid, like an app.
 */
class FolderIconView(context: Context) : LinearLayout(context) {

    var lastTouchX: Float = 0f
        private set
    var lastTouchY: Float = 0f
        private set

    private val preview = PreviewView(context)
    private val labelView = TextView(context)

    init {
        orientation = VERTICAL
        isClickable = true
        isLongClickable = true
        isFocusable = true

        addView(
            preview,
            LayoutParams(Ui.px(context, 52), Ui.px(context, 52)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = Ui.px(context, 6)
            },
        )

        labelView.gravity = Gravity.CENTER
        labelView.setSingleLine(true)
        labelView.ellipsize = android.text.TextUtils.TruncateAt.END
        labelView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        labelView.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        labelView.setTextColor(Color.WHITE)
        labelView.setShadowLayer(Ui.dp(context, 2f), 0f, Ui.dp(context, 1f), 0xB3000000.toInt())
        labelView.setIncludeFontPadding(false)
        addView(
            labelView,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = Ui.px(context, 4)
            },
        )

        setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastTouchX = ev.x
                    lastTouchY = ev.y
                    v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(80).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    v.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
            }
            false
        }
    }

    fun bind(
        title: String,
        icons: List<Drawable>,
        showLabels: Boolean,
        accent: Int,
    ) {
        preview.setIcons(icons)
        preview.setAccent(accent)
        labelView.text = title
        labelView.visibility = if (showLabels) VISIBLE else INVISIBLE
    }

    /** Draws the rounded folder background and up to 4 member icons. */
    private class PreviewView(context: Context) : android.view.View(context) {

        private val icons = ArrayList<Drawable>(4)
        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var accent: Int = 0xFFFF3B4E.toInt()
        private val rect = RectF()

        fun setIcons(list: List<Drawable>) {
            icons.clear()
            icons.addAll(list.take(4))
            invalidate()
        }

        fun setAccent(color: Int) {
            accent = color
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val r = Ui.dp(context, 14f)
            rect.set(0f, 0f, width.toFloat(), height.toFloat())
            bgPaint.color = (0x59 shl 24) or (accent and 0xFFFFFF)
            canvas.drawRoundRect(rect, r, r, bgPaint)
            strokePaint.color = (0x55 shl 24) or (accent and 0xFFFFFF)
            strokePaint.style = Paint.Style.STROKE
            strokePaint.strokeWidth = Ui.dp(context, 1.5f)
            canvas.drawRoundRect(rect, r, r, strokePaint)

            val pad = Ui.dp(context, 9f)
            val cell = (width - pad * 2) / 2f
            val iconSize = cell - Ui.dp(context, 3f)
            for (i in icons.indices) {
                val cx = pad + cell * (i % 2)
                val cy = pad + cell * (i / 2)
                val icon = icons[i]
                icon.setBounds(0, 0, iconSize.toInt().coerceAtLeast(1), iconSize.toInt().coerceAtLeast(1))
                val save = canvas.save()
                canvas.translate(cx + Ui.dp(context, 1.5f), cy + Ui.dp(context, 1.5f))
                icon.draw(canvas)
                canvas.restoreToCount(save)
            }
        }
    }
}
