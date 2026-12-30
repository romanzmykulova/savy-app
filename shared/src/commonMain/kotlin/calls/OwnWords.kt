package im.savy.app.calls

import im.savy.app.voice.FromVoice
import im.savy.app.voice.Line
import im.savy.app.voice.ToVoice
import im.savy.app.voice.VoiceLine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.abs

@Serializable data class LineTicket(val line: String = "", val url: String = "", val ticket: String = "", @SerialName("now_ms") val now: Long = 0, @SerialName("since_ms") val since: Long = 0)
/** The CRM's answer to who wants to be written down: a ticket, or its refusal ([status] 0 = there was no answer). */
class TicketAnswer(val ticket: LineTicket?, val status: Int = 0, val code: String = "")

/**
 * What I say in a call, for its transcript (the CRM: docs/spec/calls.md § "The transcript"). The sound is the call's own microphone. It leaves only
 * while the call is written down and I am in it at this place: [sync] with every Call opens and ends the line, and with the end goes all
 * sound that waits. Each piece is told when in the call it was said, so a mute, a cut line and sound sent later move nothing.
 *
 * [tell] hears `off`, `starting`, `written`, `lost` (kept, sent later), `busy` and `unwritten` (it tries again), `gone` (another device of mine has the line).
 * All of it happens on [scope], whose dispatcher runs one thing at a time; [clock] = ms that only grow.
 */
class OwnWords(private val scope: CoroutineScope, private val clock: () -> Long, private val ask: suspend (place: Int, name: String) -> TicketAnswer, private val open: (LineTicket, from: Long) -> Line, private val tell: (String) -> Unit) {
    private var one: One? = null
    private var wanted = false; private var over = false; private var place = 0; private var gone = 0; private var retry: Job? = null
    var state = "off"; private set

    private fun show(now: String) { if (now != state && !(now == "starting" && state in WAITS)) { state = now; tell(now) } }

    fun sync(call: TeamCall, mine: Int) {
        if (over || mine == gone) return
        // Joined again: the new place has a line of its own.
        if (mine != place) { drop(); state = "off" }
        if (state == "gone") state = "off"
        place = mine
        if (call.written && !call.over && call.place == mine && (call.me == "in" || one != null && call.me in HOLDS)) { wanted = true; if (one == null && state == "off") begin(); return }
        wanted = false; retry?.cancel(); drop(); show("off")
    }

    /** 40 ms that end now. */
    fun frame(pcm: ByteArray) { one?.frame(pcm, clock()) }
    /** No sound comes for now: muted, or another call has the microphone. */
    fun quiet() { one?.quiet() }

    /** My last words are still written; no line begins any more. */
    suspend fun stop() { over = true; wanted = false; retry?.cancel(); one?.let { it.finish(); it.ended.await() } }
    /** At once, and what waits is thrown away. */
    fun cancel() { over = true; wanted = false; retry?.cancel(); drop() }

    private fun drop() { val l = one; one = null; l?.end() }
    private fun again(ms: Long) { retry?.cancel(); retry = scope.launch { delay(ms); begin() } }
    private fun begin() { if (one != null || !wanted || over) return; show("starting"); one = One(place).also { l -> l.on.launch { l.connect() } } }

    private inner class One(val at: Int) {
        val work = SupervisorJob(scope.coroutineContext[Job]); val on = CoroutineScope(scope.coroutineContext + work); val ended = CompletableDeferred<Unit>()
        /** Sound from [base] on, 40 ms each; [done] = the CRM has its words, [cursor] = sent on this line. In ms of sound, whatever the clock says. */
        private val held = ArrayDeque<ByteArray>(); private var base = 0L; private var done = 0L; private var cursor = 0L
        /** From [p] on the sound was said at [at], null = none comes from here on. [marked] of them are told on this line. */
        private inner class Mark(val p: Long, val at: Long?)
        private val marks = ArrayList<Mark>(); private var marked = 0; private var off = 0
        /** What the CRM's clock is ahead of mine: it comes late by its way, so the greatest of the last ones is the nearest. */
        private var clocks = emptyList<Long>(); private var since = 0L
        private var name = ""; private var line: Line? = null; private var live = false; private var begun = false; private var last = false; private var asked = false; private var tries = 0; private var pumps: Job? = null
        private val end get() = base + held.size * MS

        fun frame(pcm: ByteArray, now: Long) {
            if (last) return
            val from = now - MS; val m = marks.lastOrNull(); val by = m?.at?.let { abs(from - it - (end - m.p)) } ?: Long.MAX_VALUE
            off = if (by > DRIFT_MS) off + 1 else 0
            if (by > GAP_MS || off >= DRIFTS) { marks += Mark(end, from); off = 0 }
            held.addLast(pcm); if (end - done >= HELD_MS) forget() else pump()
        }
        fun quiet() { if (last || marks.lastOrNull()?.at == null) return; marks += Mark(end, null); pump() }
        fun finish() { last = true; if (!begun) end() else pump() }

        /** The oldest minute goes and the microphone goes on. Both sides count the same sound: only a new line can begin elsewhere. */
        private fun forget() { repeat((DROP_MS / MS).toInt()) { held.removeFirst() }; base += DROP_MS; done = maxOf(done, base); if (live) { line?.drop(); down() } }

        private fun clock(ms: Long) { val by = ms - this@OwnWords.clock(); if (clocks.isNotEmpty() && abs(by - clocks.last()) > 2_000) clocks = emptyList(); clocks = (clocks + by).takeLast(CLOCKS) }
        private fun inCall(at: Long) = maxOf(since, at + (clocks.maxOrNull() ?: 0))

        private fun places(to: Line) { while (marked < marks.size && marks[marked].p <= cursor) { val m = marks[marked++]; to.say(m.at?.let { ToVoice.at(inCall(it)) } ?: ToVoice.pause()) } }
        private fun pump() {
            pumps?.cancel(); val to = line ?: return; if (!live) return
            while (cursor < end) {
                places(to); val i = ((cursor - base) / MS).toInt(); val from = ((cursor - base) % MS).toInt() * 32
                if (!to.sound(if (from > 0) held[i].copyOfRange(from, held[i].size) else held[i])) { pumps = on.launch { delay(50); pump() }; return }
                cursor = base + (i + 1) * MS
            }
            places(to); if (last && !asked) { asked = true; to.say(ToVoice.finish()) }
        }
        private fun confirmed(ms: Long) {
            if (ms > done) { done = ms; tries = 0 }
            while (held.isNotEmpty() && base + MS <= done) { held.removeFirst(); base += MS }
            while (marks.size > 1 && marks[1].p <= base) { marks.removeAt(0); marked = maxOf(0, marked - 1) }
        }

        suspend fun connect() {
            val a = ask(at, name); if (one !== this) return
            val t = a.ticket
            if (t == null) {
                val no = a.status in 400..499 && a.status != 408 && a.status != 429
                // My line to the call dropped too: what I said meanwhile is kept until I am back in it.
                if (begun) return if (no && a.code != "voice_busy" && a.code != "crm_call_not_in") left("off", SOON_MS) else later()
                return when (a.code) { "crm_call_not_in" -> left(null, SOON_MS); "crm_call_not_written" -> left("off", 0); "voice_busy" -> left("busy", AGAIN_MS); else -> left("unwritten", AGAIN_MS) }
            }
            name = t.line; clock(t.now); since = t.since; asked = false
            // Said before the call was written down.
            while (!begun && held.isNotEmpty() && marks.isNotEmpty() && (marks[0].at ?: 0) + base - marks[0].p + clocks.max() < since) { held.removeFirst(); base += MS; done = base }
            marked = 0
            val mine = open(t, done); line = mine
            // It outlives us by the word that says that we are gone.
            scope.launch { mine.run { said -> if (line === mine) heard(said, mine) }; if (one === this@One && line === mine) down() }
        }

        private fun heard(said: FromVoice, from: Line) {
            when (said) {
                is FromVoice.Ready -> {
                    begun = true; live = true; cursor = done; clock(said.now); show("written")
                    while (marked < marks.size && marks[marked].p <= done) marked++
                    marks.getOrNull(marked - 1)?.let { m -> m.at?.let { from.say(ToVoice.at(inCall(it + done - m.p))) } }; pump()
                }
                is FromVoice.Ping -> if (said.now > 0) clock(said.now)
                is FromVoice.Done -> confirmed(said.done)
                is FromVoice.End -> when (said.why) { "error", "shutdown" -> { from.drop(); down() }; "taken_over" -> { this@OwnWords.gone = at; left("gone", 0) }; else -> left("off", if (last) 0 else SOON_MS) }
                else -> {}
            }
        }
        private fun down() { line = null; live = false; pumps?.cancel(); begun = true; show("lost"); later() }
        private fun later() { val after = TRIES[minOf(tries++, TRIES.lastIndex)]; on.launch { delay(after); connect() } }
        /** This line is over; [again] ms later a new one begins with what is said from then on, if one is still wanted. */
        private fun left(now: String?, again: Long) { if (one === this) one = null; end(); if (now != null) show(now) else state = "off"; if (again > 0) this@OwnWords.again(again) }
        /** Nothing that waits leaves the phone any more. */
        fun end() { line?.drop(); line = null; live = false; held.clear(); marks.clear(); ended.complete(Unit); work.cancel() }
    }

    private companion object {
        const val MS = 40L; const val HELD_MS = 300_000L; const val DROP_MS = 60_000L
        /** Sound that comes so much later than the one before ends was said elsewhere in the call; and so it was when it is off by a quarter of a second for a second. */
        const val GAP_MS = 1_000L; const val DRIFT_MS = 250L; const val DRIFTS = 25; const val CLOCKS = 6
        const val AGAIN_MS = 20_000L; const val SOON_MS = 2_000L
        val TRIES = listOf(0L, 1_000L, 2_000L, 4_000L, 5_000L); val WAITS = setOf("busy", "unwritten")
    }
}
