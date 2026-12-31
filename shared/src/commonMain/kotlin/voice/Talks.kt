package im.savy.app.voice

import im.savy.app.net.Answer
import im.savy.app.net.Site
import im.savy.app.rooms.Attached
import im.savy.app.rooms.FileOf
import im.savy.app.rooms.Message
import im.savy.app.rooms.TeamChat
import im.savy.app.rooms.erase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.files.Path
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlin.time.Clock
import kotlin.time.TimeSource
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** What the CRM says of this person's calls with AI colleagues now. */
@Serializable data class TalkBoot(val offered: Boolean = false, val busy: Boolean = false, @SerialName("sound_kept") val kept: Boolean = false, @SerialName("first_call") val first: Boolean = false, /** Also in a conversation with one AI colleague alone, and in a room where nothing is written yet. */ val anywhere: Boolean = false, val live: Runs? = null)
@Serializable data class Runs(@SerialName("call_id") val call: Int = 0, @SerialName("conversation_id") val talk: Int = 0)
/** Where a talk stands in Team Chat. */
@Serializable data class TalkAt(val call: Int = 0, val room: Int = 0, val root: Int = 0, @SerialName("in_room") val inRoom: Boolean = false, val agent: Int = 0, val name: String = "")
@Serializable data class TalkTicket(@SerialName("call_id") val call: Int = 0, @SerialName("conversation_id") val talk: Int = 0, val thread: TalkAt? = null, val url: String = "", val ticket: String = "", /** In an open AI chat itself, not in one of its own. */ val direct: Boolean = false)
/** One's own talk with an AI colleague in a room: [id] = its chat, [under] = the message its line stands at. */
@Serializable data class TalkOf(val id: Int = 0, val call: Int = 0, val root: Int = 0, val under: Int = 0, @SerialName("in_room") val inRoom: Boolean = false, val agent: Int = 0, val name: String = "", val live: Boolean = false, val seconds: Int = 0)
/** The CRM's proposal of what to bring back to the room. */
@Serializable data class Draft(val lead: String = "", val text: String = "", val open: String = "", val todos: List<Todo> = emptyList(), val project: Int = 0, val room: Int = 0, val root: Int = 0)
@Serializable data class Todo(val title: String = "", val person: Int = 0, val name: String = "", val due: String = "")

/** What stands in a talk. [line] = its beginning or end, with its own [at]; [note] = why no answer came. */
data class TalkRow(
    val id: Int, val text: String = "", val mine: Boolean = false, val author: Int = 0, val at: String = "", val line: Boolean = false, val note: Boolean = false, val files: List<FileOf> = emptyList(),
    val writes: Boolean = false, /** Cut by the person; [say] = its number in the call, for "let it finish". */ val cut: Boolean = false, val say: Long = 0, /** Of the end of a call: the first answer nobody heard. */ val unheard: Int = 0, val missed: Boolean = false,
    /** Written here and not in the CRM yet: its own name, and why it was refused; [stuck] = there was no answer. */ val key: String = "", val refused: String = "", val stuck: Boolean = false,
)
data class TalkRows(val rows: List<TalkRow> = emptyList(), val ready: Boolean = false, /** An answer is on its way. */ val waits: Boolean = false)

/** The private talks of a person with AI colleagues inside Team Chat (the CRM: docs/spec/voice.md § "A talk inside Team Chat"). A talk is a light chat of the person's own. */
class Talks(internal val site: Site, private val scope: CoroutineScope, private val chat: TeamChat, /** Of an AI chat: this answer of it was cut or said on. */ private val changed: (Int, Int) -> Unit = { _, _ -> }) {
    private val now = MutableStateFlow<TalkBoot?>(null)
    /** null = this person calls nobody there. */
    val boot: StateFlow<TalkBoot?> = now
    private val all = MutableStateFlow<Map<Int, List<TalkOf>>>(emptyMap())
    /** One's own, by room. */
    val inRooms: StateFlow<Map<Int, List<TalkOf>>> = all
    private val said = MutableStateFlow<Map<Int, TalkRows>>(emptyMap())
    val rows: StateFlow<Map<Int, TalkRows>> = said
    private val nudge = Channel<Unit>(Channel.CONFLATED)
    /** The talk whose call runs on this phone. */
    @kotlin.concurrent.Volatile internal var calling = 0

    fun of(room: Int, id: Int) = all.value[room]?.firstOrNull { it.id == id }

    /** false = no answer. */
    suspend fun look(): Boolean {
        val a = quiet { site.get("voice/calls") } ?: return false
        if (a.ok) now.value = a.read<TalkBoot>()?.takeIf { it.offered } else if (a.status == 404) now.value = null
        return a.ok
    }
    internal fun began() = now.update { it?.copy(first = false, live = null) }

    suspend fun list(room: Int) { if (room > 0) quiet { site.get("rooms/$room/talks") }?.takeIf { it.ok }?.read<List<TalkOf>>()?.let { got -> all.update { it + (room to got.map { t -> t.copy(live = t.id == calling || t.live) }) } } }

    /** A call began that is on no list yet. */
    internal fun put(id: Int, at: TalkAt) {
        all.update { was -> val here = was[at.room].orEmpty(); was + (at.room to if (here.any { it.id == id }) here.map { if (it.id == id) it.copy(call = at.call, live = true) else it } else here + TalkOf(id, at.call, at.root, at.root, at.inRoom, at.agent, at.name, true)) }
    }
    internal fun moved(room: Int, id: Int, live: Boolean) { if (room == 0) { now.update { b -> if (!live && b?.live?.talk == id) b.copy(live = null) else b }; return }; all.update { was -> was + (room to was[room].orEmpty().map { if (it.id == id) it.copy(live = live) else it }) }; hear(); scope.launch { list(room) } }

    // ── what was said ──────────────────────────────────────────────────────

    /** Something is new in the open talk. */
    fun hear() { nudge.trySend(Unit) }

    /** Follows a talk as long as its page is before somebody's eyes. [gone] = it was deleted, or is not theirs any more. */
    suspend fun follow(id: Int, gone: () -> Unit) {
        var since = TimeSource.Monotonic.markNow(); var wrote = false; var settles: TimeSource.Monotonic.ValueTimeMark? = null; var waited = false
        while (true) {
            val had = said.value[id]?.rows.orEmpty().filter { it.id > 0 }
            // The newest few may still be written, or were cut: they are asked for again.
            val from = if (had.size > 3) had[had.size - 4].id else 0
            val a = quiet { site.get("conversations/$id/messages?since=$from") }
            if (a != null && (a.status == 403 || a.status == 404)) return gone()
            val got = a?.takeIf { it.ok }?.data as? JsonArray
            if (got != null) {
                val works = got.any { it.text("sender_type") == "agent" && it.flag("is_streaming") }
                if (wrote && !works) settles = TimeSource.Monotonic.markNow(); wrote = works
                val fresh = got.mapNotNull(::row)
                said.update { was ->
                    val before = was[id]?.rows.orEmpty(); val rows = before.filter { it.id in 1..from } + fresh; val lost = rows.map { it.unheard }.filter { it > 0 }.toSet()
                    val shown = rows.map { if (it.id in lost) it.copy(missed = true) else it }; val last = shown.lastOrNull { !it.line }
                    // A text that has just ended may be followed by work, whose row comes a moment later.
                    val waits = works || last?.mine == true || last != null && !last.note && settles?.let { it.elapsedNow().inWholeMilliseconds < SETTLE_MS } == true
                    was + (id to TalkRows(shown + before.filter { it.id == 0 }, true, waits))
                }
            }
            val waits = said.value[id]?.waits == true; if (waits && !waited) since = TimeSource.Monotonic.markNow(); waited = waits
            withTimeoutOrNull(if (waits && since.elapsedNow().inWholeMilliseconds < PATIENCE_MS || calling == id) BUSY_MS else IDLE_MS) { nudge.receive() }
        }
    }

    private fun JsonElement?.at(name: String): JsonElement? = (this as? JsonObject)?.get(name)
    private fun JsonElement?.text(name: String): String = (at(name) as? JsonPrimitive)?.contentOrNull.orEmpty()
    private fun JsonElement?.number(name: String): Int = (at(name) as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() } ?: 0
    private fun JsonElement?.flag(name: String): Boolean = (at(name) as? JsonPrimitive)?.let { it.booleanOrNull ?: (it.intOrNull == 1) } ?: false
    /** Stored in UTC without saying so. */
    private fun utc(at: String) = if (at.length == 19) at.replace(' ', 'T') + "Z" else at

    private fun row(m: JsonElement): TalkRow? {
        val more = m.at("content_json"); val text = m.text("content_md").trim(); val id = m.number("id")
        if (m.text("sender_type") == "system") {
            val sys = more.at("system"); val what = sys.text("variant")
            if (what == "voice_divider") return TalkRow(id, sys.text("words").ifEmpty { text }, at = sys.text("at"), line = true, unheard = ((sys.at("unheard") as? JsonArray)?.firstOrNull() as? JsonPrimitive)?.intOrNull ?: 0)
            val why = sys.text("message").ifEmpty { text }
            // Everything else the CRM writes there stands in the AI chat.
            return if (why.isNotEmpty() && ("error" in what || "warn" in what || "required" in what)) TalkRow(id, why, note = true) else null
        }
        val files = (more.at("attachments") as? JsonArray).orEmpty().map { FileOf(it.number("id"), it.text("filename"), it.text("mime"), (it.at("size") as? JsonPrimitive)?.longOrNull ?: 0, it.text("url")) }
        if (text.isEmpty() && files.isEmpty()) return null
        val voice = more.at("voice")
        return TalkRow(id, text, m.text("sender_type") == "user", m.number("sender_user_id"), utc(m.text("created_at")), files = files, writes = m.flag("is_streaming"), cut = voice.flag("cut"), say = (voice.at("say") as? JsonPrimitive)?.longOrNull ?: 0)
    }

    internal fun cut(id: Int, message: Int, say: Long, heard: String) {
        if (message > 0) changed(id, message)
        said.update { was -> was[id]?.let { r -> was + (id to r.copy(rows = r.rows.map { if (it.id == message) it.copy(cut = say > 0, say = say, text = if (say > 0 && heard.isNotEmpty()) heard else it.text) else it })) } ?: was }
        if (say == 0L || heard.isEmpty()) hear()
    }

    // ── written instead of spoken ──────────────────────────────────────────

    /** The files of what is on its way, by its name. */
    private val going = MutableStateFlow<Map<String, List<Attached>>>(emptyMap())
    private fun change(id: Int, by: (List<TalkRow>) -> List<TalkRow>) = said.update { it + (id to (it[id] ?: TalkRows()).let { r -> r.copy(rows = by(r.rows)) }) }

    @OptIn(ExperimentalUuidApi::class)
    fun write(id: Int, me: Int, text: String, files: List<Attached>) {
        val key = Uuid.random().toString(); going.update { it + (key to files) }
        change(id) { it + TalkRow(0, text, true, me, Clock.System.now().toString(), files = files.map { f -> FileOf(0, f.name, f.mime, f.size) }, key = key) }
        go(id, key, text)
    }
    fun again(id: Int, key: String) { val row = said.value[id]?.rows?.firstOrNull { it.key == key } ?: return; change(id) { all -> all.map { if (it.key == key) it.copy(refused = "", stuck = false) else it } }; go(id, key, row.text) }
    fun drop(id: Int, key: String) { going.value[key]?.forEach(::erase); going.update { it - key }; change(id) { all -> all.filter { it.key != key } } }

    private fun go(id: Int, key: String, text: String) { scope.launch {
        fun no(why: String) = change(id) { all -> all.map { if (it.key == key) it.copy(refused = why, stuck = true) else it } }
        val had = going.value[key].orEmpty(); val ids = ArrayList<Int>()
        for ((n, f) in had.withIndex()) {
            val got = if (f.id > 0) f.id else { val a = quiet { site.upload("conversations/$id/files", Path(f.path), f.name, f.mime) }; a?.takeIf { it.ok }?.data.number("id").takeIf { it > 0 } ?: return@launch no(a?.message.orEmpty()) }
            // Sent again, it does not go up twice.
            ids += got; going.update { it + (key to it[key].orEmpty().mapIndexed { i, x -> if (i == n) x.copy(id = got) else x }) }
        }
        val a = quiet { site.post("conversations/$id/messages", buildJsonObject { put("content", text); put("attachment_ids", JsonArray(ids.map(::JsonPrimitive))) }) }
        if (a == null || !a.ok) return@launch no(a?.message.orEmpty())
        going.update { it - key }; had.forEach(::erase); change(id) { all -> all.filter { it.key != key } + listOfNotNull(a.data?.let(::row)).filter { new -> all.none { it.id == new.id } } }; said.update { it + (id to it.getValue(id).copy(waits = true)) }; hear()
    } }

    // ── for the room ───────────────────────────────────────────────────────

    /** The CRM's answer, or why there is none in its own words; '' = there was no answer. */
    class Got<T>(val it: T?, val why: String = "")

    /** An AI colleague writes it: it takes its time. */
    suspend fun draft(call: Int): Got<Draft> = quiet { site.post("voice/calls/$call/draft", patient = true) }.let { a -> Got(a?.takeIf { it.ok }?.read<Draft>(), a?.message.orEmpty()) }

    /** The summary on its way to the room, by talk: the AI colleague proposes, the person changes it. [off] = things to do that are left out. */
    data class Bring(val draft: Draft = Draft(), val text: String = "", val open: String = "", val off: Set<Int> = emptySet(), val key: String = "", val busy: Boolean = true, val sending: Boolean = false, val why: String = "") {
        val todos get() = draft.todos.filterIndexed { i, _ -> i !in off }
        val ready get() = !busy && !sending && (text.isNotBlank() || todos.isNotEmpty())
    }
    private val brings = MutableStateFlow<Map<Int, Bring>>(emptyMap())
    val toBring: StateFlow<Map<Int, Bring>> = brings
    fun bring(talk: Int, by: (Bring) -> Bring) = brings.update { all -> all[talk]?.let { all + (talk to by(it)) } ?: all }
    fun dropBring(talk: Int) = brings.update { it - talk }
    @OptIn(ExperimentalUuidApi::class)
    fun summarize(t: TalkOf, noAnswer: String) {
        if (brings.value[t.id]?.let { it.busy || it.why.isEmpty() } == true) return
        brings.update { it + (t.id to Bring(key = Uuid.random().toString())) }
        scope.launch { val got = draft(t.call); bring(t.id) { if (got.it != null) it.copy(draft = got.it, text = got.it.text, open = got.it.open, busy = false) else it.copy(busy = false, why = got.why.ifEmpty { noAnswer }) } }
    }

    /**
     * As a message of the person's own, and of [made] each a task. [key] is the same for the same summary: one that arrived though its answer was lost gets the words as they are now.
     * [list] = how the things to do read in a message. The answer: how many tasks could not be made; those stand in the message.
     */
    suspend fun post(d: Draft, words: String, made: List<Todo>, key: String, list: (List<Todo>) -> String): Got<Int> {
        val a = quiet { site.post("rooms/${d.room}/messages?md=1", buildJsonObject { put("text", words); put("files", JsonArray(emptyList())); put("root", d.root); put("client_key", key) }) }
        val m = a?.takeIf { it.ok }?.read<Message>() ?: return Got(null, a?.message.orEmpty())
        suspend fun put(text: String) = quiet { site.patch("room_messages/${m.id}?md=1", buildJsonObject { put("text", text) }) }
        if (m.md != words) put(words).let { if (it?.ok != true) return Got(null, it?.message.orEmpty()) }
        val lost = made.filter { o -> quiet { site.post("tasks", buildJsonObject {
            put("title", o.title); put("project_id", d.project); put("from_room_message", m.id); if (o.person > 0) put("assignee_user_ids", JsonArray(listOf(JsonPrimitive(o.person)))); if (o.due.isNotEmpty()) put("due_date", o.due)
        }) }?.ok != true }
        if (lost.isNotEmpty()) put(words + "\n\n" + list(lost))
        chat.follow(d.room); return Got(lost.size)
    }

    @Serializable private data class Opened(val message: Int = 0)
    /** Everybody in the room reads the whole talk from now on. Answers with its message. */
    suspend fun open(room: Int, t: TalkOf): Got<Int> {
        val a = quiet { site.post("voice/calls/${t.call}/open", patient = true) }; val m = a?.takeIf { it.ok }?.read<Opened>()?.message ?: return Got(null, a?.message.orEmpty())
        all.update { it + (room to it[room].orEmpty().filter { x -> x.id != t.id }) }; chat.follow(room); return Got(m)
    }

    internal suspend fun quiet(call: suspend () -> Answer): Answer? = try { call() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }

    private companion object { const val BUSY_MS = 1_500L; const val IDLE_MS = 15_000L; const val SETTLE_MS = 3_000L; const val PATIENCE_MS = 180_000L }
}
