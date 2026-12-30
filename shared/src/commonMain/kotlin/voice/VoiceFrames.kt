package im.savy.app.voice

import im.savy.app.net.lenient
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.put

/** What the voice service says; the words stand in the CRM's contract of the socket, version 1. */
sealed interface FromVoice {
    @Serializable data class Ready(@SerialName("call_id") val callId: Long = 0, @SerialName("conversation_id") val conversationId: Long = 0, val rate: Int = 0, val resumed: Boolean = false, /** Of a call: when it began, unix seconds. */ @SerialName("started_at") val since: Long = 0, /** Of a dictation. */ @SerialName("longest_ms") val longest: Long = 0, @SerialName("silence_ms") val silence: Long = 0, /** Of a line in a call of people: the clock of that call. */ @SerialName("now_ms") val now: Long = 0) : FromVoice
    /** `listening`, `thinking` or `speaking`. */
    @Serializable data class State(val s: String) : FromVoice
    /** The sentence still being spoken; empty = nothing came of it. */
    @Serializable data class Hearing(val text: String = "") : FromVoice
    /** Of a dictation: a finished sentence for good, [n] counts them from 1. Every sound before [done] is dealt with. */
    @Serializable data class Sentence(val n: Int, val text: String = "", @SerialName("done_ms") val done: Long = 0) : FromVoice
    @Serializable data class Done(@SerialName("done_ms") val done: Long = 0) : FromVoice
    @Serializable data class Heard(val text: String, @SerialName("message_id") val messageId: Long? = null) : FromVoice
    /** One sentence of the answer [id]; its sound follows. */
    @Serializable data class Say(val id: Long, val text: String, val kind: String = "answer") : FromVoice
    /** A value to be answered with yes or no; none any more = an empty [value]. */
    @Serializable data class Ask(val id: Long = 0, val value: String = "") : FromVoice
    @Serializable data class Said(val id: Long) : FromVoice
    @Serializable data class Cut(val id: Long, @SerialName("heard_text") val heardText: String = "", @SerialName("message_id") val messageId: Long? = null) : FromVoice
    @Serializable data class Waiting(val n: Int = 0, val title: String = "", val question: Boolean = false) : FromVoice
    @Serializable data class End(val why: String = "") : FromVoice
    /** [now] = the clock of a call of people, 0 = this is none. */
    @Serializable data class Ping(@SerialName("now_ms") val now: Long = 0) : FromVoice
    /** Sound of the answer [id]: 16-bit mono at the rate `ready` named. */
    class Sound(val id: Long, val pcm: ByteArray) : FromVoice
}

/** null = a frame this version does not know, or a broken one: passed over. */
fun voiceFrame(text: String): FromVoice? = runCatching {
    val o = lenient.parseToJsonElement(text) as JsonObject
    when ((o["t"] as? JsonPrimitive)?.contentOrNull) {
        "ready" -> lenient.decodeFromJsonElement<FromVoice.Ready>(o)
        "state" -> lenient.decodeFromJsonElement<FromVoice.State>(o)
        "hearing" -> lenient.decodeFromJsonElement<FromVoice.Hearing>(o)
        "sentence" -> lenient.decodeFromJsonElement<FromVoice.Sentence>(o)
        "done" -> lenient.decodeFromJsonElement<FromVoice.Done>(o)
        "heard" -> lenient.decodeFromJsonElement<FromVoice.Heard>(o)
        "say" -> lenient.decodeFromJsonElement<FromVoice.Say>(o)
        "ask" -> lenient.decodeFromJsonElement<FromVoice.Ask>(o)
        "said" -> lenient.decodeFromJsonElement<FromVoice.Said>(o)
        "cut" -> lenient.decodeFromJsonElement<FromVoice.Cut>(o)
        "waiting" -> lenient.decodeFromJsonElement<FromVoice.Waiting>(o)
        "end" -> lenient.decodeFromJsonElement<FromVoice.End>(o)
        "ping" -> lenient.decodeFromJsonElement<FromVoice.Ping>(o)
        else -> null
    }
}.getOrNull()

/** Four bytes of the answer's number, little end first, then the sound. */
fun voiceSound(frame: ByteArray): FromVoice.Sound? {
    if (frame.size <= 4) return null
    val id = (0..3).fold(0L) { n, i -> n or ((frame[i].toLong() and 0xff) shl (8 * i)) }
    return FromVoice.Sound(id, frame.copyOfRange(4, frame.size))
}

object ToVoice {
    fun hello(ticket: String) = frame("hello") { put("v", 1); put("ticket", ticket) }
    /** Of a dictation: the sound begins at [from], sentence [n] was the last one that came. */
    fun hello(ticket: String, from: Long, n: Int) = frame("hello") { put("v", 1); put("ticket", ticket); put("from_ms", from); put("n", n) }
    /** Of a line in a call of people: the sound that follows was said from this moment of the call on. */
    fun at(ms: Long) = frame("at") { put("ms", ms) }
    /** No sound comes for now. */
    fun pause() = frame("pause") {}
    fun finish() = frame("finish") {}
    fun mute(on: Boolean) = frame("mute") { put("on", on) }
    fun stop() = frame("stop") {}
    fun bye() = frame("bye") {}
    /** The answer that was cut is said to its end. */
    fun goOn(id: Long) = frame("go_on") { put("id", id) }
    /** The news that waits, now. */
    fun tell() = frame("tell") {}
    fun pong() = frame("pong") {}
    fun pace(percent: Int) = frame("pace") { put("percent", percent) }
    fun answer(id: Long, yes: Boolean) = frame("answer") { put("id", id); put("yes", yes) }
    fun played(id: Long, ms: Long) = frame("played") { put("id", id); put("ms", ms) }

    private fun frame(t: String, more: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) = buildJsonObject { put("t", t); more() }.toString()
}
