/*
 * ZenX Launcher — original gaming launcher.
 * Copyright 2025 ZenX Launcher contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package id.zenx.launcher.ui

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.BatteryManager
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.os.SystemClock
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import id.zenx.launcher.model.AppEntry
import id.zenx.launcher.util.Ui
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The ZenX gaming dashboard: dynamic glowing clock, live battery / CPU /
 * memory / storage readouts, cores + uptime, and a quick-launch row of
 * gaming shortcuts (manually picked apps, or auto-detected games).
 * Fully custom-drawn; refresh is throttled to real changes only.
 */
class DashboardView(context: Context) : View(context) {

    var accentColor: Int = 0xFFFF3B4E.toInt()
        set(value) {
            field = value
            glowPaint.color = (0x66 shl 24) or (value and 0xFFFFFF)
            textClock.setShadowLayer(dp(8f), 0f, 0f, (0x80 shl 24) or (value and 0xFFFFFF))
            invalidate()
        }

    var clock24h: Boolean = true
        set(value) {
            field = value
            forceTimeRefresh()
        }

    var onShortcutTap: ((AppEntry) -> Unit)? = null

    /** The stored pointer offset (for drag ghost placement). */
    var lastTouchX: Float = 0f
        private set
    var lastTouchY: Float = 0f
        private set

    /** Quick-launch entries + whether they were auto-detected games. */
    private val shortcuts = ArrayList<AppEntry>()
    private var shortcutsAuto = true
    private val shortcutRects = ArrayList<RectF>()

    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            tick()
            if (isAttachedToWindow && windowVisibility == View.VISIBLE) {
                handler.postDelayed(this, TICK_MS)
            }
        }
    }

    private val textClock = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        letterSpacing = 0.06f
        setShadowLayer(dp(8f), 0f, 0f, 0x80FF3B4E.toInt())
    }
    private val textDate = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF9AA0AC.toInt()
        typeface = Typeface.create("sans-serif-condensed", Typeface.NORMAL)
        letterSpacing = 0.14f
    }
    private val textCaption = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFF3B4E.toInt()
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        letterSpacing = 0.22f
    }
    private val textLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF9AA0AC.toInt()
        typeface = Ui.mono(Typeface.NORMAL)
        letterSpacing = 0.10f
    }
    private val textValue = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Ui.mono(Typeface.BOLD)
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x66FF3B4E.toInt()
    }
    private val barTrack = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x22FFFFFF
    }
    private val barFill = Paint(Paint.ANTI_ALIAS_FLAG)

    // Live metrics, refreshed every METRICS_EVERY ticks.
    private var timeText: String = "--:--"
    private var dateText: String = ""
    private var batteryPct: Int = 0
    private var batteryCharging: Boolean = false
    private var cpuPct: Float? = null
    private var ramPct: Float = 0f
    private var ramDetail: String = ""
    private var storagePct: Float = 0f
    private var storageDetail: String = ""
    private var cpuCores: Int = Runtime.getRuntime().availableProcessors()
    private var uptimeText: String = ""

    // /proc/stat sampling for CPU usage.
    private var prevCpuSample: LongArray? = null

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                val idx = shortcutIndexAt(e.x, e.y)
                if (idx >= 0) {
                    shortcuts.getOrNull(idx)?.let { onShortcutTap?.invoke(it) }
                } else {
                    performClick()
                }
                return true
            }

            override fun onLongPress(e: MotionEvent) {
                lastTouchX = e.x
                lastTouchY = e.y
                performLongClick()
            }
        },
    )

    init {
        isClickable = true
        isLongClickable = true
    }

    /**
     * Sets the quick-launch row. [auto] marks auto-detected games (used for
     * the row caption); manual picks override the caption.
     */
    fun setShortcuts(list: List<AppEntry>, auto: Boolean) {
        shortcuts.clear()
        shortcuts.addAll(list.take(MAX_SHORTCUTS))
        shortcutsAuto = auto
        invalidate()
    }

    // ---- lifecycle --------------------------------------------------------

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        tick(force = true)
        handler.postDelayed(ticker, TICK_MS)
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(ticker)
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == View.VISIBLE) {
            tick(force = true)
            handler.removeCallbacks(ticker)
            handler.postDelayed(ticker, TICK_MS)
        }
    }

    private fun forceTimeRefresh() {
        timeText = ""
        tick(force = true)
    }

    /**
     * 1 Hz heartbeat. The clock shows minutes, so a redraw only happens
     * when the minute text changes; heavier metrics refresh every
     * [METRICS_EVERY] ticks and also trigger a redraw on change only.
     */
    private fun tick(force: Boolean = false) {
        var dirty = force

        val now = Date()
        val timePattern = if (clock24h) "HH:mm" else "hh:mm a"
        val newTime = SimpleDateFormat(timePattern, Locale.getDefault()).format(now)
        if (newTime != timeText) {
            timeText = newTime
            dirty = true
        }
        val newDate = SimpleDateFormat("EEE, d MMM", Locale.getDefault())
            .format(now)
            .uppercase(Locale.getDefault())
        if (newDate != dateText) {
            dateText = newDate
            dirty = true
        }

        if (tickCounter % METRICS_EVERY == 0 || force) {
            if (refreshMetrics()) dirty = true
        }
        tickCounter++

        if (dirty) invalidate()
    }

    private var tickCounter = 0

    /** Refreshes battery/CPU/memory/storage; returns true on any change. */
    private fun refreshMetrics(): Boolean {
        var changed = false

        val battery = try {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        } catch (t: Throwable) {
            null
        }
        if (battery != null) {
            val level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            val plugged = battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
            val charging = plugged != 0
            val pct = if (level >= 0 && scale > 0) (level * 100 / scale) else 0
            if (pct != batteryPct || charging != batteryCharging) {
                changed = true
            }
            batteryCharging = charging
            batteryPct = pct
        }

        val newCpu = sampleCpuUsage()
        if (newCpu != cpuPct) {
            cpuPct = newCpu
            changed = true
        }

        try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            if (mi.totalMem > 0) {
                val pct = ((mi.totalMem - mi.availMem).toFloat() / mi.totalMem) * 100f
                val detail = "${fmtGb(mi.totalMem - mi.availMem)} / ${fmtGb(mi.totalMem)}"
                if (detail != ramDetail || kotlin.math.abs(pct - ramPct) > 1f) changed = true
                ramPct = pct
                ramDetail = detail
            }
        } catch (t: Throwable) {
            ramPct = 0f
        }

        try {
            val stat = StatFs(Environment.getDataDirectory().absolutePath)
            val total = stat.totalBytes
            val free = stat.availableBytes
            if (total > 0) {
                val pct = ((total - free).toFloat() / total) * 100f
                val detail = "${fmtGb(free)} free"
                if (detail != storageDetail) changed = true
                storagePct = pct
                storageDetail = detail
            }
        } catch (t: Throwable) {
            storagePct = 0f
        }

        val uptimeMs = SystemClock.elapsedRealtime()
        val mins = uptimeMs / 60000
        val days = mins / (24 * 60)
        val hours = (mins % (24 * 60)) / 60
        val minutes = mins % 60
        val newUptime = when {
            days > 0 -> "${days}d ${hours}h"
            hours > 0 -> "${hours}h ${minutes}m"
            else -> "${minutes}m"
        }
        if (newUptime != uptimeText) {
            uptimeText = newUptime
            changed = true
        }
        cpuCores = Runtime.getRuntime().availableProcessors()
        return changed
    }

    /**
     * CPU busy percentage from /proc/stat deltas between refreshes.
     * Returns null when unsupported (e.g. restricted procfs).
     */
    private fun sampleCpuUsage(): Float? {
        val sample = try {
            val line = File("/proc/stat").bufferedReader().use { it.readLine() } ?: return null
            val parts = line.trim().split(Regex("\\s+")).drop(1)
            if (parts.size < 5) return null
            LongArray(parts.size) { parts[it].toLongOrNull() ?: 0L }
        } catch (t: Throwable) {
            return null
        }
        val prev = prevCpuSample
        prevCpuSample = sample
        if (prev == null || prev.size != sample.size) return null
        var totalDelta = 0L
        var idleDelta = 0L
        for (i in sample.indices) {
            val d = sample[i] - prev[i]
            if (d < 0) return null
            totalDelta += d
            if (i == 3 || i == 4) idleDelta += d // idle + iowait
        }
        if (totalDelta <= 0) return null
        val busy = totalDelta - idleDelta
        return (busy.toFloat() / totalDelta * 100f).coerceIn(0f, 100f)
    }

    // ---- drawing ----------------------------------------------------------

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return
        shortcutRects.clear()

        // Soft top glow line.
        canvas.drawRect(0f, 0f, w, dp(1.5f), glowPaint)

        val pad = h * 0.09f
        val captionSize = h * 0.075f
        val clockSize = h * 0.27f
        val dateSize = h * 0.085f
        val labelSize = h * 0.07f
        val valueSize = h * 0.09f

        textCaption.textSize = captionSize
        textClock.textSize = clockSize
        textDate.textSize = dateSize
        textLabel.textSize = labelSize
        textValue.textSize = valueSize

        canvas.drawText("ZENX PERFORMANCE", pad, pad + captionSize, textCaption)

        // Clock + date on the left.
        val clockY = pad + captionSize + clockSize * 1.05f
        canvas.drawText(timeText, pad, clockY, textClock)
        canvas.drawText(dateText, pad + dp(1f), clockY + dateSize * 1.25f, textDate)

        // Metric bars on the right (3 or 4 rows depending on CPU support).
        val metrics = ArrayList<Triple<String, String, Float>>(4)
        metrics.add(Triple("BATTERY", batteryDetail(), batteryPct / 100f))
        cpuPct?.let { metrics.add(Triple("CPU", "${it.roundToInt()}%", it / 100f)) }
        metrics.add(Triple("MEMORY", ramDetail, ramPct / 100f))
        metrics.add(Triple("STORAGE", storageDetail, storagePct / 100f))

        val metricsX = w * 0.54f
        val metricsW = w - metricsX - pad
        val rowH = (h - pad * 2 - captionSize) / (metrics.size + 0.4f)
        var rowY = pad + captionSize + rowH * 0.4f
        for (metric in metrics) {
            drawMetric(canvas, metricsX, rowY, metricsW, metric.first, metric.second, metric.third)
            rowY += rowH
        }

        // Bottom strip: cores/uptime + shortcut row.
        val iconSize = dp(44f)
        val bottomY = h - pad * 0.6f
        val infoY = bottomY - iconSize - dp(6f)
        textLabel.textSize = h * 0.062f
        canvas.drawText(
            "CPU $cpuCores CORES  ·  UPTIME $uptimeText",
            pad,
            infoY,
            textLabel,
        )

        // Shortcut icons bottom-right.
        if (shortcuts.isNotEmpty()) {
            val step = iconSize + dp(10f)
            var x = w - pad - shortcuts.size * step + dp(10f)
            val y = bottomY - iconSize
            for (i in shortcuts.indices) {
                val icon = shortcuts[i].icon
                val rect = RectF(x, y, x + iconSize, y + iconSize)
                shortcutRects.add(rect)
                val save = canvas.save()
                canvas.translate(rect.left, rect.top)
                icon.setBounds(0, 0, iconSize.toInt(), iconSize.toInt())
                icon.draw(canvas)
                canvas.restoreToCount(save)
                x += step
            }
        } else {
            val caption = if (shortcutsAuto) "NO GAMES DETECTED" else "NO SHORTCUTS SET"
            textLabel.textSize = h * 0.06f
            canvas.drawText(caption, w - pad - textLabel.measureText(caption), bottomY - dp(2f), textLabel)
        }
    }

    private fun batteryDetail(): String =
        if (batteryCharging) "$batteryPct% CHARGING" else "$batteryPct%"

    private fun drawMetric(
        canvas: Canvas,
        x: Float,
        y: Float,
        w: Float,
        label: String,
        detail: String,
        frac: Float,
    ) {
        val barY = y + dp(3f)
        val barH = dp(6f)
        canvas.drawText(label, x, y, textLabel)
        val detailW = textValue.measureText(detail)
        canvas.drawText(detail, x + w - detailW, y, textValue)
        canvas.drawRoundRect(x, barY, x + w, barY + barH, barH / 2, barH / 2, barTrack)
        val fillW = (w * frac.coerceIn(0f, 1f)).coerceAtLeast(barH)
        barFill.color = accentColor
        canvas.drawRoundRect(x, barY, x + fillW, barY + barH, barH / 2, barH / 2, barFill)
    }

    private fun shortcutIndexAt(x: Float, y: Float): Int {
        for (i in shortcutRects.indices) {
            if (shortcutRects[i].contains(x, y)) return i
        }
        return -1
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            lastTouchX = ev.x
            lastTouchY = ev.y
        }
        gestureDetector.onTouchEvent(ev)
        return true
    }

    // ---- helpers ----------------------------------------------------------

    private fun dp(v: Float): Float = Ui.dp(context, v)

    private fun fmtGb(bytes: Long): String {
        val gb = bytes / (1024f * 1024f * 1024f)
        return if (gb >= 10) "${gb.roundToInt()} GB" else String.format(Locale.US, "%.1f GB", gb)
    }

    private companion object {
        const val TICK_MS = 1000L
        const val METRICS_EVERY = 3
        const val MAX_SHORTCUTS = 8
    }
}
