package im.savy.app.voice

import im.savy.app.net.Site
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A box somebody writes in: the organization's address, the box's name there, and the message being changed in it, 0 = a new one. */
data class Box(val company: String, val place: String, val edit: Int = 0)

/** Dictation as the line under a box shows it. [note] = what ended it or kept it from beginning, once [stage] is IDLE; '' = nothing to say. */
data class Dictating(
    val box: Box? = null, val stage: Stage = Stage.IDLE, val full: Boolean = false, val ending: Boolean = false, val note: String = "", val message: String = "",
    /** Seconds of speech no text came of. */
    val unheard: Int = 0,
    /** A voice is measured now; ever = since the beginning; [mute] = not a sound for so long that it may be the wrong microphone. */
    val heard: Boolean = false, val ever: Boolean = false, val mute: Boolean = false, val seconds: Int = 0,
    val live: String = "", val sure: Int = 0,
) { val runs get() = stage != Stage.IDLE }

/** A finished sentence on its way into a box. */
data class Spoken(val n: Long, val box: Box, val text: String)

/** The one microphone of the phone, for dictating into any box of any organization: a new dictation ends the one before, whose last words still come into their own box. */
class Speech(on: CoroutineDispatcher, private val mic: Microphone, /** A call has the microphone. */ private val taken: () -> Boolean = { false }) {
    private val scope = CoroutineScope(SupervisorJob() + on.limitedParallelism(1))
    private val now = MutableStateFlow(Dictating())
    val state: StateFlow<Dictating> = now
    private val loud = MutableStateFlow(0f)
    val level: StateFlow<Float> = loud
    private val words = MutableStateFlow<List<Spoken>>(emptyList())
    /** Said, and in no box yet: whoever draws the boxes puts them there and says [taken]. */
    val spoken: StateFlow<List<Spoken>> = words
    fun taken(one: Spoken) = words.update { it - one }

    private inner class Run(val site: Site, val box: Box) : Writes {
        val ended = CompletableDeferred<Boolean>()
        /** ms of the microphone since the line stood, and when a voice was there last. */
        var at = 0L; var heardAt = -QUIET_MS; var ever = false; var padded = false
        val dictation = Dictation(scope, mic, ::ticket, { t, from, n -> VoiceLine(site, t.url, ToVoice.hello(t.ticket, from, n)) }, this)
        val mine get() = run === this
        fun tell(by: (Dictating) -> Dictating) { if (mine) now.update(by) }

        private suspend fun ticket(name: String): Asked = try {
            val a = site.post("voice/dictations", buildJsonObject { if (name.isNotEmpty()) put("dictation", name) })
            Asked(if (a.ok) a.read<DictationTicket>() else null, a.status, a.code, a.message)
        } catch (e: CancellationException) { throw e } catch (_: Exception) { Asked(null) }

        override fun stands(at: Stage, full: Boolean, off: Boolean) { if (at == Stage.PAUSED) padded = true; if (at != Stage.IDLE) tell { it.copy(stage = at, full = full, ending = it.ending || off) } }
        override fun live(text: String, sure: Int) { if (text.isNotEmpty()) voice(); tell { it.copy(live = text, sure = sure) } }
        override fun sentence(text: String) { padded = false; if (text.isNotBlank()) { voice(); words.update { it + Spoken(++count, box, text.trim()) } }; tell { it.copy(live = "", sure = 0) } }
        private fun voice() { heardAt = at; ever = true }
        override fun level(loud: Float) {
            if (!mine) return
            this@Speech.loud.value = loud; at += Dictation.FRAME_MS; if (loud > LOUD) voice()
            val heard = ever && at - heardAt < QUIET_MS; val mute = !ever && at > MUTE_MS; val s = (at / 1000).toInt()
            now.value.let { if (it.heard != heard || it.ever != ever || it.mute != mute || it.seconds != s) now.value = it.copy(heard = heard, ever = ever, mute = mute, seconds = s) }
        }
        override fun over(why: String, unheard: Long, began: Boolean, message: String) {
            // The silence put behind the last word when the phone took the microphone was said by nobody.
            val left = maxOf(0L, unheard - if (padded) Dictation.PAD_MS else 0); val lost = began && left > UNHEARD_MS; val seconds = if (lost) (left / 1000).toInt() else 0
            // Of one that another took the place of: said in the line of that one.
            if (!mine) { if (lost) now.update { it.copy(unheard = it.unheard + seconds) }; ended.complete(!lost); return }
            val before = now.value.unheard
            val note = when { !began -> why; why == "finish" -> if (lost || before > 0) "unheard" else ""; why == "silence" && !ever -> "unsaid"; else -> why }
            run = null; loud.value = 0f; now.value = Dictating(box, note = note, message = message, unheard = before + seconds)
            ended.complete(began && !lost && note != "error" && note != "refused")
        }
    }

    private var run: Run? = null
    private var count = 0L
    private var waiting: Job? = null

    fun start(site: Site, box: Box) { scope.launch {
        if (taken()) { now.value = Dictating(box, note = "call"); return@launch }
        waiting?.cancel(); run?.dictation?.stop()
        val it = Run(site, box); run = it; now.value = Dictating(box, Stage.ASKING); it.dictation.start()
    } }

    /** The person's Stop, or they leave the box: what was said still comes. */
    fun stop() { scope.launch { end() } }
    private fun end(): Run? { val r = run ?: return null; r.tell { it.copy(ending = true) }; r.dictation.stop(); return r }

    /** Before the text goes out: the last words first. false = some are missing, the person decides. */
    suspend fun finish(): Boolean {
        val whole = CompletableDeferred<CompletableDeferred<Boolean>?>(); scope.launch { whole.complete(end()?.ended) }
        val fine = whole.await()?.await() ?: true
        withTimeoutOrNull(2_000) { words.first { it.isEmpty() } }
        return fine
    }

    /** The last words are left out. */
    fun drop() { scope.launch { run?.let { it.dictation.cancel(); run = null; loud.value = 0f; now.value = Dictating(); it.ended.complete(false) } } }
    /** The person read what was in the way. */
    fun calm() { scope.launch { waiting?.cancel(); if (run == null) now.value = Dictating() } }
    /** The microphone was refused before anything began. */
    fun refused(box: Box, why: String) { scope.launch { if (run == null) now.value = Dictating(box, note = why) } }

    /** Asks until a place is free, then says so: the microphone never starts by itself. */
    fun tellMe(site: Site) { scope.launch {
        val box = now.value.box; waiting?.cancel(); if (run != null) return@launch
        now.value = Dictating(box, note = "wait")
        waiting = launch {
            repeat(FREE_TRIES) {
                delay(FREE_MS); val boot = try { site.get("voice/dictations").read<DictationBoot>() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
                if (boot != null && boot.offered && !boot.busy) { now.value = Dictating(box, note = "free"); return@launch }
            }
            now.value = Dictating(box, note = "voice_busy")
        }
    } }

    private companion object { const val QUIET_MS = 1_500L; const val MUTE_MS = 8_000L; const val UNHEARD_MS = 1_000L; const val FREE_MS = 5_000L; const val FREE_TRIES = 120 }
}

/** What the CRM says of dictation for this person now. */
@Serializable data class DictationBoot(val offered: Boolean = false, val busy: Boolean = false)

/** [said] between [before] and [after], with the spaces a hand would type. */
fun spaced(before: String, said: String, after: String): Pair<String, String> =
    ((if (before.isNotEmpty() && !before.last().isWhitespace() && before.last() !in "(„“\"'[") " " else "") + said) to (if (after.isNotEmpty() && !after.first().isWhitespace() && after.first() !in ".,;:!?)”\"]") " " else "")
