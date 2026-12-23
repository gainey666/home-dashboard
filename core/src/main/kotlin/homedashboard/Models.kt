package homedashboard

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Values are already in the configured units (see [Units]). Nullable = the source did not provide it. */
data class Current(
    val time: Instant,
    val temp: Double?,
    val feels: Double?,
    val humidity: Int?,
    val dewPoint: Double?,
    val precip: Double?,
    val code: Int?,
    val text: String,
    val cloud: Int?,
    val pressureMb: Double?,
    val wind: Double?,
    val windDir: Int?,
    val gust: Double?,
    val isDay: Boolean,
    val uv: Double?,
)

data class Hour(
    val time: Instant,
    val temp: Double?,
    val feels: Double?,
    val pop: Int?,
    val precip: Double?,
    val code: Int?,
    val text: String,
    val wind: Double?,
    val windDir: Int?,
    val gust: Double?,
    val uv: Double?,
    val isDay: Boolean,
    val humidity: Int? = null,
)

data class Day(
    val date: LocalDate,
    val code: Int?,
    val text: String,
    val hi: Double?,
    val lo: Double?,
    val feelsHi: Double?,
    val feelsLo: Double?,
    val precipSum: Double?,
    val pop: Int?,
    val windMax: Double?,
    val gustMax: Double?,
    val windDir: Int?,
    val sunrise: Instant?,
    val sunset: Instant?,
    val uvMax: Double?,
    val detail: String = "",
)

/** 15-minute precipitation (Open-Meteo only) for the "rain in the next hour" hint. */
data class Quarter(val time: Instant, val precip: Double?, val pop: Int?)

data class Forecast(
    val source: String,
    val zone: ZoneId,
    val current: Current?,
    val hours: List<Hour>,
    val days: List<Day>,
    val quarters: List<Quarter> = emptyList(),
    val units: Units = Units(),
)

data class AirQuality(
    val usAqi: Int?,
    val pm25: Double?,
    val pm10: Double?,
    val ozone: Double?,
    val uv: Double?,
    /** Only species the model actually covers (CAMS pollen is Europe-only, so usually empty in the US). */
    val pollen: Map<String, Double>,
)

data class Place(
    val name: String,
    val admin1: String,
    val country: String,
    val lat: Double,
    val lon: Double,
    val timezone: String,
    val population: Long?,
) {
    val label get() = listOf(name, admin1, country).filter { it.isNotBlank() }.distinct().joinToString(", ")
}

data class NewsItem(
    val feed: String,
    val title: String,
    val link: String,
    val summary: String,
    val published: Instant?,
)

/** Generic "may be loading / failed / stale" wrapper used by the controller's StateFlows. */
data class Loadable<T>(
    val value: T? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val updated: Instant? = null,
)
