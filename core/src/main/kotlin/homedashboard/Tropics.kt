package homedashboard

import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.roundToInt

data class Storm(
    val id: String,              // "al092024"
    val binNumber: String,       // "AT4"
    val name: String,
    val classification: String,  // TD TS HU STD STS PTC PT ...
    val intensityKt: Int?,
    val pressureMb: Int?,
    val lat: Double?,
    val lon: Double?,
    val movementDir: Int?,
    val movementMph: Int?,
    val lastUpdate: Instant?,
    val advisoryNum: String,
    val advisoryIssued: Instant?,
    val advisoryUrl: String,
    val graphicsUrl: String,
    val discussionUrl: String,
    val hasWatchesWarnings: Boolean,
    val hasSurgeProducts: Boolean,
) {
    val windMph: Int? get() = intensityKt?.let { UnitConv.ktToMph(it) }
    val category: Int? get() = if (classification == "HU" || classification == "TY") Tropics.category(intensityKt) else null
    val typeName: String get() = Tropics.typeName(classification, intensityKt)

    /** NHC graphics folder: al092024 -> AT09, ep102024 -> EP10, cp012024 -> CP01. */
    val coneImageUrl: String get() {
        val basin = id.take(2).lowercase()
        val num = id.drop(2).take(2)
        val dir = when (basin) { "al" -> "AT"; "ep" -> "EP"; "cp" -> "CP"; else -> basin.uppercase() } + num
        return "https://www.nhc.noaa.gov/storm_graphics/$dir/${id.uppercase()}_5day_cone_with_line_and_wind.png"
    }
}

data class OutlookSystem(val title: String, val text: String, val chance48h: Int?, val chance7d: Int?)

data class Outlook(
    val basin: String,           // "atl" | "pac" | "cpac"
    val title: String,
    val text: String,
    val systems: List<OutlookSystem>,
    val image2d: String,
    val image7d: String,
    val link: String,
)

object Tropics {
    const val CURRENT_STORMS_URL = "https://www.nhc.noaa.gov/CurrentStorms.json"
    const val GTWO_URL = "https://www.nhc.noaa.gov/gtwo.xml"

    /** Saffir-Simpson from 1-minute sustained wind in knots. */
    fun category(kt: Int?): Int? = when {
        kt == null || kt < 64 -> null
        kt >= 137 -> 5
        kt >= 113 -> 4
        kt >= 96 -> 3
        kt >= 83 -> 2
        else -> 1
    }

    fun typeName(cls: String, kt: Int?): String = when (cls.uppercase()) {
        "HU" -> category(kt)?.let { if (it >= 3) "Major Hurricane (Cat $it)" else "Hurricane (Cat $it)" } ?: "Hurricane"
        "TY" -> "Typhoon"
        "TS" -> "Tropical Storm"
        "TD" -> "Tropical Depression"
        "STS" -> "Subtropical Storm"
        "STD" -> "Subtropical Depression"
        "PTC" -> "Potential Tropical Cyclone"
        "PT", "PC" -> "Post-Tropical Cyclone"
        "RL", "LO" -> "Remnant Low"
        "DB" -> "Disturbance"
        else -> cls
    }

    fun parseCurrentStorms(text: String): List<Storm> {
        val arr = lenientJson.parseToJsonElement(text)["activeStorms"].arr() ?: return emptyList()
        return arr.map { s ->
            val adv = s["publicAdvisory"]
            Storm(
                id = s["id"].str() ?: "", binNumber = s["binNumber"].str() ?: "", name = s["name"].str() ?: "",
                classification = s["classification"].str() ?: "",
                intensityKt = s["intensity"].dbl()?.roundToInt(), pressureMb = s["pressure"].dbl()?.roundToInt(),
                lat = s["latitudeNumeric"].dbl() ?: Geo.parseNhcCoord(s["latitude"].str()),
                lon = s["longitudeNumeric"].dbl() ?: Geo.parseNhcCoord(s["longitude"].str()),
                movementDir = s["movementDir"].dbl()?.roundToInt(), movementMph = s["movementSpeed"].dbl()?.roundToInt(),
                lastUpdate = s["lastUpdate"].str()?.let { runCatching { Instant.parse(it) }.getOrNull() },
                advisoryNum = adv["advNum"].str() ?: "",
                advisoryIssued = adv["issuance"].str()?.let { runCatching { Instant.parse(it) }.getOrNull() },
                advisoryUrl = adv["url"].str() ?: "",
                graphicsUrl = s["forecastGraphics"]["url"].str() ?: "https://www.nhc.noaa.gov/",
                discussionUrl = s["forecastDiscussion"]["url"].str() ?: "",
                hasWatchesWarnings = s["windWatchesWarnings"].obj() != null,
                hasSurgeProducts = s["stormSurgeWatchWarningGIS"].obj() != null || s["potentialStormSurgeFloodingGIS"].obj() != null,
            )
        }
    }

    /**
     * NHC's routine schedule: full advisories at 03/09/15/21 UTC; with coastal watches/warnings in effect an
     * intermediate advisory is added every 3 h in between (00/06/12/18 UTC). An estimate - specials can come any time.
     */
    fun nextAdvisory(storm: Storm, now: Instant): Instant {
        val hours = if (storm.hasWatchesWarnings) listOf(0, 3, 6, 9, 12, 15, 18, 21) else listOf(3, 9, 15, 21)
        val day = now.atZone(ZoneOffset.UTC).toLocalDate()
        for (d in 0..1) for (h in hours) {
            val t = day.plusDays(d.toLong()).atTime(h, 0).toInstant(ZoneOffset.UTC)
            if (t.isAfter(now)) return t
        }
        return now.plus(Duration.ofHours(6))
    }

    data class Relative(val miles: Double, val bearingDeg: Double, val compass: String)

    /** Where the storm is as seen from home. */
    fun fromHome(storm: Storm, homeLat: Double, homeLon: Double): Relative? {
        val lat = storm.lat ?: return null; val lon = storm.lon ?: return null
        val b = Geo.bearingDeg(homeLat, homeLon, lat, lon)
        return Relative(Geo.distanceMiles(homeLat, homeLon, lat, lon), b, Compass.name(b))
    }

    fun outlookImage(basin: String, days: Int) = "https://www.nhc.noaa.gov/xgtwo/two_${basin}_${days}d0.png"

    private val imgRe = Regex("""<img[^>]+src="([^"]+)"""", RegexOption.IGNORE_CASE)
    private val chance48 = Regex("""Formation chance through 48 hours\.\.\.\s*\w+\.\.\.\s*(?:near\s+)?(\d+)\s*percent""", RegexOption.IGNORE_CASE)
    private val chance7 = Regex("""Formation chance through 7 days\.\.\.\s*\w+\.\.\.\s*(?:near\s+)?(\d+)\s*percent""", RegexOption.IGNORE_CASE)

    /** gtwo.xml (Graphical Tropical Weather Outlook RSS): one item per basin, text in HTML inside CDATA. */
    fun parseOutlook(xml: String): List<Outlook> = Feeds.parseRaw(xml).mapNotNull { item ->
        val link = item.link
        val basinParam = Regex("""basin=(\w+)""").find(link)?.groupValues?.get(1) ?: return@mapNotNull null
        val basin = when (basinParam) { "atlc" -> "atl"; "epac" -> "pac"; "cpac" -> "cpac"; else -> basinParam }
        val html = item.descriptionHtml
        val body = html.substringAfter("textproduct", html)
        val text = Html.toText(body.substringAfter('>')).trim()
        val systems = parseSystems(text)
        Outlook(basin, item.title.ifBlank { basinName(basin) + " Outlook" }, text, systems,
            outlookImage(basin, 2), outlookImage(basin, 7), link)
    }

    fun basinName(b: String) = when (b) { "atl" -> "Atlantic"; "pac" -> "Eastern Pacific"; "cpac" -> "Central Pacific"; else -> b }

    private fun parseSystems(text: String): List<OutlookSystem> {
        val lines = text.lines()
        val out = ArrayList<OutlookSystem>()
        var title: String? = null
        val buf = StringBuilder()
        fun flush() {
            val t = title ?: return
            val body = buf.toString().trim()
            out += OutlookSystem(t, body, chance48.find(body)?.groupValues?.get(1)?.toIntOrNull(), chance7.find(body)?.groupValues?.get(1)?.toIntOrNull())
            title = null; buf.clear()
        }
        for (l in lines) {
            val m = Regex("""^(\d+)\.\s+(.+?):?\s*$""").find(l.trim())
            if (m != null && l.trim().endsWith(":")) { flush(); title = m.groupValues[2].trimEnd(':'); continue }
            if (title != null) {
                if (l.isBlank() && buf.contains("Formation chance through 7 days")) { flush(); continue }
                buf.append(l.trim()).append(' ')
            }
        }
        flush()
        return out
    }
}
