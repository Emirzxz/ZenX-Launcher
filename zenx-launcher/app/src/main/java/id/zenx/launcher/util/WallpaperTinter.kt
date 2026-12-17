/*
 * ZenX Launcher — original gaming launcher.
 * Copyright 2025 ZenX Launcher contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package id.zenx.launcher.util

import android.app.WallpaperManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable

/**
 * Derives a gaming-friendly accent color from the current wallpaper.
 *
 * Algorithm (dependency-free, no androidx.palette):
 * 1. Downscale the wallpaper to a tiny bitmap (72 px).
 * 2. Bucket pixels into 24 hue bins, weighting by saturation x value so
 *    gray areas contribute almost nothing.
 * 3. Pick the strongest bin and emit a color with fixed, tuned
 *    saturation/value so the accent stays readable on the dark theme.
 * 4. Fall back to the classic ZenX red when the wallpaper is too flat.
 */
object WallpaperTinter {

    private const val BINS = 24
    private const val MIN_SATURATION = 0.28f

    /** Last extraction result, so repeated calls in one session are cheap. */
    @Volatile
    private var lastWallpaperId: Int = Int.MIN_VALUE
    @Volatile
    private var lastResult: Int? = null

    /**
     * Returns an accent color for wallpaper [wallpaperId], or null when the
     * wallpaper yields nothing usable. Cached per wallpaper id.
     */
    fun accentFor(context: android.content.Context, wallpaperId: Int): Int? {
        lastWallpaperId.takeIf { it == wallpaperId }?.let { return lastResult }
        val result = extract(context)
        lastWallpaperId = wallpaperId
        lastResult = result
        return result
    }

    fun resetCache() {
        lastWallpaperId = Int.MIN_VALUE
        lastResult = null
    }

    /**
     * Re-derives the cached adaptive accent when the system wallpaper
     * changed. Returns true when the stored accent changed.
     */
    fun refreshCachedAccent(context: android.content.Context): Boolean {
        val prefs = (context.applicationContext as id.zenx.launcher.ZenXApp).prefs
        if (!prefs.accentAuto) return false
        return try {
            val wm = WallpaperManager.getInstance(context)
            val wallpaperId = try {
                wm.getWallpaperId(WallpaperManager.FLAG_SYSTEM)
            } catch (t: Throwable) {
                -1
            }
            if (wallpaperId == prefs.autoAccentWallpaperId) return false
            val accent = accentFor(context, wallpaperId) ?: return false
            prefs.autoAccent = String.format("#%06X", 0xFFFFFF and accent)
            prefs.autoAccentWallpaperId = wallpaperId
            true
        } catch (t: Throwable) {
            false
        }
    }

    private fun extract(context: android.content.Context): Int? {
        return try {
            val wm = WallpaperManager.getInstance(context)
            // getWallpaper() was removed from newer SDKs; getDrawable(which)
            // is the supported accessor (returns the live wallpaper drawable).
            val drawable: Drawable = wm.getDrawable(WallpaperManager.FLAG_SYSTEM) ?: return null
            val bitmap = drawable.toSmallBitmap(72)
            if (bitmap == null) {
                null
            } else {
                try {
                    pickAccent(bitmap)
                } finally {
                    bitmap.recycle()
                }
            }
        } catch (t: Throwable) {
            null
        }
    }

    private fun Drawable.toSmallBitmap(size: Int): Bitmap? {
        val width = intrinsicWidth
        val height = intrinsicHeight
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        if (width > 0 && height > 0) {
            // Center-crop scale so aspect distortion doesn't skew hues.
            val scale = maxOf(size.toFloat() / width, size.toFloat() / height)
            canvas.translate((size - width * scale) / 2f, (size - height * scale) / 2f)
            canvas.scale(scale, scale)
        } else {
            val bounds = bounds
            if (bounds.isEmpty) setBounds(0, 0, size, size)
        }
        draw(canvas)
        return bitmap
    }

    private fun pickAccent(bitmap: Bitmap): Int? {
        val weights = FloatArray(BINS)
        val hsv = FloatArray(3)
        val step = maxOf(1, bitmap.width / 24)
        for (y in 0 until bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                val c = bitmap.getPixel(x, y)
                Color.colorToHSV(c, hsv)
                val s = hsv[1]
                val v = hsv[2]
                if (s >= MIN_SATURATION && v in 0.15f..0.95f) {
                    val bin = ((hsv[0] / 360f) * BINS).toInt().coerceIn(0, BINS - 1)
                    // Peak sensitivity near mid saturation/value.
                    val score = s * (1f - kotlin.math.abs(v - 0.55f))
                    weights[bin] += score
                }
                x += step
            }
        }
        var bestBin = -1
        var bestWeight = 0f
        for (i in 0 until BINS) {
            if (weights[i] > bestWeight) {
                bestWeight = weights[i]
                bestBin = i
            }
        }
        if (bestBin < 0) return null

        val hue = (bestBin + 0.5f) * 360f / BINS
        // Tuned for the dark ZenX surfaces: vivid but not blinding.
        return Color.HSVToColor(floatArrayOf(hue, 0.66f, 0.80f))
    }
}
