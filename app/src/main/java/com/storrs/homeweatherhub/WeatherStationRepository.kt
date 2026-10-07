package com.storrs.homeweatherhub

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

// Data class for station API response
data class StationApiResponse(
    val stations: List<WeatherStation>,
    val totalCount: Int,
    val totalPages: Int,
    val success: Boolean,
    val message: String?,
    val error: String?
)

// Data class for current weather API response
data class CurrentWeatherApiResponse(
    val weather: CurrentWeather?,
    val success: Boolean,
    val message: String?,
    val error: String?
)

// Data class for history API response
data class HistoryApiResponse(
    val report: HistoryReport?,
    val success: Boolean,
    val message: String?,
    val error: String?
)

data class ChartApiResponse(
    val report: ChartReport?,
    val success: Boolean,
    val message: String?,
    val error: String?
)

data class ActionApiResponse(
    val success: Boolean,
    val message: String?,
    val error: String?
)

data class StationDetailsApiResponse(
    val station: WeatherStation?,
    val success: Boolean,
    val message: String?,
    val error: String?
)

// TODO: Implement API calls to 'stations', 'current', and 'history' endpoints
object WeatherStationRepository {
    private const val BASE_URL = "https://api.homeweatherhub.com/Stations"
    private const val CURRENT_URL = "https://api.homeweatherhub.com/Current"
    private const val HISTORY_URL = "https://api.homeweatherhub.com/History"
    private const val CHART_URL = "https://api.homeweatherhub.com/Chart"

    suspend fun fetchStations(
        page: Int = 1,
        pageSize: Int = 5,
        filter: String? = null
    ): StationApiResponse = withContext(Dispatchers.IO) {
        val urlBuilder = StringBuilder("$BASE_URL/$page/$pageSize/")
        if (!filter.isNullOrBlank()) {
            urlBuilder.append(encodePathSegment(filter.trim()))
        }
        val url = URL(urlBuilder.toString())
        val conn = url.openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 5000
        conn.readTimeout = 5000
        try {
            val json = readJsonResponse(conn)
            val stationsJson = json.optJSONArray("stations") ?: JSONArray()
            val stations = mutableListOf<WeatherStation>()
            for (i in 0 until stationsJson.length()) {
                val s = stationsJson.optJSONObject(i) ?: continue
                stations.add(parseStation(s))
            }
            // The API reports success = false with "No Data" for an empty search, which is not an error here.
            StationApiResponse(
                stations = stations,
                totalCount = json.optInt("totalCount", stations.size),
                totalPages = json.optInt("totalPages", 1),
                success = json.optBoolean("success", true) || stations.isEmpty() && json.optText("error") == null,
                message = json.optText("message"),
                error = json.optText("error")
            )
        } catch (e: Exception) {
            StationApiResponse(
                stations = emptyList(),
                totalCount = 0,
                totalPages = 0,
                success = false,
                message = null,
                error = friendlyError(e)
            )
        } finally {
            conn.disconnect()
        }
    }

    suspend fun fetchStationById(stationId: Int): StationDetailsApiResponse = withContext(Dispatchers.IO) {
        val url = URL("$BASE_URL?stationid=$stationId")
        val conn = url.openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 5000
        conn.readTimeout = 5000
        try {
            val json = readJsonResponse(conn)

            val station = when {
                json.has("stations") -> {
                    val stationsJson = json.optJSONArray("stations")
                    var matched: WeatherStation? = null
                    if (stationsJson != null) {
                        for (i in 0 until stationsJson.length()) {
                            val candidate = stationsJson.optJSONObject(i) ?: continue
                            val candidateId = candidate.opt("id")?.toString()?.toIntOrNull()
                            if (candidateId == stationId) {
                                matched = parseStation(candidate)
                                break
                            }
                        }
                    }
                    matched
                }
                json.has("id") -> {
                    val parsed = parseStation(json)
                    if (parsed.id.toIntOrNull() == stationId) parsed else null
                }
                else -> null
            }

            StationDetailsApiResponse(
                station = station,
                success = json.optBoolean("success", station != null),
                message = json.optText("message"),
                error = json.optText("error")
            )
        } catch (e: Exception) {
            StationDetailsApiResponse(
                station = null,
                success = false,
                message = null,
                error = friendlyError(e)
            )
        } finally {
            conn.disconnect()
        }
    }

    suspend fun fetchCurrentWeather(
        stationId: Int,
        measurement: Int = 1
    ): CurrentWeatherApiResponse = withContext(Dispatchers.IO) {
        val url = URL("$CURRENT_URL/$stationId/$measurement/")
        val conn = url.openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 5000
        conn.readTimeout = 5000
        try {
            val json = readJsonResponse(conn)
            val success = json.optBoolean("success", true)
            val weather = if (success) {
                CurrentWeather(
                    serverTime = json.optText("serverTime").orEmpty(),
                    lastUpdated = json.optText("lastUpdated").orEmpty(),
                    tempOutside = json.optText("tempOutside").orEmpty(),
                    tempInside = json.optText("tempInside").orEmpty(),
                    humidityOutside = json.optText("humidityOutside").orEmpty(),
                    humidityInside = json.optText("humidityInside").orEmpty(),
                    pressure = json.optText("pressure").orEmpty(),
                    uvIndex = json.optInt("uvIndex"),
                    rainRate = json.optText("rainRate").orEmpty(),
                    rainAccumulation = json.optText("rainAccumulation").orEmpty(),
                    windDirAngle = json.optInt("windDirAngle"),
                    windDirection = json.optText("windDirection").orEmpty(),
                    windSpeed = json.optText("windSpeed").orEmpty(),
                    windGust = json.optText("windGust").orEmpty(),
                    tempFeel = json.optText("tempFeel").orEmpty(),
                    wsid = json.optInt("wsid"),
                    wsName = json.optText("wsName").orEmpty(),
                    type = json.optInt("type"),
                    measurement = json.optInt("measurement"),
                    measurementSymbol = json.optText("measurementSymbol").orEmpty()
                )
            } else {
                null
            }
            CurrentWeatherApiResponse(
                weather = weather,
                success = success,
                message = json.optText("message"),
                error = json.optText("error")
            )
        } catch (e: Exception) {
            CurrentWeatherApiResponse(
                weather = null,
                success = false,
                message = null,
                error = friendlyError(e)
            )
        } finally {
            conn.disconnect()
        }
    }

    suspend fun fetchHistory(
        stationId: Int,
        period: Int,
        startDate: String,
        measurement: Int = 1
    ): HistoryApiResponse = withContext(Dispatchers.IO) {
        val url = URL("$HISTORY_URL/$stationId/$period/$startDate/$measurement/")
        val conn = url.openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 60000
        conn.readTimeout = 60000
        try {
            val json = readJsonResponse(conn)
            val success = json.optBoolean("success", true)
            val report = if (success) {
                HistoryReport(
                    startDate = json.optText("startDate").orEmpty(),
                    endDate = json.optText("endDate").orEmpty(),
                    outsideTemperatureMin = json.optText("outsideTemperatureMin").orEmpty(),
                    outsideTemperatureMax = json.optText("outsideTemperatureMax").orEmpty(),
                    insideTemperatureMin = json.optText("insideTemperatureMin").orEmpty(),
                    insideTemperatureMax = json.optText("insideTemperatureMax").orEmpty(),
                    totalRain = json.optText("totalRain").orEmpty(),
                    rainRateMax = json.optText("rainRateMax").orEmpty(),
                    windSpeedMax = json.optText("windSpeedMax").orEmpty(),
                    windGustMax = json.optText("windGustMax").orEmpty(),
                    windDirectionAngleAvg = json.optInt("windDirectionAngleAvg"),
                    windDirectionAvg = json.optText("windDirectionAvg").orEmpty(),
                    outsideHumidityMax = json.optText("outsideHumidityMax").orEmpty(),
                    outsideHumidityMin = json.optText("outsideHumidityMin").orEmpty(),
                    insideHumidityMax = json.optText("insideHumidityMax").orEmpty(),
                    insideHumidityMin = json.optText("insideHumidityMin").orEmpty(),
                    pressureMin = json.optText("pressureMin").orEmpty(),
                    pressureMax = json.optText("pressureMax").orEmpty(),
                    uvIndexMax = json.optInt("uvIndexMax"),
                    wsid = json.optInt("wsid"),
                    wsName = json.optText("wsName").orEmpty(),
                    type = json.optInt("type"),
                    measurement = json.optInt("measurement"),
                    measurementSymbol = json.optText("measurementSymbol").orEmpty()
                )
            } else {
                null
            }
            HistoryApiResponse(
                report = report,
                success = success,
                message = json.optText("message"),
                error = json.optText("error")
            )
        } catch (e: Exception) {
            HistoryApiResponse(
                report = null,
                success = false,
                message = null,
                error = friendlyError(e)
            )
        } finally {
            conn.disconnect()
        }
    }

    // Hourly (Day, Week), daily (Month, Year) or monthly (All) points from the hourly rollups.
    suspend fun fetchChart(
        stationId: Int,
        period: Int,
        startDate: String,
        measurement: Int = 1
    ): ChartApiResponse = withContext(Dispatchers.IO) {
        val url = URL("$CHART_URL/$stationId/$period/$startDate/$measurement/")
        val conn = url.openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 60000
        conn.readTimeout = 60000
        try {
            val json = readJsonResponse(conn)
            val success = json.optBoolean("success", true)
            // Without a start date the points can't be placed on the axis, so treat it as a failure.
            val chartStart = parseChartTime(json.optText("startDate"))
            val report = if (success && chartStart != null) {
                val unitsJson = json.optJSONObject("units") ?: JSONObject()
                val pointsJson = json.optJSONArray("points") ?: JSONArray()
                val points = mutableListOf<ChartPoint>()
                for (i in 0 until pointsJson.length()) {
                    val p = pointsJson.optJSONObject(i) ?: continue
                    val time = parseChartTime(p.optText("time")) ?: continue
                    points.add(
                        ChartPoint(
                            time = time,
                            isSummary = p.optBoolean("isSummary", false),
                            tempOutMin = p.optDoubleOrNull("tempOutMin"),
                            tempOutMax = p.optDoubleOrNull("tempOutMax"),
                            tempOutAvg = p.optDoubleOrNull("tempOutAvg"),
                            tempInAvg = p.optDoubleOrNull("tempInAvg"),
                            humidityOutAvg = p.optDoubleOrNull("humidityOutAvg"),
                            pressureAvg = p.optDoubleOrNull("pressureAvg"),
                            rain = p.optDoubleOrNull("rain"),
                            rainRateMax = p.optDoubleOrNull("rainRateMax"),
                            windSpeedAvg = p.optDoubleOrNull("windSpeedAvg"),
                            windGustMax = p.optDoubleOrNull("windGustMax"),
                            windDirectionAvg = p.optDoubleOrNull("windDirectionAvg"),
                            uvMax = p.optDoubleOrNull("uvMax")
                        )
                    )
                }
                ChartReport(
                    granularity = json.optText("granularity") ?: "hour",
                    units = ChartUnits(
                        temperature = unitsJson.optText("temperature").orEmpty(),
                        rain = unitsJson.optText("rain").orEmpty(),
                        rainRate = unitsJson.optText("rainRate").orEmpty(),
                        wind = unitsJson.optText("wind").orEmpty(),
                        pressure = unitsJson.optText("pressure").orEmpty()
                    ),
                    startDate = chartStart,
                    endDate = parseChartTime(json.optText("endDate")) ?: chartStart,
                    points = points.sortedBy { it.time }
                )
            } else {
                null
            }
            ChartApiResponse(
                report = report,
                success = success && report != null,
                message = json.optText("message"),
                error = json.optText("error")
            )
        } catch (e: Exception) {
            ChartApiResponse(
                report = null,
                success = false,
                message = null,
                error = friendlyError(e)
            )
        } finally {
            conn.disconnect()
        }
    }

    suspend fun updateStation(station: WeatherStation): ActionApiResponse = withContext(Dispatchers.IO) {
        val conn = URL(BASE_URL).openConnection() as HttpURLConnection
        conn.requestMethod = "PUT"
        conn.connectTimeout = 5000
        conn.readTimeout = 5000
        conn.setRequestProperty("Content-Type", "application/json")
        conn.doOutput = true

        val stationId = station.id.toIntOrNull()
        if (stationId == null) {
            conn.disconnect()
            return@withContext ActionApiResponse(
                success = false,
                message = null,
                error = "Invalid station id"
            )
        }

        val payload = JSONObject().apply {
            put("id", stationId)
            put("name", station.name)
            put("address", station.address ?: "")
            put("coordinates", station.coordinates ?: "")
            put("hasPower", station.hasPower)
        }

        try {
            conn.outputStream.bufferedWriter().use { it.write(payload.toString()) }
            val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
            val responseText = stream?.bufferedReader()?.readText().orEmpty()
            val responseJson = parseJsonObject(responseText)
            ActionApiResponse(
                success = responseJson?.optBoolean("success", conn.responseCode in 200..299) ?: (conn.responseCode in 200..299),
                message = responseJson?.optText("message"),
                error = responseJson?.optText("error")
            )
        } catch (e: Exception) {
            ActionApiResponse(
                success = false,
                message = null,
                error = friendlyError(e)
            )
        } finally {
            conn.disconnect()
        }
    }

    suspend fun updateStationSettings(station: WeatherStation): ActionApiResponse = withContext(Dispatchers.IO) {
        val conn = URL("$BASE_URL/settings").openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = 5000
        conn.readTimeout = 5000
        conn.setRequestProperty("Content-Type", "application/json")
        conn.doOutput = true

        val stationId = station.id.toIntOrNull()
        if (stationId == null) {
            conn.disconnect()
            return@withContext ActionApiResponse(
                success = false,
                message = null,
                error = "Invalid station id"
            )
        }

        val location = parseLocationParts(station.address)

        val payload = JSONObject().apply {
            put("id", stationId)
            put("name", station.name)
            put("suburb", location.suburb)
            put("state", location.state)
            put("country", location.country)
            put("coordinates", station.coordinates ?: "")
            put("hasPower", station.hasPower)
            put("settings", JSONArray().apply {
                station.settings.forEach { setting ->
                    put(JSONObject().apply {
                        put("key", setting.key)
                        put("value", setting.value)
                    })
                }
            })
        }

        try {
            conn.outputStream.bufferedWriter().use { it.write(payload.toString()) }
            val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
            val responseText = stream?.bufferedReader()?.readText().orEmpty()
            val responseJson = parseJsonObject(responseText)
            ActionApiResponse(
                success = responseJson?.optBoolean("success", conn.responseCode in 200..299) ?: (conn.responseCode in 200..299),
                message = responseJson?.optText("message"),
                error = responseJson?.optText("error")
            )
        } catch (e: Exception) {
            ActionApiResponse(
                success = false,
                message = null,
                error = friendlyError(e)
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun parseStationSettings(settingsJson: JSONArray?): List<StationSetting> {
        if (settingsJson == null) return emptyList()
        val settings = mutableListOf<StationSetting>()
        for (i in 0 until settingsJson.length()) {
            val setting = settingsJson.optJSONObject(i) ?: continue
            val key = setting.optString("key")
            if (key.isBlank()) continue
            settings.add(StationSetting(key = key, value = setting.optString("value")))
        }
        return settings
    }

    private fun parseStation(stationJson: JSONObject): WeatherStation {
        val suburb = stationJson.optString("suburb")
            .ifBlank { stationJson.optString("Suburb") }
            .ifBlank { "" }
        val state = stationJson.optString("state")
            .ifBlank { stationJson.optString("State") }
            .ifBlank { "" }
        val country = stationJson.optString("country")
            .ifBlank { stationJson.optString("Country") }
            .ifBlank { "" }
        val addressFallback = listOf(suburb, state, country)
            .filter { it.isNotBlank() }
            .joinToString(", ")

        val hasPower = when {
            stationJson.has("hasPower") -> stationJson.optBoolean("hasPower", false)
            stationJson.has("HasPower") -> stationJson.optBoolean("HasPower", false)
            else -> false
        }
        return WeatherStation(
            id = stationJson.opt("id")?.toString().orEmpty(),
            name = stationJson.optString("name"),
            address = stationJson.optString("address").ifBlank { addressFallback.ifBlank { null } },
            coordinates = stationJson.optString("coordinates").ifBlank { null },
            hasPower = hasPower,
            settings = parseStationSettings(stationJson.optJSONArray("settings"))
        )
    }

    private data class LocationParts(
        val suburb: String,
        val state: String,
        val country: String
    )

    // The API formats addresses as "Suburb State, Country" (see Reports.GetAllStations / ParseAddress),
    // so this must split the same way or every save from the app moves the state into the suburb.
    // Multi-word states can't round-trip until the API returns suburb/state/country separately.
    private fun parseLocationParts(address: String?): LocationParts {
        if (address.isNullOrBlank()) {
            return LocationParts("", "", "")
        }

        val commaParts = address.split(',', limit = 2).map { it.trim() }
        val country = commaParts.getOrNull(1).orEmpty()
        val words = commaParts[0].split(' ').filter { it.isNotBlank() }

        return when {
            words.size >= 2 -> LocationParts(
                suburb = words.dropLast(1).joinToString(" "),
                state = words.last(),
                country = country
            )
            else -> LocationParts(
                suburb = words.firstOrNull().orEmpty(),
                state = "",
                country = country
            )
        }
    }

    private fun JSONObject.optText(name: String): String? {
        // optString returns "null" for JSON null and "" for missing values; treat both as absent.
        if (isNull(name)) return null
        return optString(name).takeIf { it.isNotBlank() && it != "null" }
    }

    // optDouble turns JSON null into NaN; keep "no reading" as null instead.
    private fun JSONObject.optDoubleOrNull(name: String): Double? {
        if (!has(name) || isNull(name)) return null
        return optDouble(name).takeIf { !it.isNaN() }
    }

    // Chart times are station-local with no offset, e.g. "2026-09-28T00:00:00".
    private fun parseChartTime(value: String?): java.time.LocalDateTime? {
        if (value.isNullOrBlank()) return null
        return try {
            java.time.LocalDateTime.parse(value.take(19))
        } catch (_: java.time.format.DateTimeParseException) {
            null
        }
    }

    private class HttpStatusException(val code: Int) : java.io.IOException("HTTP $code")

    private fun readJsonResponse(conn: HttpURLConnection): JSONObject {
        val code = conn.responseCode
        if (code !in 200..299) {
            throw HttpStatusException(code)
        }
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        return JSONObject(body)
    }

    private fun friendlyError(e: Exception): String = when (e) {
        is java.net.UnknownHostException -> "No internet connection."
        is SocketTimeoutException -> "The server took too long to respond. Please try again."
        is java.net.ConnectException -> "Unable to connect to the server. Please try again."
        is HttpStatusException -> "The server returned an error (HTTP ${e.code}). Please try again later."
        is org.json.JSONException -> "The server sent an unexpected response."
        else -> "Unable to load data. Please try again."
    }

    private fun encodePathSegment(value: String): String =
        java.net.URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun parseJsonObject(raw: String): JSONObject? {
        if (raw.isBlank()) return null
        return try {
            JSONObject(raw)
        } catch (_: Exception) {
            null
        }
    }
}
