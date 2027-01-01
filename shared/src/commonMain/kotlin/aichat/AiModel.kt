package im.savy.app.aichat

import im.savy.app.rooms.Attached
import im.savy.app.rooms.FileOf
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonTransformingSerializer
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

// The shapes of the AI chats' REST, as far as this version draws them (the CRM: docs/spec/rest-api.md § /conversations).

/** PHP has one kind of array: an empty object comes as `[]`, and a missing one as null. */
internal object ObjectAsSaid : JsonTransformingSerializer<JsonObject>(JsonObject.serializer()) {
    override fun transformDeserialize(element: JsonElement) = element as? JsonObject ?: JsonObject(emptyMap())
}
typealias Loose = @Serializable(ObjectAsSaid::class) JsonObject

internal fun JsonObject.text(name: String): String = (get(name) as? JsonPrimitive)?.contentOrNull.orEmpty()
internal fun JsonObject.number(name: String): Int = (get(name) as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() } ?: 0
internal fun JsonObject.yes(name: String): Boolean = (get(name) as? JsonPrimitive)?.let { it.booleanOrNull ?: (it.intOrNull?.let { n -> n != 0 }) } ?: false
internal fun JsonObject.inside(name: String): JsonObject? = get(name) as? JsonObject
internal fun JsonObject.list(name: String): List<JsonObject> = (get(name) as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()

/** How full the context of a chat was after an answer, as the CRM measured it: [percent] of [limit] tokens; [model] = whose. */
data class Fill(val percent: Int, val used: Int, val limit: Int, val model: String)

@Serializable data class AiCan(val read: Boolean = true, val write: Boolean = false, val stop: Boolean = false)
@Serializable data class Below(val total: Int = 0, val working: Int = 0)

@Serializable
data class AiChat(
    val id: Int = 0,
    val title: String = "",
    @SerialName("project_id") val project: Int = 0,
    @SerialName("project_title") val projectName: String = "",
    @SerialName("agent_user_id") val agent: Int = 0,
    @SerialName("parent_id") val parent: Int = 0,
    /** `sub_chat`, `peer`, `fork`; '' = under none. */
    @SerialName("child_kind") val kind: String = "",
    /** false = told not to report to the chat above. */
    @SerialName("reports_back") val reports: Boolean? = null,
    @SerialName("sub_chats") val below: Below? = null,
    val visibility: String = "",
    @SerialName("without_project") val alone: Boolean = false,
    @SerialName("is_mine") val mine: Boolean = true,
    @SerialName("created_by_name") val by: String = "",
    @SerialName("permissions") val can: AiCan = AiCan(),
    @SerialName("in_flight") val flies: Boolean = false,
    /** Said to fly, and nothing was heard of it for long. */
    @SerialName("in_flight_stale") val stale: Boolean = false,
    /** `stream`, `background` = its answer is there and a task of it still runs. */
    @SerialName("in_flight_reason") val why: String = "",
    @SerialName("in_flight_since") val since: String = "",
    @SerialName("bg_tasks_live") val tasks: Boolean = false,
    @SerialName("last_from_agent") val theirs: Boolean = false,
    @SerialName("last_message_preview") val preview: String = "",
    @SerialName("last_activity_at") val movedAt: String = "",
    @SerialName("last_message_at") val lastAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
    @SerialName("delegation_meta") val handed: Loose = JsonObject(emptyMap()),
    /** What answers the next message; '' = an older CRM does not say. */
    @SerialName("effective_model") val model: String = "",
    @SerialName("task_deleted_at") val closedAt: String = "",
    /** 1 = a call's own chat: quick answers, no session of its own. */
    val front: kotlinx.serialization.json.JsonElement? = null,
    /** Of a form: its number. */
    @SerialName("submission_id") val form: Int = 0,
) {
    /** When something moved there last, as the CRM writes moments (UTC). */
    val at get() = movedAt.ifEmpty { lastAt.ifEmpty { updatedAt } }
    val works get() = (flies && !stale) || tasks
    val ofCall get() = (front as? JsonPrimitive)?.let { it.booleanOrNull ?: (it.contentOrNull == "1") } == true
    /** Others read what stands there. */
    val overheard get() = visibility == "shared" || !mine
    /** Its plan waits for a person's word. */
    val waitsForWord get() = handed.text("status") == "awaiting_approval"
}

/** "2026-12-30 16:18:01" as the CRM keeps it, for [im.savy.app.words.local]. */
fun utc(at: String) = if (at.length >= 19 && at[10] == ' ') at.take(10) + "T" + at.substring(11, 19) + "Z" else at

@Serializable
data class AiMessage(
    val id: Int = 0,
    @SerialName("sender_type") val from: String = "",
    @SerialName("sender_user_id") val author: Int = 0,
    @SerialName("author") val name: String = "",
    @SerialName("speaking_worker_name") val voice: String = "",
    @SerialName("content_md") val md: String = "",
    @SerialName("content_json") val more: Loose = JsonObject(emptyMap()),
    @SerialName("is_streaming") val streams: Boolean = false,
    @SerialName("created_at") val at: String = "",
    @SerialName("updated_at") val changedAt: String = "",
) {
    val byAi get() = from == "agent"
    val fill: Fill? get() = if (!byAi) null else more.inside("usage")?.let { u -> (u["context_pct"] as? JsonPrimitive)?.doubleOrNull?.let { Fill(it.toInt().coerceIn(0, 100), u.number("context_used"), u.number("context_limit"), u.text("model")) } }
    val byPerson get() = from == "user"
    /** `steering` = taken into the running answer, `queued`, `waiting` = its colleague cannot answer now, `unsent` = stopped before it was read. */
    val stands get() = more.text("steer_status")
    /** An answer the person cut in a call: its number there, 0 = said to its end. */
    val cut: Long get() = more.inside("voice")?.takeIf { it.yes("cut") }?.number("say")?.toLong() ?: 0
    val blocks get() = more.list("blocks")
    val files: List<FileOf> get() = more.list("attachments").mapNotNull { f -> f.number("id").takeIf { it > 0 }?.let { FileOf(it, f.text("filename").ifEmpty { f.text("title") }, f.text("mime"), f.number("size").toLong(), f.text("url")) } }
    /** The sentence of the CRM's own line. */
    val said get() = more.inside("system")?.text("message").orEmpty().ifEmpty { md }
    /** A page the AI published there: its name and its address. */
    val page: Pair<String, String>? get() = more.inside("artifact")?.let { a -> a.text("url").takeIf { it.isNotEmpty() && a.text("status").let { s -> s.isEmpty() || s == "live" } }?.let { a.text("title") to it } }
    /** The chat below this one whose post this is; 0 = none. */
    val below: Int get() = if (byAi) more.inside("origin")?.takeIf { it.text("relation") == "child" }?.number("conversation_id") ?: 0
        else more.inside("system")?.takeIf { it.text("code") == "delegation_completed" }?.inside("context")?.number("child_conversation_id") ?: 0
    /** How the chat below ended, where the CRM had to say it; '' = it spoke itself. */
    val belowHow get() = if (byAi) "" else more.inside("system")?.inside("context")?.text("how").orEmpty()
    val belowTitle get() = if (byAi) "" else more.inside("system")?.inside("context")?.text("title").orEmpty()
}

/** What an answer is made of, in its order. */
sealed interface Part {
    data class Words(val md: String) : Part
    /** [open] = whether there is more to be read behind it, [picture] = an address of the CRM. */
    data class Step(val id: String, val sign: String, val name: String, val about: String, val state: State, val level: Int, val picture: String, val open: Boolean, val drawing: Boolean) : Part
    enum class State { RUNS, DONE, FAILED }
}

private val signs = mapOf(
    "Read" to "📖", "read_file" to "📖", "Write" to "✏️", "Edit" to "✏️", "MultiEdit" to "✏️", "apply_patch" to "✏️", "Bash" to "💻", "shell" to "💻", "run_terminal_command" to "💻",
    "Grep" to "🔍", "grep" to "🔍", "Glob" to "🔍", "WebSearch" to "🔎", "web_search" to "🔎", "WebFetch" to "🌐", "web_fetch" to "🌐", "TodoWrite" to "📋", "update_plan" to "📋",
    "Task" to "🤖", "Agent" to "🤖", "Skill" to "🧩", "sleep" to "⏳",
)
/** The names the page gives the CRM's own tools (`_CCI_TOOL_LABELS`); a tool not named here keeps its own name. */
private val named = mapOf(
    "take_screenshot" to ("📸" to "Screenshot"), "take_snapshot" to ("📷" to "Snapshot"), "navigate_page" to ("🌐" to "Navigate"), "new_page" to ("🌐" to "Open page"), "click" to ("👆" to "Click"), "fill" to ("⌨️" to "Fill"),
    "list_projects" to ("📋" to "Projects"), "get_project" to ("📋" to "Project"), "list_tasks" to ("✅" to "Tasks"), "get_task" to ("✅" to "Task"), "task_save" to ("➕" to "Save task"), "project_save" to ("➕" to "Save project"),
    "add_comment" to ("💬" to "Comment"), "add_project_comment" to ("💬" to "Project comment"), "upload_task_file" to ("📎" to "Upload to task"), "upload_project_file" to ("📎" to "Upload to project"),
    "list_crm_help" to ("📚" to "Help topics"), "read_crm_help" to ("📚" to "Help topic"), "post_chat_message" to ("💬" to "Chat message"), "delegate_to_worker" to ("💬" to "Sub-chat"),
    "list_conversations" to ("💬" to "Conversations"), "get_conversation" to ("💬" to "Conversation"), "list_notifications" to ("🔔" to "Notifications"), "read_project_document" to ("📄" to "Read document"),
    "read_attachment" to ("📄" to "Read attachment"), "read_project_file" to ("📖" to "Read project file"), "write_project_file" to ("✏️" to "Write project file"), "edit_project_file" to ("✏️" to "Edit project file"),
)
private val drawing = setOf("generateimage", "editimage", "imageedit", "image_edit", "image_gen", "imagegen")
private val about = listOf("file_path", "path", "target_file", "command", "query", "pattern", "url", "description", "title", "prompt", "content", "text")

/** The words and the steps of an answer. Each counts one: the CRM tells by that number where a message written meanwhile stands. */
fun parts(m: AiMessage): List<Part> {
    val blocks = m.blocks; if (blocks.isEmpty()) return if (m.md.isBlank()) emptyList() else listOf(Part.Words(m.md))
    val ends = blocks.filter { it.text("type") == "tool_result" }.associateBy { it.text("tool_use_id") }; val levels = HashMap<String, Int>()
    return blocks.mapNotNull { b ->
        when (b.text("type")) {
            "text" -> b.text("text").takeIf { it.isNotBlank() }?.let(Part::Words)
            "tool_use" -> {
                val raw = b.text("name").ifEmpty { "tool" }; val bare = raw.substringAfterLast("__"); val ours = raw.startsWith("mcp__"); val id = b.text("tool_use_id"); val end = ends[id]
                val level = levels[b.text("parent_tool_use_id")]?.plus(1) ?: 0; levels[id] = level
                val shut = b.text("details_closed").let { it.isNotEmpty() && it != "false" }; val takes = b.inside("input") ?: JsonObject(emptyMap()); val known = if (ours) named[bare] else null
                val picture = b.text("image_url").ifEmpty { end?.text("image_url").orEmpty() }
                val name = if (raw == "Skill" && takes.text("skill").isNotEmpty()) "Skill · ${takes.text("skill")}" else known?.second ?: bare
                Part.Step(id, known?.first ?: signs[bare] ?: "🔧", name, if (shut) "" else about.firstNotNullOfOrNull { takes.text(it).trim().takeIf(String::isNotEmpty) }.orEmpty().lineSequence().firstOrNull().orEmpty().take(300),
                    if (end == null) (if (m.streams) Part.State.RUNS else Part.State.DONE) else if (end.yes("is_error")) Part.State.FAILED else Part.State.DONE, level, picture, !shut, bare.lowercase() in drawing)
            }
            else -> null
        }
    }
}

/** The list the AI keeps of what it does now. */
data class Plan(val now: String, val done: Int, val all: Int, val steps: List<Pair<String, String>>)

fun planOf(messages: List<AiMessage>): Plan? {
    val m = messages.lastOrNull { it.byAi && it.streams } ?: return null
    val items = m.blocks.lastOrNull { it.text("type") == "tool_use" && it.text("name").substringAfterLast("__") == "TodoWrite" }?.inside("input")?.list("todos")?.map { it.text("content") to it.text("status") }.orEmpty()
    if (items.isEmpty()) return null
    val done = items.count { it.second == "completed" }
    return Plan((items.firstOrNull { it.second == "in_progress" } ?: items.firstOrNull { it.second != "completed" })?.first.orEmpty(), done, items.size, items)
}

/** A row of a chat: a message, or a stretch of an answer with what a person wrote into it between. */
data class Piece(val message: AiMessage, val from: Int = 0, val to: Int = Int.MAX_VALUE, val begins: Boolean = true, val ends: Boolean = true) {
    val key get() = if (from == to) "${message.id}:e" else if (from > 0) "${message.id}:$from" else "${message.id}"
}

/** The messages as the page has them: what was written into a running answer stands where the answer took it in. */
fun pieces(messages: List<AiMessage>): List<Piece> {
    val answers = messages.filter { it.byAi }.associateBy { it.id }
    fun into(m: AiMessage) = m.more.inside("inflight")?.takeIf { m.byPerson && m.stands != "unsent" }?.number("attach_to")?.takeIf { it in answers } ?: 0
    val inside = messages.filter { into(it) > 0 }.groupBy(::into)
    fun split(m: AiMessage, answer: AiMessage): Int {
        val inf = m.more.inside("inflight")!!; val at = inf.number("split").coerceAtLeast(0)
        // An older CRM counted the blocks, results among them.
        return if (inf.text("unit") == "norm") at else answer.blocks.take(at).count { it.text("type") == "tool_use" || it.text("type") == "text" && it.text("text").isNotBlank() }
    }
    return messages.filter { into(it) == 0 }.flatMap { m ->
        val within = inside[m.id] ?: return@flatMap listOf(Piece(m))
        val all = parts(m).size; var at = 0; val out = ArrayList<Piece>()
        for ((one, cut) in within.map { it to split(it, m).coerceAtMost(all) }.sortedBy { it.second }) { if (cut > at || out.isEmpty() && cut > 0) out += Piece(m, at, maxOf(at, cut), at == 0, false); out += Piece(one); at = maxOf(at, cut) }
        if (at < all || m.streams || out.none { it.message === m }) out += Piece(m, at, Int.MAX_VALUE, at == 0, true)
        out
    }
}

@Serializable data class AiCounts(val all: Int = 0, val mine: Int = 0, val shared: Int = 0, val private: Int = 0)
@Serializable data class AiMeta(val counts: AiCounts = AiCounts(), @SerialName("next_after") val next: String = "", /** Of those asked about, the ones the list has no more. */ val absent: List<Int> = emptyList())
/** The list as the phone keeps it. */
@Serializable data class AiList(val chats: List<AiChat> = emptyList(), val meta: AiMeta = AiMeta())
@Serializable data class AiKept(val chat: AiChat = AiChat(), val messages: List<AiMessage> = emptyList(), val more: Boolean = false)

/** One of the person's chats somebody waits in: `works`, `asks`, `wrote`. */
@Serializable data class AiShort(val id: Int = 0, val title: String = "", val state: String = "", val at: String = "")
@Serializable data class AiFoot(val may: Boolean = false, val chats: List<AiShort> = emptyList())

@Serializable data class Home(val id: Int = 0, val title: String = "")
/** With whom a chat can be begun. */
@Serializable
data class Colleague(
    @SerialName("agent_user_id") val agent: Int = 0, @SerialName("worker_slug") val slug: String = "", @SerialName("display_name") val name: String = "", val description: String = "",
    @SerialName("is_primary") val first: Boolean = false, @SerialName("is_new_chat_default") val chosen: Boolean = false, @SerialName("home_project") val home: Home? = null,
)

/** Why a colleague cannot answer now, in the CRM's words. [cause] '' = they can. */
@Serializable data class NotReady(val cause: String = "", val head: String = "", val tail: String = "", val hint: String = "", val fix: String = "", val again: Boolean = false, val waits: Int = 0)
@Serializable data class Child(val id: Int = 0, val title: String = "", val state: String = "", val how: String = "", @SerialName("last_words") val words: String = "", @SerialName("state_since") val since: String? = "", @SerialName("wrote_to_parent") val wrote: Wrote? = null) {
    /** Its state in one word, as the page in the browser counts it: [state], [how] it ended, and what it asked for; `done` = nothing is owed. */
    val stands get() = if (state == "ended") (if (how == "nothing_owed") "done" else how) else if (wrote?.asks == true) "asks" else if (wrote?.gaveUp == true) "gave_up" else state
}
@Serializable data class Wrote(val at: String? = "", val asks: Boolean = false, @SerialName("gave_up") val gaveUp: Boolean = false)
@Serializable data class Children(val children: List<Child> = emptyList())
@Serializable data class AiHit(@SerialName("conversation_id") val chat: Int = 0, @SerialName("conversation_title") val title: String = "", @SerialName("message_id") val message: Int = 0, @SerialName("created_at") val at: String = "", val snippet: String = "")
/** What stands behind a step. */
data class Behind(val took: String, val gave: String, val cut: Boolean)

/** Written here and not there yet. [tried] = it was sent and no answer came, [after] = the newest message known then: by those two it is found again and never written twice. */
@Serializable
data class AiUnsent(val key: String, val chat: Int, val text: String, val at: String, val files: List<Attached> = emptyList(), val refused: String = "", val tried: Boolean = false, val after: Int = 0)

/** The chats of no project. */
const val NONE = -1
/** What the list shows: 0 = everything, [NONE], or a project with its name. */
@Serializable data class AiScope(val project: Int = 0, val name: String = "")
