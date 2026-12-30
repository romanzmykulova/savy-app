package im.savy.app.calls

import im.savy.app.net.Answer
import im.savy.app.net.lenient
import im.savy.app.net.Site
import im.savy.app.rooms.TeamChat
import im.savy.app.words.bare
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** What was said, as far as it is here. [ready] false = nothing came yet; [broken] = the last asking got no answer, in the CRM's words or '' ; null = it did. */
data class Read(val said: List<Sentence> = emptyList(), val off: List<Unwritten> = emptyList(), val silent: List<Int> = emptyList(), val ready: Boolean = false, val whole: Boolean = false, val broken: String? = null)

/** The transcript of one call, read (the CRM: docs/spec/calls.md § "Reading"). It asks only when told that there is something new. */
class Transcript(private val site: Site, private val chat: TeamChat, private val call: Int) {
    private val now = MutableStateFlow(Read())
    val state: StateFlow<Read> = now
    private val one = Mutex(); private var seq = -1L; private var turns = ""; private var wiped = ""

    /** [c] = the call as new as it is known; [told] = the bell rang or the page is seen again: what is new although [c] does not say so. */
    suspend fun follow(c: TeamCall, told: Boolean = false) {
        if (!news(c, told)) return
        // The last words of a burst ring nothing: once more until an asking brings nothing.
        while (!c.over || kotlin.time.Clock.System.now().toEpochMilliseconds() - ms(c.ended ?: c.started) < LATE_MS) { delay(TAIL_MS); if (!news(c, true)) return }
    }

    private suspend fun news(c: TeamCall, told: Boolean): Boolean = one.withLock {
        val turned = "${c.writing.size}${c.state}"; val had = seq; val stands = now.value.said.count { !it.out }
        // The same number and fewer sentences: one was thrown away, as the end of a line does it.
        val count = "$seq:${c.text.count}"; val anew = seq >= 0 && c.text.seq == seq && c.text.count != stands && wiped != count
        if (seq >= 0 && !told && !anew && c.text.seq <= seq && turned == turns) return false
        if (anew) wiped = count
        if (if (seq < 0 || anew) whole() else since()) turns = turned
        seq != had
    }

    private suspend fun whole(): Boolean {
        var piece = get("limit=$FIRST") ?: return false; val upTo = piece.seq; var all = emptyList<Sentence>()
        while (true) {
            all = all + piece.said; val more = piece.next
            now.update { it.copy(said = if (it.whole && more != null) it.said else sorted(all), off = piece.off, silent = piece.unwritten, ready = true, whole = it.whole || more == null, broken = null) }
            piece = get("limit=$PIECE&after=${more ?: break}") ?: return false
        }
        // What changed while the rest was on its way is asked for by this number.
        seq = upTo; return true
    }
    private suspend fun since(): Boolean {
        while (true) {
            val piece = get("limit=$PIECE&since=$seq") ?: return false
            now.update { it.copy(said = put(it.said, piece.said), off = piece.off, silent = piece.unwritten, broken = null) }
            seq = piece.seq; if (!piece.more) return true
        }
    }
    private suspend fun get(query: String): TextPiece? {
        val a = asked { site.get("calls/$call/text?$query") }; a?.meta?.let { m -> runCatching { chat.names(lenient.decodeFromJsonElement(Met.serializer(), m).people) } }
        val piece = a?.takeIf { it.ok }?.read<TextPiece>(); if (piece == null) now.update { it.copy(broken = a?.message.orEmpty()) }; return piece
    }
    private suspend fun asked(call: suspend () -> Answer): Answer? = try { call() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }

    /** Another word in the place of one's own, '' = taken out. null = done, else why not. */
    suspend fun correct(id: Int, text: String): String? {
        val a = asked { site.patch("calls/$call/text/$id", buildJsonObject { put("text", text) }) }; val s = a?.takeIf { it.ok }?.read<Sentence>() ?: return a?.message.orEmpty()
        now.update { it.copy(said = put(it.said, listOf(s))) }; return null
    }

    companion object {
        private const val FIRST = 200; private const val PIECE = 500; private const val TAIL_MS = 4_000L
        /** The last words of a call may be stored after its end. */
        const val LATE_MS = 120_000L
        private fun sorted(all: List<Sentence>) = all.sortedWith(compareBy({ it.from }, { it.id }))
        internal fun put(old: List<Sentence>, new: List<Sentence>) = if (new.isEmpty()) old else sorted((old.associateBy { it.id } + new.associateBy { it.id }).values.toList())
        /** As the search of the rooms: a sentence is found when it has every word, whatever its accents. */
        fun find(all: List<Sentence>, asked: String): List<Sentence> { val words = bare(asked).trim().takeIf { it.length > 1 }?.split(Regex("\\s+")) ?: return emptyList(); return all.filter { s -> !s.out && bare(s.text).let { t -> words.all { it in t } } } }
    }
}
