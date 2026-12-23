package homedashboard.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import homedashboard.AirText
import homedashboard.AlertLevel
import homedashboard.Compass
import homedashboard.DashboardController
import homedashboard.Feeds
import homedashboard.Freshness
import homedashboard.Hazard
import homedashboard.Insights
import homedashboard.OpenMeteo
import homedashboard.Tropics
import homedashboard.WeatherCodes
import java.time.Instant
import java.time.LocalDate
import kotlin.math.roundToInt

// ======================= Daily =======================

@Composable
fun DailyTab(ctl: DashboardController, now: Instant) {
    val p = LocalPalette.current
    val k = LocalScale.current
    val cfg by ctl.config.collectAsState()
    val fc by ctl.forecast.collectAsState()
    val f = fc.value
    val zone = Insights.displayZone(cfg.location, f)
    var open by remember { mutableStateOf<LocalDate?>(null) }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        // the source decides how many days there really are (the weather service gives 7)
        val days = f?.let { Insights.dailyWindow(it.days, now, it.zone, cfg.dailyDays) }.orEmpty()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (days.isEmpty()) "Daily forecast" else "${days.size}-day forecast", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.weight(1f))
            LoadState(fc.loading, fc.error, fc.updated, now)
        }
        if (f == null) return@Column
        if (f.source == OpenMeteo.SOURCE) OpenMeteoCredit(modifier = Modifier.padding(top = 4.dp))
        val lo = days.mapNotNull { it.lo }.minOrNull() ?: 0.0
        val hi = days.mapNotNull { it.hi }.maxOrNull() ?: 1.0
        val u = f.units
        LazyColumn(Modifier.fillMaxSize().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(days) { d ->
                Card(Modifier.fillMaxWidth(), pad = 12.dp, onClick = { open = if (open == d.date) null else d.date }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val today = now.atZone(f.zone).toLocalDate()
                        Column(Modifier.width(130.dp)) {
                            Text(if (d.date == today) "Today" else Fmt.pattern("EEEE").format(d.date), style = MaterialTheme.typography.titleLarge)
                            Text(Fmt.pattern("MMM d").format(d.date), style = MaterialTheme.typography.bodySmall)
                        }
                        Text(WeatherCodes.glyph(d.code, d.text), fontSize = (34 * k).sp, modifier = Modifier.width(60.dp))
                        Text(d.text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.width(230.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(Fmt.temp(d.lo), style = MaterialTheme.typography.titleLarge, color = p.rain, modifier = Modifier.width(56.dp))
                        // temperature range bar on a shared scale
                        Box(Modifier.width(220.dp).height(10.dp).background(p.panel2, RoundedCornerShape(5.dp))) {
                            val dlo = d.lo; val dhi = d.hi
                            if (dlo != null && dhi != null && hi > lo) {
                                val a = ((dlo - lo) / (hi - lo)).toFloat(); val b = ((dhi - lo) / (hi - lo)).toFloat()
                                Box(Modifier.offset(x = (220 * a).dp).width((220 * (b - a)).coerceAtLeast(4f).dp).height(10.dp)
                                    .background(p.temp, RoundedCornerShape(5.dp)))
                            }
                        }
                        Text(Fmt.temp(d.hi), style = MaterialTheme.typography.titleLarge, color = p.temp, modifier = Modifier.padding(start = 10.dp).width(56.dp))
                        Column(Modifier.width(120.dp)) {
                            Text("☂ ${Fmt.pct(d.pop)}", style = MaterialTheme.typography.titleMedium, color = if ((d.pop ?: 0) >= 40) p.rain else p.dim)
                            d.precipSum?.let { Text(Fmt.precip(it, u), style = MaterialTheme.typography.bodySmall) }
                        }
                        Column(Modifier.width(170.dp)) {
                            Text("${Compass.name(d.windDir)} ${Fmt.wind(d.windMax, u)}", style = MaterialTheme.typography.titleMedium)
                            d.gustMax?.let { Text("gusts ${Fmt.wind(it, u)}", style = MaterialTheme.typography.bodySmall) }
                        }
                        Column(Modifier.width(110.dp)) {
                            d.uvMax?.let { Text("UV ${it.roundToInt()}", style = MaterialTheme.typography.titleMedium) ; Text(AirText.uvLabel(it), style = MaterialTheme.typography.bodySmall) }
                        }
                        Column {
                            Text("↑ ${Fmt.time(d.sunrise, zone, cfg.clock24h)}", style = MaterialTheme.typography.bodyMedium)
                            Text("↓ ${Fmt.time(d.sunset, zone, cfg.clock24h)}", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    if (open == d.date) {
                        val hrs = f.hours.filter { it.time.atZone(f.zone).toLocalDate() == d.date }
                        if (d.detail.isNotBlank()) Text(d.detail, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
                        if (hrs.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                            for (h in hrs.filterIndexed { i, _ -> i % 2 == 0 }) Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(Fmt.hour(h.time, zone, cfg.clock24h), style = MaterialTheme.typography.bodySmall)
                                Text(Fmt.temp(h.temp), style = MaterialTheme.typography.bodyLarge)
                                Text(Fmt.pct(h.pop), style = MaterialTheme.typography.bodySmall, color = p.rain)
                            }
                        }
                    }
                }
            }
        }
    }
}

// ======================= Tropics =======================

@Composable
fun TropicsTab(ctl: DashboardController, platform: DashboardPlatform, now: Instant) {
    val p = LocalPalette.current
    val cfg by ctl.config.collectAsState()
    val storms by ctl.storms.collectAsState()
    val outlook by ctl.outlook.collectAsState()
    val fc by ctl.forecast.collectAsState()
    val zone = Insights.displayZone(cfg.location, fc.value)
    val l = cfg.location
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Tropics · National Hurricane Center", style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { platform.openUrl("https://www.nhc.noaa.gov/") }) { Text("nhc.noaa.gov ↗") }
                LoadState(storms.loading, storms.error, storms.updated, now)
            }
        }
        val list = storms.value
        // data that could not be refreshed: show its age, no "all clear" colour, no computed next-advisory time
        val stormsSuspect = list != null && Freshness.suspect(storms, now, cfg.refresh.tropicsMinutes, TROPICS_STALE_FACTOR)
        val stormsAsOf = "${Fmt.asOf(storms.updated, now, zone, cfg.clock24h)} (${Fmt.ago(storms.updated, now)})"
        if (stormsSuspect && !list.isNullOrEmpty()) item {
            WarningStrip("Storm data is from $stormsAsOf and could not be refreshed - check nhc.noaa.gov") { }
        }
        if (list != null && list.isEmpty()) item {
            Card(Modifier.fillMaxWidth()) {
                if (stormsSuspect) Text("No tropical cyclones as of $stormsAsOf - could not refresh", style = MaterialTheme.typography.headlineMedium, color = p.watch)
                else Text("No active tropical cyclones", style = MaterialTheme.typography.headlineMedium, color = p.good)
                val m = now.atZone(zone).monthValue
                Text(if (m in 6..11) "Atlantic hurricane season: June 1 – November 30. Check the outlook below for areas to watch."
                    else "Outside the Atlantic hurricane season (June 1 – November 30). NHC issues outlooks again from May 15.",
                    style = MaterialTheme.typography.bodyLarge, color = p.dim)
            }
        }
        val sorted = list.orEmpty().sortedBy { s -> if (l.isSet) Tropics.fromHome(s, l.lat!!, l.lon!!)?.miles ?: 1e9 else 0.0 }
        items(sorted) { s ->
            val rel = if (l.isSet) Tropics.fromHome(s, l.lat!!, l.lon!!) else null
            val col = when { (s.category ?: 0) >= 3 -> p.warning; s.category != null -> p.watch; s.classification == "TS" -> p.advisory; else -> p.statement }
            Card(Modifier.fillMaxWidth(), border = col) {
                Row {
                    Column(Modifier.weight(0.45f)) {
                        Text("${s.typeName} ${s.name}", style = MaterialTheme.typography.headlineLarge, color = col)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(26.dp)) {
                            LabelValue("Max wind", "${s.windMph ?: "?"} mph (${s.intensityKt ?: "?"} kt)")
                            LabelValue("Pressure", s.pressureMb?.let { "$it mb" } ?: "–")
                            LabelValue("Category", s.category?.let { "Cat $it" } ?: "–")
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(26.dp)) {
                            LabelValue("From home", rel?.let { "${it.miles.roundToInt()} mi ${it.compass} (${it.bearingDeg.roundToInt()}°)" } ?: "set location")
                            LabelValue("Moving", s.movementDir?.let { "${Compass.name(it)} at ${s.movementMph ?: "?"} mph" } ?: "–")
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(26.dp)) {
                            LabelValue("Advisory ${s.advisoryNum}", Fmt.dayTime(s.advisoryIssued, zone, cfg.clock24h))
                            if (!stormsSuspect) LabelValue("Next advisory (sched.)", Fmt.dayTime(Tropics.nextAdvisory(s, now), zone, cfg.clock24h))
                        }
                        Text("Position %.1f°, %.1f°".format(s.lat ?: 0.0, s.lon ?: 0.0) + (if (s.hasWatchesWarnings) " · coastal watches/warnings in effect" else "") +
                            (if (s.hasSurgeProducts) " · storm surge products issued" else ""), style = MaterialTheme.typography.bodyMedium,
                            color = if (s.hasSurgeProducts) p.warning else p.dim, modifier = Modifier.padding(top = 8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                            if (s.advisoryUrl.isNotBlank()) OutlinedButton(onClick = { platform.openUrl(s.advisoryUrl) }) { Text("Public advisory") }
                            OutlinedButton(onClick = { platform.openUrl(s.graphicsUrl) }) { Text("Graphics") }
                            if (s.discussionUrl.isNotBlank()) OutlinedButton(onClick = { platform.openUrl(s.discussionUrl) }) { Text("Discussion") }
                        }
                    }
                    RemoteImage(s.coneImageUrl, ctl.api, platform, "Cone / track graphic", Modifier.weight(0.55f).padding(start = 12.dp)) { platform.openUrl(s.graphicsUrl) }
                }
            }
        }
        item { Text("Tropical Weather Outlook", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 8.dp)) }
        val outs = outlook.value.orEmpty().filter { it.basin in cfg.outlookBasins }
        if (outlook.value == null) item { Text(outlook.error ?: "Loading outlook…", color = p.dim) }
        items(outs) { o ->
            Card(Modifier.fillMaxWidth()) {
                Text(Tropics.basinName(o.basin), style = MaterialTheme.typography.titleLarge)
                if (o.systems.isNotEmpty()) for (sy in o.systems) Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Chip("2-day ${sy.chance48h ?: "?"}%", chanceColor(sy.chance48h, p), p.onAlert)
                    Spacer(Modifier.width(6.dp))
                    Chip("7-day ${sy.chance7d ?: "?"}%", chanceColor(sy.chance7d, p), p.onAlert)
                    Text("  ${sy.title}", style = MaterialTheme.typography.titleMedium)
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("2-day outlook", style = MaterialTheme.typography.bodySmall)
                        RemoteImage(o.image2d, ctl.api, platform, "2-day outlook graphic", Modifier.fillMaxWidth()) { platform.openUrl(o.link + "&fdays=2") }
                    }
                    Column(Modifier.weight(1f)) {
                        Text("7-day outlook", style = MaterialTheme.typography.bodySmall)
                        RemoteImage(o.image7d, ctl.api, platform, "7-day outlook graphic", Modifier.fillMaxWidth()) { platform.openUrl(o.link + "&fdays=7") }
                    }
                }
                val text = o.text.lines().dropWhile { it.startsWith("ZCZC") || it.startsWith("TTAA") || it.isBlank() }.joinToString("\n").trim()
                if (text.isNotBlank()) SelectionContainer {
                    Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 10.dp))
                } else Text("No outlook text issued (off-season or nothing to report).", style = MaterialTheme.typography.bodyMedium, color = p.dim,
                    modifier = Modifier.padding(top = 10.dp))
            }
        }
    }
}

private fun chanceColor(c: Int?, p: Palette) = when { c == null -> p.faint; c >= 60 -> p.warning; c >= 40 -> p.watch; else -> p.statement }

// ======================= Alerts =======================

@Composable
fun AlertsTab(ctl: DashboardController, platform: DashboardPlatform, state: DashboardUiState, now: Instant) {
    val p = LocalPalette.current
    val cfg by ctl.config.collectAsState()
    val alerts by ctl.alerts.collectAsState()
    val outside by ctl.alertsOutsideCoverage.collectAsState()
    val fc by ctl.forecast.collectAsState()
    val zone = Insights.displayZone(cfg.location, fc.value)
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Active NWS alerts for home", style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.weight(1f))
                cfg.location.let { l -> if (l.isSet) TextButton(onClick = {
                    platform.openUrl("https://forecast.weather.gov/MapClick.php?lat=${OpenMeteo.fmt(l.lat!!)}&lon=${OpenMeteo.fmt(l.lon!!)}")
                }) { Text("weather.gov ↗") } }
                LoadState(alerts.loading, alerts.error, alerts.updated, now)
            }
            Text("Checked every ${cfg.refresh.alertsMinutes} min. New Warnings raise a desktop notification" +
                if (cfg.notifyWarnings) "." else " (turned off in Settings).", style = MaterialTheme.typography.bodySmall)
        }
        val list = alerts.value
        if (outside) item {
            Card(Modifier.fillMaxWidth()) {
                Text("Weather alerts are only available for US locations", style = MaterialTheme.typography.headlineMedium, color = p.dim)
                Text("The US National Weather Service has no alerts for this place. Use your own country's weather service for warnings.",
                    style = MaterialTheme.typography.bodyLarge, color = p.dim)
            }
        }
        val suspect = Freshness.suspect(alerts, now, cfg.refresh.alertsMinutes, ALERTS_STALE_FACTOR)
        if (!outside && list != null && list.isEmpty()) item {
            // green "none" only when the list is current; an old empty list proves nothing
            Card(Modifier.fillMaxWidth()) {
                if (suspect) Text("No alerts as of ${Fmt.asOf(alerts.updated, now, zone, cfg.clock24h)} (${Fmt.ago(alerts.updated, now)}) - could not refresh. Check weather.gov.",
                    style = MaterialTheme.typography.headlineMedium, color = p.watch)
                else Text("No active alerts", style = MaterialTheme.typography.headlineMedium, color = p.good)
            }
        }
        items(list.orEmpty(), key = { it.id }) { a ->
            val c = p.levelColor(a.level)
            val open = state.expandedAlert == a.id
            Row(Modifier.fillMaxWidth().background(p.panel, RoundedCornerShape(14.dp)).clickable { state.expandedAlert = if (open) null else a.id }) {
                Box(Modifier.width(12.dp).fillMaxHeight().background(c, RoundedCornerShape(topStart = 14.dp, bottomStart = 14.dp)))
                Column(Modifier.padding(16.dp).weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(a.event, style = MaterialTheme.typography.headlineMedium, color = if (a.level == AlertLevel.ADVISORY && !p.dark) p.text else c)
                        Chip(a.level.label, c, p.onLevel(a.level))
                        // the list could not be refreshed and this alert's end time has passed: it is no longer counted in the tab label
                        if (suspect && a.endPassed(now)) Chip("End time passed", p.panel2, p.watch)
                        if (a.hazard != Hazard.OTHER) Chip(a.hazard.label, p.panel2, p.text)
                        Chip("${a.severity} · ${a.urgency} · ${a.certainty}", p.panel2, p.dim)
                    }
                    if (a.nwsHeadline.isNotBlank()) Text(a.nwsHeadline, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp))
                    val end = when {
                        a.ends != null -> Fmt.dayTime(a.ends, zone, cfg.clock24h)
                        a.untilFurtherNotice -> "until further notice"
                        else -> "no end time given"
                    }
                    Text("${Fmt.dayTime(a.onset, zone, cfg.clock24h)} → $end · ${a.sender}", style = MaterialTheme.typography.bodyMedium, color = p.dim)
                    // the list could not be refreshed and the message has run out: it is still counted, because nothing says that it is over
                    if (suspect && a.mayStillApply(now)) Text("May still be in effect - check weather.gov", style = MaterialTheme.typography.titleMedium, color = p.watch)
                    Text(a.areaDesc, style = MaterialTheme.typography.bodySmall, maxLines = if (open) 10 else 1, overflow = TextOverflow.Ellipsis)
                    if (open) SelectionContainer {
                        Column(Modifier.padding(top = 10.dp)) {
                            Text(a.description, style = MaterialTheme.typography.bodyLarge)
                            if (a.instruction.isNotBlank()) {
                                Text("What to do", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 10.dp), color = c)
                                Text(a.instruction, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    } else Text("Click for full text", style = MaterialTheme.typography.bodySmall, color = p.link)
                }
            }
        }
    }
}

// ======================= News =======================

@Composable
fun NewsTab(ctl: DashboardController, platform: DashboardPlatform, state: DashboardUiState, now: Instant) {
    val p = LocalPalette.current
    val cfg by ctl.config.collectAsState()
    val news by ctl.news.collectAsState()
    val errors by ctl.feedErrors.collectAsState()
    val listState = rememberLazyListState()
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("News", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(end = 8.dp))
            val feeds = listOf<String?>(null) + cfg.feeds.filter { it.enabled }.map { it.name }
            for (f in feeds) {
                val sel = state.newsFeed == f
                val err = f != null && errors.containsKey(f)
                Text((f ?: "All") + if (err) " ⚠" else "", style = MaterialTheme.typography.labelLarge,
                    color = if (sel) p.bg else if (err) p.watch else p.text,
                    modifier = Modifier.background(if (sel) p.accent else p.panel2, RoundedCornerShape(16.dp)).clickable { state.newsFeed = f }
                        .padding(horizontal = 12.dp, vertical = 6.dp))
            }
            Spacer(Modifier.weight(1f))
            LoadState(news.loading, news.error, news.updated, now)
        }
        if (errors.isNotEmpty()) Text(errors.entries.joinToString(" · ") { "${it.key}: ${it.value}" }, style = MaterialTheme.typography.bodySmall,
            color = p.watch, modifier = Modifier.padding(top = 4.dp), maxLines = 2)
        val items = news.value.orEmpty().filter { state.newsFeed == null || it.feed == state.newsFeed }
        LazyColumn(Modifier.fillMaxSize().padding(top = 10.dp), state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(items) { n ->
                Card(Modifier.fillMaxWidth(), pad = 14.dp, onClick = { if (Feeds.isSafeLink(n.link)) platform.openUrl(n.link) }) {
                    Text(n.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("${n.feed} · ${n.published?.let { Fmt.ago(it, now) } ?: ""}", style = MaterialTheme.typography.bodySmall, color = p.accent)
                    if (n.summary.isNotBlank()) Text(n.summary, style = MaterialTheme.typography.bodyMedium, color = p.dim, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Suppress("unused") private val keepFontWeight = FontWeight.Normal
