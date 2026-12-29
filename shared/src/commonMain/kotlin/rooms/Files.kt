package im.savy.app.rooms

import im.savy.app.store.Folder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.serialization.Serializable

/** A file the person chose, copied into the app: [path] is ours until the CRM has it. [id] = its number there once it was sent; 0 = not yet. */
@Serializable
data class Attached(val path: String, val name: String, val mime: String, val size: Long, val id: Int = 0) {
    val isPicture get() = mime.startsWith("image/")
}

/** What stands in the box of each room and was not sent: outlives the process. */
class Attachments(private val folder: Folder) {
    private val all = MutableStateFlow(folder.load<Map<String, List<Attached>>>(FILE).orEmpty())
    val waiting: StateFlow<Map<String, List<Attached>>> = all

    /** false = a message takes no more, the rest was left out. */
    fun add(place: String, files: List<Attached>): Boolean {
        val room = MOST - all.value[place].orEmpty().size; change { it + (place to it[place].orEmpty() + files.take(room)) }; files.drop(room).forEach(::erase)
        return files.size <= room
    }
    fun drop(place: String, file: Attached) { change { it + (place to it[place].orEmpty() - file) }; erase(file) }
    /** They go into a message. */
    fun take(place: String): List<Attached> = all.value[place].orEmpty().also { change { was -> was - place } }

    private fun change(by: (Map<String, List<Attached>>) -> Map<String, List<Attached>>) { all.update { was -> by(was).filterValues { it.isNotEmpty() } }; folder.save(FILE) { all.value } }
    companion object { private const val FILE = "attached.json"; const val MOST = 10 }
}

/** Our copy of a file goes; the person's own stays where it was. */
fun erase(file: Attached) { runCatching { SystemFileSystem.delete(Path(file.path), mustExist = false) } }
