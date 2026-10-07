package com.storrs.homeweatherhub

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StationSettingsDialog(
    station: WeatherStation,
    isSaving: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSave: (stationId: String, name: String, address: String, coordinates: String, hasPower: Boolean, settings: List<StationSetting>) -> Unit
) {
    var stationId by remember(station.id) { mutableStateOf(station.id) }
    var stationName by remember(station.name) { mutableStateOf(station.name) }
    var stationAddress by remember(station.address) { mutableStateOf(station.address.orEmpty()) }
    var stationCoordinates by remember(station.coordinates) { mutableStateOf(station.coordinates.orEmpty()) }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    TextButton(
                        onClick = onDismiss,
                        enabled = !isSaving,
                        modifier = Modifier.padding(start = 8.dp)
                    ) {
                        Text("Close")
                    }
                },
                actions = {
                    TextButton(
                        enabled = !isSaving && stationName.isNotBlank(),
                        modifier = Modifier.padding(end = 8.dp),
                        onClick = {
                            // Power now lives in the separate Home Power Hub app; send the saved
                            // power flag and settings back unchanged so they aren't wiped on the server.
                            onSave(
                                stationId.trim(),
                                stationName.trim(),
                                stationAddress.trim(),
                                stationCoordinates.trim(),
                                station.hasPower,
                                station.settings
                            )
                        }
                    ) {
                        Text(if (isSaving) "Saving..." else "Done")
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
                text = "Station Settings",
                style = MaterialTheme.typography.headlineSmall
            )
            Spacer(modifier = Modifier.height(16.dp))
            OutlinedTextField(
                value = stationId,
                onValueChange = {},
                label = { Text("Station ID") },
                enabled = false,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = stationName,
                onValueChange = { stationName = it },
                label = { Text("Station Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = stationAddress,
                onValueChange = { stationAddress = it },
                label = { Text("Address") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = stationCoordinates,
                onValueChange = { stationCoordinates = it },
                label = { Text("Coordinates") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            if (!error.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(text = error, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}


