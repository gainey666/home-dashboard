package homedashboard.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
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
import androidx.compose.ui.unit.dp
import homedashboard.DashboardConfig
import homedashboard.DashboardController
import homedashboard.Feed
import homedashboard.HomeLocation
import homedashboard.PrepList
import homedashboard.Radar
import java.time.ZoneId
import kotlin.math.roundToInt

// ======================= Prep list =======================

@Composable
fun PrepTab(ctl: DashboardController) {
    val p = LocalPalette.current
    val prep by ctl.prep.collectAsState()
    var editing by remember { mutableStateOf<String?>(null) }
    var editText by remember { mutableStateOf("") }
    var confirmReset by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Hurricane prep checklist", style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.width(20.dp))
                Text("${prep.doneCount} / ${prep.items.size} done", style = MaterialTheme.typography.titleLarge, color = p.accent)
                Spacer(Modifier.weight(1f))
                OutlinedButton(onClick = { ctl.updatePrep(prep.uncheckAll()) }) { Text("Uncheck all") }
                Spacer(Modifier.width(8.dp))
                if (!confirmReset) OutlinedButton(onClick = { confirmReset = true }) { Text("Reset to defaults…") }
                else Button(onClick = { ctl.updatePrep(PrepList.defaults()); confirmReset = false }) { Text("Really reset (loses edits)") }
            }
            LinearProgressIndicator(progress = { if (prep.items.isEmpty()) 0f else prep.doneCount.toFloat() / prep.items.size },
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
            Text("Saved locally (prep.json). Click an item's text to edit it.", style = MaterialTheme.typography.bodySmall)
        }
        for (section in prep.sections) {
            item(key = "h_$section") { Text(section, style = MaterialTheme.typography.titleLarge, color = p.accent, modifier = Modifier.padding(top = 14.dp, bottom = 4.dp)) }
            items(prep.items.filter { it.section == section }, key = { it.id }) { it ->
                Row(Modifier.fillMaxWidth().background(p.panel, RoundedCornerShape(10.dp)).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(it.done, { _ -> ctl.updatePrep(prep.toggle(it.id)) })
                    if (editing == it.id) {
                        OutlinedTextField(editText, { t -> editText = t }, singleLine = true, modifier = Modifier.weight(1f))
                        TextButton(onClick = { ctl.updatePrep(prep.edit(it.id, editText.trim().ifEmpty { it.text })); editing = null }) { Text("Save") }
                        TextButton(onClick = { editing = null }) { Text("Cancel") }
                    } else {
                        Text(it.text, style = MaterialTheme.typography.bodyLarge, color = if (it.done) p.faint else p.text,
                            textDecoration = if (it.done) androidx.compose.ui.text.style.TextDecoration.LineThrough else null,
                            modifier = Modifier.weight(1f).clickable { editing = it.id; editText = it.text }.padding(vertical = 10.dp))
                        TextButton(onClick = { ctl.updatePrep(prep.remove(it.id)) }) { Text("✕", color = p.faint) }
                    }
                }
            }
            item(key = "add_$section") { AddRow("Add to \"$section\"") { t -> ctl.updatePrep(prep.add(section, t)) } }
        }
        item {
            var sec by remember { mutableStateOf("") }
            Row(Modifier.padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(sec, { sec = it }, singleLine = true, label = { Text("New section") }, modifier = Modifier.width(320.dp))
                Spacer(Modifier.width(8.dp))
                Button(onClick = { if (sec.isNotBlank()) { ctl.updatePrep(prep.add(sec.trim(), "New item")); sec = "" } }) { Text("Add section") }
            }
        }
        item {
            var notes by remember(prep.notes) { mutableStateOf(prep.notes) }
            Column(Modifier.padding(top = 18.dp)) {
                Text("Notes (shelter address, contacts, evacuation zone…)", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(notes, { notes = it }, modifier = Modifier.fillMaxWidth().height(140.dp))
                if (notes != prep.notes) TextButton(onClick = { ctl.updatePrep(prep.copy(notes = notes)) }) { Text("Save notes") }
            }
        }
    }
}

@Composable
private fun AddRow(hint: String, onAdd: (String) -> Unit) {
    var t by remember { mutableStateOf("") }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 6.dp)) {
        OutlinedTextField(t, { t = it }, singleLine = true, placeholder = { Text(hint) }, modifier = Modifier.width(520.dp))
        TextButton(onClick = { if (t.isNotBlank()) { onAdd(t.trim()); t = "" } }) { Text("+ Add") }
    }
}

// ======================= Settings =======================

@Composable
fun SettingsTab(ctl: DashboardController, platform: DashboardPlatform) {
    val p = LocalPalette.current
    val cfg by ctl.config.collectAsState()
    fun set(c: DashboardConfig) = ctl.updateConfig(c)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium)
        Text("Privacy: no account, no API keys, no tracking. What leaves this computer: your home coordinates, to Open-Meteo and api.weather.gov " +
            "(forecast, air quality, alerts); the city or ZIP code you type into the search below, to Open-Meteo; and while the Radar page is open, " +
            "the map area around home (to about 1 km), to NOAA and the U.S. Geological Survey. NHC and news feeds are plain downloads. " +
            "Like any website, each of them sees your IP address. Settings are saved in config.json.", style = MaterialTheme.typography.bodyMedium, color = p.dim)
        CreditLine("Weather, air quality and place search: data by Open-Meteo.com, rounded and summarised here. Licence of the data: ", "CC BY 4.0", "https://creativecommons.org/licenses/by/4.0/")

        Card(Modifier.fillMaxWidth()) {
            SectionTitle("Home location")
            Text(if (cfg.location.isSet) "${cfg.location.name}  (%.4f, %.4f)".format(java.util.Locale.US, cfg.location.lat, cfg.location.lon) else "Not set",
                style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            LocationSearch(ctl)
            // keyed on the location: after picking a place through the search the fields show that place's coordinates
            var lat by remember(cfg.location) { mutableStateOf(cfg.location.lat?.toString() ?: "") }
            var lon by remember(cfg.location) { mutableStateOf(cfg.location.lon?.toString() ?: "") }
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(lat, { lat = it }, label = { Text("Latitude") }, singleLine = true, modifier = Modifier.width(170.dp))
                OutlinedTextField(lon, { lon = it }, label = { Text("Longitude") }, singleLine = true, modifier = Modifier.width(170.dp))
                val la = lat.trim().toDoubleOrNull(); val lo = lon.trim().toDoubleOrNull()
                OutlinedButton(enabled = la != null && lo != null && la in -90.0..90.0 && lo in -180.0..180.0,
                    onClick = { set(cfg.copy(location = HomeLocation("%.4f, %.4f".format(java.util.Locale.US, la, lo), la, lo))) }) { Text("Use coordinates") }
                TextButton(onClick = { set(cfg.copy(location = HomeLocation())) }) { Text("Clear location") }
            }
        }

        Card(Modifier.fillMaxWidth()) {
            SectionTitle("Weather source")
            Radio("Open-Meteo (default; feels-like, gusts, amounts, 15-min rain, air quality)", cfg.weatherSource == "open-meteo") { set(cfg.copy(weatherSource = "open-meteo")) }
            Radio("National Weather Service (US only; official NWS point forecast)", cfg.weatherSource == "nws") { set(cfg.copy(weatherSource = "nws")) }
            Text("Alerts always come from NWS; tropics from NHC.", style = MaterialTheme.typography.bodySmall)
        }

        Card(Modifier.fillMaxWidth()) {
            SectionTitle("Units")
            Choice("Temperature", listOf("fahrenheit" to "°F", "celsius" to "°C"), cfg.units.temperature) { set(cfg.copy(units = cfg.units.copy(temperature = it))) }
            Choice("Wind", listOf("mph" to "mph", "kmh" to "km/h", "ms" to "m/s", "kn" to "knots"), cfg.units.wind) { set(cfg.copy(units = cfg.units.copy(wind = it))) }
            Choice("Precipitation", listOf("inch" to "inches", "mm" to "mm"), cfg.units.precipitation) { set(cfg.copy(units = cfg.units.copy(precipitation = it))) }
        }

        Card(Modifier.fillMaxWidth()) {
            SectionTitle("Clock & ranges")
            Toggle("24-hour clock", cfg.clock24h) { set(cfg.copy(clock24h = it)) }
            var tz by remember { mutableStateOf(cfg.secondTimeZone) }
            var tzLabel by remember { mutableStateOf(cfg.secondTimeZoneLabel) }
            val tzOk = tz.isBlank() || runCatching { ZoneId.of(tz.trim()) }.isSuccess
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(tz, { tz = it }, singleLine = true, isError = !tzOk, label = { Text("Second time zone (e.g. UTC, America/New_York; empty = off)") }, modifier = Modifier.width(460.dp))
                OutlinedTextField(tzLabel, { tzLabel = it }, singleLine = true, label = { Text("Label") }, modifier = Modifier.width(180.dp))
                OutlinedButton(enabled = tzOk, onClick = { set(cfg.copy(secondTimeZone = tz.trim(), secondTimeZoneLabel = tzLabel.trim())) }) { Text("Apply") }
            }
            NumberSlider("Hourly graph length (hours)", cfg.hourlyHours, 72, 240, 24) { set(cfg.copy(hourlyHours = it)) }
            NumberSlider("Daily forecast (days)", cfg.dailyDays, 7, 16, 1) { set(cfg.copy(dailyDays = it)) }
        }

        Card(Modifier.fillMaxWidth()) {
            SectionTitle("Refresh intervals (minutes)")
            val r = cfg.refresh
            NumberSlider("Weather", r.weatherMinutes, 5, 60, 5) { set(cfg.copy(refresh = r.copy(weatherMinutes = it))) }
            NumberSlider("Alerts", r.alertsMinutes, 1, 15, 1) { set(cfg.copy(refresh = r.copy(alertsMinutes = it))) }
            NumberSlider("Tropics (NHC)", r.tropicsMinutes, 5, 60, 5) { set(cfg.copy(refresh = r.copy(tropicsMinutes = it))) }
            NumberSlider("Air quality", r.airMinutes, 15, 180, 15) { set(cfg.copy(refresh = r.copy(airMinutes = it))) }
            NumberSlider("News", r.newsMinutes, 10, 180, 10) { set(cfg.copy(refresh = r.copy(newsMinutes = it))) }
            NumberSlider("Radar (while its page is open)", Radar.intervalMinutes(r.radarMinutes).coerceAtLeast(Radar.MIN_INTERVAL_MINUTES), Radar.MIN_INTERVAL_MINUTES, Radar.MAX_INTERVAL_MINUTES, 1) { set(cfg.copy(refresh = r.copy(radarMinutes = it))) }
        }

        Card(Modifier.fillMaxWidth()) {
            SectionTitle("Radar")
            Toggle("Show the Radar tab (US only)", cfg.radar) { set(cfg.copy(radar = it)) }
            Text("Rain radar from NOAA / National Weather Service over a map from the U.S. Geological Survey. Pictures are only " +
                "downloaded while the Radar page is on screen. Off: the tab is hidden and nothing is downloaded for it.", style = MaterialTheme.typography.bodySmall)
        }

        Card(Modifier.fillMaxWidth()) {
            SectionTitle("Tropical outlook basins")
            for ((id, name) in listOf("atl" to "Atlantic", "pac" to "Eastern Pacific", "cpac" to "Central Pacific")) {
                Toggle(name, id in cfg.outlookBasins) { on -> set(cfg.copy(outlookBasins = if (on) cfg.outlookBasins + id else cfg.outlookBasins - id)) }
            }
        }

        Card(Modifier.fillMaxWidth()) {
            SectionTitle("News feeds (RSS / Atom)")
            cfg.feeds.forEachIndexed { i, f ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(f.enabled, { on -> set(cfg.copy(feeds = cfg.feeds.toMutableList().also { it[i] = f.copy(enabled = on) })) })
                    Text("  ${f.name}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(260.dp))
                    Text(f.url, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 1)
                    TextButton(onClick = { set(cfg.copy(feeds = cfg.feeds.filterIndexed { j, _ -> j != i })) }) { Text("Remove") }
                }
            }
            var name by remember { mutableStateOf("") }
            var url by remember { mutableStateOf("") }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name") }, modifier = Modifier.width(220.dp))
                OutlinedTextField(url, { url = it }, singleLine = true, label = { Text("Feed URL (https://…)") }, modifier = Modifier.weight(1f))
                Button(enabled = name.isNotBlank() && url.trim().startsWith("http"), onClick = {
                    set(cfg.copy(feeds = cfg.feeds + Feed(name.trim(), url.trim()))); name = ""; url = ""
                }) { Text("Add feed") }
            }
            TextButton(onClick = { set(cfg.copy(feeds = homedashboard.DEFAULT_FEEDS)) }) { Text("Restore default feeds") }
        }

        Card(Modifier.fillMaxWidth()) {
            SectionTitle("Display")
            Toggle("Desktop notification for new Warnings", cfg.notifyWarnings) { set(cfg.copy(notifyWarnings = it)) }
            Toggle("Kiosk mode (full screen; F11 toggles, Esc leaves)", cfg.kiosk) { set(cfg.copy(kiosk = it)); platform.onKioskChanged(it) }
            Choice("Theme", listOf("system" to "Follow OS", "dark" to "Dark", "light" to "Light"), cfg.theme) { set(cfg.copy(theme = it)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Text size ${(cfg.textScale * 100).roundToInt()}%", modifier = Modifier.width(220.dp))
                var v by remember { mutableStateOf(cfg.textScale) }
                Slider(v, { v = it }, valueRange = 0.8f..1.6f, steps = 7, onValueChangeFinished = { set(cfg.copy(textScale = v)) }, modifier = Modifier.width(400.dp))
            }
            Toggle("Software rendering (restart; for Raspberry Pi / VMs)", cfg.softwareRendering) { set(cfg.copy(softwareRendering = it)) }
        }
    }
}

@Composable
private fun Radio(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, onClick); Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun Toggle(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
        Switch(on, onChange); Text("  $label", style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun Choice(label: String, options: List<Pair<String, String>>, value: String, onPick: (String) -> Unit) {
    val p = LocalPalette.current
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.width(160.dp))
        for ((id, name) in options) {
            val sel = id == value
            Text(name, color = if (sel) p.bg else p.text, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                modifier = Modifier.padding(end = 6.dp).background(if (sel) p.accent else p.panel2, RoundedCornerShape(8.dp))
                    .clickable { onPick(id) }.padding(horizontal = 14.dp, vertical = 6.dp))
        }
    }
}

@Composable
private fun NumberSlider(label: String, value: Int, min: Int, max: Int, step: Int, onChange: (Int) -> Unit) {
    var v by remember(value) { mutableStateOf(value.toFloat()) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("$label: ${v.roundToInt()}", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.width(300.dp))
        Slider(v, { v = ((it / step).roundToInt() * step).toFloat().coerceIn(min.toFloat(), max.toFloat()) }, valueRange = min.toFloat()..max.toFloat(),
            onValueChangeFinished = { if (v.roundToInt() != value) onChange(v.roundToInt()) }, modifier = Modifier.width(400.dp))
    }
}
