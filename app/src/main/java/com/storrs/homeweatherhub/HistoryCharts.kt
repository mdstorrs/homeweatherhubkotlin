package com.storrs.homeweatherhub

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

enum class HistoryChartKind { TEMPERATURE, RAIN, RAIN_TOTAL, WIND, HUMIDITY, PRESSURE }

// How many previous years can be compared at once. More than six bars per bucket gets too thin on a phone.
const val MaxCompareYears = 5

private val ChartHeight = 170.dp
private val YAxisWidth = 40.dp
private val XAxisHeight = 18.dp

// Previous years: fixed colours rather than theme colours, because wallpaper-based theme colours are
// often too close to each other to tell years apart. Lighter versions for dark mode.
private val YearColorsLight = listOf(
    Color(0xFFE65100), // orange
    Color(0xFF00897B), // teal
    Color(0xFFAD1457), // magenta
    Color(0xFF2E7D32), // green
    Color(0xFF6D4C41)  // brown
)
private val YearColorsDark = listOf(
    Color(0xFFFFB74D),
    Color(0xFF4DB6AC),
    Color(0xFFF06292),
    Color(0xFF81C784),
    Color(0xFFBCAAA4)
)

@Composable
private fun isDarkChart(): Boolean = MaterialTheme.colorScheme.surface.luminance() < 0.5f

// Colour for a year on the charts: this year uses the theme colour, each previous year its own fixed colour.
@Composable
fun chartYearColor(yearsBack: Int): Color {
    if (yearsBack <= 0) return MaterialTheme.colorScheme.primary
    val palette = if (isDarkChart()) YearColorsDark else YearColorsLight
    return palette[(yearsBack - 1) % palette.size]
}

// Same colour, different shade: used for the average line drawn over a year's bars.
private fun shade(color: Color, dark: Boolean): Color = lerp(color, if (dark) Color.White else Color.Black, 0.3f)

// --- Chart content -------------------------------------------------------------------------------

// One chart on the Charts tab. Handles its own loading, error and empty states.
// compares holds earlier years as (years back, report), oldest last.
@Composable
fun HistoryChart(
    kind: HistoryChartKind,
    chart: ChartReport?,
    compares: List<Pair<Int, ChartReport>>,
    isLoading: Boolean,
    error: String?
) {
    when {
        chart == null && isLoading -> Box(
            modifier = Modifier.fillMaxWidth().height(ChartHeight),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
        }
        chart == null -> if (!error.isNullOrBlank()) {
            ChartMessage("Chart unavailable: $error")
        }
        chart.points.isEmpty() -> ChartMessage("No chart data for this period.")
        // All is monthly over every year, so there is nothing to compare it with.
        else -> HistoryChartContent(kind, chart, if (chart.granularity == "month") emptyList() else compares)
    }
}

@Composable
private fun ChartMessage(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 8.dp)
    )
}

@Composable
private fun HistoryChartContent(kind: HistoryChartKind, chart: ChartReport, compares: List<Pair<Int, ChartReport>>) {
    val dark = isDarkChart()
    val colors = HashMap<Int, Color>()
    colors[0] = chartYearColor(0)
    for ((yearsBack, _) in compares) {
        colors[yearsBack] = chartYearColor(yearsBack)
    }
    val accent = chartYearColor(1)
    val spec = buildChartSpec(kind, chart, compares, colors, accent, dark)
    var selectedX by remember(chart, kind) { mutableStateOf<Float?>(null) }

    Column(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
        if (spec.legend.isNotEmpty()) {
            ChartLegend(spec.legend)
            Spacer(modifier = Modifier.height(4.dp))
        }
        SimpleChart(
            xRange = spec.axis.range,
            xLabels = spec.axis.labels,
            lines = spec.lines,
            bands = spec.bands,
            bars = spec.bars,
            selectedX = selectedX,
            onSelectX = { selectedX = it }
        )
        spec.footer?.let { footer ->
            Text(
                text = footer,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
        Text(
            text = selectedX?.let { spec.marker(it) } ?: "Tap the chart for values",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

// A small coloured line and label per item, wrapping onto more rows when needed.
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChartLegend(items: List<Pair<Color, String>>) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        items.forEach { (color, label) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(width = 12.dp, height = 4.dp)
                        .background(color, RoundedCornerShape(2.dp))
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

// Everything one chart draws, plus the text shown when a point is tapped.
private class ChartSpec(
    val axis: ChartAxis,
    val lines: List<LineSeries> = emptyList(),
    val bands: List<BandSeries> = emptyList(),
    val bars: List<BarSeries> = emptyList(),
    val legend: List<Pair<Color, String>> = emptyList(),
    val footer: String? = null,
    val marker: (Float) -> String
)

private fun buildChartSpec(
    kind: HistoryChartKind,
    chart: ChartReport,
    compares: List<Pair<Int, ChartReport>>,
    colors: Map<Int, Color>,
    accent: Color,
    dark: Boolean
): ChartSpec {
    val years = listOf(0 to chart) + compares
    val comparing = compares.isNotEmpty()
    val units = chart.units
    val mainColor = colors[0] ?: accent
    val colorOf = { yearsBack: Int -> colors[yearsBack] ?: mainColor }
    // Older years are drawn first so this year's line sits on top.
    val drawOrder = years.asReversed()
    val axis = buildChartAxis(chart)
    val timeLabel = { x: Float -> formatMarkerTime(chart, chartTime(chart, x)) }

    fun linesOf(value: (ChartPoint) -> Double?) =
        drawOrder.map { (yearsBack, report) -> LineSeries(xyOf(report, value), colorOf(yearsBack)) }

    return when (kind) {
        HistoryChartKind.TEMPERATURE -> {
            val temp = "°${units.temperature}"
            ChartSpec(
                axis = axis,
                bands = listOf(
                    BandSeries(
                        chart.points.mapNotNull { p ->
                            val low = p.tempOutMin ?: return@mapNotNull null
                            val high = p.tempOutMax ?: return@mapNotNull null
                            BandXY(chartX(chart, p.time), low.toFloat(), high.toFloat())
                        },
                        mainColor.copy(alpha = 0.18f)
                    )
                ),
                lines = linesOf { it.tempOutAvg },
                legend = if (comparing) emptyList() else listOf(mainColor to "Average (band = min to max)"),
                marker = { x ->
                    val body = if (comparing) {
                        yearValues(years, x) { p -> p.tempOutAvg?.let { "${formatValue(it, 1)} $temp" } }
                    } else {
                        pointAt(chart, x)?.let { p ->
                            val avg = p.tempOutAvg ?: return@let null
                            val low = p.tempOutMin
                            val high = p.tempOutMax
                            val range = if (low != null && high != null) {
                                " (${formatValue(low, 1)} to ${formatValue(high, 1)})"
                            } else {
                                ""
                            }
                            "${formatValue(avg, 1)} $temp$range"
                        } ?: "no data"
                    }
                    "${timeLabel(x)}: $body"
                }
            )
        }
        HistoryChartKind.RAIN -> rainBarsSpec(chart, years, colorOf, dark)
        HistoryChartKind.RAIN_TOTAL -> {
            val totals = years.map { (yearsBack, report) -> Triple(yearsBack, report, cumulative(report) { it.rain }) }
            ChartSpec(
                axis = axis,
                lines = totals.asReversed().map { (yearsBack, _, points) ->
                    LineSeries(points, colorOf(yearsBack), connectGaps = true)
                },
                footer = "Total: " + totals.joinToString(" · ") { (_, report, points) ->
                    val total = points.lastOrNull()?.y?.toDouble()
                    "${report.startDate.year} " + if (total == null) "no data" else "${formatValue(total, 1)} ${units.rain}"
                },
                marker = { x ->
                    val body = years.joinToString(" · ") { (_, report) ->
                        val total = formatValue(totalUpTo(report, x) { it.rain }, 1)
                        if (comparing) "${report.startDate.year} $total ${units.rain}" else "$total ${units.rain}"
                    }
                    "${timeLabel(x)}: $body so far"
                }
            )
        }
        HistoryChartKind.WIND -> {
            val gustColor = accent.copy(alpha = 0.7f)
            ChartSpec(
                axis = axis,
                lines = listOf(
                    LineSeries(xyOf(chart) { it.windGustMax }, gustColor, width = 1.5.dp),
                    LineSeries(xyOf(chart) { it.windSpeedAvg }, mainColor)
                ),
                legend = listOf(mainColor to "Average", gustColor to "Gust"),
                marker = { x ->
                    val body = pointAt(chart, x)?.let {
                        val avg = it.windSpeedAvg?.let { v -> "avg ${formatValue(v, 1)} ${units.wind}" }
                        val gust = it.windGustMax?.let { v -> "gust ${formatValue(v, 1)} ${units.wind}" }
                        listOfNotNull(avg, gust).joinToString(", ").ifBlank { null }
                    } ?: "no data"
                    "${timeLabel(x)}: $body"
                }
            )
        }
        HistoryChartKind.HUMIDITY -> ChartSpec(
            axis = axis,
            lines = linesOf { it.humidityOutAvg },
            marker = { x ->
                "${timeLabel(x)}: " + perYearText(years, comparing, x) { p ->
                    p.humidityOutAvg?.let { "${formatValue(it, 0)}%" }
                }
            }
        )
        HistoryChartKind.PRESSURE -> {
            val decimals = if (units.pressure.equals("hPa", ignoreCase = true)) 0 else 2
            ChartSpec(
                axis = axis,
                lines = linesOf { it.pressureAvg },
                marker = { x ->
                    "${timeLabel(x)}: " + perYearText(years, comparing, x) { p ->
                        p.pressureAvg?.let { "${formatValue(it, decimals)} ${units.pressure}" }
                    }
                }
            )
        }
    }
}

// Rain totals per bucket, years side by side, with each year's three-bar average drawn over its bars.
private fun rainBarsSpec(
    chart: ChartReport,
    years: List<Pair<Int, ChartReport>>,
    colorOf: (Int) -> Color,
    dark: Boolean
): ChartSpec {
    val bucket = rainBucket(chart)
    val units = chart.units
    val perYear = years.map { (yearsBack, report) -> Triple(yearsBack, report, rainBuckets(report, bucket)) }
    val averages = perYear.map { (_, _, buckets) -> movingAverage(buckets) }
    val barColor = { yearsBack: Int -> colorOf(yearsBack).copy(alpha = 0.55f) }
    val lineColor = { yearsBack: Int -> shade(colorOf(yearsBack), dark) }

    fun valueAt(buckets: List<ChartXY>, x: Float): Float? = buckets.firstOrNull { it.x == x }?.y
    fun rain(value: Float) = "${formatValue(value.toDouble(), 1)} ${units.rain}"

    return ChartSpec(
        axis = bucketAxis(chart, bucket, perYear.first().third),
        bars = perYear.map { (yearsBack, _, buckets) -> BarSeries(buckets, barColor(yearsBack)) },
        lines = perYear.indices.reversed().map { i -> LineSeries(averages[i], lineColor(perYear[i].first)) },
        legend = listOf(barColor(0) to "Rain", lineColor(0) to "Average of 3 bars"),
        marker = { x ->
            val snapped = x.roundToInt().toFloat()
            val body = if (perYear.size == 1) {
                valueAt(perYear[0].third, snapped)?.let { value ->
                    val average = valueAt(averages[0], snapped)
                    rain(value) + (average?.let { " (average ${rain(it)})" } ?: "")
                } ?: "no data"
            } else {
                perYear.joinToString(" · ") { (_, report, buckets) ->
                    "${report.startDate.year} ${valueAt(buckets, snapped)?.let { rain(it) } ?: "no data"}"
                }
            }
            "${formatBucketTime(chart, bucket, snapped)}: $body"
        }
    )
}

private fun yearValues(years: List<Pair<Int, ChartReport>>, x: Float, value: (ChartPoint) -> String?): String =
    years.joinToString(" · ") { (_, report) ->
        "${report.startDate.year} ${pointAt(report, x)?.let(value) ?: "no data"}"
    }

private fun perYearText(
    years: List<Pair<Int, ChartReport>>,
    comparing: Boolean,
    x: Float,
    value: (ChartPoint) -> String?
): String = if (comparing) {
    yearValues(years, x, value)
} else {
    pointAt(years.first().second, x)?.let(value) ?: "no data"
}

// --- Rain buckets --------------------------------------------------------------------------------

// Bar size for the rain chart: Day = hours, Week = days, Month = days, Year = months, All = years.
private enum class RainBucket { HOUR, DAY, MONTH, YEAR }

private fun rainBucket(report: ChartReport): RainBucket = when (report.granularity) {
    "hour" -> if (ChronoUnit.HOURS.between(report.startDate, report.endDate) <= 24) RainBucket.HOUR else RainBucket.DAY
    "month" -> RainBucket.YEAR
    else -> if (ChronoUnit.DAYS.between(report.startDate.toLocalDate(), report.endDate.toLocalDate()) <= 31) {
        RainBucket.DAY
    } else {
        RainBucket.MONTH
    }
}

// Position of a bucket from the period start, so the same month (or day) lines up across years.
private fun bucketIndex(report: ChartReport, bucket: RainBucket, time: LocalDateTime): Int {
    val start = report.startDate
    return when (bucket) {
        RainBucket.HOUR -> ChronoUnit.HOURS.between(start, time).toInt()
        RainBucket.DAY -> ChronoUnit.DAYS.between(start.toLocalDate(), time.toLocalDate()).toInt()
        RainBucket.MONTH -> ChronoUnit.MONTHS.between(YearMonth.from(start), YearMonth.from(time)).toInt()
        RainBucket.YEAR -> time.year - start.year
    }
}

// Rain added up per bucket. A bucket with no rain readings at all (station offline) is left out
// rather than shown as a dry zero.
private fun rainBuckets(report: ChartReport, bucket: RainBucket): List<ChartXY> =
    report.points
        .groupBy { bucketIndex(report, bucket, it.time) }
        .filterValues { points -> points.any { it.rain != null } }
        .map { (index, points) -> ChartXY(index.toFloat(), points.sumOf { it.rain ?: 0.0 }.toFloat()) }
        .sortedBy { it.x }

// Each bar averaged with the bar either side of it (just the one neighbour at the ends or next to a gap).
private fun movingAverage(buckets: List<ChartXY>): List<ChartXY> {
    val byX = buckets.associate { it.x to it.y }
    return buckets.map { bucket ->
        val values = listOfNotNull(byX[bucket.x - 1f], bucket.y, byX[bucket.x + 1f])
        ChartXY(bucket.x, values.average().toFloat())
    }
}

private fun bucketAxis(report: ChartReport, bucket: RainBucket, buckets: List<ChartXY>): ChartAxis {
    val locale = Locale.getDefault()
    val start = report.startDate
    return when (bucket) {
        RainBucket.HOUR -> buildChartAxis(report)
        RainBucket.DAY -> if (report.granularity == "hour") {
            val days = ChronoUnit.DAYS.between(start.toLocalDate(), report.endDate.toLocalDate()).toInt().coerceAtLeast(1)
            ChartAxis(
                -0.5f..(days - 0.5f),
                (0 until days).map { day ->
                    day.toFloat() to start.plusDays(day.toLong()).dayOfWeek.getDisplayName(TextStyle.SHORT, locale)
                }
            )
        } else {
            buildChartAxis(report)
        }
        RainBucket.MONTH -> ChartAxis(
            -0.5f..11.5f,
            (0..11).map { month ->
                month.toFloat() to start.plusMonths(month.toLong()).month.getDisplayName(TextStyle.NARROW, locale)
            }
        )
        RainBucket.YEAR -> {
            val minX = buckets.minOfOrNull { it.x } ?: 0f
            val maxX = buckets.maxOfOrNull { it.x } ?: 0f
            val count = (maxX - minX).toInt() + 1
            val stride = max(1, ceil(count / 5.0).toInt())
            val labels = (0 until count step stride).map { offset ->
                (minX + offset) to (start.year + minX.toInt() + offset).toString()
            }
            ChartAxis((minX - 0.5f)..(maxX + 0.5f), labels)
        }
    }
}

private fun formatBucketTime(report: ChartReport, bucket: RainBucket, x: Float): String {
    val steps = x.roundToInt().toLong()
    val start = report.startDate
    fun format(time: LocalDateTime, pattern: String) =
        time.format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault()))
    return when (bucket) {
        RainBucket.HOUR -> format(start.plusHours(steps), "h a")
        RainBucket.DAY -> format(start.plusDays(steps), if (report.granularity == "hour") "EEE d MMM" else "d MMM")
        RainBucket.MONTH -> format(start.plusMonths(steps), "MMMM")
        RainBucket.YEAR -> (start.year + steps).toString()
    }
}

// --- Data helpers --------------------------------------------------------------------------------

// Position of a bucket within its period, in buckets from the period start. Each report uses its
// own start, so last year's Tuesday 3 pm lines up with this year's Tuesday 3 pm.
private fun chartX(report: ChartReport, time: LocalDateTime): Float = when (report.granularity) {
    "hour" -> ChronoUnit.HOURS.between(report.startDate, time).toFloat()
    "month" -> ChronoUnit.MONTHS.between(YearMonth.from(report.startDate), YearMonth.from(time)).toFloat()
    else -> ChronoUnit.DAYS.between(report.startDate.toLocalDate(), time.toLocalDate()).toFloat()
}

private fun chartTime(report: ChartReport, x: Float): LocalDateTime {
    val steps = x.roundToInt().toLong()
    return when (report.granularity) {
        "hour" -> report.startDate.plusHours(steps)
        "month" -> report.startDate.plusMonths(steps)
        else -> report.startDate.plusDays(steps)
    }
}

private fun pointAt(report: ChartReport, x: Float): ChartPoint? {
    val target = x.roundToInt()
    return report.points.firstOrNull { chartX(report, it.time).roundToInt() == target }
}

private fun xyOf(report: ChartReport, value: (ChartPoint) -> Double?): List<ChartXY> =
    report.points.mapNotNull { p -> value(p)?.let { ChartXY(chartX(report, p.time), it.toFloat()) } }

private fun cumulative(report: ChartReport, value: (ChartPoint) -> Double?): List<ChartXY> {
    var total = 0.0
    return report.points.map { p ->
        total += value(p) ?: 0.0
        ChartXY(chartX(report, p.time), total.toFloat())
    }
}

private fun totalUpTo(report: ChartReport, x: Float, value: (ChartPoint) -> Double?): Double =
    report.points.filter { chartX(report, it.time) <= x }.sumOf { value(it) ?: 0.0 }

private class ChartAxis(val range: ClosedFloatingPointRange<Float>, val labels: List<Pair<Float, String>>)

private fun buildChartAxis(report: ChartReport): ChartAxis {
    val start = report.startDate
    if (report.granularity == "month") {
        // All: the API's range runs to 2100, so size the axis from the data instead.
        val xs = report.points.map { chartX(report, it.time) }
        val minX = xs.minOrNull() ?: 0f
        val maxX = xs.maxOrNull() ?: 0f
        val firstYear = start.plusMonths(minX.toLong()).year
        val lastYear = start.plusMonths(maxX.toLong()).year
        val stride = max(1, ceil((lastYear - firstYear + 1) / 5.0).toInt())
        val labels = (firstYear..lastYear step stride).map { year ->
            chartX(report, LocalDateTime.of(year, 1, 1, 0, 0)) to year.toString()
        }
        return ChartAxis((minX - 0.5f)..(maxX + 0.5f), labels)
    }

    val count = when (report.granularity) {
        "hour" -> ChronoUnit.HOURS.between(start, report.endDate)
        else -> ChronoUnit.DAYS.between(start.toLocalDate(), report.endDate.toLocalDate())
    }.toInt().coerceAtLeast(1)

    val labels: List<Pair<Float, String>> = when {
        report.granularity == "hour" && count <= 24 ->
            listOf(0 to "12 am", 6 to "6 am", 12 to "12 pm", 18 to "6 pm").map { (h, text) -> h.toFloat() to text }
        report.granularity == "hour" ->
            (0 until count / 24).map { day ->
                (day * 24 + 12f) to start.plusDays(day.toLong()).dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())
            }
        count <= 31 ->
            listOf(1, 8, 15, 22, 29).filter { it <= count }.map { day -> (day - 1f) to day.toString() }
        else ->
            listOf(1, 4, 7, 10).map { month ->
                val monthStart = LocalDateTime.of(start.year, month, 1, 0, 0)
                chartX(report, monthStart) to monthStart.month.getDisplayName(TextStyle.SHORT, Locale.getDefault())
            }
    }
    return ChartAxis(-0.5f..(count - 0.5f), labels)
}

private fun formatMarkerTime(report: ChartReport, time: LocalDateTime): String {
    val pattern = when (report.granularity) {
        "hour" -> if (ChronoUnit.HOURS.between(report.startDate, report.endDate) <= 24) "h a" else "EEE h a"
        "month" -> "MMM yyyy"
        else -> "d MMM"
    }
    return time.format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault()))
}

private fun formatValue(value: Double, decimals: Int): String = "%.${decimals}f".format(value)

// --- Drawing -------------------------------------------------------------------------------------

private data class ChartXY(val x: Float, val y: Float)
private data class BandXY(val x: Float, val low: Float, val high: Float)

private class LineSeries(
    val points: List<ChartXY>,
    val color: Color,
    val width: Dp = 2.dp,
    // Running totals stay continuous; everything else breaks where the station was offline.
    val connectGaps: Boolean = false
)

private class BandSeries(val points: List<BandXY>, val color: Color)
private class BarSeries(val points: List<ChartXY>, val color: Color)

// Splits a series wherever buckets are missing (x jumps by more than one step).
private fun <T> segmentsOf(points: List<T>, x: (T) -> Float): List<List<T>> {
    val segments = mutableListOf<MutableList<T>>()
    var previousX: Float? = null
    points.forEach { point ->
        val currentX = x(point)
        val last = previousX
        if (last == null || currentX - last > 1.5f) {
            segments.add(mutableListOf(point))
        } else {
            segments.last().add(point)
        }
        previousX = currentX
    }
    return segments
}

@Composable
private fun SimpleChart(
    xRange: ClosedFloatingPointRange<Float>,
    xLabels: List<Pair<Float, String>>,
    lines: List<LineSeries>,
    bands: List<BandSeries>,
    bars: List<BarSeries>,
    selectedX: Float?,
    onSelectX: (Float?) -> Unit
) {
    val allY = lines.flatMap { line -> line.points.map { it.y } } +
        bands.flatMap { band -> band.points.flatMap { listOf(it.low, it.high) } } +
        bars.flatMap { series -> series.points.map { it.y } }
    if (allY.isEmpty()) {
        ChartMessage("No readings for this period.")
        return
    }

    var yMin = allY.min()
    var yMax = allY.max()
    if (bars.isNotEmpty()) yMin = min(yMin, 0f)
    if (yMax - yMin < 0.001f) {
        yMax += 1f
        if (bars.isEmpty()) yMin -= 1f
    }
    val ticks = remember(yMin, yMax) { niceTicks(yMin, yMax) }
    val yLow = ticks.values.first()
    val yHigh = ticks.values.last()

    val textMeasurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val markerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
    val xSpan = xRange.endInclusive - xRange.start
    // The tap handler outlives recompositions, so read the latest selection through these.
    val currentSelectedX by rememberUpdatedState(selectedX)
    val currentOnSelectX by rememberUpdatedState(onSelectX)

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(ChartHeight)
            .pointerInput(xRange) {
                detectTapGestures { offset ->
                    val left = YAxisWidth.toPx()
                    val plotWidth = size.width - left - 4.dp.toPx()
                    if (plotWidth <= 0f) return@detectTapGestures
                    val x = xRange.start + (offset.x - left) / plotWidth * xSpan
                    val snapped = x.roundToInt().toFloat()
                        .coerceIn(ceil(xRange.start), floor(xRange.endInclusive))
                    currentOnSelectX(if (currentSelectedX == snapped) null else snapped)
                }
            }
    ) {
        val left = YAxisWidth.toPx()
        val right = 4.dp.toPx()
        val top = 6.dp.toPx()
        val bottom = XAxisHeight.toPx()
        val plotWidth = size.width - left - right
        val plotHeight = size.height - top - bottom
        if (plotWidth <= 0f || plotHeight <= 0f) return@Canvas

        fun px(x: Float) = left + (x - xRange.start) / xSpan * plotWidth
        fun py(y: Float) = top + (1f - (y - yLow) / (yHigh - yLow)) * plotHeight

        // Grid and Y labels
        ticks.values.forEach { tick ->
            val y = py(tick)
            drawLine(gridColor, Offset(left, y), Offset(size.width - right, y), strokeWidth = 1f)
            val layout = textMeasurer.measure(formatValue(tick.toDouble(), ticks.decimals), labelStyle)
            drawText(
                textLayoutResult = layout,
                topLeft = Offset(left - layout.size.width - 4.dp.toPx(), y - layout.size.height / 2f)
            )
        }

        // X labels
        xLabels.forEach { (x, text) ->
            if (x < xRange.start || x > xRange.endInclusive) return@forEach
            val layout = textMeasurer.measure(text, labelStyle)
            val labelX = (px(x) - layout.size.width / 2f)
                .coerceIn(left, max(left, size.width - right - layout.size.width))
            drawText(textLayoutResult = layout, topLeft = Offset(labelX, size.height - bottom + 2.dp.toPx()))
        }

        clipRect(left, top, size.width - right, top + plotHeight) {
            if (bars.isNotEmpty()) {
                // Each bucket's slot holds one bar per year, side by side in series order.
                val groupWidth = plotWidth / xSpan * if (bars.size == 1) 0.7f else 0.85f
                val barSlot = groupWidth / bars.size
                val barWidth = if (bars.size == 1) barSlot else barSlot * 0.85f
                val zeroY = py(0f)
                bars.forEachIndexed { index, series ->
                    series.points.forEach { point ->
                        val topY = py(max(point.y, 0f))
                        val barLeft = px(point.x) - groupWidth / 2f + index * barSlot + (barSlot - barWidth) / 2f
                        drawRect(
                            color = series.color,
                            topLeft = Offset(barLeft, topY),
                            size = Size(barWidth, max(zeroY - topY, 1f))
                        )
                    }
                }
            }

            bands.forEach { band ->
                segmentsOf(band.points) { it.x }.forEach { segment ->
                    if (segment.size == 1) {
                        val p = segment.first()
                        drawLine(band.color, Offset(px(p.x), py(p.high)), Offset(px(p.x), py(p.low)), strokeWidth = 4.dp.toPx())
                    } else {
                        val path = Path().apply {
                            moveTo(px(segment.first().x), py(segment.first().high))
                            segment.drop(1).forEach { lineTo(px(it.x), py(it.high)) }
                            segment.asReversed().forEach { lineTo(px(it.x), py(it.low)) }
                            close()
                        }
                        drawPath(path, band.color)
                    }
                }
            }

            lines.forEach { line ->
                val strokeWidth = line.width.toPx()
                val segments = if (line.connectGaps) listOf(line.points) else segmentsOf(line.points) { it.x }
                segments.filter { it.isNotEmpty() }.forEach { segment ->
                    if (segment.size == 1) {
                        val p = segment.first()
                        drawCircle(line.color, radius = strokeWidth, center = Offset(px(p.x), py(p.y)))
                    } else {
                        val path = Path().apply {
                            moveTo(px(segment.first().x), py(segment.first().y))
                            segment.drop(1).forEach { lineTo(px(it.x), py(it.y)) }
                        }
                        drawPath(
                            path = path,
                            color = line.color,
                            style = Stroke(
                                width = strokeWidth,
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round
                            )
                        )
                    }
                }
            }

            selectedX?.let { x ->
                drawLine(markerColor, Offset(px(x), top), Offset(px(x), top + plotHeight), strokeWidth = 1.dp.toPx())
            }
        }
    }
}

private class Ticks(val values: List<Float>, val decimals: Int)

// Round gridline values (e.g. 10, 15, 20) covering the data, about four lines.
private fun niceTicks(minValue: Float, maxValue: Float): Ticks {
    val step = niceStep((maxValue - minValue) / 3f)
    val low = floor(minValue / step) * step
    val high = ceil(maxValue / step) * step
    val values = mutableListOf<Float>()
    var value = low
    while (value <= high + step / 2f) {
        values += if (abs(value) < step / 1000f) 0f else value
        value += step
    }
    val decimals = max(0, -floor(log10(step)).toInt())
    return Ticks(values, decimals)
}

private fun niceStep(rough: Float): Float {
    if (rough <= 0f) return 1f
    val exponent = floor(log10(rough))
    val base = 10f.pow(exponent)
    val fraction = rough / base
    val nice = when {
        fraction <= 1f -> 1f
        fraction <= 2f -> 2f
        fraction <= 5f -> 5f
        else -> 10f
    }
    return nice * base
}
