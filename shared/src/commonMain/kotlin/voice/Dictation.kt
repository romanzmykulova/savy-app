package im.savy.app.voice

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

@Serializable data class DictationTicket(val dictation: String = "", val url: String = "", val ticket: String = "")
/** The CRM's answer to who wants to dictate: a ticket, or its refusal ([status] 0 = there was no answer). */
class Asked(val ticket: DictationTicket?, val status: Int = 0, val code: String = "", val message: String = "")

/** Where a dictation stands. LOST = the line is down, the microphone goes on; PAUSED = the phone took the microphone. */
enum class Stage { IDLE, ASKING, STARTING, LISTENING, PAUSED, LOST, FINISHING }

/** Who is told what comes of a dictation. */
interface Writes {
    /** [full] = the line is down so long that the microphone stopped; [off] = it listens no more, whatever ended it. */
    fun stands(at: Stage, full: Boolean, off: Boolean)
    /** The sentence being spoken, whole and anew each time, '' = none is; its first [sure] characters stood there before too. */
    fun live(text: String, sure: Int)
    /** A finished sentence: it takes the place of the live one. */
    fun sentence(text: String)
    fun level(loud: Float)
    /** `finish`, `silence`, `limit`, `taken_over`, `mic`, `error`, `refused`; [began] false = it did not begin, [why] is then the microphone's or the CRM's code. [unheard] = ms of sound no text came of. */
    fun over(why: String, unheard: Long, began: Boolean, message: String)
}

/**
 * One dictation: a person speaks, their words come back as text (the CRM: docs/spec/voice.md § "Dictation").
 *
 * Every frame is kept until the service said that it is done with it, and is sent again on a new line: a cut line loses no word and
 * doubles none. It tries again as long as the person speaks and gives up by time alone, so [stop] always comes to an end.
 * All of it happens on [scope], whose dispatcher runs one thing at a time.
 */
class Dictation(private val scope: CoroutineScope, private val mic: Microphone, private val ask: suspend (String) -> Asked, private val line: (DictationTicket, Long, Int) -> Line, private val to: Writes) {
    private val work = SupervisorJob(scope.coroutineContext[Job]); private val on = CoroutineScope(scope.coroutineContext + work)
    private var stage = Stage.IDLE; private var isFull = false; private var isOff = false; private var over = false
    private val held = ArrayDeque<ByteArray>()
    /** Places in the sound, in ms since the beginning: where [held] begins, what the service is done with, what the line took. */
    private var base = 0L; private var done = 0L; private var cursor = 0L
    private var n = 0; private var longest = 0L; private var name = ""; private var draft = ""
    private var open: Line? = null; private var live = false; private var begun = false
    private var hasMic = false; private var taking = false; private var paused = false
    /** '' = nobody asked for the end; [stopped] = no sound comes any more, [asked] = the service knows it. */
    private var stopping = ""; private var stopped = false; private var asked = false
    private var tries = 0; private var waits = 0L; private var locked = 0L
    private var retry: Job? = null; private var pumps: Job? = null; private var tail: Job? = null; private var patience: Job? = null

    private val end get() = base + held.size * FRAME_MS

    fun start() { on.launch { begin() } }
    /** What was said is still heard to its end. */
    fun stop() { on.launch { stop("finish") } }
    /** At once: nothing more comes. */
    fun cancel() { on.launch { if (!over) { open?.hangUp(); open = null; clean() } } }

    private fun show() {
        val now = when {
            over -> Stage.IDLE; !hasMic && stopping.isEmpty() && !begun -> Stage.ASKING; begun && !live -> Stage.LOST; stopping.isNotEmpty() -> Stage.FINISHING
            !live -> Stage.STARTING; paused -> Stage.PAUSED; else -> Stage.LISTENING
        }
        val off = stopping.isNotEmpty(); if (now != stage || off != isOff) { stage = now; isOff = off; to.stands(now, isFull, off) }
    }

    private fun hearing(text: String) { val sure = sure(draft, text); draft = text; to.live(text, sure) }

    // ── the microphone ─────────────────────────────────────────────────────

    private val ear = object : Ear {
        override fun frame(pcm: ByteArray) { on.launch { if (taking && !paused) { to.level(loudness(pcm)); take(pcm) } } }
        override fun away() { on.launch {
            if (!taking || paused) return@launch
            // The last sentence is then over, a short one too.
            repeat(PAUSE_FRAMES) { take(ByteArray(VoiceLine.FRAME_BYTES)) }
            if (!taking) return@launch
            paused = true; to.level(0f); if (locked > 0 && stopping.isEmpty()) giveUpIn(locked); show()
        } }
        override fun back() { on.launch { if (paused) { paused = false; if (locked > 0 && stopping.isEmpty()) giveUpIn(0); show() } } }
        override fun gone() { on.launch { if (taking) { stop("mic"); closeMic() } } }
    }

    private suspend fun begin() {
        // The first word may come before the line stands.
        taking = true; stage = Stage.ASKING; to.stands(stage, false, false)
        // Once asked for, it is waited for, whoever gave up meanwhile: else it would stay on and nobody would know.
        val why = withContext(NonCancellable) { mic.open(false, ear) }
        if (over) { if (why.isEmpty()) mic.close(ear); return }
        if (why.isNotEmpty()) return finish(why, false)
        hasMic = true; show(); giveUpIn(GIVE_UP_MS); connect()
    }

    private fun take(pcm: ByteArray) {
        if (!taking) return
        held.addLast(pcm)
        if (longest > 0 && end >= longest) { stop("limit"); closeMic(); return }
        if (end - done >= HELD_MS) { isFull = true; stop("full"); closeMic(); return }
        pump()
    }

    private fun closeMic() {
        tail?.cancel(); taking = false; to.level(0f)
        if (hasMic) { hasMic = false; mic.close(ear) }
        if (stopping.isNotEmpty() && !stopped) { stopped = true; pump() }
        show()
    }

    private fun stop(why: String) {
        if (over) return
        if (stopping.isNotEmpty()) { if (why != "full" && waits > GIVE_UP_MS) giveUpIn(GIVE_UP_MS); return }
        // The microphone was not given yet: nothing was said.
        if (!hasMic) return finish("finish", true)
        stopping = if (why == "full") "finish" else why
        giveUpIn(if (why == "full") FULL_GIVE_UP_MS else GIVE_UP_MS)
        // The last word is still on its way when the person taps.
        val left = if (paused) 0 else TAIL_MS; tail = on.launch { delay(left); tail = null; closeMic() }
        show()
    }

    // ── the line ───────────────────────────────────────────────────────────

    private fun pump() {
        pumps?.cancel(); val to = open; if (!live || to == null) return
        while (cursor < end) {
            val at = ((cursor - base) / FRAME_MS).toInt(); val from = ((cursor - base) % FRAME_MS).toInt() * BYTES_MS
            if (!to.sound(if (from > 0) held[at].copyOfRange(from, held[at].size) else held[at])) { pumps = on.launch { delay(PUMP_MS); pump() }; return }
            cursor = base + (at + 1) * FRAME_MS
        }
        if (stopped && !asked) { asked = true; to.say(ToVoice.finish()) }
    }

    private fun confirmed(ms: Long) {
        if (ms > done) { done = ms; tries = 0; if (waits > 0) giveUpIn(waits) }
        while (held.isNotEmpty() && base + FRAME_MS <= done) { held.removeFirst(); base += FRAME_MS }
    }

    /** 0 = not at all. Every confirmed sound begins the time anew. */
    private fun giveUpIn(ms: Long) { patience?.cancel(); waits = ms; patience = if (ms > 0) on.launch { delay(ms); finish("error", true) } else null }

    private suspend fun connect() {
        val got = ask(name); if (over) return
        val ticket = got.ticket
        if (ticket == null) {
            val no = got.status in 400..499 && got.status != 408 && got.status != 429
            when {
                !begun -> finish(if (no) got.code.ifEmpty { "other" } else "voice_away", false, got.message)
                no && got.code != "voice_busy" -> finish(if (got.code == "voice_over") "taken_over" else "refused", true)
                else -> again()
            }
            return
        }
        name = ticket.dictation; asked = false
        val mine = line(ticket, done, n); open = mine
        // It outlives us by the word that says that we are gone.
        scope.launch { mine.run { said -> if (open === mine) heard(said, mine) }; if (!over && open === mine) down() }
    }

    private fun heard(said: FromVoice, from: Line) {
        when (said) {
            is FromVoice.Ready -> {
                begun = true; live = true
                if (stopping.isEmpty() && !(paused && locked > 0)) { locked = maxOf(GIVE_UP_MS, 2 * said.silence); giveUpIn(if (paused) locked else 0) }
                longest = said.longest; cursor = done; show(); pump()
            }
            is FromVoice.Hearing -> hearing(said.text)
            is FromVoice.Sentence -> { draft = ""; if (said.n > n) { n = said.n; to.sentence(said.text) }; confirmed(said.done) }
            is FromVoice.Done -> confirmed(said.done)
            is FromVoice.End -> if (said.why == "error" || said.why == "shutdown") { from.drop(); down() } else finish(if (stopping.isNotEmpty() && said.why == "finish") stopping else said.why, true)
            else -> {}
        }
    }

    private fun down() {
        // What was said is held: also a line that was never ready is a dropped one like any other.
        open = null; live = false; begun = true; pumps?.cancel(); hearing(""); show(); again()
    }

    private fun again() { retry?.cancel(); val after = TRY_AFTER_MS[minOf(tries++, TRY_AFTER_MS.lastIndex)]; retry = on.launch { delay(after); connect() } }

    // ── its end ────────────────────────────────────────────────────────────

    private fun finish(why: String, began: Boolean, message: String = "") { if (over) return; val left = maxOf(0L, end - done); clean(); to.over(why, left, began, message) }

    private fun clean() {
        over = true; taking = false; if (hasMic) { hasMic = false; mic.close(ear) }
        open?.drop(); open = null; held.clear(); show(); work.cancel()
    }

    companion object {
        const val FRAME_MS = 40L
        const val BYTES_MS = 32
        /** Sound that waits to be confirmed, 3.8 MB: with more the microphone stops. */
        const val HELD_MS = 120_000L
        const val TAIL_MS = 300L
        const val PAUSE_FRAMES = 55
        const val PAD_MS = PAUSE_FRAMES * FRAME_MS
        private const val PUMP_MS = 50L
        /** Nobody speaks into it any more, or it never began, and so long nothing is confirmed. */
        private const val GIVE_UP_MS = 60_000L
        /** The same when the microphone stopped because too much waits: the person did not ask for the end. */
        private const val FULL_GIVE_UP_MS = 600_000L
        private val TRY_AFTER_MS = listOf(0L, 1_000L, 2_000L, 4_000L, 5_000L)
    }
}

/** How many characters of [now] stood in the draft before too; a word counts when it is whole in both, and no sign is cut in two. */
fun sure(before: String, now: String): Int {
    var i = 0; while (i < minOf(before.length, now.length) && before[i] == now[i]) i++
    if (i > 0 && now[i - 1].isHighSurrogate()) i--
    fun inWord(t: String) = i < t.length && t[i].isLetterOrDigit()
    if (inWord(before) || inWord(now)) while (i > 0 && before[i - 1].isLetterOrDigit()) i--
    while (i > 0 && before[i - 1] == ' ') i--
    return i
}
