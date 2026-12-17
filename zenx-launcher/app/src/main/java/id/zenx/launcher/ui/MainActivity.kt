/*
 * ZenX Launcher — original gaming launcher.
 * Copyright 2025 ZenX Launcher contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package id.zenx.launcher.ui

import android.app.Activity
import android.app.AlertDialog
import android.app.role.RoleManager
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import id.zenx.launcher.R
import id.zenx.launcher.ZenXApp
import id.zenx.launcher.icons.IconPackManager
import id.zenx.launcher.model.AppEntry
import id.zenx.launcher.model.HomeItem
import id.zenx.launcher.model.HomeLayoutIO
import id.zenx.launcher.repo.AppRepository
import id.zenx.launcher.util.Ui
import id.zenx.launcher.util.WallpaperTinter
import kotlin.math.abs
import kotlin.math.ceil

/**
 * ZenX home screen: paged workspace + dock + slide-up drawer + dashboard.
 */
class MainActivity : Activity(), DragController.Callbacks {

    companion object {
        const val WIDGET_HOST_ID = 0x5A58
        private const val REQ_BIND_WIDGET = 4001
        private const val DEFAULT_PAGES = 3
        private const val TAG = "ZenXMain"
        const val DASHBOARD_SHORTCUT_MAX = 8
    }

    private val app by lazy { application as ZenXApp }
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var prefs: id.zenx.launcher.prefs.ZenXPrefs
    private lateinit var repo: AppRepository
    private lateinit var iconPacks: IconPackManager

    private lateinit var root: RootLayout
    private lateinit var workspace: WorkspaceView
    private lateinit var dock: DockView
    private lateinit var indicator: PageIndicatorView
    private lateinit var drawer: DrawerPanel
    private lateinit var overlay: FrameLayout
    private lateinit var drag: DragController
    private lateinit var widgetHost: AppWidgetHost
    private lateinit var appWidgetManager: AppWidgetManager

    private val pages = ArrayList<MutableList<HomeItem>>()
    private val dockKeys = ArrayList<String?>()

    /** Folder id -> contained app flat keys. */
    private val folders = LinkedHashMap<String, MutableList<String>>()

    /** Folder id -> display title (blank/missing = default label). */
    private val folderTitles = HashMap<String, String>()

    private var pendingWidgetId = -1

    private var gridCols = 4
    private var gridRows = 5
    private var touchSlop = 0
    private var gestureDownX = 0f
    private var gestureDownY = 0f
    private var intercepting = false

    private val dockHeightPx by lazy { Ui.px(this, 96) }
    private val dockZonePx by lazy { dockHeightPx + Ui.px(this, 26) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = app.prefs
        repo = app.appRepo
        iconPacks = app.iconPacks
        touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        Ui.edgeToEdge(window)
        widgetHost = AppWidgetHost(this, WIDGET_HOST_ID)
        appWidgetManager = AppWidgetManager.getInstance(this)

        buildUi()
        drag = DragController(this, root, overlay, this)
        loadLayout()
        ensureDashboard()
        refreshAutoAccent()
        renderAll()
        repo.addListener {
            mainHandler.post { onAppsChanged() }
        }
        if (!prefs.firstRunDone) {
            prefs.firstRunDone = true
            showFirstRunDialog()
        }
    }

    override fun onResume() {
        super.onResume()
        widgetHost.startListening()
        val accentChanged = refreshAutoAccent()
        if (accentChanged || prefs.consumeUiDirty()) {
            loadLayout()
            ensureDashboard()
            renderAll()
        }
    }

    override fun onPause() {
        widgetHost.stopListening()
        persist()
        super.onPause()
    }

    override fun onBackPressed() {
        if (drawer.isOpen) {
            drawer.close()
        } else {
            super.onBackPressed()
        }
    }

    // ---- UI construction --------------------------------------------------

    private fun buildUi() {
        root = RootLayout(this)

        val dim = View(this)
        dim.setBackgroundColor(0x22000000)
        root.addView(
            dim,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )

        workspace = WorkspaceView(this)
        root.addView(
            workspace,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )

        indicator = PageIndicatorView(this)
        val indicatorLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            Ui.px(this, 14),
            Gravity.BOTTOM,
        )
        indicatorLp.bottomMargin = dockHeightPx + Ui.px(this, 8)
        root.addView(indicator, indicatorLp)

        dock = DockView(this)
        val dockLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dockHeightPx,
            Gravity.BOTTOM,
        )
        dockLp.leftMargin = Ui.px(this, 10)
        dockLp.rightMargin = Ui.px(this, 10)
        dockLp.bottomMargin = Ui.px(this, 8)
        root.addView(dock, dockLp)

        drawer = DrawerPanel(this)
        root.addView(
            drawer,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )

        overlay = FrameLayout(this)
        root.addView(
            overlay,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )

        setContentView(root)

        root.setOnApplyWindowInsetsListener { v, insets ->
            v.setPadding(0, insets.systemWindowInsetTop, 0, insets.systemWindowInsetBottom)
            insets.replaceSystemWindowInsets(0, 0, 0, 0)
        }

        workspace.onPageChanged = { page -> indicator.active = page }
        drawer.onSettingsClick = {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        drawer.setIconResolver(::resolveEntryIcon)
        drawer.onAppClick = { entry ->
            repo.launch(entry)
            drawer.close()
        }
        drawer.onAppLongClick = { entry -> showDrawerAppMenu(entry) }
        dock.render(dockKeys, gridCols, Ui.accent(this), prefs.showLabels, ::resolveDockEntry, {
            if (!drag.recentlyEnded()) repo.launch(it)
        }, ::dockLongPress)
    }

    /** Root container that owns the swipe-up-to-open-drawer gesture and
     * forwards the touch stream to the drag controller mid-gesture. */
    inner class RootLayout(context: Context) : FrameLayout(context) {
        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            if (this@MainActivity::drag.isInitialized && drag.isDragging) {
                return drag.onTouchEvent(ev)
            }
            return super.dispatchTouchEvent(ev)
        }

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            if (drag.isDragging || drawer.isOpen) return false
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    gestureDownX = ev.x
                    gestureDownY = ev.y
                    intercepting = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!intercepting) {
                        val dx = ev.x - gestureDownX
                        val dy = ev.y - gestureDownY
                        if (dy < -touchSlop * 3 && abs(dy) > abs(dx)) {
                            intercepting = true
                        }
                    }
                }
            }
            return intercepting
        }

        override fun onTouchEvent(ev: MotionEvent): Boolean {
            if (intercepting &&
                (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL)
            ) {
                intercepting = false
                drawer.open()
                return true
            }
            return intercepting
        }
    }

    // ---- layout model -----------------------------------------------------

    private fun loadLayout() {
        gridCols = prefs.columns
        gridRows = prefs.rows
        pages.clear()
        dockKeys.clear()
        val restored = HomeLayoutIO.fromJson(prefs.layoutJson)
        if (restored != null) {
            for (page in restored.first) pages.add(ArrayList(page))
            dockKeys.addAll(restored.second)
            while (dockKeys.size < gridCols) dockKeys.add(null)
            folders.clear()
            folderTitles.clear()
            for ((id, keys) in restored.folders) folders[id] = keys.toMutableList()
            folderTitles.putAll(restored.titles)
        } else {
            repeat(DEFAULT_PAGES) { pages.add(ArrayList()) }
            fillDockDefaults()
            fillDefaultApps()
            persist()
        }
        validateModel()
    }

    private fun fillDockDefaults() {
        repeat(gridCols) { dockKeys.add(null) }
        val apps = repo.allApps()
        val chosen = ArrayList<AppEntry>()
        for (prefix in DockView.DOCK_PREFS) {
            if (chosen.size >= gridCols) break
            val hit = apps.firstOrNull {
                it.component.packageName.startsWith(prefix) &&
                    chosen.none { c -> c.flatKey == it.flatKey }
            }
            if (hit != null) chosen.add(hit)
        }
        for (appEntry in apps) {
            if (chosen.size >= gridCols) break
            if (chosen.none { it.flatKey == appEntry.flatKey }) chosen.add(appEntry)
        }
        for (i in 0 until minOf(gridCols, chosen.size)) {
            dockKeys[i] = chosen[i].flatKey
        }
    }

    private fun fillDefaultApps() {
        if (prefs.showDashboard) {
            pages.firstOrNull()?.add(
                HomeItem.Dashboard(col = 0, row = 0, colSpan = gridCols, rowSpan = 2),
            )
        }
        val docked = dockKeys.filterNotNull().toSet()
        for (entry in repo.allApps()) {
            if (docked.contains(entry.flatKey)) continue
            val slot = modelFirstFree(1, 1) ?: break
            pages[slot.page].add(
                HomeItem.App(entry.flatKey, slot.col, slot.row, 1, 1),
            )
        }
    }

    /** Drops entries that point at uninstalled apps / dead widget ids. */
    private fun validateModel() {
        var changed = false
        val folderIds = HashSet<String>()
        for (page in pages) {
            val iterator = page.iterator()
            while (iterator.hasNext()) {
                val item = iterator.next()
                when (item) {
                    is HomeItem.App -> if (repo.find(item.key) == null) {
                        iterator.remove()
                        changed = true
                    }
                    is HomeItem.Widget -> if (appWidgetManager.getAppWidgetInfo(item.hostId) == null) {
                        iterator.remove()
                        changed = true
                    }
                    is HomeItem.Dashboard -> Unit
                    is HomeItem.Folder -> {
                        if (!folders.containsKey(item.id)) {
                            iterator.remove()
                            changed = true
                        } else {
                            folderIds.add(item.id)
                        }
                    }
                }
            }
        }
        // Filter folder contents to installed apps; drop empty folders.
        for (id in folders.keys.toList()) {
            val kept = folders[id]!!.filter { repo.find(it) != null }
            if (kept.isEmpty() || !folderIds.contains(id)) {
                folders.remove(id)
                folderTitles.remove(id)
                changed = true
            } else if (kept != folders[id]) {
                folders[id] = kept.toMutableList()
                changed = true
            }
        }
        if (changed) persist()
    }

    private fun ensureDashboard() {
        val existing = pages.firstOrNull { page -> page.any { it is HomeItem.Dashboard } }
        if (!prefs.showDashboard) {
            if (existing != null) {
                existing.removeAll { it is HomeItem.Dashboard }
                persist()
            }
            return
        }
        if (existing != null) return
        if (pages.isEmpty()) pages.add(ArrayList())
        val page = pages[0]
        val displaced = page.filter { overlapsRegion(it, 0, 0, gridCols, 2) }
        page.removeAll(displaced)
        page.add(HomeItem.Dashboard(col = 0, row = 0, colSpan = gridCols, rowSpan = 2))
        for (item in displaced) {
            val slot = modelFirstFree(item.colSpan, item.rowSpan)
            if (slot != null) {
                page.add(item.withSlot(slot))
            } else if (item is HomeItem.Widget) {
                widgetHost.deleteAppWidgetId(item.hostId)
            }
        }
        persist()
    }

    private fun persist() {
        prefs.layoutJson = HomeLayoutIO.toJson(pages, dockKeys, folders, folderTitles)
    }

    // ---- rendering --------------------------------------------------------

    private fun renderAll() {
        if (drag.isDragging) return
        val accent = Ui.accent(this)
        indicator.accentColor = accent
        indicator.count = pages.size.coerceAtLeast(1)
        indicator.active = workspace.currentPage.coerceIn(0, (pages.size - 1).coerceAtLeast(0))

        workspace.removeAllViews()
        for ((index, items) in pages.withIndex()) {
            val page = buildPage(index, items, accent)
            workspace.addView(
                page,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
        }
        workspace.post {
            workspace.scrollToPage(
                workspace.currentPage.coerceIn(0, (pages.size - 1).coerceAtLeast(0)),
                immediate = true,
            )
        }
        indicator.count = pages.size

        dock.render(
            dockKeys,
            gridCols,
            accent,
            prefs.showLabels,
            ::resolveDockEntry,
            { entry -> if (!drag.recentlyEnded()) repo.launch(entry) },
            ::dockLongPress,
        )
        drawer.setColumns(gridCols)
        drawer.refreshApps(repo.allApps())
    }

    private fun buildPage(pageIdx: Int, items: List<HomeItem>, accent: Int): HomeCellLayout {
        val page = HomeCellLayout(this, gridCols, gridRows)
        page.setPadding(
            Ui.px(this, 14),
            Ui.px(this, 14),
            Ui.px(this, 14),
            dockZonePx,
        )
        page.isClickable = true
        page.isLongClickable = true
        page.setOnLongClickListener {
            showHomeMenu()
            true
        }
        for (item in items) {
            val view = viewForItem(item, pageIdx, accent) ?: continue
            view.tag = item
            page.addView(
                view,
                HomeCellLayout.CellParams(item.col, item.row, item.colSpan, item.rowSpan),
            )
        }
        return page
    }

    private fun viewForItem(item: HomeItem, pageIdx: Int, accent: Int): View? = when (item) {
        is HomeItem.App -> {
            val entry = repo.find(item.key) ?: return null
            AppIconView(this).apply {
                bind(entry.label, resolveEntryIcon(entry), prefs.showLabels, accent)
                setOnClickListener {
                    if (!drag.recentlyEnded()) repo.launch(entry)
                }
                attachDrag(this, item, pageIdx)
            }
        }
        is HomeItem.Dashboard -> {
            DashboardView(this).apply {
                accentColor = accent
                clock24h = prefs.clock24h
                bindShortcuts(this)
                onShortcutTap = { shortcut -> repo.launch(shortcut) }
                setOnClickListener { openSettings() }
                setOnLongClickListener {
                    drag.startDrag(
                        this,
                        item,
                        Slot(pageIdx, item.col, item.row, item.colSpan, item.rowSpan),
                        lastTouchX,
                        lastTouchY,
                    )
                    true
                }
            }
        }
        is HomeItem.Folder -> {
            FolderIconView(this).apply {
                bind(
                    title = folderTitle(item.id),
                    icons = folderContents(item.id).map { resolveEntryIcon(it) },
                    showLabels = prefs.showLabels,
                    accent = accent,
                )
                setOnClickListener { openFolderDialog(item.id) }
                attachDrag(this, item, pageIdx)
            }
        }
        is HomeItem.Widget -> widgetView(item, pageIdx, accent)
    }

    /** Manual dashboard shortcuts when set, auto-detected games otherwise. */
    private fun bindShortcuts(dashboard: DashboardView) {
        val manual = prefs.gameShortcuts.mapNotNull { repo.find(it) }
        if (manual.isNotEmpty()) {
            dashboard.setShortcuts(manual, auto = false)
        } else {
            dashboard.setShortcuts(repo.games(), auto = true)
        }
    }

    private fun widgetView(item: HomeItem.Widget, pageIdx: Int, accent: Int): View? {
        val info = appWidgetManager.getAppWidgetInfo(item.hostId) ?: return null
        return try {
            val hostView = widgetHost.createView(this, item.hostId, info)
            WidgetFrame(this).apply {
                this.item = item
                this.pageIdx = pageIdx
                background = Ui.cardDrawable(this@MainActivity, accent, fillAlpha = 0x99)
                setPadding(Ui.px(this@MainActivity, 4), Ui.px(this@MainActivity, 4), Ui.px(this@MainActivity, 4), Ui.px(this@MainActivity, 4))
                addView(
                    hostView,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    ),
                )
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to create widget view for ${item.provider}", t)
            null
        }
    }

    private inner class WidgetFrame(context: Context) : FrameLayout(context) {

        var item: HomeItem.Widget? = null
        var pageIdx: Int = 0
        private var touchX = 0f
        private var touchY = 0f

        private val gestureDetector = GestureDetector(
            this@MainActivity,
            object : android.view.GestureDetector.SimpleOnGestureListener() {
                override fun onLongPress(e: MotionEvent) {
                    val widget = item ?: return
                    drag.startDrag(
                        this@WidgetFrame,
                        widget,
                        Slot(pageIdx, widget.col, widget.row, widget.colSpan, widget.rowSpan),
                        touchX,
                        touchY,
                    )
                }
            },
        )

        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                touchX = ev.x
                touchY = ev.y
            }
            gestureDetector.onTouchEvent(ev)
            return super.dispatchTouchEvent(ev)
        }
    }

    private fun attachDrag(view: View, item: HomeItem, pageIdx: Int) {
        view.setOnLongClickListener {
            val offset = when (view) {
                is AppIconView -> view.lastTouch()
                is DashboardView -> view.lastTouchX to view.lastTouchY
                is FolderIconView -> view.lastTouchX to view.lastTouchY
                else -> view.width / 2f to view.height / 2f
            }
            drag.startDrag(
                view,
                item,
                Slot(pageIdx, item.col, item.row, item.colSpan, item.rowSpan),
                offset.first,
                offset.second,
            )
            true
        }
    }

    private fun resolveEntryIcon(entry: AppEntry): Drawable =
        iconPacks.iconFor(entry.flatKey, entry.icon)

    private fun resolveDockEntry(key: String): AppEntry? =
        repo.find(key)?.let { entry ->
            entry.copy(icon = iconPacks.iconFor(entry.flatKey, entry.icon))
        }

    // ---- DragController.Callbacks ------------------------------------------

    override fun dragRegions(): List<DropRegion> = listOf(workspace, dock)

    override fun onDrop(item: HomeItem, from: Slot, to: Slot) {
        val displaced = removeAt(to)
        removeAt(from)

        if (to.page == Slot.DOCK_PAGE) {
            // Folders are a workspace-only concept; the dock holds apps.
            val dockApp = item as? HomeItem.App
            if (dockApp != null && to.col < dockKeys.size) {
                dockKeys[to.col] = dockApp.key
            } else if (dockApp == null) {
                placeInFreeOrDrawer(item)
            }
            (displaced as? HomeItem.App)?.let { displacedApp ->
                if (from.page != Slot.DOCK_PAGE && canPlaceModel(from.page, displacedApp, from.col, from.row)) {
                    placeAt(displacedApp, from.copy(cs = displacedApp.colSpan, rs = displacedApp.rowSpan))
                } else if (from.page == Slot.DOCK_PAGE && from.col < dockKeys.size && dockKeys[from.col] == null) {
                    dockKeys[from.col] = displacedApp.key
                } else {
                    placeInFreeOrDrawer(displacedApp)
                }
            }
        } else {
            val merged = displaced != null && tryMerge(item, displaced, to)
            if (!merged) {
                placeAt(item, to)
                if (displaced != null && displaced != item) {
                    var placed = false
                    if (from.page != Slot.DOCK_PAGE &&
                        canPlaceModel(from.page, displaced, from.col, from.row)
                    ) {
                        placeAt(displaced, from.copy(cs = displaced.colSpan, rs = displaced.rowSpan))
                        placed = true
                    } else if (from.page == Slot.DOCK_PAGE) {
                        (displaced as? HomeItem.App)?.let { dockApp ->
                            if (from.col < dockKeys.size) {
                                dockKeys[from.col] = dockApp.key
                                placed = true
                            }
                        }
                    }
                    if (!placed) placeInFreeOrDrawer(displaced)
                }
            }
        }
        persist()
        renderAll()
    }

    /**
     * Folder creation on drop: app-on-app creates a folder, app-on-folder
     * adds, folder-on-app absorbs. Returns true when a merge happened and
     * the destination slot is already occupied by the folder.
     */
    private fun tryMerge(item: HomeItem, displaced: HomeItem, to: Slot): Boolean {
        val dropped = item as? HomeItem.App
        val occupant = displaced as? HomeItem.App
        val isSmallApp = { app: HomeItem.App -> app.colSpan == 1 && app.rowSpan == 1 }

        if (dropped != null && occupant != null && isSmallApp(dropped) && isSmallApp(occupant)) {
            val id = newFolderId()
            folders[id] = mutableListOf(occupant.key, dropped.key)
            placeAt(HomeItem.Folder(id, 0, 0, 1, 1), to)
            return true
        }
        if (dropped != null && displaced is HomeItem.Folder) {
            folders[displaced.id]?.add(dropped.key)
            placeAt(displaced.withSlot(to), to)
            return true
        }
        if (item is HomeItem.Folder && occupant != null && isSmallApp(occupant)) {
            folders[item.id]?.add(occupant.key)
            placeAt(item.withSlot(to), to)
            return true
        }
        return false
    }

    override fun onDragNoMove(item: HomeItem, from: Slot) {
        if (item is HomeItem.Folder) {
            openFolderDialog(item.id)
        } else {
            showItemMenu(item, from)
        }
    }

    override fun onDragCancelled(item: HomeItem, from: Slot) {
        // DragController already restored the origin view visibility.
    }

    // ---- model mutations ---------------------------------------------------

    private fun removeAt(slot: Slot): HomeItem? {
        if (slot.page == Slot.DOCK_PAGE) {
            if (slot.col < 0 || slot.col >= dockKeys.size) return null
            val old = dockKeys[slot.col]
            dockKeys[slot.col] = null
            return old?.let { HomeItem.App(it, 0, 0, 1, 1) }
        }
        val page = pages.getOrNull(slot.page) ?: return null
        val victim = page.firstOrNull { occupies(it, slot.col, slot.row) } ?: return null
        page.remove(victim)
        return victim
    }

    private fun placeAt(item: HomeItem, slot: Slot) {
        if (slot.page < 0 || slot.page >= pages.size) return
        val clampedCs = item.colSpan.coerceAtMost(gridCols)
        val clampedRs = item.rowSpan.coerceAtMost(gridRows)
        val col = slot.col.coerceIn(0, gridCols - clampedCs)
        val row = slot.row.coerceIn(0, gridRows - clampedRs)
        pages[slot.page].add(
            item.withSlot(Slot(slot.page, col, row, clampedCs, clampedRs)),
        )
    }

    private fun placeInFreeOrDrawer(item: HomeItem): Boolean {
        val slot = modelFirstFree(item.colSpan, item.rowSpan)
        if (slot != null) {
            placeAt(item, slot)
            return true
        }
        if (item is HomeItem.Widget) widgetHost.deleteAppWidgetId(item.hostId)
        Toast.makeText(this, R.string.toast_no_space, Toast.LENGTH_SHORT).show()
        return false
    }

    private fun occupies(item: HomeItem, col: Int, row: Int): Boolean =
        col >= item.col && col < item.col + item.colSpan &&
            row >= item.row && row < item.row + item.rowSpan

    private fun overlapsRegion(item: HomeItem, col: Int, row: Int, cs: Int, rs: Int): Boolean =
        item.col < col + cs && col < item.col + item.colSpan &&
            item.row < row + rs && row < item.row + item.rowSpan

    private fun canPlaceModel(pageIdx: Int, item: HomeItem, col: Int, row: Int): Boolean {
        if (pageIdx < 0 || pageIdx >= pages.size) return false
        if (col < 0 || row < 0 || col + item.colSpan > gridCols || row + item.rowSpan > gridRows) return false
        return pages[pageIdx].none { overlapsRegion(it, col, row, item.colSpan, item.rowSpan) }
    }

    private fun modelFirstFree(cs: Int, rs: Int): Slot? {
        for (pageIdx in pages.indices) {
            for (row in 0..(gridRows - rs)) {
                for (col in 0..(gridCols - cs)) {
                    if (pages[pageIdx].none { overlapsRegion(it, col, row, cs, rs) }) {
                        return Slot(pageIdx, col, row, cs, rs)
                    }
                }
            }
        }
        return null
    }

    private fun HomeItem.withSlot(slot: Slot): HomeItem = when (this) {
        is HomeItem.App -> copy(col = slot.col, row = slot.row, colSpan = slot.cs, rowSpan = slot.rs)
        is HomeItem.Dashboard -> copy(col = slot.col, row = slot.row, colSpan = slot.cs, rowSpan = slot.rs)
        is HomeItem.Folder -> copy(col = slot.col, row = slot.row, colSpan = slot.cs, rowSpan = slot.rs)
        is HomeItem.Widget -> copy(col = slot.col, row = slot.row, colSpan = slot.cs, rowSpan = slot.rs)
    }

    private fun dockLongPress(view: View, index: Int, touchX: Float, touchY: Float) {
        val key = dockKeys.getOrNull(index)
        if (key == null) {
            showHomeMenu()
            return
        }
        drag.startDrag(view, HomeItem.App(key, 0, 0, 1, 1), Slot.dock(index), touchX, touchY)
    }

    // ---- menus ------------------------------------------------------------

    private fun showHomeMenu() {
        val labels = arrayOf(
            getString(R.string.menu_wallpaper),
            getString(R.string.menu_widgets),
            getString(R.string.menu_game_shortcuts),
            getString(R.string.menu_home_settings),
            getString(R.string.menu_set_default),
        )
        AlertDialog.Builder(this)
            .setItems(labels) { _, which ->
                when (which) {
                    0 -> openWallpaperPicker()
                    1 -> showWidgetPicker()
                    2 -> showShortcutPicker()
                    3 -> openSettings()
                    4 -> requestDefaultHome()
                }
            }
            .show()
    }

    private fun showItemMenu(item: HomeItem, origin: Slot) {
        when (item) {
            is HomeItem.App -> {
                val entry = repo.find(item.key)
                val pkg = item.key.substringBefore('/')
                val labels = arrayOf(
                    getString(R.string.menu_open),
                    getString(R.string.menu_app_info),
                    getString(R.string.menu_uninstall),
                    getString(R.string.menu_remove),
                )
                AlertDialog.Builder(this)
                    .setItems(labels) { _, which ->
                        when (which) {
                            0 -> entry?.let { repo.launch(it) }
                            1 -> openAppInfo(pkg)
                            2 -> uninstall(pkg)
                            3 -> {
                                removeAt(origin)
                                persist()
                                renderAll()
                            }
                        }
                    }
                    .show()
            }
            is HomeItem.Dashboard -> {
                AlertDialog.Builder(this)
                    .setItems(arrayOf(getString(R.string.menu_hide_dashboard))) { _, _ ->
                        prefs.showDashboard = false
                        removeAt(origin)
                        persist()
                        renderAll()
                    }
                    .show()
            }
            is HomeItem.Folder -> {
                AlertDialog.Builder(this)
                    .setItems(
                        arrayOf(
                            getString(R.string.menu_rename_folder),
                            getString(R.string.menu_delete_folder),
                        ),
                    ) { _, which ->
                        when (which) {
                            0 -> showRenameFolderDialog(item.id)
                            1 -> {
                                deleteFolder(item.id)
                                persist()
                                renderAll()
                            }
                        }
                    }
                    .show()
            }
            is HomeItem.Widget -> {
                AlertDialog.Builder(this)
                    .setItems(arrayOf(getString(R.string.menu_remove))) { _, _ ->
                        removeAt(origin)
                        widgetHost.deleteAppWidgetId(item.hostId)
                        persist()
                        renderAll()
                    }
                    .show()
            }
        }
    }

    private fun showDrawerAppMenu(entry: AppEntry) {
        val labels = arrayOf(
            getString(R.string.menu_open),
            getString(R.string.menu_app_info),
            getString(R.string.menu_uninstall),
            getString(R.string.menu_remove),
        )
        AlertDialog.Builder(this)
            .setItems(labels) { _, which ->
                when (which) {
                    0 -> {
                        repo.launch(entry)
                        drawer.close()
                    }
                    1 -> openAppInfo(entry.component.packageName)
                    2 -> uninstall(entry.component.packageName)
                    3 -> {
                        val slot = modelFirstFree(1, 1)
                        if (slot != null) {
                            pages[slot.page].add(
                                HomeItem.App(entry.flatKey, slot.col, slot.row, 1, 1),
                            )
                            persist()
                            renderAll()
                        } else {
                            Toast.makeText(this, R.string.toast_no_space, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            .show()
    }

    // ---- folders ------------------------------------------------------------

    private fun newFolderId(): String =
        "f" + java.util.UUID.randomUUID().toString().substring(0, 8)

    private fun folderTitle(id: String): String =
        folderTitles[id]?.takeIf { it.isNotBlank() }
            ?: getString(R.string.folder_default_name)

    private fun folderContents(id: String): List<AppEntry> =
        folders[id].orEmpty().mapNotNull { repo.find(it) }

    private fun deleteFolder(id: String) {
        // Re-home the folder's apps to free slots before dropping it.
        val contents = folders[id].orEmpty()
        folders.remove(id)
        folderTitles.remove(id)
        for (page in pages) {
            page.removeAll { it is HomeItem.Folder && it.id == id }
        }
        for (key in contents) {
            val slot = modelFirstFree(1, 1) ?: break
            pages[slot.page].add(HomeItem.App(key, slot.col, slot.row, 1, 1))
        }
    }

    private fun removeFromFolder(id: String, key: String) {
        folders[id]?.remove(key)
        if (folders[id].isNullOrEmpty()) {
            deleteFolder(id)
        }
    }

    private fun showRenameFolderDialog(id: String, onRenamed: (() -> Unit)? = null) {
        val input = EditText(this)
        input.setSingleLine(true)
        input.setText(folderTitle(id))
        input.setSelection(input.text.length)
        AlertDialog.Builder(this)
            .setTitle(R.string.folder_rename_title)
            .setView(input)
            .setPositiveButton(R.string.dialog_ok) { _, _ ->
                folderTitles[id] = input.text.toString().trim()
                persist()
                renderAll()
                onRenamed?.invoke()
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    /** Small icon+label cell for folder content grids. */
    private fun makeFolderCell(entry: AppEntry): View {
        val context = this
        val cell = LinearLayout(context)
        cell.orientation = LinearLayout.VERTICAL
        cell.gravity = Gravity.CENTER_HORIZONTAL
        cell.setPadding(Ui.px(this, 4), Ui.px(this, 10), Ui.px(this, 4), Ui.px(this, 6))
        val icon = ImageView(context)
        icon.scaleType = ImageView.ScaleType.FIT_CENTER
        icon.setImageDrawable(resolveEntryIcon(entry))
        cell.addView(icon, LinearLayout.LayoutParams(Ui.px(this, 50), Ui.px(this, 50)))
        val label = TextView(context)
        label.text = entry.label
        label.gravity = Gravity.CENTER
        label.setSingleLine(true)
        label.ellipsize = android.text.TextUtils.TruncateAt.END
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        label.setTextColor(0xFFFFFFFF.toInt())
        label.setShadowLayer(Ui.dp(this, 2f), 0f, Ui.dp(this, 1f), 0xB3000000.toInt())
        cell.addView(
            label,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
        return cell
    }

    private fun openFolderDialog(id: String) {
        val entries = folderContents(id)
        if (entries.isEmpty()) {
            deleteFolder(id)
            persist()
            renderAll()
            return
        }

        // The dialog is reopened after content changes so the grid stays
        // truthful (remove/add apps while it is open).
        var dialog: AlertDialog? = null

        val container = LinearLayout(this)
        container.orientation = LinearLayout.VERTICAL
        val grid = GridView(this)
        grid.numColumns = 4
        grid.horizontalSpacing = Ui.px(this, 2)
        grid.verticalSpacing = Ui.px(this, 6)
        grid.setPadding(Ui.px(this, 8), Ui.px(this, 8), Ui.px(this, 8), Ui.px(this, 8))
        grid.adapter = object : android.widget.BaseAdapter() {
            override fun getCount(): Int = entries.size
            override fun getItem(position: Int): AppEntry = entries[position]
            override fun getItemId(position: Int): Long = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                convertView ?: makeFolderCell(entries[position])
        }
        grid.setOnItemClickListener { _, _, position, _ ->
            repo.launch(entries[position])
        }
        grid.setOnItemLongClickListener { _, _, position, _ ->
            val entry = entries[position]
            AlertDialog.Builder(this)
                .setItems(
                    arrayOf(
                        getString(R.string.menu_open),
                        getString(R.string.menu_app_info),
                        getString(R.string.menu_uninstall),
                        getString(R.string.menu_remove),
                    ),
                ) { _, which ->
                    when (which) {
                        0 -> repo.launch(entry)
                        1 -> openAppInfo(entry.component.packageName)
                        2 -> uninstall(entry.component.packageName)
                        3 -> {
                            removeFromFolder(id, entry.flatKey)
                            persist()
                            renderAll()
                            dialog?.dismiss()
                            if (folders.containsKey(id)) openFolderDialog(id)
                        }
                    }
                }
                .show()
            true
        }
        container.addView(
            grid,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                Ui.px(this, 300),
            ),
        )
        val addApps = TextView(this)
        addApps.text = getString(R.string.folder_add_apps)
        addApps.setTextColor(0xFFFF3B4E.toInt())
        addApps.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        addApps.setPadding(Ui.px(this, 18), Ui.px(this, 12), Ui.px(this, 18), Ui.px(this, 12))
        addApps.setOnClickListener {
            showAddToFolderDialog(id) {
                dialog?.dismiss()
                openFolderDialog(id)
            }
        }
        container.addView(addApps)

        val titleView = TextView(this)
        titleView.text = folderTitle(id)
        titleView.setTextColor(0xFFFFFFFF.toInt())
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        titleView.setPadding(Ui.px(this, 20), Ui.px(this, 16), Ui.px(this, 20), Ui.px(this, 4))
        titleView.setOnClickListener {
            showRenameFolderDialog(id) {
                dialog?.dismiss()
                openFolderDialog(id)
            }
        }

        dialog = AlertDialog.Builder(this)
            .setCustomTitle(titleView)
            .setView(container)
            .setNegativeButton(R.string.dialog_close, null)
            .show()
    }

    private fun showAddToFolderDialog(id: String, onAdded: () -> Unit) {
        val members = folders[id].orEmpty().toSet()
        val candidates = repo.allApps().filter { !members.contains(it.flatKey) }
        if (candidates.isEmpty()) return
        val labels = candidates.map { it.label }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(R.string.folder_add_apps)
            .setItems(labels) { _, which ->
                folders[id]?.add(candidates[which].flatKey)
                persist()
                renderAll()
                onAdded()
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    // ---- dashboard shortcuts -------------------------------------------------

    private fun showShortcutPicker() {
        val apps = repo.allApps()
        if (apps.isEmpty()) return
        val selected = prefs.gameShortcuts.toMutableSet()
        val checked = BooleanArray(apps.size) { selected.contains(apps[it].flatKey) }
        AlertDialog.Builder(this)
            .setTitle(R.string.menu_game_shortcuts)
            .setMultiChoiceItems(
                apps.map { it.label }.toTypedArray(),
                checked,
            ) { _, which, isChecked ->
                checked[which] = isChecked
            }
            .setPositiveButton(R.string.dialog_ok) { _, _ ->
                val pickedApps = apps.filterIndexed { index, _ -> checked[index] }
                if (pickedApps.size > DASHBOARD_SHORTCUT_MAX) {
                    Toast.makeText(this, R.string.toast_shortcut_limit, Toast.LENGTH_SHORT).show()
                }
                prefs.gameShortcuts = pickedApps
                    .take(DASHBOARD_SHORTCUT_MAX)
                    .map { it.flatKey }
                    .toSet()
                renderAll()
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    // ---- wallpaper accent ------------------------------------------------------

    /**
     * Re-derives the adaptive accent when the wallpaper changed.
     * Returns true when the stored accent changed.
     */
    private fun refreshAutoAccent(): Boolean =
        WallpaperTinter.refreshCachedAccent(this)

    // ---- intents & widgets -------------------------------------------------

    private fun openSettings() {
        startActivity(Intent(this, SettingsActivity::class.java))
    }

    private fun openWallpaperPicker() {
        try {
            startActivity(Intent(Intent.ACTION_SET_WALLPAPER))
        } catch (t: Throwable) {
            Log.w(TAG, "No wallpaper picker", t)
        }
    }

    private fun openAppInfo(pkg: String) {
        try {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    .setData(Uri.parse("package:$pkg"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (t: Throwable) {
            Log.w(TAG, "No app info screen", t)
        }
    }

    private fun uninstall(pkg: String) {
        try {
            startActivity(
                Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (t: Throwable) {
            Log.w(TAG, "Uninstall failed", t)
        }
    }

    private fun requestDefaultHome() {
        if (Build.VERSION.SDK_INT >= 29) {
            val roleManager = getSystemService(RoleManager::class.java)
            if (roleManager != null &&
                roleManager.isRoleAvailable(RoleManager.ROLE_HOME) &&
                !roleManager.isRoleHeld(RoleManager.ROLE_HOME)
            ) {
                startActivity(roleManager.createRequestRoleIntent(RoleManager.ROLE_HOME))
                return
            }
        }
        try {
            startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
        } catch (t: Throwable) {
            Log.w(TAG, "No home settings screen", t)
        }
    }

    private fun showFirstRunDialog() {
        AlertDialog.Builder(this)
            .setTitle(R.string.first_run_title)
            .setMessage(R.string.first_run_message)
            .setPositiveButton(R.string.first_run_set) { _, _ -> requestDefaultHome() }
            .setNegativeButton(R.string.first_run_later, null)
            .show()
    }

    private fun showWidgetPicker() {
        val providers = appWidgetManager.installedProviders.sortedBy {
            try {
                it.loadLabel(packageManager).toString()
            } catch (t: Throwable) {
                it.provider.packageName
            }
        }
        val labels = providers.map {
            try {
                it.loadLabel(packageManager).toString()
            } catch (t: Throwable) {
                it.provider.packageName
            }
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.widget_picker_title)
            .setAdapter(
                ArrayAdapter(this, android.R.layout.simple_list_item_1, labels),
            ) { _, which ->
                tryBindWidget(providers[which])
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun tryBindWidget(provider: android.appwidget.AppWidgetProviderInfo) {
        val id = widgetHost.allocateAppWidgetId()
        val bound = try {
            appWidgetManager.bindAppWidgetIdIfAllowed(id, provider.provider)
        } catch (t: Throwable) {
            Log.w(TAG, "bindAppWidgetIdIfAllowed failed", t)
            false
        }
        if (bound) {
            addWidget(id)
        } else {
            pendingWidgetId = id
            try {
                startActivityForResult(
                    Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, provider.provider),
                    REQ_BIND_WIDGET,
                )
            } catch (t: Throwable) {
                Log.w(TAG, "Widget bind flow unavailable", t)
                widgetHost.deleteAppWidgetId(id)
                pendingWidgetId = -1
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_BIND_WIDGET) {
            if (resultCode == RESULT_OK && pendingWidgetId >= 0) {
                addWidget(pendingWidgetId)
            } else if (pendingWidgetId >= 0) {
                widgetHost.deleteAppWidgetId(pendingWidgetId)
            }
            pendingWidgetId = -1
        }
    }

    private fun addWidget(widgetId: Int) {
        val info = appWidgetManager.getAppWidgetInfo(widgetId)
        if (info == null) {
            widgetHost.deleteAppWidgetId(widgetId)
            Toast.makeText(this, R.string.toast_widget_failed, Toast.LENGTH_SHORT).show()
            return
        }
        val cs = computeSpan(info.minWidth, horizontal = true)
        val rs = computeSpan(info.minHeight, horizontal = false)
        val slot = modelFirstFree(cs, rs)
        if (slot == null) {
            widgetHost.deleteAppWidgetId(widgetId)
            Toast.makeText(this, R.string.toast_no_space, Toast.LENGTH_SHORT).show()
            return
        }
        pages[slot.page].add(
            HomeItem.Widget(widgetId, info.provider.flattenToString(), slot.col, slot.row, cs, rs),
        )
        persist()
        renderAll()
        Toast.makeText(this, R.string.toast_widget_added, Toast.LENGTH_SHORT).show()
    }

    private fun computeSpan(minSizePx: Int, horizontal: Boolean): Int {
        val metrics = resources.displayMetrics
        val pageWidth = if (workspace.width > 0) workspace.width else metrics.widthPixels
        val pageHeight = if (workspace.height > 0) workspace.height else metrics.heightPixels
        val gap = Ui.dp(this, 6f)
        val cellSize = if (horizontal) {
            (pageWidth - Ui.px(this, 28) - gap * (gridCols - 1)) / gridCols
        } else {
            (pageHeight - dockZonePx - Ui.px(this, 28) - gap * (gridRows - 1)) / gridRows
        }
        if (cellSize <= 0) return 1
        val max = if (horizontal) gridCols else gridRows
        return ceil(minSizePx / cellSize).toInt().coerceIn(1, max)
    }

    // ---- repository events --------------------------------------------------

    private fun onAppsChanged() {
        if (drag.isDragging) return
        validateModel()
        ensureDashboard()
        renderAll()
    }
}
