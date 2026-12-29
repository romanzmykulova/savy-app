package im.savy.app.rooms

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonTransformingSerializer

// The shapes of Team Chat's REST, as far as this version draws them (the CRM: docs/spec/rest-api.md § RoomController).

@Serializable data class Person(val id: Int = 0, val name: String = "", @SerialName("avatar_url") val avatar: String = "", val gone: Boolean = false, @SerialName("ai") val isAi: Boolean = false)
/** By id. An empty one comes as `[]`: PHP has one kind of array. */
typealias People = @Serializable(PeopleAsSaid::class) Map<Int, Person>
internal object PeopleAsSaid : JsonTransformingSerializer<Map<Int, Person>>(MapSerializer(Int.serializer(), Person.serializer())) {
    override fun transformDeserialize(element: JsonElement) = if (element is JsonArray) JsonObject(emptyMap()) else element
}
@Serializable data class RoomProject(val id: Int = 0, val name: String = "", val color: String = "", val hidden: Boolean = false)
/** The beginning of what was written last. */
@Serializable data class Last(val id: Int = 0, val author: Int = 0, val by: String = "", @SerialName("ai") val byAi: Boolean = false, val text: String = "")
@Serializable data class RoomCan(val write: Boolean = false, val change: Boolean = false, val add: Boolean = false, val pin: Boolean = false, val leave: Boolean = false)
/** The AI colleagues of a room. [listens] null = the list does not say. */
@Serializable data class RoomAi(val ids: List<Int> = emptyList(), val listens: Boolean? = null, val silent: Silent? = null)
@Serializable data class Silent(val code: String = "", val text: String = "")

@Serializable
data class Room(
    val id: Int = 0,
    val title: String = "",
    /** '' = a direct message has none. */
    val name: String = "",
    val topic: String = "",
    val direct: Boolean = false,
    val open: Boolean = false,
    val project: RoomProject? = null,
    val faces: List<Int> = emptyList(),
    @SerialName("people_count") val people: Int = 0,
    val archived: Boolean = false,
    val muted: Boolean = false,
    val unread: Boolean = false,
    /** How many of the unread ones speak to me. */
    val calls: Int = 0,
    @SerialName("last_message_at") val lastAt: String? = null,
    val seq: Long = 0,
    val can: RoomCan = RoomCan(),
    val ai: RoomAi? = null,
    /** How many messages are pinned. */
    val pins: Int = 0,
    /** false = an open room one only reads. */
    val inside: Boolean = true,
    /** null = nothing was written yet, or an older CRM does not say. */
    val last: Last? = null,
)

@Serializable data class FileOf(val id: Int = 0, val name: String = "", val mime: String = "", val size: Long = 0, val url: String = "")
@Serializable data class Replies(val count: Int = 0, @SerialName("last_at") val lastAt: String? = null, val faces: List<Int> = emptyList())
@Serializable data class Step(val title: String = "", val state: String = "", val notes: List<String> = emptyList())
@Serializable data class JobCan(val stop: Boolean = false, val retry: Boolean = false)
@Serializable
data class Job(
    val id: Int = 0, val agent: Int = 0, val state: String = "", val title: String = "", @SerialName("for") val whose: Int = 0,
    val steps: List<Step> = emptyList(), val done: Int = 0, val all: Int = 0, val note: String = "", val url: String? = null, val can: JobCan = JobCan(),
    @SerialName("started_at") val from: String? = null, @SerialName("ended_at") val to: String? = null,
)
/** One sign on a message and who put it there: [names] the first of them, [more] = how many are not named. */
@Serializable data class Reaction(val emoji: String = "", val count: Int = 0, val me: Boolean = false, val names: List<String> = emptyList(), val more: Int = 0)
@Serializable data class About(val job: Int = 0, val title: String = "", val message: Int = 0)
@Serializable data class Pinned(val by: Int = 0, val at: String = "")
@Serializable data class Saved(val id: Int = 0, val until: String? = null)
@Serializable data class TaskOf(val id: Int = 0, val title: String = "", @SerialName("status_label") val status: String = "", val done: Boolean = false, val url: String = "")
@Serializable data class Rhythm(val id: Int = 0, val weekdays: List<Int> = emptyList(), val at: String = "")
@Serializable data class MessageCan(val edit: Boolean = false, val delete: Boolean = false)

@Serializable
data class Message(
    val id: Int = 0,
    val room: Int = 0,
    val root: Int = 0,
    @SerialName("in_room") val inRoom: Boolean = false,
    val author: Int = 0,
    val kind: String = "text",
    val html: String = "",
    /** The words as they were written; '' for an event and for a deleted one. */
    val md: String = "",
    val files: List<FileOf> = emptyList(),
    @SerialName("mentions_me") val mentionsMe: Boolean = false,
    val replies: Replies? = null,
    val edited: Boolean = false,
    val deleted: Boolean = false,
    val at: String = "",
    val seq: Long = 0,
    @SerialName("ai") val byAi: Boolean = false,
    val jobs: List<Job> = emptyList(),
    @SerialName("client_key") val key: String = "",
    val reactions: List<Reaction> = emptyList(),
    /** Whose access an AI colleague had; 0 = nobody's. */
    @SerialName("for") val whose: Int = 0,
    val unasked: Boolean = false,
    /** The job this is a question or the result of. */
    val about: About? = null,
    /** An AI colleague says it at a set time. */
    val routine: Rhythm? = null,
    val pinned: Pinned? = null,
    val saved: Saved? = null,
    val tasks: List<TaskOf> = emptyList(),
    val can: MessageCan = MessageCan(),
) {
    /** Does it stand in the room's own column, not only in its thread? */
    val inColumn get() = root == 0 || inRoom
}

@Serializable data class RoomMe(val id: Int = 0)
/** What `GET /rooms` says, and what the phone keeps of it. */
@Serializable data class RoomList(val rooms: List<Room> = emptyList(), val people: People = emptyMap(), val me: RoomMe = RoomMe())
@Serializable data class Pulse(val id: Int = 0, val seq: Long = 0, val unread: Boolean = false, val calls: Int = 0, @SerialName("last_message_at") val lastAt: String? = null, val last: Last? = null)

@Serializable
data class Page(
    val messages: List<Message> = emptyList(), val seq: Long = 0,
    @SerialName("more_before") val moreBefore: Boolean = false, @SerialName("read_to") val readTo: Int = 0, val people: People = emptyMap(),
)
@Serializable data class Changes(val messages: List<Message> = emptyList(), val room: Room? = null, val seq: Long = 0, val reload: Boolean = false, val people: People = emptyMap())
@Serializable
data class ThreadPage(
    val root: Message = Message(), val replies: List<Message> = emptyList(), @SerialName("more_before") val moreBefore: Boolean = false,
    @SerialName("read_to") val readTo: Int = 0, val seq: Long = 0, val people: People = emptyMap(),
)
@Serializable data class Marked(val unread: Boolean = false, val calls: Int = 0, @SerialName("read_to") val readTo: Int = 0)
@Serializable data class Ticket(val ticket: String = "", @SerialName("live_url") val url: String = "")

/** A message the person sent and the CRM does not have yet. [refused] = the CRM's own sentence why not; it waits for the person. */
@Serializable
data class Unsent(val key: String, val room: Int, val root: Int, val text: String, val at: String, val refused: String = "", val files: List<Attached> = emptyList())

/** A column of messages, a room's or a thread's, the oldest first. */
data class Column(
    val room: Int, val root: Int = 0, val messages: List<Message> = emptyList(), val moreBefore: Boolean = false, val readTo: Int = 0, val seq: Long = 0,
    /** false = only what the phone had; the CRM has not answered yet. */
    val fresh: Boolean = false,
)

/** What a phone keeps of a column. */
@Serializable data class Kept(val messages: List<Message> = emptyList(), val moreBefore: Boolean = false, val readTo: Int = 0, val seq: Long = 0)

/** Newer words win, whichever way they came: a page asked earlier may arrive after a change. */
fun merged(old: List<Message>, new: List<Message>): List<Message> {
    if (new.isEmpty()) return old
    val all = old.associateByTo(LinkedHashMap()) { it.id }
    for (m in new) { val was = all[m.id]; if (was == null || m.seq >= was.seq) all[m.id] = m }
    return all.values.sortedBy { it.id }
}
