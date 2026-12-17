/*
 * ZenX Launcher — original gaming launcher.
 * Copyright 2025 ZenX Launcher contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package id.zenx.launcher.prefs

import android.content.Context
import android.content.SharedPreferences

/** All ZenX settings + the persisted home layout, in one small wrapper. */
class ZenXPrefs(context: Context) {

    private val sp: SharedPreferences =
        context.getSharedPreferences("zenx_prefs", Context.MODE_PRIVATE)

    /** Dirty flag consumed by MainActivity so it can rebuild on return. */
    var uiDirty: Boolean
        get() = sp.getBoolean(KEY_UI_DIRTY, false)
        set(value) = sp.edit().putBoolean(KEY_UI_DIRTY, value).apply()

    fun consumeUiDirty(): Boolean {
        if (!uiDirty) return false
        uiDirty = false
        return true
    }

    /** Accent color as #RRGGBB. Default ZenX red. */
    var accent: String
        get() = sp.getString(KEY_ACCENT, DEFAULT_ACCENT) ?: DEFAULT_ACCENT
        set(value) = sp.edit().putString(KEY_ACCENT, value).apply()

    var columns: Int
        get() = sp.getInt(KEY_COLUMNS, 4)
        set(value) = sp.edit().putInt(KEY_COLUMNS, value.coerceIn(3, 6)).apply()

    var rows: Int
        get() = sp.getInt(KEY_ROWS, 5)
        set(value) = sp.edit().putInt(KEY_ROWS, value.coerceIn(3, 7)).apply()

    var showLabels: Boolean
        get() = sp.getBoolean(KEY_LABELS, true)
        set(value) = sp.edit().putBoolean(KEY_LABELS, value).apply()

    var showDashboard: Boolean
        get() = sp.getBoolean(KEY_DASHBOARD, true)
        set(value) = sp.edit().putBoolean(KEY_DASHBOARD, value).apply()

    var clock24h: Boolean
        get() = sp.getBoolean(KEY_CLOCK24H, true)
        set(value) = sp.edit().putBoolean(KEY_CLOCK24H, value).apply()

    /** Package name of the selected icon pack, or null for system icons. */
    var iconPack: String?
        get() = sp.getString(KEY_ICON_PACK, null)
        set(value) = sp.edit().putString(KEY_ICON_PACK, value).apply()

    /** Serialized home layout (see HomeLayoutIO). */
    var layoutJson: String?
        get() = sp.getString(KEY_LAYOUT, null)
        set(value) = sp.edit().putString(KEY_LAYOUT, value).apply()

    /** Whether the first-run "set as default" dialog was already shown. */
    var firstRunDone: Boolean
        get() = sp.getBoolean(KEY_FIRST_RUN, false)
        set(value) = sp.edit().putBoolean(KEY_FIRST_RUN, value).apply()

    /**
     * Manual dashboard shortcuts (app flat keys). Empty = auto-detect games.
     */
    var gameShortcuts: Set<String>
        get() = sp.getStringSet(KEY_SHORTCUTS, emptySet()) ?: emptySet()
        set(value) = sp.edit().putStringSet(KEY_SHORTCUTS, value).apply()

    /**
     * Adaptive accent: derive the accent color from the current wallpaper
     * instead of the user-chosen accent.
     */
    var accentAuto: Boolean
        get() = sp.getBoolean(KEY_ACCENT_AUTO, false)
        set(value) = sp.edit().putBoolean(KEY_ACCENT_AUTO, value).apply()

    /** Last accent derived from a wallpaper, as #RRGGBB (cached). */
    var autoAccent: String
        get() = sp.getString(KEY_AUTO_ACCENT, DEFAULT_ACCENT) ?: DEFAULT_ACCENT
        set(value) = sp.edit().putString(KEY_AUTO_ACCENT, value).apply()

    /** Wallpaper id the cached [autoAccent] was derived from. */
    var autoAccentWallpaperId: Int
        get() = sp.getInt(KEY_AUTO_ACCENT_WP, -1)
        set(value) = sp.edit().putInt(KEY_AUTO_ACCENT_WP, value).apply()

    fun clearLayout() {
        sp.edit().remove(KEY_LAYOUT).apply()
    }

    private companion object {
        const val KEY_UI_DIRTY = "ui_dirty"
        const val KEY_ACCENT = "accent"
        const val KEY_COLUMNS = "columns"
        const val KEY_ROWS = "rows"
        const val KEY_LABELS = "show_labels"
        const val KEY_DASHBOARD = "show_dashboard"
        const val KEY_CLOCK24H = "clock_24h"
        const val KEY_ICON_PACK = "icon_pack"
        const val KEY_LAYOUT = "layout_json"
        const val KEY_FIRST_RUN = "first_run_done"
        const val KEY_SHORTCUTS = "game_shortcuts"
        const val KEY_ACCENT_AUTO = "accent_auto"
        const val KEY_AUTO_ACCENT = "auto_accent"
        const val KEY_AUTO_ACCENT_WP = "auto_accent_wp"
        const val DEFAULT_ACCENT = "#FF3B4E"
    }
}
