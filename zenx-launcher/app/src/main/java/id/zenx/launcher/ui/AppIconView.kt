/*
 * ZenX Launcher — original gaming launcher.
 * Copyright 2025 ZenX Launcher contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package id.zenx.launcher.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import id.zenx.launcher.util.Ui

/**
 * An app icon + label tile used on the workspace and in the dock.
 * Provides the touch recording DragController needs and press feedback.
 */
class AppIconView(context: Context) : FrameLayout(context) {

    val iconView: ImageView = ImageView(context)
    val labelView: TextView = TextView(context)

    private var lastTouchX = 0f
    private var lastTouchY = 0f

    init {
        isClickable = true
        isLongClickable = true
        isFocusable = true

        iconView.scaleType = ImageView.ScaleType.FIT_CENTER
        addView(
            iconView,
            LayoutParams(
                dp(52),
                dp(52),
                Gravity.CENTER_HORIZONTAL or Gravity.TOP,
            ).apply { topMargin = dp(6) },
        )

        labelView.gravity = Gravity.CENTER
        labelView.setSingleLine(true)
        labelView.ellipsize = android.text.TextUtils.TruncateAt.END
        labelView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        labelView.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        labelView.setIncludeFontPadding(false)
        addView(
            labelView,
            LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_HORIZONTAL or Gravity.TOP,
            ).apply { topMargin = dp(62) },
        )

        // Record the pointer for drag starts + press feedback.
        setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastTouchX = ev.x
                    lastTouchY = ev.y
                    v.animate().scaleX(PRESS_SCALE).scaleY(PRESS_SCALE)
                        .setDuration(80).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    v.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
            }
            false
        }
    }

    /** The stored touch offset inside this view (for drag ghost placement). */
    fun lastTouch(): Pair<Float, Float> = lastTouchX to lastTouchY

    fun bind(entryLabel: String, icon: Drawable, showLabels: Boolean, accent: Int) {
        iconView.setImageDrawable(icon)
        labelView.text = entryLabel
        labelView.visibility = if (showLabels) View.VISIBLE else View.INVISIBLE
        labelView.setTextColor(Color.WHITE)
        labelView.setShadowLayer(dp(2f), 0f, dp(1f), 0xB3000000.toInt())
    }

    private fun dp(v: Int): Int = Ui.px(context, v)

    private fun dp(v: Float): Float = Ui.dp(context, v)

    private companion object {
        const val PRESS_SCALE = 0.92f
    }
}
