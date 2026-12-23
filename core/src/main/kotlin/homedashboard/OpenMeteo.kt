package homedashboard

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

internal val lenientJson = Json { ignoreUnknownKeys = true; isLenient = true }

// ---- small JsonElement helpers (tolerant: wrong type or missing = null) ----
internal fun JsonElement?.obj(): JsonObject? = this as? JsonObject
internal fun JsonElement?.arr(): JsonArray? = this as? JsonArray
internal fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
internal fun JsonElement?.dbl(): Double? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.let { it.doubleOrNull ?: it.content.toDoubleOrNull() }
internal fun JsonElement?.lng(): Long? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }
internal fun JsonElement?.bool(): Boolean? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.let { it.booleanOrNull ?: it.longOrNull?.let { n -> n != 0L } }
internal operator fun JsonElement?.get(key: String): JsonElement? = (this as? JsonObject)?.get(key)
internal fun JsonElement?.strList(): List<String> = arr()?.mapNotNull { it.str() } ?: emptyList()

private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8)

/** Open-Meteo (free, no key, no account). Only the coordinates are sent; the place search sends the text that was typed. */
object OpenMeteo {
    /** [Forecast.source] of a forecast from here. Its licence requires a link next to the data. */
    const val SOURCE = "Open-Meteo"

    private const val HOURLY = "temperature_2m,apparent_temperature,precipitation_probability,precipitation,weather_code," +
        "wind_speed_10m,wind_direction_10m,wind_gusts_10m,uv_index,is_day,relative_humidity_2m"
    private const val DAILY = "weather_code,temperature_2m_max,temperature_2m_min,apparent_temperature_max,apparent_temperature_min," +
        "precipitation_sum,precipitation_probability_max,wind_speed_10m_max,wind_gusts_10m_max,wind_direction_10m_dominant," +
        "sunrise,sunset,uv_index_max"
    private const val CURRENT = "temperature_2m,apparent_temperature,relative_humidity_2m,dew_point_2m,precipitation,weather_code," +
        "cloud_cover,pressure_msl,wind_speed_10m,wind_direction_10m,wind_gusts_10m,is_day,uv_index"

    fun forecastUrl(lat: Double, lon: Double, units: Units, hourlyHours: Int, dailyDays: Int): String {
        val days = maxOf(dailyDays, (hourlyHours + 23) / 24 + 1).coerceIn(3, 16)
        return "https://api.open-meteo.com/v1/forecast?latitude=${fmt(lat)}&longitude=${fmt(lon)}" +
            "&current=$CURRENT&minutely_15=precipitation,precipitation_probability&hourly=$HOURLY&daily=$DAILY" +
            "&temperature_unit=${units.temperature}&wind_speed_unit=${units.wind}&precipitation_unit=${units.precipitation}" +
            "&timezone=auto&timeformat=unixtime&forecast_days=$days&forecast_minutely_15=8"
    }

    fun airUrl(lat: Double, lon: Double) = "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=${fmt(lat)}&longitude=${fmt(lon)}" +
        "&current=us_aqi,pm2_5,pm10,ozone,uv_index,alder_pollen,birch_pollen,grass_pollen,mugwort_pollen,olive_pollen,ragweed_pollen" +
        "&timezone=auto&timeformat=unixtime"

    /** City name or ZIP code. A bare 5-digit query is treated as a US ZIP. */
    fun geocodeUrl(query: String): String {
        val q = query.trim()
        val zip = Regex("""^\d{5}$""").matches(q)
        return "https://geocoding-api.open-meteo.com/v1/search?name=${enc(q)}&count=10&language=en&format=json" + if (zip) "&countryCode=US" else ""
    }

    /** 4 decimals = ~11 m; enough for a forecast, no need to send more precision than that. */
    fun fmt(d: Double) = "%.4f".format(java.util.Locale.ROOT, d)

    fun parseForecast(text: String, units: Units = Units()): Forecast {
        val root = lenientJson.parseToJsonElement(text)
        root["error"].bool()?.let { if (it) error(root["reason"].str() ?: "Open-Meteo error") }
        val zone = runCatching { ZoneId.of(root["timezone"].str()) }.getOrElse { ZoneOffset.ofTotalSeconds((root["utc_offset_seconds"].lng() ?: 0).toInt()) }
        val offset = root["utc_offset_seconds"].lng() ?: 0

        val c = root["current"].obj()
        val current = c?.let {
            val code = it["weather_code"].lng()?.toInt()
            val isDay = it["is_day"].bool() ?: true
            Current(
                time = Instant.ofEpochSecond(it["time"].lng() ?: 0),
                temp = it["temperature_2m"].dbl(), feels = it["apparent_temperature"].dbl(),
                humidity = it["relative_humidity_2m"].lng()?.toInt(), dewPoint = it["dew_point_2m"].dbl(),
                precip = it["precipitation"].dbl(), code = code, text = WeatherCodes.text(code),
                cloud = it["cloud_cover"].lng()?.toInt(), pressureMb = it["pressure_msl"].dbl(),
                wind = it["wind_speed_10m"].dbl(), windDir = it["wind_direction_10m"].lng()?.toInt(), gust = it["wind_gusts_10m"].dbl(),
                isDay = isDay, uv = it["uv_index"].dbl(),
            )
        }

        val h = root["hourly"].obj()
        val hours = if (h == null) emptyList() else {
            val t = h["time"].arr() ?: JsonArray(emptyList())
            fun col(k: String) = h[k].arr()
            val temp = col("temperature_2m"); val feels = col("apparent_temperature"); val pop = col("precipitation_probability")
            val pr = col("precipitation"); val code = col("weather_code"); val ws = col("wind_speed_10m"); val wd = col("wind_direction_10m")
            val wg = col("wind_gusts_10m"); val uv = col("uv_index"); val day = col("is_day"); val rh = col("relative_humidity_2m")
            t.indices.map { i ->
                val cd = code?.getOrNull(i).lng()?.toInt()
                Hour(Instant.ofEpochSecond(t[i].lng() ?: 0), temp?.getOrNull(i).dbl(), feels?.getOrNull(i).dbl(), pop?.getOrNull(i).lng()?.toInt(),
                    pr?.getOrNull(i).dbl(), cd, WeatherCodes.text(cd), ws?.getOrNull(i).dbl(), wd?.getOrNull(i).lng()?.toInt(),
                    wg?.getOrNull(i).dbl(), uv?.getOrNull(i).dbl(), day?.getOrNull(i).bool() ?: true, rh?.getOrNull(i).lng()?.toInt())
            }
        }

        val d = root["daily"].obj()
        val days = if (d == null) emptyList() else {
            val t = d["time"].arr() ?: JsonArray(emptyList())
            fun col(k: String) = d[k].arr()
            val code = col("weather_code"); val hi = col("temperature_2m_max"); val lo = col("temperature_2m_min")
            val fhi = col("apparent_temperature_max"); val flo = col("apparent_temperature_min"); val ps = col("precipitation_sum")
            val pp = col("precipitation_probability_max"); val wm = col("wind_speed_10m_max"); val gm = col("wind_gusts_10m_max")
            val wd = col("wind_direction_10m_dominant"); val sr = col("sunrise"); val ss = col("sunset"); val uv = col("uv_index_max")
            t.indices.map { i ->
                // daily "time" is local midnight as unix time: shift by the UTC offset to get the calendar date
                val date = LocalDate.ofEpochDay(Math.floorDiv((t[i].lng() ?: 0) + offset, 86400L))
                val cd = code?.getOrNull(i).lng()?.toInt()
                Day(date, cd, WeatherCodes.text(cd), hi?.getOrNull(i).dbl(), lo?.getOrNull(i).dbl(), fhi?.getOrNull(i).dbl(), flo?.getOrNull(i).dbl(),
                    ps?.getOrNull(i).dbl(), pp?.getOrNull(i).lng()?.toInt(), wm?.getOrNull(i).dbl(), gm?.getOrNull(i).dbl(),
                    wd?.getOrNull(i).lng()?.toInt(), sr?.getOrNull(i).lng()?.let(Instant::ofEpochSecond),
                    ss?.getOrNull(i).lng()?.let(Instant::ofEpochSecond), uv?.getOrNull(i).dbl())
            }
        }

        val m = root["minutely_15"].obj()
        val quarters = m?.let {
            val t = it["time"].arr() ?: JsonArray(emptyList())
            val p = it["precipitation"].arr(); val pp = it["precipitation_probability"].arr()
            t.indices.map { i -> Quarter(Instant.ofEpochSecond(t[i].lng() ?: 0), p?.getOrNull(i).dbl(), pp?.getOrNull(i).lng()?.toInt()) }
        } ?: emptyList()

        return Forecast(SOURCE, zone, current, hours, days, quarters, units)
    }

    fun parseAir(text: String): AirQuality {
        val c = lenientJson.parseToJsonElement(text)["current"]
        val pollen = linkedMapOf<String, Double>()
        for ((k, label) in listOf("grass_pollen" to "Grass", "ragweed_pollen" to "Ragweed", "birch_pollen" to "Birch",
            "alder_pollen" to "Alder", "olive_pollen" to "Olive", "mugwort_pollen" to "Mugwort")) {
            c[k].dbl()?.let { pollen[label] = it }
        }
        return AirQuality(c["us_aqi"].lng()?.toInt(), c["pm2_5"].dbl(), c["pm10"].dbl(), c["ozone"].dbl(), c["uv_index"].dbl(), pollen)
    }

    fun parseGeocode(text: String): List<Place> {
        val r = lenientJson.parseToJsonElement(text)["results"].arr() ?: return emptyList()
        return r.mapNotNull { p ->
            val lat = p["latitude"].dbl() ?: return@mapNotNull null
            val lon = p["longitude"].dbl() ?: return@mapNotNull null
            Place(p["name"].str() ?: "", p["admin1"].str() ?: "", p["country"].str() ?: p["country_code"].str() ?: "",
                lat, lon, p["timezone"].str() ?: "", p["population"].lng())
        }
    }
}

/** WMO weather interpretation codes (Open-Meteo `weather_code`). */
object WeatherCodes {
    fun text(code: Int?): String = when (code) {
        null -> ""
        0 -> "Clear"
        1 -> "Mainly clear"
        2 -> "Partly cloudy"
        3 -> "Overcast"
        45 -> "Fog"
        48 -> "Freezing fog"
        51 -> "Light drizzle"
        53 -> "Drizzle"
        55 -> "Heavy drizzle"
        56, 57 -> "Freezing drizzle"
        61 -> "Light rain"
        63 -> "Rain"
        65 -> "Heavy rain"
        66, 67 -> "Freezing rain"
        71 -> "Light snow"
        73 -> "Snow"
        75 -> "Heavy snow"
        77 -> "Snow grains"
        80 -> "Light showers"
        81 -> "Showers"
        82 -> "Violent showers"
        85, 86 -> "Snow showers"
        95 -> "Thunderstorm"
        96, 99 -> "Thunderstorm, hail"
        else -> "Code $code"
    }

    enum class Kind { CLEAR, PARTLY, CLOUDY, FOG, DRIZZLE, RAIN, SNOW, STORM, UNKNOWN }

    fun kind(code: Int?, text: String = ""): Kind {
        if (code != null) return when (code) {
            0, 1 -> Kind.CLEAR
            2 -> Kind.PARTLY
            3 -> Kind.CLOUDY
            45, 48 -> Kind.FOG
            51, 53, 55, 56, 57 -> Kind.DRIZZLE
            61, 63, 65, 66, 67, 80, 81, 82 -> Kind.RAIN
            71, 73, 75, 77, 85, 86 -> Kind.SNOW
            95, 96, 99 -> Kind.STORM
            else -> Kind.UNKNOWN
        }
        val t = text.lowercase()   // NWS has text only
        return when {
            "thunder" in t || "tstm" in t -> Kind.STORM
            "snow" in t || "sleet" in t || "flurr" in t -> Kind.SNOW
            "drizzle" in t -> Kind.DRIZZLE
            "rain" in t || "shower" in t -> Kind.RAIN
            "fog" in t || "haze" in t || "smoke" in t -> Kind.FOG
            "partly" in t || "mostly sunny" in t || "mostly clear" in t -> Kind.PARTLY
            "cloudy" in t || "overcast" in t -> Kind.CLOUDY
            "sunny" in t || "clear" in t || "fair" in t -> Kind.CLEAR
            else -> Kind.UNKNOWN
        }
    }

    /** Monochrome BMP symbols (present in every system font fallback; no colour-emoji font needed). */
    fun glyph(code: Int?, text: String = "", isDay: Boolean = true): String = when (kind(code, text)) {
        Kind.CLEAR -> if (isDay) "☀" else "☾"
        Kind.PARTLY -> if (isDay) "⛅" else "☁"
        Kind.CLOUDY -> "☁"
        Kind.FOG -> "≋"
        Kind.DRIZZLE -> "☂"
        Kind.RAIN -> "☔"
        Kind.SNOW -> "❄"
        Kind.STORM -> "⚡"
        Kind.UNKNOWN -> "·"
    }
}
