/*
 * ZenX Launcher — original gaming launcher.
 * Copyright 2025 ZenX Launcher contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package id.zenx.launcher.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import id.zenx.launcher.R
import id.zenx.launcher.model.AppEntry
import id.zenx.launcher.util.Ui

/**
 * Full-height slide-up app drawer with search. Stays laid out (INVISIBLE)
 * when closed so the slide animation and hit-testing behave predictably.
 */
class DrawerPanel(context: Context) : FrameLayout(context) {

    var onSettingsClick: (() -> Unit)? = null
    var onAppClick: ((AppEntry) -> Unit)? = null
    var onAppLongClick: ((AppEntry) -> Unit)? = null

    val isOpen: Boolean
        get() = openState
    private var openState = false

    private var resolveIcon: (AppEntry) -> android.graphics.drawable.Drawable = { it.icon }
    private val adapter = AppsAdapter(context) { entry -> resolveIcon(entry) }

    private val grid = GridView(context)
    private val searchBox = EditText(context)
    private val emptyView = TextView(context)

    init {
        visibility = INVISIBLE

        // Dim scrim behind the sheet.
        val scrim = View(context)
        scrim.setBackgroundColor(context.getColor(R.color.zenx_scrim))
        scrim.setOnClickListener { close() }
        addView(scrim, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        val content = LinearLayout(context)
        content.orientation = LinearLayout.VERTICAL
        content.background = sheetBackground()
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        // Drag-down handle.
        val handleBar = View(context)
        handleBar.background = GradientDrawable().apply {
            cornerRadius = Ui.dp(context, 2f)
            setColor(0x55FFFFFF)
        }
        val handleArea = FrameLayout(context)
        handleArea.addView(
            handleBar,
            LayoutParams(Ui.px(context, 64), Ui.px(context, 4), Gravity.CENTER),
        )
        var handleDownY = 0f
        handleArea.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> handleDownY = ev.y
                MotionEvent.ACTION_MOVE -> if (ev.y - handleDownY > Ui.dp(context, 42f)) {
                    close()
                    return@setOnTouchListener true
                }
                MotionEvent.ACTION_UP -> if (ev.y - handleDownY > Ui.dp(context, 20f)) close()
            }
            true
        }
        content.addView(handleArea, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.px(context, 26)))

        // Search row.
        val searchRow = LinearLayout(context)
        searchRow.orientation = LinearLayout.HORIZONTAL
        searchRow.setPadding(Ui.px(context, 18), Ui.px(context, 8), Ui.px(context, 18), Ui.px(context, 12))
        searchRow.gravity = Gravity.CENTER_VERTICAL

        searchBox.hint = context.getString(R.string.drawer_search_hint)
        searchBox.setTextColor(Color.WHITE)
        searchBox.setHintTextColor(0x889AA0AC.toInt())
        searchBox.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        searchBox.setSingleLine(true)
        searchBox.imeOptions = EditorInfo.IME_ACTION_SEARCH
        searchBox.setPadding(Ui.px(context, 16), Ui.px(context, 12), Ui.px(context, 16), Ui.px(context, 12))
        searchBox.background = GradientDrawable().apply {
            cornerRadius = Ui.dp(context, 14f)
            setColor(0x26FFFFFF)
        }
        searchBox.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: android.text.Editable?) {
                adapter.submit(s?.toString().orEmpty())
            }
        })
        searchBox.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                adapter.firstEntry()?.let { entry ->
                    hideKeyboard()
                    onAppClick?.invoke(entry)
                }
                true
            } else {
                false
            }
        }
        searchRow.addView(
            searchBox,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
        )

        val gear = ImageView(context)
        gear.setImageResource(R.drawable.ic_tune)
        gear.setColorFilter(0xFFFF3B4E.toInt())
        gear.background = GradientDrawable().apply {
            cornerRadius = Ui.dp(context, 12f)
            setColor(0x26FFFFFF)
        }
        gear.setPadding(Ui.px(context, 10), Ui.px(context, 10), Ui.px(context, 10), Ui.px(context, 10))
        gear.setOnClickListener {
            hideKeyboard()
            onSettingsClick?.invoke()
        }
        searchRow.addView(
            gear,
            LinearLayout.LayoutParams(Ui.px(context, 44), Ui.px(context, 44)).apply {
                marginStart = Ui.px(context, 10)
            },
        )
        content.addView(searchRow, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // Grid + empty state.
        val gridArea = FrameLayout(context)
        grid.numColumns = 4
        grid.horizontalSpacing = Ui.px(context, 2)
        grid.verticalSpacing = Ui.px(context, 6)
        grid.setPadding(Ui.px(context, 10), Ui.px(context, 6), Ui.px(context, 10), Ui.px(context, 24))
        grid.clipToPadding = false
        grid.isVerticalScrollBarEnabled = false
        grid.adapter = adapter
        grid.setOnItemClickListener { _, _, position, _ ->
            adapter.entryAt(position)?.let { entry ->
                hideKeyboard()
                onAppClick?.invoke(entry)
            }
        }
        grid.setOnItemLongClickListener { _, _, position, _ ->
            adapter.entryAt(position)?.let { entry -> onAppLongClick?.invoke(entry) }
            true
        }
        gridArea.addView(
            grid,
            FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
        )

        emptyView.text = context.getString(R.string.drawer_empty)
        emptyView.setTextColor(0xFF9AA0AC.toInt())
        emptyView.gravity = Gravity.CENTER
        emptyView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        gridArea.addView(
            emptyView,
            FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
        )
        grid.setEmptyView(emptyView)

        content.addView(
            gridArea,
            LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, 0, 1f,
            ),
        )
    }

    fun setIconResolver(resolver: (AppEntry) -> android.graphics.drawable.Drawable) {
        resolveIcon = resolver
        adapter.notifyDataSetChanged()
    }

    fun setColumns(count: Int) {
        grid.numColumns = count
        adapter.notifyDataSetChanged()
    }

    fun refreshApps(apps: List<AppEntry>) {
        adapter.refresh(apps)
    }

    fun open() {
        if (openState) return
        openState = true
        visibility = VISIBLE
        animate().translationY(0f)
            .setDuration(260)
            .setInterpolator(DecelerateInterpolator(1.6f))
            .start()
    }

    fun close() {
        if (!openState) return
        openState = false
        hideKeyboard()
        animate().translationY(height.toFloat())
            .setDuration(220)
            .setInterpolator(AccelerateInterpolator(1.4f))
            .withEndAction { if (!openState) visibility = INVISIBLE }
            .start()
    }

    private fun hideKeyboard() {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(windowToken, 0)
    }

    private fun sheetBackground(): GradientDrawable = GradientDrawable().apply {
        setColor(0xE60D0E14.toInt())
        val r = Ui.dp(context, 26f)
        setCornerRadii(floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f))
    }

    // ---- adapter ----------------------------------------------------------

    private class AppsAdapter(
        private val context: Context,
        val resolveIcon: (AppEntry) -> android.graphics.drawable.Drawable,
    ) : BaseAdapter() {

        private var items: List<AppEntry> = emptyList()
        private var shown: List<AppEntry> = emptyList()
        private var query: String = ""

        fun refresh(list: List<AppEntry>) {
            items = list
            refilter()
        }

        fun submit(newQuery: String) {
            query = newQuery
            refilter()
        }

        private fun refilter() {
            shown = if (query.isBlank()) {
                items
            } else {
                items.filter { it.label.contains(query, ignoreCase = true) }
            }
            notifyDataSetChanged()
        }

        fun entryAt(position: Int): AppEntry? = shown.getOrNull(position)

        fun firstEntry(): AppEntry? = shown.firstOrNull()

        override fun getCount(): Int = shown.size
        override fun getItem(position: Int): AppEntry = shown[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val cell = convertView as? DrawerCell ?: DrawerCell(context)
            val entry = shown[position]
            cell.bind(entry.label, resolveIcon(entry))
            return cell
        }
    }

    private class DrawerCell(context: Context) : LinearLayout(context) {

        private val icon = ImageView(context)
        private val label = TextView(context)

        init {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(Ui.px(context, 4), Ui.px(context, 10), Ui.px(context, 4), Ui.px(context, 6))
            layoutParams = AbsListView.LayoutParams(LayoutParams.MATCH_PARENT, Ui.px(context, 104))
            icon.scaleType = ImageView.ScaleType.FIT_CENTER
            addView(icon, LinearLayout.LayoutParams(Ui.px(context, 50), Ui.px(context, 50)))
            label.gravity = Gravity.CENTER
            label.setSingleLine(true)
            label.ellipsize = android.text.TextUtils.TruncateAt.END
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            label.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            label.setTextColor(Color.WHITE)
            label.setShadowLayer(Ui.dp(context, 2f), 0f, Ui.dp(context, 1f), 0xB3000000.toInt())
            addView(
                label,
                LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT),
            )
        }

        fun bind(labelText: String, drawable: android.graphics.drawable.Drawable) {
            icon.setImageDrawable(drawable)
            label.text = labelText
        }
    }
}
