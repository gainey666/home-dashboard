package homedashboard.desktop

import homedashboard.Radar
import homedashboard.ui.RadarLayout
import org.junit.Assume.assumeTrue
import java.io.File
import java.time.LocalDateTime
import java.util.zip.ZipFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What the build writes into the files that are passed on to others. */
class BuildArchivesTest {
    /**
     * A zip or jar stores the local clock time of the PC that built it, which gives away its time zone. The build
     * writes one fixed time instead (build.gradle.kts). Checked on the jars of the two other modules.
     */
    @Test fun jarsDoNotTellTheClockOfTheBuildPc() {
        for (type in listOf(Radar::class.java, RadarLayout::class.java)) {
            val file = File(type.protectionDomain.codeSource.location.toURI())
            assumeTrue("$file is not a jar (run by an IDE?)", file.isFile)
            ZipFile(file).use { zip ->
                val entries = zip.entries().asSequence().toList()
                assertTrue(entries.size > 5, "$file has ${entries.size} entries")
                for (e in entries) assertEquals(LocalDateTime.of(1980, 2, 1, 0, 0), e.timeLocal, "${file.name}: ${e.name}")
            }
        }
    }
}
