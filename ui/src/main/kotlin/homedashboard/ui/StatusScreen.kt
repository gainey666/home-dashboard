package homedashboard.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import homedashboard.AirText
import homedashboard.Alert
import homedashboard.AlertSort
import homedashboard.Astro
import homedashboard.Compass
import homedashboard.DashboardController
import homedashboard.Freshness
import homedashboard.Insights
import homedashboard.OpenMeteo
import homedashboard.Tropics
import homedashboard.WeatherCodes
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

/** Data older than this many refresh intervals is treated as "not current". */
const val ALERTS_STALE_FACTOR = 3
const val TROPICS_STALE_FACTOR = 2

/**
 * From this height on (at text scale 1) the home page keeps its two boxes at the bottom: a window of 900, like the
 * default one without its frame. With a warning everything still fits there at full size.
 */
private val FULL_PAGE = 840.dp

/** Wall/TV status screen: clock + current + alerts banner + next 12 h + appliances slot. */
@Composable
fun StatusScreen(ctl: DashboardController, state: DashboardUiState, now: Instant, applianceSlot: (@Composable () -> Unit)?) = BoxWithConstraints {
    StatusPage(ctl, state, now, applianceSlot, low = maxHeight < FULL_PAGE * LocalScale.current)
}

/** [low]: a low window. The appliances box is left out if nobody fills it, and the clock and the weather get its height and part of their margins. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatusPage(ctl: DashboardController, state: DashboardUiState, now: Instant, applianceSlot: (@Composable () -> Unit)?, low: Boolean) {
    val p = LocalPalette.current
    val k = LocalScale.current
    val cfg by ctl.config.collectAsState()
    val fc by ctl.forecast.collectAsState()
    val air by ctl.air.collectAsState()
    val alerts by ctl.alerts.collectAsState()
    val alertsOutside by ctl.alertsOutsideCoverage.collectAsState()
    val pad = if (low) 16.dp else 24.dp
    val f = fc.value
    val zone = Insights.displayZone(cfg.location, f)
    val u = cfg.units

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // Alerts that could not be refreshed must not look current (or look like "none"): say since when.
        val alertsSuspect = !alertsOutside && Freshness.suspect(alerts, now, cfg.refresh.alertsMinutes, ALERTS_STALE_FACTOR)
        if (alertsSuspect) WarningStrip(
            (if (alerts.updated != null) "Alerts not updated since ${Fmt.asOf(alerts.updated, now, zone, cfg.clock24h)} (${Fmt.ago(alerts.updated, now)})"
            else "Alerts could not be loaded") + " - check weather.gov", onClick = { state.tab = Tab.ALERTS })
        val shownAlerts = AlertSort.inEffect(alerts, now, cfg.refresh.alertsMinutes, ALERTS_STALE_FACTOR)
        shownAlerts?.takeIf { it.isNotEmpty() }?.let { AlertBanner(it) { state.tab = Tab.ALERTS } }

        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            // ---- clock column
            Card(Modifier.weight(0.44f).fillMaxHeight(), pad = pad, shrink = true) {
                Text(Fmt.pattern(if (cfg.clock24h) "HH:mm" else "h:mm").withZone(zone).format(now),
                    fontSize = (132 * k).sp, lineHeight = (136 * k).sp, fontWeight = FontWeight.Light, maxLines = 1)
                if (!cfg.clock24h) Text(Fmt.pattern("a").withZone(zone).format(now) + "  " + Fmt.pattern(":ss").withZone(zone).format(now),
                    style = MaterialTheme.typography.headlineMedium, color = p.dim)
                Text(Fmt.pattern("EEEE, MMMM d").withZone(zone).format(now), style = MaterialTheme.typography.headlineLarge, maxLines = 1)
                Spacer(Modifier.height(10.dp))
                if (cfg.secondTimeZone.isNotBlank()) runCatching { ZoneId.of(cfg.secondTimeZone) }.getOrNull()?.let { z2 ->
                    Text("${cfg.secondTimeZoneLabel.ifBlank { cfg.secondTimeZone }}  " +
                        Fmt.pattern(if (cfg.clock24h) "HH:mm  EEE" else "h:mm a  EEE").withZone(z2).format(now),
                        style = MaterialTheme.typography.titleLarge, color = p.dim)
                }
                Spacer(Modifier.weight(1f))
                val today = f?.let { Insights.dailyWindow(it.days, now, it.zone, 1).firstOrNull() }
                Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                    LabelValue("☀ Sunrise", Fmt.time(today?.sunrise, zone, cfg.clock24h))
                    LabelValue("☾ Sunset", Fmt.time(today?.sunset, zone, cfg.clock24h))
                    val m = Astro.moon(now)
                    LabelValue("Moon", "${m.glyph} ${m.name} ${(m.illumination * 100).roundToInt()}%")
                }
            }
            // ---- current conditions column
            Card(Modifier.weight(0.56f).fillMaxHeight(), pad = pad, shrink = true) {
                val c = f?.current
                if (f == null || c == null) {
                    Text(if (fc.loading) "Loading weather…" else fc.error?.let { "Weather unavailable: $it" } ?: "Waiting for weather…",
                        style = MaterialTheme.typography.titleLarge, color = p.dim)
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(WeatherCodes.glyph(c.code, c.text, c.isDay), fontSize = (84 * k).sp, color = p.feels, modifier = Modifier.padding(end = 18.dp))
                        Column {
                            Text(Fmt.temp(c.temp), fontSize = (104 * k).sp, lineHeight = (108 * k).sp, fontWeight = FontWeight.Light, color = p.text)
                            Text(c.text, style = MaterialTheme.typography.headlineMedium, maxLines = 1)
                        }
                        Spacer(Modifier.weight(1f))
                        val d0 = Insights.dailyWindow(f.days, now, f.zone, 1).firstOrNull()
                        Column(horizontalAlignment = Alignment.End) {
                            Text("H ${Fmt.temp(d0?.hi)}  L ${Fmt.temp(d0?.lo)}", style = MaterialTheme.typography.headlineMedium)
                            c.feels?.let { Text("Feels like ${Fmt.temp(it)}", style = MaterialTheme.typography.titleLarge, color = p.feels) }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(30.dp)) {
                        LabelValue("Wind", "${Compass.name(c.windDir)} ${Fmt.wind(c.wind, u)}")
                        LabelValue("Gusts", Fmt.wind(c.gust, u))
                        LabelValue("Humidity", Fmt.pct(c.humidity))
                        c.dewPoint?.let { LabelValue("Dew point", Fmt.temp(it)) }
                        c.pressureMb?.let { LabelValue("Pressure", "${it.roundToInt()} mb") }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(30.dp)) {
                        val a = air.value
                        val uv = c.uv ?: a?.uv
                        uv?.let { LabelValue("UV index", "${it.roundToInt()} ${AirText.uvLabel(it)}") }
                        a?.usAqi?.let { LabelValue("Air quality", "$it ${AirText.aqiLabel(it)}", valueColor = if (it > 100) p.watch else p.text) }
                        a?.pollen?.maxByOrNull { it.value }?.let { (name, v) -> LabelValue("Pollen", "$name ${AirText.pollenLabel(v)}") }
                    }
                    Spacer(Modifier.height(8.dp))   // the least; normally the next one gives more
                    Spacer(Modifier.weight(1f))
                    Insights.rainHint(f, now)?.let { Text("☂ $it", style = MaterialTheme.typography.titleLarge, color = p.rain) }
                    Text("Wear: " + Insights.wearHint(f, now, air.value), style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        // ---- next 12 hours, and where the weather on this page comes from and how old it is: this card keeps its height when
        //      a small window cuts the ones above
        f?.let { fx ->
            val hrs = Insights.hourlyWindow(fx.hours, now, 12)
            Card(Modifier.fillMaxWidth(), pad = 8.dp) {
                if (hrs.isNotEmpty()) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    for (h in hrs) Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                        Text(Fmt.hour(h.time, zone, cfg.clock24h), style = MaterialTheme.typography.bodyMedium, color = p.dim)
                        Text(WeatherCodes.glyph(h.code, h.text, h.isDay), fontSize = (26 * k).sp)
                        Text(Fmt.temp(h.temp), style = MaterialTheme.typography.titleLarge)
                        Text(Fmt.pct(h.pop), style = MaterialTheme.typography.bodyMedium, color = if ((h.pop ?: 0) >= 40) p.rain else p.faint)
                        Text("${Fmt.windNum(h.wind)}/${Fmt.windNum(h.gust)}", style = MaterialTheme.typography.bodySmall)
                    }
                }
                FlowRow(Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    if (fx.source == OpenMeteo.SOURCE) OpenMeteoCredit()
                    LoadState(fc.loading, fc.error, fc.updated, now)
                    if (fx.source != OpenMeteo.SOURCE && air.value != null) OpenMeteoCredit("Air quality and UV data")
                }
            }
        }

        // ---- bottom: appliances slot + tropics summary, or the summary alone in one line
        if (low && applianceSlot == null) Card(Modifier.fillMaxWidth(), pad = 8.dp, onClick = { state.tab = Tab.TROPICS }) {
            FlowRow(Modifier.padding(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) { TropicsSummary(ctl, zone, now) }
        } else Row(Modifier.fillMaxWidth().height(110.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Card(Modifier.weight(1f).fillMaxHeight(), pad = 14.dp) {
                if (applianceSlot != null) applianceSlot()
                else {
                    SectionTitle("Appliances")
                    Text("Washer / dryer / stove status will appear here.", style = MaterialTheme.typography.bodyMedium, color = p.faint)
                }
            }
            Card(Modifier.weight(1f).fillMaxHeight(), pad = 14.dp, onClick = { state.tab = Tab.TROPICS }) { TropicsSummary(ctl, zone, now) }
        }
    }
}

/** A heading and one or two short texts; the place it is used in puts them below or next to each other. */
@Composable
private fun TropicsSummary(ctl: DashboardController, zone: ZoneId, now: Instant) {
    val p = LocalPalette.current
    val cfg by ctl.config.collectAsState()
    val storms by ctl.storms.collectAsState()
    val list = storms.value
    // old storm data is marked with its age and never shown in the "all clear" colour
    val stormsSuspect = list != null && Freshness.suspect(storms, now, cfg.refresh.tropicsMinutes, TROPICS_STALE_FACTOR)
    SectionTitle("Tropics" + if (stormsSuspect) " · as of ${Fmt.asOf(storms.updated, now, zone, cfg.clock24h)} (${Fmt.ago(storms.updated, now)}), could not refresh" else "")
    when {
        list == null -> Text(storms.error ?: "Loading NHC…", style = MaterialTheme.typography.bodyMedium, color = p.faint)
        list.isEmpty() && stormsSuspect -> Text("No tropical cyclones when last checked - see nhc.noaa.gov", style = MaterialTheme.typography.titleMedium, color = p.watch)
        list.isEmpty() -> Text("No active tropical cyclones (NHC)", style = MaterialTheme.typography.titleMedium, color = p.good)
        else -> {
            val l = cfg.location
            val s = list.sortedBy { st -> if (l.isSet) Tropics.fromHome(st, l.lat!!, l.lon!!)?.miles ?: 1e9 else 0.0 }
            for (st in s.take(2)) {
                val rel = if (l.isSet) Tropics.fromHome(st, l.lat!!, l.lon!!) else null
                Text("@ ${st.typeName} ${st.name} · ${st.windMph ?: "?"} mph" + (rel?.let { " · ${it.miles.roundToInt()} mi ${it.compass}" } ?: ""),
                    style = MaterialTheme.typography.titleMedium, color = if (st.category != null) p.warning else p.watch, maxLines = 1)
            }
        }
    }
}

@Composable
fun AlertBanner(alerts: List<Alert>, onClick: () -> Unit) {
    val p = LocalPalette.current
    val top = alerts.first()
    val bg = p.levelColor(top.level)
    val fg = p.onLevel(top.level)
    Row(Modifier.fillMaxWidth().background(bg, RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text("⚠", fontSize = (34 * LocalScale.current).sp, color = fg, modifier = Modifier.padding(end = 14.dp))
        Column(Modifier.weight(1f)) {
            Text(top.event.uppercase() + (if (top.hazard != homedashboard.Hazard.OTHER) "  ·  ${top.hazard.label}" else ""),
                style = MaterialTheme.typography.headlineMedium, color = fg, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(top.nwsHeadline.ifBlank { top.headline }, style = MaterialTheme.typography.bodyLarge, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (alerts.size > 1) Column(horizontalAlignment = Alignment.End) {
            for (a in alerts.drop(1).take(3)) Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(10.dp).height(10.dp).background(p.levelColor(a.level), RoundedCornerShape(5.dp)))
                Text(" ${a.event}", color = fg, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            }
            if (alerts.size > 4) Text("+${alerts.size - 4} more", color = fg, style = MaterialTheme.typography.bodySmall)
        }
    }
}
