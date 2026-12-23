package homedashboard

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.SetSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

val prettyJson = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true; coerceInputValues = true; explicitNulls = true }

/** JSON file with atomic save; an unreadable file is kept as *.bad and defaults are used (never a crash). */
class JsonFile<T>(val file: File, private val ser: KSerializer<T>, private val default: () -> T) {
    var loadError: String? = null
        private set

    fun load(): T = try {
        if (file.isFile) prettyJson.decodeFromString(ser, file.readText()) else default().also { save(it) }
    } catch (e: Exception) {
        runCatching { file.copyTo(File(file.path + ".bad"), overwrite = true) }
        loadError = "${file.name} could not be read (${e.message?.take(80)}); defaults used, old file saved as ${file.name}.bad"
        default()
    }

    /** Null = saved. Otherwise a message for the user: what is on screen is not on disk. */
    @Synchronized
    fun save(v: T): String? = try {
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(prettyJson.encodeToString(ser, v))
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        null
    } catch (e: Exception) {
        "$SAVE_FAILED ${file.name} (${(e.message ?: e.javaClass.simpleName).take(80)}); changes will be lost when the app closes"
    }

    companion object {
        const val SAVE_FAILED = "Could not save"
    }
}

/** All files of the module in one folder: config.json, prep.json, seen_alerts.json. */
class DashboardFiles(val dir: File) {
    val config = JsonFile(File(dir, "config.json"), DashboardConfig.serializer()) { DashboardConfig() }
    val prep = JsonFile(File(dir, "prep.json"), PrepList.serializer()) { PrepList.defaults() }
    val seenAlerts = JsonFile(File(dir, "seen_alerts.json"), SetSerializer(String.serializer())) { emptySet() }
}

@Serializable
data class PrepItem(val id: String = UUID.randomUUID().toString(), val section: String, val text: String, val done: Boolean = false)

@Serializable
data class PrepList(val items: List<PrepItem> = emptyList(), val notes: String = "") {
    val sections: List<String> get() = items.map { it.section }.distinct()
    val doneCount get() = items.count { it.done }

    fun toggle(id: String) = copy(items = items.map { if (it.id == id) it.copy(done = !it.done) else it })
    fun edit(id: String, text: String) = copy(items = items.map { if (it.id == id) it.copy(text = text) else it })
    fun remove(id: String) = copy(items = items.filterNot { it.id == id })
    fun add(section: String, text: String): PrepList {
        val i = items.indexOfLast { it.section == section }
        val item = PrepItem(section = section, text = text)
        return copy(items = if (i < 0) items + item else items.toMutableList().apply { add(i + 1, item) })
    }
    fun uncheckAll() = copy(items = items.map { it.copy(done = false) })

    companion object {
        /** Starting list (based on NHC/Ready.gov guidance). Fully editable in the app. */
        fun defaults(): PrepList {
            val s = linkedMapOf(
                "Before the season" to listOf(
                    "Know your evacuation zone and route (county emergency site)",
                    "Review insurance (flood is separate!) and photograph/video the home",
                    "Trim trees and clear gutters",
                    "Check shutters / plywood, fasteners and tools",
                    "Test generator; store fuel safely; CO detector with fresh battery",
                ),
                "Supplies (7 days)" to listOf(
                    "Water: 1 gallon per person per day",
                    "Non-perishable food + manual can opener",
                    "Prescription medicines refilled (2 weeks) + first-aid kit",
                    "Flashlights, lanterns, spare batteries",
                    "NOAA weather radio (battery / hand-crank)",
                    "Power banks charged; car chargers",
                    "Cash in small bills",
                    "Pet food, carrier, vet records",
                    "Toiletries, wipes, trash bags, bleach",
                ),
                "Documents" to listOf(
                    "IDs, insurance policies, deeds, medical info in a waterproof bag",
                    "Copies on a USB stick / cloud",
                    "Emergency contact list on paper",
                ),
                "Watch issued (~48 h)" to listOf(
                    "Fill car gas tanks",
                    "Bring in / tie down outdoor furniture, grills, decorations",
                    "Install shutters or board windows",
                    "Freeze water bottles / ice; set fridge & freezer to coldest",
                    "Do laundry, run dishwasher, charge everything",
                ),
                "Warning issued (~36 h)" to listOf(
                    "Follow evacuation orders - leave early if in a surge zone",
                    "Fill bathtub for washing / flushing water",
                    "Move valuables and electronics off the floor",
                    "Park cars on high ground",
                    "Text check-in plan with family",
                ),
            )
            return PrepList(s.flatMap { (sec, items) -> items.map { PrepItem(section = sec, text = it) } })
        }
    }
}
