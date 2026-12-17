/*
 * ZenX Launcher — original gaming launcher.
 * Copyright 2025 ZenX Launcher contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package id.zenx.launcher.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import id.zenx.launcher.R
import id.zenx.launcher.util.Ui
import id.zenx.launcher.util.WallpaperTinter
import id.zenx.launcher.util.zenxApp

/**
 * ZenX settings, built programmatically (no AndroidX preference deps):
 * theme accent, grid size, dashboard/labels/clock, icon packs, wallpaper,
 * default-home and layout reset. Changes flag prefs.uiDirty so the home
 * screen rebuilds on return.
 */
class SettingsActivity : Activity() {

    private val accentList = listOf(
        "#FF3B4E", // ZenX Red
        "#39FF88", // Neon Green
        "#35C7FF", // Ice Blue
        "#A06BFF", // Violet
        "#FFB020", // Gold
    )

    private val accentNames = listOf(
        "ZenX Red", "Neon Green", "Ice Blue", "Violet", "Gold",
    )

    private lateinit var prefs: id.zenx.launcher.prefs.ZenXPrefs
    private lateinit var iconPacks: id.zenx.launcher.icons.IconPackManager
    private lateinit var accentRow: LinearLayout
    private lateinit var iconPackValue: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = zenxApp.prefs
        iconPacks = zenxApp.iconPacks

        val scroll = ScrollView(this)
        scroll.setBackgroundColor(Color.parseColor("#0B0C11"))
        scroll.isFillViewport = true

        val content = LinearLayout(this)
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(Ui.px(this, 22), Ui.px(this, 28), Ui.px(this, 22), Ui.px(this, 32))
        scroll.addView(content)

        val title = TextView(this)
        title.text = getString(R.string.settings_title)
        title.setTextColor(Color.WHITE)
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
        title.typeface = Ui.condensed()
        title.letterSpacing = 0.06f
        content.addView(title)

        val underline = View(this)
        underline.setBackgroundColor(Color.parseColor(prefs.accent))
        content.addView(
            underline,
            LinearLayout.LayoutParams(Ui.px(this, 56), Ui.px(this, 3)).apply {
                topMargin = Ui.px(this@SettingsActivity, 8)
            },
        )

        content.addView(sectionHeader(R.string.settings_section_theme))
        accentRow = LinearLayout(this)
        accentRow.orientation = LinearLayout.HORIZONTAL
        buildAccentSwatches()
        content.addView(
            accentRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = Ui.px(this@SettingsActivity, 6) },
        )

        content.addView(sectionHeader(R.string.settings_section_features))
        content.addView(toggleRow(getString(R.string.settings_show_dashboard), prefs.showDashboard) { checked ->
            prefs.showDashboard = checked
            markDirty()
        })
        content.addView(toggleRow(getString(R.string.settings_show_labels), prefs.showLabels) { checked ->
            prefs.showLabels = checked
            markDirty()
        })
        content.addView(toggleRow(getString(R.string.settings_clock_24h), prefs.clock24h) { checked ->
            prefs.clock24h = checked
            markDirty()
        })
        content.addView(toggleRow(getString(R.string.settings_accent_auto), prefs.accentAuto) { checked ->
            prefs.accentAuto = checked
            if (checked) {
                WallpaperTinter.resetCache()
                WallpaperTinter.refreshCachedAccent(this)
            }
            markDirty()
        })

        content.addView(sectionHeader(R.string.settings_section_grid))
        content.addView(chooserRow(getString(R.string.settings_columns), listOf(3, 4, 5), prefs.columns) { value ->
            prefs.columns = value
            markDirty()
        })
        content.addView(chooserRow(getString(R.string.settings_rows), listOf(4, 5, 6), prefs.rows) { value ->
            prefs.rows = value
            markDirty()
        })

        content.addView(sectionHeader(R.string.settings_section_iconpack))
        iconPackValue = valueRow(currentIconPackLabel())
        iconPackValue.setOnClickListener { showIconPackDialog() }
        content.addView(iconPackValue)

        content.addView(sectionHeader(R.string.settings_section_wallpaper))
        content.addView(actionButton(getString(R.string.settings_choose_wallpaper)) {
            try {
                startActivity(Intent(Intent.ACTION_SET_WALLPAPER))
            } catch (t: Throwable) {
                Toast.makeText(this, t.message, Toast.LENGTH_SHORT).show()
            }
        })

        content.addView(sectionHeader(R.string.settings_section_default))
        content.addView(actionButton(getString(R.string.settings_set_default)) {
            startActivity(Intent(this, MainActivity::class.java))
            finish()
        })

        content.addView(sectionHeader(R.string.settings_section_about))
        val versionName = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
        } catch (t: Throwable) {
            "?"
        }
        val about = TextView(this)
        about.text = getString(R.string.settings_about_body, versionName)
        about.setTextColor(0xFF9AA0AC.toInt())
        about.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        about.setLineSpacing(Ui.dp(this, 4f), 1f)
        content.addView(about)

        val note = TextView(this)
        note.text = getString(R.string.settings_applied_on_return)
        note.setTextColor(0xFF5C6068.toInt())
        note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        content.addView(
            note,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = Ui.px(this@SettingsActivity, 18) },
        )

        setContentView(scroll)
    }

    private fun markDirty() {
        prefs.uiDirty = true
    }

    private fun currentIconPackLabel(): String {
        val pack = iconPacks.selectedPack() ?: return getString(R.string.settings_iconpack_none)
        val found = iconPacks.detectPacks().firstOrNull { it.packageName == pack }
        return found?.label ?: pack
    }

    private fun showIconPackDialog() {
        val packs = iconPacks.detectPacks()
        val labels = ArrayList<String>()
        labels.add(getString(R.string.settings_iconpack_none))
        packs.forEach { labels.add(it.label) }
        val current = iconPacks.selectedPack()
        val checkedIndex = if (current == null) 0 else packs.indexOfFirst { it.packageName == current } + 1
        AlertDialog.Builder(this)
            .setTitle(R.string.settings_section_iconpack)
            .setSingleChoiceItems(labels.toTypedArray(), checkedIndex) { dialog, which ->
                iconPacks.setPack(if (which == 0) null else packs[which - 1].packageName)
                iconPackValue.text = currentIconPackLabel()
                markDirty()
                dialog.dismiss()
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun buildAccentSwatches() {
        accentRow.removeAllViews()
        accentList.forEachIndexed { index, hex ->
            val color = Color.parseColor(hex)
            val swatch = View(this)
            val size = Ui.px(this, 44)
            val background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(color)
                if (prefs.accent.equals(hex, ignoreCase = true)) {
                    setStroke(Ui.px(this@SettingsActivity, 3), Color.WHITE)
                } else {
                    setStroke(Ui.px(this@SettingsActivity, 2), 0x33FFFFFF)
                }
            }
            swatch.background = background
            swatch.contentDescription = accentNames[index]
            swatch.setOnClickListener {
                prefs.accent = hex
                markDirty()
                buildAccentSwatches()
            }
            accentRow.addView(
                swatch,
                LinearLayout.LayoutParams(size, size).apply {
                    marginEnd = Ui.px(this@SettingsActivity, 14)
                },
            )
        }
    }

    // ---- row builders -------------------------------------------------------

    private fun sectionHeader(textRes: Int): TextView {
        val header = TextView(this)
        header.text = getString(textRes)
        header.setTextColor(Color.parseColor(prefs.accent))
        header.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        header.typeface = Ui.mono()
        header.letterSpacing = 0.18f
        header.setPadding(0, Ui.px(this, 30), 0, Ui.px(this, 10))
        return header
    }

    private fun toggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit): View {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(0, Ui.px(this, 10), 0, Ui.px(this, 10))

        val text = TextView(this)
        text.text = label
        text.setTextColor(Color.WHITE)
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        row.addView(text, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val toggle = Switch(this)
        toggle.isChecked = checked
        toggle.setOnCheckedChangeListener { _, isChecked -> onChange(isChecked) }
        row.addView(toggle)
        return row
    }

    private fun chooserRow(label: String, options: List<Int>, current: Int, onPick: (Int) -> Unit): View {
        val container = LinearLayout(this)
        container.orientation = LinearLayout.VERTICAL
        container.setPadding(0, Ui.px(this, 8), 0, Ui.px(this, 8))

        val text = TextView(this)
        text.text = label
        text.setTextColor(Color.WHITE)
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        container.addView(text)

        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.setPadding(0, Ui.px(this, 8), 0, 0)
        options.forEach { option ->
            val button = Button(this)
            button.text = option.toString()
            button.setAllCaps(false)
            button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            val selected = option == current
            button.background = GradientDrawable().apply {
                cornerRadius = Ui.dp(this@SettingsActivity, 12f)
                setColor(if (selected) (0x40 shl 24) or (Color.parseColor(prefs.accent) and 0xFFFFFF) else 0x18FFFFFF)
                setStroke(
                    1,
                    if (selected) Color.parseColor(prefs.accent) else 0x33FFFFFF,
                )
            }
            button.setTextColor(if (selected) Color.WHITE else 0xFF9AA0AC.toInt())
            button.setOnClickListener { onPick(option) }
            row.addView(
                button,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = Ui.px(this@SettingsActivity, 8)
                },
            )
        }
        container.addView(row)
        return container
    }

    private fun valueRow(value: String): TextView {
        val text = TextView(this)
        text.text = value
        text.setTextColor(Color.WHITE)
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        text.setPadding(Ui.px(this, 14), Ui.px(this, 14), Ui.px(this, 14), Ui.px(this, 14))
        text.background = GradientDrawable().apply {
            cornerRadius = Ui.dp(this@SettingsActivity, 12f)
            setColor(0x18FFFFFF)
        }
        return text
    }

    private fun actionButton(label: String, onClick: () -> Unit): Button {
        val button = Button(this)
        button.text = label
        button.setAllCaps(false)
        button.setTextColor(Color.WHITE)
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        button.background = GradientDrawable().apply {
            cornerRadius = Ui.dp(this@SettingsActivity, 14f)
            setColor(0x18FFFFFF)
            setStroke(1, 0x33FF3B4E)
        }
        button.setOnClickListener { onClick() }
        return button
    }
}
