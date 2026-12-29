package im.savy.app.rooms

import im.savy.app.net.Answer
import im.savy.app.net.Site
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** What a person does with a message that is there: seen at once, taken back when the CRM refuses. */
class Acts(private val site: Site, private val scope: CoroutineScope, private val chat: TeamChat) {
    private val no = MutableSharedFlow<String>(extraBufferCapacity = 8)
    /** Why something was not done, in the CRM's own words; '' = it did not answer. */
    val refused: SharedFlow<String> = no

    /** null = refused, and said. */
    internal suspend fun done(call: suspend () -> Answer): Answer? {
        val answer = try { call() } catch (e: CancellationException) { throw e } catch (_: Exception) { no.emit(""); return null }
        if (!answer.ok) { no.emit(answer.message); return null }
        return answer
    }

    // ── reactions ──────────────────────────────────────────────────────────

    /** In the order they were pressed: a quick second press takes back what the first one put there. */
    private val inTurn = Mutex()
    private val pressed = HashMap<Int, Int>()

    fun react(m: Message, emoji: String, on: Boolean) {
        val was = m.reactions
        chat.change(m.room, m.id) { it.copy(reactions = with(it.reactions, emoji, on)) }
        scope.launch {
            inTurn.withLock {
                pressed[m.id] = (pressed[m.id] ?: 0) + 1
            }
            inTurn.withLock {
                val body: JsonElement = buildJsonObject { put("emoji", emoji) }
                val answer = done { if (on) site.post("room_messages/${m.id}/reactions", body) else site.delete("room_messages/${m.id}/reactions", body) }
                val left = (pressed[m.id] ?: 1) - 1; if (left > 0) pressed[m.id] = left else pressed.remove(m.id)
                val now = if (answer == null) was else answer.read<List<Reaction>>()
                // Pressed again meanwhile: the last answer counts.
                if (left == 0 && now != null) chat.change(m.room, m.id) { it.copy(reactions = now) }
            }
        }
    }
}

/** The reactions once this person put one there, or took it back. */
internal fun with(all: List<Reaction>, emoji: String, on: Boolean): List<Reaction> {
    val had = all.firstOrNull { it.emoji == emoji }
    return when {
        had?.me == on || had == null && !on -> all
        had == null -> all + Reaction(emoji, 1, true)
        !on && had.count <= 1 -> all - had
        else -> all.map { if (it === had) it.copy(count = it.count + if (on) 1 else -1, me = on) else it }
    }
}
