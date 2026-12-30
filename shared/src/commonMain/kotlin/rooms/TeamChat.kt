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
    val doors = Doors(site, folder, this)
    private val busy = Mutex()
    private var live: Work? = null
    /** The one stream stands: it says of every room that something changed there. */
    var bell = false; private set
    /** Whoever else lives by that stream: told of a room, 0 = it came up; and of the app being seen or not. */
    internal var rung: (Int) -> Unit = {}; internal var looked: (Boolean) -> Unit = {}
    /** What the screen shows, and under it. */
    @kotlin.concurrent.Volatile private var wanted = emptySet<Pair<Int, Int>>()

    private val told = MutableStateFlow<Map<Int, List<String>>>(emptyMap())
    /** What only the writer of a message is told about it, while the app is open. */
    val notes: StateFlow<Map<Int, List<String>>> = told
    private val beside = MutableStateFlow<Map<Int, Room>>(emptyMap())
    /** Rooms that are open and not in the list: an open one one only reads, an archived one. */
    val guests: StateFlow<Map<Int, Room>> = beside

    init { scope.launch { queue.run { message, notes -> noted(message.id, notes); took(message.room, listOf(message), emptyMap()); if (rooms.value.rooms.none { it.id == message.room }) scope.launch { refresh() } } } }

    internal fun noted(message: Int, notes: List<String>) { told.update { if (notes.isEmpty()) it - message else it + (message to notes) } }

    /** Something that goes on when its page is left. */
    fun scoped(does: suspend () -> Unit) { scope.launch { does() } }

    fun room(id: Int): Room? = rooms.value.rooms.firstOrNull { it.id == id } ?: beside.value[id]

    /** A room as the CRM says it now. [mine] = it belongs into the list from now on. */
    internal fun put(room: Room, people: Map<Int, Person> = emptyMap(), mine: Boolean = false) {
        names(people)
        // What only some answers say stays as it was known.
        fun over(was: Room) = if (room.seq < was.seq) was else room.copy(last = room.last ?: was.last, colleagues = room.colleagues?.let { a -> val had = was.colleagues; if (a.listens == null && had?.listens != null) a.copy(listens = had.listens, silent = had.silent) else a })
        if (rooms.value.rooms.any { it.id == room.id }) { rooms.update { was -> was.copy(rooms = was.rooms.map { if (it.id == room.id) over(it) else it }) }; folder.save(LIST) { rooms.value } }
        else if (mine) { rooms.update { it.copy(rooms = it.rooms + room) }; folder.save(LIST) { rooms.value } }
        else beside.update { it + (room.id to (it[room.id]?.let(::over) ?: room)) }
    }
    internal fun change(room: Int, by: (Room) -> Room) = rooms.update { was -> was.copy(rooms = was.rooms.map { if (it.id == room) by(it) else it }) }
    internal fun gone(room: Int) { rooms.update { was -> was.copy(rooms = was.rooms.filter { it.id != room }) }; folder.save(LIST) { rooms.value } }

    // ── seen or not ────────────────────────────────────────────────────────

    /** The app is before somebody's eyes, or is not: then there is no stream and nothing is asked. */
    fun seen(on: Boolean) {
        live?.cancel(); live = null; bell = false; looked(on)
        queue.seen(on); if (!on) acts.left()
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
                        "open" -> { bell = true; rung(0); scope.launch { refresh() } }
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
        rung(room)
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
        wanted = places; held = held.filterTo(HashSet()) { it in places }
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
        shown.update { it + ((room to root) to Column(room, root, kept?.messages ?: first, kept?.moreBefore ?: false, kept?.readTo ?: 0, kept?.since ?: 0)) }
        scope.launch { follow(room) }
    }

    /** A notice came: what it is about is brought into the phone's files, so that a tap finds it there. Nothing is marked as read. */
    suspend fun bring(room: Int, root: Int) {
        val at = room to root; val was = shown.value[at] != null
        if (!was) { val kept = folder.load<Kept>(file(room, root)); shown.update { if (it[at] != null) it else it + (at to Column(room, root, kept?.messages.orEmpty(), kept?.moreBefore ?: false, kept?.readTo ?: 0, kept?.since ?: 0)) } }
        try { follow(room); pulse() } finally { if (!was && at !in wanted) shown.update { it - at } }
    }

    /** What is new in a room and its open thread since the phone last knew. */
    internal suspend fun follow(room: Int) = busy.withLock {
        for ((at, column) in shown.value.filterKeys { it.first == room }) {
            // Too far behind, or never seen: the newest page anew. Else only what changed.
            val changes = if (column.seq > 0) asked { site.get("rooms/$room/changes?md=1&seq=${column.seq}") }?.read<Changes>() else null
            if (column.seq > 0 && changes == null) return@withLock
            changes?.room?.let { put(it) }
            if (changes != null && !changes.reload) { took(room, changes.messages, changes.people, at, changes.seq); continue }
            if (at.second == 0) {
                val page = asked { site.get("rooms/$room/messages?md=1&limit=$PAGE") }?.read<Page>() ?: return@withLock
                put(at) { it.copy(messages = newer(page.messages, it, page.seq), moreBefore = page.moreBefore, readTo = maxOf(it.readTo, page.readTo), seq = page.seq, fresh = true, moreAfter = false) }
                names(page.people)
                if (room(room) == null) asked { site.get("rooms/$room") }?.read<Room>()?.let { put(it) }
            } else {
                val page = asked { site.get("rooms/$room/threads/${at.second}?md=1") }?.read<ThreadPage>() ?: return@withLock
                put(at) { it.copy(messages = newer(listOf(page.root) + page.replies, it, page.seq), moreBefore = page.moreBefore, readTo = maxOf(it.readTo, page.readTo), seq = page.seq, fresh = true, muted = page.muted, memory = page.memory) }
                names(page.people)
            }
        }
    }

    /** A page may be older than what came meanwhile: a message just sent stays. */
    private fun newer(page: List<Message>, was: Column, seq: Long) = merged(page, was.messages.filter { it.seq > seq && it.id > (page.lastOrNull()?.id ?: 0) })

    /** Brings a message into the open column. In a room the page around it takes the place of what stood there. 0 = it is there, more = it stands in this thread only, -1 = it is not to be had. */
    suspend fun reach(room: Int, root: Int, message: Int): Int {
        val at = room to root
        if (shown.value[at]?.messages.orEmpty().any { it.id == message }) return 0
        if (root > 0) {
            repeat(40) {
                val had = shown.value[at] ?: return -1
                if (!had.moreBefore || (had.messages.firstOrNull { it.id != root }?.id ?: 0) < message) return -1
                older(room, root); val now = shown.value[at] ?: return -1
                if (now.messages.any { it.id == message }) return 0
                if (now.messages.size == had.messages.size) return -1
            }
            return -1
        }
        return busy.withLock {
            val page = asked { site.get("rooms/$room/messages?md=1&limit=$PAGE&around=$message") }?.read<Page>() ?: return@withLock -1
            if (page.root > 0) return@withLock page.root
            if (page.messages.none { it.id == message }) return@withLock -1
            put(at) { it.copy(messages = page.messages, moreBefore = page.moreBefore, moreAfter = page.moreAfter, readTo = maxOf(it.readTo, page.readTo), seq = page.seq, fresh = true) }
            names(page.people); 0
        }
    }

    /** The page after the newest one here, for whoever was led to an older message. */
    suspend fun newer(room: Int): Unit = busy.withLock {
        val column = shown.value[room to 0]?.takeIf { it.moreAfter } ?: return; val after = column.messages.lastOrNull()?.id ?: return
        val page = asked { site.get("rooms/$room/messages?md=1&limit=$PAGE&after=$after") }?.read<Page>() ?: return
        put(room to 0) { it.copy(messages = merged(it.messages, page.messages), moreAfter = page.moreAfter) }; names(page.people)
    }

    /** Back at the newest message. */
    suspend fun toEnd(room: Int): Unit = busy.withLock {
        if (shown.value[room to 0]?.moreAfter != true) return
        val page = asked { site.get("rooms/$room/messages?md=1&limit=$PAGE") }?.read<Page>() ?: return
        put(room to 0) { it.copy(messages = page.messages, moreBefore = page.moreBefore, moreAfter = false, seq = page.seq) }; names(page.people)
    }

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
    internal fun took(room: Int, messages: List<Message>, people: Map<Int, Person>, only: Pair<Int, Int>? = null, seq: Long = 0) {
        names(people)
        for (at in shown.value.keys.filter { it.first == room && (only == null || it == only) }) {
            val mine = messages.filter { if (at.second == 0) it.inColumn else it.root == at.second || it.id == at.second }
            put(at) { it.copy(messages = merged(it.messages, mine.filter { m ->
                // An old message that changed stands before what is loaded: taken in, it would hide the gap between them.
                (!it.moreBefore || m.id == at.second || it.messages.any { known -> known.id == m.id } || m.id > (it.messages.firstOrNull { first -> first.id != at.second }?.id ?: 0)) &&
                    (!it.moreAfter || it.messages.any { known -> known.id == m.id } || m.id < (it.messages.lastOrNull()?.id ?: 0))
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
        val last = shown.value[at]?.takeIf { it.seq > 0 && !it.moreAfter } ?: return
        folder.save(file(at.first, at.second)) { kept(at, shown.value[at]?.takeIf { !it.moreAfter } ?: last) }
    }

    private fun kept(at: Pair<Int, Int>, now: Column): Kept {
        val last = now.messages.takeLast(PAGE)
        return Kept(if (at.second > 0) now.messages.filter { it.id == at.second } + last.filter { it.id != at.second } else last, now.moreBefore || last.size < now.messages.size, now.readTo, now.seq, Kept.FIELDS)
    }

    internal fun names(people: Map<Int, Person>) { if (people.isNotEmpty()) rooms.update { it.copy(people = it.people + people) } }

    /** Answers with what it was. */
    internal fun muted(room: Int, root: Int, on: Boolean): Boolean { val was = shown.value[room to root]?.muted == true; put(room to root) { it.copy(muted = on) }; return was }
    internal fun forgot(room: Int, root: Int) = put(room to root) { it.copy(memory = null) }

    // ── what the person does ───────────────────────────────────────────────

    @OptIn(ExperimentalUuidApi::class)
    fun send(room: Int, root: Int, text: String, files: List<Attached> = emptyList(), also: Boolean = false): String? {
        if (text.isBlank() && files.isEmpty()) return null
        val key = Uuid.random().toString()
        queue.add(Unsent(key, room, root, text.trim(), Clock.System.now().toString(), files = files, also = also && root > 0))
        return key
    }

    /** The person has seen the column up to a message. Told once for each new end; the mark only grows. */
    fun read(room: Int, root: Int, to: Int) {
        val column = shown.value[room to root] ?: return
        // Read elsewhere perhaps: before the person's eyes no notice of it stands.
        readIn(room, root)
        if (to <= column.readTo || room to root in held) return
        put(room to root) { it.copy(readTo = to) }
        scope.launch {
            val mark = asked { site.post(if (root == 0) "rooms/$room/read" else "rooms/$room/threads/$root/read", buildJsonObject { put("to", to) }) }?.read<Marked>()
            // Not told: the next message, or the next opening, tells it.
            if (mark == null) { put(room to root) { it.copy(readTo = column.readTo) }; return@launch }
            if (root == 0) rooms.update { was -> was.copy(rooms = was.rooms.map { if (it.id == room) it.copy(unread = mark.unread, calls = mark.calls) else it }) }
        }
    }

    /** Marked as unread by the person: until they come back to it, looking at it changes nothing. */
    @kotlin.concurrent.Volatile private var held = emptySet<Pair<Int, Int>>()

    /** Unread again from a message on. Answers with where the mark stood, for the way back. */
    fun unreadFrom(room: Int, root: Int, message: Int): Int {
        val column = shown.value[room to root] ?: return 0; val was = column.readTo
        val to = column.messages.lastOrNull { it.id < message && it.id != root }?.id ?: (message - 1)
        held = held + (room to root); mark(room, root, to, true)
        if (root == 0 && column.messages.any { it.id >= message && it.author != rooms.value.me.id }) change(room) { it.copy(unread = true) }
        return was
    }
    fun readAgain(room: Int, root: Int, to: Int) { held = held - (room to root); mark(room, root, to, false) }

    private fun mark(room: Int, root: Int, to: Int, back: Boolean) {
        val was = shown.value[room to root]?.readTo; put(room to root) { it.copy(readTo = to) }
        scope.launch { if (acts.done { site.post(if (root == 0) "rooms/$room/read" else "rooms/$room/threads/$root/read", buildJsonObject { put("to", to); if (back) put("back", true) }) } == null && was != null) put(room to root) { it.copy(readTo = was) }; pulse() }
    }

    /** "Mark as read" in a notice, whatever is open. */
    suspend fun marked(room: Int, root: Int, to: Int): Boolean {
        if (asked { site.post(if (root == 0) "rooms/$room/read" else "rooms/$room/threads/$root/read", buildJsonObject { put("to", to) }) } == null) return false
        pulse(); return true
    }

    /** null = no answer, or a refusal; whether the CRM is there is kept in [offline]. */
    internal suspend fun asked(call: suspend () -> im.savy.app.net.Answer): im.savy.app.net.Answer? {
        val answer = try { call() } catch (e: CancellationException) { throw e } catch (_: Exception) { far.value = true; return null }
        far.value = answer.status >= 500
        return answer.takeIf { it.ok }
    }

    private fun file(room: Int, root: Int) = if (root == 0) "room-$room.json" else "thread-$root.json"

    private companion object { const val LIST = "rooms.json"; const val PAGE = 50; const val MINUTE = 60_000L; const val QUICK = 4_000L }
}
