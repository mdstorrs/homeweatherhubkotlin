package com.storrs.homeweatherhub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.pullrefresh.PullRefreshIndicator
import androidx.compose.material.pullrefresh.pullRefresh
import androidx.compose.material.pullrefresh.rememberPullRefreshState
import androidx.compose.material.ExperimentalMaterialApi
import java.time.Duration
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

@OptIn(ExperimentalMaterialApi::class)
@Composable
fun CurrentWeatherScreen(
    station: WeatherStation,
    weather: CurrentWeather?,
    isLoading: Boolean,
    error: String?,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val canSwipeRefresh = weather != null
    val valueColor = MaterialTheme.colorScheme.onSurfaceVariant
    val headerColor = MaterialTheme.colorScheme.tertiary
    val refreshState = rememberPullRefreshState(
        refreshing = isLoading && canSwipeRefresh,
        onRefresh = onRefresh
    )
    Box(modifier = modifier.fillMaxSize().pullRefresh(refreshState, enabled = canSwipeRefresh)) {
        Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {

            when {
                weather == null && isLoading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                weather == null -> {
                    // Pull-to-refresh needs content to pull, so offer an explicit retry here.
                    MessageWithRetry(
                        message = error ?: "No current weather data available.",
                        isError = error != null,
                        onRetry = onRefresh
                    )
                }
                else -> {
                    val tempSuffix = if (weather.measurementSymbol.isNotBlank()) " ${weather.measurementSymbol}" else ""
                    val formattedLastUpdated = formatLocalDateTime(weather.lastUpdated)
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        if (error != null) {
                            // A refresh failed: keep showing the last good reading with the error above it.
                            item {
                                Text(
                                    text = error,
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                                )
                            }
                        }
                        item {
                            CurrentConditionsCard(
                                tempOutside = weather.tempOutside,
                                humidityOutside = weather.humidityOutside,
                                lastUpdated = formattedLastUpdated,
                                offlineWarning = stationOfflineWarning(weather),
                                measurementSymbol = weather.measurementSymbol,
                                valueColor = valueColor,
                                headerColor = headerColor
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                        }

                        val sections = listOf(
                            WeatherSection(
                                title = "RAIN",
                                rows = listOf(
                                    "RATE" to weather.rainRate,
                                    "ACCUM." to weather.rainAccumulation
                                )
                            ),
                            WeatherSection(
                                title = "WIND",
                                rows = listOf(
                                    "DIRECTION" to weather.windDirection,
                                    "SPEED" to weather.windSpeed,
                                    "GUSTS" to weather.windGust
                                )
                            ),
                            WeatherSection(
                                title = "INSIDE",
                                rows = listOf(
                                    "TEMP" to "${weather.tempInside}$tempSuffix",
                                    "HUMIDITY" to weather.humidityInside
                                )
                            ),
                            WeatherSection(
                                title = "MISC",
                                rows = listOf(
                                    "PRESSURE" to weather.pressure,
                                    "UV INDEX" to weather.uvIndex.toString()
                                )
                            )
                        )

                        items(sections) { section ->
                            SectionCard(section = section, valueColor = valueColor, headerColor = headerColor)
                            Spacer(modifier = Modifier.height(12.dp))
                        }
                    }
                }
            }
        }
        PullRefreshIndicator(
            refreshing = isLoading && canSwipeRefresh,
            state = refreshState,
            modifier = Modifier.align(Alignment.TopCenter)
        )
    }
}

private data class WeatherSection(
    val title: String,
    val rows: List<Pair<String, String>>
)

@Composable
private fun CurrentConditionsCard(
    tempOutside: String,
    humidityOutside: String,
    lastUpdated: String,
    offlineWarning: String?,
    measurementSymbol: String,
    valueColor: Color,
    headerColor: Color
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = 16.dp)) {
            Text(
                text = "Current Conditions",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = headerColor,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center
            )
            Text(
                text = lastUpdated,
                style = MaterialTheme.typography.labelSmall,
                color = valueColor,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                textAlign = TextAlign.Center
            )
            if (offlineWarning != null) {
                Text(
                    text = offlineWarning,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    textAlign = TextAlign.Center
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.Bottom
            ) {
                Text(
                    text = tempOutside,
                    style = MaterialTheme.typography.displayMedium,
                    color = valueColor
                )
                Text(
                    text = "°",
                    style = MaterialTheme.typography.displaySmall,
                    color = valueColor,
                    modifier = Modifier.padding(start = 2.dp)
                )
                Text(
                    text = measurementSymbol,
                    style = MaterialTheme.typography.titleMedium,
                    color = valueColor,
                    modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "Humidity ",
                    style = MaterialTheme.typography.bodyMedium,
                    color = valueColor
                )
                Text(
                    text = humidityOutside,
                    style = MaterialTheme.typography.bodyMedium,
                    color = valueColor
                )
            }
        }
    }
}

@Composable
private fun SectionCard(section: WeatherSection, valueColor: Color, headerColor: Color) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
            Text(
                text = section.title,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp
                ),
                color = headerColor,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(6.dp))
            section.rows.forEachIndexed { index, pair ->
                KeyValueRow(label = pair.first, value = pair.second, valueColor = valueColor)
            }
        }
    }
}

@Composable
private fun KeyValueRow(label: String, value: String, valueColor: Color) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium, color = valueColor)
        Text(text = value.ifBlank { "–" }, style = MaterialTheme.typography.bodyMedium, color = valueColor)
    }
}

@Composable
private fun MessageWithRetry(message: String, isError: Boolean, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = message,
            color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(12.dp))
        Button(onClick = onRetry) {
            Text("Retry")
        }
    }
}

// Stations can go offline for hours or days. Both times come from the server's clock,
// so comparing them avoids any phone/server time zone difference.
private val OfflineThreshold: Duration = Duration.ofMinutes(10)

private fun stationOfflineWarning(weather: CurrentWeather): String? {
    val serverTime = parseLocalDateTime(weather.serverTime) ?: return null
    val lastUpdated = parseLocalDateTime(weather.lastUpdated) ?: return null
    val gap = Duration.between(lastUpdated, serverTime)
    if (gap < OfflineThreshold) return null

    val days = gap.toDays()
    val hours = gap.toHours() % 24
    val minutes = gap.toMinutes() % 60
    val age = when {
        days > 0 -> "${days}d ${hours}h"
        hours > 0 -> "${hours}h ${minutes}m"
        else -> "${minutes}m"
    }
    return "Station offline – no data for $age"
}

private fun parseLocalDateTime(raw: String): LocalDateTime? =
    if (raw.isBlank()) null else runCatching { LocalDateTime.parse(raw) }.getOrNull()

private fun formatLocalDateTime(raw: String): String {
    val parsed = parseLocalDateTime(raw) ?: return raw
    val formatter = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM)
        .withLocale(Locale.getDefault())
    return parsed.format(formatter)
}
