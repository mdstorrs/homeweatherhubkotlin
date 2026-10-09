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
import androidx.compose.material.ExperimentalMaterialApi
import androidx.compose.material.pullrefresh.PullRefreshIndicator
import androidx.compose.material.pullrefresh.pullRefresh
import androidx.compose.material.pullrefresh.rememberPullRefreshState
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate

@OptIn(ExperimentalMaterialApi::class)
@Composable
fun ChartsScreen(
    chartReport: ChartReport?,
    isLoading: Boolean,
    error: String?,
    dateRangeLabel: String,
    period: HistoryPeriod,
    nextEnabled: Boolean,
    compareYears: Int,
    compareChartReports: Map<Int, ChartReport>,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onPeriodChange: (HistoryPeriod) -> Unit,
    onCompareYearsChange: (Int) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val canSwipeRefresh = chartReport != null
    val refreshState = rememberPullRefreshState(
        refreshing = isLoading && canSwipeRefresh,
        onRefresh = onRefresh
    )
    val headerColor = MaterialTheme.colorScheme.tertiary
    val comparing = compareYears > 0 && period != HistoryPeriod.ALL
    // Earlier years in order, 1 year back first; only those asked for and already loaded.
    val compares = if (comparing) {
        compareChartReports.filterKeys { it <= compareYears }.toSortedMap().map { (yearsBack, report) -> yearsBack to report }
    } else {
        emptyList()
    }
    val charts = listOf(
        "TEMPERATURE" to HistoryChartKind.TEMPERATURE,
        "RAIN" to HistoryChartKind.RAIN,
        "RAIN ACCUMULATION" to HistoryChartKind.RAIN_TOTAL,
        "WIND" to HistoryChartKind.WIND,
        "HUMIDITY" to HistoryChartKind.HUMIDITY,
        "PRESSURE" to HistoryChartKind.PRESSURE
    )

    Box(modifier = modifier.fillMaxSize().pullRefresh(refreshState, enabled = canSwipeRefresh)) {
        LazyColumn(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
            item {
                HistoryHeaderCard(dateRangeLabel = dateRangeLabel, headerColor = headerColor)
                Spacer(modifier = Modifier.height(12.dp))
            }
            charts.forEach { (title, kind) ->
                item {
                    ChartCard(title = title, headerColor = headerColor) {
                        HistoryChart(
                            kind = kind,
                            chart = chartReport,
                            compares = compares,
                            isLoading = isLoading,
                            error = error
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
            item {
                HistoryControlsRow(
                    period = period,
                    nextEnabled = nextEnabled,
                    onPrev = onPrev,
                    onNext = onNext,
                    onPeriodChange = onPeriodChange
                )
                if (period != HistoryPeriod.ALL) {
                    CompareYearsRow(compareYears = compareYears, onCompareYearsChange = onCompareYearsChange)
                    if (comparing) {
                        Spacer(modifier = Modifier.height(8.dp))
                        YearColorKey(
                            thisYear = chartReport?.startDate?.year ?: LocalDate.now().year,
                            compareYears = compareYears,
                            reports = compareChartReports
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
        PullRefreshIndicator(
            refreshing = isLoading && canSwipeRefresh,
            state = refreshState,
            modifier = Modifier.align(Alignment.TopCenter)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CompareYearsRow(compareYears: Int, onCompareYearsChange: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    fun label(years: Int) = when (years) {
        0 -> "Off"
        1 -> "Last year"
        else -> "Last $years years"
    }

    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "Compare",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = { expanded = !expanded },
            modifier = Modifier.weight(1f)
        ) {
            OutlinedTextField(
                value = label(compareYears),
                onValueChange = {},
                readOnly = true,
                singleLine = true,
                modifier = Modifier
                    .menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = true)
                    .fillMaxWidth()
            )
            ExposedDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false }
            ) {
                (0..MaxCompareYears).forEach { years ->
                    DropdownMenuItem(
                        text = { Text(label(years)) },
                        onClick = {
                            expanded = false
                            onCompareYearsChange(years)
                        }
                    )
                }
            }
        }
    }
}

// Which colour is which year, for every chart above.
@Composable
private fun YearColorKey(thisYear: Int, compareYears: Int, reports: Map<Int, ChartReport>) {
    val items = (0..compareYears).map { yearsBack ->
        val year = thisYear - yearsBack
        val noData = yearsBack > 0 && reports[yearsBack]?.points?.isEmpty() == true
        chartYearColor(yearsBack) to if (noData) "$year (no data)" else year.toString()
    }
    ChartLegend(items)
}

@Composable
private fun ChartCard(
    title: String,
    headerColor: Color,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp
                ),
                color = headerColor
            )
            content()
        }
    }
}
