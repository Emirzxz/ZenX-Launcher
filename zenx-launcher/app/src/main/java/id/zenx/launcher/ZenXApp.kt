/*
 * ZenX Launcher — original gaming launcher.
 * Copyright 2025 ZenX Launcher contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package id.zenx.launcher

import android.app.Application
import id.zenx.launcher.icons.IconCache
import id.zenx.launcher.icons.IconPackManager
import id.zenx.launcher.prefs.ZenXPrefs
import id.zenx.launcher.repo.AppRepository

/**
 * Process-wide singletons. Kept deliberately small so the home process
 * stays lean (a launcher must be RAM-friendly).
 */
class ZenXApp : Application() {

    lateinit var prefs: ZenXPrefs
        private set
    lateinit var iconCache: IconCache
        private set
    lateinit var iconPacks: IconPackManager
        private set
    lateinit var appRepo: AppRepository
        private set

    override fun onCreate() {
        super.onCreate()
        prefs = ZenXPrefs(this)
        iconCache = IconCache()
        iconPacks = IconPackManager(this, prefs, iconCache)
        appRepo = AppRepository(this)
        appRepo.start()
        // Warm the icon pack mapping off the main thread (if one is set).
        iconPacks.preload()
    }

    companion object {
        /** Convenience accessor for the app singletons. */
        @JvmStatic
        fun get(context: android.content.Context): ZenXApp =
            context.applicationContext as ZenXApp
    }
}
