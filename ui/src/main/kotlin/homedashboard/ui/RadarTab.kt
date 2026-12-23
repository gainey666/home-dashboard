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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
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
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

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

    private class Background(val source: ByteArray, val dark: Boolean, val image: ImageBitmap)
    private class Grey(val of: Shown, val local: ImageBitmap, val regional: ImageBitmap)

    /** Oldest first. */
    var frames by mutableStateOf<List<Shown>>(emptyList())
        private set
    private var backgrounds by mutableStateOf<Map<RadarView, Background>>(emptyMap())

    private var grey by mutableStateOf<Grey?>(null)

    fun background(v: RadarView): ImageBitmap? = backgrounds[v]?.image

    /** The newest picture without its colour, for radar that is not current. Null unless asked for in [show]. */
    fun greyNewest(v: RadarView): ImageBitmap? = grey?.let { if (v == RadarView.LOCAL) it.local else it.regional }

    /** How many pictures are decoded right now (frames count twice: two maps). */
    val decoded: Int get() = frames.size * 2 + backgrounds.size + (if (grey != null) 2 else 0)

    /**
     * Makes [loop] the one on screen: decodes what is new, keeps what is still used, frees the rest.
     * [darkMap]: the background maps are turned into their dark form here, once, instead of on every screen frame.
     * [greyNewest]: the radar is not current; a colourless copy of the newest picture is made, again once.
     */
    suspend fun show(loop: RadarLoop?, darkMap: Boolean = false, greyNewest: Boolean = false) {
        val oldFrames = frames
        val oldBackgrounds = backgrounds
        val oldGrey = grey
        val known = IdentityHashMap<RadarFrame, Shown>().apply { oldFrames.forEach { put(it.source, it) } }
        val made = ArrayList<ImageBitmap>()
        var onScreen = false
        try {
            // Decoding is short and runs to its end even when the page closes meanwhile. A caller that was cancelled
            // in that time gets no further than ensureActive (withContext itself throws when it had to switch threads),
            // so the pictures are given back in `finally`.
            val (nextFrames, nextBackgrounds, nextGrey) = withContext(NonCancellable + Dispatchers.Default) {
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
                    if (old != null && old.source === bytes && old.dark == darkMap) { b[v] = old; continue }
                    val plain = platform.decodeImage(bytes) ?: continue
                    made += plain
                    val image = if (darkMap) platform.filteredCopy(plain, DARK_MAP).also { made += it } else plain
                    b[v] = Background(bytes, darkMap, image)
                }
                val newest = f.lastOrNull()
                val g = when {
                    !greyNewest || newest == null -> null
                    oldGrey != null && oldGrey.of === newest -> oldGrey
                    else -> Grey(newest, platform.filteredCopy(newest.local, GREY).also { made += it }, platform.filteredCopy(newest.regional, GREY).also { made += it })
                }
                Triple(f, b, g)
            }
            coroutineContext.ensureActive()
            // no suspension from here on: either everything below happens or nothing
            val used = IdentityHashMap<ImageBitmap, Boolean>()
            nextFrames.forEach { used[it.local] = true; used[it.regional] = true }
            nextBackgrounds.values.forEach { used[it.image] = true }
            nextGrey?.let { used[it.local] = true; used[it.regional] = true }
            backgrounds = nextBackgrounds   // before the frames: frames without a map mean that there is no map
            frames = nextFrames
            grey = nextGrey
            onScreen = true
            retire((oldFrames.flatMap { listOf(it.local, it.regional) } + oldBackgrounds.values.map { it.image } +
                listOfNotNull(oldGrey?.local, oldGrey?.regional) + made).filter { it !in used })
        } finally {
            if (!onScreen) made.forEach(platform::releaseImage)   // never shown: every picture made is accounted for
        }
    }

    /** The page is closed: nothing stays decoded. */
    fun clear() {
        val all = frames.flatMap { listOf(it.local, it.regional) } + backgrounds.values.map { it.image } + listOfNotNull(grey?.local, grey?.regional)
        frames = emptyList()
        backgrounds = emptyMap()
        grey = null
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

/** The order and timing of the loop: oldest to newest with a short cross-fade, a pause on the newest, then a cut back. */
object RadarPlayback {
    const val STEP_MS = 650L
    const val FADE_MS = 300
    const val HOLD_NEWEST_MS = 2600L

    fun next(shown: Int, count: Int): Int = if (count <= 0) 0 else (shown + 1) % count

    /**
     * Two neighbouring pictures (ten minutes apart) are blended. Going from the newest back to the oldest is a
     * plain cut: blending pictures an hour apart would draw rain that was in neither place.
     */
    fun fadesInto(next: Int, from: Int): Boolean = next == from + 1

    /** The picture that the time label and the tick stand for during a fade from [before] to [shown]: the stronger one. */
    fun labelled(before: Int, shown: Int, fade: Float): Int = if (fade < 0.5f) before else shown
}

/** How the two maps and the text share the page, for any window shape. Sizes in dp. */
object RadarLayout {
    enum class Kind {
        /** Close map on the left; wider map with the text under it on the right (16:9 and narrower). */
        BESIDE,
        /**
         * Close map with the time and the loop marks under it; wider map with the colour key under it. For windows
         * that are less wide than 16:9 (1280x1024, 1600x1200, 1920x1200), where the close map cannot have the full
         * height and the room under it would stay empty.
         */
        BESIDE_SPLIT,
        /** Close map, wider map, text: three in a row (very wide windows). */
        ACROSS,
        /** Close map, wider map, text: top to bottom (windows taller than wide). */
        STACKED,
    }

    /** [localWidth] is used as it is; [regionalWidth] is what the wider map can get at most (it shrinks to leave the text its room). */
    data class Plan(val kind: Kind, val localWidth: Float, val regionalWidth: Float)

    const val GAP = 20f
    /** Room kept for the text (time of the newest picture, loop marks, colour key, notes) at text scale 1. */
    const val INFO_WIDTH = 440f
    const val INFO_HEIGHT = 330f
    /** The two halves of the text when they are shown apart: time and loop marks; colour key and notes. */
    const val TIME_HEIGHT = 100f
    const val KEY_HEIGHT = 210f
    /** Vertical gap between a map and the text under it. */
    const val TEXT_GAP = 16f
    /** A wider map lower than this (at text scale 1) is covered by its own labels: the page shows none instead. */
    const val LEAST_MAP_HEIGHT = 140f
    /** Share of the width the close map may take when its text sits under it (the wider map keeps a useful size). */
    private const val SPLIT_SHARE = 0.68f
    /** The close map may get this much smaller to make room for its text under it (1920x1200: it stays 99.7 % as wide). */
    private const val SPLIT_KEEPS = 0.95f
    private const val A = Radar.ASPECT.toFloat()
    private const val LOCAL_SHARE = 0.56f
    /** Share of the height that the close map keeps in a small upright window. */
    private const val STACKED_LEAST = 0.4f

    fun plan(width: Float, height: Float, textScale: Float = 1f): Plan {
        val k = textScale.coerceIn(0.7f, 2f)
        val infoH = INFO_HEIGHT * k
        val infoW = INFO_WIDTH * k
        if (height > width) {
            val maps = (height - infoH - 2 * GAP).coerceAtLeast(0f)
            // no useful size left for the wider map: the close map gets its room, and the text gives up what it can
            if (maps * (1 - LOCAL_SHARE) < LEAST_MAP_HEIGHT * k) return Plan(Kind.STACKED, min(width, max(maps, height * STACKED_LEAST) * A), 0f)
            return Plan(Kind.STACKED, min(width, maps * LOCAL_SHARE * A), min(width, maps * (1 - LOCAL_SHARE) * A))
        }
        val local = min(height * A, width * 0.62f)
        // the width limits the close map, so there is room under it: put its half of the text there if the map keeps
        // (nearly) its size, and let it grow into what the text does not need
        val aboveTime = (height - TIME_HEIGHT * k - TEXT_GAP) * A
        if (local < height * A && aboveTime >= local * SPLIT_KEEPS) {
            val grown = min(aboveTime, width * SPLIT_SHARE)
            val beside = min((width - grown - GAP).coerceAtLeast(0f), (height - KEY_HEIGHT * k - TEXT_GAP).coerceAtLeast(0f) * A)
            return Plan(Kind.BESIDE_SPLIT, grown, beside)
        }
        val rest = (width - local - GAP).coerceAtLeast(0f)
        val beside = min(rest, (height - infoH).coerceAtLeast(0f) * A)
        val across = min(rest - GAP - infoW, height * A)
        return if (across > beside && across >= LEAST_MAP_HEIGHT * k * A) Plan(Kind.ACROSS, local, across) else Plan(Kind.BESIDE, local, beside)
    }
}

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
    val health = Radar.health(radar, now, cfg.refresh.radarMinutes)
    val current = health == RadarHealth.CURRENT
    LaunchedEffect(loop, pictures, p.dark, current) { pictures.show(loop, darkMap = p.dark, greyNewest = !current) }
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
            delay(if (shown == n - 1) RadarPlayback.HOLD_NEWEST_MS else RadarPlayback.STEP_MS)
            val next = RadarPlayback.next(shown, n)
            if (RadarPlayback.fadesInto(next, shown)) {
                before = shown; shown = next
                fade.snapTo(0f)
                fade.animateTo(1f, tween(RadarPlayback.FADE_MS, easing = LinearEasing))
            } else {
                before = next; shown = next
            }
        }
    }
    fun at(i: Int) = frames.getOrNull(i.coerceIn(0, (n - 1).coerceAtLeast(0)))
    val frame = at(shown)
    val previous = at(before)
    val labelled = at(RadarPlayback.labelled(before, shown, fade.value))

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
        // old pictures never pass as live: say how old and why, stop the loop, take the colour out
        if (loop != null && !current) {
            WarningStrip(when {
                health == RadarHealth.FAILED -> "Radar is from $asOf and could not be refreshed - check ${Radar.OFFICIAL_SITE}"
                radar.loading -> "Radar is from $asOf - loading the latest pictures"
                health == RadarHealth.OLD_PICTURE -> "The radar service has no picture newer than $asOf - check ${Radar.OFFICIAL_SITE}"
                health == RadarHealth.AGED -> "Radar is from $asOf - next refresh at about " +
                    Fmt.time(Radar.nextRefresh(radar, cfg.refresh.radarMinutes), zone, cfg.clock24h)
                else -> "Radar is from $asOf and has not been refreshed since - check ${Radar.OFFICIAL_SITE}"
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
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val plan = RadarLayout.plan(maxWidth.value, maxHeight.value, cfg.textScale)
            val gap = RadarLayout.GAP.dp
            val map: @Composable (RadarView, Modifier) -> Unit = { v, m -> RadarMap(v, m, pictures, frame, previous, labelled, fade.value, current, cfg.clock24h) }
            val wider: @Composable (Modifier) -> Unit = { m -> map(RadarView.REGIONAL, m) }
            val time: @Composable (Modifier) -> Unit = { m -> RadarTime(newest, now, current, m) }
            val marks: @Composable (Modifier) -> Unit = { m -> FrameStrip(frames.map { it.time }, labelled?.time, current, cfg.clock24h, m) }
            when (plan.kind) {
                RadarLayout.Kind.BESIDE -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    map(RadarView.LOCAL, Modifier.width(plan.localWidth.dp))
                    SideColumn(Modifier.weight(1f).fillMaxHeight(), wider, time, marks)
                }
                RadarLayout.Kind.BESIDE_SPLIT -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    Column(Modifier.width(plan.localWidth.dp)) {
                        map(RadarView.LOCAL, Modifier.width(plan.localWidth.dp))
                        time(Modifier.padding(top = RadarLayout.TEXT_GAP.dp))
                        marks(Modifier.padding(top = 10.dp))
                    }
                    SideColumn(Modifier.weight(1f).fillMaxHeight(), wider)
                }
                RadarLayout.Kind.ACROSS -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    map(RadarView.LOCAL, Modifier.width(plan.localWidth.dp))
                    map(RadarView.REGIONAL, Modifier.weight(1f, fill = false))
                    SideColumn(Modifier.width((RadarLayout.INFO_WIDTH * cfg.textScale.coerceIn(0.7f, 2f)).dp).fillMaxHeight(), null, time, marks)
                }
                RadarLayout.Kind.STACKED -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(RadarLayout.TEXT_GAP.dp)) {
                    map(RadarView.LOCAL, Modifier.width(plan.localWidth.dp))
                    SideColumn(Modifier.weight(1f).fillMaxWidth(), wider, time, marks)
                }
            }
        }
    }
}

/** The pieces of [SideColumn]. Notes and credit come in a long and a short form. */
private enum class Piece { MAP, TIME, MARKS, KEY, NOTE, SHORT_NOTE, CREDIT, SHORT_CREDIT }

/** One way to fill [SideColumn]. */
private class Fill(val map: Boolean, val note: Piece?, val credit: Piece = Piece.CREDIT, val marks: Boolean = true)

/** From everything down to the least that must be there: the time of the picture, the colour key and the credit. */
private val FILLS = listOf(
    Fill(map = true, Piece.NOTE), Fill(map = true, Piece.SHORT_NOTE),
    Fill(map = false, Piece.NOTE), Fill(map = false, Piece.SHORT_NOTE), Fill(map = false, Piece.SHORT_NOTE, Piece.SHORT_CREDIT),
    Fill(map = false, null, Piece.SHORT_CREDIT), Fill(map = false, null, Piece.SHORT_CREDIT, marks = false),
)

/**
 * The column with the text: the wider map on top (when [map] is given and there is room for it), then the time of the
 * newest picture, the loop marks, the colour key, a note, and the credit line at the bottom.
 *
 * A small window with large text cannot hold all of that. The texts are measured, and the first entry of [FILLS] that
 * fits is shown. The map only gets what the texts leave: a map that asks for its own height would be drawn over the
 * heading and the warning above it.
 */
@Composable
private fun SideColumn(modifier: Modifier, map: (@Composable (Modifier) -> Unit)?, time: (@Composable (Modifier) -> Unit)? = null, marks: (@Composable (Modifier) -> Unit)? = null) {
    val p = LocalPalette.current
    val least = (RadarLayout.LEAST_MAP_HEIGHT * LocalScale.current).dp
    val note: @Composable (Piece, String) -> Unit = { piece, text ->
        Text(text, style = MaterialTheme.typography.bodyMedium, color = p.dim, modifier = Modifier.layoutId(piece).padding(top = 10.dp))
    }
    val credit: @Composable (Piece, String) -> Unit = { piece, text ->
        Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.layoutId(piece).padding(top = 8.dp))
    }
    Layout({
        map?.invoke(Modifier.layoutId(Piece.MAP))
        time?.invoke(Modifier.layoutId(Piece.TIME))
        marks?.invoke(Modifier.layoutId(Piece.MARKS).padding(top = 10.dp))
        RadarKey(Modifier.layoutId(Piece.KEY).padding(top = if (time != null) 18.dp else 0.dp))
        note(Piece.NOTE, "The rings show the distance from home. Radar shows rain and snow in the air, not what reaches the ground.")
        note(Piece.SHORT_NOTE, "Radar shows rain in the air, not on the ground.")
        credit(Piece.CREDIT, "Radar: NOAA / National Weather Service (MRMS). Map: U.S. Geological Survey.")
        credit(Piece.SHORT_CREDIT, "Radar: NOAA / NWS (MRMS). Map: USGS.")
    }, modifier.clipToBounds(), remember(least) {
        MeasurePolicy { pieces, constraints ->
            val width = constraints.maxWidth; val height = constraints.maxHeight
            val wider = pieces.firstOrNull { it.layoutId == Piece.MAP }
            val texts = pieces.filter { it !== wider }.associate { it.layoutId to it.measure(Constraints(maxWidth = width)) }
            fun shown(f: Fill) = listOfNotNull(texts[Piece.TIME], if (f.marks) texts[Piece.MARKS] else null, texts[Piece.KEY], texts[f.note], texts[f.credit])
            val gap = RadarLayout.TEXT_GAP.dp.roundToPx()
            // the height that is left for the wider map
            fun left(f: Fill) = height - gap - shown(f).sumOf { it.height }
            val fill = FILLS.firstOrNull { if (it.map) wider != null && left(it) >= least.roundToPx() else left(it) + gap >= 0 } ?: FILLS.last()
            val picture = if (!fill.map) null else {
                val h = min(left(fill), (width / MAP_ASPECT).roundToInt())
                wider!!.measure(Constraints.fixed(min(width, (h * MAP_ASPECT).roundToInt()), h))
            }
            layout(width, height) {
                picture?.place(0, 0)
                var y = if (picture != null) picture.height + gap else 0
                for (text in shown(fill)) {
                    text.place(0, if (text === texts[fill.credit]) max(y, height - text.height) else y)
                    y += text.height
                }
            }
        }
    })
}

/** Time and age of the newest picture. In a narrow column the age goes to its own line. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RadarTime(newest: Instant?, now: Instant, current: Boolean, modifier: Modifier) {
    val p = LocalPalette.current
    val zone = LocalDisplayZone.current
    Column(modifier) {
        Text(if (current) "Newest picture" else "Newest picture · not current", style = MaterialTheme.typography.titleMedium, color = if (current) p.dim else p.watch)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(Fmt.asOf(newest, now, zone, LocalClock24h.current), style = MaterialTheme.typography.headlineLarge, color = if (current) p.text else p.watch)
            Text(Fmt.ago(newest, now), style = MaterialTheme.typography.titleLarge, color = if (current) p.dim else p.watch, modifier = Modifier.align(Alignment.Bottom).padding(bottom = 3.dp))
        }
    }
}

/** The colour key, large enough to tell the colours apart from across the room; wraps as whole entries in a narrow column. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RadarKey(modifier: Modifier) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((name, colour) in RAIN_SCALE) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(width = 36.dp, height = 20.dp).background(colour, RoundedCornerShape(3.dp)))
            Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false)
        }
    }
}

/**
 * One map: background, the radar picture (cross-faded from the one before), distance rings, the home marker, and on
 * the close map the time of the picture that is on screen.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RadarMap(view: RadarView, modifier: Modifier, pictures: RadarPictures, frame: RadarPictures.Shown?, previous: RadarPictures.Shown?,
                     labelled: RadarPictures.Shown?, fade: Float, current: Boolean, h24: Boolean) {
    val p = LocalPalette.current
    val zone = LocalDisplayZone.current
    val shape = RoundedCornerShape(14.dp)
    val base = pictures.background(view)
    val strength = if (current) 0.88f else 0.6f
    // not current: the loop stands on the newest picture, and a colourless copy of it is ready a moment later
    val still = if (current) null else pictures.greyNewest(view)
    val filter = if (current) null else GREY
    val local = view == RadarView.LOCAL
    Box(modifier.aspectRatio(MAP_ASPECT).clip(shape).background(if (p.dark) p.panel else p.panel2).border(1.dp, p.line, shape)) {
        // the dark form of the map is made when the picture is decoded (RadarPictures.show), not here
        if (base != null) Image(base, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds, alpha = if (p.dark) 0.85f else 1f)
        // plain (bilinear) smoothing: the finer kinds cost seconds per screen frame without a graphics card
        if (still != null) Image(still, "Radar, not current", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds, alpha = strength, filterQuality = FilterQuality.Low)
        else if (frame != null) {
            if (fade < 1f && previous != null && previous !== frame)
                Image(previous.picture(view), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds, alpha = strength * (1f - fade), colorFilter = filter, filterQuality = FilterQuality.Low)
            Image(frame.picture(view), "Radar, ${if (local) "around home" else "wider region"}", Modifier.fillMaxSize(),
                contentScale = ContentScale.FillBounds, alpha = strength * fade.coerceIn(0f, 1f), colorFilter = filter, filterQuality = FilterQuality.Low)
        }
        // home is the centre of both maps; the rings give the scale
        val measurer = rememberTextMeasurer()
        val halo = if (p.dark) Color.Black else Color.White
        val mark = p.accent; val line = p.text; val plate = p.panel
        val ringStyle = MaterialTheme.typography.bodyMedium.copy(color = p.text, fontWeight = FontWeight.SemiBold)
        val homeStyle = (if (local) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium).copy(color = p.text, fontWeight = FontWeight.SemiBold)
        val titleStyle = MaterialTheme.typography.titleMedium
        Canvas(Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2, size.height / 2)
            val underTitle = titleStyle.lineHeight.toPx() + 22.dp.toPx()
            fun label(text: androidx.compose.ui.text.TextLayoutResult, at: Offset) {
                val padX = 6.dp.toPx(); val padY = 1.dp.toPx()
                drawRoundRect(plate.copy(alpha = 0.88f), Offset(at.x - padX, at.y - padY), Size(text.size.width + 2 * padX, text.size.height + 2 * padY), CornerRadius(5.dp.toPx()))
                drawText(text, topLeft = at)
            }
            for (miles in view.ringMiles) {
                val r = (view.ringRadius(miles) * size.width).toFloat()
                drawCircle(halo.copy(alpha = 0.55f), r, c, style = Stroke(3.5.dp.toPx()))
                drawCircle(line.copy(alpha = 0.85f), r, c, style = Stroke(1.5.dp.toPx()))
                val t = measurer.measure("$miles mi", ringStyle)
                // at the top of the ring; on a small map, where the title would cover it, at the lower right
                val top = c.y - r - t.size.height / 2f
                label(t, if (top >= underTitle) Offset(c.x - t.size.width / 2f, top) else Offset(c.x + r * 0.7f - t.size.width / 2f, c.y + r * 0.7f - t.size.height / 2f))
            }
            val r = (if (local) 16 else 11).dp.toPx()
            val w = (if (local) 4 else 3).dp.toPx()
            drawCircle(halo, r, c, style = Stroke(w + 5.dp.toPx()))
            drawCircle(mark, r, c, style = Stroke(w))
            drawCircle(halo, w + 2.5.dp.toPx(), c)
            drawCircle(mark, w, c)
            val t = measurer.measure("Home", homeStyle)
            label(t, Offset(c.x + r + 14.dp.toPx(), c.y - t.size.height / 2f))
        }
        // title; the size of the area is left out on a map that is too small for the whole line
        FlowRow(Modifier.align(Alignment.TopStart).padding(10.dp).background(p.panel.copy(alpha = 0.88f), RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), maxLines = 1) {
            Text(if (local) "Around home" else "Wider region", style = titleStyle, maxLines = 1, softWrap = false, modifier = Modifier.align(Alignment.Bottom))
            Text("about ${"%,d".format(java.util.Locale.US, view.widthMiles)} mi (${"%,d".format(java.util.Locale.US, view.widthKm)} km) across",
                style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false, modifier = Modifier.align(Alignment.Bottom))
        }
        if (labelled != null && local) Text(Fmt.time(labelled.time, zone, h24), style = MaterialTheme.typography.titleLarge, color = if (current) p.text else p.watch,
            modifier = Modifier.align(Alignment.BottomStart).padding(10.dp).background(p.panel.copy(alpha = 0.88f), RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 4.dp))
        // maps and radar pictures appear together (RadarPictures.show): until then the map is not missing, only not decoded yet
        if (base == null && frame != null) Text("Background map not available", style = MaterialTheme.typography.bodySmall, modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp))
    }
}

/** One mark per picture of the loop, the one on screen lit; first and last labelled with their time. Shrinks to the room it gets. */
@Composable
private fun FrameStrip(times: List<Instant>, shown: Instant?, current: Boolean, h24: Boolean, modifier: Modifier) {
    val p = LocalPalette.current
    val zone = LocalDisplayZone.current
    if (times.isEmpty()) return
    Row(modifier.width((130 + 36 * times.size).dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(Fmt.time(times.first(), zone, h24), style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false, modifier = Modifier.padding(end = 4.dp))
        for (t in times) {
            val on = t == shown
            Box(Modifier.weight(1f).height(if (on) 12.dp else 5.dp).background(if (!on) p.line else if (current) p.accent else p.watch))
        }
        Text(Fmt.time(times.last(), zone, h24), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 4.dp))
    }
}
