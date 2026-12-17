/*
 * ZenX Launcher — original gaming launcher.
 * Copyright 2025 ZenX Launcher contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package id.zenx.launcher.icons

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.util.Log
import android.util.Xml
import id.zenx.launcher.prefs.ZenXPrefs
import java.io.IOException
import org.xmlpull.v1.XmlPullParser

/**
 * Icon pack support via the de-facto ADW/Nova convention: a theme package
 * advertising `org.adw.launcher.THEMES` and shipping an `appfilter.xml`
 * mapping components to drawable names.
 */
class IconPackManager(
    private val context: Context,
    private val prefs: ZenXPrefs,
    private val cache: IconCache,
) {

    data class PackInfo(val packageName: String, val label: String, val icon: Drawable?)

    /** component flat key -> drawable resource name */
    private var mapping: Map<String, String> = emptyMap()
    private var loadedForPack: String? = null
    private var packResources: Resources? = null
    private var packPackage: String? = null

    /** Detects installed icon packs (theme activities + appfilter.xml). */
    fun detectPacks(): List<PackInfo> {
        val pm = context.packageManager
        val result = ArrayList<PackInfo>()
        val intent = Intent(ACTION_THEME)
        val resolveInfos = try {
            pm.queryIntentActivities(intent, 0)
        } catch (t: Throwable) {
            emptyList()
        }
        for (ri in resolveInfos) {
            val pkg = ri.activityInfo.packageName
            if (pkg == context.packageName) continue
            if (!hasAppfilter(pkg)) continue
            val label = try {
                ri.loadLabel(pm)?.toString() ?: pkg
            } catch (t: Throwable) {
                pkg
            }
            val icon = try {
                ri.loadIcon(pm)
            } catch (t: Throwable) {
                null
            }
            result.add(PackInfo(pkg, label, icon))
        }
        return result.sortedBy { it.label.lowercase() }
    }

    private fun hasAppfilter(pkg: String): Boolean {
        return try {
            val res = context.packageManager.getResourcesForApplication(pkg)
            if (res.assets.list("")?.contains(APPFILTER_ASSET) == true) return true
            res.getIdentifier(APPFILTER, "xml", pkg) != 0 ||
                res.getIdentifier(APPFILTER, "raw", pkg) != 0
        } catch (t: Throwable) {
            false
        }
    }

    /** Applies a pack (null = system icons) and resets the icon cache. */
    fun setPack(packageName: String?) {
        prefs.iconPack = packageName
        mapping = emptyMap()
        loadedForPack = null
        packResources = null
        packPackage = null
        cache.clear()
        if (packageName != null) preload()
    }

    /**
     * Parses the pack's appfilter.xml off the main thread so the first
     * render never blocks (large packs ship ~2000 mappings).
     */
    fun preload() {
        if (prefs.iconPack == null) return
        Thread {
            try {
                ensureLoaded()
            } catch (t: Throwable) {
                Log.w(TAG, "Icon pack preload failed", t)
            }
        }.start()
    }

    fun selectedPack(): String? = prefs.iconPack

    /** Ensures the mapping for the currently selected pack is loaded. */
    private fun ensureLoaded(): Boolean {
        val pkg = prefs.iconPack ?: return false
        if (loadedForPack == pkg && packResources != null) return true
        return try {
            val pm = context.packageManager
            val res = pm.getResourcesForApplication(pkg)
            val stream = findAppfilter(res, pkg) ?: return false
            mapping = parseAppfilter(stream, pkg)
            packResources = res
            packPackage = pkg
            loadedForPack = pkg
            true
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to load icon pack $pkg", t)
            false
        }
    }

    private fun findAppfilter(res: Resources, pkg: String): java.io.InputStream? {
        return try {
            res.assets.open(APPFILTER_ASSET)
        } catch (t: IOException) {
            val xmlId = res.getIdentifier(APPFILTER, "xml", pkg)
            val rawId = res.getIdentifier(APPFILTER, "raw", pkg)
            val id = if (xmlId != 0) xmlId else rawId
            if (id != 0) try {
                res.openRawResource(id)
            } catch (t: Throwable) {
                null
            } else null
        }
    }

    private fun parseAppfilter(stream: java.io.InputStream, pkg: String): Map<String, String> {
        val out = HashMap<String, String>()
        try {
            stream.use { input ->
                val parser = Xml.newPullParser()
                parser.setInput(input, null)
                var event = parser.eventType
                while (event != XmlPullParser.END_DOCUMENT) {
                    if (event == XmlPullParser.START_TAG && parser.name == "item") {
                        val component = parser.getAttributeValue(null, "component")
                        val drawable = parser.getAttributeValue(null, "drawable")
                        if (!component.isNullOrBlank() && !drawable.isNullOrBlank()) {
                            val key = normalizeKey(component, pkg)
                            if (key != null) out[key] = drawable
                        }
                    }
                    event = parser.next()
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Bad appfilter.xml in $pkg", t)
        }
        return out
    }

    /**
     * Accepts both `ComponentInfo{pkg/cls}` and `pkg/cls` (with `.Shorthand`)
     * conventions, normalized to `pkg/full.cls`.
     */
    private fun normalizeKey(raw: String, packPkg: String): String? {
        var value = raw.trim()
        if (value.startsWith("ComponentInfo{")) {
            value = value.removePrefix("ComponentInfo{").removeSuffix("}")
        }
        val slash = value.indexOf('/')
        if (slash <= 0) return null
        val pkg = value.substring(0, slash)
        var cls = value.substring(slash + 1)
        if (cls.startsWith(".")) cls = pkg + cls
        if (cls.indexOf('.') <= 0) cls = "$pkg.$cls"
        return "$pkg/$cls"
    }

    /**
     * Returns the icon for [flatKey] (component flattenToString) from the
     * selected pack, or the [fallback] when the pack doesn't cover it.
     */
    fun iconFor(flatKey: String, fallback: Drawable): Drawable {
        if (!ensureLoaded()) return fallback
        val name = mapping[flatKey] ?: return fallback
        val res = packResources ?: return fallback
        val pkg = packPackage ?: return fallback
        val cacheKey = "pack:$pkg:$name"
        return cache.getOrPut(cacheKey) {
            try {
                val id = res.getIdentifier(name, "drawable", pkg)
                if (id != 0) res.getDrawable(id) else null
            } catch (t: Throwable) {
                Log.w(TAG, "Icon $name missing in pack $pkg", t)
                null
            }
        } ?: fallback
    }

    private companion object {
        const val TAG = "ZenXIconPack"
        const val ACTION_THEME = "org.adw.launcher.THEMES"
        const val APPFILTER = "appfilter"
        const val APPFILTER_ASSET = "appfilter.xml"
    }
}
