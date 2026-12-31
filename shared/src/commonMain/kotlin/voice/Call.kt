package im.savy.app.voice

import im.savy.app.store.Folder
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Clock

/** Where a talk was asked for: the box of a room ([root] 0) or of a thread, or an AI chat ([room] 0); [talk] = its chat, 0 = none yet. [with] = the AI colleague of a talk that has no other place yet: what is said of one is not said under another. */
data class Spot(val company: String, val room: Int, val root: Int, val talk: Int = 0, val with: Int = 0)

/** What a call is asked for with. */
sealed interface How {
    val name: String
    /** A new talk with an AI colleague, about what stands under message [from] or in the room up to it. */
    data class About(val agent: Int, override val name: String, val from: Int) : How
    /** A new talk about nothing that stands anywhere: its chat is among the AI chats. */
    data class Plain(val agent: Int, override val name: String) : How
    /** It goes on in its chat. */
    data class On(override val name: String) : How
    /** From the AI chat the [Spot] names: [direct] = in it, else in a private one of its own that knows it and gives it the work. */
    data class Beside(override val name: String, val direct: Boolean) : How
    /** The person's own call that runs elsewhere, taken over. */
    data class Take(override val name: String, val call: Int) : How
}

enum class Step { IDLE, CALLING, LIVE }
enum class Wire { UP, LOST, DEAD }

/** The call as a screen shows it. */
data class Calling(
    val spot: Spot? = null, val step: Step = Step.IDLE, /** Whom it is with. */ val name: String = "", val call: Int = 0,
    /** Why there is none: denied | none | running (another call of the person's) | other | busy | wait | free | away | said ([message], the CRM's words). */
    val note: String = "", val message: String = "",
    /** How the last one ended, until its person goes on. [worded] = something of it stands in the chat. */
    val ended: String = "", val worded: Boolean = false,
    val wire: Wire = Wire.UP, /** Since when nobody was heard, unix ms. */ val lostAt: Long = 0,
    /** '' = it hears; held = the phone gave the sound to another call; gone. */
    val mic: String = "",
    /** The service's word, and whether her voice comes out of the speaker now. */
    val says: String = "listening", val talking: Boolean = false,
    val muted: Boolean = false, /** Speaking while muted. */ val mumbling: Boolean = false,
    val live: String = "", val sure: Int = 0, val heard: Boolean = false, /** Not a sound since the beginning. */ val still: Boolean = false,
    val news: FromVoice.Waiting? = null, val ask: FromVoice.Ask? = null, /** The answer she was cut off in. */ val cut: Long = 0,
    val seconds: Int = 0, /** It ran in an open AI chat itself. */ val direct: Boolean = false, val pace: Int = PACES[0],
) {
    val on get() = step != Step.IDLE
    /** It has the microphone; one that dropped shows only that. */
    val holds get() = on && wire != Wire.DEAD
    val broken get() = step == Step.LIVE && (wire != Wire.UP || mic.isNotEmpty())
    /** One name for what is so. */
    val view get() = when {
        step == Step.CALLING -> "join"
        step == Step.IDLE -> note.ifEmpty { if (ended.isEmpty()) "" else "over" }
        wire == Wire.LOST -> "lost"; wire == Wire.DEAD -> "dead"; mic.isNotEmpty() -> mic
        talking || says == "speaking" -> "speak"; says == "thinking" -> "think"; ask != null -> "ask"
        muted -> "muted"; still -> "mute"; else -> "listen"
    }
    companion object { /** Percent of the voice's own speed: normal, fast, slow, in the order of the taps. */ val PACES = listOf(115, 130, 100) }
}

/**
 * The person's call with an AI colleague, one on this phone. The rules of the talk are the voice service's (the CRM: docs/spec/voice.md); here is
 * what the phone does with them. It goes on while the app is out of sight. All of it happens on one dispatcher that runs one thing at a time.
 */
class Call(on: CoroutineDispatcher, private val mic: Microphone, val speaker: Speaker, private val files: Folder, /** The microphone is needed: whoever dictates stops. */ private val hush: () -> Unit, /** A call between people has the microphone. */ private val taken: () -> Boolean = { false }, private val line: (Talks, String, String) -> Line = { t, url, hello -> VoiceLine(t.site, url, hello) }) {
    private val scope = CoroutineScope(SupervisorJob() + on.limitedParallelism(1))
    private val now = MutableStateFlow(Calling(pace = files.load<Int>(PACE)?.takeIf { it in Calling.PACES } ?: Calling.PACES[0]))
    val state: StateFlow<Calling> = now
    private val loud = MutableStateFlow(0f)
    /** The person's voice, whoever's turn it is: am I heard? */
    val level: StateFlow<Float> = loud
    private val tells = MutableSharedFlow<String>(extraBufferCapacity = 4)
    /** To be said once: over (that call has ended meanwhile), still (the microphone does not start), or the CRM's own words. */
    val told: SharedFlow<String> = tells
    private var one: One? = null
    private var free: Job? = null

    private inner class One(val talks: Talks, val how: How) : Ear, Hears {
        val work = SupervisorJob(scope.coroutineContext[Job]); val on = CoroutineScope(scope.coroutineContext + work)
        val mine get() = one === this
        var open: Line? = null; var hasMic = false; var hasSpeaker = false; var rate = 24_000; var ready = false
        /** Answers whose sound has not all come out; those she was cut off in are not played on. */
        val coming = HashSet<Long>(); val dropped = HashSet<Long>()
        /** After an interruption, until the service says that it stopped. */
        var deaf: Job? = null
        var tries = 0; var late = false; var gives: Job? = null; var retry: Job? = null; var clock: Job? = null
        var direct = false; var cutRow = 0; var played = Played(0, 0); var held = false; var away = false; var gone = false
        /** ms of the microphone, when a voice was there last, and since when it is the person's turn. */
        var at = 0L; var heardAt = -QUIET_MS; var ever = false; var turnAt = 0L; var loudFor = 0f

        fun tell(by: (Calling) -> Calling) { if (mine) now.update(by) }
        fun say(frame: String) { open?.say(frame) }

        // ── the microphone ─────────────────────────────────────────────────

        override fun frame(pcm: ByteArray) { on.launch {
            if (!mine) return@launch
            val c = now.value; if (c.step == Step.LIVE && c.wire == Wire.UP && c.mic.isEmpty() && !c.muted) open?.sound(pcm)
            at += Dictation.FRAME_MS; val v = loudness(pcm); val shown = if (c.broken || c.muted) 0f else v; loud.value = shown
            loudFor = if (v > 0.45f) loudFor + 1 else maxOf(0f, loudFor - 0.25f); if (shown > LOUD) voice()
            if (c.view != "listen" && c.view != "mute") turnAt = at
            val heard = at - heardAt < QUIET_MS; val still = c.step == Step.LIVE && !ever && at - turnAt > MUTE_MS; val mumbles = c.muted && loudFor > 5
            if (c.heard != heard || c.still != still || c.mumbling != mumbles) tell { it.copy(heard = heard, still = still, mumbling = mumbles) }
        } }
        private fun voice() { heardAt = at; ever = true }
        override fun away() { on.launch { away = true; stands() } }
        override fun back() { on.launch { away = false; if (held) { held = false; speaker.resume() }; stands() } }
        override fun gone() { on.launch { gone = true; stands() } }
        override fun held(on: Boolean) { this.on.launch { held = on; stands() } }
        override fun hungUp() { on.launch { if (mine) hang() } }

        private fun stands() {
            if (!mine || now.value.wire == Wire.DEAD) return
            val why = if (gone) "gone" else if (away || held) "held" else ""; val was = now.value.mic; if (why == was) return
            tell { it.copy(mic = why, live = "", sure = 0) }; loud.value = 0f; if (why.isEmpty()) return
            // Held by another call she plays on where she stopped, or the line goes down: the service counts only what was played.
            if (why == "gone" && now.value.talking) { silence(); interrupted(); say(ToVoice.stop()) }
            speaker.chime(Chime.LOST)
        }

        /** Takes the sound up again; throws nothing: what did not work is said. */
        suspend fun revive() {
            if (held) { held = false; speaker.resume() }
            if (gone || away) { if (hasMic) mic.close(this); val why = withContext(NonCancellable) { mic.open(true, this@One) }; if (!mine) { if (why.isEmpty()) mic.close(this); return }; hasMic = why.isEmpty(); gone = !hasMic; away = false; if (!hasMic) tells.emit("still") }
            stands()
        }

        // ── the beginning ──────────────────────────────────────────────────

        suspend fun dial() {
            if (talks.boot.value?.busy == true) { talks.look(); if (!mine) return; if (talks.boot.value?.busy == true && how !is How.Take) return refuse("busy") }
            // Without a place of its own the CRM would answer with the call that runs elsewhere, whomever that is with.
            if (how is How.Plain) { talks.look(); if (!mine) return; if (talks.boot.value?.live != null) return refuse("running") }
            // Once asked for, both are waited for, whoever gave up meanwhile: else they would stay on and nobody would know.
            hasSpeaker = withContext(NonCancellable) { speaker.open(now.value.name, this@One) }
            if (!mine) { if (hasSpeaker) speaker.close(this); return }; if (!hasSpeaker) return refuse("other")
            val why = withContext(NonCancellable) { mic.open(true, this@One) }; hasMic = why.isEmpty()
            if (!mine) { if (hasMic) mic.close(this); return }; if (!hasMic) return refuse(why)
            val spot = now.value.spot!!; val ran = talks.boot.value?.live != null
            val a = talks.quiet { when (how) {
                is How.About -> talks.site.post("voice/calls", buildJsonObject { put("agent_user_id", how.agent); put("from_root", how.from); put("in_room", spot.root == 0) })
                is How.Plain -> talks.site.post("voice/calls", buildJsonObject { put("agent_user_id", how.agent) })
                is How.On -> talks.site.post("voice/calls", buildJsonObject { put("from_conversation_id", spot.talk) })
                is How.Beside -> talks.site.post("voice/calls", buildJsonObject { put("from_conversation_id", spot.talk); if (how.direct) put("mode", "direct") })
                is How.Take -> talks.site.post("voice/calls/${how.call}/ticket")
            } }
            val t = a?.takeIf { it.ok }?.read<TalkTicket>()
            // Given up while the CRM answered: else it would wait for us, and the next call would go on in it.
            if (!mine) { if (t != null && how !is How.Take && !ran) line(talks, t.url, ToVoice.hello(t.ticket)).let { l -> l.hangUp(); scope.launch { l.run { } } }; return }
            if (t == null) return when {
                how is How.Take && a?.status == 410 -> { talks.moved(spot.room, spot.talk, false); refuse(""); tells.tryEmit("over"); Unit }
                a?.code == "voice_busy" -> { talks.look(); refuse("busy") }
                a != null && a.status in 400..499 && a.code != "voice_off" -> refuse("said", a.message)
                else -> refuse("away")
            }
            direct = t.direct; talks.began(); talks.calling = t.talk; t.thread?.let { talks.put(t.talk, it) }
            tell { it.copy(call = t.call, spot = spot.copy(talk = t.talk, with = 0, root = t.thread?.let { x -> if (x.inRoom) 0 else x.root } ?: spot.root), name = t.thread?.name?.ifEmpty { null } ?: it.name) }
            connect(t)
        }

        // ── the line ───────────────────────────────────────────────────────

        fun connect(t: TalkTicket) {
            val it = line(talks, t.url, ToVoice.hello(t.ticket)); open = it
            // It outlives us by the word that says that we are gone.
            scope.launch { it.run { said -> if (open === it && mine) heard(said) }; if (open === it && mine) fell() }
        }

        private fun heard(m: FromVoice) {
            val talk = now.value.spot?.talk ?: 0
            when (m) {
                is FromVoice.Ready -> {
                    if (m.rate > 0) rate = m.rate; gives?.cancel(); late = false
                    if (!ready) { ready = true; val since = if (m.resumed && m.since > 0) maxOf(0, Clock.System.now().epochSeconds - m.since).toInt() else 0; tell { it.copy(seconds = since, worded = m.resumed) }
                        val from = kotlin.time.TimeSource.Monotonic.markNow(); clock = on.launch { while (true) { delay(1_000); if (now.value.wire == Wire.UP) tell { it.copy(seconds = since + from.elapsedNow().inWholeSeconds.toInt()) } } } }
                    turnAt = at; tell { it.copy(step = Step.LIVE, wire = Wire.UP, says = "listening", live = "", sure = 0, ask = null) }
                    if (now.value.muted) say(ToVoice.mute(true)); say(ToVoice.pace(now.value.pace)); talks.moved(now.value.spot!!.room, talk, true)
                }
                is FromVoice.State -> { if (m.s != "speaking") interruptedNoMore(); tell { it.copy(says = m.s) } }
                is FromVoice.Hearing -> { if (m.text.isNotEmpty()) voice(); tell { if (it.mic.isNotEmpty() || m.text.isEmpty()) it.copy(live = "", sure = 0) else it.copy(live = m.text, sure = sure(it.live, m.text)) } }
                is FromVoice.Heard -> { tell { it.copy(worded = true, live = "", sure = 0) }; speaker.chime(Chime.HEARD); talks.hear() }
                is FromVoice.Say -> { tell { it.copy(worded = true) }; if (deaf != null) dropped += m.id else talks.hear() }
                is FromVoice.Sound -> if (m.id !in dropped && deaf == null) { coming += m.id; tell { if (it.talking) it else it.copy(talking = true) }; speaker.play(m.id, m.pcm, rate) }
                is FromVoice.Said -> if (m.id in coming) speaker.last(m.id)
                is FromVoice.Cut -> { dropped += m.id; interruptedNoMore(); cutRow = m.messageId?.toInt() ?: 0; tell { it.copy(cut = m.id) }; silence(); talks.cut(talk, cutRow, m.id, m.heardText) }
                is FromVoice.Ask -> tell { it.copy(ask = m.takeIf { m.value.isNotEmpty() }) }
                is FromVoice.Waiting -> tell { it.copy(news = m.takeIf { m.n > 0 }) }
                is FromVoice.End -> over(m.why.ifEmpty { "bye" })
                else -> {}
            }
        }

        private fun interruptedNoMore() { deaf?.cancel(); deaf = null }
        private fun interrupted() { deaf?.cancel(); deaf = on.launch { delay(DEAF_MS); deaf = null } }

        /** Silence now; the service learns how much was heard. */
        private fun silence() {
            dropped += coming; coming.clear(); tell { it.copy(talking = false) }
            speaker.hush()?.let { say(ToVoice.played(it.id, it.ms)) }
        }

        override fun played(id: Long, ms: Long) { on.launch { if (id !in dropped && (id != played.id || ms - played.ms >= PLAYED_EVERY_MS)) { played = Played(id, ms); say(ToVoice.played(id, ms)) } } }
        override fun done(id: Long, ms: Long) { on.launch { if (coming.remove(id)) { tell { it.copy(talking = coming.isNotEmpty()) }; say(ToVoice.played(id, ms)) } } }

        private fun fell() {
            open = null; if (now.value.step == Step.CALLING) return refuse("away")
            if (now.value.wire == Wire.UP) {
                tries = 0; silence(); tell { it.copy(wire = Wire.LOST, lostAt = Clock.System.now().toEpochMilliseconds(), live = "", sure = 0, ask = null) }; loud.value = 0f; speaker.chime(Chime.LOST)
                gives?.cancel(); gives = on.launch { delay(GIVE_UP_MS); late = true }
            }
            again(TRY_AFTER_MS[minOf(tries, TRY_AFTER_MS.lastIndex)])
        }

        fun again(after: Long) {
            retry?.cancel(); retry = on.launch {
                delay(after); tries++
                val a = talks.quiet { talks.site.post("voice/calls/${now.value.call}/ticket") }
                if (!mine || now.value.wire != Wire.LOST || open != null) return@launch
                val t = a?.takeIf { it.ok }?.read<TalkTicket>()
                if (t != null) connect(t) else if (a?.status == 410 || a?.status == 404 || late) die() else on.launch { again(TRY_AFTER_MS[minOf(tries, TRY_AFTER_MS.lastIndex)]) }
            }
        }

        /** The service gave the call up: its page still says so. */
        private fun die() { rest(); tell { it.copy(direct = direct, wire = Wire.DEAD, talking = false) }; moved(false) }

        // ── what the person does ───────────────────────────────────────────

        /** She falls silent at once; what she had started to do goes on. */
        fun interrupt() { if (now.value.step != Step.LIVE || now.value.view != "speak") return; interrupted(); silence(); tell { it.copy(says = "listening") }; say(ToVoice.stop()) }
        fun goOn(id: Long) { dropped -= id; interruptedNoMore(); tell { it.copy(cut = 0) }; talks.cut(now.value.spot?.talk ?: 0, cutRow, 0, ""); say(ToVoice.goOn(id)) }
        fun hang() {
            if (now.value.step == Step.CALLING) { if (how !is How.Take) { open?.hangUp(); open = null }; return refuse("") }
            if (now.value.wire == Wire.DEAD) { end(); now.update { Calling(pace = it.pace) }; return }
            open?.hangUp(); open = null; over("bye")
        }

        // ── the end ────────────────────────────────────────────────────────

        private fun moved(live: Boolean) { val s = now.value.spot ?: return; if (s.talk > 0) talks.moved(s.room, s.talk, live) }
        private fun over(why: String) {
            val was = now.value; end(); moved(false)
            now.value = Calling(was.spot, name = was.name, call = was.call, ended = why, worded = was.worded, direct = direct, seconds = was.seconds, pace = was.pace)
        }
        fun refuse(why: String, message: String = "") { val was = now.value; end(); now.value = Calling(was.spot.takeIf { why.isNotEmpty() }, name = was.name, note = why, message = message, pace = was.pace); if (was.spot?.talk ?: 0 > 0) moved(false) }

        /** Microphone, speaker and line go; what is shown stays. */
        fun rest() {
            loud.value = 0f; if (hasMic) { hasMic = false; mic.close(this) }; if (hasSpeaker) { hasSpeaker = false; speaker.close(this) }
            open?.drop(); open = null; coming.clear(); talks.calling = 0; retry?.cancel(); gives?.cancel(); clock?.cancel(); deaf?.cancel()
        }
        private fun end() { rest(); one = null; work.cancel() }
    }

    // ── from the screen ────────────────────────────────────────────────────

    /** One person has one call: while one runs here nothing begins. */
    fun begin(talks: Talks, spot: Spot, how: How) { scope.launch { start(talks, spot, how) } }
    private suspend fun start(talks: Talks, spot: Spot, how: How) {
        if (now.value.on && now.value.wire != Wire.DEAD || taken()) return
        free?.cancel(); one?.let { it.rest(); it.work.cancel() }; hush()
        val name = how.name
        last = Wish(talks, spot, how); val it = One(talks, how); one = it; now.value = Calling(spot, Step.CALLING, name, pace = now.value.pace); it.dial()
    }
    private class Wish(val talks: Talks, val spot: Spot, val how: How)
    /** What was asked for last: a line that came free, or a second try, goes on with it. */
    private var last: Wish? = null

    fun interrupt() { scope.launch { one?.interrupt() } }
    fun goOn(id: Long) { scope.launch { one?.goOn(id) } }
    fun mute() { scope.launch { val it = one ?: return@launch; it.tell { c -> c.copy(muted = !c.muted, mumbling = false) }; it.say(ToVoice.mute(now.value.muted)) } }
    /** Holds from the next sentence, and for the next call. */
    fun faster() { scope.launch { val p = Calling.PACES.let { it[(it.indexOf(now.value.pace) + 1) % it.size] }; now.update { it.copy(pace = p) }; files.save(PACE) { p }; one?.say(ToVoice.pace(p)) } }
    /** The news that waits, now. */
    fun tell() { scope.launch { val it = one ?: return@launch; it.interrupt(); it.tell { c -> c.copy(news = null) }; it.say(ToVoice.tell()) } }
    fun answer(yes: Boolean) { scope.launch { val ask = now.value.ask ?: return@launch; one?.tell { it.copy(ask = null) }; one?.say(ToVoice.answer(ask.id, yes)) } }
    fun hang() { scope.launch { one?.hang() } }
    /** The person read what was in the way, or how it ended. */
    fun calm() { scope.launch { if (!now.value.on) { free?.cancel(); now.update { Calling(pace = it.pace) } } } }
    /** The microphone was refused before anything began. */
    fun refused(talks: Talks, spot: Spot, /** What was asked for; null = what was asked for last. */ how: How?) { scope.launch { if (!now.value.on) { if (how != null) last = Wish(talks, spot, how); now.update { Calling(spot, name = how?.name ?: it.name, note = "denied", pace = it.pace) } } } }
    /** Signed out there: its call ends with it. */
    fun leave(talks: Talks) { scope.launch { if (one?.talks === talks) one?.hang() else if (last?.talks === talks) now.update { Calling(pace = it.pace) }; if (last?.talks === talks) { last = null; free?.cancel() } } }

    /** The way on that the line offers. */
    fun mend() { scope.launch {
        val c = now.value; val l = last ?: return@launch
        when (c.view) {
            "busy" -> tellMe(l)
            "lost" -> one?.again(0)
            "gone", "held" -> one?.revive()
            "dead" -> start(l.talks, c.spot!!, on(l, c))
            "over" -> if (c.ended == "taken_over") start(l.talks, c.spot!!, How.Take(c.name, c.call)) else start(l.talks, c.spot!!, on(l, c))
            // Its chat is there already: it goes on in it.
            "free", "denied", "none", "running", "other", "away", "said" -> if ((l.how is How.About || l.how is How.Plain) && c.spot?.talk ?: 0 > 0) start(l.talks, c.spot!!, How.On(c.name)) else start(l.talks, l.spot, l.how)
        }
    } }

    /** On in its chat; one with a session of its own is asked for as such. */
    private fun on(l: Wish, c: Calling): How = if (c.direct || (l.how as? How.Beside)?.direct == true) How.Beside(c.name, true) else How.On(c.name)

    /** Asks until a line is free, then says so: nobody is called by itself. */
    private fun tellMe(l: Wish) {
        now.update { it.copy(note = "wait") }; free?.cancel()
        free = scope.launch { while (true) { delay(FREE_EVERY_MS); if (l.talks.look() && l.talks.boot.value?.busy == false) { now.update { if (it.note == "wait") it.copy(note = "free") else it }; return@launch } } }
    }

    private companion object {
        /** The service holds a dropped call for 30 s; a try begun inside them has had its answer. */
        const val GIVE_UP_MS = 40_000L
        val TRY_AFTER_MS = listOf(0L, 1_000L, 2_000L, 4_000L, 5_000L)
        const val PLAYED_EVERY_MS = 500L
        const val DEAF_MS = 2_000L
        const val FREE_EVERY_MS = 10_000L
        const val QUIET_MS = 1_500L
        const val MUTE_MS = 8_000L
        const val PACE = "pace.json"
    }
}
