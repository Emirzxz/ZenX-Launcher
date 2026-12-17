/*
 * ZenX Launcher — original gaming launcher.
 * Copyright 2025 ZenX Launcher contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package id.zenx.launcher.icons

import android.graphics.drawable.Drawable
import android.util.LruCache

/**
 * Simple process-wide icon cache. A launcher touches hundreds of icons,
 * so this keeps decode costs down while bounding memory usage.
 */
class IconCache {

    private val cache = object : LruCache<String, Drawable>(32 * 1024) {
        override fun sizeOf(key: String, value: Drawable): Int = 4
    }

    operator fun get(key: String): Drawable? = cache.get(key)

    fun put(key: String, drawable: Drawable) {
        cache.put(key, drawable)
    }

    fun getOrPut(key: String, loader: () -> Drawable?): Drawable? {
        val hit = cache.get(key)
        if (hit != null) return hit
        val value = loader() ?: return null
        cache.put(key, value)
        return value
    }

    fun clear() = cache.evictAll()
}
