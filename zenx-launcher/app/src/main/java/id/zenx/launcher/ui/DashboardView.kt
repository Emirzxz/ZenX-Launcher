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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The ZenX gaming dashboard: dynamic glowing clock, live battery / memory /
 * storage readouts, CPU cores + uptime, and a quick-launch row of detected
 * games. Fully custom-drawn; no bitmap assets.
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
            tick()
        }

    var onGameTap: ((AppEntry) -> Unit)? = null

    /** The stored pointer offset (for drag ghost placement). */
    var lastTouchX: Float = 0f
        private set
    var lastTouchY: Float = 0f
        private set

    private val games = ArrayList<AppEntry>()
    private val gameRects = ArrayList<RectF>()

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

    // Live metrics, refreshed on tick.
    private var timeText: String = "--:--"
    private var dateText: String = ""
    private var batteryPct: Int = 0
    private var batteryCharging: Boolean = false
    private var ramPct: Float = 0f
    private var ramDetail: String = ""
    private var storagePct: Float = 0f
    private var storageDetail: String = ""
    private var cpuCores: Int = Runtime.getRuntime().availableProcessors()
    private var uptimeText: String = ""

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                val idx = gameIndexAt(e.x, e.y)
                if (idx >= 0) {
                    games.getOrNull(idx)?.let { onGameTap?.invoke(it) }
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
        barFill.setShader(null)
    }

    fun setGames(list: List<AppEntry>) {
        games.clear()
        games.addAll(list.take(8))
        invalidate()
    }

    // ---- lifecycle --------------------------------------------------------

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        tick()
        handler.postDelayed(ticker, TICK_MS)
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(ticker)
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == View.VISIBLE) {
            tick()
            handler.removeCallbacks(ticker)
            handler.postDelayed(ticker, TICK_MS)
        }
    }

    private fun tick() {
        val now = Date()
        val timePattern = if (clock24h) "HH:mm" else "hh:mm a"
        timeText = SimpleDateFormat(timePattern, Locale.getDefault()).format(now)
        dateText = SimpleDateFormat("EEE, d MMM", Locale.getDefault())
            .format(now)
            .uppercase(Locale.getDefault())

        val battery = try {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        } catch (t: Throwable) {
            null
        }
        if (battery != null) {
            val level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            val plugged = battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
            batteryCharging = plugged != 0
            batteryPct = if (level >= 0 && scale > 0) (level * 100 / scale) else 0
        }

        try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            if (mi.totalMem > 0) {
                ramPct = ((mi.totalMem - mi.availMem).toFloat() / mi.totalMem) * 100f
                ramDetail = "${fmtGb(mi.totalMem - mi.availMem)} / ${fmtGb(mi.totalMem)}"
            }
        } catch (t: Throwable) {
            ramPct = 0f
        }

        try {
            val stat = StatFs(Environment.getDataDirectory().absolutePath)
            val total = stat.totalBytes
            val free = stat.availableBytes
            if (total > 0) {
                storagePct = ((total - free).toFloat() / total) * 100f
                storageDetail = "${fmtGb(free)} free"
            }
        } catch (t: Throwable) {
            storagePct = 0f
        }

        val uptimeMs = SystemClock.elapsedRealtime()
        val mins = uptimeMs / 60000
        val days = mins / (24 * 60)
        val hours = (mins % (24 * 60)) / 60
        val minutes = mins % 60
        uptimeText = when {
            days > 0 -> "${days}d ${hours}h"
            hours > 0 -> "${hours}h ${minutes}m"
            else -> "${minutes}m"
        }
        cpuCores = Runtime.getRuntime().availableProcessors()
        invalidate()
    }

    // ---- drawing ----------------------------------------------------------

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return
        gameRects.clear()

        // soft top glow line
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

        // caption
        canvas.drawText("ZENX PERFORMANCE", pad, pad + captionSize, textCaption)

        // clock + date on the left
        val clockY = pad + captionSize + clockSize * 1.05f
        canvas.drawText(timeText, pad, clockY, textClock)
        canvas.drawText(dateText, pad + dp(1f), clockY + dateSize * 1.25f, textDate)

        // metric bars on the right
        val metricsX = w * 0.54f
        val metricsW = w - metricsX - pad
        val rowH = (h - pad * 2 - captionSize) / 3.2f
        var rowY = pad + captionSize + rowH * 0.4f
        drawMetric(canvas, metricsX, rowY, metricsW, "BATTERY", batteryDetail(), batteryPct / 100f)
        rowY += rowH
        drawMetric(canvas, metricsX, rowY, metricsW, "MEMORY", ramDetail, ramPct / 100f)
        rowY += rowH
        drawMetric(canvas, metricsX, rowY, metricsW, "STORAGE", storageDetail, storagePct / 100f)

        // bottom strip: cores/uptime + game quick launch
        val iconSize = dp(34f)
        val bottomY = h - pad * 0.6f
        val infoY = bottomY - iconSize - dp(6f)
        textLabel.textSize = h * 0.062f
        canvas.drawText(
            "CPU $cpuCores CORES  ·  UPTIME $uptimeText",
            pad,
            infoY,
            textLabel,
        )

        // game icons bottom-right
        if (games.isNotEmpty()) {
            val step = iconSize + dp(10f)
            var x = w - pad - games.size * step + dp(10f)
            val y = bottomY - iconSize
            for (i in games.indices) {
                val icon = games[i].icon
                val rect = RectF(x, y, x + iconSize, y + iconSize)
                gameRects.add(rect)
                if (icon.bounds.isEmpty) {
                    icon.setBounds(0, 0, icon.intrinsicWidth.coerceAtLeast(1), icon.intrinsicHeight.coerceAtLeast(1))
                }
                val save = canvas.save()
                canvas.translate(rect.left, rect.top)
                icon.setBounds(0, 0, iconSize.toInt(), iconSize.toInt())
                icon.draw(canvas)
                canvas.restoreToCount(save)
                x += step
            }
        } else {
            textLabel.textSize = h * 0.06f
            canvas.drawText("NO GAMES DETECTED", w - pad - textLabel.measureText("NO GAMES DETECTED"), bottomY - dp(2f), textLabel)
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

    private fun gameIndexAt(x: Float, y: Float): Int {
        for (i in gameRects.indices) {
            if (gameRects[i].contains(x, y)) return i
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
    }
}
