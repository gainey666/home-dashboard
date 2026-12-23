package homedashboard.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import homedashboard.DashboardConfig
import homedashboard.DashboardController
import homedashboard.Insights
import homedashboard.Place

enum class Tab(val label: String) {
    HOME("Home"), HOURLY("Hourly"), DAILY("Daily"), RADAR("Radar"), TROPICS("Tropics"), ALERTS("Alerts"), NEWS("News"), PREP("Prep list"), SETTINGS("Settings")
    ;

    companion object {
        /** The tabs in the bar, in order (Ctrl+1, Ctrl+2, ...). The Radar tab can be switched off in Settings. */
        fun visible(cfg: DashboardConfig): List<Tab> = entries.filter { it != RADAR || cfg.radar }
    }
}

/** UI-only state the host may drive (e.g. start on a tab, or screenshot automation). */
@Stable
class DashboardUiState(initial: Tab = Tab.HOME) {
    var tab by mutableStateOf(initial)
    var expandedAlert by mutableStateOf<String?>(null)
    var newsFeed by mutableStateOf<String?>(null)
    /** False = the radar stands still on its newest picture (screenshots). */
    var radarAnimate by mutableStateOf(true)
}

/**
 * The whole dashboard. Embeddable: give it a controller (core), a platform (URL opening, image decoding) and
 * optionally a composable for the appliances slot on the status screen.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeDashboard(
    ctl: DashboardController,
    platform: DashboardPlatform,
    state: DashboardUiState = remember { DashboardUiState() },
    applianceSlot: (@Composable () -> Unit)? = null,
) {
    val p = LocalPalette.current
    val cfg by ctl.config.collectAsState()
    val alerts by ctl.alerts.collectAsState()
    val alertsOutside by ctl.alertsOutsideCoverage.collectAsState()
    val fc by ctl.forecast.collectAsState()
    val status by ctl.status.collectAsState()
    val now = rememberNow(ctl::now)
    val links = remember(platform) { object : UriHandler { override fun openUri(uri: String) = platform.openUrl(uri) } }
    CompositionLocalProvider(LocalDisplayZone provides Insights.displayZone(cfg.location, fc.value), LocalClock24h provides cfg.clock24h, LocalUriHandler provides links) {
    Column(Modifier.fillMaxSize().background(p.bg)) {
        // ---- tab bar: one row; what does not fit in a narrow window or with large text goes to the next row as a whole
        FlowRow(Modifier.fillMaxWidth().background(p.panel).padding(horizontal = 12.dp, vertical = 6.dp)) {
            // count and colour go by the alerts that are in effect: a list that could not be refreshed may hold ended ones
            val inEffect = if (alertsOutside) null else homedashboard.AlertSort.inEffect(alerts, now, cfg.refresh.alertsMinutes, ALERTS_STALE_FACTOR)
            for (t in Tab.visible(cfg)) {
                val sel = state.tab == t
                val n = if (t == Tab.ALERTS) inEffect?.size ?: 0 else 0
                val label = if (n > 0) "${t.label} ($n)" else t.label
                val top = inEffect?.firstOrNull()
                val fg = when {
                    t == Tab.ALERTS && top != null -> p.levelColor(top.level).let { if (top.level == homedashboard.AlertLevel.ADVISORY && !p.dark) p.watch else it }
                    sel -> p.accent
                    else -> p.dim
                }
                Text(label, color = fg, style = MaterialTheme.typography.titleMedium, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium, maxLines = 1, softWrap = false,
                    modifier = Modifier.align(Alignment.CenterVertically).clickable { state.tab = t }
                        .background(if (sel) p.panel2 else p.panel, RoundedCornerShape(10.dp)).padding(horizontal = 14.dp, vertical = 8.dp))
            }
            // the location gives way before the buttons do (no-break spaces: a button is never narrower than its whole label)
            Row(Modifier.weight(1f).align(Alignment.CenterVertically), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    Text(cfg.location.name.ifBlank { "No location set" }, style = MaterialTheme.typography.bodyMedium, color = p.dim, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 360.dp).padding(end = 12.dp))
                }
                TextButton(onClick = { ctl.refreshAll() }) { Text("⟳\u00A0Refresh", maxLines = 1, softWrap = false) }
                TextButton(onClick = {
                    val k = !cfg.kiosk
                    ctl.updateConfig(cfg.copy(kiosk = k)); platform.onKioskChanged(k)
                }) { Text(if (cfg.kiosk) "⤡\u00A0Exit\u00A0kiosk" else "⤢\u00A0Kiosk", maxLines = 1, softWrap = false) }
            }
        }
        // ---- file problems (unreadable config.json / prep.json, failed save): say so instead of silently using defaults
        if (status.isNotBlank()) WarningStrip(status.replace("\n", " · "), Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp)) {
            TextButton(onClick = { ctl.dismissStatus() }) { Text("Dismiss") }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            // a tab that was switched off while it was open falls back to the status screen
            val tab = if (state.tab in Tab.visible(cfg)) state.tab else Tab.HOME
            val needsLocation = !cfg.location.isSet && tab in setOf(Tab.HOME, Tab.HOURLY, Tab.DAILY, Tab.RADAR, Tab.ALERTS)
            if (needsLocation) FirstRunPrompt(ctl)
            else when (tab) {
                Tab.HOME -> StatusScreen(ctl, state, now, applianceSlot)
                Tab.HOURLY -> HourlyTab(ctl, now)
                Tab.DAILY -> DailyTab(ctl, now)
                Tab.RADAR -> RadarTab(ctl, platform, state, now)
                Tab.TROPICS -> TropicsTab(ctl, platform, now)
                Tab.ALERTS -> AlertsTab(ctl, platform, state, now)
                Tab.NEWS -> NewsTab(ctl, platform, state, now)
                Tab.PREP -> PrepTab(ctl)
                Tab.SETTINGS -> SettingsTab(ctl, platform)
            }
        }
    }
    }
}

/** First run: location is empty on purpose - the owner picks it; nothing is guessed. */
@Composable
fun FirstRunPrompt(ctl: DashboardController) {
    val p = LocalPalette.current
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Card(Modifier.width(720.dp), pad = 28.dp, border = p.accent) {
            Text("Set your home location", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            Text("Search a city or US ZIP code. What you type goes to the place search of Open-Meteo, and the coordinates you pick go to the " +
                "forecast services (Open-Meteo, National Weather Service); the Radar page asks NOAA and the U.S. Geological Survey for maps of the area. " +
                "No account, no API key, no tracking.\n" +
                "The forecast works worldwide. Weather alerts, the radar and the tropics page are only available for US locations.", style = MaterialTheme.typography.bodyMedium, color = p.dim)
            Spacer(Modifier.height(16.dp))
            LocationSearch(ctl)
        }
    }
}

@Composable
fun LocationSearch(ctl: DashboardController, onPicked: () -> Unit = {}) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Place>>(emptyList()) }
    var msg by remember { mutableStateOf<String?>(null) }
    fun search() {
        if (q.isBlank()) return
        msg = "Searching…"
        scope.launch {
            try {
                results = ctl.geocode(q)
                msg = if (results.isEmpty()) "Nothing found for \"$q\"" else null
            } catch (e: Exception) { msg = "Search failed: ${e.message}" }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(q, { q = it }, singleLine = true, label = { Text("City or ZIP") }, modifier = Modifier.weight(1f)
            .onPreviewKeyEvent { if (it.key == Key.Enter || it.key == Key.NumPadEnter) { if (it.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) search(); true } else false })
        Spacer(Modifier.width(10.dp))
        Button(onClick = ::search) { Text("Search") }
    }
    msg?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)) }
    if (results.isNotEmpty()) LazyColumn(Modifier.padding(top = 8.dp).height((results.size.coerceAtMost(6) * 52).dp)) {
        items(results) { r ->
            Row(Modifier.fillMaxWidth().clickable { ctl.setLocation(r); results = emptyList(); msg = "Location set: ${r.label}"; onPicked() }
                .padding(vertical = 8.dp, horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(r.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Text("%.3f, %.3f".format(java.util.Locale.US, r.lat, r.lon) + (r.population?.let { "  · pop ${"%,d".format(it)}" } ?: ""),
                    style = MaterialTheme.typography.bodySmall, color = p.dim)
            }
        }
    }
    if (results.isNotEmpty()) OpenMeteoCredit("Place search", Modifier.padding(top = 4.dp))
}
