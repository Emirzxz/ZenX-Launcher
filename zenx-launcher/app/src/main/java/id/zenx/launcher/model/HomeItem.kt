/*
 * ZenX Launcher — original gaming launcher.
 * Copyright 2025 ZenX Launcher contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package id.zenx.launcher.model

/**
 * An item placed on the workspace grid.
 *
 * [col]/[row] are the top-left cell; [colSpan]/[rowSpan] the size.
 * Instances are immutable — mutate the lists that hold them via copy().
 */
sealed class HomeItem {
    abstract val col: Int
    abstract val row: Int
    abstract val colSpan: Int
    abstract val rowSpan: Int

    data class App(
        val key: String,
        override val col: Int,
        override val row: Int,
        override val colSpan: Int = 1,
        override val rowSpan: Int = 1,
    ) : HomeItem()

    /** The built-in ZenX gaming dashboard (clock + performance readouts). */
    data class Dashboard(
        override val col: Int,
        override val row: Int,
        override val colSpan: Int,
        override val rowSpan: Int = 2,
    ) : HomeItem()

    /**
     * A user folder. Contents and title live in the layout store, keyed by
     * [id]; the grid only tracks the slot.
     */
    data class Folder(
        val id: String,
        override val col: Int,
        override val row: Int,
        override val colSpan: Int = 1,
        override val rowSpan: Int = 1,
    ) : HomeItem()

    /** A hosted third-party app widget. */
    data class Widget(
        val hostId: Int,
        val provider: String,
        override val col: Int,
        override val row: Int,
        override val colSpan: Int,
        override val rowSpan: Int,
    ) : HomeItem()
}
