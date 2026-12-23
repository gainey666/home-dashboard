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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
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
    /** True when the weather service has no alerts for the current location (it only covers the US). */
    val alertsOutsideCoverage = MutableStateFlow(false)
    val storms = MutableStateFlow(Loadable<List<Storm>>())
    val outlook = MutableStateFlow(Loadable<List<Outlook>>())
    val news = MutableStateFlow(Loadable<List<NewsItem>>())
    /** Per-feed error text (feed name -> message). */
    val feedErrors = MutableStateFlow<Map<String, String>>(emptyMap())
    val prep = MutableStateFlow(files?.prep?.load() ?: PrepList.defaults())
    /** Warning for the user about the files (unreadable config.json / prep.json, failed save). Blank = nothing to show. */
    val status = MutableStateFlow(listOfNotNull(files?.config?.loadError, files?.prep?.loadError).joinToString("\n"))

    /** Called (on the controller scope) with Warnings that were not seen before. */
    var onNewWarnings: (List<Alert>) -> Unit = {}
    private var seen: MutableSet<String> = files?.seenAlerts?.load()?.toMutableSet() ?: mutableSetOf()

    private enum class Source { FORECAST, ALERTS, AIR, TROPICS, NEWS }

    /** One refresh loop per source, so a settings change restarts only the loops it affects. */
    private val jobs = HashMap<Source, Job>()
    /** Guards "is this result still for the configured location?" against a location change. */
    private val stateLock = Any()
    private val alertsMutex = Mutex()
    private var outsideSince: Instant? = null
    private var refreshAllJob: Job? = null
    private var refreshAllStarted: Instant? = null

    fun now(): Instant = clock()

    fun start() { Source.entries.forEach(::restart) }

    fun stop() = synchronized(jobs) { jobs.values.forEach { it.cancel() }; jobs.clear() }

    private fun restart(s: Source) = synchronized(jobs) {
        jobs.remove(s)?.cancel()
        val c = _config.value
        if (s in NEEDS_LOCATION && !c.location.isSet) return@synchronized
        val minutes = when (s) {
            Source.FORECAST -> c.refresh.weatherMinutes
            Source.ALERTS -> c.refresh.alertsMinutes
            Source.AIR -> c.refresh.airMinutes
            Source.TROPICS -> c.refresh.tropicsMinutes
            Source.NEWS -> c.refresh.newsMinutes
        }
        jobs[s] = scope.launch {
            var failures = 0
            while (true) {
                val ok = try {
                    when (s) {
                        Source.FORECAST -> refreshForecast()
                        Source.ALERTS -> refreshAlerts()
                        Source.AIR -> refreshAir()
                        Source.TROPICS -> refreshTropics()
                        Source.NEWS -> refreshNews()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    false
                }
                // after a failure retry soon (1 min, doubling) instead of waiting the whole interval
                failures = if (ok) 0 else failures + 1
                delay(Backoff.delayMillis(minutes, failures))
            }
        }
    }

    /**
     * Manual refresh of everything (F5 / Refresh button). Ignored while the previous one is still running or
     * started less than [MANUAL_REFRESH_GAP] ago, so a held key cannot flood the free services.
     */
    @Synchronized
    fun refreshAll(): Job {
        val t = clock()
        val running = refreshAllJob
        val age = refreshAllStarted?.let { Duration.between(it, t) }
        if (running != null && (running.isActive || (age != null && !age.isNegative && age < MANUAL_REFRESH_GAP))) return running
        refreshAllStarted = t
        return scope.launch {
            listOf(
                async { refreshForecast() }, async { refreshAlerts(manual = true) }, async { refreshAir() },
                async { refreshTropics() }, async { refreshNews() },
            ).awaitAll()
        }.also { refreshAllJob = it }
    }

    /**
     * Runs [block] and stores the result; returns whether it worked. With [forLocation] the result (or error) is
     * dropped when the configured location changed while the request was running.
     */
    private suspend fun <T> load(flow: MutableStateFlow<Loadable<T>>, forLocation: HomeLocation? = null, block: suspend () -> T): Boolean {
        fun current() = forLocation == null || _config.value.location == forLocation
        flow.update { it.copy(loading = true) }
        return try {
            val v = block()
            synchronized(stateLock) {
                if (current()) { flow.value = Loadable(v, false, null, clock()); true } else false
            }
        } catch (e: CancellationException) {
            flow.update { it.copy(loading = false) }
            throw e
        } catch (e: Exception) {
            // keep the last good value, show the error next to it
            synchronized(stateLock) {
                if (current()) flow.update { it.copy(loading = false, error = e.message?.takeIf { m -> m.isNotBlank() } ?: e.javaClass.simpleName) }
            }
            false
        }
    }

    suspend fun refreshForecast(): Boolean {
        val c = _config.value
        if (!c.location.isSet) return true
        return load(forecast, c.location) { api.forecast(c) }
    }

    suspend fun refreshAir(): Boolean {
        val l = _config.value.location
        if (!l.isSet) return true
        return load(air, l) { api.air(l.lat!!, l.lon!!) }
    }

    /** One run at a time (timer and manual refresh can overlap): the "seen" set and notifications stay consistent. */
    suspend fun refreshAlerts(manual: Boolean = false): Boolean = alertsMutex.withLock {
        val l = _config.value.location
        if (!l.isSet) return true
        if (alertsOutsideCoverage.value) {
            // no coverage here: stop polling. Checked again on a manual refresh, once in a while, or when the location changes.
            val since = outsideSince
            if (!manual && since != null && Duration.between(since, clock()) < OUTSIDE_RECHECK) return true
        }
        var outside = false
        val ok = load(alerts, l) {
            try { api.alerts(l.lat!!, l.lon!!) } catch (e: HttpError) {
                // api.weather.gov answers 400 "out of bounds" for points outside the US
                if (e.code == 400 || e.code == 404) outside = true
                throw e
            }
        }
        synchronized(stateLock) {
            if (_config.value.location != l) return false
            if (outside) { alerts.value = Loadable(); outsideSince = clock() }
            if (outside || ok) alertsOutsideCoverage.value = outside
        }
        if (outside) return true
        if (!ok) return false
        val list = alerts.value.value ?: return false
        val fresh = AlertSort.newWarnings(list, seen)
        // forget ids that are no longer active so the file does not grow forever
        val active = list.map { it.id }.toSet()
        val changed = fresh.isNotEmpty() || !active.containsAll(seen)
        seen.retainAll(active)
        seen.addAll(fresh.map { it.id })
        if (changed) persist(files?.seenAlerts, seen.toSet())
        if (fresh.isNotEmpty() && _config.value.notifyWarnings) onNewWarnings(fresh)
        true
    }

    suspend fun refreshTropics(): Boolean {
        val a = load(storms) { api.storms() }
        val b = load(outlook) { api.outlook() }
        return a && b
    }

    suspend fun refreshNews(): Boolean {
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
        val allFailed = errors.size == feeds.size && feeds.isNotEmpty()
        feedErrors.value = errors
        if (allFailed) {
            // keep the headlines already on screen; their age is shown next to the error
            news.update { it.copy(loading = false, error = "All feeds failed") }
        } else {
            news.value = Loadable(results.flatten().sortedByDescending { it.published ?: Instant.EPOCH }, false, null, clock())
        }
        return !allFailed
    }

    suspend fun geocode(query: String): List<Place> = api.geocode(query)

    fun updateConfig(new: DashboardConfig) {
        val old = synchronized(stateLock) {
            val o = _config.value
            _config.value = new
            if (o.location != new.location) {
                forecast.value = Loadable(); air.value = Loadable(); alerts.value = Loadable()
                alertsOutsideCoverage.value = false; outsideSince = null
            }
            o
        }
        persist(files?.config, new)
        // restart only the loops whose inputs changed (a restarted loop fetches at once)
        val loc = old.location != new.location
        val o = old.refresh; val n = new.refresh
        if (loc || old.units != new.units || old.weatherSource != new.weatherSource || old.hourlyHours != new.hourlyHours ||
            old.dailyDays != new.dailyDays || o.weatherMinutes != n.weatherMinutes) restart(Source.FORECAST)
        if (loc || o.alertsMinutes != n.alertsMinutes) restart(Source.ALERTS)
        if (loc || o.airMinutes != n.airMinutes) restart(Source.AIR)
        if (o.tropicsMinutes != n.tropicsMinutes) restart(Source.TROPICS)
        if (old.feeds != new.feeds || old.newsPerFeed != new.newsPerFeed || o.newsMinutes != n.newsMinutes) restart(Source.NEWS)
    }

    fun setLocation(p: Place) = updateConfig(_config.value.copy(location = HomeLocation(p.label, p.lat, p.lon, p.timezone)))

    fun updatePrep(p: PrepList) {
        prep.value = p
        persist(files?.prep, p)
    }

    /** Hide the file warning (it comes back if a later save fails). */
    fun dismissStatus() { status.value = "" }

    /** Save and tell the user when it did not work; a later successful save of the same file clears that message. */
    private fun <T> persist(file: JsonFile<T>?, v: T) {
        if (file == null) return
        val err = file.save(v)
        if (err != null) status.value = err
        else status.update { if (it.startsWith("${JsonFile.SAVE_FAILED} ${file.file.name} ")) "" else it }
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

    companion object {
        private val NEEDS_LOCATION = setOf(Source.FORECAST, Source.ALERTS, Source.AIR)
        val MANUAL_REFRESH_GAP: Duration = Duration.ofSeconds(10)
        /** How often a location without alert coverage is tried again. */
        val OUTSIDE_RECHECK: Duration = Duration.ofHours(6)
    }
}
