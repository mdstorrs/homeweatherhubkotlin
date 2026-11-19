package com.storrs.homeweatherhub.live

import android.content.Context
import androidx.glance.appwidget.updateAll
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.storrs.homeweatherhub.CurrentWeather
import com.storrs.homeweatherhub.DataStoreManager
import com.storrs.homeweatherhub.WeatherStationRepository
import org.json.JSONObject
import java.time.Duration
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

// The latest current conditions for the app's selected station, shown by the home screen widget and the
// live wallpaper. One copy is kept on the phone, refreshed in the background every 15 minutes and whenever
// the app shows new data, so neither the widget nor the wallpaper makes requests of its own.
data class LiveWeatherSnapshot(
    val stationName: String,
    val temperature: String,      // e.g. "23.5"
    val unit: String,             // "C" or "F"
    val insideTemperature: String, // e.g. "21.8" (same unit); blank if the station doesn't report it
    val humidity: String,         // e.g. "67%"
    val windDirection: String,    // e.g. "NE"
    val windSpeed: String,        // e.g. "12.4 km/h"
    val rainToday: String,        // e.g. "4.6 mm"
    val lastUpdated: String,      // station's last reading (server clock)
    val serverTime: String,       // server clock when fetched
    val fetchedAtMillis: Long,    // phone clock when fetched
    val error: String? = null     // set when the last refresh failed (the values above are the last good ones)
) {
    // Seconds since the station's last reading, ticking on between refreshes. Both server times come from the
    // same clock, so the phone's time zone doesn't matter.
    fun ageSeconds(nowMillis: Long = System.currentTimeMillis()): Long? {
        val server = parse(serverTime) ?: return null
        val updated = parse(lastUpdated) ?: return null
        return Duration.between(updated, server).seconds + (nowMillis - fetchedAtMillis) / 1000
    }

    fun isOffline(nowMillis: Long = System.currentTimeMillis()): Boolean =
        (ageSeconds(nowMillis) ?: 0) >= OFFLINE_AFTER_SECONDS

    // "Updated 3 min ago", or "Offline for 2h 10m" once the station stops reporting.
    fun ageText(nowMillis: Long = System.currentTimeMillis()): String {
        val age = ageSeconds(nowMillis) ?: return ""
        val text = when {
            age < 60 -> "just now"
            age < 3600 -> "${age / 60} min ago"
            age < 86400 -> "${age / 3600}h ${(age % 3600) / 60}m ago"
            else -> "${age / 86400} days ago"
        }
        return if (age >= OFFLINE_AFTER_SECONDS) "Offline, last reading $text" else "Updated $text"
    }

    // Temperature in °C, for colours (the wallpaper's background follows the temperature).
    fun celsius(): Double? {
        val value = temperature.toDoubleOrNull() ?: return null
        return if (unit.equals("F", ignoreCase = true)) (value - 32) * 5 / 9 else value
    }

    fun toJson(): String = JSONObject().apply {
        put("stationName", stationName); put("temperature", temperature); put("unit", unit)
        put("insideTemperature", insideTemperature)
        put("humidity", humidity); put("windDirection", windDirection); put("windSpeed", windSpeed)
        put("rainToday", rainToday); put("lastUpdated", lastUpdated); put("serverTime", serverTime)
        put("fetchedAtMillis", fetchedAtMillis); error?.let { put("error", it) }
    }.toString()

    companion object {
        const val OFFLINE_AFTER_SECONDS = 600L

        fun fromJson(raw: String): LiveWeatherSnapshot? = try {
            val j = JSONObject(raw)
            LiveWeatherSnapshot(
                stationName = j.optString("stationName"), temperature = j.optString("temperature"),
                unit = j.optString("unit"), insideTemperature = j.optString("insideTemperature"),
                humidity = j.optString("humidity"),
                windDirection = j.optString("windDirection"), windSpeed = j.optString("windSpeed"),
                rainToday = j.optString("rainToday"), lastUpdated = j.optString("lastUpdated"),
                serverTime = j.optString("serverTime"), fetchedAtMillis = j.optLong("fetchedAtMillis"),
                error = if (j.has("error")) j.optString("error") else null
            )
        } catch (_: Exception) {
            null
        }

        private fun parse(value: String): LocalDateTime? =
            if (value.isBlank()) null else runCatching { LocalDateTime.parse(value) }.getOrNull()
    }
}

// Stored in plain SharedPreferences so the wallpaper can read it instantly on its drawing thread
// and be told when it changes.
object LiveWeatherStore {
    const val PREFS = "live_weather"
    const val KEY = "snapshot"

    fun load(context: Context): LiveWeatherSnapshot? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)?.let(LiveWeatherSnapshot::fromJson)

    fun save(context: Context, snapshot: LiveWeatherSnapshot) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, snapshot.toJson()).apply()
    }
}

object LiveWeatherUpdater {
    private const val WORK_NAME = "live-weather-refresh"

    // Background refresh every 15 minutes (Android's minimum), only when there's a network connection.
    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<LiveWeatherWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    // Fetches the selected station's current conditions and updates the widget and wallpaper.
    // Returns false if it failed (the last good reading stays on screen, marked with the error).
    suspend fun refresh(context: Context): Boolean {
        val app = context.applicationContext
        val station = DataStoreManager.loadSelectedStation(app) ?: return true // nothing chosen yet
        val stationId = station.id.toIntOrNull() ?: return true
        val measurement = DataStoreManager.loadAppSettings(app).measurementSystem

        val result = WeatherStationRepository.fetchCurrentWeather(stationId, measurement)
        val weather = result.weather
        if (result.success && weather != null) {
            publish(app, weather)
            return true
        }

        val previous = LiveWeatherStore.load(app)
        if (previous != null) {
            LiveWeatherStore.save(app, previous.copy(error = result.error ?: result.message ?: "Unable to update"))
            WeatherWidget().updateAll(app)
        }
        return false
    }

    // Called by the app whenever it loads fresh current conditions, so the widget and wallpaper match it
    // without a second request.
    suspend fun publish(context: Context, weather: CurrentWeather) {
        val app = context.applicationContext
        LiveWeatherStore.save(
            app,
            LiveWeatherSnapshot(
                stationName = weather.wsName,
                temperature = weather.tempOutside,
                unit = weather.measurementSymbol,
                insideTemperature = weather.tempInside,
                humidity = weather.humidityOutside,
                windDirection = weather.windDirection,
                windSpeed = weather.windSpeed,
                rainToday = weather.rainAccumulation,
                lastUpdated = weather.lastUpdated,
                serverTime = weather.serverTime,
                fetchedAtMillis = System.currentTimeMillis()
            )
        )
        WeatherWidget().updateAll(app) // the wallpaper listens for the change itself
    }
}

class LiveWeatherWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        LiveWeatherUpdater.refresh(applicationContext)
        return Result.success() // failures keep the last reading; the next run tries again
    }
}
