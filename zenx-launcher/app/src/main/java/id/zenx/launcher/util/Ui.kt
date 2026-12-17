/*
 * ZenX Launcher — original gaming launcher.
 * Copyright 2025 ZenX Launcher contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package id.zenx.launcher.util

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.View
import android.view.Window
import id.zenx.launcher.ZenXApp

/** Small UI helpers shared across ZenX views. */
object Ui {

    fun dp(context: Context, value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, context.resources.displayMetrics)

    fun px(context: Context, value: Int): Int = dp(context, value.toFloat()).toInt()

    /**
     * The effective accent color. Honors the adaptive (wallpaper-derived)
     * accent when enabled; falls back to the user-chosen accent, then to
     * the classic ZenX red.
     */
    fun accent(context: Context): Int {
        val prefs = (context.applicationContext as ZenXApp).prefs
        val hex = if (prefs.accentAuto) prefs.autoAccent else prefs.accent
        return try {
            Color.parseColor(hex)
        } catch (t: Throwable) {
            Color.parseColor("#FF3B4E")
        }
    }

    /** True when two accent colors are close enough to skip a re-render. */
    fun sameColor(a: Int, b: Int): Boolean = a == b

    /** Darker companion of [color], for gradient ends. */
    fun darken(color: Int, factor: Float = 0.6f): Int {
        val r = (Color.red(color) * factor).toInt().coerceIn(0, 255)
        val g = (Color.green(color) * factor).toInt().coerceIn(0, 255)
        val b = (Color.blue(color) * factor).toInt().coerceIn(0, 255)
        return Color.argb(Color.alpha(color), r, g, b)
    }

    /** Brighter companion of [color]. */
    fun lighten(color: Int, amount: Int = 70): Int {
        val r = (Color.red(color) + amount).coerceAtMost(255)
        val g = (Color.green(color) + amount).coerceAtMost(255)
        val b = (Color.blue(color) + amount).coerceAtMost(255)
        return Color.argb(Color.alpha(color), r, g, b)
    }

    /** Rounded rect card with the ZenX gaming look (dark fill, accent hairline). */
    fun cardDrawable(context: Context, accent: Int, fillAlpha: Int = 0xCC): GradientDrawable {
        val d = GradientDrawable()
        d.shape = GradientDrawable.RECTANGLE
        d.cornerRadius = dp(context, 18f)
        d.setColor((fillAlpha shl 24) or (0x12141C and 0xFFFFFF))
        d.setStroke(1, (0x33 shl 24) or (accent and 0xFFFFFF))
        return d
    }

    /** The stats/numeral face used across the dashboard and HUD elements. */
    fun mono(typeface: Int = Typeface.BOLD): Typeface =
        Typeface.create(Typeface.MONOSPACE, typeface)

    fun condensed(typeface: Int = Typeface.BOLD): Typeface =
        Typeface.create("sans-serif-condensed", typeface)

    /**
     * Transparent system bars with content drawing behind them (a launcher
     * must render under the status bar / gesture nav areas).
     */
    fun edgeToEdge(window: Window) {
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
    }
}

/** Convenience accessor for the app singletons. */
val Context.zenxApp: ZenXApp
    get() = ZenXApp.get(this)
