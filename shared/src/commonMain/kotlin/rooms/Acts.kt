package im.savy.app.rooms

import im.savy.app.net.Answer
import im.savy.app.net.Site
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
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
    /** How many are on their way, by message. */
    private val pressed = MutableStateFlow<Map<Int, Int>>(emptyMap())

    fun react(m: Message, emoji: String, on: Boolean) {
        chat.change(m.room, m.id) { it.copy(reactions = with(it.reactions, emoji, on)) }
        pressed.update { it + (m.id to (it[m.id] ?: 0) + 1) }
        scope.launch {
            inTurn.withLock {
                val body: JsonElement = buildJsonObject { put("emoji", emoji) }
                val answer = done { if (on) site.post("room_messages/${m.id}/reactions", body) else site.delete("room_messages/${m.id}/reactions", body) }
                pressed.update { all -> ((all[m.id] ?: 1) - 1).let { if (it > 0) all + (m.id to it) else all - m.id } }
                val now = answer?.read<List<Reaction>>()
                if (answer == null) chat.change(m.room, m.id) { it.copy(reactions = with(it.reactions, emoji, !on)) }
                // Pressed again meanwhile: the last answer counts.
                else if (now != null && m.id !in pressed.value) chat.change(m.room, m.id) { it.copy(reactions = now) }
            }
        }
    }

    // ── changed, deleted, kept ─────────────────────────────────────────────

    /** The new words stand there at once. [back] = refused: the words go back to the person. */
    fun edit(m: Message, text: String, back: () -> Unit) {
        chat.change(m.room, m.id) { it.copy(md = text, edited = true) }
        scope.launch {
            val answer = done { site.patch("room_messages/${m.id}?md=1", buildJsonObject { put("text", text) }) }; val now = answer?.read<Message>()
            if (now == null) { chat.change(m.room, m.id) { it.copy(md = m.md, edited = m.edited) }; back() } else { chat.noted(now.id, answer.notes()); chat.took(m.room, listOf(now), answer.people()) }
        }
    }

    private val hidden = MutableStateFlow<Map<Int, Job>>(emptyMap())
    private val hiddenRooms = MutableStateFlow<Map<Int, Job>>(emptyMap())
    /** Deleted here, and the CRM hears of it once the undo has gone by. */
    val away: StateFlow<Set<Int>> = MutableStateFlow(emptySet<Int>()).also { out -> scope.launch { hidden.collect { out.value = it.keys } } }
    val awayRooms: StateFlow<Set<Int>> = MutableStateFlow(emptySet<Int>()).also { out -> scope.launch { hiddenRooms.collect { out.value = it.keys } } }

    private fun later(all: MutableStateFlow<Map<Int, Job>>, id: Int, does: suspend () -> Unit) {
        if (id in all.value) return
        // It is asked for even when the app is left meanwhile: whoever leaves does not undo.
        val job = scope.launch(start = CoroutineStart.LAZY) { withTimeoutOrNull(UNDO) { leaves.first() }; withContext(NonCancellable) { try { does() } finally { all.update { it - id } } } }
        all.update { it + (id to job) }; job.start()
    }
    private val leaves = MutableSharedFlow<Unit>()
    /** Nobody looks any more: what waits for its undo is done. */
    internal fun left() { scope.launch { leaves.emit(Unit) } }

    fun delete(m: Message) = later(hidden, m.id) { val now = done { site.delete("room_messages/${m.id}?md=1") }; if (now != null) chat.took(m.room, listOf(now.read<Message>() ?: m.copy(deleted = true, md = "", files = emptyList(), reactions = emptyList())), emptyMap()) }
    fun undelete(id: Int) { hidden.value[id]?.cancel(); hidden.update { it - id } }

    fun leave(room: Int) = later(hiddenRooms, room) { if (done { site.delete("rooms/$room/people/${chat.list.value.me.id}") } != null) { chat.gone(room); chat.refresh() } }
    fun stay(room: Int) { hiddenRooms.value[room]?.cancel(); hiddenRooms.update { it - room } }

    /** [until]: '' = as it stands, null = without a time. [then] gets what is kept now. */
    fun save(m: Message, on: Boolean, until: String? = "", then: (Saved?) -> Unit) {
        chat.change(m.room, m.id) { it.copy(saved = if (on) Saved(m.saved?.id ?: 0, if (until == "") m.saved?.until else until) else null) }
        scope.launch {
            val answer = done { site.put("room_messages/${m.id}/saved", buildJsonObject { put("saved", on); if (until != "") put("until", until) }) }
            if (answer == null) { chat.change(m.room, m.id) { it.copy(saved = m.saved) }; return@launch }
            val now = answer.read<Keeps>()?.saved; chat.change(m.room, m.id) { it.copy(saved = now) }; then(now)
        }
    }
    @Serializable private data class Keeps(val saved: Saved? = null)

    fun pin(m: Message, on: Boolean, no: () -> Unit = {}, then: () -> Unit = {}) {
        chat.change(m.room, m.id) { it.copy(pinned = if (on) Pinned(chat.list.value.me.id) else null) }
        scope.launch {
            val answer = done { site.put("room_messages/${m.id}/pin?md=1", buildJsonObject { put("pinned", on) }) }; val now = answer?.read<Message>()
            if (now == null) { chat.change(m.room, m.id) { it.copy(pinned = m.pinned) }; no(); return@launch }
            chat.took(m.room, listOf(now), answer.people()); chat.follow(m.room); then()
        }
    }

    // ── the work of an AI colleague ────────────────────────────────────────

    fun stop(room: Int, job: Int) { scope.launch { if (done { site.post("conversations/$job/abort") } != null) chat.follow(room) } }

    private companion object { const val UNDO = 6_000L }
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
