package im.savy.app.rooms

import im.savy.app.net.Site
import im.savy.app.net.lenient
import im.savy.app.store.Folder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job as Work
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.random.Random
import kotlin.time.Clock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * Team Chat of one company: first what the phone has, the CRM behind it. While the app is seen one stream says "room 12 changed" and the
 * rest is asked by one's own right; without the stream the list is asked once a minute, as the page does.
 */
class TeamChat(private val site: Site, private val folder: Folder, private val scope: CoroutineScope, private val standing: () -> Set<Pair<Int, Int>> = { emptySet() }, private val heard: (List<Room>, Set<Pair<Int, Int>>) -> Unit = { _, _ -> }, private val readIn: (Int, Int) -> Unit = { _, _ -> }) {
    private val rooms = MutableStateFlow(folder.load<RoomList>(LIST) ?: RoomList())
    val list: StateFlow<RoomList> = rooms
    private val knows = MutableStateFlow(rooms.value.rooms.isNotEmpty())
    /** Is there a list at all, the phone's or the CRM's? false = nothing to say yet. */
    val known: StateFlow<Boolean> = knows
    private val far = MutableStateFlow(false)
    /** The CRM did not answer the last time it was asked. */
    val offline: StateFlow<Boolean> = far

    private val shown = MutableStateFlow<Map<Pair<Int, Int>, Column>>(emptyMap())
    /** The columns that are open now: a room (root 0) and perhaps a thread over it. */
    val columns: StateFlow<Map<Pair<Int, Int>, Column>> = shown

    val queue = Queue(site, folder)
    val acts = Acts(site, scope, this)
    private val busy = Mutex()
    private var live: Work? = null
    private var bell = false
    /** What the screen shows, and under it. */
    @kotlin.concurrent.Volatile private var wanted = emptySet<Pair<Int, Int>>()

    init { scope.launch { queue.run { message -> took(message.room, listOf(message), emptyMap()) } } }

    // ── seen or not ────────────────────────────────────────────────────────

    /** The app is before somebody's eyes, or is not: then there is no stream and nothing is asked. */
    fun seen(on: Boolean) {
        live?.cancel(); live = null; bell = false
        queue.seen(on)
        if (!on) return
        live = scope.launch {
            launch {
                refresh()
                // Beside the stream once a minute; without one as often as the page does. What cannot be reached is asked less often.
                var pause = QUICK; var slept = 0L
                while (isActive && !site.signedOut.value) {
                    delay(QUICK); slept += QUICK
                    if (slept < (if (far.value) pause else if (bell) MINUTE else QUICK)) continue
                    slept = 0; pulse(); pause = if (far.value) (pause * 2).coerceAtMost(MINUTE) else QUICK
                }
            }
            launch { hear() }
        }
    }

    /** The list, and what the open columns missed. */
    suspend fun refresh() {
        // What came while the CRM was answering is not in its answer.
        val stood = standing()
        val answer = asked { site.get("rooms?last=1") }?.read<RoomList>() ?: return
        rooms.update { was ->
            // A room that went from the list and still holds words of ours: they are not lost out of sight.
            val held = queue.waiting.value.map { it.room }.toSet() - answer.rooms.map { it.id }.toSet()
            answer.copy(rooms = answer.rooms + was.rooms.filter { it.id in held }.map { it.copy(archived = true, unread = false, calls = 0, can = RoomCan(), last = null) }, people = was.people + answer.people)
        }
        knows.value = true
        folder.save(LIST) { rooms.value }
        heard(rooms.value.rooms, stood)
        for ((at, column) in shown.value) {
            val room = answer.rooms.firstOrNull { it.id == at.first }
            if (at.second == 0 && (room == null || room.seq > column.seq || !column.fresh)) follow(at.first)
        }
    }

    private suspend fun hear() {
        var lost = 0
        while (!site.signedOut.value) {
            var worked = false
            try {
                val answer = site.get("rooms/bell")
                if (answer.status == 501) return
                val ticket = answer.read<Ticket>()
                if (ticket != null && ticket.url.isNotEmpty()) site.listen(ticket.url + "?ticket=" + ticket.ticket) { event, data ->
                    when (event) {
                        // What came before was not heard.
                        "open" -> { bell = true; scope.launch { refresh() } }
                        "ping" -> worked = true
                        "room" -> { worked = true; lenient.decodeFromString(Rung.serializer(), data).let { rang(it.room, it.seq) } }
                    }
                }
            } catch (e: CancellationException) { throw e } catch (_: Exception) { }
            bell = false
            lost = if (worked) 0 else lost + 1
            delay((2_000L shl lost.coerceAtMost(7)).coerceAtMost(300_000) / 2 + Random.nextLong(1_000))
        }
    }

    @kotlinx.serialization.Serializable private data class Rung(val room: Int = 0, val seq: Long = 0)

    private fun rang(room: Int, seq: Long) {
        scope.launch { if (shown.value.any { (at, column) -> at.first == room && column.seq < seq }) follow(room); pulse() }
    }

    private suspend fun pulse() {
        val stood = standing()
        val now = asked { site.get("rooms/pulse?last=1") }?.read<List<Pulse>>()?.associateBy { it.id } ?: return
        // A room the phone does not know, or one that is gone: the whole list.
        if (now.keys != rooms.value.rooms.filter { !it.archived }.map { it.id }.toSet()) return refresh()
        rooms.update { was -> was.copy(rooms = was.rooms.map { r -> now[r.id]?.let { r.copy(seq = it.seq, unread = it.unread, calls = it.calls, lastAt = it.lastAt, last = it.last) } ?: r }) }
        folder.save(LIST) { rooms.value }
        heard(rooms.value.rooms, stood)
        for (room in shown.value.keys.map { it.first }.toSet()) if (shown.value.any { (at, column) -> at.first == room && (!column.fresh || (now[room]?.seq ?: 0) > column.seq) }) follow(room)
    }

    // ── a column ───────────────────────────────────────────────────────────

    /** What is on the screen, and under it: these columns are open and no other. */
    fun show(places: Set<Pair<Int, Int>>) {
        wanted = places
        shown.update { it.filterKeys { at -> at in places } }
        places.sortedBy { it.second }.forEach { (room, root) -> open(room, root) }
    }

    /** What lies on top of the screen; null = no column. */
    val top: Pair<Int, Int>? get() = wanted.lastOrNull()

    /** Opens a room, or a thread: at once with what the phone has, then with what the CRM says. */
    fun open(room: Int, root: Int = 0) {
        if (shown.value[room to root] != null) return
        val kept = folder.load<Kept>(file(room, root))
        // Of a thread never opened here the room still knows the first message.
        val first = if (kept == null && root > 0) shown.value[room to 0]?.messages.orEmpty().filter { it.id == root } else emptyList()
        shown.update { it + ((room to root) to Column(room, root, kept?.messages ?: first, kept?.moreBefore ?: false, kept?.readTo ?: 0, kept?.seq ?: 0)) }
        scope.launch { follow(room) }
    }

    /** A notice came: what it is about is brought into the phone's files, so that a tap finds it there. Nothing is marked as read. */
    suspend fun bring(room: Int, root: Int) {
        val at = room to root; val was = shown.value[at] != null
        if (!was) { val kept = folder.load<Kept>(file(room, root)); shown.update { if (it[at] != null) it else it + (at to Column(room, root, kept?.messages.orEmpty(), kept?.moreBefore ?: false, kept?.readTo ?: 0, kept?.seq ?: 0)) } }
        try { follow(room); pulse() } finally { if (!was && at !in wanted) shown.update { it - at } }
    }

    /** What is new in a room and its open thread since the phone last knew. */
    private suspend fun follow(room: Int) = busy.withLock {
        for ((at, column) in shown.value.filterKeys { it.first == room }) {
            // Too far behind, or never seen: the newest page anew. Else only what changed.
            val changes = if (column.seq > 0) asked { site.get("rooms/$room/changes?md=1&seq=${column.seq}") }?.read<Changes>() else null
            if (column.seq > 0 && changes == null) return@withLock
            if (changes != null && !changes.reload) { took(room, changes.messages, changes.people, at, changes.seq); continue }
            if (at.second == 0) {
                val page = asked { site.get("rooms/$room/messages?md=1&limit=$PAGE") }?.read<Page>() ?: return@withLock
                put(at) { it.copy(messages = newer(page.messages, it, page.seq), moreBefore = page.moreBefore, readTo = maxOf(it.readTo, page.readTo), seq = page.seq, fresh = true) }
                names(page.people)
            } else {
                val page = asked { site.get("rooms/$room/threads/${at.second}?md=1") }?.read<ThreadPage>() ?: return@withLock
                put(at) { it.copy(messages = newer(listOf(page.root) + page.replies, it, page.seq), moreBefore = page.moreBefore, readTo = maxOf(it.readTo, page.readTo), seq = page.seq, fresh = true) }
                names(page.people)
            }
        }
    }

    /** A page may be older than what came meanwhile: a message just sent stays. */
    private fun newer(page: List<Message>, was: Column, seq: Long) = merged(page, was.messages.filter { it.seq > seq && it.id > (page.lastOrNull()?.id ?: 0) })

    /** The page before the oldest one here. */
    suspend fun older(room: Int, root: Int = 0): Unit = busy.withLock {
        val column = shown.value[room to root] ?: return
        val before = column.messages.firstOrNull { it.id != root }?.id ?: return
        if (!column.moreBefore) return
        if (root == 0) {
            val page = asked { site.get("rooms/$room/messages?md=1&limit=$PAGE&before=$before") }?.read<Page>() ?: return
            put(room to root) { it.copy(messages = merged(it.messages, page.messages), moreBefore = page.moreBefore) }; names(page.people)
        } else {
            val page = asked { site.get("rooms/$room/threads/$root?md=1&before=$before") }?.read<ThreadPage>() ?: return
            put(room to root) { it.copy(messages = merged(it.messages, page.replies), moreBefore = page.moreBefore) }; names(page.people)
        }
    }

    /** Messages the CRM told of: each goes into every open column it stands in. */
    private fun took(room: Int, messages: List<Message>, people: Map<Int, Person>, only: Pair<Int, Int>? = null, seq: Long = 0) {
        names(people)
        for (at in shown.value.keys.filter { it.first == room && (only == null || it == only) }) {
            val mine = messages.filter { if (at.second == 0) it.inColumn else it.root == at.second || it.id == at.second }
            put(at) { it.copy(messages = merged(it.messages, mine.filter { m ->
                // An old message that changed stands before what is loaded: taken in, it would hide the gap between them.
                !it.moreBefore || m.id == at.second || it.messages.any { known -> known.id == m.id } || m.id > (it.messages.firstOrNull { first -> first.id != at.second }?.id ?: 0)
            }), seq = maxOf(it.seq, seq), fresh = it.fresh || seq > 0) }
        }
    }

    /** What is known of a message before the CRM says it anew, wherever it stands. */
    internal fun change(room: Int, message: Int, by: (Message) -> Message) {
        for ((at, column) in shown.value) if (at.first == room && column.messages.any { it.id == message }) put(at) { it.copy(messages = it.messages.map { m -> if (m.id == message) by(m) else m }) }
    }

    private fun put(at: Pair<Int, Int>, by: (Column) -> Column) {
        shown.update { all -> all[at]?.let { all + (at to by(it)) } ?: all }
        // Closed meanwhile, it is kept as it was last.
        val last = shown.value[at]?.takeIf { it.seq > 0 } ?: return
        folder.save(file(at.first, at.second)) { kept(at, shown.value[at] ?: last) }
    }

    private fun kept(at: Pair<Int, Int>, now: Column): Kept {
        val last = now.messages.takeLast(PAGE)
        return Kept(if (at.second > 0) now.messages.filter { it.id == at.second } + last.filter { it.id != at.second } else last, now.moreBefore || last.size < now.messages.size, now.readTo, now.seq)
    }

    private fun names(people: Map<Int, Person>) { if (people.isNotEmpty()) rooms.update { it.copy(people = it.people + people) } }

    // ── what the person does ───────────────────────────────────────────────

    @OptIn(ExperimentalUuidApi::class)
    fun send(room: Int, root: Int, text: String, files: List<Attached> = emptyList()): String? {
        if (text.isBlank() && files.isEmpty()) return null
        val key = Uuid.random().toString()
        queue.add(Unsent(key, room, root, text.trim(), Clock.System.now().toString(), files = files))
        return key
    }

    /** The person has seen the column up to a message. Told once for each new end; the mark only grows. */
    fun read(room: Int, root: Int, to: Int) {
        val column = shown.value[room to root] ?: return
        // Read elsewhere perhaps: before the person's eyes no notice of it stands.
        readIn(room, root)
        if (to <= column.readTo) return
        put(room to root) { it.copy(readTo = to) }
        scope.launch {
            val mark = asked { site.post(if (root == 0) "rooms/$room/read" else "rooms/$room/threads/$root/read", buildJsonObject { put("to", to) }) }?.read<Marked>()
            // Not told: the next message, or the next opening, tells it.
            if (mark == null) { put(room to root) { it.copy(readTo = column.readTo) }; return@launch }
            if (root == 0) rooms.update { was -> was.copy(rooms = was.rooms.map { if (it.id == room) it.copy(unread = mark.unread, calls = mark.calls) else it }) }
        }
    }

    /** "Mark as read" in a notice, whatever is open. */
    suspend fun marked(room: Int, root: Int, to: Int): Boolean {
        if (asked { site.post(if (root == 0) "rooms/$room/read" else "rooms/$room/threads/$root/read", buildJsonObject { put("to", to) }) } == null) return false
        pulse(); return true
    }

    /** null = no answer, or a refusal; whether the CRM is there is kept in [offline]. */
    private suspend fun asked(call: suspend () -> im.savy.app.net.Answer): im.savy.app.net.Answer? {
        val answer = try { call() } catch (e: CancellationException) { throw e } catch (_: Exception) { far.value = true; return null }
        far.value = answer.status >= 500
        return answer.takeIf { it.ok }
    }

    private fun file(room: Int, root: Int) = if (root == 0) "room-$room.json" else "thread-$root.json"

    private companion object { const val LIST = "rooms.json"; const val PAGE = 50; const val MINUTE = 60_000L; const val QUICK = 4_000L }
}
