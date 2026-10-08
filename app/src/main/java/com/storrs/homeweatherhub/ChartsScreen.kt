package com.storrs.homeweatherhub

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.ExperimentalMaterialApi
import androidx.compose.material.pullrefresh.PullRefreshIndicator
import androidx.compose.material.pullrefresh.pullRefresh
import androidx.compose.material.pullrefresh.rememberPullRefreshState
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalMaterialApi::class)
@Composable
fun ChartsScreen(
    chartReport: ChartReport?,
    isLoading: Boolean,
    error: String?,
    dateRangeLabel: String,
    period: HistoryPeriod,
    nextEnabled: Boolean,
    compareEnabled: Boolean,
    compareChartReport: ChartReport?,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onPeriodChange: (HistoryPeriod) -> Unit,
    onCompareChange: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val canSwipeRefresh = chartReport != null
    val refreshState = rememberPullRefreshState(
        refreshing = isLoading && canSwipeRefresh,
        onRefresh = onRefresh
    )
    val valueColor = MaterialTheme.colorScheme.onSurfaceVariant
    val headerColor = MaterialTheme.colorScheme.tertiary
    val compare = if (compareEnabled) compareChartReport else null
    val charts = listOf(
        "TEMPERATURE" to HistoryChartKind.TEMPERATURE,
        "RAIN" to HistoryChartKind.RAIN,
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
                            compare = compare,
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
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Compare with last year",
                            style = MaterialTheme.typography.bodyMedium,
                            color = valueColor
                        )
                        // Key for the charts: last year is drawn in this colour.
                        if (compareEnabled) {
                            Box(
                                modifier = Modifier
                                    .padding(horizontal = 12.dp)
                                    .weight(1f)
                                    .height(3.dp)
                                    .background(compareLineColor(), RoundedCornerShape(2.dp))
                            )
                        }
                        Switch(checked = compareEnabled, onCheckedChange = onCompareChange)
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

@Composable
private fun ChartCard(
    title: String,
    headerColor: androidx.compose.ui.graphics.Color,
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
