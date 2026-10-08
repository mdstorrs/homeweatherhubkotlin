package com.storrs.homeweatherhub

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.PathEffect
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

enum class HistoryChartKind { TEMPERATURE, RAIN, WIND, HUMIDITY, PRESSURE }

private val ChartHeight = 170.dp
private val YAxisWidth = 40.dp
private val XAxisHeight = 18.dp
private val CompareColorLight = Color(0xFFE65100)
private val CompareColorDark = Color(0xFFFFB74D)

// --- Chart content -------------------------------------------------------------------------------

// The chart shown inside one History card. Handles its own loading, error and empty states so a
// chart problem never hides the min/max summary above it.
@Composable
fun HistoryChart(
    kind: HistoryChartKind,
    chart: ChartReport?,
    compare: ChartReport?,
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
        else -> HistoryChartContent(kind, chart, compare)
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
private fun HistoryChartContent(kind: HistoryChartKind, chart: ChartReport, compare: ChartReport?) {
    val mainColor = MaterialTheme.colorScheme.primary
    // A fixed orange rather than a theme colour: wallpaper-based theme colours are often too close
    // to primary to tell the two years apart. Lighter in dark mode so it stays readable.
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val compareColor = if (isDark) CompareColorDark else CompareColorLight
    val axis = remember(chart) { buildChartAxis(chart) }
    // Comparing All with itself makes no sense; the API never returns it, but guard anyway.
    val compareReport = compare?.takeIf { chart.granularity != "month" }
    var selectedX by remember(chart) { mutableStateOf<Float?>(null) }

    val units = chart.units
    val mainYear = chart.startDate.year.toString()
    val compareYear = compareReport?.startDate?.year?.toString()

    val lines = mutableListOf<LineSeries>()
    val bands = mutableListOf<BandSeries>()
    var bars: BarSeries? = null
    val legend = mutableListOf<Pair<Color, String>>()

    when (kind) {
        HistoryChartKind.TEMPERATURE -> {
            bands += BandSeries(
                chart.points.mapNotNull { p ->
                    val low = p.tempOutMin ?: return@mapNotNull null
                    val high = p.tempOutMax ?: return@mapNotNull null
                    BandXY(chartX(chart, p.time), low.toFloat(), high.toFloat())
                },
                mainColor.copy(alpha = 0.18f)
            )
            lines += LineSeries(xyOf(chart) { it.tempOutAvg }, mainColor)
            if (compareReport != null) {
                lines += LineSeries(xyOf(compareReport) { it.tempOutAvg }, compareColor, dashed = true)
                legend += mainColor to "$mainYear avg"
                legend += compareColor to compareLegend(compareYear, compareReport)
            } else {
                legend += mainColor to "Average (band = min to max)"
            }
        }
        HistoryChartKind.RAIN -> {
            if (compareReport != null) {
                // Running totals read far better than paired bars when comparing years.
                val mainTotal = cumulative(chart) { it.rain }
                val compareTotal = cumulative(compareReport) { it.rain }
                lines += LineSeries(mainTotal, mainColor, connectGaps = true)
                lines += LineSeries(compareTotal, compareColor, dashed = true, connectGaps = true)
                legend += mainColor to "$mainYear ${formatValue(mainTotal.lastOrNull()?.y?.toDouble() ?: 0.0, 1)} ${units.rain}"
                legend += compareColor to if (compareReport.points.isEmpty()) {
                    "$compareYear no data"
                } else {
                    "$compareYear ${formatValue(compareTotal.lastOrNull()?.y?.toDouble() ?: 0.0, 1)} ${units.rain}"
                }
            } else {
                bars = BarSeries(xyOf(chart) { it.rain }, mainColor)
            }
        }
        HistoryChartKind.WIND -> {
            lines += LineSeries(xyOf(chart) { it.windGustMax }, compareColor.copy(alpha = 0.7f), width = 1.5.dp)
            lines += LineSeries(xyOf(chart) { it.windSpeedAvg }, mainColor)
            legend += mainColor to "Average"
            legend += compareColor.copy(alpha = 0.7f) to "Gust"
        }
        HistoryChartKind.HUMIDITY -> {
            lines += LineSeries(xyOf(chart) { it.humidityOutAvg }, mainColor)
            if (compareReport != null) {
                lines += LineSeries(xyOf(compareReport) { it.humidityOutAvg }, compareColor, dashed = true)
                legend += mainColor to mainYear
                legend += compareColor to compareLegend(compareYear, compareReport)
            }
        }
        HistoryChartKind.PRESSURE -> {
            lines += LineSeries(xyOf(chart) { it.pressureAvg }, mainColor)
            if (compareReport != null) {
                lines += LineSeries(xyOf(compareReport) { it.pressureAvg }, compareColor, dashed = true)
                legend += mainColor to mainYear
                legend += compareColor to compareLegend(compareYear, compareReport)
            }
        }
    }

    Column(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
        if (legend.isNotEmpty()) {
            ChartLegend(legend)
            Spacer(modifier = Modifier.height(4.dp))
        }
        SimpleChart(
            xRange = axis.range,
            xLabels = axis.labels,
            lines = lines,
            bands = bands,
            bars = bars,
            selectedX = selectedX,
            onSelectX = { selectedX = it }
        )
        val marker = selectedX?.let { markerText(kind, chart, compareReport, it) }
        Text(
            text = marker ?: "Tap the chart for values",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

private fun compareLegend(year: String?, report: ChartReport): String =
    if (report.points.isEmpty()) "$year no data" else "$year avg"

@Composable
private fun ChartLegend(items: List<Pair<Color, String>>) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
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

// Text for the tapped bucket, e.g. "Tue 3 pm: 21.4 °C (18.0 to 24.9) · 2025: 19.8 °C".
private fun markerText(kind: HistoryChartKind, chart: ChartReport, compare: ChartReport?, x: Float): String {
    val time = chartTime(chart, x)
    val label = formatMarkerTime(chart, time)
    val main = pointAt(chart, x)
    val other = compare?.let { pointAt(it, x) }
    val otherYear = compare?.startDate?.year
    val units = chart.units
    val temp = "°${units.temperature}"

    val body = when (kind) {
        HistoryChartKind.TEMPERATURE -> {
            val mainText = main?.let { p ->
                val avg = p.tempOutAvg ?: return@let null
                val low = p.tempOutMin
                val high = p.tempOutMax
                val range = if (low != null && high != null) {
                    " (${formatValue(low, 1)} to ${formatValue(high, 1)})"
                } else {
                    ""
                }
                "${formatValue(avg, 1)} $temp$range"
            }
            withCompare(mainText, other?.tempOutAvg?.let { "${formatValue(it, 1)} $temp" }, otherYear, compare != null)
        }
        HistoryChartKind.RAIN -> if (compare != null) {
            val mainTotal = totalUpTo(chart, x) { it.rain }
            val otherTotal = totalUpTo(compare, x) { it.rain }
            "${chart.startDate.year} ${formatValue(mainTotal, 1)} ${units.rain} · $otherYear ${formatValue(otherTotal, 1)} ${units.rain} so far"
        } else {
            main?.rain?.let { "${formatValue(it, 1)} ${units.rain}" } ?: "no data"
        }
        HistoryChartKind.WIND -> main?.let {
            val avg = it.windSpeedAvg?.let { v -> "avg ${formatValue(v, 1)} ${units.wind}" }
            val gust = it.windGustMax?.let { v -> "gust ${formatValue(v, 1)} ${units.wind}" }
            listOfNotNull(avg, gust).joinToString(", ").ifBlank { null }
        } ?: "no data"
        HistoryChartKind.HUMIDITY -> withCompare(
            main?.humidityOutAvg?.let { "${formatValue(it, 0)}%" },
            other?.humidityOutAvg?.let { "${formatValue(it, 0)}%" },
            otherYear,
            compare != null
        )
        HistoryChartKind.PRESSURE -> {
            val decimals = if (units.pressure.equals("hPa", ignoreCase = true)) 0 else 2
            withCompare(
                main?.pressureAvg?.let { "${formatValue(it, decimals)} ${units.pressure}" },
                other?.pressureAvg?.let { "${formatValue(it, decimals)} ${units.pressure}" },
                otherYear,
                compare != null
            )
        }
    }
    return "$label: $body"
}

private fun withCompare(main: String?, other: String?, otherYear: Int?, comparing: Boolean): String {
    val mainText = main ?: "no data"
    return if (comparing) "$mainText · $otherYear: ${other ?: "no data"}" else mainText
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
    val dashed: Boolean = false,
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
    bars: BarSeries?,
    selectedX: Float?,
    onSelectX: (Float?) -> Unit
) {
    val allY = lines.flatMap { line -> line.points.map { it.y } } +
        bands.flatMap { band -> band.points.flatMap { listOf(it.low, it.high) } } +
        (bars?.points?.map { it.y } ?: emptyList())
    if (allY.isEmpty()) {
        ChartMessage("No readings for this period.")
        return
    }

    var yMin = allY.min()
    var yMax = allY.max()
    if (bars != null) yMin = min(yMin, 0f)
    if (yMax - yMin < 0.001f) {
        yMax += 1f
        if (bars == null) yMin -= 1f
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
            bars?.let { series ->
                val barWidth = plotWidth / xSpan * 0.7f
                val zeroY = py(0f)
                series.points.forEach { point ->
                    val topY = py(max(point.y, 0f))
                    drawRect(
                        color = series.color,
                        topLeft = Offset(px(point.x) - barWidth / 2f, topY),
                        size = Size(barWidth, max(zeroY - topY, 1f))
                    )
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
                                join = StrokeJoin.Round,
                                pathEffect = if (line.dashed) {
                                    PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
                                } else {
                                    null
                                }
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
