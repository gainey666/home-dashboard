package homedashboard

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

object Geo {
    const val EARTH_RADIUS_MI = 3958.7613
    private fun rad(d: Double) = d * PI / 180
    private fun deg(r: Double) = r * 180 / PI

    /** Great-circle (haversine) distance in statute miles. */
    fun distanceMiles(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = rad(lat2 - lat1); val dLon = rad(lon2 - lon1)
        val a = sin(dLat / 2).let { it * it } + cos(rad(lat1)) * cos(rad(lat2)) * sin(dLon / 2).let { it * it }
        return 2 * EARTH_RADIUS_MI * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    /** Initial bearing from point 1 to point 2, degrees clockwise from true north (0..360). */
    fun bearingDeg(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = rad(lat1); val p2 = rad(lat2); val dl = rad(lon2 - lon1)
        val y = sin(dl) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        return (deg(atan2(y, x)) + 360) % 360
    }

    /** "27.9N" / "83.0W" (NHC text) -> signed degrees. */
    fun parseNhcCoord(s: String?): Double? {
        if (s.isNullOrBlank()) return null
        val t = s.trim().uppercase()
        val v = t.dropLast(1).toDoubleOrNull() ?: return t.toDoubleOrNull()
        return when (t.last()) { 'S', 'W' -> -v; else -> v }
    }
}

object Astro {
    /**
     * NOAA "general solar position" approximation. Good to ~1-2 minutes at mid latitudes.
     * Used when the weather source (NWS) does not supply sunrise/sunset. Null = polar day/night.
     */
    fun sunTimes(date: LocalDate, lat: Double, lon: Double): Pair<Instant?, Instant?> {
        val daysInYear = if (date.isLeapYear) 366.0 else 365.0
        val g = 2 * PI / daysInYear * (date.dayOfYear - 1)
        val eqTime = 229.18 * (0.000075 + 0.001868 * cos(g) - 0.032077 * sin(g) - 0.014615 * cos(2 * g) - 0.040849 * sin(2 * g))
        val decl = 0.006918 - 0.399912 * cos(g) + 0.070257 * sin(g) - 0.006758 * cos(2 * g) + 0.000907 * sin(2 * g) -
            0.002697 * cos(3 * g) + 0.00148 * sin(3 * g)
        val latR = lat * PI / 180
        val cosHa = cos(90.833 * PI / 180) / (cos(latR) * cos(decl)) - tan(latR) * tan(decl)
        if (cosHa < -1 || cosHa > 1) return null to null
        val ha = acos(cosHa) * 180 / PI
        val midnight = date.atStartOfDay().toInstant(ZoneOffset.UTC)
        val rise = 720 - 4 * (lon + ha) - eqTime
        val set = 720 - 4 * (lon - ha) - eqTime
        // the local calendar date west of Greenwich: sunset may fall on the next UTC day - minutes > 1440 handle that
        return midnight.plusSeconds((rise * 60).toLong()) to midnight.plusSeconds((set * 60).toLong())
    }

    const val SYNODIC_DAYS = 29.530588853
    /** Reference new moon: 2000-01-06 18:14 UTC. */
    private const val REF_NEW_MOON_EPOCH_S = 947182440L

    data class Moon(val ageDays: Double, val illumination: Double, val name: String, val glyph: String)

    fun moon(t: Instant): Moon {
        val days = (t.epochSecond - REF_NEW_MOON_EPOCH_S) / 86400.0
        val age = ((days % SYNODIC_DAYS) + SYNODIC_DAYS) % SYNODIC_DAYS
        val illum = (1 - cos(2 * PI * age / SYNODIC_DAYS)) / 2
        val idx = ((age / SYNODIC_DAYS) * 8 + 0.5).toInt() % 8
        val names = listOf("New moon", "Waxing crescent", "First quarter", "Waxing gibbous", "Full moon", "Waning gibbous", "Last quarter", "Waning crescent")
        val glyphs = listOf("●", "☽", "◑", "◑", "○", "◐", "◐", "☾")
        return Moon(age, illum, names[idx], glyphs[idx])
    }
}
