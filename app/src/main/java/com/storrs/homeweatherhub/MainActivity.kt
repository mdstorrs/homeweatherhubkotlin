package com.storrs.homeweatherhub

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.storrs.homeweatherhub.live.LiveWeatherUpdater
import com.storrs.homeweatherhub.ui.theme.HomeWeatherHubTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val viewModel: WeatherStationViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Background refresh for the home screen widget and live wallpaper (every 15 minutes; kept if already set).
        LiveWeatherUpdater.schedule(this)
        setContent {
            val uiState by viewModel.uiState.collectAsState()
            HomeWeatherHubTheme(themeMode = uiState.themeMode) {
                MainScaffold(
                    uiState = uiState,
                    viewModel = viewModel,
                    onStationSelected = viewModel::selectStation,
                    onOpenSettings = viewModel::openSettings,
                    onOpenStationSettings = viewModel::openStationSettings,
                    onSettingsDismiss = viewModel::closeSettings,
                    onSettingsSave = viewModel::applySettings,
                    onStationSettingsDismiss = viewModel::closeStationSettings,
                    onStationSettingsSave = viewModel::saveStationSettings,
                    onOpenStationList = viewModel::openStationList,
                    onCloseStationList = viewModel::closeStationList,
                    onTabSelected = viewModel::selectTab,
                    onExit = { finish() }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Coming back after a while (e.g. hours in the background) should not show old readings.
        viewModel.refreshIfStale()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScaffold(
    uiState: WeatherStationUiState,
    viewModel: WeatherStationViewModel,
    onStationSelected: (WeatherStation) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenStationSettings: () -> Unit,
    onSettingsDismiss: () -> Unit,
    onSettingsSave: (ThemeMode, Int) -> Unit,
    onStationSettingsDismiss: () -> Unit,
    onStationSettingsSave: (String, String, String, String, Boolean, List<StationSetting>) -> Unit,
    onOpenStationList: () -> Unit,
    onCloseStationList: () -> Unit,
    onTabSelected: (WeatherTab) -> Unit,
    onExit: () -> Unit
) {
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val stationListUiState by viewModel.stationListUiState.collectAsState()
    var isAboutOpen by remember { mutableStateOf(false) }
    val canCloseStationList = uiState.isStationListOpen && uiState.selectedStation != null

    // Back closes whatever is on top instead of exiting the app.
    BackHandler(
        enabled = drawerState.isOpen || uiState.isSettingsOpen || uiState.isStationSettingsOpen || canCloseStationList
    ) {
        when {
            uiState.isStationSettingsOpen -> if (!uiState.stationSettingsSaving) onStationSettingsDismiss()
            uiState.isSettingsOpen -> onSettingsDismiss()
            drawerState.isOpen -> scope.launch { drawerState.close() }
            canCloseStationList -> onCloseStationList()
        }
    }

    if (isAboutOpen) {
        AboutDialog(onDismiss = { isAboutOpen = false })
    }
    Box(modifier = Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            ModalNavigationDrawer(
                drawerState = drawerState,
                gesturesEnabled = false,
                drawerContent = {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        ModalDrawerSheet {
                            TextButton(onClick = { scope.launch { drawerState.close() }; onOpenSettings() }) {
                                Text("Settings")
                            }
                            TextButton(
                                enabled = !uiState.isStationListOpen && uiState.selectedStation != null,
                                onClick = { scope.launch { drawerState.close() }; onOpenStationSettings() }
                            ) {
                                Text("Station Settings")
                            }
                            TextButton(onClick = { scope.launch { drawerState.close() }; isAboutOpen = true }) {
                                Text("About")
                            }
                            TextButton(onClick = { scope.launch { drawerState.close() }; onExit() }) {
                                Text("Exit")
                            }
                        }
                    }
                }
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Scaffold(
                        topBar = {
                            TopAppBar(
                                title = {
                                    val titleText = if (uiState.selectedStation == null || uiState.isStationListOpen) {
                                        "Search"
                                    } else {
                                        uiState.selectedStation.name
                                    }
                                    Text(titleText)
                                },
                                navigationIcon = {
                                    if (canCloseStationList) {
                                        IconButton(onClick = onCloseStationList) {
                                            Icon(Icons.Filled.Close, contentDescription = "Close search")
                                        }
                                    } else {
                                        IconButton(onClick = onOpenStationList) {
                                            Icon(Icons.Filled.Search, contentDescription = "Select Station")
                                        }
                                    }
                                },
                                actions = {
                                    IconButton(onClick = { scope.launch { drawerState.open() } }) {
                                        Icon(Icons.Filled.Menu, contentDescription = "Menu")
                                    }
                                }
                            )
                        },
                        content = { padding ->
                            if (uiState.selectedStation == null || uiState.isStationListOpen) {
                                StationSelectionScreen(
                                    onStationSelected = onStationSelected,
                                    stationListUiState = stationListUiState,
                                    onSearch = viewModel::searchStations,
                                    onNextPage = viewModel::nextPage,
                                    onPrevPage = viewModel::prevPage,
                                    modifier = Modifier.padding(padding)
                                )
                            } else {
                                val visibleTabs = WeatherTab.entries
                                val selectedTabIndex = visibleTabs.indexOf(uiState.selectedTab).coerceAtLeast(0)

                                Column(modifier = Modifier.padding(padding)) {
                                    TabRow(selectedTabIndex = selectedTabIndex) {
                                        visibleTabs.forEach { tab ->
                                            Tab(
                                                selected = uiState.selectedTab == tab,
                                                onClick = { onTabSelected(tab) },
                                                text = {
                                                    Text(
                                                        when (tab) {
                                                            WeatherTab.CURRENT -> "Current"
                                                            WeatherTab.HISTORY -> "History"
                                                            WeatherTab.CHARTS -> "Charts"
                                                        }
                                                    )
                                                }
                                            )
                                        }
                                    }
                                    when (uiState.selectedTab) {
                                        WeatherTab.CURRENT -> CurrentWeatherScreen(
                                            station = uiState.selectedStation,
                                            weather = uiState.currentWeather,
                                            isLoading = uiState.currentWeatherLoading,
                                            error = uiState.currentWeatherError,
                                            onRefresh = viewModel::refreshCurrentWeather
                                        )
                                        WeatherTab.HISTORY -> HistoryScreen(
                                            report = uiState.historyReport,
                                            isLoading = uiState.historyLoading,
                                            error = uiState.historyError,
                                            dateRangeLabel = uiState.historyDateRangeLabel,
                                            period = uiState.historyPeriod,
                                            nextEnabled = uiState.historyNextEnabled,
                                            onPrev = viewModel::historyPrev,
                                            onNext = viewModel::historyNext,
                                            onPeriodChange = viewModel::setHistoryPeriod,
                                            onRefresh = viewModel::refreshHistory
                                        )
                                        WeatherTab.CHARTS -> ChartsScreen(
                                            chartReport = uiState.chartReport,
                                            isLoading = uiState.chartLoading,
                                            error = uiState.chartError,
                                            dateRangeLabel = uiState.chartDateRangeLabel,
                                            period = uiState.chartPeriod,
                                            nextEnabled = uiState.chartNextEnabled,
                                            compareYears = uiState.chartCompareYears,
                                            compareChartReports = uiState.compareChartReports,
                                            onPrev = viewModel::chartPrev,
                                            onNext = viewModel::chartNext,
                                            onPeriodChange = viewModel::setChartPeriod,
                                            onCompareYearsChange = viewModel::setChartCompareYears,
                                            onRefresh = viewModel::refreshCharts
                                        )
                                    }
                                }
                            }
                        }
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = uiState.isSettingsOpen,
            enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
            exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut()
        ) {
            SettingsDialog(
                currentTheme = uiState.themeMode,
                currentMeasurement = uiState.measurementSystem,
                onDismiss = onSettingsDismiss,
                onSave = onSettingsSave
            )
        }

        AnimatedVisibility(
            visible = uiState.isStationSettingsOpen && uiState.selectedStation != null,
            enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
            exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut()
        ) {
            uiState.selectedStation?.let { station ->
                StationSettingsDialog(
                    station = station,
                    isSaving = uiState.stationSettingsSaving,
                    error = uiState.stationSettingsError,
                    onDismiss = onStationSettingsDismiss,
                    onSave = onStationSettingsSave
                )
            }
        }
    }
}