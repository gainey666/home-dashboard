package homedashboard

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * UI-free state holder: owns refresh loops and exposes everything as StateFlows.
 * Embed: create one with a [HomeApi] + [DashboardFiles], call [start], collect the flows from any UI.
 */
class DashboardController(
    val api: HomeApi,
    private val scope: CoroutineScope,
    private val files: DashboardFiles?,
    initial: DashboardConfig,
    private val clock: () -> Instant = Instant::now,
) {
    private val _config = MutableStateFlow(initial)
    val config: StateFlow<DashboardConfig> = _config.asStateFlow()

    val forecast = MutableStateFlow(Loadable<Forecast>())
    val air = MutableStateFlow(Loadable<AirQuality>())
    val alerts = MutableStateFlow(Loadable<List<Alert>>())
    val storms = MutableStateFlow(Loadable<List<Storm>>())
    val outlook = MutableStateFlow(Loadable<List<Outlook>>())
    val news = MutableStateFlow(Loadable<List<NewsItem>>())
    /** Per-feed error text (feed name -> message). */
    val feedErrors = MutableStateFlow<Map<String, String>>(emptyMap())
    val prep = MutableStateFlow(files?.prep?.load() ?: PrepList.defaults())
    val status = MutableStateFlow(files?.config?.loadError ?: "")

    /** Called (on the controller scope) with Warnings that were not seen before. */
    var onNewWarnings: (List<Alert>) -> Unit = {}
    private var seen: MutableSet<String> = files?.seenAlerts?.load()?.toMutableSet() ?: mutableSetOf()

    private val jobs = ArrayList<Job>()

    fun now(): Instant = clock()

    fun start() {
        jobs.forEach { it.cancel() }
        jobs.clear()
        val c = _config.value
        fun every(minutes: Int, block: suspend () -> Unit) = scope.launch {
            while (true) {
                runCatching { block() }.onFailure { if (it is CancellationException) throw it }
                delay(minutes.coerceAtLeast(1) * 60_000L)
            }
        }
        if (c.location.isSet) {
            jobs += every(c.refresh.weatherMinutes) { refreshForecast() }
            jobs += every(c.refresh.alertsMinutes) { refreshAlerts() }
            jobs += every(c.refresh.airMinutes) { refreshAir() }
        }
        jobs += every(c.refresh.tropicsMinutes) { refreshTropics() }
        jobs += every(c.refresh.newsMinutes) { refreshNews() }
    }

    fun stop() { jobs.forEach { it.cancel() }; jobs.clear() }

    /** Manual refresh of everything (F5). */
    fun refreshAll() = scope.launch {
        listOf(
            async { refreshForecast() }, async { refreshAlerts() }, async { refreshAir() },
            async { refreshTropics() }, async { refreshNews() },
        ).awaitAll()
    }

    private suspend fun <T> load(flow: MutableStateFlow<Loadable<T>>, block: suspend () -> T) {
        flow.update { it.copy(loading = true) }
        try {
            val v = block()
            flow.value = Loadable(v, false, null, clock())
        } catch (e: CancellationException) {
            flow.update { it.copy(loading = false) }
            throw e
        } catch (e: Exception) {
            // keep the last good value, show the error next to it
            flow.update { it.copy(loading = false, error = e.message ?: e.javaClass.simpleName) }
        }
    }

    suspend fun refreshForecast() {
        val c = _config.value
        if (!c.location.isSet) return
        load(forecast) { api.forecast(c) }
    }

    suspend fun refreshAir() {
        val l = _config.value.location
        if (!l.isSet) return
        load(air) { api.air(l.lat!!, l.lon!!) }
    }

    suspend fun refreshAlerts() {
        val l = _config.value.location
        if (!l.isSet) return
        load(alerts) { api.alerts(l.lat!!, l.lon!!) }
        val list = alerts.value.value ?: return
        val fresh = AlertSort.newWarnings(list, seen)
        // forget ids that are no longer active so the file does not grow forever
        val active = list.map { it.id }.toSet()
        val changed = fresh.isNotEmpty() || !active.containsAll(seen)
        seen.retainAll(active)
        seen.addAll(fresh.map { it.id })
        if (changed) files?.seenAlerts?.save(seen.toSet())
        if (fresh.isNotEmpty() && _config.value.notifyWarnings) onNewWarnings(fresh)
    }

    suspend fun refreshTropics() {
        load(storms) { api.storms() }
        load(outlook) { api.outlook() }
    }

    suspend fun refreshNews() {
        val c = _config.value
        val feeds = c.feeds.filter { it.enabled }
        news.update { it.copy(loading = true) }
        val errors = HashMap<String, String>()
        val results = feeds.map { f ->
            scope.async {
                try { api.feed(f, c.newsPerFeed) } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    synchronized(errors) { errors[f.name] = e.message ?: e.javaClass.simpleName }; emptyList()
                }
            }
        }.awaitAll()
        val all = results.flatten().sortedByDescending { it.published ?: Instant.EPOCH }
        feedErrors.value = errors
        news.value = Loadable(all, false, if (errors.size == feeds.size && feeds.isNotEmpty()) "All feeds failed" else null, clock())
    }

    suspend fun geocode(query: String): List<Place> = api.geocode(query)

    fun updateConfig(new: DashboardConfig) {
        val old = _config.value
        _config.value = new
        files?.config?.save(new)
        val dataChanged = old.location != new.location || old.units != new.units || old.weatherSource != new.weatherSource ||
            old.refresh != new.refresh || old.feeds != new.feeds || old.hourlyHours != new.hourlyHours || old.dailyDays != new.dailyDays ||
            old.newsPerFeed != new.newsPerFeed
        if (old.location != new.location) {
            forecast.value = Loadable(); air.value = Loadable(); alerts.value = Loadable()
        }
        if (dataChanged) start()
    }

    fun setLocation(p: Place) = updateConfig(_config.value.copy(location = HomeLocation(p.label, p.lat, p.lon, p.timezone)))

    fun updatePrep(p: PrepList) {
        prep.value = p
        files?.prep?.save(p)
    }

    /** Demo / test: put fixed data in without network. */
    fun inject(f: Forecast? = null, a: AirQuality? = null, al: List<Alert>? = null, st: List<Storm>? = null, ol: List<Outlook>? = null, n: List<NewsItem>? = null) {
        val t = clock()
        f?.let { forecast.value = Loadable(it, updated = t) }
        a?.let { air.value = Loadable(it, updated = t) }
        al?.let { alerts.value = Loadable(AlertSort.sort(it), updated = t) }
        st?.let { storms.value = Loadable(it, updated = t) }
        ol?.let { outlook.value = Loadable(it, updated = t) }
        n?.let { news.value = Loadable(it, updated = t) }
    }
}
