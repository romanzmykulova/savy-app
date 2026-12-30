package im.savy.app.rooms

import im.savy.app.net.Answer
import im.savy.app.net.Site
import im.savy.app.net.lenient
import im.savy.app.store.Folder
import im.savy.app.words.Callable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.put

/** The people an answer about one room or message names. */
internal fun Answer.people(): Map<Int, Person> = meta?.get("people")?.let { runCatching { lenient.decodeFromJsonElement(PeopleAsSaid, it) }.getOrNull() }.orEmpty()

/** Everything that is asked for because a person opened it: search, people of a room, pins, threads, summaries. null = no answer, or a refusal that was said. */
class Doors(private val site: Site, private val folder: Folder, private val chat: TeamChat) {
    private suspend fun quiet(path: String): Answer? = chat.asked { site.get(path) }
    private suspend fun loud(call: suspend () -> Answer): Answer? = chat.acts.done(call)
    private fun percent(q: String) = im.savy.app.account.percent(q)

    // ── whom a message can call ────────────────────────────────────────────

    private val callable = MutableStateFlow<Map<Int, List<Callable>>>(emptyMap())
    val calls: StateFlow<Map<Int, List<Callable>>> = callable

    /** The phone's own list at once, so that a name works without a network; then the CRM's. */
    suspend fun callable(room: Int) {
        if (callable.value[room] == null) folder.load<List<Callable>>("calls-$room.json")?.let { kept -> callable.update { it + (room to kept) } }
        val now = quiet("rooms/$room/mentionable")?.read<List<Callable>>() ?: return
        callable.update { it + (room to now) }; folder.save("calls-$room.json") { now }
        // Those outside the room are on no other list.
        chat.names(now.filter { it.id > 0 && it.id !in chat.list.value.people }.associate { it.id to Person(it.id, it.name, it.avatar, isAi = it.isAi) })
    }

    // ── search ─────────────────────────────────────────────────────────────

    suspend fun find(q: String): Finds? = quiet("rooms?last=1&find=${percent(q)}")?.read<Finds>()?.also { chat.names(it.people) }
    suspend fun search(q: String, room: Int = 0, before: Int = 0): Hits? = quiet("rooms/search?md=1&q=${percent(q)}&room=$room&before=$before")?.read<Hits>()?.also { chat.names(it.people) }
    suspend fun archived(): List<Room>? = quiet("rooms?last=1&archived=1")?.read<RoomList>()?.let { chat.names(it.people); it.rooms.filter(Room::archived) }
    suspend fun projects(): List<ProjectRow>? = quiet("projects?scope=picker")?.read<List<ProjectRow>>()

    private val mine = MutableStateFlow(folder.load<MyThreads>("threads.json"))
    /** My threads, the newest reply first; null = never asked. */
    val threads: StateFlow<MyThreads?> = mine
    /** The first page anew, or with [more] the next one; what stood below the first page stays. */
    suspend fun threads(more: Boolean): Boolean {
        val was = mine.value; val last = was?.threads?.lastOrNull()?.last?.id
        val now = quiet("rooms/threads?md=1" + if (more && last != null) "&before=$last" else "")?.read<MyThreads>() ?: return false
        chat.names(now.people); val fresh = now.threads.map { it.root.id }.toSet(); val foot = now.threads.lastOrNull()?.last?.id ?: 0
        val stay = was?.threads.orEmpty().filter { it.root.id !in fresh && (more || now.more && it.last.id < foot) }
        mine.value = MyThreads(if (more) stay + now.threads else now.threads + stay, if (more || stay.isEmpty()) now.more else was?.more == true, now.people)
        folder.save("threads.json") { mine.value!!.let { it.copy(threads = it.threads.take(30), more = it.more || it.threads.size > 30) } }
        return true
    }
    /** One's own doing in a thread shows in its row at once. */
    internal fun thread(root: Int, by: (MyThread) -> MyThread) = mine.update { all -> all?.copy(threads = all.threads.map { if (it.root.id == root) by(it) else it }) }

    // ── a room ─────────────────────────────────────────────────────────────

    private fun room(answer: Answer?, mine: Boolean = false): Room? {
        val room = answer?.read<Room>()?.takeIf { it.id > 0 } ?: return null
        chat.put(room, answer.people() + answer.read<Inside>()?.people.orEmpty(), mine); return room
    }
    suspend fun inside(id: Int): Inside? { val answer = quiet("rooms/$id") ?: return null; room(answer); return answer.read<Inside>() }
    /** Only what changes. Taking a project away may lose people: then [sure] is asked for with the CRM's own sentence. */
    suspend fun change(id: Int, body: JsonObject, sure: (String) -> Unit = {}): Room? {
        val answer = try { site.patch("rooms/$id", body) } catch (e: CancellationException) { throw e } catch (_: Exception) { return room(loud { throw IllegalStateException() }) }
        if (answer.code == "crm_room_loses_people") { sure(answer.message); return null }
        return room(loud { answer })?.also { chat.follow(id) }
    }
    /** For a direct message the answer is the wider conversation. */
    suspend fun add(id: Int, people: List<Int>): Room? = loud { site.post("rooms/$id/people", buildJsonObject { put("add", JsonArray(people.map(::JsonPrimitive))) }) }.let { room(it, true) }?.also { chat.follow(id) }
    suspend fun remove(id: Int, person: Int): Boolean = (loud { site.delete("rooms/$id/people/$person") } != null).also { if (it) chat.follow(id) }
    suspend fun join(id: Int): Boolean = room(loud { site.post("rooms/$id/join") }, true)?.also { chat.follow(id) } != null
    suspend fun mute(id: Int, on: Boolean) { chat.change(id) { it.copy(muted = on) }; if (loud { site.put("rooms/$id/mine", buildJsonObject { put("muted", on) }) } == null) chat.change(id) { it.copy(muted = !on) } }
    suspend fun archive(id: Int, on: Boolean): Boolean { val now = room(loud { site.patch("rooms/$id", buildJsonObject { put("archived", on) }) }) ?: return false; if (on) { chat.gone(id); chat.put(now) } else chat.put(now, mine = true); chat.refresh(); return true }
    suspend fun muteThread(id: Int, root: Int, on: Boolean): Boolean { val was = chat.muted(id, root, on); thread(root) { it.copy(muted = on) }; if (loud { site.put("rooms/$id/threads/$root/mine", buildJsonObject { put("muted", on) }) } != null) return true; chat.muted(id, root, was); thread(root) { it.copy(muted = was) }; return false }

    /** What a new room is made of; with its first message. */
    class Made(val room: Room?, val why: String)
    suspend fun create(name: String, open: Boolean, project: Int, people: List<Int>, text: String, files: List<Attached>, key: String): Made {
        val ids = ArrayList<Int>()
        for (file in files) {
            val up = try { site.upload("rooms/files", kotlinx.io.files.Path(file.path), file.name, file.mime) } catch (e: CancellationException) { throw e } catch (_: Exception) { return Made(null, "") }
            ids += up.read<FileOf>()?.id?.takeIf { up.ok && it > 0 } ?: return Made(null, up.message)
        }
        val answer = try { site.post("rooms", buildJsonObject {
            put("name", name); put("topic", ""); put("open", open); put("project_id", project); put("people", JsonArray(people.map(::JsonPrimitive)))
            if (text.isNotEmpty() || ids.isNotEmpty()) put("message", buildJsonObject { put("text", text); put("files", JsonArray(ids.map(::JsonPrimitive))); put("root", 0); put("in_room", false); put("client_key", key) })
        }) } catch (e: CancellationException) { throw e } catch (_: Exception) { return Made(null, "") }
        if (!answer.ok) return Made(null, answer.message)
        val made = room(answer, true) ?: return Made(null, "")
        ((answer.meta?.get("message") as? JsonObject)?.get("id") as? JsonPrimitive)?.contentOrNull?.toIntOrNull()?.let { chat.noted(it, answer.notes()) }
        files.forEach(::erase); return Made(made, "")
    }

    // ── what stands over a room ────────────────────────────────────────────

    suspend fun pins(id: Int): List<Message>? = quiet("rooms/$id/pins?md=1")?.read<Pins>()?.let { chat.names(it.people); it.messages }
    suspend fun routines(id: Int): Routines? = quiet("rooms/$id/routines")?.read<Routines>()?.also { chat.names(it.people) }
    suspend fun switch(routine: Int, on: Boolean): Boolean = loud { site.patch("room_routines/$routine", buildJsonObject { put("on", on) }) } != null

    private var writer: Rest? = null
    /** Who would write a summary, asked once; null = nobody. */
    suspend fun writer(): Writer? { if (writer == null) writer = quiet("rooms/rest")?.read<Rest>(); return writer?.by }
    class Sum(val summary: Summary?, val why: String)
    suspend fun summary(id: Int, root: Int, after: Int): Sum {
        val answer = try { site.post("rooms/$id/summary", buildJsonObject { put("after", after); if (root > 0) put("root", root) }) } catch (e: CancellationException) { throw e } catch (_: Exception) { return Sum(null, "") }
        val got = answer.read<Summary>().takeIf { answer.ok } ?: return Sum(null, answer.message)
        chat.names(got.people); return Sum(got, "")
    }
    suspend fun forget(id: Int, root: Int): Boolean = (loud { site.delete("rooms/$id/threads/$root/memory") } != null).also { if (it) chat.forgot(id, root) }

    // ── a task ─────────────────────────────────────────────────────────────

    suspend fun draft(message: Int): TaskDraft? = loud { site.get("room_messages/$message/task-draft") }?.read<TaskDraft>()
    suspend fun task(message: Int, room: Int, title: String, words: String, project: Int, due: String): Boolean = (loud { site.post("tasks", buildJsonObject {
        put("title", title); put("content", words); put("project_id", project); if (due.isNotEmpty()) put("due_date", due)
        put("assignee_user_ids", JsonArray(listOf(JsonPrimitive(chat.list.value.me.id)))); put("from_room_message", message)
    }) } != null).also { if (it) chat.follow(room) }
}
