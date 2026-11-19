package com.storrs.homeweatherhub

import android.app.WallpaperManager
import android.appwidget.AppWidgetManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.storrs.homeweatherhub.live.WeatherWallpaperService
import com.storrs.homeweatherhub.live.WeatherWidgetReceiver

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsDialog(
    currentTheme: ThemeMode,
    currentMeasurement: Int,
    onDismiss: () -> Unit,
    onSave: (ThemeMode, Int) -> Unit
) {
    var selectedTheme by remember(currentTheme) { mutableStateOf(currentTheme) }
    var selectedMeasurement by remember(currentMeasurement) { mutableStateOf(currentMeasurement) }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.padding(start = 8.dp)
                    ) {
                        Text("Close")
                    }
                },
                actions = {
                    TextButton(
                        onClick = { onSave(selectedTheme, selectedMeasurement) },
                        modifier = Modifier.padding(end = 8.dp)
                    ) {
                        Text("Done")
                    }
                }
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineSmall
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "Appearance",
                style = MaterialTheme.typography.titleMedium
            )
            ThemeMode.values().forEach { mode ->
                val label = when (mode) {
                    ThemeMode.SYSTEM -> "Use System"
                    ThemeMode.LIGHT -> "Light"
                    ThemeMode.DARK -> "Dark"
                }
                SettingOptionRow(
                    text = label,
                    selected = selectedTheme == mode,
                    onClick = { selectedTheme = mode }
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "Units",
                style = MaterialTheme.typography.titleMedium
            )
            listOf(1 to "Metric", 0 to "Freedom Units").forEach { (value, label) ->
                SettingOptionRow(
                    text = label,
                    selected = selectedMeasurement == value,
                    onClick = { selectedMeasurement = value }
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            HomeScreenSection()
        }
    }
}

// Shortcuts to put the selected station's current conditions on the home screen.
@Composable
private fun HomeScreenSection() {
    val context = LocalContext.current
    var message by remember { mutableStateOf<String?>(null) }

    Text(
        text = "Home screen",
        style = MaterialTheme.typography.titleMedium
    )
    Text(
        text = "Show your selected station's current conditions on your home screen.",
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(bottom = 8.dp)
    )
    OutlinedButton(onClick = {
        // Asks the launcher to place the widget (the Pixel launcher shows an "Add to home screen" prompt).
        val manager = AppWidgetManager.getInstance(context)
        val provider = ComponentName(context, WeatherWidgetReceiver::class.java)
        message = if (manager.isRequestPinAppWidgetSupported && manager.requestPinAppWidget(provider, null, null)) {
            null
        } else {
            "Long-press your home screen, choose Widgets, and find Home Weather Hub."
        }
    }) {
        Text("Add weather widget")
    }
    OutlinedButton(onClick = {
        // Opens the wallpaper preview with a "Set wallpaper" button.
        val preview = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(
            WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
            ComponentName(context, WeatherWallpaperService::class.java)
        )
        message = try {
            context.startActivity(preview)
            null
        } catch (_: ActivityNotFoundException) {
            try {
                context.startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
                "Choose Home Weather Hub from the list of live wallpapers."
            } catch (_: ActivityNotFoundException) {
                "This phone doesn't support live wallpapers."
            }
        }
    }) {
        Text("Use as live wallpaper")
    }
    message?.let {
        Text(text = it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun SettingOptionRow(
    text: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(
            text = text,
            modifier = Modifier.padding(start = 8.dp)
        )
    }
}
