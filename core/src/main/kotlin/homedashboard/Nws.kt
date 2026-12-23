package homedashboard

import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import kotlin.math.roundToInt

/** api.weather.gov (US only, free, no key; asks for a User-Agent with a contact - we send the app name and project page, see HomeApi.USER_AGENT). */
object Nws {
    const val BASE = "https://api.weather.gov"

    data class Point(
        val forecastUrl: String,
        val hourlyUrl: String,
        val city: String,
        val state: String,
        val zone: ZoneId,
        val office: String,
        val countyZone: String,
    )

    fun pointUrl(lat: Double, lon: Double) = "$BASE/points/${OpenMeteo.fmt(lat)},${OpenMeteo.fmt(lon)}"
    fun alertsUrl(lat: Double, lon: Double) = "$BASE/alerts/active?point=${OpenMeteo.fmt(lat)},${OpenMeteo.fmt(lon)}"

    fun parsePoint(text: String): Point {
        val p = lenientJson.parseToJsonElement(text)["properties"]
            ?: error(lenientJson.parseToJsonElement(text)["detail"].str() ?: "NWS: no forecast for this point (outside the US?)")
        val rel = p["relativeLocation"]["properties"]
        return Point(
            forecastUrl = p["forecast"].str() ?: error("NWS: no forecast URL"),
            hourlyUrl = p["forecastHourly"].str() ?: error("NWS: no hourly forecast URL"),
            city = rel["city"].str() ?: "", state = rel["state"].str() ?: "",
            zone = runCatching { ZoneId.of(p["timeZone"].str()) }.getOrElse { ZoneId.systemDefault() },
            office = p["gridId"].str() ?: "", countyZone = p["county"].str()?.substringAfterLast('/') ?: "",
        )
    }

    private val speedRe = Regex("""(\d+(?:\.\d+)?)""")

    /** "5 mph", "5 to 10 mph", "10 km/h" -> highest number, converted to the configured wind unit. */
    fun parseWind(s: String?, units: Units): Double? {
        if (s.isNullOrBlank()) return null
        val n = speedRe.findAll(s).mapNotNull { it.value.toDoubleOrNull() }.maxOrNull() ?: return null
        val mph = if ("km" in s) n / 1.609344 else n
        return UnitConv.windFromMph(mph, units.wind)
    }

    private fun temp(p: kotlinx.serialization.json.JsonElement?, units: Units): Double? {
        val t = p["temperature"]
        val v = t.dbl() ?: t["value"].dbl() ?: return null
        val unit = p["temperatureUnit"].str() ?: if (t["unitCode"].str()?.endsWith("degC") == true) "C" else "F"
        val f = if (unit == "C") v * 9 / 5 + 32 else v
        return UnitConv.tempFromF(f, units.temperature)
    }

    private fun parseTime(s: String?): Instant? = s?.let { runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull() }

    /** Hourly forecast (~156 h). No feels-like / gust / precip amount in this product. */
    fun parseHourly(text: String, units: Units): List<Hour> {
        val periods = lenientJson.parseToJsonElement(text)["properties"]["periods"].arr() ?: return emptyList()
        return periods.mapNotNull { p ->
            val t = parseTime(p["startTime"].str()) ?: return@mapNotNull null
            val short = p["shortForecast"].str() ?: ""
            Hour(t, temp(p, units), null, p["probabilityOfPrecipitation"]["value"].lng()?.toInt() ?: 0, null, null, short,
                parseWind(p["windSpeed"].str(), units), Compass.toDegrees(p["windDirection"].str()), null, null,
                p["isDaytime"].bool() ?: true, p["relativeHumidity"]["value"].lng()?.toInt())
        }
    }

    /** 12-hour periods ("Thursday", "Thursday Night") folded into days. */
    fun parseDaily(text: String, units: Units, zone: ZoneId): List<Day> {
        val periods = lenientJson.parseToJsonElement(text)["properties"]["periods"].arr() ?: return emptyList()
        val byDate = linkedMapOf<java.time.LocalDate, MutableList<kotlinx.serialization.json.JsonElement>>()
        for (p in periods) {
            val t = parseTime(p["startTime"].str()) ?: continue
            byDate.getOrPut(t.atZone(zone).toLocalDate()) { mutableListOf() } += p
        }
        return byDate.map { (date, ps) ->
            val day = ps.firstOrNull { it["isDaytime"].bool() == true }
            val night = ps.lastOrNull { it["isDaytime"].bool() == false }   // "Thursday Night", not the 2 AM "Overnight"
            val main = day ?: night!!
            val pops = ps.mapNotNull { it["probabilityOfPrecipitation"]["value"].lng()?.toInt() }
            val sr: Instant? = null; val ss: Instant? = null   // NWS has no sun times: HomeApi fills them from Astro
            Day(date, null, main["shortForecast"].str() ?: "", day?.let { temp(it, units) }, night?.let { temp(it, units) }, null, null,
                null, pops.maxOrNull(), ps.mapNotNull { parseWind(it["windSpeed"].str(), units) }.maxOrNull(), null,
                Compass.toDegrees(main["windDirection"].str()), sr, ss, null,
                detail = ps.joinToString("\n") { "${it["name"].str()}: ${it["detailedForecast"].str() ?: ""}" })
        }
    }

    /** End of the event in the weather service's own event code (VTEC) when it lasts until further notice. */
    private const val VTEC_NO_END = "-000000T0000Z/"

    fun parseAlerts(text: String): List<Alert> {
        val feats = lenientJson.parseToJsonElement(text)["features"].arr() ?: return emptyList()
        return feats.mapNotNull { f ->
            val p = f["properties"] ?: return@mapNotNull null
            val status = p["status"].str() ?: "Actual"
            val type = p["messageType"].str() ?: "Alert"
            if (!status.equals("Actual", true) || type.equals("Cancel", true)) return@mapNotNull null
            Alert(
                id = p["id"].str() ?: f["id"].str() ?: return@mapNotNull null,
                event = p["event"].str() ?: "Alert",
                headline = p["headline"].str() ?: "",
                nwsHeadline = p["parameters"]["NWSheadline"].strList().firstOrNull() ?: "",
                severity = p["severity"].str() ?: "Unknown",
                certainty = p["certainty"].str() ?: "",
                urgency = p["urgency"].str() ?: "",
                areaDesc = p["areaDesc"].str() ?: "",
                description = p["description"].str() ?: "",
                instruction = p["instruction"].str() ?: "",
                sent = parseTime(p["sent"].str()),
                onset = parseTime(p["onset"].str()) ?: parseTime(p["effective"].str()),
                ends = parseTime(p["ends"].str()),   // may be null; "expires" is about the message, not the event
                sender = p["senderName"].str() ?: "",
                url = p["@id"].str() ?: f["id"].str() ?: "",
                expires = parseTime(p["expires"].str()),
                untilFurtherNotice = p["parameters"]["VTEC"].strList().any { it.trim().endsWith(VTEC_NO_END) },
            )
        }
    }
}

object UnitConv {
    fun tempFromF(f: Double, unit: String) = if (unit == "celsius") (f - 32) * 5 / 9 else f
    fun toF(v: Double, unit: String) = if (unit == "celsius") v * 9 / 5 + 32 else v
    fun windFromMph(mph: Double, unit: String) = when (unit) { "kmh" -> mph * 1.609344; "ms" -> mph * 0.44704; "kn" -> mph / 1.150779; else -> mph }
    fun windToMph(v: Double, unit: String) = when (unit) { "kmh" -> v / 1.609344; "ms" -> v / 0.44704; "kn" -> v * 1.150779; else -> v }
    fun precipToInch(v: Double, unit: String) = if (unit == "mm") v / 25.4 else v
    fun ktToMph(kt: Int) = (kt * 1.150779).roundToInt()
}

object Compass {
    private val NAMES = listOf("N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW")
    fun name(deg: Double): String = NAMES[(((deg % 360 + 360) % 360) / 22.5 + 0.5).toInt() % 16]
    fun name(deg: Int?): String = deg?.let { name(it.toDouble()) } ?: ""
    fun toDegrees(s: String?): Int? = s?.trim()?.uppercase()?.let { NAMES.indexOf(it) }?.takeIf { it >= 0 }?.let { (it * 22.5).roundToInt() }
}
