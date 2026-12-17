/*
 * ZenX Launcher — original gaming launcher.
 * Copyright 2025 ZenX Launcher contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package id.zenx.launcher.model

import android.content.ComponentName
import android.graphics.drawable.Drawable

/** A single launchable app as shown in the drawer / home grid. */
data class AppEntry(
    val component: ComponentName,
    val label: String,
    val icon: Drawable,
    val isGame: Boolean,
) {
    /** Stable persistence key, e.g. "com.example.app/com.example.app.MainActivity". */
    val flatKey: String
        get() = component.flattenToString()
}
