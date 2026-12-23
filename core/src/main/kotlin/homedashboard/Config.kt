package homedashboard

import kotlinx.serialization.Serializable

/**
 * config.json. Location starts EMPTY (lat/lon null): the UI shows a first-run prompt with a city/ZIP search.
 * Nothing is guessed or looked up automatically.
 */
@Serializable
data class DashboardConfig(
    val location: HomeLocation = HomeLocation(),
    /** "open-meteo" (default, worldwide) or "nws" (api.weather.gov, US only). Alerts always come from NWS. */
    val weatherSource: String = "open-meteo",
    val units: Units = Units(),
    val refresh: Refresh = Refresh(),
    /** Optional second clock, IANA zone id like "UTC" or "America/New_York"; empty = hidden. */
    val secondTimeZone: String = "",
    val secondTimeZoneLabel: String = "",
    val clock24h: Boolean = false,
    /** Hours shown in the hourly graph (72 = 3 days minimum, max 240). */
    val hourlyHours: Int = 120,
    /** Days in the daily list (7..16 with Open-Meteo; NWS gives 7). */
    val dailyDays: Int = 10,
    val feeds: List<Feed> = DEFAULT_FEEDS,
    val newsPerFeed: Int = 20,
    /** Desktop notification when a new NWS *Warning* appears for home. */
    val notifyWarnings: Boolean = true,
    /** NHC outlook graphics to show: "atl", "pac" (East Pacific), "cpac". */
    val outlookBasins: List<String> = listOf("atl"),
    /** Show the Radar tab (US only). Off = the tab is hidden and nothing is downloaded for it. */
    val radar: Boolean = true,
    /** "system" | "dark" | "light" */
    val theme: String = "system",
    /** Full-screen wall/TV mode (F11 toggles). */
    val kiosk: Boolean = false,
    val textScale: Float = 1f,
    val softwareRendering: Boolean = false,
)

@Serializable
data class HomeLocation(
    val name: String = "",
    val lat: Double? = null,
    val lon: Double? = null,
    /** IANA zone of the place (from geocoding). Times are shown in this zone; empty = use the zone the forecast reports. */
    val timezone: String = "",
) {
    val isSet get() = lat != null && lon != null
}

@Serializable
data class Units(
    /** "fahrenheit" | "celsius" */
    val temperature: String = "fahrenheit",
    /** "mph" | "kmh" | "ms" | "kn" */
    val wind: String = "mph",
    /** "inch" | "mm" */
    val precipitation: String = "inch",
) {
    val tempLabel get() = if (temperature == "celsius") "°C" else "°F"
    val windLabel get() = when (wind) { "kmh" -> "km/h"; "ms" -> "m/s"; "kn" -> "kn"; else -> "mph" }
    val precipLabel get() = if (precipitation == "mm") "mm" else "in"
}

@Serializable
data class Refresh(
    val weatherMinutes: Int = 15,
    val alertsMinutes: Int = 2,
    val tropicsMinutes: Int = 15,
    val airMinutes: Int = 60,
    val newsMinutes: Int = 30,
    val radarMinutes: Int = 5,
)

@Serializable
data class Feed(val name: String, val url: String, val enabled: Boolean = true)

/** Default news feeds: official publisher feeds only. Add, remove or disable feeds in Settings. */
val DEFAULT_FEEDS = listOf(
    Feed("NPR News", "https://feeds.npr.org/1001/rss.xml"),
    Feed("BBC News", "https://feeds.bbci.co.uk/news/world/rss.xml"),   // the name that the BBC's terms ask for
    Feed("NHC Atlantic", "https://www.nhc.noaa.gov/index-at.xml"),
    Feed("SPC Severe Weather", "https://www.spc.noaa.gov/products/spcrss.xml"),
)
