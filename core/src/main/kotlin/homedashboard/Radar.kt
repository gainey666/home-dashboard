package homedashboard

import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.roundToLong
import kotlin.math.tan

/** The two maps on the Radar page: close around home, and a wide one that shows what is coming. */
enum class RadarView(val halfWidthKm: Double, val pixelWidth: Int, val pixelHeight: Int, val ringMiles: List<Int>) {
    // The radar data is a 1 km grid. The close map asks for a little more than one pixel per kilometre and lets the
    // screen smooth it when enlarging: that looks like rain instead of square blocks, and needs a quarter of the memory.
    LOCAL(150.0, 400, 320, listOf(25, 50)), REGIONAL(900.0, 800, 640, listOf(250));

    val widthKm: Int get() = (halfWidthKm * 2).toInt()
    val widthMiles: Int get() = (halfWidthKm * 2 / 1.609344 / 10).roundToLong().toInt() * 10

    /** Radius of a distance ring around home ([ringMiles]) as a share of the map's width. */
    fun ringRadius(miles: Int): Double = miles * 1.609344 / (halfWidthKm * 2)
}

/** One moment of the loop: the same radar time drawn for both maps (PNG bytes; decoding is the UI's job). */
class RadarFrame(val time: Instant, val local: ByteArray, val regional: ByteArray) {
    fun picture(v: RadarView): ByteArray = if (v == RadarView.LOCAL) local else regional
}

/**
 * What the Radar page shows: a few frames, oldest first, for one map centre. [lat]/[lon] are the rounded
 * centre ([Radar.centre]), not the exact home coordinates. A background map is null when it could not be loaded.
 */
class RadarLoop(
    val mosaic: Radar.Mosaic,
    val lat: Double,
    val lon: Double,
    val frames: List<RadarFrame>,
    val baseLocal: ByteArray?,
    val baseRegional: ByteArray?,
) {
    val newest: Instant? get() = frames.lastOrNull()?.time
    fun base(v: RadarView): ByteArray? = if (v == RadarView.LOCAL) baseLocal else baseRegional
    fun isFor(m: Radar.Mosaic, lat: Double, lon: Double) = mosaic == m && this.lat == lat && this.lon == lon
}

/** Can the radar on screen be presented as current? */
enum class RadarHealth {
    CURRENT,
    /** The last refresh failed. */
    FAILED,
    /** No refresh for a while (the page was closed, or the computer slept). */
    NOT_REFRESHED,
    /** The refresh worked, but the service itself had nothing recent to give. */
    OLD_PICTURE,
    /** The last refresh brought a recent picture, and that picture has grown old while waiting for the next refresh. */
    AGED,
}

/**
 * Precipitation radar: the NOAA / National Weather Service MRMS base-reflectivity mosaic, served as map pictures
 * (WMS) by opengeo.ncep.noaa.gov, over a background map from the U.S. Geological Survey. No key, no account.
 * Covers the United States only.
 */
object Radar {
    /** One radar mosaic and the area (degrees) it covers. */
    data class Mosaic(val id: String, val area: String, val west: Double, val east: Double, val south: Double, val north: Double) {
        val layer get() = "${id}_bref_qcd"
        fun contains(lat: Double, lon: Double) = lat in south..north && lon in west..east
    }

    /** First match wins, so the Florida Keys (inside two boxes) use the mainland mosaic. */
    val MOSAICS = listOf(
        Mosaic("conus", "the contiguous United States", -130.0, -60.0, 20.0, 55.0),
        Mosaic("alaska", "Alaska", -176.0, -126.0, 50.0, 72.0),
        Mosaic("hawaii", "Hawaii", -164.0, -151.0, 15.0, 26.0),
        Mosaic("carib", "Puerto Rico and the Caribbean", -90.0, -60.0, 10.0, 25.0),
        Mosaic("guam", "Guam", 140.0, 150.0, 9.0, 18.0),
    )

    const val HOST = "opengeo.ncep.noaa.gov"
    const val OUTSIDE_COVERAGE = "Radar covers the United States only"
    /** Where to look when the page cannot be trusted. */
    const val OFFICIAL_SITE = "radar.weather.gov"

    /** Shape of both maps (width : height); the pixel sizes are in [RadarView]. */
    const val ASPECT = 1.25
    const val BASE_WIDTH = 1200
    const val BASE_HEIGHT = 960
    /** Small palette PNG first; the plain PNG only if the service refuses that. */
    val FRAME_FORMATS = listOf("image/png8", "image/png")

    const val STEP_MINUTES = 10
    const val SPAN_MINUTES = 60
    /** Upper limit of frames kept, whatever the service lists. */
    const val MAX_FRAMES = 8
    const val STALE_FACTOR = 2
    /** A newest picture older than this is not "current", even right after a successful refresh. */
    val OLD_PICTURE: Duration = Duration.ofMinutes(20)
    /**
     * Longest time between two refreshes. A new picture is normally 2 to 6 minutes old when it arrives, so with a
     * longer wait a healthy radar would pass [OLD_PICTURE] between refreshes and turn grey for no reason.
     */
    const val MIN_INTERVAL_MINUTES = 5
    const val MAX_INTERVAL_MINUTES = 10

    /** The refresh interval that is really used, whatever the config file says. */
    fun intervalMinutes(configured: Int): Int = configured.coerceIn(1, MAX_INTERVAL_MINUTES)

    /** Null = no radar for this place (outside the United States). */
    fun mosaicFor(lat: Double, lon: Double): Mosaic? = MOSAICS.firstOrNull { it.contains(lat, lon) }

    /**
     * Map centre: home rounded to 2 decimals (about 1 km). The map services only ever see boxes around this point,
     * and a home marker drawn at the centre is off by less than two pixels.
     */
    fun centre(lat: Double, lon: Double): Pair<Double, Double> = round2(lat) to round2(lon)

    private fun round2(v: Double) = (v * 100).roundToLong() / 100.0

    /** Web Mercator (EPSG:3857) box in metres. */
    data class Box(val minX: Double, val minY: Double, val maxX: Double, val maxY: Double) {
        fun param(): String = "%.0f,%.0f,%.0f,%.0f".format(Locale.US, minX, minY, maxX, maxY)
    }

    private const val HALF_WORLD = 20037508.34

    /** Box with [view]'s real-world half width east-west of the centre, in the shape of the pictures. */
    fun box(lat: Double, lon: Double, view: RadarView): Box {
        val la = lat.coerceIn(-80.0, 80.0)
        val x = lon * HALF_WORLD / 180
        val y = ln(tan((90 + la) * PI / 360)) * HALF_WORLD / PI
        // Mercator stretches distances by 1/cos(latitude)
        val halfW = view.halfWidthKm * 1000 / cos(la * PI / 180)
        val halfH = halfW / ASPECT
        return Box(x - halfW, y - halfH, x + halfW, y + halfH)
    }

    private fun base(m: Mosaic) = "https://$HOST/geoserver/${m.id}/${m.layer}/ows"

    /** The list of picture times (about 60, two minutes apart) is in the layer description. */
    fun capabilitiesUrl(m: Mosaic) = "${base(m)}?service=WMS&version=1.3.0&request=GetCapabilities"

    fun frameUrl(m: Mosaic, view: RadarView, box: Box, time: Instant, format: String = FRAME_FORMATS.first()) =
        "${base(m)}?service=WMS&version=1.1.1&request=GetMap&format=$format&transparent=true&srs=EPSG:3857&layers=${m.layer}&styles=" +
            "&bbox=${box.param()}&width=${view.pixelWidth}&height=${view.pixelHeight}&time=$time"

    fun baseMapUrl(box: Box) = "https://basemap.nationalmap.gov/arcgis/rest/services/USGSTopo/MapServer/export" +
        "?bbox=${box.param()}&bboxSR=3857&imageSR=3857&size=$BASE_WIDTH,$BASE_HEIGHT&format=png&f=image"

    /** Picture times from a WMS capabilities document, oldest first. Entries that are not a time are skipped. */
    fun parseTimes(xml: String): List<Instant> {
        val doc = Feeds.factory().newDocumentBuilder().apply { setEntityResolver { _, _ -> org.xml.sax.InputSource(java.io.StringReader("")) } }
            .parse(ByteArrayInputStream(xml.trimStart('\uFEFF', ' ', '\n', '\r', '\t').toByteArray(Charsets.UTF_8)))
        val out = sortedSetOf<Instant>()
        for (tag in listOf("Dimension", "Extent")) {
            val nl = doc.getElementsByTagNameNS("*", tag)
            for (i in 0 until nl.length) {
                val e = nl.item(i) as Element
                if (!e.getAttribute("name").equals("time", ignoreCase = true)) continue
                for (part in e.textContent.split(',')) runCatching { Instant.parse(part.trim()) }.getOrNull()?.let { out += it }
            }
        }
        return out.toList()
    }

    /**
     * The frames of the loop, oldest first: the newest time, plus the first time at or after each 10-minute clock
     * mark of the hour before it. Tied to clock marks so that a later refresh picks the same old frames again
     * and only has to download the new one.
     */
    fun pickFrames(times: List<Instant>): List<Instant> {
        val sorted = times.distinct().sorted()
        val newest = sorted.lastOrNull() ?: return emptyList()
        val step = STEP_MINUTES * 60L
        val from = newest.minusSeconds(SPAN_MINUTES * 60L)
        val picked = sortedSetOf(newest)
        var mark = Instant.ofEpochSecond(Math.floorDiv(from.epochSecond + step - 1, step) * step)
        while (mark < newest) {
            val end = mark.plusSeconds(step)
            sorted.firstOrNull { it >= mark && it < end }?.let { picked += it }
            mark = end
        }
        return picked.toList().takeLast(MAX_FRAMES)
    }

    private val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    /** The service reports errors as a web page with "200 OK", so every download is checked. */
    fun isPng(b: ByteArray): Boolean = b.size > 32 && PNG_SIGNATURE.indices.all { b[it] == PNG_SIGNATURE[it] }

    /** PNG of exactly the size that was asked for. */
    fun isFrame(b: ByteArray, view: RadarView): Boolean = isPng(b) && int(b, 16) == view.pixelWidth && int(b, 20) == view.pixelHeight

    fun isPicture(b: ByteArray): Boolean = isPng(b) || (b.size > 32 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte())

    private fun int(b: ByteArray, at: Int) =
        ((b[at].toInt() and 0xFF) shl 24) or ((b[at + 1].toInt() and 0xFF) shl 16) or ((b[at + 2].toInt() and 0xFF) shl 8) or (b[at + 3].toInt() and 0xFF)

    /**
     * Only [RadarHealth.CURRENT] may be shown as live radar. Judged by the time of the newest picture, not of the
     * download. The service is only blamed ([RadarHealth.OLD_PICTURE]) for a picture that was already old when it
     * was fetched; one that grew old since then is [RadarHealth.AGED]. [intervalMinutes] is the configured value.
     */
    fun health(l: Loadable<RadarLoop>, now: Instant, intervalMinutes: Int): RadarHealth {
        val newest = l.value?.newest
        val updated = l.updated
        return when {
            l.error != null -> RadarHealth.FAILED
            l.value == null -> RadarHealth.CURRENT
            updated == null || Freshness.isStale(updated, now, intervalMinutes(intervalMinutes), STALE_FACTOR) -> RadarHealth.NOT_REFRESHED
            newest == null || Duration.between(newest, updated) > OLD_PICTURE -> RadarHealth.OLD_PICTURE
            Duration.between(newest, now) > OLD_PICTURE -> RadarHealth.AGED
            else -> RadarHealth.CURRENT
        }
    }

    /** When the next regular refresh is due (null before the first one). */
    fun nextRefresh(l: Loadable<RadarLoop>, intervalMinutes: Int): Instant? = l.updated?.plusSeconds(intervalMinutes(intervalMinutes) * 60L)

    /** Download errors in plain words. */
    fun noPicture(): IOException = IOException("The radar service ($HOST) did not send a picture")
    fun noTimes(): IOException = IOException("The radar service ($HOST) lists no pictures")
}
