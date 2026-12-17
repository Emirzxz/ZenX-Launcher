/*
 * ZenX Launcher — original gaming launcher.
 * Copyright 2025 ZenX Launcher contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package id.zenx.launcher.repo

import android.app.Application
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import id.zenx.launcher.R
import id.zenx.launcher.model.AppEntry
import java.text.Collator
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Loads the launchable-app list, keeps it fresh on package events and
 * launches apps. Runs on a worker thread; listeners are always notified
 * on the main thread.
 */
class AppRepository(private val context: Context) {

    private val apps = CopyOnWriteArrayList<AppEntry>()
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var loading = false

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_PACKAGE_ADDED,
                Intent.ACTION_PACKAGE_REMOVED,
                Intent.ACTION_PACKAGE_REPLACED,
                Intent.ACTION_PACKAGE_CHANGED -> refresh()
            }
        }
    }

    fun start() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        try {
            context.registerReceiver(packageReceiver, filter)
        } catch (t: Throwable) {
            Log.w(TAG, "Could not register package monitor", t)
        }
        refresh()
    }

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    fun allApps(): List<AppEntry> = apps.toList()

    fun games(): List<AppEntry> = apps.filter { it.isGame }

    fun find(flatKey: String): AppEntry? = apps.firstOrNull { it.flatKey == flatKey }

    fun refresh() {
        if (loading) return
        loading = true
        Thread {
            val loaded = loadApps()
            apps.clear()
            apps.addAll(loaded)
            loading = false
            mainHandler.post {
                listeners.forEach { runCatching { it() } }
            }
        }.start()
    }

    private fun loadApps(): List<AppEntry> {
        val pm = context.packageManager
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolveInfos: List<ResolveInfo> = try {
            pm.queryIntentActivities(query, 0)
        } catch (t: Throwable) {
            Log.w(TAG, "queryIntentActivities failed", t)
            emptyList()
        }
        val self = context.packageName
        val collator = Collator.getInstance()
        return resolveInfos
            .filter { it.activityInfo != null && it.activityInfo.packageName != self }
            .mapNotNull { ri ->
                val cn = ComponentName(ri.activityInfo.packageName, ri.activityInfo.name)
                val label = try {
                    ri.loadLabel(pm)?.toString().orEmpty().ifBlank { ri.activityInfo.packageName }
                } catch (t: Throwable) {
                    ri.activityInfo.packageName
                }
                val icon: Drawable? = try {
                    ri.loadIcon(pm)
                } catch (t: Throwable) {
                    try {
                        pm.defaultActivityIcon()
                    } catch (t2: Throwable) {
                        null
                    }
                }
                if (icon == null) return@mapNotNull null
                val isGame = try {
                    ri.activityInfo.applicationInfo.category == ApplicationInfo.CATEGORY_GAME
                } catch (t: Throwable) {
                    false
                }
                AppEntry(cn, label, icon, isGame)
            }
            .distinctBy { it.component }
            .sortedWith(compareBy(collator) { it.label })
    }

    /** Launches [entry]; returns false when the app is gone (stale entry). */
    fun launch(entry: AppEntry, showToast: Boolean = true): Boolean {
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(entry.component)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return try {
            context.startActivity(intent)
            true
        } catch (t: Throwable) {
            Log.w(TAG, "Launch failed for ${entry.flatKey}", t)
            if (showToast) {
                Toast.makeText(context, R.string.toast_app_missing, Toast.LENGTH_SHORT).show()
            }
            false
        }
    }

    companion object {
        private const val TAG = "ZenXAppRepo"
    }
}

/** Helper so callers don't need to cast the Application. */
val Application.appRepo: AppRepository
    get() = (this as id.zenx.launcher.ZenXApp).appRepo
