package homedashboard.desktop

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.jetbrains.skia.EncodedImageFormat
import homedashboard.DashboardController
import homedashboard.DashboardFiles
import homedashboard.HomeApi
import homedashboard.HomeLocation
import homedashboard.createHttpClient
import homedashboard.ui.DarkPalette
import homedashboard.ui.DashboardTheme
import homedashboard.ui.DashboardUiState
import homedashboard.ui.HomeDashboard
import homedashboard.ui.LightPalette
import homedashboard.ui.Tab
import java.io.File
import kotlin.system.exitProcess

const val APP_VERSION = "1.0.0"

/** Command line: only for automated checks. Real settings live in config.json. */
class Options(private val a: Array<String>) {
    private fun value(name: String) = a.firstOrNull { it.startsWith("--$name=") }?.substringAfter('=')
    val exitAfter = value("exit-after")?.toDoubleOrNull()
    val snapshot = value("snapshot")
    val offscreen = "--offscreen" in a
    /** Headless: load live data, render every tab to PNGs in this folder, exit. */
    val shots = value("shots")
    /** "lat,lon[,name]" for this run only (smoke tests / screenshots; config.json is untouched when used with HOME_DASHBOARD_HOME). */
    val location = value("location")
    val tab = value("tab")?.let { t -> Tab.entries.firstOrNull { it.name.equals(t, true) } }
}

fun main(args: Array<String>) {
    val opt = Options(args)
    val dirs = AppDirs()
    val log = FileLog(File(dirs.logs, "home-dashboard.log"), echo = opt.exitAfter != null || opt.shots != null)
    log.log("Home Dashboard $APP_VERSION (java ${System.getProperty("java.version")}, ${System.getProperty("os.name")}) home=${dirs.home}")
    val single = SingleInstance(dirs.home)
    if (opt.shots == null && opt.exitAfter == null && !single.acquire()) { println("Home Dashboard is already running"); return }

    val files = DashboardFiles(dirs.home)
    var cfg = files.config.load()
    files.config.loadError?.let { log.log(it) }
    opt.location?.split(',')?.let { p ->
        val lat = p.getOrNull(0)?.toDoubleOrNull(); val lon = p.getOrNull(1)?.toDoubleOrNull()
        if (lat != null && lon != null) cfg = cfg.copy(location = HomeLocation(p.getOrNull(2) ?: "%.2f, %.2f".format(lat, lon), lat, lon))
    }
    if (cfg.softwareRendering || System.getenv("HOME_DASHBOARD_RENDER") == "software") System.setProperty("skiko.renderApi", "SOFTWARE")

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val api = HomeApi(createHttpClient())
    val ctl = DashboardController(api, scope, files, cfg)
    val platform = DesktopPlatform(log)

    if (opt.shots != null) { takeShots(ctl, platform, File(opt.shots), log); exitProcess(0) }

    val iconBytes = runCatching { DesktopPlatform::class.java.getResourceAsStream("/home-dashboard.png")!!.readBytes() }.getOrNull()
    val icon = iconBytes?.let { runCatching { BitmapPainter(org.jetbrains.skia.Image.makeFromEncoded(it).toComposeImageBitmap()) }.getOrNull() }
    val notifier = Notifier(log, iconBytes?.let { runCatching { javax.imageio.ImageIO.read(it.inputStream()) }.getOrNull() })
    ctl.onNewWarnings = { notifier.warnings(it) }
    ctl.start()

    application {
        val config by ctl.config.collectAsState()
        val state = rememberWindowState(
            placement = if (config.kiosk) WindowPlacement.Fullscreen else WindowPlacement.Maximized,
            position = if (opt.offscreen) WindowPosition((-20000).dp, (-20000).dp) else WindowPosition.PlatformDefault,
            size = DpSize(1600.dp, 940.dp),
        )
        LaunchedEffect(config.kiosk) {
            if (!opt.offscreen) state.placement = if (config.kiosk) WindowPlacement.Fullscreen else WindowPlacement.Maximized
        }
        val ui = remember { DashboardUiState(opt.tab ?: Tab.HOME) }
        var sysDark by remember { mutableStateOf(SystemTheme.isDark() ?: true) }
        // Follow the OS theme only when asked to: with a fixed theme nothing is polled (on Linux each check starts a process).
        LaunchedEffect(config.theme) {
            if (config.theme != "dark" && config.theme != "light") while (true) {
                withContext(Dispatchers.IO) { SystemTheme.isDark() }?.let { if (it != sysDark) sysDark = it }
                delay(if (IS_WINDOWS) 3000 else 60_000)
            }
        }
        val dark = when (config.theme) { "dark" -> true; "light" -> false; else -> sysDark }
        fun quit() { notifier.dispose(); single.release(); exitApplication() }
        Window(onCloseRequest = ::quit, state = state, title = "Home Dashboard", icon = icon,
            onPreviewKeyEvent = { handleKey(it, ctl, ui) }) {
            DashboardTheme(if (dark) DarkPalette else LightPalette, config.textScale) {
                HomeDashboard(ctl, platform, ui)
            }
            if (opt.exitAfter != null) LaunchedEffect(Unit) {
                delay((opt.exitAfter * 1000).toLong())
                opt.snapshot?.let { path ->
                    runCatching {
                        val b = window.bounds
                        javax.imageio.ImageIO.write(java.awt.Robot().createScreenCapture(java.awt.Rectangle(b.x, b.y, b.width, b.height)), "png", File(path))
                    }.onFailure { log.log("snapshot failed: ${it.message}") }
                }
                val rt = Runtime.getRuntime()
                log.log("smoke: shown=${window.isShowing} ${window.width}x${window.height} heap=${(rt.totalMemory() - rt.freeMemory()) / 1048576}MB " +
                    "forecast=${ctl.forecast.value.value != null} alerts=${ctl.alerts.value.value?.size} storms=${ctl.storms.value.value?.size} news=${ctl.news.value.value?.size}")
                quit()
            }
        }
    }
    exitProcess(0)
}

/** F11 kiosk · Esc leave kiosk · F5 refresh · Ctrl+1..9 tabs (in the order of the tab bar). */
fun handleKey(e: KeyEvent, ctl: DashboardController, ui: DashboardUiState): Boolean {
    if (e.type != KeyEventType.KeyDown) return false
    val cfg = ctl.config.value
    when {
        e.key == Key.F11 -> ctl.updateConfig(cfg.copy(kiosk = !cfg.kiosk))
        e.key == Key.Escape && cfg.kiosk -> ctl.updateConfig(cfg.copy(kiosk = false))
        e.key == Key.F5 -> ctl.refreshAll()
        e.isCtrlPressed && e.key in TAB_KEYS -> Tab.visible(cfg).getOrNull(TAB_KEYS.indexOf(e.key))?.let { ui.tab = it }
        else -> return false
    }
    return true
}

private val TAB_KEYS = listOf(Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine)

/** Headless screenshots of every tab with live data (1920x1080, dark + a light status screen). */
fun takeShots(ctl: DashboardController, platform: DesktopPlatform, dir: File, log: FileLog) {
    dir.mkdirs()
    runBlocking {
        log.log("shots: loading live data for ${ctl.config.value.location}")
        ctl.refreshForecast(); ctl.refreshAlerts(); ctl.refreshAir(); ctl.refreshTropics(); ctl.refreshNews(); ctl.refreshRadar()
        log.log("shots: forecast=${ctl.forecast.value.error ?: "ok"} alerts=${ctl.alerts.value.value?.size ?: ctl.alerts.value.error} " +
            "storms=${ctl.storms.value.value?.size ?: ctl.storms.value.error} outlook=${ctl.outlook.value.value?.size} news=${ctl.news.value.value?.size} errors=${ctl.feedErrors.value} " +
            "radar=${ctl.radar.value.error ?: ctl.radar.value.value?.let { "${it.frames.size} frames, newest ${it.newest}, maps ${listOfNotNull(it.baseLocal, it.baseRegional).size}/2" }}")
    }
    fun shot(name: String, tab: Tab, dark: Boolean, waitMs: Long = 600) {
        val ui = DashboardUiState(tab)
        ui.radarAnimate = false   // a still of the newest picture
        if (tab == Tab.ALERTS) ui.expandedAlert = ctl.alerts.value.value?.firstOrNull()?.id
        val scene = ImageComposeScene(1920, 1080, Density(1f)) {
            DashboardTheme(if (dark) DarkPalette else LightPalette, ctl.config.value.textScale) { HomeDashboard(ctl, platform, ui) }
        }
        var t = 0L
        val until = System.currentTimeMillis() + waitMs
        // every frame is a copy of the whole page outside the Java heap (8 MB): given back at once, not at some later garbage collection
        do { scene.render(t).close(); t += 50_000_000; Thread.sleep(100) } while (System.currentTimeMillis() < until)
        val img = scene.render(t)
        File(dir, name).writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        img.close()
        scene.close()
        log.log("shots: wrote $name")
    }
    shot("01_status_dark.png", Tab.HOME, true)
    shot("01_status_light.png", Tab.HOME, false)
    shot("02_hourly.png", Tab.HOURLY, true)
    shot("03_daily.png", Tab.DAILY, true)
    shot("04_tropics.png", Tab.TROPICS, true, waitMs = 12_000)   // NHC graphics download
    shot("05_alerts.png", Tab.ALERTS, true)
    shot("06_news.png", Tab.NEWS, true)
    shot("07_prep.png", Tab.PREP, true)
    shot("08_settings.png", Tab.SETTINGS, true)
    shot("09_radar.png", Tab.RADAR, true, waitMs = 2500)   // pictures are decoded off the UI thread
}
