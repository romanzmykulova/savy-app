package im.savy.app.rooms

import im.savy.app.net.Site
import im.savy.app.store.Folder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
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
    fun drop(key: String) = change { list -> list.filter { it.key != key } }
    fun again(key: String) { change { list -> list.map { if (it.key == key) it.copy(refused = "") else it } }; wake() }

    /** The phone is online again, or somebody opened the app: try now, do not wait the pause out. */
    fun wake() { knock.trySend(Unit) }

    /** Runs while the company is there. [sent] gets each message as the CRM has it, before it leaves the queue. */
    suspend fun run(sent: suspend (Message) -> Unit) {
        var pause = FIRST
        while (true) {
            val next = all.value.firstOrNull { it.refused.isEmpty() }
            if (next == null) { knock.receive(); pause = FIRST; continue }
            when (val came = send(next)) {
                is Came.There -> { sent(came.message); drop(next.key); pause = FIRST }
                is Came.Refused -> { change { list -> list.map { if (it.key == next.key) it.copy(refused = came.why) else it } }; pause = FIRST }
                Came.Later -> { if (withTimeoutOrNull(pause) { knock.receive() } != null) delay(FIRST / 4); pause = (pause * 2).coerceAtMost(LONGEST) }
            }
        }
    }

    private sealed interface Came { data class There(val message: Message) : Came; data class Refused(val why: String) : Came; data object Later : Came }

    private suspend fun send(it: Unsent): Came {
        val answer = try {
            site.post("rooms/${it.room}/messages?md=1", buildJsonObject { put("text", it.text); put("root", it.root); put("client_key", it.key) })
        } catch (e: CancellationException) { throw e } catch (_: Exception) { return Came.Later }
        val message = answer.read<Message>()
        return when {
            answer.ok && message != null -> Came.There(message)
            // Too fast, signed out, a fault, or a page of something between us and the CRM: not a word about this message.
            answer.status == 429 || answer.status == 401 || answer.status >= 500 || answer.code.isEmpty() -> Came.Later
            else -> Came.Refused(answer.message.ifEmpty { answer.code })
        }
    }

    private fun change(by: (List<Unsent>) -> List<Unsent>) { all.update(by); folder.save(FILE, all.value) }

    private companion object { const val FILE = "unsent.json"; const val FIRST = 2_000L; const val LONGEST = 60_000L }
}
