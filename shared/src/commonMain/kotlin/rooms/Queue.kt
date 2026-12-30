package im.savy.app.rooms

import im.savy.app.net.Answer
import im.savy.app.net.Site
import im.savy.app.store.Folder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * What the person sent and the CRM does not have yet, on the phone until it does. In the order it was written, one at a time. Each has a
 * key of its own: sent twice because an answer was lost, it is still one message ([Unsent.key] is the CRM's `client_key`).
 */
class Queue(private val site: Site, private val folder: Folder) {
    private val all = MutableStateFlow(folder.load<List<Unsent>>(FILE).orEmpty())
    val waiting: StateFlow<List<Unsent>> = all
    private val knock = Channel<Unit>(Channel.CONFLATED)

    fun add(message: Unsent) { change { it + message }; wake() }
    fun drop(key: String) {
        val gone = all.value.firstOrNull { it.key == key }
        change { list -> list.filter { it.key != key } }
        gone?.files?.forEach { erase(it) }
        // What stood behind it in its room may go now.
        wake()
    }
    fun again(key: String) { change { list -> list.map { if (it.key == key) it.copy(refused = "") else it } }; wake() }

    /** Is there anything that could still go? */
    val goes: Boolean get() = all.value.distinctBy { it.room }.any { it.refused.isEmpty() }

    /** The phone is online again, or somebody opened the app: try now, do not wait the pause out. */
    fun wake() { knock.trySend(Unit) }

    private val eyes = MutableStateFlow(false)
    private val failing = MutableStateFlow(emptySet<String>())
    /** Tried and not taken so far: the person may give them up. */
    val stuck: StateFlow<Set<String>> = failing

    /** Nobody looks at the app: what is on its way still goes, nothing is tried again until somebody does. */
    fun seen(on: Boolean) { eyes.value = on; if (on) wake() }

    /**
     * Runs while the company is there. Of each room the oldest one goes; a refused one holds the later ones of its room back, so that they
     * never overtake it, and a room that cannot take one now holds no other room up. [sent] gets each message as the CRM has it, before it
     * leaves the queue.
     */
    suspend fun run(sent: suspend (Message, List<String>) -> Unit) {
        var pause = FIRST
        while (true) {
            val heads = all.value.distinctBy { it.room }.filter { it.refused.isEmpty() }
            if (heads.isEmpty()) { knock.receive(); pause = FIRST; continue }
            var moved = false
            for (next in heads) when (val came = send(next)) {
                is Came.There -> { sent(came.message, came.notes); drop(next.key); moved = true }
                is Came.Refused -> { change { list -> list.map { if (it.key == next.key) it.copy(refused = came.why) else it } }; moved = true }
                Came.Later -> failing.update { it + next.key }
            }
            if (moved) { pause = FIRST; continue }
            // Nobody looks: tried again only when something says so, the phone online again or the app seen.
            if (!eyes.value) { knock.receive(); pause = FIRST; continue }
            if (withTimeoutOrNull(pause) { knock.receive() } != null) delay(FIRST / 4)
            pause = (pause * 2).coerceAtMost(LONGEST)
        }
    }

    private sealed interface Came { data class There(val message: Message, val notes: List<String>) : Came; data class Refused(val why: String) : Came; data object Later : Came }

    private suspend fun send(it: Unsent): Came {
        val ids = ArrayList<Int>()
        for (file in it.files) {
            if (file.id > 0) { ids += file.id; continue }
            if (!SystemFileSystem.exists(Path(file.path))) continue
            val answer = try { site.upload("rooms/files", Path(file.path), file.name, file.mime) } catch (e: CancellationException) { throw e } catch (_: Exception) { return Came.Later }
            val stored = answer.read<FileOf>()?.id ?: 0
            if (!answer.ok || stored == 0) {
                // Too large for the server before the CRM, or kept out by it: that says no word of ours, and the same file never gets through.
                val never = answer.code.isEmpty() && answer.status in 400..499 && answer.status !in setOf(401, 408, 429)
                return if (waits(answer) && !never) Came.Later else Came.Refused(file.name + ": " + answer.message.ifEmpty { answer.code.ifEmpty { "HTTP ${answer.status}" } })
            }
            // Kept at once: after a cut line this file is not sent twice.
            change { list -> list.map { m -> if (m.key == it.key) m.copy(files = m.files.map { f -> if (f.path == file.path) f.copy(id = stored) else f }) else m } }
            ids += stored
        }
        if (it.text.isEmpty() && ids.isEmpty()) return Came.Refused("")
        val answer = try {
            site.post("rooms/${it.room}/messages?md=1", buildJsonObject { put("text", it.text); put("root", it.root); put("client_key", it.key); if (it.also) put("in_room", true); if (ids.isNotEmpty()) put("files", JsonArray(ids.map(::JsonPrimitive))) })
        } catch (e: CancellationException) { throw e } catch (_: Exception) { return Came.Later }
        val message = answer.read<Message>()
        return when {
            answer.ok && message != null -> Came.There(message, answer.notes())
            waits(answer) -> Came.Later
            else -> Came.Refused(answer.message.ifEmpty { answer.code })
        }
    }

    /** Too fast, signed out, a fault, or a page of something between us and the CRM: not a word about this message. */
    private fun waits(answer: Answer) = answer.status == 429 || answer.status == 401 || answer.status >= 500 || answer.code.isEmpty()

    private fun change(by: (List<Unsent>) -> List<Unsent>) { all.update(by); folder.save(FILE) { all.value }; failing.update { was -> was.filterTo(HashSet()) { key -> all.value.any { it.key == key } } } }

    private companion object { const val FILE = "unsent.json"; const val FIRST = 2_000L; const val LONGEST = 60_000L }
}

/** What only the writer is told about a message; the CRM keeps it nowhere. */
internal fun Answer.notes(): List<String> = runCatching { (meta?.get("notes") as? JsonArray)?.map { (it as JsonPrimitive).content } }.getOrNull().orEmpty()
