package homedashboard.desktop

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ImageInfo
import homedashboard.Alert
import homedashboard.ui.DashboardPlatform
import java.awt.SystemTray
import java.awt.TrayIcon
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileLock
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

val IS_WINDOWS = System.getProperty("os.name").lowercase().startsWith("windows")

/**
 * Data folder: `HOME_DASHBOARD_HOME` env, or `<app>/data` if a portable.txt sits next to the app,
 * else `%LOCALAPPDATA%\HomeDashboard` / `~/.local/share/home-dashboard`.
 * Inside: config.json, prep.json, seen_alerts.json, logs/.
 */
class AppDirs(env: (String) -> String? = System::getenv, windows: Boolean = IS_WINDOWS, userHome: String = System.getProperty("user.home")) {
    val home: File
    val logs: File

    init {
        val portable = appDir()?.takeIf { File(it, "portable.txt").isFile }?.let { File(it, "data") }
        home = env("HOME_DASHBOARD_HOME")?.takeIf { it.isNotBlank() }?.let { File(it) }
            ?: portable
            ?: if (windows) File(env("LOCALAPPDATA")?.takeIf { it.isNotBlank() } ?: "$userHome/AppData/Local", "HomeDashboard")
            else File(env("XDG_DATA_HOME")?.takeIf { it.startsWith("/") } ?: "$userHome/.local/share", "home-dashboard")
        logs = File(home, "logs")
        home.mkdirs(); logs.mkdirs()
    }

    companion object {
        fun appDir(): File? = runCatching {
            val jar = File(AppDirs::class.java.protectionDomain.codeSource.location.toURI())
            jar.parentFile?.let { if (it.name == "lib" || it.name == "app") it.parentFile else it }
        }.getOrNull()
    }
}

class FileLog(private val file: File, private val echo: Boolean = false) {
    private val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    init { if (file.length() > 1_000_000) runCatching { file.renameTo(File(file.path + ".1")) } }
    @Synchronized fun log(msg: String) {
        val line = "${LocalDateTime.now().format(fmt)} $msg\n"
        runCatching { file.appendText(line) }
        if (echo) print(line)
    }
}

/** One instance per user: a second start just exits (the first keeps running full-screen on the wall). */
class SingleInstance(dir: File) {
    private val raf = RandomAccessFile(File(dir, "instance.lock"), "rw")
    private var lock: FileLock? = null
    fun acquire(): Boolean { lock = runCatching { raf.channel.tryLock() }.getOrNull(); return lock != null }
    fun release() { runCatching { lock?.release() }; runCatching { raf.close() } }
}

object SystemTheme {
    fun isDark(): Boolean? = if (IS_WINDOWS) runCatching {
        Advapi32Util.registryGetIntValue(WinReg.HKEY_CURRENT_USER, "Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize", "AppsUseLightTheme") == 0
    }.getOrNull() else linux()

    private fun linux(): Boolean? {
        System.getenv("GTK_THEME")?.let { return it.lowercase().contains("dark") }
        for (c in listOf(arrayOf("gsettings", "get", "org.gnome.desktop.interface", "color-scheme"), arrayOf("gsettings", "get", "org.gnome.desktop.interface", "gtk-theme"))) {
            val out = run(*c)?.lowercase()?.trim('\'', '"', ' ') ?: continue
            if (out == "prefer-dark") return true
            if (out == "prefer-light") return false
            if (c.last() == "gtk-theme" && out.isNotEmpty()) return "dark" in out
        }
        return null
    }

    private fun run(vararg cmd: String): String? = runCatching {
        val p = ProcessBuilder(*cmd).redirectErrorStream(true).start()
        if (!p.waitFor(2, TimeUnit.SECONDS)) { p.destroyForcibly(); return null }
        if (p.exitValue() != 0) null else p.inputStream.bufferedReader().readText().trim()
    }.getOrNull()
}

/** Desktop notification: Windows tray balloon/toast, Linux notify-send. */
class Notifier(private val log: FileLog, iconImage: java.awt.Image?) {
    private var tray: TrayIcon? = null

    init {
        if (IS_WINDOWS && SystemTray.isSupported() && iconImage != null) runCatching {
            val t = TrayIcon(iconImage, "Home Dashboard").apply { isImageAutoSize = true }
            SystemTray.getSystemTray().add(t)
            tray = t
        }.onFailure { log.log("tray unavailable: ${it.message}") }
    }

    fun warnings(list: List<Alert>) {
        for (a in list.take(3)) {
            val title = "⚠ ${a.event}"
            val body = a.nwsHeadline.ifBlank { a.headline }.take(220)
            log.log("notify: ${a.event} (${a.id})")
            val t = tray
            if (t != null) t.displayMessage(title, body, TrayIcon.MessageType.WARNING)
            else if (!IS_WINDOWS) runCatching { ProcessBuilder("notify-send", "-u", "critical", "-a", "Home Dashboard", title, body).start() }
        }
    }

    fun dispose() { tray?.let { t -> runCatching { SystemTray.getSystemTray().remove(t) } } }
}

class DesktopPlatform(private val log: FileLog, var kioskHook: (Boolean) -> Unit = {}) : DashboardPlatform {
    override fun openUrl(url: String) {
        // Links come from feeds and from the storm data of the hurricane center. Only web addresses are handed to
        // the system: a file: or other link from a tampered answer could start a program.
        if (!homedashboard.Feeds.isSafeLink(url)) { log.log("not opened (not an http/https link): ${url.take(120)}"); return }
        try {
            if (java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.BROWSE))
                java.awt.Desktop.getDesktop().browse(java.net.URI(url))
            else ProcessBuilder(if (IS_WINDOWS) listOf("rundll32", "url.dll,FileProtocolHandler", url) else listOf("xdg-open", url)).start()
        } catch (e: Exception) { log.log("open $url failed: ${e.message}") }
    }

    override fun decodeImage(bytes: ByteArray): ImageBitmap? =
        runCatching {
            // Pixels are copied straight into a bitmap and every helper object is closed here, so that closing the
            // bitmap later (releaseImage) really frees the memory instead of leaving it to a garbage collection.
            val encoded = org.jetbrains.skia.Image.makeFromEncoded(bytes)
            try {
                val bitmap = Bitmap()
                bitmap.allocPixels(ImageInfo.makeN32(encoded.width, encoded.height, ColorAlphaType.PREMUL))
                if (encoded.readPixels(bitmap)) { bitmap.setImmutable(); bitmap.asComposeImageBitmap() }
                else { bitmap.close(); encoded.toComposeImageBitmap() }
            } finally { encoded.close() }
        }.getOrNull()

    /** Skia keeps the pixels outside the Java heap; closing gives them back at once instead of at some later garbage collection. */
    override fun releaseImage(image: ImageBitmap) { runCatching { image.asSkiaBitmap().close() }.onFailure { log.log("release image failed: $it") } }

    override fun onKioskChanged(on: Boolean) = kioskHook(on)
}
