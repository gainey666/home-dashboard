package homedashboard.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import homedashboard.HomeApi
import homedashboard.RecentMap
import homedashboard.Units
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/** What the host (the desktop window, or another app embedding the UI) provides. */
interface DashboardPlatform {
    fun openUrl(url: String)
    /** PNG/JPEG/GIF bytes -> bitmap (desktop: Skia; Android: BitmapFactory). */
    fun decodeImage(bytes: ByteArray): ImageBitmap?
    /**
     * Optional: free the memory of a picture from [decodeImage] that is no longer shown anywhere, right now.
     * It is never used again after this call. Default: leave it to the garbage collector.
     */
    fun releaseImage(image: ImageBitmap) {}
    /**
     * A copy of [image] with [filter] applied to every pixel. Made once, so that drawing the result on every screen
     * frame costs no more than drawing a plain picture (a colour filter at draw time is slow without a graphics card).
     * The copy is given back with [releaseImage] like a decoded picture.
     */
    fun filteredCopy(image: ImageBitmap, filter: ColorFilter): ImageBitmap {
        val out = ImageBitmap(image.width, image.height)
        Canvas(out).drawImage(image, Offset.Zero, Paint().apply { colorFilter = filter })
        return out
    }
    /** Optional: e.g. toggle full-screen. Default: just the config flag. */
    fun onKioskChanged(on: Boolean) {}
}

object Fmt {
    fun temp(v: Double?, unit: Boolean = false, u: Units = Units()) = v?.let { "${it.roundToInt()}°" + if (unit) u.tempLabel.drop(1) else "" } ?: "–"
    fun wind(v: Double?, u: Units) = v?.let { "${it.roundToInt()} ${u.windLabel}" } ?: "–"
    fun windNum(v: Double?) = v?.roundToInt()?.toString() ?: "–"
    fun precip(v: Double?, u: Units): String = v?.let {
        if (u.precipitation == "mm") "%.1f mm".format(Locale.US, it) else "%.2f in".format(Locale.US, it)
    } ?: "–"
    fun pct(v: Int?) = v?.let { "$it%" } ?: "–"

    private val cache = ConcurrentHashMap<String, DateTimeFormatter>()
    fun pattern(p: String): DateTimeFormatter = cache.getOrPut(p) { DateTimeFormatter.ofPattern(p, Locale.US) }
    fun time(t: Instant?, zone: ZoneId, h24: Boolean = false) = t?.let { pattern(if (h24) "HH:mm" else "h:mm a").withZone(zone).format(it) } ?: "–"
    fun hour(t: Instant, zone: ZoneId, h24: Boolean = false) = pattern(if (h24) "HH" else "h a").withZone(zone).format(t)
    fun dayTime(t: Instant?, zone: ZoneId, h24: Boolean = false) = t?.let { pattern(if (h24) "EEE d MMM HH:mm" else "EEE MMM d, h:mm a").withZone(zone).format(it) } ?: "–"

    /** "2:05 PM" for today, "Mon Jun 2, 2:05 PM" for another day (in [zone]). */
    fun asOf(t: Instant?, now: Instant, zone: ZoneId, h24: Boolean = false): String = when {
        t == null -> "–"
        t.atZone(zone).toLocalDate() == now.atZone(zone).toLocalDate() -> time(t, zone, h24)
        else -> dayTime(t, zone, h24)
    }

    fun ago(t: Instant?, now: Instant): String {
        if (t == null) return ""
        val s = Duration.between(t, now).seconds
        return when {
            s < 0 -> "upcoming"
            s < 60 -> "just now"
            s < 3600 -> "${s / 60} min ago"
            s < 86400 -> "${s / 3600} h ago"
            else -> "${s / 86400} d ago"
        }
    }
}

/** [shrink]: content that is too high for the card is drawn smaller instead of being cut off. For a card with a given size. */
@Composable
fun Card(modifier: Modifier = Modifier, pad: Dp = 16.dp, border: Color? = null, onClick: (() -> Unit)? = null, shrink: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(14.dp)
    var m = modifier.background(p.panel, shape)
    if (border != null) m = m.border(2.dp, border, shape)
    if (onClick != null) m = m.clickable(onClick = onClick)
    m = m.padding(pad)
    Column(if (shrink) m.shrinkToHeight() else m, content = content)
}

/** Content that needs more height than there is gets drawn smaller as a whole, down to half size, instead of losing its last lines. */
private fun Modifier.shrinkToHeight(): Modifier = layout { content, room ->
    val scale = if (!room.hasBoundedHeight || !room.hasBoundedWidth) 1f
        else (room.maxHeight / content.minIntrinsicHeight(room.maxWidth).coerceAtLeast(1).toFloat()).coerceIn(0.5f, 1f)
    if (scale == 1f) content.measure(room).let { layout(it.width, it.height) { it.place(0, 0) } }
    else {
        // measured with the room that it has at full size, then drawn with that scale
        val full = content.measure(Constraints.fixed((room.maxWidth / scale).roundToInt(), (room.maxHeight / scale).roundToInt()))
        layout(room.maxWidth, room.maxHeight) { full.placeWithLayer(0, 0) { scaleX = scale; scaleY = scale; transformOrigin = TransformOrigin(0f, 0f) } }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.titleMedium, color = LocalPalette.current.dim, modifier = modifier.padding(bottom = 6.dp))
}

@Composable
fun Chip(text: String, bg: Color, fg: Color, modifier: Modifier = Modifier) {
    Text(text, color = fg, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
        modifier = modifier.background(bg, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 3.dp))
}

@Composable
fun LabelValue(label: String, value: String, modifier: Modifier = Modifier, valueColor: Color = LocalPalette.current.text) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.bodySmall)
        Text(value, style = MaterialTheme.typography.titleMedium, color = valueColor)
    }
}

@Composable
fun LoadState(loading: Boolean, error: String?, updated: Instant?, now: Instant, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (loading) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
        // after a failed refresh the old data stays on screen: always say how old it is
        if (error != null) Text("⚠ $error" + if (updated != null) " · showing data from ${Fmt.asOf(updated, now, LocalDisplayZone.current, LocalClock24h.current)} (${Fmt.ago(updated, now)})" else "",
            style = MaterialTheme.typography.bodySmall, color = p.watch, maxLines = 2)
        else if (updated != null) Text("Updated ${Fmt.ago(updated, now)}", style = MaterialTheme.typography.bodySmall)
    }
}

/** Small text that ends in a link; a click anywhere on it opens [url]. */
@Composable
fun CreditLine(text: String, link: String, url: String, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val links = LocalUriHandler.current
    Text(buildAnnotatedString { append(text); withStyle(SpanStyle(color = p.link)) { append(link) } }, style = MaterialTheme.typography.bodySmall,
        modifier = modifier.clickable { links.openUri(url) })
}

/** Open-Meteo's licence requires this credit, as a link, next to every place that shows its data (https://open-meteo.com/en/licence). */
@Composable
fun OpenMeteoCredit(what: String = "Weather data", modifier: Modifier = Modifier) = CreditLine("$what by ", "Open-Meteo.com", "https://open-meteo.com/", modifier)

/** Zone and clock style for time labels in shared pieces; set once by [HomeDashboard] (the home location's zone). */
val LocalDisplayZone = staticCompositionLocalOf<ZoneId> { ZoneId.of("UTC") }
val LocalClock24h = staticCompositionLocalOf { false }

/** One-line warning strip (old data, file problems). */
@Composable
fun WarningStrip(text: String, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, action: (@Composable () -> Unit)? = null) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(10.dp)
    Row(modifier.fillMaxWidth().background(p.panel, shape).border(2.dp, p.watch, shape)
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text("⚠ $text", style = MaterialTheme.typography.titleMedium, color = p.watch, maxLines = 2, modifier = Modifier.weight(1f))
        if (action != null) action()
    }
}

/** Ticks every [periodMs]; drives the clock and "x min ago" texts. */
@Composable
fun rememberNow(clock: () -> Instant, periodMs: Long = 1000): Instant {
    var now by remember { mutableStateOf(clock()) }
    LaunchedEffect(periodMs) {
        while (true) {
            now = clock()
            delay(periodMs - (System.currentTimeMillis() % periodMs))
        }
    }
    return now
}

/**
 * In-memory image cache (NHC graphics change every few hours; [bucket] forces a periodic refetch).
 * Bounded: only the [MAX_IMAGES] most recently used pictures are kept, so graphics of storms that are gone
 * do not pile up over a season.
 */
object RemoteImages {
    const val MAX_IMAGES = 12
    private val cache: MutableMap<String, ImageBitmap> = Collections.synchronizedMap(RecentMap(MAX_IMAGES))
    private val failed = ConcurrentHashMap<String, String>()

    /** Failure notes are only useful for the current time bucket. */
    private fun dropOldFailures(bucket: Long) { failed.keys.removeIf { !it.startsWith("$bucket|") } }

    @Composable
    fun load(url: String, api: HomeApi, platform: DashboardPlatform, bucket: Long = System.currentTimeMillis() / 1_800_000): Pair<ImageBitmap?, String?> {
        val key = "$bucket|$url"
        val state = produceState<Pair<ImageBitmap?, String?>>(cache[key]?.let { it to null } ?: (null to failed[key]), key) {
            if (cache[key] != null) return@produceState
            value = withContext(Dispatchers.IO) {
                try {
                    val img = platform.decodeImage(api.bytes(url)) ?: error("not an image")
                    cache.keys.removeIf { it.endsWith("|$url") }
                    cache[key] = img
                    dropOldFailures(bucket)
                    img to null
                } catch (e: Exception) {
                    val msg = e.message ?: "failed"
                    dropOldFailures(bucket)
                    failed[key] = msg
                    null to msg
                }
            }
        }
        return state.value
    }
}

@Composable
fun RemoteImage(url: String, api: HomeApi, platform: DashboardPlatform, desc: String, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val (img, err) = RemoteImages.load(url, api, platform)
    val p = LocalPalette.current
    Box(modifier.let { if (onClick != null) it.clickable(onClick = onClick) else it }, contentAlignment = Alignment.Center) {
        when {
            img != null -> androidx.compose.foundation.Image(img, desc, Modifier.fillMaxWidth(), contentScale = androidx.compose.ui.layout.ContentScale.FillWidth)
            err != null -> Text("$desc unavailable ($err)", style = MaterialTheme.typography.bodySmall, color = p.faint, modifier = Modifier.padding(24.dp))
            else -> CircularProgressIndicator(Modifier.padding(24.dp).size(28.dp))
        }
    }
}
