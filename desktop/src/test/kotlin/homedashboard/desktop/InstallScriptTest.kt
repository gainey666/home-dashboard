package homedashboard.desktop

import org.junit.Assume.assumeTrue
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * packaging/install_linux.sh with stand-ins for java, sudo and apt-get: which Java package it asks for on which
 * system. Nothing is installed, and nothing is written outside a temporary folder. Needs `sh` on the PATH (always
 * there on Linux, on Windows it comes with Git); skipped without it.
 */
class InstallScriptTest {
    private val dir = Files.createTempDirectory("hd-install-test").toFile()
    private val app = File(dir, "HomeDashboard").apply { mkdirs() }
    private val launcher = File(dir, "share/applications/home-dashboard.desktop")

    init {
        for (f in listOf("install_linux.sh", "run_home_dashboard.sh")) File("packaging/$f").copyTo(File(app, f)).setExecutable(true)
        // ~ stands for the shell's dollar sign. The stand-ins start no other program: that takes long on a busy Windows PC.
        command("sudo", """exec "~@"""")
        // "java" answers like the real one, from two things in the temporary folder: its version and the window library
        command("java", """
            d=~{0%/*}/..
            [ -f "~d/version" ] || exit 127
            read -r v < "~d/version"
            echo "    java.home = ~d/jdk" >&2
            echo "    java.specification.version = ~v" >&2""")
        // "apt-get" knows only the Java packages listed in the file "offers" ("name version"); every other package is there
        command("apt-get", """
            d=~{0%/*}/..
            echo "~*" >> "~d/apt.log"
            for a in "~@"; do case "~a" in *-jre)
                found=
                while read -r name v; do [ "~name" != "~a" ] || found=~v; done < "~d/offers"
                [ -n "~found" ] || exit 100
                [ "~1" = install ] || continue
                echo "~found" > "~d/version"; : > "~d/jdk/lib/libawt_xawt.so" ;;
            esac; done""")
    }

    @AfterTest fun cleanUp() { dir.deleteRecursively() }

    private fun command(name: String, body: String) =
        File(dir, "bin/$name").apply { parentFile.mkdirs(); writeText("#!/bin/sh\n" + body.trimIndent().trim().replace('~', '$') + "\n"); setExecutable(true) }

    /**
     * Runs the script on a system that offers [offers] and has Java [java] (null = none), with or without [desktop]
     * support. Returns the exit code, and the Java package that it installed (empty = none).
     */
    private fun install(vararg offers: Pair<String, String>, java: String? = null, desktop: Boolean = true): Pair<Int, String> {
        for (f in listOf("version", "jdk", "apt.log", "share")) File(dir, f).deleteRecursively()
        File(dir, "offers").writeText(offers.joinToString("") { "${it.first} ${it.second}\n" })
        File(dir, "jdk/lib").mkdirs()
        if (java != null) File(dir, "version").writeText("$java\n")
        if (java != null && desktop) File(dir, "jdk/lib/libawt_xawt.so").writeText("")
        val run = ProcessBuilder("sh", File(app, "install_linux.sh").path.replace('\\', '/')).redirectErrorStream(true).redirectOutput(File(dir, "out.txt"))
        run.environment().apply {
            put("PATH", File(dir, "bin").path + File.pathSeparator + (get("PATH") ?: ""))
            put("XDG_DATA_HOME", File(dir, "share").path.replace('\\', '/'))
            remove("HOME_DASHBOARD_JAVA")
        }
        val p = try { run.start() } catch (e: IOException) { assumeTrue("no sh on the PATH", false); throw e }
        assertTrue(p.waitFor(10, TimeUnit.MINUTES), "the script hangs")
        val asked = File(dir, "apt.log").readLines()
        assertTrue("update" in asked, "$asked")
        val installed = asked.single { it.startsWith("install ") }.split(' ')
        assertTrue(installed.containsAll(listOf("-y", "libgl1", "libfontconfig1", "libnotify-bin")), "$installed")
        return p.exitValue() to installed.filter { it.endsWith("-jre") }.joinToString(" ")
    }

    @Test fun asksForAJavaPackageThatTheSystemHas() {
        // Debian 13 and the Raspberry Pi OS made from it: no openjdk-17-jre
        assertEquals(0 to "openjdk-21-jre", install("openjdk-21-jre" to "21", "openjdk-25-jre" to "25", "default-jre" to "21"))
        assertTrue("run_home_dashboard.sh" in launcher.readText())
        // Debian 12: no openjdk-21-jre. A Java that cannot open a window (a "-headless" package) does not count.
        assertEquals(0 to "openjdk-17-jre", install("openjdk-17-jre" to "17", "default-jre" to "17", java = "17", desktop = false))
        // a later system with neither of the two, and with a Java that is too old
        assertEquals(0 to "default-jre", install("default-jre" to "25", java = "11"))
    }

    @Test fun leavesAJavaThatIsGoodEnoughAlone() {
        assertEquals(0 to "", install("openjdk-21-jre" to "21", java = "17"))
        assertTrue(launcher.isFile)
    }

    /** No menu entry for an app that could not start. */
    @Test fun saysSoWhenThereIsNoUsableJava() {
        val (code, installed) = install("default-jre" to "11")
        assertTrue(code != 0, "ended as if all was well, with '$installed'")
        assertFalse(launcher.exists())
        assertTrue("Java 17" in File(dir, "out.txt").readText(), File(dir, "out.txt").readText())
    }
}
