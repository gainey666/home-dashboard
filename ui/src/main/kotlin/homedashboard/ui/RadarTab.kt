package homedashboard.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import homedashboard.DashboardController
import homedashboard.Radar
import homedashboard.RadarFrame
import homedashboard.RadarHealth
import homedashboard.RadarLoop
import homedashboard.RadarView
import java.time.Instant
import java.util.IdentityHashMap
import kotlin.coroutines.coroutineContext

/**
 * The decoded pictures of the radar loop that is on screen.
 *
 * Memory stays bounded however long the page is open: a frame is decoded once and reused for as long as it is in
 * the loop, never more than [Radar.MAX_FRAMES] frames are kept, and a picture that left the loop is handed back
 * to the platform to be freed ([DashboardPlatform.releaseImage]) instead of waiting for the garbage collector,
 * which on a small heap can take hours to notice a few megabytes of native memory. Freeing waits [releaseDelayMs]
 * so that a screen frame that is being drawn right now never loses its picture.
 */
class RadarPictures(private val platform: DashboardPlatform, private val releaseDelayMs: Long = 5_000) {
    class Shown(val source: RadarFrame, val local: ImageBitmap, val regional: ImageBitmap) {
        val time: Instant get() = source.time
        fun picture(v: RadarView): ImageBitmap = if (v == RadarView.LOCAL) local else regional
    }

    private class Background(val source: ByteArray, val image: ImageBitmap)

    /** Oldest first. */
    var frames by mutableStateOf<List<Shown>>(emptyList())
        private set
    private var backgrounds by mutableStateOf<Map<RadarView, Background>>(emptyMap())

    fun background(v: RadarView): ImageBitmap? = backgrounds[v]?.image

    /** How many pictures are decoded right now (frames count twice: two maps). */
    val decoded: Int get() = frames.size * 2 + backgrounds.size

    /** Makes [loop] the one on screen: decodes what is new, keeps what is still used, frees the rest. */
    suspend fun show(loop: RadarLoop?) {
        val oldFrames = frames
        val oldBackgrounds = backgrounds
        val known = IdentityHashMap<RadarFrame, Shown>().apply { oldFrames.forEach { put(it.source, it) } }
        val made = ArrayList<ImageBitmap>()
        // decoding is short and runs to its end even when the page closes meanwhile, so every picture made is accounted for
        val (nextFrames, nextBackgrounds) = withContext(NonCancellable + Dispatchers.Default) {
            val f = loop?.frames.orEmpty().takeLast(Radar.MAX_FRAMES).mapNotNull { frame ->
                known[frame] ?: run {
                    val a = platform.decodeImage(frame.local) ?: return@mapNotNull null
                    made += a
                    val b = platform.decodeImage(frame.regional) ?: return@mapNotNull null
                    made += b
                    Shown(frame, a, b)
                }
            }
            val b = HashMap<RadarView, Background>()
            for (v in RadarView.entries) {
                val bytes = loop?.base(v) ?: continue
                val old = oldBackgrounds[v]
                if (old != null && old.source === bytes) b[v] = old
                else platform.decodeImage(bytes)?.let { made += it; b[v] = Background(bytes, it) }
            }
            f to b
        }
        if (!coroutineContext[kotlinx.coroutines.Job]!!.isActive) made.forEach(platform::releaseImage)   // never shown
        coroutineContext.ensureActive()
        val used = IdentityHashMap<ImageBitmap, Boolean>()
        nextFrames.forEach { used[it.local] = true; used[it.regional] = true }
        nextBackgrounds.values.forEach { used[it.image] = true }
        frames = nextFrames
        backgrounds = nextBackgrounds
        retire((oldFrames.flatMap { listOf(it.local, it.regional) } + oldBackgrounds.values.map { it.image } + made).filter { it !in used })
    }

    /** The page is closed: nothing stays decoded. */
    fun clear() {
        val all = frames.flatMap { listOf(it.local, it.regional) } + backgrounds.values.map { it.image }
        frames = emptyList()
        backgrounds = emptyMap()
        retire(all)
    }

    private fun retire(images: List<ImageBitmap>) {
        if (images.isEmpty()) return
        if (releaseDelayMs <= 0) images.forEach(platform::releaseImage)
        else releaseScope.launch { delay(releaseDelayMs); images.forEach(platform::releaseImage) }
    }

    private companion object {
        val releaseScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}

private const val STEP_MS = 650L
private const val FADE_MS = 300
private const val HOLD_NEWEST_MS = 2600L
private const val MAP_ASPECT = Radar.ASPECT.toFloat()

/** Rain colours of the radar pictures, light to extreme (the service's own colour scale, simplified to five steps). */
private val RAIN_SCALE = listOf(
    "very light" to Color(0xFF5A86C8), "light" to Color(0xFF22A022), "moderate" to Color(0xFFF2D21A),
    "heavy" to Color(0xFFD9261C), "extreme or hail" to Color(0xFFD957E8),
)

/** Turns the light background map into a dark one: brightness is flipped, colours keep their hue (water stays blue). */
private val DARK_MAP = ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
    0.574f, -1.43f, -0.144f, 0f, 255f,
    -0.426f, -0.43f, -0.144f, 0f, 255f,
    -0.426f, -1.43f, 0.856f, 0f, 255f,
    0f, 0f, 0f, 1f, 0f,
)))
private val GREY = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })

@Composable
fun RadarTab(ctl: DashboardController, platform: DashboardPlatform, state: DashboardUiState, now: Instant) {
    val p = LocalPalette.current
    val cfg by ctl.config.collectAsState()
    val radar by ctl.radar.collectAsState()
    val zone = LocalDisplayZone.current
    val l = cfg.location
    val covered = l.isSet && Radar.mosaicFor(l.lat!!, l.lon!!) != null

    // downloaded only while this page is on screen; decoded pictures are given back when it closes
    val pictures = remember(platform) { RadarPictures(platform) }
    DisposableEffect(ctl, pictures) {
        ctl.setRadarActive(true)
        onDispose { ctl.setRadarActive(false); pictures.clear() }
    }
    val loop = radar.value
    LaunchedEffect(loop, pictures) { pictures.show(loop) }

    val health = Radar.health(radar, now, cfg.refresh.radarMinutes)
    val current = health == RadarHealth.CURRENT
    val newest = loop?.newest
    val asOf = "${Fmt.asOf(newest, now, zone, cfg.clock24h)} (${Fmt.ago(newest, now)})"
    val site = "https://${Radar.OFFICIAL_SITE}/"

    // ---- playback: oldest to newest, a pause on the newest, again. Stands still on the newest when not current.
    val frames = pictures.frames
    val n = frames.size
    val play = state.radarAnimate && current && n > 1
    var shown by remember { mutableStateOf(0) }
    var before by remember { mutableStateOf(0) }
    val fade = remember { Animatable(1f) }
    LaunchedEffect(play, n, frames.lastOrNull()?.time) {
        shown = (n - 1).coerceAtLeast(0); before = shown
        fade.snapTo(1f)
        if (!play) return@LaunchedEffect
        while (true) {
            delay(if (shown == n - 1) HOLD_NEWEST_MS else STEP_MS)
            before = shown
            shown = (shown + 1) % n
            fade.snapTo(0f)
            fade.animateTo(1f, tween(FADE_MS, easing = LinearEasing))
        }
    }
    val frame = frames.getOrNull(shown.coerceIn(0, (n - 1).coerceAtLeast(0)))
    val previous = frames.getOrNull(before.coerceIn(0, (n - 1).coerceAtLeast(0)))

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Radar", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { platform.openUrl(site) }) { Text("${Radar.OFFICIAL_SITE} ↗") }
            LoadState(radar.loading, radar.error, radar.updated, now)
        }
        if (!covered) {
            Card(Modifier.fillMaxWidth()) {
                Text(Radar.OUTSIDE_COVERAGE, style = MaterialTheme.typography.headlineMedium, color = p.dim)
                Text("${l.name.ifBlank { "This location" }} is outside the area of the US weather radar network, so there is nothing to show here " +
                    "and nothing is downloaded for this page. The tab can be switched off in Settings.",
                    style = MaterialTheme.typography.bodyLarge, color = p.dim, modifier = Modifier.padding(top = 6.dp))
            }
            return@Column
        }
        // old pictures never pass as live: say how old, stop the loop, take the colour out
        if (loop != null && !current) {
            WarningStrip(when (health) {
                RadarHealth.OLD_PICTURE -> "The radar service has no picture newer than $asOf - check ${Radar.OFFICIAL_SITE}"
                RadarHealth.NOT_REFRESHED -> if (radar.loading) "Radar is from $asOf - loading the latest pictures"
                    else "Radar is from $asOf and has not been refreshed since - check ${Radar.OFFICIAL_SITE}"
                else -> "Radar is from $asOf and could not be refreshed - check ${Radar.OFFICIAL_SITE}"
            }, onClick = { platform.openUrl(site) })
        }
        if (loop == null) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                if (radar.error != null) Text("The radar could not be loaded: ${radar.error}. It is tried again automatically.",
                    style = MaterialTheme.typography.titleLarge, color = p.watch)
                else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    CircularProgressIndicator(Modifier.size(28.dp))
                    Text("Loading the radar pictures…", style = MaterialTheme.typography.titleLarge, color = p.dim)
                }
            }
            return@Column
        }
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            // ---- the map around home is the page; the wide map and the facts sit beside it
            Box(Modifier.weight(0.6f).fillMaxHeight(), contentAlignment = Alignment.TopStart) {
                RadarMap(RadarView.LOCAL, pictures, frame, previous, fade.value, current, cfg.clock24h)
            }
            Column(Modifier.weight(0.4f).fillMaxHeight()) {
                RadarMap(RadarView.REGIONAL, pictures, frame, previous, fade.value, current, cfg.clock24h)
                Spacer(Modifier.height(18.dp))
                Text(if (current) "Newest picture" else "Newest picture · not current", style = MaterialTheme.typography.titleMedium, color = if (current) p.dim else p.watch)
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(Fmt.asOf(newest, now, zone, cfg.clock24h), style = MaterialTheme.typography.headlineLarge, color = if (current) p.text else p.watch)
                    Text(Fmt.ago(newest, now), style = MaterialTheme.typography.titleLarge, color = if (current) p.dim else p.watch, modifier = Modifier.padding(bottom = 3.dp))
                }
                Spacer(Modifier.height(12.dp))
                FrameStrip(frames.map { it.time }, frame?.time, current, cfg.clock24h)
                Spacer(Modifier.height(22.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((name, colour) in RAIN_SCALE) {
                        Box(Modifier.size(width = 22.dp, height = 12.dp).background(colour))
                        Text(name, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(end = 8.dp))
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text("The ring marks home. Radar shows rain and snow in the air, not what reaches the ground.", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.weight(1f))
                Text("Radar: NOAA / National Weather Service (MRMS). Map: U.S. Geological Survey.", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** One map: background, the radar picture (cross-faded from the one before), the home ring, the time of the picture. */
@Composable
private fun RadarMap(view: RadarView, pictures: RadarPictures, frame: RadarPictures.Shown?, previous: RadarPictures.Shown?, fade: Float,
                     current: Boolean, h24: Boolean) {
    val p = LocalPalette.current
    val zone = LocalDisplayZone.current
    val shape = RoundedCornerShape(14.dp)
    val base = pictures.background(view)
    val strength = if (current) 0.88f else 0.6f
    val filter = if (current) null else GREY
    Box(Modifier.aspectRatio(MAP_ASPECT).clip(shape).background(if (p.dark) p.panel else p.panel2).border(1.dp, p.line, shape)) {
        if (base != null) Image(base, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds,
            alpha = if (p.dark) 0.85f else 1f, colorFilter = if (p.dark) DARK_MAP else null)
        if (frame != null) {
            if (fade < 1f && previous != null && previous !== frame)
                Image(previous.picture(view), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds, alpha = strength * (1f - fade), colorFilter = filter, filterQuality = FilterQuality.High)
            Image(frame.picture(view), "Radar, ${if (view == RadarView.LOCAL) "around home" else "wider region"}", Modifier.fillMaxSize(),
                contentScale = ContentScale.FillBounds, alpha = strength * fade.coerceIn(0f, 1f), colorFilter = filter, filterQuality = FilterQuality.High)
        }
        // home is the centre of both maps
        val ring = p.text; val halo = if (p.dark) Color.Black else Color.White
        Canvas(Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2, size.height / 2)
            val r = 9.dp.toPx()
            drawCircle(halo, r, c, style = Stroke(5.dp.toPx()))
            drawCircle(ring, r, c, style = Stroke(2.dp.toPx()))
            drawCircle(halo, 3.5.dp.toPx(), c)
            drawCircle(ring, 2.dp.toPx(), c)
        }
        Row(Modifier.align(Alignment.TopStart).padding(10.dp).background(p.panel.copy(alpha = 0.88f), RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(if (view == RadarView.LOCAL) "Around home" else "Wider region", style = MaterialTheme.typography.titleMedium)
            Text("about ${"%,d".format(java.util.Locale.US, view.widthMiles)} mi (${"%,d".format(java.util.Locale.US, view.widthKm)} km) across", style = MaterialTheme.typography.bodySmall)
        }
        if (frame != null && view == RadarView.LOCAL) Text(Fmt.time(frame.time, zone, h24), style = MaterialTheme.typography.titleLarge, color = if (current) p.text else p.watch,
            modifier = Modifier.align(Alignment.BottomStart).padding(10.dp).background(p.panel.copy(alpha = 0.88f), RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 4.dp))
        if (base == null) Text("Background map not available", style = MaterialTheme.typography.bodySmall, modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp))
    }
}

/** One mark per picture of the loop, the one on screen lit; first and last labelled with their time. */
@Composable
private fun FrameStrip(times: List<Instant>, shown: Instant?, current: Boolean, h24: Boolean) {
    val p = LocalPalette.current
    val zone = LocalDisplayZone.current
    if (times.isEmpty()) return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(Fmt.time(times.first(), zone, h24), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(end = 4.dp))
        for (t in times) {
            val on = t == shown
            Box(Modifier.width(30.dp).height(if (on) 10.dp else 4.dp).background(if (!on) p.line else if (current) p.accent else p.watch))
        }
        Text(Fmt.time(times.last(), zone, h24), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp))
    }
}
