package com.storrs.homeweatherhub

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.storrs.homeweatherhub.live.LiveWeatherUpdater
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Period
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.TemporalAdjusters
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

// Placeholder data classes
data class WeatherStation(
    val id: String,
    val name: String,
    val address: String? = null,
    val coordinates: String? = null,
    val hasPower: Boolean = false,
    val settings: List<StationSetting> = emptyList()
)
data class StationSetting(
    val key: String,
    val value: String
)
data class CurrentWeather(
    val serverTime: String,
    val lastUpdated: String,
    val tempOutside: String,
    val tempInside: String,
    val humidityOutside: String,
    val humidityInside: String,
    val pressure: String,
    val uvIndex: Int,
    val rainRate: String,
    val rainAccumulation: String,
    val windDirAngle: Int,
    val windDirection: String,
    val windSpeed: String,
    val windGust: String,
    val tempFeel: String,
    val wsid: Int,
    val wsName: String,
    val type: Int,
    val measurement: Int,
    val measurementSymbol: String
)
enum class WeatherTab { CURRENT, HISTORY, CHARTS }
enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class WeatherStationUiState(
    val selectedStation: WeatherStation? = null,
    val isStationListOpen: Boolean = false,
    val currentWeather: CurrentWeather? = null,
    val currentWeatherLoading: Boolean = false,
    val currentWeatherError: String? = null,
    val historyReport: HistoryReport? = null,
    val historyLoading: Boolean = false,
    val historyError: String? = null,
    val historyPeriod: HistoryPeriod = HistoryPeriod.DAY,
    val historyStartDate: LocalDate = LocalDate.now(),
    val historyDateRangeLabel: String = "",
    val historyNextEnabled: Boolean = false,
    // The Charts tab keeps its own period and date, separate from History.
    val chartPeriod: HistoryPeriod = HistoryPeriod.DAY,
    val chartStartDate: LocalDate = LocalDate.now(),
    val chartDateRangeLabel: String = "",
    val chartNextEnabled: Boolean = false,
    val chartReport: ChartReport? = null,
    val chartLoading: Boolean = false,
    val chartError: String? = null,
    // How many previous years to draw alongside this one, and their reports keyed by years back.
    val chartCompareYears: Int = 0,
    val compareChartReports: Map<Int, ChartReport> = emptyMap(),
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val selectedTab: WeatherTab = WeatherTab.CURRENT,
    val measurementSystem: Int = 1,
    val isSettingsOpen: Boolean = false,
    val isStationSettingsOpen: Boolean = false,
    val stationSettingsSaving: Boolean = false,
    val stationSettingsError: String? = null
)

data class StationListUiState(
    val stations: List<WeatherStation> = emptyList(),
    val page: Int = 1,
    val totalPages: Int = 1,
    val filter: String = "",
    val isLoading: Boolean = false,
    val error: String? = null
)

data class HistoryReport(
    val startDate: String,
    val endDate: String,
    val outsideTemperatureMin: String,
    val outsideTemperatureMax: String,
    val insideTemperatureMin: String,
    val insideTemperatureMax: String,
    val totalRain: String,
    val rainRateMax: String,
    val windSpeedMax: String,
    val windGustMax: String,
    val windDirectionAngleAvg: Int,
    val windDirectionAvg: String,
    val outsideHumidityMax: String,
    val outsideHumidityMin: String,
    val insideHumidityMax: String,
    val insideHumidityMin: String,
    val pressureMin: String,
    val pressureMax: String,
    val uvIndexMax: Int,
    val wsid: Int,
    val wsName: String,
    val type: Int,
    val measurement: Int,
    val measurementSymbol: String
)

data class ChartUnits(
    val temperature: String,
    val rain: String,
    val rainRate: String,
    val wind: String,
    val pressure: String
)

// One bucket from the /Chart API: an hour (Day, Week), a day (Month, Year) or a month (All).
// Null values mean the station had no valid readings for that field in the bucket.
data class ChartPoint(
    val time: LocalDateTime,
    val isSummary: Boolean,
    val tempOutMin: Double?,
    val tempOutMax: Double?,
    val tempOutAvg: Double?,
    val tempInAvg: Double?,
    val humidityOutAvg: Double?,
    val pressureAvg: Double?,
    val rain: Double?,
    val rainRateMax: Double?,
    val windSpeedAvg: Double?,
    val windGustMax: Double?,
    val windDirectionAvg: Double?,
    val uvMax: Double?
)

data class ChartReport(
    val granularity: String,
    val units: ChartUnits,
    val startDate: LocalDateTime,
    val endDate: LocalDateTime,
    val points: List<ChartPoint>
)

enum class HistoryPeriod(val apiValue: Int, val label: String, val step: Period) {
    DAY(1, "Day", Period.ofDays(1)),
    WEEK(2, "Week", Period.ofWeeks(1)),
    MONTH(3, "Month", Period.ofMonths(1)),
    YEAR(4, "Year", Period.ofYears(1)),
    ALL(5, "All", Period.ZERO)
}

class WeatherStationViewModel(application: Application) : AndroidViewModel(application) {
    private val labelDateFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT)
    private var stationDetailsLoading = false

    // Only the latest request of each kind may update the UI; starting a new one cancels the old one
    // so a slow response can't overwrite newer data.
    private var currentWeatherJob: Job? = null
    private var historyJob: Job? = null
    private var chartJob: Job? = null
    private val compareChartJobs = mutableListOf<Job>()
    private var stationsJob: Job? = null
    private var searchJob: Job? = null
    private var lastCurrentWeatherLoadMillis = 0L

    private val _uiState = MutableStateFlow(WeatherStationUiState())
    val uiState: StateFlow<WeatherStationUiState> = _uiState.asStateFlow()

    private val _stationListUiState = MutableStateFlow(StationListUiState())
    val stationListUiState: StateFlow<StationListUiState> = _stationListUiState.asStateFlow()

    init {
        restoreSelectedStation()
    }

    private fun restoreSelectedStation() {
        viewModelScope.launch {
            val context = getApplication<Application>().applicationContext
            val appSettings = DataStoreManager.loadAppSettings(context)
            _uiState.value = _uiState.value.copy(
                themeMode = appSettings.themeMode,
                measurementSystem = appSettings.measurementSystem,
                chartCompareYears = appSettings.chartCompareYears
            )

            val savedStation = DataStoreManager.loadSelectedStation(context)
            if (savedStation == null) {
                _uiState.value = _uiState.value.copy(isStationListOpen = true)
                loadStationsPage()
                return@launch
            }

            _uiState.value = _uiState.value.copy(
                selectedStation = savedStation,
                isStationListOpen = false
            )
            loadCurrentWeather(savedStation)
            loadHistory(savedStation, _uiState.value.historyPeriod, _uiState.value.historyStartDate)
        }
    }

    fun selectStation(station: WeatherStation) {
        // Clear the previous station's data so it is never shown under the new station's name.
        _uiState.value = _uiState.value.copy(
            selectedStation = station,
            isStationListOpen = false,
            currentWeather = null,
            currentWeatherError = null,
            historyReport = null,
            historyError = null,
            chartReport = null,
            chartError = null,
            compareChartReports = emptyMap()
        )
        viewModelScope.launch {
            val context = getApplication<Application>().applicationContext
            DataStoreManager.saveSelectedStation(context, station)
        }
        loadCurrentWeather(station)
        loadHistory(station, _uiState.value.historyPeriod, _uiState.value.historyStartDate)
        if (_uiState.value.selectedTab == WeatherTab.CHARTS) {
            loadCharts(station, _uiState.value.chartPeriod, _uiState.value.chartStartDate)
        }
    }

    fun openStationList() {
        _uiState.value = _uiState.value.copy(isStationListOpen = true)
        val state = _stationListUiState.value
        if (state.stations.isEmpty() && !state.isLoading) {
            loadStationsPage(page = state.page, filter = state.filter)
        }
    }

    // Only possible when a station is already selected; otherwise there is nothing to go back to.
    fun closeStationList() {
        if (_uiState.value.selectedStation == null) return
        searchJob?.cancel()
        _uiState.value = _uiState.value.copy(isStationListOpen = false)
    }

    // Called when the app returns to the foreground: refresh current conditions if they are old.
    fun refreshIfStale() {
        val station = _uiState.value.selectedStation ?: return
        if (_uiState.value.isStationListOpen || _uiState.value.currentWeatherLoading) return
        val ageMillis = System.currentTimeMillis() - lastCurrentWeatherLoadMillis
        if (ageMillis >= STALE_AFTER_MILLIS) {
            loadCurrentWeather(station)
        }
    }

    fun openSettings() {
        _uiState.value = _uiState.value.copy(isSettingsOpen = true)
    }

    fun closeSettings() {
        _uiState.value = _uiState.value.copy(isSettingsOpen = false)
    }

    fun openStationSettings() {
        val station = _uiState.value.selectedStation ?: return
        _uiState.value = _uiState.value.copy(
            selectedStation = station,
            isStationSettingsOpen = true,
            stationSettingsError = null
        )
        refreshSelectedStationDetails(showErrorInSettingsDialog = true)
    }

    fun closeStationSettings() {
        _uiState.value = _uiState.value.copy(
            isStationSettingsOpen = false,
            stationSettingsSaving = false,
            stationSettingsError = null
        )
    }

    fun applySettings(themeMode: ThemeMode, measurementSystem: Int) {
        val measurementChanged = measurementSystem != _uiState.value.measurementSystem
        _uiState.value = _uiState.value.copy(
            themeMode = themeMode,
            measurementSystem = measurementSystem,
            isSettingsOpen = false
        )
        viewModelScope.launch {
            val context = getApplication<Application>().applicationContext
            DataStoreManager.saveAppSettings(
                context,
                DataStoreManager.AppSettings(themeMode = themeMode, measurementSystem = measurementSystem)
            )
        }

        // Only the units affect the data; a theme change needs no reload.
        if (!measurementChanged) return
        val station = _uiState.value.selectedStation ?: return
        loadCurrentWeather(station)
        loadHistory(station, _uiState.value.historyPeriod, _uiState.value.historyStartDate)
        if (_uiState.value.selectedTab == WeatherTab.CHARTS) {
            loadCharts(station, _uiState.value.chartPeriod, _uiState.value.chartStartDate)
        } else {
            // Charts load when their tab is opened; drop the old units so they reload then.
            _uiState.value = _uiState.value.copy(chartReport = null, chartError = null, compareChartReports = emptyMap())
        }
    }

    fun selectTab(tab: WeatherTab) {
        val station = _uiState.value.selectedStation

        _uiState.value = _uiState.value.copy(selectedTab = tab)

        when (tab) {
            WeatherTab.CURRENT -> {
                if (station != null && _uiState.value.currentWeather == null && !_uiState.value.currentWeatherLoading) {
                    loadCurrentWeather(station)
                }
            }
            WeatherTab.HISTORY -> {
                if (station != null && _uiState.value.historyReport == null && !_uiState.value.historyLoading) {
                    loadHistory(station, _uiState.value.historyPeriod, _uiState.value.historyStartDate)
                }
            }
            WeatherTab.CHARTS -> {
                if (station != null && _uiState.value.chartReport == null && !_uiState.value.chartLoading) {
                    loadCharts(station, _uiState.value.chartPeriod, _uiState.value.chartStartDate)
                }
            }
        }
    }

    fun saveStationSettings(
        stationId: String,
        name: String,
        address: String,
        coordinates: String,
        hasPower: Boolean,
        settings: List<StationSetting>
    ) {
        val id = stationId.trim()
        val idInt = id.toIntOrNull()
        if (idInt == null) {
            _uiState.value = _uiState.value.copy(stationSettingsError = "Station id must be a number")
            return
        }

        val normalizedSettings = settings
            .map { StationSetting(key = it.key.trim(), value = it.value.trim()) }
            .filter { it.key.isNotBlank() }

        val updatedStation = WeatherStation(
            id = id,
            name = name.trim(),
            address = address.trim().ifBlank { null },
            coordinates = coordinates.trim().ifBlank { null },
            hasPower = hasPower,
            settings = normalizedSettings
        )

        _uiState.value = _uiState.value.copy(
            stationSettingsSaving = true,
            stationSettingsError = null
        )

        viewModelScope.launch {

            val updateSettingsResult = WeatherStationRepository.updateStationSettings(updatedStation)
            if (!updateSettingsResult.success) {
                _uiState.value = _uiState.value.copy(
                    stationSettingsSaving = false,
                    stationSettingsError = updateSettingsResult.error ?: updateSettingsResult.message ?: "Unable to update station settings"
                )
                return@launch
            }

            val currentState = _uiState.value
            _uiState.value = currentState.copy(
                selectedStation = updatedStation,
                isStationSettingsOpen = false,
                stationSettingsSaving = false,
                stationSettingsError = null
            )

            _stationListUiState.value = _stationListUiState.value.copy(
                stations = _stationListUiState.value.stations.map { existing ->
                    if (existing.id == updatedStation.id) updatedStation else existing
                }
            )

            val context = getApplication<Application>().applicationContext
            DataStoreManager.saveSelectedStation(context, updatedStation)
        }
    }

    fun setHistoryPeriod(period: HistoryPeriod) {
        val today = LocalDate.now()
        val startDate = defaultStartDate(period, today)
        _uiState.value = _uiState.value.copy(
            historyPeriod = period,
            historyStartDate = startDate
        )
        val station = _uiState.value.selectedStation
        if (station != null) {
            loadHistory(station, period, startDate)
        }
    }

    fun historyPrev() {
        val state = _uiState.value
        if (state.historyPeriod == HistoryPeriod.ALL) return
        val newStart = state.historyStartDate.minus(state.historyPeriod.step)
        _uiState.value = state.copy(historyStartDate = newStart)
        val station = state.selectedStation ?: return
        loadHistory(station, state.historyPeriod, newStart)
    }

    fun historyNext() {
        val state = _uiState.value
        if (!state.historyNextEnabled || state.historyPeriod == HistoryPeriod.ALL) return
        val newStart = state.historyStartDate.plus(state.historyPeriod.step)
        _uiState.value = state.copy(historyStartDate = newStart)
        val station = state.selectedStation ?: return
        loadHistory(station, state.historyPeriod, newStart)
    }

    fun refreshCurrentWeather() {
        val station = _uiState.value.selectedStation ?: return
        loadCurrentWeather(station)
    }

    fun refreshHistory() {
        val state = _uiState.value
        val station = state.selectedStation ?: return
        // Same range: keep showing the current report while it refreshes.
        loadHistory(station, state.historyPeriod, state.historyStartDate, keepExisting = true)
    }

    private fun loadCurrentWeather(station: WeatherStation) {
        val stationId = station.id.toIntOrNull()
        if (stationId == null) {
            _uiState.value = _uiState.value.copy(
                currentWeather = null,
                currentWeatherLoading = false,
                currentWeatherError = "Invalid station id"
            )
            return
        }
        val measurement = _uiState.value.measurementSystem
        _uiState.value = _uiState.value.copy(currentWeatherLoading = true, currentWeatherError = null)
        currentWeatherJob?.cancel()
        currentWeatherJob = viewModelScope.launch {
            val result = WeatherStationRepository.fetchCurrentWeather(
                stationId = stationId,
                measurement = measurement
            )
            if (result.success && result.weather != null) {
                lastCurrentWeatherLoadMillis = System.currentTimeMillis()
                _uiState.value = _uiState.value.copy(
                    currentWeather = result.weather,
                    currentWeatherLoading = false,
                    currentWeatherError = null
                )
                // Keep the home screen widget and live wallpaper in step with the app (covers a new
                // station or new units too), without them fetching it again.
                LiveWeatherUpdater.publish(getApplication(), result.weather)
            } else {
                // Keep the last good reading on screen; the error is shown alongside it.
                _uiState.value = _uiState.value.copy(
                    currentWeatherLoading = false,
                    currentWeatherError = result.error ?: result.message ?: "Unable to load current weather"
                )
            }
        }
    }

    fun loadStationsPage(page: Int = 1, filter: String = "") {
        _stationListUiState.value = _stationListUiState.value.copy(isLoading = true, error = null)
        stationsJob?.cancel()
        stationsJob = viewModelScope.launch {
            val result = WeatherStationRepository.fetchStations(page = page, pageSize = 5, filter = if (filter.isBlank()) null else filter)
            if (result.success) {
                _stationListUiState.value = _stationListUiState.value.copy(
                    stations = result.stations,
                    page = page,
                    totalPages = result.totalPages,
                    filter = filter,
                    isLoading = false,
                    error = null
                )
            } else {
                _stationListUiState.value = _stationListUiState.value.copy(
                    isLoading = false,
                    error = result.error ?: result.message ?: "Unable to load stations"
                )
            }
        }
    }

    // Waits for a pause in typing so each keystroke doesn't send a request.
    fun searchStations(filter: String) {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            delay(SEARCH_DEBOUNCE_MILLIS)
            loadStationsPage(page = 1, filter = filter)
        }
    }

    fun nextPage() {
        val state = _stationListUiState.value
        if (state.page < state.totalPages) {
            loadStationsPage(page = state.page + 1, filter = state.filter)
        }
    }

    fun prevPage() {
        val state = _stationListUiState.value
        if (state.page > 1) {
            loadStationsPage(page = state.page - 1, filter = state.filter)
        }
    }

    private fun loadHistory(
        station: WeatherStation,
        period: HistoryPeriod,
        startDate: LocalDate,
        keepExisting: Boolean = false
    ) {
        // Label and NEXT state come from the requested range, so they are correct immediately
        // (tapping NEXT quickly can't move past today while a request is in flight).
        val rangeLabel = buildHistoryRangeLabel(period, startDate)
        val nextEnabled = isNextEnabled(period, startDate)

        val stationId = station.id.toIntOrNull()
        if (stationId == null) {
            _uiState.value = _uiState.value.copy(
                historyReport = null,
                historyLoading = false,
                historyError = "Invalid station id",
                historyDateRangeLabel = rangeLabel,
                historyNextEnabled = nextEnabled
            )
            return
        }
        _uiState.value = _uiState.value.copy(
            historyReport = if (keepExisting) _uiState.value.historyReport else null,
            historyLoading = true,
            historyError = null,
            historyDateRangeLabel = rangeLabel,
            historyNextEnabled = nextEnabled
        )
        val measurement = _uiState.value.measurementSystem
        val startDateParam = startDate.format(DateTimeFormatter.ISO_LOCAL_DATE)
        historyJob?.cancel()
        historyJob = viewModelScope.launch {
            val result = WeatherStationRepository.fetchHistory(
                stationId = stationId,
                period = period.apiValue,
                startDate = startDateParam,
                measurement = measurement
            )
            if (result.success && result.report != null) {
                _uiState.value = _uiState.value.copy(
                    historyReport = result.report,
                    historyLoading = false,
                    historyError = null
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    historyReport = null,
                    historyLoading = false,
                    historyError = result.error ?: result.message ?: "Unable to load history"
                )
            }
        }
    }

    fun setChartPeriod(period: HistoryPeriod) {
        val startDate = defaultStartDate(period, LocalDate.now())
        _uiState.value = _uiState.value.copy(chartPeriod = period, chartStartDate = startDate)
        val station = _uiState.value.selectedStation ?: return
        loadCharts(station, period, startDate)
    }

    fun chartPrev() {
        val state = _uiState.value
        if (state.chartPeriod == HistoryPeriod.ALL) return
        val newStart = state.chartStartDate.minus(state.chartPeriod.step)
        _uiState.value = state.copy(chartStartDate = newStart)
        val station = state.selectedStation ?: return
        loadCharts(station, state.chartPeriod, newStart)
    }

    fun chartNext() {
        val state = _uiState.value
        if (!state.chartNextEnabled || state.chartPeriod == HistoryPeriod.ALL) return
        val newStart = state.chartStartDate.plus(state.chartPeriod.step)
        _uiState.value = state.copy(chartStartDate = newStart)
        val station = state.selectedStation ?: return
        loadCharts(station, state.chartPeriod, newStart)
    }

    fun refreshCharts() {
        val state = _uiState.value
        val station = state.selectedStation ?: return
        loadCharts(station, state.chartPeriod, state.chartStartDate, keepExisting = true)
    }

    fun setChartCompareYears(years: Int) {
        val clamped = years.coerceIn(0, MaxCompareYears)
        _uiState.value = _uiState.value.copy(chartCompareYears = clamped)
        viewModelScope.launch {
            val context = getApplication<Application>().applicationContext
            DataStoreManager.saveChartCompareYears(context, clamped)
        }
        val state = _uiState.value
        val stationId = state.selectedStation?.id?.toIntOrNull() ?: return
        // Keep years already loaded (e.g. going from 2 to 3 only adds one); the reload replaces them.
        loadCompareCharts(stationId, state.chartPeriod, state.chartStartDate, keepExisting = true)
    }

    private fun loadCharts(
        station: WeatherStation,
        period: HistoryPeriod,
        startDate: LocalDate,
        keepExisting: Boolean = false
    ) {
        _uiState.value = _uiState.value.copy(
            chartDateRangeLabel = buildHistoryRangeLabel(period, startDate),
            chartNextEnabled = isNextEnabled(period, startDate)
        )
        val stationId = station.id.toIntOrNull()
        if (stationId == null) {
            _uiState.value = _uiState.value.copy(
                chartReport = null,
                chartLoading = false,
                chartError = "Invalid station id",
                compareChartReports = emptyMap()
            )
            return
        }
        loadChart(stationId, period, startDate, keepExisting)
        loadCompareCharts(stationId, period, startDate, keepExisting)
    }

    private fun loadChart(stationId: Int, period: HistoryPeriod, startDate: LocalDate, keepExisting: Boolean) {
        val measurement = _uiState.value.measurementSystem
        _uiState.value = _uiState.value.copy(
            chartReport = if (keepExisting) _uiState.value.chartReport else null,
            chartLoading = true,
            chartError = null
        )
        chartJob?.cancel()
        chartJob = viewModelScope.launch {
            val result = WeatherStationRepository.fetchChart(
                stationId = stationId,
                period = period.apiValue,
                startDate = startDate.format(DateTimeFormatter.ISO_LOCAL_DATE),
                measurement = measurement
            )
            _uiState.value = if (result.success && result.report != null) {
                _uiState.value.copy(chartReport = result.report, chartLoading = false, chartError = null)
            } else {
                _uiState.value.copy(
                    chartReport = null,
                    chartLoading = false,
                    chartError = result.error ?: result.message ?: "Unable to load chart"
                )
            }
        }
    }

    // Loads the same period 1..N years earlier, all at once. The API snaps each date to the start of
    // its period (e.g. the Monday of the week), so the years' buckets line up by position.
    private fun loadCompareCharts(stationId: Int, period: HistoryPeriod, startDate: LocalDate, keepExisting: Boolean) {
        compareChartJobs.forEach { it.cancel() }
        compareChartJobs.clear()
        val years = _uiState.value.chartCompareYears
        if (years <= 0 || period == HistoryPeriod.ALL) {
            _uiState.value = _uiState.value.copy(compareChartReports = emptyMap())
            return
        }
        // Drop years no longer asked for; keep the rest on screen while a refresh reloads them.
        _uiState.value = _uiState.value.copy(
            compareChartReports = if (keepExisting) {
                _uiState.value.compareChartReports.filterKeys { it <= years }
            } else {
                emptyMap()
            }
        )
        val measurement = _uiState.value.measurementSystem
        for (yearsBack in 1..years) {
            compareChartJobs += viewModelScope.launch {
                val result = WeatherStationRepository.fetchChart(
                    stationId = stationId,
                    period = period.apiValue,
                    startDate = startDate.minusYears(yearsBack.toLong()).format(DateTimeFormatter.ISO_LOCAL_DATE),
                    measurement = measurement
                )
                // A failed year is just left off the charts; each year appears as soon as it arrives.
                val current = _uiState.value.compareChartReports
                _uiState.value = _uiState.value.copy(
                    compareChartReports = if (result.success && result.report != null) {
                        current + (yearsBack to result.report)
                    } else {
                        current - yearsBack
                    }
                )
            }
        }
    }

    private fun defaultStartDate(period: HistoryPeriod, today: LocalDate): LocalDate {
        return when (period) {
            HistoryPeriod.DAY -> today
            HistoryPeriod.WEEK -> today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            HistoryPeriod.MONTH -> today.withDayOfMonth(1)
            HistoryPeriod.YEAR -> today.withDayOfYear(1)
            HistoryPeriod.ALL -> today
        }
    }

    private fun isNextEnabled(period: HistoryPeriod, startDate: LocalDate): Boolean {
        if (period == HistoryPeriod.ALL) return false
        val today = LocalDate.now()
        val endDate = when (period) {
            HistoryPeriod.DAY -> startDate
            HistoryPeriod.WEEK -> startDate.plusDays(6)
            HistoryPeriod.MONTH -> startDate.plusMonths(1).minusDays(1)
            HistoryPeriod.YEAR -> startDate.plusYears(1).minusDays(1)
            HistoryPeriod.ALL -> startDate
        }
        return endDate.isBefore(today)
    }

    private fun buildHistoryRangeLabel(period: HistoryPeriod, start: LocalDate): String {
        val today = LocalDate.now()
        return when (period) {
            HistoryPeriod.DAY -> when (start) {
                today -> "Today"
                today.minusDays(1) -> "Yesterday"
                else -> start.format(labelDateFormatter)
            }
            HistoryPeriod.WEEK -> {
                val thisWeekMonday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                when (start) {
                    thisWeekMonday -> "This Week (Mon-Sun)"
                    thisWeekMonday.minusWeeks(1) -> "Last Week (Mon-Sun)"
                    else -> "${start.format(labelDateFormatter)} to ${start.plusDays(6).format(labelDateFormatter)}"
                }
            }
            HistoryPeriod.MONTH -> start.format(DateTimeFormatter.ofPattern("MMMM yyyy"))
            HistoryPeriod.YEAR -> start.year.toString()
            HistoryPeriod.ALL -> "All"
        }
    }

    private fun refreshSelectedStationDetails(showErrorInSettingsDialog: Boolean) {
        if (stationDetailsLoading) return
        val currentStation = _uiState.value.selectedStation ?: return
        val requestedStationId = currentStation.id.toIntOrNull() ?: return

        stationDetailsLoading = true
        viewModelScope.launch {
            try {
                val result = WeatherStationRepository.fetchStationById(requestedStationId)
                if (result.success && result.station != null) {
                    val latestSelectedId = _uiState.value.selectedStation?.id?.toIntOrNull()
                    if (latestSelectedId != requestedStationId) {
                        return@launch
                    }

                    val mergedStation = result.station.copy(
                        id = result.station.id.ifBlank { currentStation.id },
                        name = result.station.name.ifBlank { currentStation.name }
                    )

                    if (mergedStation.id.toIntOrNull() != requestedStationId) {
                        if (showErrorInSettingsDialog) {
                            _uiState.value = _uiState.value.copy(
                                stationSettingsError = "Received station details for the wrong station"
                            )
                        }
                        return@launch
                    }

                    _uiState.value = _uiState.value.copy(
                        selectedStation = mergedStation,
                        stationSettingsError = null
                    )
                    _stationListUiState.value = _stationListUiState.value.copy(
                        stations = _stationListUiState.value.stations.map { station ->
                            if (station.id == mergedStation.id) mergedStation else station
                        }
                    )

                    val context = getApplication<Application>().applicationContext
                    DataStoreManager.saveSelectedStation(context, mergedStation)
                } else if (showErrorInSettingsDialog) {
                    _uiState.value = _uiState.value.copy(
                        stationSettingsError = result.error ?: result.message ?: "Unable to load station settings"
                    )
                }
            } finally {
                stationDetailsLoading = false
            }
        }
    }

    private companion object {
        const val STALE_AFTER_MILLIS = 60_000L
        const val SEARCH_DEBOUNCE_MILLIS = 400L
    }
}
