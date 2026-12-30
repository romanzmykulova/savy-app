package im.savy.app.calls

import im.savy.app.rooms.People
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// The shapes of a call between people (the CRM: docs/spec/calls.md § Routes).

/** Somebody who was asked or came: `rung`, `declined`, `unanswered`, `coming`, `in`, `lost`, `left`, `out`. [written] = their words arrive now. */
@Serializable data class Caller(val id: Int = 0, val state: String = "", @SerialName("came_at") val came: String? = null, val written: Boolean = false) { val here get() = state in HERE }
/** The writing was turned [ms] after the call began. */
@Serializable data class Turned(val ms: Long = 0, val by: Int = 0, val on: Boolean = false)
@Serializable data class SaidSoFar(val count: Int = 0, val seq: Long = 0)
@Serializable data class CallCan(val join: Boolean = false, val leave: Boolean = false, val decline: Boolean = false, val write: Boolean = false)
/** The sentence a search found. */
@Serializable data class FoundAt(val id: Int = 0, val by: Int = 0, @SerialName("from_ms") val from: Long = 0)

@Serializable
data class TeamCall(
    val id: Int = 0, val room: Int = 0, val message: Int = 0, val title: String = "", val direct: Boolean = false,
    /** `ringing`, `running`, `over`. */
    val state: String = "",
    /** How it ended: `ended`, `missed`, `declined`, `nobody`, `long`, `closed`, `away`. */
    val why: String = "",
    val by: Int = 0, @SerialName("started_at") val started: String = "", @SerialName("answered_at") val answered: String? = null, @SerialName("ended_at") val ended: String? = null, val seconds: Int = 0,
    val people: List<Caller> = emptyList(), val written: Boolean = false, val writing: List<Turned> = emptyList(), val text: SaidSoFar = SaidSoFar(),
    /** My state there, '' = I am not in it. */
    val me: String = "",
    /** The place I hold: the same number as my pass = I am in it here, another one = on another device. */
    val place: Int? = null,
    @SerialName("ring_until") val until: String? = null, val quiet: Boolean = false, val can: CallCan = CallCan(), val found: FoundAt? = null,
) {
    val over get() = state == "over"
    /** Nobody came to it. */
    val vain get() = why in VAIN
    /** Who hangs up ends it for both. */
    val pair get() = direct && people.size == 2
    /** ms between its start, from which the words are counted, and its answer, from which its clock runs. */
    val lead get() = answered?.let { (ms(it) - ms(started)).coerceAtLeast(0) } ?: 0
}

internal val HERE = setOf("coming", "in")
internal val HOLDS = setOf("coming", "in", "lost")
private val VAIN = setOf("missed", "declined", "nobody")
internal fun ms(at: String) = runCatching { kotlin.time.Instant.parse(at).toEpochMilliseconds() }.getOrDefault(0)

@Serializable data class Pass(val url: String = "", val token: String = "", val place: Int = 0)
/** Three calls in vain: it does not ring at them before [until]. */
@Serializable data class Rests(val id: Int = 0, val until: String = "")
@Serializable data class Entered(val call: TeamCall = TeamCall(), val pass: Pass = Pass(), val rests: List<Rests> = emptyList())
@Serializable data class Rang(val call: TeamCall = TeamCall(), val rests: List<Rests> = emptyList())
/** What rings at me, the one I am in, those that run where I read. */
@Serializable data class CallList(val ringing: List<TeamCall> = emptyList(), @SerialName("in") val mine: TeamCall? = null, val running: List<TeamCall> = emptyList())
@Serializable internal data class Met(val people: People = emptyMap())

/** One sentence: taken out by who said it, [out], it has no words any more; [can] = I may change it. */
@Serializable data class Sentence(val id: Int = 0, val by: Int = 0, @SerialName("from_ms") val from: Long = 0, @SerialName("to_ms") val to: Long = 0, val text: String = "", val changed: Boolean = false, val out: Boolean = false, val can: Boolean = false)
/** A time without writing; [to] null = still. */
@Serializable data class Unwritten(@SerialName("from_ms") val from: Long = 0, @SerialName("to_ms") val to: Long? = null, val by: Int = 0)
@Serializable data class TextPiece(val said: List<Sentence> = emptyList(), val more: Boolean = false, val next: String? = null, val seq: Long = 0, val off: List<Unwritten> = emptyList(), val unwritten: List<Int> = emptyList())
