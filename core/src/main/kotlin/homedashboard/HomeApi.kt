package homedashboard

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import java.io.IOException
import java.util.concurrent.TimeUnit

/** OkHttp engine. No cookies, no cache, no telemetry. */
fun createHttpClient(): HttpClient = HttpClient(OkHttp) {
    expectSuccess = false
    install(HttpTimeout) { requestTimeoutMillis = 30_000; connectTimeoutMillis = 10_000; socketTimeoutMillis = 20_000 }
    engine {
        config {
            connectTimeout(10, TimeUnit.SECONDS)
            followRedirects(true)
            retryOnConnectionFailure(true)
        }
    }
}

class HttpError(val code: Int, msg: String) : Exception(msg)

/**
 * All network access of the dashboard. What leaves the machine:
 *  - Open-Meteo / NWS / air quality: the home coordinates (4 decimals)
 *  - geocoding: the typed city/ZIP
 *  - NHC + news feeds: plain GETs, nothing about the user
 * The same User-Agent is sent everywhere: app name + project page (the contact api.weather.gov asks for).
 * It is identical for every install: no e-mail, no install id.
 */
open class HomeApi(private val http: HttpClient, private val userAgent: String = USER_AGENT) {
    companion object {
        const val USER_AGENT = "home-dashboard (github.com/gainey666/home-dashboard)"
    }

    private suspend fun get(url: String, accept: String? = null): HttpResponse {
        val host = url.substringAfter("://").substringBefore('/')
        val r = try {
            http.get(url) {
                header(HttpHeaders.UserAgent, userAgent)
                if (accept != null) header(HttpHeaders.Accept, accept)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            throw IOException(NetErrors.describe(e, host), e)
        }
        if (!r.status.isSuccess()) {
            val body = runCatching { r.bodyAsText().take(300) }.getOrDefault("")
            val detail = runCatching { lenientJson.parseToJsonElement(body).let { it["detail"].str() ?: it["reason"].str() } }.getOrNull()
            throw HttpError(r.status.value, "HTTP ${r.status.value} from $host" + (detail?.let { ": $it" } ?: ""))
        }
        return r
    }

    suspend fun text(url: String, accept: String? = null): String = get(url, accept).bodyAsText()
    suspend fun bytes(url: String): ByteArray = get(url).readRawBytes()

    private var pointCache: Pair<String, Nws.Point>? = null

    suspend fun nwsPoint(lat: Double, lon: Double): Nws.Point {
        val key = Nws.pointUrl(lat, lon)
        pointCache?.let { if (it.first == key) return it.second }
        val p = Nws.parsePoint(text(key, "application/geo+json"))
        pointCache = key to p
        return p
    }

    open suspend fun forecast(cfg: DashboardConfig): Forecast {
        val lat = cfg.location.lat ?: error("Location not set")
        val lon = cfg.location.lon ?: error("Location not set")
        return if (cfg.weatherSource == "nws") {
            val p = nwsPoint(lat, lon)
            val hours = Nws.parseHourly(text(p.hourlyUrl, "application/geo+json"), cfg.units)
            val days = Nws.parseDaily(text(p.forecastUrl, "application/geo+json"), cfg.units, p.zone).map { d ->
                val (sr, ss) = Astro.sunTimes(d.date, lat, lon)
                d.copy(sunrise = sr, sunset = ss)
            }
            val h0 = hours.firstOrNull()
            val cur = h0?.let { Current(it.time, it.temp, null, it.humidity, null, null, null, it.text, null, null, it.wind, it.windDir, null, it.isDay, null) }
            Forecast("NWS", p.zone, cur, hours, days, emptyList(), cfg.units)
        } else {
            OpenMeteo.parseForecast(text(OpenMeteo.forecastUrl(lat, lon, cfg.units, cfg.hourlyHours, cfg.dailyDays)), cfg.units)
        }
    }

    open suspend fun air(lat: Double, lon: Double): AirQuality = OpenMeteo.parseAir(text(OpenMeteo.airUrl(lat, lon)))
    open suspend fun alerts(lat: Double, lon: Double): List<Alert> = AlertSort.sort(Nws.parseAlerts(text(Nws.alertsUrl(lat, lon), "application/geo+json")))
    open suspend fun storms(): List<Storm> = Tropics.parseCurrentStorms(text(Tropics.CURRENT_STORMS_URL))
    open suspend fun outlook(): List<Outlook> = Tropics.parseOutlook(text(Tropics.GTWO_URL))
    open suspend fun geocode(query: String): List<Place> = OpenMeteo.parseGeocode(text(OpenMeteo.geocodeUrl(query)))
    open suspend fun feed(f: Feed, max: Int): List<NewsItem> = Feeds.parse(f.name, text(f.url, "application/rss+xml, application/atom+xml, application/xml, text/xml;q=0.9, */*;q=0.5"), max)
}
