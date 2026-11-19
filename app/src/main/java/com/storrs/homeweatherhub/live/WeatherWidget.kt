package com.storrs.homeweatherhub.live

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.storrs.homeweatherhub.MainActivity

// Home screen widget: current conditions for the app's selected station.
// Small: temperature only. Wider/taller: adds humidity, wind and today's rain.
class WeatherWidget : GlanceAppWidget() {

    // Lay out for the widget's actual size (a fixed set of sizes picked the small layout for a wide, short widget).
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snapshot = LiveWeatherStore.load(context)
        provideContent {
            GlanceTheme {
                WidgetContent(snapshot)
            }
        }
    }
}

@Composable
private fun WidgetContent(snapshot: LiveWeatherSnapshot?) {
    val size = LocalSize.current
    val wide = size.width >= 200.dp            // e.g. a full-width, one-row-high widget
    val roomForDetails = size.height >= 130.dp
    val tall = size.height >= 180.dp

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(GlanceTheme.colors.widgetBackground)
            .cornerRadius(24.dp)
            .padding(start = 18.dp, end = 14.dp, top = 8.dp, bottom = 8.dp)
            .clickable(actionStartActivity<MainActivity>()),
        verticalAlignment = Alignment.Top
    ) {
        if (snapshot == null) {
            Text(
                text = "Open Home Weather Hub and choose a station",
                style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 13.sp)
            )
            return@Column
        }

        val offline = snapshot.isOffline()

        // Station name with a refresh button on the right.
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = snapshot.stationName,
                maxLines = 1,
                style = TextStyle(color = GlanceTheme.colors.primary, fontSize = 13.sp, fontWeight = FontWeight.Medium),
                modifier = GlanceModifier.defaultWeight()
            )
            Text(
                text = "↻",
                style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 16.sp),
                modifier = GlanceModifier.padding(start = 6.dp).clickable(actionRunCallback<RefreshWeatherAction>())
            )
        }

        // Outside and inside temperatures at the same size: side by side on a wide widget (whatever its
        // height), stacked on a narrow one.
        val hasInside = snapshot.insideTemperature.isNotBlank()
        if (wide) {
            val tempSize = when {
                tall -> 50.sp
                roomForDetails -> 42.sp
                else -> 34.sp // one row high
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TemperatureLine("Out", snapshot.temperature, snapshot.unit, tempSize)
                if (hasInside) {
                    Spacer(GlanceModifier.width(28.dp))
                    TemperatureLine("In", snapshot.insideTemperature, snapshot.unit, tempSize)
                }
            }
            if (roomForDetails) Detail("Humidity", "${snapshot.humidity}   Rain ${snapshot.rainToday}")
            if (tall) Detail("Wind", "${snapshot.windDirection} ${snapshot.windSpeed}".trim())
        } else {
            val tempSize = if (tall) 32.sp else 26.sp
            TemperatureLine("Out", snapshot.temperature, snapshot.unit, tempSize)
            if (hasInside) TemperatureLine("In", snapshot.insideTemperature, snapshot.unit, tempSize)
            if (tall) {
                Detail("Humidity", snapshot.humidity)
                Detail("Rain", snapshot.rainToday)
            }
        }

        Text(
            text = snapshot.error?.let { "Couldn't update. ${snapshot.ageText()}" } ?: snapshot.ageText(),
            maxLines = 1,
            style = TextStyle(
                color = if (offline || snapshot.error != null) GlanceTheme.colors.error else GlanceTheme.colors.onSurfaceVariant,
                fontSize = 11.sp
            )
        )
    }
}

// A temperature with a short label after it ("24.1°C  Out").
@Composable
private fun TemperatureLine(label: String, value: String, unit: String, size: TextUnit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text = "$value°$unit", style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = size))
        Text(
            text = label,
            style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 11.sp),
            modifier = GlanceModifier.padding(start = 6.dp)
        )
    }
}

@Composable
private fun Detail(label: String, value: String) {
    Text(
        text = "$label  $value",
        maxLines = 1,
        style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp)
    )
}

// The ↻ button: fetch now instead of waiting for the next 15-minute refresh.
class RefreshWeatherAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        LiveWeatherUpdater.refresh(context)
    }
}

class WeatherWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = WeatherWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        LiveWeatherUpdater.schedule(context) // first widget added: make sure background refresh is running
    }
}
