package homedashboard.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import homedashboard.DashboardController
import homedashboard.Hour
import homedashboard.Insights
import homedashboard.OpenMeteo
import homedashboard.Units
import homedashboard.WeatherCodes
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/** Scrollable hourly graph: temperature + feels-like, precip chance + amount, wind + gusts (with direction). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HourlyTab(ctl: DashboardController, now: Instant) {
    val p = LocalPalette.current
    val cfg by ctl.config.collectAsState()
    val fc by ctl.forecast.collectAsState()
    val f = fc.value
    // the source decides how many hours there really are (the weather service has about 156)
    val hrs = f?.let { Insights.hourlyWindow(it.hours, now, cfg.hourlyHours.coerceIn(72, 240)) }.orEmpty()
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Text(if (hrs.isEmpty()) "Hourly forecast" else "Next ${hrs.size} hours", style = MaterialTheme.typography.headlineMedium)
            Legend("Temp", p.temp); Legend("Feels like", p.feels); Legend("Precip chance", p.rain.copy(alpha = 0.45f))
            Legend("Precip amount", p.rain); Legend("Wind", p.wind); Legend("Gusts", p.gust)
            Box(Modifier.weight(1f))
            LoadState(fc.loading, fc.error, fc.updated, now)
        }
        if (f == null) { Text("No forecast yet", color = p.dim); return@Column }
        val zone = Insights.displayZone(cfg.location, f)
        if (f.source == OpenMeteo.SOURCE) OpenMeteoCredit(modifier = Modifier.padding(vertical = 4.dp))
        else Text("Source: ${f.source}" + if (f.source == "NWS") " (no feels-like, gusts or amounts in the NWS hourly product)" else "",
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 4.dp))
        val scroll = rememberScrollState()
        val tm = rememberTextMeasurer()
        val colW = 46.dp
        Box(Modifier.fillMaxWidth().weight(1f).horizontalScroll(scroll)) {
            Canvas(Modifier.width(colW * hrs.size + 40.dp).fillMaxSize().clipToBounds()) {
                drawHourly(hrs, f.units, zone, cfg.clock24h, colW.toPx(), tm, p, LocalScaleValue)
            }
        }
        Text("Scroll sideways (Shift+wheel or drag the bar) for all ${hrs.size} hours.", style = MaterialTheme.typography.bodySmall)
        androidx.compose.foundation.HorizontalScrollbar(androidx.compose.foundation.rememberScrollbarAdapter(scroll), Modifier.fillMaxWidth().height(14.dp))
    }
}

/** Not a CompositionLocal read inside DrawScope: the graph scales with the window instead. */
private const val LocalScaleValue = 1f

/** Pixels between a line of the graph and the number that belongs to it. */
private const val NUMBER_GAP = 7f

@Composable
private fun Legend(label: String, c: Color) {
    Row {
        Box(Modifier.padding(top = 9.dp).width(18.dp).height(6.dp).background(c))
        Text(" $label", style = MaterialTheme.typography.bodyMedium)
    }
}

private fun DrawScope.drawHourly(hrs: List<Hour>, u: Units, zone: ZoneId, h24: Boolean, colW: Float, tm: TextMeasurer, p: Palette, k: Float) {
    if (hrs.isEmpty()) return
    val small = TextStyle(color = p.dim, fontSize = 12.sp * k)
    val label = TextStyle(color = p.text, fontSize = 14.sp * k, fontWeight = FontWeight.SemiBold)
    val dayStyle = TextStyle(color = p.accent, fontSize = 15.sp * k, fontWeight = FontWeight.Bold)
    val h = size.height
    // vertical bands; under 510 pixels the usual shares would push the wind out at the bottom: there the bands share what is left
    val headerH = 56f
    val low = h < 510f; val left = (h - 164f).coerceAtLeast(0f)
    val tempTop = headerH + 24f; val tempH = if (low) left * 0.5f else h * 0.40f
    val rainTop = tempTop + tempH + 26f; val rainH = if (low) left * 0.2f else h * 0.20f
    val windTop = rainTop + rainH + 30f; val windH = if (low) left * 0.3f else h - windTop - 28f
    fun x(i: Int) = colW * i + colW / 2
    // measured without limits: drawText(TextMeasurer, ...) throws for a place below the canvas, which closes the app
    fun text(s: String, at: Offset, style: TextStyle) = drawText(tm.measure(s, style), topLeft = at)

    // day separators + header
    hrs.forEachIndexed { i, hr ->
        val local = hr.time.atZone(zone)
        if (!hr.isDay) drawRect(p.panel2.copy(alpha = 0.55f), Offset(colW * i, headerH), Size(colW, h - headerH))
        if (local.hour == 0 || i == 0) {
            if (local.hour == 0) drawLine(p.line, Offset(colW * i, 0f), Offset(colW * i, h), 2f)
            text(Fmt.pattern("EEE MMM d").withZone(zone).format(hr.time), Offset(colW * i + 6, 2f), dayStyle)
        }
        if (i % 2 == 0 || hrs.size <= 48) text(Fmt.hour(hr.time, zone, h24), Offset(x(i) - 14, 26f), small)
        text(WeatherCodes.glyph(hr.code, hr.text, hr.isDay), Offset(x(i) - 7, headerH + 2), TextStyle(color = p.dim, fontSize = 13.sp * k))
    }

    // ---- temperature + feels-like
    val temps = hrs.flatMap { listOfNotNull(it.temp, it.feels) }
    if (temps.isNotEmpty()) {
        // the scale keeps room for a number above the highest value (under the icons) and one below the lowest
        val room = min(tm.measure("0", label).size.height + NUMBER_GAP, tempH / 4)
        val lo = temps.min(); val span = (temps.max() - lo).coerceAtLeast(4.0)
        fun y(v: Double) = tempTop + room + (tempH - 2 * room) * (1 - ((v - lo) / span).toFloat())
        drawLine(p.line, Offset(0f, tempTop + tempH), Offset(size.width, tempTop + tempH), 1f)
        fun series(get: (Hour) -> Double?, c: Color, w: Float, dashed: Boolean) {
            val path = Path(); var started = false
            hrs.forEachIndexed { i, hr ->
                val v = get(hr) ?: run { started = false; return@forEachIndexed }
                if (!started) path.moveTo(x(i), y(v)) else path.lineTo(x(i), y(v)); started = true
            }
            drawPath(path, c, style = Stroke(w, pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(10f, 7f)) else null))
        }
        series({ it.feels }, p.feels, 3f, true)
        series({ it.temp }, p.temp, 4.5f, false)
        fun number(i: Int, v: Double, above: Boolean, style: TextStyle) = tm.measure("${v.roundToInt()}°", style).let {
            drawText(it, topLeft = Offset(x(i) - it.size.width / 2f, if (above) y(v) - NUMBER_GAP - it.size.height else y(v) + NUMBER_GAP))
        }
        hrs.forEachIndexed { i, hr ->
            val t = hr.temp ?: return@forEachIndexed
            if (i % 3 == 0) {
                drawCircle(p.temp, 5f, Offset(x(i), y(t)))
                // the higher value has its number above its line, the lower one below: both lines are between the two
                // numbers, so these never meet (a line that rises or falls steeply can touch the edge of one)
                val fl = hr.feels
                val feelsWarmer = fl != null && fl > t
                number(i, t, above = !feelsWarmer, label)
                if (fl != null && abs(fl - t) > 2) number(i, fl, above = feelsWarmer, TextStyle(color = p.feels, fontSize = 12.sp * k))
            }
        }
    }

    // ---- precipitation: chance (light bar to 100 %) + amount (dark bar, scaled to max(0.25 in, data))
    text("Precip", Offset(4f, rainTop - 22), small)
    drawLine(p.line, Offset(0f, rainTop + rainH), Offset(size.width, rainTop + rainH), 1f)
    val maxAmt = maxOf(if (u.precipitation == "mm") 6.0 else 0.25, hrs.maxOf { it.precip ?: 0.0 })
    hrs.forEachIndexed { i, hr ->
        val pop = hr.pop ?: 0
        val bh = rainH * pop / 100f
        drawRect(p.rain.copy(alpha = 0.35f), Offset(colW * i + 4, rainTop + rainH - bh), Size(colW - 8, bh))
        val amt = hr.precip ?: 0.0
        if (amt > 0) {
            val ah = (rainH * (amt / maxAmt)).toFloat().coerceAtLeast(3f)
            drawRect(p.rain, Offset(colW * i + 12, rainTop + rainH - ah), Size(colW - 24, ah))
        }
        if (pop >= 20 && (i % 2 == 0 || pop >= 50)) text("$pop%", Offset(x(i) - 14, rainTop + rainH - bh - 18), TextStyle(color = p.rain, fontSize = 12.sp * k))
        if (amt >= (if (u.precipitation == "mm") 0.5 else 0.02)) text(Fmt.precip(amt, u).substringBefore(' '), Offset(x(i) - 14, rainTop + rainH + 2), TextStyle(color = p.rain, fontSize = 11.sp * k))
    }

    // ---- wind + gusts
    text("Wind (${u.windLabel})", Offset(4f, windTop - 22), small)
    val winds = hrs.flatMap { listOfNotNull(it.wind, it.gust) }
    if (winds.isNotEmpty()) {
        val top = maxOf(winds.max() * 1.15, 10.0)
        fun y(v: Double) = windTop + windH * (1 - (v / top).toFloat())
        drawLine(p.line, Offset(0f, windTop + windH), Offset(size.width, windTop + windH), 1f)
        fun series(get: (Hour) -> Double?, c: Color, w: Float) {
            val path = Path(); var started = false
            hrs.forEachIndexed { i, hr ->
                val v = get(hr) ?: run { started = false; return@forEachIndexed }
                if (!started) path.moveTo(x(i), y(v)) else path.lineTo(x(i), y(v)); started = true
            }
            drawPath(path, c, style = Stroke(w))
        }
        series({ it.gust }, p.gust, 2.5f)
        series({ it.wind }, p.wind, 4f)
        hrs.forEachIndexed { i, hr ->
            if (i % 3 != 0) return@forEachIndexed
            val w = hr.wind ?: return@forEachIndexed
            text("${w.roundToInt()}" + (hr.gust?.let { "/${it.roundToInt()}" } ?: ""), Offset(x(i) - 16, y(maxOf(w, hr.gust ?: w)) - 22), TextStyle(color = p.text, fontSize = 12.sp * k))
            hr.windDir?.let { d -> windArrow(Offset(x(i), windTop + windH + 14), d.toFloat(), p.dim) }
        }
    }
}

/** Arrow pointing where the wind blows TO (meteorological direction + 180°). */
private fun DrawScope.windArrow(c: Offset, fromDeg: Float, color: Color) {
    rotate(fromDeg + 180f, c) {
        val path = Path().apply {
            moveTo(c.x, c.y - 9); lineTo(c.x + 6, c.y + 7); lineTo(c.x, c.y + 3); lineTo(c.x - 6, c.y + 7); close()
        }
        drawPath(path, color)
    }
}
