package com.storrs.homeweatherhub.live

import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.time.LocalTime

// Live wallpaper: the home screen background shows the selected station's current conditions.
// The colour follows the temperature (blue when cold through to red when hot) and darkens at night.
// It only redraws when something changes (a new reading, returning to the home screen, and once a minute
// while visible to keep "updated ... ago" current), so it uses very little battery.
class WeatherWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = WeatherEngine()

    inner class WeatherEngine : Engine(), SharedPreferences.OnSharedPreferenceChangeListener {
        private val handler = Handler(Looper.getMainLooper())
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val prefs by lazy { getSharedPreferences(LiveWeatherStore.PREFS, MODE_PRIVATE) }
        private var visible = false
        @Volatile private var refreshing = false

        private val minuteTick = object : Runnable {
            override fun run() {
                draw()
                if (visible) handler.postDelayed(this, 60_000)
            }
        }

        private val density get() = resources.displayMetrics.density
        private val background = Paint(Paint.ANTI_ALIAS_FLAG)
        private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.LEFT
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setTouchEventsEnabled(false)
            prefs.registerOnSharedPreferenceChangeListener(this)
        }

        override fun onDestroy() {
            prefs.unregisterOnSharedPreferenceChangeListener(this)
            handler.removeCallbacks(minuteTick)
            scope.cancel()
            super.onDestroy()
        }

        override fun onVisibilityChanged(isVisible: Boolean) {
            visible = isVisible
            handler.removeCallbacks(minuteTick)
            if (isVisible) {
                handler.post(minuteTick)
                refreshIfStale()
            }
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            draw()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            visible = false
            handler.removeCallbacks(minuteTick)
            super.onSurfaceDestroyed(holder)
        }

        // A new reading was saved (by the app, the widget's refresh or the background job).
        override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
            handler.post { draw() }
        }

        // Coming back to the home screen with an old reading: fetch now rather than waiting for the
        // 15-minute background refresh. At most once every 5 minutes.
        private fun refreshIfStale() {
            val snapshot = LiveWeatherStore.load(applicationContext)
            val fresh = snapshot != null && System.currentTimeMillis() - snapshot.fetchedAtMillis < 5 * 60_000
            if (fresh || refreshing) return
            refreshing = true
            scope.launch {
                try {
                    LiveWeatherUpdater.refresh(applicationContext)
                } finally {
                    refreshing = false
                }
            }
        }

        private fun draw() {
            val holder = surfaceHolder ?: return
            val canvas = try { holder.lockCanvas() } catch (_: Exception) { null } ?: return
            try {
                render(canvas)
            } finally {
                holder.unlockCanvasAndPost(canvas)
            }
        }

        private fun render(canvas: Canvas) {
            val w = canvas.width.toFloat()
            val h = canvas.height.toFloat()
            val d = density
            val snapshot = LiveWeatherStore.load(applicationContext)
            val hour = LocalTime.now().hour
            val night = hour < 6 || hour >= 19

            // Background: colour from the temperature, lighter at the top, darker at the bottom and at night.
            val base = temperatureColor(snapshot?.celsius())
            val top = if (night) blend(base, Color.BLACK, 0.55f) else blend(base, Color.WHITE, 0.08f)
            val bottom = blend(base, Color.BLACK, if (night) 0.88f else 0.6f)
            background.shader = LinearGradient(0f, 0f, 0f, h, top, bottom, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, w, h, background)

            text.setShadowLayer(6 * d, 0f, 2 * d, 0x55000000)
            val cx = w / 2

            if (snapshot == null) {
                drawCentered(canvas, "Open Home Weather Hub", cx, h * 0.38f, 20 * d, 0xEEFFFFFF.toInt(), light = false)
                drawCentered(canvas, "and choose a weather station", cx, h * 0.38f + 30 * d, 16 * d, 0xBBFFFFFF.toInt(), light = false)
                return
            }

            val hasInside = snapshot.insideTemperature.isNotBlank()

            // Station name (a little higher when there are two temperatures to fit)
            var y = h * (if (hasInside) 0.22f else 0.30f)
            drawCentered(canvas, snapshot.stationName.uppercase(), cx, y, 16 * d, 0xDDFFFFFF.toInt(), light = false, spacing = 0.12f)

            // Outside and inside temperatures, the same size, one above the other.
            val tempSize = minOf(w * (if (hasInside) 0.26f else 0.30f), (if (hasInside) 115 else 140) * d)
            if (hasInside) {
                y += 34 * d
                drawCentered(canvas, "OUTSIDE", cx, y, 13 * d, 0xBBFFFFFF.toInt(), light = false, spacing = 0.15f)
                y += tempSize * 0.95f
            } else {
                y += tempSize * 1.05f
            }
            drawTemperature(canvas, snapshot.temperature, snapshot.unit, cx, y, tempSize)

            if (hasInside) {
                y += 34 * d
                drawCentered(canvas, "INSIDE", cx, y, 13 * d, 0xBBFFFFFF.toInt(), light = false, spacing = 0.15f)
                y += tempSize * 0.95f
                drawTemperature(canvas, snapshot.insideTemperature, snapshot.unit, cx, y, tempSize)
            }

            // Details
            y += 44 * d
            drawCentered(canvas, "Humidity ${snapshot.humidity}   ·   Rain today ${snapshot.rainToday}", cx, y, 16 * d, 0xEEFFFFFF.toInt(), light = false)
            y += 26 * d
            drawCentered(canvas, "Wind ${snapshot.windDirection} ${snapshot.windSpeed}".trim(), cx, y, 16 * d, 0xEEFFFFFF.toInt(), light = false)

            // Freshness: red tint when the station is offline or the last refresh failed.
            y += 32 * d
            val problem = snapshot.isOffline() || snapshot.error != null
            val status = snapshot.error?.let { "Couldn't update · ${snapshot.ageText()}" } ?: snapshot.ageText()
            drawCentered(canvas, status, cx, y, 13 * d, if (problem) 0xFFFFB4A9.toInt() else 0xAAFFFFFF.toInt(), light = false)
        }

        // A large temperature ("23.5°") with a smaller unit raised beside it, centred on cx.
        private fun drawTemperature(canvas: Canvas, value: String, unit: String, cx: Float, y: Float, size: Float) {
            val d = density
            text.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            text.letterSpacing = 0f
            val temp = "$value°"
            text.textSize = size
            val tempWidth = text.measureText(temp)
            val unitSize = size * 0.32f
            text.textSize = unitSize
            val unitWidth = text.measureText(unit)
            val start = cx - (tempWidth + 4 * d + unitWidth) / 2
            text.textSize = size
            text.color = Color.WHITE
            canvas.drawText(temp, start, y, text)
            text.textSize = unitSize
            text.color = 0xCCFFFFFF.toInt()
            canvas.drawText(unit, start + tempWidth + 4 * d, y - size * 0.52f, text)
        }

        private fun drawCentered(canvas: Canvas, value: String, cx: Float, y: Float, size: Float, color: Int, light: Boolean, spacing: Float = 0f) {
            text.typeface = Typeface.create(if (light) "sans-serif-light" else "sans-serif", Typeface.NORMAL)
            text.letterSpacing = spacing
            text.textSize = size
            text.color = color
            canvas.drawText(value, cx - text.measureText(value) / 2, y, text)
        }
    }

    companion object {
        // Temperature (°C) → colour, blended between these points.
        private val STOPS = listOf(
            0.0 to 0xFF1E3A8A.toInt(),   // freezing: deep blue
            10.0 to 0xFF1D6FA5.toInt(),  // cold: blue
            17.0 to 0xFF0F8B8D.toInt(),  // cool: teal
            23.0 to 0xFF2E9E62.toInt(),  // mild: green
            29.0 to 0xFFE07B24.toInt(),  // warm: orange
            36.0 to 0xFFC0392B.toInt()   // hot: red
        )

        fun temperatureColor(celsius: Double?): Int {
            if (celsius == null) return 0xFF37474F.toInt()
            if (celsius <= STOPS.first().first) return STOPS.first().second
            if (celsius >= STOPS.last().first) return STOPS.last().second
            val upper = STOPS.indexOfFirst { it.first >= celsius }
            val (t0, c0) = STOPS[upper - 1]
            val (t1, c1) = STOPS[upper]
            return blend(c0, c1, ((celsius - t0) / (t1 - t0)).toFloat())
        }

        fun blend(from: Int, to: Int, amount: Float): Int {
            val a = amount.coerceIn(0f, 1f)
            fun ch(shift: Int) = (((from shr shift) and 0xFF) * (1 - a) + ((to shr shift) and 0xFF) * a).toInt()
            return Color.rgb(ch(16), ch(8), ch(0))
        }
    }
}
