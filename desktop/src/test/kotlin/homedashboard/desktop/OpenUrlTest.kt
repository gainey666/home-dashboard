package homedashboard.desktop

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Links come from downloaded answers. Anything but a web address is written to the log and not handed to the system. */
class OpenUrlTest {
    @Test fun onlyWebAddressesAreHandedToTheSystem() {
        val file = File.createTempFile("hd-open-test", ".log").apply { deleteOnExit() }
        val platform = DesktopPlatform(FileLog(file))
        // none of these leads to anything that exists, so nothing could start even if the check were missing
        val refused = listOf("file:///no-such-folder/no-such-file.txt", "no-such-scheme:x", "\\\\no-such-host\\x", "", " ", "https//missing-colon")
        refused.forEach(platform::openUrl)
        val lines = file.readLines().filter { it.isNotBlank() }
        assertEquals(refused.size, lines.size, lines.joinToString("\n"))
        assertTrue(lines.all { "not opened" in it }, lines.joinToString("\n"))
    }
}
