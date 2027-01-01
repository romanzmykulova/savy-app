package im.savy.app.aichat

import im.savy.app.account.percent
import im.savy.app.net.Answer
import im.savy.app.net.Site
import im.savy.app.net.lenient
import im.savy.app.rooms.Attached
import im.savy.app.rooms.FileOf
import im.savy.app.rooms.erase
import im.savy.app.store.Folder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.put
import kotlin.random.Random
import kotlin.time.Clock
import kotlin.time.TimeSource
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** A chat that is open. [more] = older messages are not here. */
data class AiOpen(
    val chat: AiChat, val messages: List<AiMessage> = emptyList(), val more: Boolean = false,
    /** false = only what the phone had. */
    val fresh: Boolean = false,
    /** It is there no more, or not for this person. */
    val gone: Boolean = false,
    /** The person wrote and nothing came back yet; when, in milliseconds. 0 = nothing is awaited. */
    val awaits: Long = 0, /** Its number: an answer has a later one. */ val asked: Int = 0,
    val notReady: NotReady? = null, val children: List<Child> = emptyList(),
) {
    val answers get() = messages.any { it.byAi && it.streams }
    /** How full its context is: of the newest answer that says so; one of another AI than the chat has now says nothing of this one. */
    val fill: Fill? get() = messages.asReversed().firstNotNullOfOrNull { it.fill?.takeIf { f -> '-' !in chat.model || '-' !in f.model || f.model.substringBefore('-') == chat.model.substringBefore('-') } }
    val works get() = answers || awaits > 0 || chat.works
    /** The answer is there, something of it still runs. */
    val behind get() = !answers && awaits == 0L && chat.works && (chat.tasks || chat.why == "background")
}

/** The AI chats of one organization: the list over all projects and without one, and the one that is open with its running answer. */
class AiChats(private val site: Site, private val folder: Folder, private val scope: CoroutineScope, /** Whose phone it is. */ private val me: () -> Int, private val readIn: (Int) -> Unit = {}) {
    private val rows = MutableStateFlow(folder.load<AiList>(LIST) ?: AiList())
    val list: StateFlow<AiList> = rows
    private val knows = MutableStateFlow(rows.value.chats.isNotEmpty())
    val known: StateFlow<Boolean> = knows
    private val far = MutableStateFlow(false)
    /** The CRM did not answer the last time it was asked. */
    val offline: StateFlow<Boolean> = far
    private val short = MutableStateFlow(AiFoot())
    /** Which of my chats work, ask, or have something I have not read. */
    val foot: StateFlow<AiFoot> = short
    private val read = MutableStateFlow(folder.load<Map<Int, String>>(READ).orEmpty())
    /** Up to when the person has seen each chat. */
    val seenTo: StateFlow<Map<Int, String>> = read
    private val shown = MutableStateFlow<Map<Int, AiOpen>>(emptyMap())
    val chats: StateFlow<Map<Int, AiOpen>> = shown
    private val unsent = MutableStateFlow(folder.load<List<AiUnsent>>(UNSENT).orEmpty())
    val waiting: StateFlow<List<AiUnsent>> = unsent
    private val no = MutableSharedFlow<String>(extraBufferCapacity = 8)
    /** Why something was not done, in the CRM's own words; '' = it did not answer. */
    val refused: SharedFlow<String> = no

    private val eyes = MutableStateFlow(false)
    private val lines = HashMap<Int, Job>()
    private val one = Mutex()
    private val knock = Channel<Unit>(Channel.CONFLATED)
    @kotlin.concurrent.Volatile private var wanted = 0

    init { scope.launch { run() } }

    // ── seen or not ────────────────────────────────────────────────────────

    /** The app is before somebody's eyes, or is not: then no line is open. */
    fun seen(on: Boolean) { eyes.value = on; if (on) { wake(); if (wanted > 0) readIn(wanted) }; scope.launch { lineUp() } }

    /** The chat on top of the screen; 0 = none. */
    fun show(id: Int) {
        if (wanted == id) return
        wanted = id; if (id > 0 && eyes.value) readIn(id)
        if (id > 0 && shown.value[id] == null) {
            val kept = folder.load<AiKept>(file(id)); val row = rows.value.chats.firstOrNull { it.id == id }
            // The way back leads through the last few: they stay as they are.
            shown.update { was -> was.entries.toList().takeLast(4).associate { it.key to it.value } + (id to AiOpen(row ?: kept?.chat ?: AiChat(id), kept?.messages.orEmpty(), kept?.more ?: false)) }
        }
        scope.launch { lineUp() }
    }
    val top get() = wanted

    private suspend fun lineUp() = one.withLock {
        val want = if (eyes.value) wanted else 0
        lines.keys.filter { it != want }.forEach { lines.remove(it)?.cancel() }
        if (want > 0 && lines[want]?.isActive != true) lines[want] = scope.launch { live(want) }
    }

    // ── the open chat ──────────────────────────────────────────────────────

    /** While it is looked at: the line brings each piece, and beside it the CRM is asked now and then, for a line may be dead without saying so. */
    private suspend fun live(id: Int) {
        catchUp(id, whole = true); about(id)
        val bell = MutableStateFlow(false)
        scope.launchIn { hear(id, bell) }.let { line ->
            try {
                var slept = 0L; var row = 0L
                while (!site.signedOut.value && shown.value[id]?.gone != true) {
                    delay(STEP); slept += STEP; row += STEP
                    val now = shown.value[id] ?: return
                    val often = if (bell.value) SAFE else if (now.works) STEP else REST
                    if (slept >= often) { slept = 0; catchUp(id) }
                    if (row >= (if (now.chat.works || now.notReady != null) SHORT else SAFE)) { row = 0; about(id) }
                    // An answer that never began: nothing is awaited for ever.
                    if (now.awaits > 0 && Clock.System.now().toEpochMilliseconds() - now.awaits > 90_000 && !now.chat.works && !now.answers) put(id) { it.copy(awaits = 0) }
                }
            } finally { line.cancel() }
        }
    }
    private fun CoroutineScope.launchIn(does: suspend () -> Unit) = launch { does() }

    private suspend fun hear(id: Int, bell: MutableStateFlow<Boolean>) {
        var lost = 0; var at = ""
        while (!site.signedOut.value) {
            var worked = false; val began = TimeSource.Monotonic.markNow()
            try {
                val answer = site.get("conversations/$id/stream-ticket")
                if (answer.status == 501) return
                val ticket = answer.data as? JsonObject; val url = ticket?.text("live_url").orEmpty()
                if (answer.ok && url.isNotEmpty()) {
                    val last = mark(shown.value[id]?.messages.orEmpty())
                    site.listen("$url?ticket=${ticket!!.text("ticket")}" + (if (last > 0) "&last_event_id=$last" else "") + (if (at.isNotEmpty()) "&at=$at" else ""), ROW) { event, data ->
                        when (event) {
                            "open" -> { bell.value = true; scope.launch { catchUp(id) } }
                            "ping" -> { worked = true; (runCatching { lenient.parseToJsonElement(data) }.getOrNull() as? JsonObject)?.text("at")?.takeIf { it.isNotEmpty() }?.let { at = it } }
                            "resync" -> scope.launch { catchUp(id) }
                            "message", "streaming_update" -> { worked = true; came(id, data) }
                        }
                    }
                }
            } catch (e: CancellationException) { throw e } catch (_: Exception) { }
            bell.value = false
            // The line ends by itself after a quarter of an hour: opened again at once.
            lost = if (worked || began.elapsedNow().inWholeSeconds > 30) 0 else lost + 1
            delay(if (lost == 0) 300 else (1_000L shl lost.coerceAtMost(6)).coerceAtMost(30_000) + Random.nextLong(500))
        }
    }

    private suspend fun came(id: Int, data: String) {
        val said = runCatching { lenient.parseToJsonElement(data) }.getOrNull() as? JsonObject ?: return
        val row = messageOf(said) ?: return; val delta = said.inside("_stream_delta")
        if (delta == null) { took(id, listOf(row)); return }
        val had = shown.value[id]?.messages?.firstOrNull { it.id == row.id }
        val whole = grown(had, row, delta)
        if (whole != null) took(id, listOf(whole)) else if (had == null || had.streams) catchUp(id)
    }

    private fun messageOf(row: JsonElement): AiMessage? = runCatching { lenient.decodeFromJsonElement<AiMessage>(row) }.getOrNull()?.takeIf { it.id > 0 }
    private fun messagesOf(answer: Answer) = (answer.data as? JsonArray)?.mapNotNull(::messageOf).orEmpty()

    /** An answer that was over is another one now: cut in a call, or said on to its end. */
    internal fun changed(id: Int, message: Int) { if (shown.value[id] != null) scope.launch {
        delay(400); val now = messagesOf(asked { site.get("conversations/$id/messages?since=${message - 1}&full_turns=$FULL") }?.takeIf { it.ok } ?: return@launch).firstOrNull { it.id == message } ?: return@launch
        put(id) { it.copy(messages = it.messages.map { m -> if (m.id == message) now else m }) }
    } }

    private val asking = Mutex()
    /** What is new since the phone last knew; [whole] = the end of the chat anew, for steps the phone kept shut or an answer it missed. */
    private suspend fun catchUp(id: Int, whole: Boolean = false): Unit = asking.withLock {
        val had = shown.value[id] ?: return
        val since = if (had.messages.isEmpty() || whole) 0 else mark(had.messages)
        val answer = asked { site.get(if (since == 0) "conversations/$id/messages?tail=$FIRST&full_turns=$FULL" else "conversations/$id/messages?since=$since&full_turns=$FULL") }
        if (answer == null) return
        if (!answer.ok) { if (answer.status == 403 || answer.status == 404) lose(id); return }
        val rows = messagesOf(answer); val cut = answer.meta?.yes("truncated") == true
        if (since == 0) {
            // Older ones the phone has stay only when they reach the new page without a gap.
            val first = rows.firstOrNull()?.id ?: 0; val meets = had.messages.any { it.id == first }
            put(id) { it.copy(messages = joined(if (meets || !cut) it.messages.filter { m -> m.id < first || rows.any { r -> r.id == m.id } || m.id > (rows.lastOrNull()?.id ?: 0) } else emptyList(), rows), more = if (meets) it.more else cut, fresh = true, awaits = if (rows.lastOrNull()?.byPerson == true) it.awaits else 0) }
            settle(id, rows)
        } else { took(id, rows); if (cut) { val next = answer.meta?.number("next_since") ?: 0; if (next > since) scope.launch { catchUp(id) } } }
    }

    private fun took(id: Int, rows: List<AiMessage>) {
        val before = shown.value[id] ?: return; if (rows.isEmpty()) return
        val ran = before.answers
        put(id) { was -> val now = joined(was.messages, rows); was.copy(messages = now, fresh = true, awaits = if (rows.any { it.byAi && (it.id > was.asked || it.streams) }) 0 else was.awaits) }
        settle(id, rows)
        val now = shown.value[id] ?: return
        // The turn is over: what comes now, rest or work behind it, the row says.
        if (ran && !now.answers || rows.any { it.from == "system" }) scope.launch { about(id) }
        if (rows.any { it.stands == "waiting" }) scope.launch { ready(id) }
    }

    /** What the phone still held as unsent and the CRM has. */
    private fun its(m: AiMessage) = me().let { it == 0 || m.author == 0 || m.author == it }
    private fun settle(id: Int, rows: List<AiMessage>) {
        val mine = unsent.value.filter { it.chat == id && it.tried }; if (mine.isEmpty()) return
        val free = rows.filter { it.byPerson && its(it) && !it.more.yes("taken") }.toMutableList()
        for (one in mine) free.firstOrNull { it.id > one.after && it.md.trim() == one.text }?.let { free -= it; done(one) }
    }

    /** The chat's own row: its name, whether something works there, what the person may; what stands under it, and whether its colleague can answer. */
    private suspend fun about(id: Int) {
        // One chat asked for alone does not say whether it works: the list does. Only a chat no list has is asked for alone.
        suspend fun listed(chat: AiChat) = asked { site.get("${where(chat)}?limit=1&include=$id") }?.takeIf { it.ok }?.let(::chatsOf)?.firstOrNull { it.id == id }
        val had = shown.value[id]?.chat ?: return
        val now = (if (had.agent > 0) listed(had) else null) ?: run {
            val answer = asked { site.get("conversations/$id") } ?: return
            if (answer.status == 403 || answer.status == 404) return lose(id)
            val row = answer.read<AiChat>() ?: return
            (if (had.agent == 0) listed(row) else null) ?: row
        }
        put(id) { it.copy(chat = now.copy(projectName = now.projectName.ifEmpty { it.chat.projectName }), awaits = if (now.works && it.answers) 0 else it.awaits) }
        rows.update { l -> l.copy(chats = l.chats.map { if (it.id == id) now.copy(projectName = now.projectName.ifEmpty { it.projectName }) else it }) }
        if (now.below != null && now.below.total > 0) { val all = asked { site.get("conversations/$id/children") }?.read<Children>(); if (all != null) put(id) { it.copy(children = all.children) } }
        if (shown.value[id]?.let { it.notReady != null || it.messages.any { m -> m.stands == "waiting" } } == true) ready(id)
    }
    private fun where(chat: AiChat) = if (chat.alone || chat.project == 0) "conversations/without-project" else "projects/${chat.project}/conversations"

    suspend fun ready(id: Int) {
        val answer = asked { site.get("conversations/$id/not-ready") }?.takeIf { it.ok } ?: return
        val now = answer.read<NotReady>()?.takeIf { it.cause.isNotEmpty() }
        put(id) { it.copy(notReady = now, awaits = if (now != null) 0 else it.awaits) }
    }
    /** The person does not wait for a limit to end. */
    fun tryNow(id: Int) = act { site.post("conversations/$id/not-ready/try") }.then { ready(id); catchUp(id) }

    private suspend fun lose(id: Int) { put(id) { it.copy(gone = true, messages = emptyList()) }; folder.drop(file(id)); rows.update { l -> l.copy(chats = l.chats.filter { it.id != id }) } }

    private fun put(id: Int, by: (AiOpen) -> AiOpen) {
        shown.update { all -> all[id]?.let { all + (id to by(it)) } ?: all }
        val now = shown.value[id]?.takeIf { it.fresh && !it.gone } ?: return
        // A running answer is written down when it is over, not with each word.
        if (!now.answers) folder.save(file(id)) { val last = now.messages.takeLast(KEEP); AiKept(now.chat, last, now.more || last.size < now.messages.size) }
    }

    /** Older messages: the CRM gives the end of a chat, longer each time, and once that is not enough the whole of it. */
    suspend fun older(id: Int): Unit = asking.withLock {
        val had = shown.value[id]?.takeIf { it.more } ?: return
        val ask = if (had.messages.size < 150) 200 else if (had.messages.size < 480) MOST else 0
        if (ask > 0) {
            val answer = asked { site.get("conversations/$id/messages?tail=$ask&full_turns=$FULL") }?.takeIf { it.ok } ?: return
            put(id) { it.copy(messages = joined(messagesOf(answer), it.messages), more = answer.meta?.yes("truncated") == true) }
            return
        }
        val end = had.messages.first().id; var since = 0; val all = ArrayList<AiMessage>()
        while (true) {
            val answer = asked { site.get("conversations/$id/messages?since=$since&full_turns=$FULL") }?.takeIf { it.ok } ?: return
            all += messagesOf(answer).filter { it.id < end }; val next = answer.meta?.number("next_since") ?: 0
            if (answer.meta?.yes("truncated") != true || next <= since || next >= end) break
            since = next
        }
        put(id) { it.copy(messages = joined(all, it.messages), more = false) }
    }

    /** The person looks at it: nothing about it rings, and it is not new any more. */
    fun read(id: Int) {
        readIn(id); if (shown.value[id]?.let { it.answers || !it.fresh } == true) return
        val at = shown.value[id]?.let { it.messages.lastOrNull()?.changedAt.orEmpty().ifEmpty { it.chat.at } }.orEmpty()
        if (at.isEmpty() || (read.value[id].orEmpty()) >= at) return
        read.update { (it + (id to at)).entries.sortedByDescending { e -> e.value }.take(400).associate { e -> e.key to e.value } }; folder.save(READ) { read.value }
        scope.launch { asked { site.post("conversations/$id/seen") } }
    }
    suspend fun saw(id: Int): Boolean = asked { site.post("conversations/$id/seen") }?.ok == true

    /** A notice came: the end of the chat comes into the phone, so that a tap finds it there. */
    suspend fun bring(id: Int) {
        if (shown.value[id] != null) return catchUp(id)
        val row = (asked { site.get("conversations/$id") } ?: return).read<AiChat>() ?: return
        val answer = asked { site.get("conversations/$id/messages?tail=$KEEP&full_turns=$FULL") }?.takeIf { it.ok } ?: return
        folder.save(file(id)) { AiKept(row.copy(projectName = rows.value.chats.firstOrNull { it.id == id }?.projectName.orEmpty()), messagesOf(answer), answer.meta?.yes("truncated") == true) }
    }
    /** Something of the AI's stands there that the person has not looked at here. One never opened on this phone is not called new, as on the page. */
    fun isNew(chat: AiChat, read: Map<Int, String> = seenTo.value) = chat.theirs && !chat.works && read[chat.id]?.let { it < chat.at } == true

    /** What a tool was given and what it gave; null = it is not to be had. */
    suspend fun behind(id: Int, message: Int, step: String): Behind? {
        val it = asked { site.get("conversations/$id/messages/$message/block/$step") }?.takeIf { it.ok }?.data as? JsonObject ?: return null
        fun flat(e: JsonElement?): String = when (e) {
            null, JsonNull -> ""; is JsonPrimitive -> e.content
            is JsonArray -> e.joinToString("\n") { one -> (one as? JsonObject)?.text("text") ?: flat(one) }
            is JsonObject -> e.text("command").ifEmpty { e.entries.joinToString("\n") { (k, v) -> "$k: " + if (v is JsonPrimitive) v.content else v.toString() } }
        }
        val took = flat(it["input"]).trim(); val gave = flat(it["output"]).trim()
        return Behind(took.take(LOOK), gave.take(LOOK), it.yes("truncated") || took.length > LOOK || gave.length > LOOK)
    }

    // ── the list ───────────────────────────────────────────────────────────

    private fun chatsOf(answer: Answer): List<AiChat> = (answer.data as? JsonArray)?.mapNotNull { runCatching { lenient.decodeFromJsonElement<AiChat>(it) }.getOrNull()?.takeIf { c -> c.id > 0 } }.orEmpty()
    private fun page(answer: Answer) = AiList(chatsOf(answer), answer.meta?.let { runCatching { lenient.decodeFromJsonElement<AiMeta>(it) }.getOrNull() } ?: AiMeta())

    /** A page of the list. [q] and [filter] (`mine`, `shared`, `private`) are the CRM's own; [after] = the end of the page before. null = no answer. */
    suspend fun find(q: String = "", filter: String = "", after: String = "", known: List<Int> = emptyList(), /** 0 = of all projects and of none, [NONE] = of none. */ project: Int = 0): AiList? {
        val answer = asked { site.get((if (project == NONE) "conversations/without-project?limit=20" else "conversations?scope=all&limit=20" + if (project > 0) "&project_ids=$project" else "") + word("q", q.trim()) + word("filter", filter) + word("after", after) + word("known", known.take(150).joinToString(","))) }?.takeIf { it.ok } ?: return null
        return page(answer)
    }
    /** What was written in chats: at least two letters, as the CRM wants them. */
    suspend fun hits(q: String, project: Int = 0): List<AiHit>? = if (q.trim().length < 2 || project == NONE) emptyList() else asked { site.get("conversations/search?limit=20" + word("q", q.trim()) + if (project > 0) "&project_id=$project" else "") }?.read<List<AiHit>>()

    /** The first page anew; what was loaded further down stays under it. */
    suspend fun refresh() {
        val now = find(known = rows.value.chats.map { it.id }) ?: return
        rows.update { was -> over(was, now) }
        knows.value = true; keepList()
    }
    /** A first page read anew over what stands there. */
    fun over(was: AiList, now: AiList): AiList { val ids = now.chats.map { it.id }.toSet() + now.meta.absent; val rest = if (now.meta.next.isEmpty()) emptyList() else was.chats.filter { it.id !in ids }; return AiList(now.chats + rest, now.meta.copy(next = if (rest.isEmpty()) now.meta.next else was.meta.next, absent = emptyList())) }

    private var held: Pair<String, AiList>? = null
    /** The list of a project, a filter or a search as it stood when it was left; null = it was another one. */
    fun kept(of: String): AiList? = held?.takeIf { it.first == of }?.second
    fun keep(of: String, list: AiList?) { if (list != null) held = of to list }

    private val chosen = MutableStateFlow(folder.load<AiScope>(SCOPE) ?: AiScope())
    /** Which chats the list shows, on this phone. */
    val shows: StateFlow<AiScope> = chosen
    fun choose(what: AiScope) { chosen.value = what; folder.save(SCOPE) { what } }

    private val stand = MutableStateFlow<Map<Int, Child>>(emptyMap())
    /** How the chats below others stand, by their number, as the CRM says; what is not asked yet is not here. */
    val below: StateFlow<Map<Int, Child>> = stand
    private val signs = HashMap<Int, String>()
    /** Asks for them, once for each chat above, and again when something below it moved or the CRM called one working whose row does not. */
    suspend fun standings(all: List<AiChat>) {
        val ids = all.map { it.id }.toSet()
        for ((parent, kids) in all.filter { it.parent in ids && it.kind != "fork" }.groupBy { it.parent }) {
            val sign = kids.joinToString("|") { "${it.id}:${it.at}:${it.works}:${it.reports}:${it.below?.working ?: 0}" }
            if (signs[parent] == sign && kids.none { !it.works && stand.value[it.id]?.state == "working" }) continue
            val got = asked { site.get("conversations/$parent/children") } ?: return
            if (got.ok) { got.read<Children>()?.children?.let { new -> stand.update { was -> was + new.associateBy { it.id } } } } else if (got.status != 403 && got.status != 404) continue
            signs[parent] = sign
        }
    }

    suspend fun more() {
        val next = rows.value.meta.next.ifEmpty { return }; val page = find(after = next) ?: return
        rows.update { was -> val ids = was.chats.map { it.id }.toSet(); AiList(was.chats + page.chats.filter { it.id !in ids }, page.meta) }
    }
    private fun keepList() = folder.save(LIST) { rows.value.let { l -> if (l.chats.size <= 60) l else l.copy(chats = l.chats.take(40), meta = l.meta.copy(next = "")) } }

    /** For the line at the foot of the rooms. */
    suspend fun look() { asked { site.get("rooms/pulse?ai=1") }?.meta?.inside("ai")?.let { ai -> runCatching { lenient.decodeFromJsonElement<AiFoot>(ai) }.getOrNull()?.let { short.value = it } } }

    // ── a new chat ─────────────────────────────────────────────────────────

    /** With whom, in a project or in none (0). null = no answer, empty = nobody. */
    suspend fun colleagues(project: Int): List<Colleague>? = asked { site.get(if (project > 0) "projects/$project/available-workers" else "conversations/without-project/workers") }?.let { if (it.ok) it.read<List<Colleague>>()?.filter { c -> c.agent > 0 && c.name.isNotEmpty() } else if (it.status in 400..499) emptyList() else null }

    /** The number of the new chat; null = refused, and said. */
    suspend fun begin(project: Int, with: Colleague, title: String): Int? {
        val answer = done { site.post(if (project > 0) "projects/$project/conversations" else "conversations/without-project", buildJsonObject {
            put("agent_user_id", with.agent); if (with.slug.isNotEmpty()) put("speaking_worker_slug", with.slug); if (title.isNotBlank()) put("title", title.trim()); if (project > 0) put("visibility", "private")
        }) } ?: return null
        val chat = answer.read<AiChat>()?.takeIf { it.id > 0 } ?: return null
        rows.update { it.copy(chats = listOf(chat) + it.chats.filter { c -> c.id != chat.id }) }
        return chat.id
    }

    // ── what the person does ───────────────────────────────────────────────

    @OptIn(ExperimentalUuidApi::class)
    fun send(id: Int, text: String, files: List<Attached> = emptyList()): String? {
        if (text.isBlank() && files.isEmpty()) return null
        val key = Uuid.random().toString()
        change { it + AiUnsent(key, id, text.trim(), Clock.System.now().toString(), files) }; wake()
        return key
    }
    fun again(key: String) { change { l -> l.map { if (it.key == key) it.copy(refused = "") else it } }; wake() }
    fun drop(key: String) { unsent.value.firstOrNull { it.key == key }?.let(::done); wake() }
    val goes get() = unsent.value.distinctBy { it.chat }.any { it.refused.isEmpty() }
    fun wake() { knock.trySend(Unit) }

    fun stop(id: Int) = act { site.post("conversations/$id/abort") }.then { put(id) { it.copy(awaits = 0) }; catchUp(id); about(id) }
    /** From a notice. */
    suspend fun stopped(id: Int): Boolean = asked { site.post("conversations/$id/abort") }?.ok == true

    fun approve(id: Int) = act { site.post("conversations/$id/approve-plan") }.then { put(id) { it.copy(awaits = Clock.System.now().toEpochMilliseconds(), asked = it.messages.lastOrNull()?.id ?: 0) }; about(id) }

    /** A message the AI has not read goes: one that waits, or one that a Stop came before. */
    fun withdraw(id: Int, message: Int, then: () -> Unit = {}) = act { site.delete("conversations/$id/messages/$message") }.then { put(id) { it.copy(messages = it.messages.filter { m -> m.id != message }) }; then() }

    private class Act(val scope: CoroutineScope, val job: suspend () -> Boolean) { fun then(does: suspend () -> Unit) { scope.launch { if (job()) does() } } }
    private fun act(call: suspend () -> Answer) = Act(scope) { done(call) != null }

    private suspend fun done(call: suspend () -> Answer): Answer? {
        val answer = try { call() } catch (e: CancellationException) { throw e } catch (_: Exception) { no.emit(""); return null }
        if (!answer.ok) { no.emit(answer.message); return null }
        return answer
    }

    // ── on its way ─────────────────────────────────────────────────────────

    private fun change(by: (List<AiUnsent>) -> List<AiUnsent>) { unsent.update(by); folder.save(UNSENT) { unsent.value } }
    private fun done(one: AiUnsent) { change { l -> l.filter { it.key != one.key } }; one.files.forEach(::erase) }

    /** Of each chat the oldest one goes; a refused one holds back those after it. */
    private suspend fun run() {
        var pause = FIRST_PAUSE
        while (true) {
            val heads = unsent.value.distinctBy { it.chat }.filter { it.refused.isEmpty() }
            if (heads.isEmpty()) { knock.receive(); pause = FIRST_PAUSE; continue }
            var moved = false; for (next in heads) if (went(next)) moved = true
            if (moved) { pause = FIRST_PAUSE; continue }
            if (!eyes.value) { knock.receive(); pause = FIRST_PAUSE; continue }
            withTimeoutOrNull(pause) { knock.receive() }; pause = (pause * 2).coerceAtMost(LAST_PAUSE)
        }
    }

    /** true = it moved: there, or refused. */
    private suspend fun went(first: AiUnsent): Boolean {
        var it = first; val id = it.chat
        fun keep(now: AiUnsent) { it = now; change { l -> l.map { one -> if (one.key == now.key) now else one } } }
        fun no(why: String): Boolean { keep(it.copy(refused = why)); return true }
        val open = shown.value[id]?.chat?.takeIf { c -> c.agent > 0 } ?: rows.value.chats.firstOrNull { c -> c.id == id }
        val chat = open ?: (call { site.get("conversations/$id") } ?: return false).let { a -> a.read<AiChat>() ?: return if (waits(a)) false else no(a.message.ifEmpty { a.code }) }
        // Sent, and the answer was lost: is it there? The CRM knows no key of ours for these messages.
        if (it.tried) {
            val answer = call { site.get("conversations/$id/messages?since=${it.after}") }?.takeIf { a -> a.ok } ?: return false
            if (messagesOf(answer).any { m -> m.byPerson && its(m) && m.md.trim() == it.text }) { done(it); took(id, messagesOf(answer)); return true }
            keep(it.copy(tried = false))
        }
        for (f in it.files.filter { f -> f.id == 0 && SystemFileSystem.exists(Path(f.path)) }) {
            val answer = call { site.upload(if (chat.alone || chat.project == 0) "conversations/$id/files" else "projects/${chat.project}/attachments", Path(f.path), f.name, f.mime) } ?: return false
            val stored = (answer.data as? JsonObject)?.number("id") ?: 0
            if (!answer.ok || stored == 0) return if (waits(answer) && !(answer.code.isEmpty() && answer.status in 400..499 && answer.status !in setOf(401, 408, 429))) false else no(f.name + ": " + answer.message.ifEmpty { "HTTP ${answer.status}" })
            keep(it.copy(files = it.files.map { one -> if (one.path == f.path) one.copy(id = stored) else one }))
        }
        val ids = it.files.map { f -> f.id }.filter { n -> n > 0 }; if (it.text.isEmpty() && ids.isEmpty()) return no("")
        val after = shown.value[id]?.messages?.lastOrNull()?.id ?: (call { site.get("conversations/$id/messages?tail=1") }?.takeIf { a -> a.ok } ?: return false).let(::messagesOf).lastOrNull()?.id ?: 0
        // Written down before it goes: the process may end while it is on its way.
        keep(it.copy(tried = true, after = after))
        val answer = call { site.post("conversations/$id/messages", buildJsonObject { put("content", it.text); if (ids.isNotEmpty()) put("attachment_ids", JsonArray(ids.map(::JsonPrimitive))) }) } ?: return false
        val row = (answer.data as? JsonObject)?.let(::messageOf)
        if (answer.ok) {
            if (row != null) { put(id) { o -> if (row.stands == "waiting" || o.answers) o else o.copy(awaits = Clock.System.now().toEpochMilliseconds(), asked = row.id) }; took(id, listOf(row)) }
            done(it); rows.update { l -> l.copy(chats = l.chats.map { c -> if (c.id == id) c.copy(movedAt = row?.at ?: c.movedAt, preview = it.text, theirs = false) else c }) }
            return true
        }
        // It said no: nothing was written down there.
        keep(it.copy(tried = answer.status >= 500 && answer.code.isEmpty()))
        return if (waits(answer)) false else no(answer.message.ifEmpty { answer.code })
    }

    private suspend fun call(does: suspend () -> Answer): Answer? = try { does() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    /** Too fast, signed out, the AI's service about to start anew, a fault, or a page of something between us: not a word about this message. */
    private fun waits(a: Answer) = a.status == 429 || a.status == 401 || a.status >= 500 || a.code.isEmpty()

    /** null = no answer. */
    private suspend fun asked(does: suspend () -> Answer): Answer? {
        val answer = call(does); far.value = answer == null || answer.status >= 500 && answer.status != 501
        return answer
    }

    /** Written in a notice. true = it is there, or goes by itself once the phone is online ([later]). */
    suspend fun answer(id: Int, text: String, later: () -> Unit): Boolean {
        val key = send(id, text) ?: return false
        withTimeoutOrNull(7_000) { unsent.first { l -> l.none { it.key == key && it.refused.isEmpty() } } }
        val left = unsent.value.firstOrNull { it.key == key } ?: return true
        // Behind one that was refused it waits for the person.
        if (left.refused.isNotEmpty() || site.signedOut.value || unsent.value.first { it.chat == id }.refused.isNotEmpty()) return false
        later(); return true
    }

    private fun word(name: String, value: String) = if (value.isEmpty()) "" else "&$name=" + percent(value)
    private fun file(id: Int) = "ai-$id.json"

    private companion object {
        const val LIST = "ai.json"; const val READ = "ai-read.json"; const val UNSENT = "ai-unsent.json"
        const val SCOPE = "ai-scope.json"
        const val FIRST = 60; const val MOST = 500; const val KEEP = 40; const val FULL = 3; const val ROW = 6 * 1024 * 1024; const val LOOK = 6_000
        const val STEP = 2_000L; const val REST = 10_000L; const val SHORT = 6_000L; const val SAFE = 30_000L; const val FIRST_PAUSE = 2_000L; const val LAST_PAUSE = 60_000L
    }
}
