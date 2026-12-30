package im.savy.app.aichat

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A piece of a running answer put to what is here (`_stream_delta`); null = it does not fit, the whole one has to be asked for. Lengths are bytes, as the CRM counts them. */
fun grown(had: AiMessage?, came: AiMessage, delta: JsonObject): AiMessage? {
    if (had == null || had.id != came.id || had.md.encodeToByteArray().size != delta.number("content_md_from")) return null
    val blocks = had.blocks.toMutableList(); if (delta.number("blocks_from") != blocks.size) return null
    val from = (delta["last_text_from"] as? JsonPrimitive)?.content?.toIntOrNull() ?: -1
    if (from >= 0) {
        val last = blocks.lastOrNull()?.takeIf { it.text("type") == "text" && it.text("text").encodeToByteArray().size == from } ?: return null
        blocks[blocks.lastIndex] = JsonObject(last + ("text" to JsonPrimitive(last.text("text") + delta.text("last_text_append"))))
    } else if (from != -1) return null
    val all: List<JsonElement> = blocks + came.blocks
    return came.copy(name = came.name.ifEmpty { had.name }, md = had.md + came.md, more = JsonObject(had.more + came.more + ("blocks" to JsonArray(all))))
}

private fun rank(stands: String) = when (stands) { "queued" -> 1; "steering", "delivered" -> 2; "unsent" -> 3; else -> 0 }

/** Does [came] stand before what is here already? The line tells some things twice, and an answer asked for earlier may arrive after a newer one. An answer only grows; a finished one runs again only with more in it. */
fun older(had: AiMessage, came: AiMessage): Boolean {
    val a = had.stands; val b = came.stands
    if (a != b && (a == "waiting" || b == "waiting")) return came.changedAt < had.changedAt
    if (rank(a) != rank(b)) return rank(b) < rank(a)
    if (came.more.text("edited_at") > had.more.text("edited_at")) return false
    val was = had.md.length + had.more.number("cut_bytes"); val now = came.md.length + came.more.number("cut_bytes"); val did = had.blocks.size; val does = came.blocks.size
    return when {
        had.streams && !came.streams -> false
        !had.streams && came.streams -> now <= was && does <= did
        came.streams -> now < was || does < did && now <= was
        // The same words with more to be read behind the steps, or with files.
        else -> now < was || came.changedAt < had.changedAt
    }
}

/** What is new put to what is here, by number. */
fun joined(had: List<AiMessage>, came: List<AiMessage>): List<AiMessage> {
    if (came.isEmpty()) return had
    val all = had.associateByTo(LinkedHashMap()) { it.id }
    for (m in came) { val was = all[m.id]; if (was == null || !older(was, m)) all[m.id] = m }
    return all.values.sortedBy { it.id }
}

/** After which message to ask for more: a running answer is asked for again until it is over, for only then its end is known. */
fun mark(messages: List<AiMessage>): Int = messages.firstOrNull { it.streams }?.let { it.id - 1 } ?: messages.lastOrNull()?.id ?: 0
