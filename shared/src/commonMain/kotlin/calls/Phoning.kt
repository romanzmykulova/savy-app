package im.savy.app.calls

import im.savy.app.Space
import im.savy.app.net.Answer
import im.savy.app.voice.LOUD
import im.savy.app.voice.ToVoice
import im.savy.app.voice.VoiceLine
import im.savy.app.voice.Way
import im.savy.app.voice.Ways
import im.savy.app.voice.loudness
import kotlinx.coroutines.CancellationException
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
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.time.TimeSource

/** What the person asked for: to call in a room, whom to ring at there ([ring]), or to join the [call] that runs. [sure] = out of another one first. */
data class Want(val room: Int, val call: Int = 0, val ring: List<Int> = emptyList(), val written: Boolean = true, val sure: Boolean = false, val direct: Boolean = false, val title: String = "", /** It rang here. */ val answers: Boolean = false)

/** IDLE = no call and nothing to say, JOIN = on the way, LIVE = in it, NOTE = why there is none or how it ended: [InCall.note]. */
enum class At { IDLE, JOIN, LIVE, NOTE }

/** The call this phone holds, as every page shows it. */
data class InCall(
    val at: At = At.IDLE, val note: String = "", val company: String = "", val want: Want = Want(0), val id: Int = 0, val me: Int = 0,
    val call: TeamCall? = null, /** The line is down and comes back by itself. */ val lost: Boolean = false, /** `gone` = the microphone is, `held` = another call has the sound. */ val mic: String = "",
    val muted: Boolean = false, /** Not a sound since the beginning. */ val still: Boolean = false, /** I speak and am muted. */ val mumbling: Boolean = false, val seconds: Int = 0,
    /** By their ids: who speaks now, whose microphone is off. */ val speaks: Set<Int> = emptySet(), val mutes: Set<Int> = emptySet(),
    /** My own line of the transcript: the states of [OwnWords]. */ val text: String = "off",
    /** The CRM's sentence of a refusal, and when one may call again. */ val why: String = "", val until: String = "", /** The place of this phone's pass. */ val place: Int = 0,
) {
    val on get() = at == At.JOIN || at == At.LIVE
    val room get() = call?.room ?: want.room
    val title get() = call?.title?.ifEmpty { null } ?: want.title
    val direct get() = call?.direct ?: want.direct
    val pair get() = call?.pair ?: direct
    val others get() = call?.people.orEmpty().filter { it.id != me }
    val rung get() = others.filter { it.state == "rung" }
    val there get() = others.filter { it.here }
    /** One name for what is so; the words follow from it. */
    val view get() = when {
        at == At.NOTE -> note; at == At.IDLE -> ""; at == At.JOIN -> "join"
        lost -> "lost"; mic.isNotEmpty() -> mic
        there.isEmpty() && others.none { it.state == "lost" } -> if (rung.isNotEmpty()) "ring" else "alone"
        muted -> "muted"; still -> "mute"; else -> "heard"
    }

    /** Do the words of this person arrive: yes, no, or soon, for a line needs a moment to begin. Of my own line this phone knows first. */
    fun lineOf(c: TeamCall, p: Caller): String {
        if (at == At.LIVE && c.id == id && p.id == me && c.place == place) return when (text) { "written", "lost" -> "yes"; "unwritten", "busy" -> "no"; else -> "soon" }
        if (p.written) return "yes"
        return if (ms(c.answered ?: c.started) + c.seconds * 1000L - ms(p.came ?: c.started) > SILENT_MS) "no" else "soon"
    }
    /** What is so of the writing of a call, whatever the switch asks for: off, soon, on, some, none. */
    fun writes(c: TeamCall): String {
        if (!c.written) return "off"
        val all = if (c.state == "ringing") emptyList() else c.people.filter { it.state == "in" }.map { lineOf(c, it) }
        return if ("no" in all) (if (all.all { it == "no" }) "none" else "some") else if ("yes" in all) "on" else "soon"
    }
    private companion object { const val SILENT_MS = 15_000L }
}

/**
 * The call between people this phone holds, one for all organizations (the CRM: docs/spec/calls.md § "What the page and the phone app do"). The
 * CRM says who may, who is in it and how it ended; the media server carries the sound ([Media]). It goes on while the app is out of sight.
 * All of it happens on one dispatcher that runs one thing at a time.
 */
class Phoning(on: CoroutineDispatcher, val media: Media, /** The microphone is needed: whoever dictates or talks with an AI colleague stops. */ private val hush: () -> Unit) {
    private val scope = CoroutineScope(SupervisorJob() + on.limitedParallelism(1))
    private val now = MutableStateFlow(InCall())
    val state: StateFlow<InCall> = now
    private val loud = MutableStateFlow(0f)
    val level: StateFlow<Float> = loud
    val ways: StateFlow<Ways> = media.ways
    private val began = TimeSource.Monotonic.markNow()
    private val clock = { began.elapsedNow().inWholeMilliseconds }
    private var one: One? = null
    private var space: Space? = null
    /** I left it and the CRM does not know yet: nobody is in two calls. */
    private var parting: Job? = null

    private inner class One(val space: Space, val want: Want) : Hears {
        val work = SupervisorJob(scope.coroutineContext[Job]); val on = CoroutineScope(scope.coroutineContext + work)
        val mine get() = one === this
        val me = space.now.value.about.person.id
        var id = want.call; var place = 0; var words: OwnWords? = null
        var stood = false; var tries = 0; var lostAt = 0L; var from = 0L; var ever = false; var loudFor = 0f
        /** When I last changed something of it: what was asked for before that says the old. */
        var touched = -1L
        var looks: Job? = null; var again: Job? = null; var ticks: Job? = null; var rings: Job? = null

        fun tell(by: (InCall) -> InCall) { if (mine) now.update(by) }

        // ── the way in ─────────────────────────────────────────────────────

        suspend fun begin() {
            parting?.join(); if (!mine) return
            // Asked for, the phone's call is waited for, whoever gave up meanwhile: else it would stay and nobody would know.
            val may = withContext(NonCancellable) { media.open(want.title, want.answers, !want.direct, this@One) }
            if (!mine) { if (may) media.close(this); return }
            if (!may) return refuse("phone")
            val a = withContext(NonCancellable) { asked { space.site.post(if (want.call > 0) "calls/${want.call}/join" else "rooms/${want.room}/calls", buildJsonObject {
                if (want.call == 0) { put("written", want.written); put("ring", JsonArray(want.ring.map(::JsonPrimitive))) }; if (want.sure) put("sure", true)
            }) } }
            val got = a?.takeIf { it.ok }?.read<Entered>()
            // Given up while the CRM answered: nobody is left ringing.
            if (!mine) { if (got != null) { val s = this@Phoning.scope.launch { leave(space, got.call.id, got.pass.place) }; if (parting?.isActive != true) parting = s }; return }
            if (got == null) return refused(a)
            id = got.call.id; place = got.pass.place; tell { it.copy(id = id, place = place) }; take(got.call, a.met())
            if (got.rests.isNotEmpty()) tells.tryEmit("rests" to got.rests); space.rings.look()
            connect(got.pass)
        }

        fun refused(a: Answer?) {
            val data = (a?.json as? kotlinx.serialization.json.JsonObject)?.get("data") as? kotlinx.serialization.json.JsonObject
            fun said(name: String) = runCatching { data?.get(name)?.jsonPrimitive?.contentOrNull }.getOrNull().orEmpty()
            when {
                a == null || a.status >= 500 || a.status == 408 -> refuse("away")
                a.code == "crm_call_elsewhere" -> refuse("busy", runCatching { data!!.getValue("call").jsonObject.getValue("title").jsonPrimitive.content }.getOrDefault(""))
                a.code == "crm_call_rest" -> { tell { it.copy(until = said("until")) }; if (want.direct) refuse("rest") else refuse("refused", a.message) }
                a.code == "crm_call_full" -> refuse("full"); a.code == "crm_call_over" -> refuse("over")
                else -> refuse("refused", a.message)
            }
        }

        fun take(c: TeamCall, people: Map<Int, im.savy.app.rooms.Person>, askedAt: Long = Long.MAX_VALUE) {
            if (!mine || askedAt < touched) return
            space.chat.names(people); val was = now.value.call
            if (was != null && now.value.at == At.LIVE) {
                val a = was.people.filter { it.id != me && it.here }.map { it.id }; val b = c.people.filter { it.id != me && it.here }.map { it.id }
                if (b.any { it !in a }) media.sound(Signal.CAME) else if (a.any { it !in b } && !c.over) media.sound(Signal.LEFT)
            }
            if (was == null || was.answered != c.answered) from = clock() - c.seconds * 1000L
            tell { it.copy(call = c) }; count(); words?.sync(c, place); space.chat.change(c.room, c.message) { it.copy(call = c) }; ringTone()
        }
        private fun count() = tell { it.copy(seconds = if (it.call?.answered != null) ((clock() - from) / 1000).toInt().coerceAtLeast(0) else 0) }

        /** What the caller hears while it rings at the others. */
        private fun ringTone() {
            if (now.value.at != At.LIVE || now.value.view != "ring") { rings?.cancel(); rings = null; return }
            if (rings == null) rings = on.launch { while (true) { media.sound(Signal.WAIT); delay(WAIT_MS) } }
        }

        // ── the line ───────────────────────────────────────────────────────

        suspend fun connect(pass: Pass) {
            place = pass.place; tell { it.copy(place = place) }
            val how = media.connect(pass.url, pass.token, now.value.muted); if (!mine) return
            if (how == "no") {
                // It never stood: the network here does not let it through.
                if (!stood && ++tries > FIRST_TRIES) { val i = id; val p = place; val s = space; scope.launch { leave(s, i, p) }; return refuse("unreached") }
                return later()
            }
            stood = true; lostAt = 0; tries = 0; tell { it.copy(at = At.LIVE, lost = false, mic = if (how == "mic") "gone" else if (it.mic == "held") "held" else "") }
            if (ticks == null) ticks = on.launch { while (true) { delay(1_000); if (!now.value.lost) count() } }
            if (words == null) words = OwnWords(on, clock, ::ticket, { t, from -> VoiceLine(space.site, t.url, ToVoice.hello(t.ticket, from, 0)) }) { s -> tell { it.copy(text = s) } }
            ringTone(); look()
        }
        private suspend fun ticket(place: Int, name: String): TicketAnswer { val a = asked { space.site.post("calls/$id/line", buildJsonObject { put("place", place); if (name.isNotEmpty()) put("line", name) }) }; return TicketAnswer(a?.takeIf { it.ok }?.read<LineTicket>(), a?.status ?: 0, a?.code.orEmpty()) }

        /** The call as the CRM has it. It is what makes the caller hear "answered", and me be in it. */
        fun look() { looks?.cancel(); looks = on.launch { while (true) {
            if (now.value.lost) return@launch
            val at = clock(); val a = asked { space.site.get("calls/$id") }; val c = a?.takeIf { it.ok }?.read<TeamCall>()
            if (c != null) { if (c.over) return@launch ended(c); take(c, a.met(), at) } else if (a?.status == 404) return@launch stop("out")
            val s = now.value; delay(if (s.rung.isNotEmpty() || s.call?.state == "ringing") LOOK_RINGING_MS else LOOK_MS)
        } } }

        fun lineFell() {
            if (now.value.lost || now.value.at != At.LIVE) return
            tell { it.copy(lost = true, speaks = emptySet()) }; loud.value = 0f; lostAt = clock(); tries = 0; ringTone(); media.sound(Signal.LOST)
        }
        fun later() { if (lostAt == 0L) lostAt = clock(); again?.cancel(); again = on.launch { delay(TRIES[minOf(tries, TRIES.lastIndex)]); back() } }

        /** Whose end it was the CRM says; a new pass only when the place is still this phone's. */
        suspend fun back() {
            val a = asked { space.site.get("calls/$id") }; val c = a?.takeIf { it.ok }?.read<TeamCall>()
            if (c != null) {
                if (c.over) return ended(c)
                if (c.me !in HOLDS) { tell { it.copy(call = c) }; return stop("parted") }
                // The two would throw each other out for ever.
                if (c.place != place) { tell { it.copy(call = c) }; return stop("taken") }
            }
            val b = if (c == null) a else asked { space.site.post("calls/$id/join") }; val got = if (c == null) null else b?.takeIf { it.ok }?.read<Entered>()
            if (!mine) return
            if (got != null) { place = got.pass.place; take(got.call, b.met()); return connect(got.pass) }
            if (b != null && b.status in 400..499 && b.status != 408 && b.status != 429) return when (b.status) { 410 -> stop("over"); 404, 401 -> stop("out"); else -> refused(b) }
            if (clock() - lostAt > GIVE_UP_MS) return stop("broke")
            tries++; later()
        }

        // ── told by the line and the phone ─────────────────────────────────

        override fun frame(pcm: ByteArray) { on.launch {
            if (!mine) return@launch
            val s = now.value; val v = loudness(pcm); val closed = s.muted || s.mic.isNotEmpty()
            if (s.at == At.LIVE && !closed) words?.frame(pcm)
            loud.value = if (closed || s.lost) 0f else v; loudFor = if (v > 0.45f) loudFor + 1 else maxOf(0f, loudFor - 0.25f); if (v > LOUD) ever = true
            val mumbles = s.muted && loudFor > 5; val still = s.at == At.LIVE && !ever && s.call?.answered != null && s.seconds * 1000 > MUTE_MS
            if (s.mumbling != mumbles || s.still != still) tell { it.copy(mumbling = mumbles, still = still) }
        } }
        override fun speaks(who: List<String>) { val ids = who.map(::whose).toSet(); on.launch { tell { it.copy(speaks = ids) } } }
        // One person may stand there twice for a moment, the old device going and the new one coming: one open microphone is enough.
        override fun mutes(closed: List<String>, open: List<String>) { val ids = closed.map(::whose).toSet() - open.map(::whose).toSet(); on.launch { tell { it.copy(mutes = ids) } } }
        override fun moved() { on.launch { delay(300); if (mine && now.value.at == At.LIVE) look() } }
        override fun fell() { on.launch { if (mine) lineFell() } }
        override fun stands() { on.launch { if (mine && now.value.lost) { tell { it.copy(lost = false) }; lostAt = 0; look() } } }
        override fun gone() { on.launch { if (mine && stood) { lineFell(); back() } } }
        override fun micGone() { on.launch { if (mine && now.value.mic.isEmpty()) { words?.quiet(); tell { it.copy(mic = "gone") }; loud.value = 0f; media.sound(Signal.LOST) } } }
        override fun held(on: Boolean) { this.on.launch { if (!mine) return@launch; if (on) words?.quiet(); media.mute(on || now.value.muted); tell { it.copy(mic = if (on) "held" else "") }; loud.value = 0f } }
        override fun hungUp() { on.launch { if (mine) hang() } }
        override fun muted(on: Boolean) { this.on.launch { if (mine && now.value.muted != on) mute(on) } }

        fun mute(on: Boolean) { if (on) words?.quiet(); media.mute(on || now.value.mic == "held"); tell { it.copy(muted = on, mumbling = false) }; loudFor = 0f }

        // ── the end ────────────────────────────────────────────────────────

        fun ended(c: TeamCall) {
            tell { it.copy(call = c) }; space.chat.change(c.room, c.message) { it.copy(call = c) }
            // Nobody came is said to who called; who had answered and never got through lost the line.
            stop(if (c.why in setOf("missed", "declined") && c.by != me) "broke" else when (c.why) { "missed" -> "noanswer"; "declined" -> "declined"; "long" -> "long"; "closed" -> "closed"; "away" -> "broke"; else -> "ended" })
        }
        fun stop(note: String) { media.sound(if (note == "ended") Signal.LEFT else Signal.LOST); over(note) }
        fun refuse(note: String, why: String = "") { tell { it.copy(why = why) }; over(note) }
        /** The line and all that hung on it go; the last tone is heard out. */
        fun over(note: String) {
            if (!mine) return
            tell { it.copy(at = At.NOTE, note = note, lost = false, mic = "", speaks = emptySet(), mutes = emptySet()) }; drop(TONE_MS); space.rings.look(); one = null
        }
        fun drop(after: Long) { loud.value = 0f; words?.cancel(); words = null; media.cut(); scope.launch { delay(after); media.close(this@One) }; work.cancel() }
    }

    private suspend fun asked(call: suspend () -> Answer): Answer? = try { call() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    private fun Answer?.met() = this?.meta?.let { runCatching { im.savy.app.net.lenient.decodeFromJsonElement(Met.serializer(), it).people }.getOrNull() }.orEmpty()
    /** Said until the CRM has it: unheard, the others would see somebody who lost the line. */
    private suspend fun leave(s: Space, id: Int, place: Int): TeamCall? {
        for (turn in 1..LEAVES) { val a = asked { s.site.post("calls/$id/leave", buildJsonObject { put("place", place) }) }; if (a != null && a.status < 500) { s.rings.look(); return a.takeIf { it.ok }?.read<TeamCall>() }; delay(500L * turn) }
        return null
    }
    private val tells = MutableSharedFlow<Pair<String, List<Rests>>>(extraBufferCapacity = 4)
    /** To be said once: `rests` = it does not ring at these, `mic` = the microphone does not start. */
    val told: SharedFlow<Pair<String, List<Rests>>> = tells

    // ── what the person does ───────────────────────────────────────────────

    /** Calls, or joins. The microphone was allowed before. */
    fun open(s: Space, want: Want) { scope.launch {
        // Out of the call this phone holds, as by its own button; one on another device ends with [Want.sure].
        if (one != null) hang()
        hush(); before.value = true; val it = One(s, want); one = it; space = s
        now.value = InCall(At.JOIN, company = s.now.value.address, want = want, id = want.call, me = it.me); it.on.launch { it.begin() }
    } }
    /** The microphone was not allowed. */
    fun refused(s: Space, want: Want, why: String) { scope.launch { if (one != null) return@launch; space = s; now.value = InCall(At.NOTE, why, s.now.value.address, want, me = s.now.value.about.person.id) } }

    fun hang() {
        val it = one ?: return; val s = now.value; one = null
        val c = s.call; if (s.at != At.LIVE || c == null) { if (it.place > 0) parting = scope.launch { leave(it.space, it.id, it.place) }; it.drop(0); now.value = InCall(); return }
        // Nobody hears me from here on. The last words of the transcript first, then the CRM, then the line: the others hear that somebody left, not that a line dropped.
        media.mute(true); media.sound(Signal.LEFT); loud.value = 0f; it.looks?.cancel(); it.again?.cancel(); it.ticks?.cancel(); it.rings?.cancel()
        val gone = c.copy(me = "left", place = null, people = c.people.map { p -> if (p.id == it.me) p.copy(state = "left") else p })
        // Given up while it rang: the call's message says so.
        now.value = if (c.answered == null && c.direct) InCall() else s.copy(at = At.NOTE, note = if (s.pair) "ended" else "left", call = gone, lost = false, mic = "", speaks = emptySet(), mutes = emptySet())
        parting = scope.launch {
            withTimeoutOrNull(LAST_WORDS_MS) { it.words?.stop() }; val after = leave(it.space, it.id, it.place); it.drop(0)
            if (after != null) { it.space.chat.change(after.room, after.message) { m -> m.copy(call = after) }; now.update { n -> if (one == null && n.at == At.NOTE && n.id == after.id) n.copy(call = after, note = if (after.over) "ended" else n.note) else n } }
        }
    }
    fun leave() { scope.launch { hang() } }
    /** Signed out of this organization. */
    fun leave(of: Space) { scope.launch { if (one?.space === of) hang(); if (space === of && one == null) now.value = InCall() } }
    /** The note was read. */
    fun calm() { scope.launch { if (one == null) now.value = InCall() } }
    /** How the call I left goes on, or that it is over. */
    internal fun after(of: Space, all: CallList) { scope.launch { val s = now.value; if (one == null && space === of && s.at == At.NOTE && s.note in setOf("left", "parted", "taken") && parting?.isActive != true) { val c = all.running.firstOrNull { it.id == s.id }; now.value = if (c != null) s.copy(call = c) else s.copy(note = "ended") } } }

    private val before = MutableStateFlow(false)
    /** The page of the call lies over all others. */
    val shown: StateFlow<Boolean> = before
    fun show(on: Boolean = true) { before.value = on }

    fun mute() { scope.launch { one?.mute(!now.value.muted) } }
    fun go(way: Way) = media.go(way)

    /** Written down or not, for everybody. Switched off, nothing of mine leaves from the press on. */
    fun write(on: Boolean) { scope.launch {
        val it = one ?: return@launch; val c = now.value.call ?: return@launch; it.touched = clock(); if (!on) it.words?.sync(c.copy(written = false), it.place)
        val a = it.space.chat.acts.done { it.space.site.post("calls/${c.id}/written", buildJsonObject { put("on", on) }) }; it.touched = clock()
        val now = a?.read<TeamCall>(); if (now != null) it.take(now, a.met()) else it.words?.sync(c, it.place)
    } }

    fun ring(ids: List<Int>) { scope.launch {
        val it = one ?: return@launch; val a = it.space.chat.acts.done { it.space.site.post("calls/${it.id}/ring", buildJsonObject { put("ring", JsonArray(ids.map(::JsonPrimitive))) }) } ?: return@launch
        a.read<Rang>()?.let { r -> it.take(r.call, a.met()); if (r.rests.isNotEmpty()) tells.tryEmit("rests" to r.rests) }; if (one === it) it.look()
    } }

    /** The way on that the line offers. */
    fun mend() { scope.launch {
        val s = now.value; val it = one
        when (s.view) {
            "lost" -> it?.let { l -> l.again?.cancel(); l.on.launch { l.back() } }
            "held" -> { media.resume(); it?.held(false) }
            "gone" -> if (media.revive()) { it?.tell { n -> n.copy(mic = "") }; media.mute(now.value.muted) } else tells.tryEmit("mic" to emptyList())
            "busy" -> space?.let { open(it, s.want.copy(sure = true)) }
            "taken", "left", "parted" -> space?.let { open(it, Want(s.room, s.id, direct = s.direct, title = s.title)) }
            "noanswer", "declined", "long", "over", "broke" -> space?.let { open(it, Want(s.room, direct = s.direct, title = s.title)) }
            else -> space?.let { open(it, s.want) }
        }
    } }

    /** The network is back, or the app is: whoever waits to try again need not. */
    fun online() { scope.launch { val it = one ?: return@launch; if (now.value.lost && it.again?.isActive == true) { it.again?.cancel(); it.on.launch { it.back() } } else if (now.value.at == At.LIVE) it.look() } }

    companion object {
        private val TRIES = listOf(2_000L, 4_000L, 8_000L, 10_000L)
        /** The CRM takes a call for ended then. */
        private const val GIVE_UP_MS = 180_000L
        private const val FIRST_TRIES = 2; private const val LEAVES = 4
        private const val LOOK_MS = 15_000L; private const val LOOK_RINGING_MS = 3_000L; private const val WAIT_MS = 4_000L
        /** Not a sound since the beginning: is it the right microphone? */
        private const val MUTE_MS = 8_000L
        private const val LAST_WORDS_MS = 3_000L; private const val TONE_MS = 600L
    }
}
