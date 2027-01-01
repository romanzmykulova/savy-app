package im.savy.app

import im.savy.app.account.About
import im.savy.app.account.Attempt
import im.savy.app.account.Back
import im.savy.app.account.Company
import im.savy.app.account.Found
import im.savy.app.account.Hello
import im.savy.app.account.SignedIn
import im.savy.app.account.addressFrom
import im.savy.app.account.attempt
import im.savy.app.account.backFrom
import im.savy.app.account.lookAt
import im.savy.app.account.pageOf
import im.savy.app.account.trade
import im.savy.app.net.SESSION_COOKIE
import im.savy.app.net.Site
import im.savy.app.net.SiteSession
import im.savy.app.net.lenient
import im.savy.app.net.APP_PAGE
import im.savy.app.net.Answer
import im.savy.app.net.Newest
import im.savy.app.net.newest
import im.savy.app.calls.CallList
import im.savy.app.calls.Callers
import im.savy.app.calls.Media
import im.savy.app.calls.Phoning
import im.savy.app.calls.Ringer
import im.savy.app.calls.Rings
import im.savy.app.push.Bell
import im.savy.app.push.PushAddress
import im.savy.app.push.PushNotice
import im.savy.app.push.Table
import im.savy.app.rooms.Attachments
import im.savy.app.rooms.FileOf
import im.savy.app.rooms.TeamChat
import im.savy.app.store.Folder
import im.savy.app.store.Vault
import im.savy.app.voice.DictationBoot
import im.savy.app.voice.Call
import im.savy.app.voice.Microphone
import im.savy.app.voice.Speaker
import im.savy.app.voice.Talks
import im.savy.app.voice.Speech
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.time.Clock
import kotlin.time.TimeSource

/** What only the phone itself can do. */
interface Phone {
    val vault: Vault
    val files: Folder
    /** Its name as its owner reads it, e.g. Pixel 8. */
    val name: String
    /** Opens a page in the phone's browser, over the app; false = there is none. */
    fun browse(url: String): Boolean
    /** What the phone hears with; null = the app cannot listen here yet. */
    val microphone: Microphone? get() = null
    /** What a voice comes out of, with the phone's own idea of a call; null = nobody can talk here yet. */
    val speaker: Speaker? get() = null
    /** The sound of a call between people; null = this phone cannot hold one yet. */
    val media: Media? get() = null
    /** What it does while somebody calls. */
    val ringer: Ringer? get() = null
    /** What rings. */
    val bell: Bell get() = Bell.None
    /** The number of this version; 0 = whoever holds it gets its versions elsewhere. */
    val build: Int get() = 0
    /** Shows a file of ours in the app the person has for such files. false = there is none. */
    fun show(file: Path, mime: String): Boolean = false
    /** Something was not sent and nobody looks: the phone calls [Savy.flush] once it is online. */
    fun sendLater() {}
}

/** What was begun and not sent, by its place. It outlives the process: written a moment after the last letter. */
class Drafts(files: Folder, scope: CoroutineScope) {
    private val all = MutableStateFlow(files.load<Map<String, String>>(FILE).orEmpty())
    init { scope.launch { all.drop(1).collectLatest { delay(400); files.save(FILE) { all.value } } } }
    operator fun get(place: String) = all.value[place]
    operator fun set(place: String, text: String) = all.update { if (text.isEmpty()) it - place else it + (place to text) }
    fun remove(place: String) = all.update { it - place }
    private companion object { const val FILE = "drafts.json" }
}

/** One company at work: its client, its session, its files, its rooms. Two never share any of them. */
class Space(private val first: Company, private val files: Folder, cookie: String?, on: CoroutineDispatcher, private val phone: Phone) {
    val scope = CoroutineScope(SupervisorJob() + on)
    val site = Site(first.address).apply { if (cookie != null) session = SiteSession("$SESSION_COOKIE=$cookie") }
    private val bell get() = phone.bell
    val chat: TeamChat = TeamChat(site, files, scope,
        // Read elsewhere: its notice goes here too.
        standing = { bell.standing(first.address) },
        heard = { rooms, stood -> rooms.filter { !it.unread && (it.id to 0) in stood }.forEach { bell.clear(first.address, it.id, 0) } },
        readIn = { room, root -> bell.clear(first.address, room, root) })
    val talks: Talks = Talks(site, scope, chat) { id, message -> aiChats.changed(id, message) }
    /** The person's AI chats there; drawn where the organization has them for them. */
    val aiChats = im.savy.app.aichat.AiChats(site, files, scope, { now.value.about.person.id }) { bell.clear(first.address, it) }
    internal var calls: (CallList) -> Unit = {}
    /** The calls between people here. */
    val rings = Rings(site, scope, chat) { calls(it) }
    val attached = Attachments(files)
    /** What was begun and not sent, by its place. */
    val drafts = Drafts(files, scope)
    /** A message being changed, by its place: it waits there while the person is elsewhere. [text] as the box has it, [was] = whom it named. */
    data class Editing(val message: im.savy.app.rooms.Message, val text: String, val was: List<im.savy.app.words.Callable>)
    val edits = MutableStateFlow<Map<String, Editing>>(emptyMap())
    private val takesVoice = MutableStateFlow(false)
    /** May the person dictate there, and can the service take it now? Else nothing of it is drawn. */
    val dictates: StateFlow<Boolean> = takesVoice
    internal val company = MutableStateFlow(first)
    val now: StateFlow<Company> = company

    /** Who I am there and what there is, and that the app is in use: the session lives on from that (the CRM moves it once a day). */
    internal suspend fun ask() {
        try {
            site.get("app/me").read<About>()?.let { about -> faceless.value = emptySet(); company.update { it.copy(about = about, name = about.site.name.ifEmpty { it.name }, logo = if (about.site.name.isEmpty()) it.logo else about.site.logo) } }
            val today = Clock.System.now().epochSeconds / 86_400
            ring(); running()
            if (phone.microphone != null) site.get("voice/dictations").let { a -> if (a.ok) takesVoice.value = a.read<DictationBoot>()?.offered == true else if (a.status == 404) takesVoice.value = false }
            if (phone.speaker != null) talks.look()
            if (files.load<Long>(RENEWED) != today && site.post("app/renew").ok) { files.save(RENEWED) { today }; tidy() }
        } catch (e: CancellationException) { throw e } catch (_: Exception) { /* as it was; asked again at the next return */ }
    }

    // ── ringing ────────────────────────────────────────────────────────────

    /** Where this phone rings for the company. [told] = the CRM has it. */
    @Serializable private data class Rings(val address: PushAddress = PushAddress(), val key: String = "", val told: Boolean = false, val before: String = "")
    private val ringing = Mutex()
    /** When the phone was asked for an address, or the CRM told of one. Asked twice at once, Google gives two and only the later one lives, whichever arrives first. */
    private var lately: TimeSource.Monotonic.ValueTimeMark? = null
    private val waits get() = lately?.let { it.elapsedNow().inWholeSeconds < 30 } == true

    /** Brings the phone, the CRM and what the person allows together. */
    internal suspend fun ring(): Unit = ringing.withLock {
        val about = company.value.about; val was = files.load<Rings>(RINGS)
        if (!about.features.push || about.pushKey.isEmpty()) return
        if (!bell.may()) {
            // A notice that cannot be shown is none: the CRM tells the person another way.
            if (about.device > 0 && site.delete("phone/devices/${about.device}").ok) { device(0); was?.let { r -> files.save(RINGS) { r.copy(told = false) } } }
            return
        }
        when {
            was == null || was.key != about.pushKey || was.address.endpoint.isEmpty() -> if (!waits) { lately = TimeSource.Monotonic.markNow(); bell.ask(first.address, about.pushKey, was != null) }
            !was.told -> tell(was)
            // Told a moment ago, the CRM's answer may be older than that.
            about.device > 0 || waits -> {}
            // The CRM has it no more: mostly it is dead, and told again it would be lost again.
            else -> { files.drop(RINGS); lately = TimeSource.Monotonic.markNow(); bell.ask(first.address, about.pushKey, true) }
        }
    }

    /** The phone has an address for this company, the first one or another one than before. */
    internal suspend fun addressed(address: PushAddress): Unit = ringing.withLock {
        val was = files.load<Rings>(RINGS); val key = company.value.about.pushKey
        if (was?.address == address && was.key == key && was.told) return
        // The old address stays named until the CRM heard of the new one.
        val now = Rings(address, key, before = if (was == null) "" else if (was.told) was.address.endpoint else was.before); files.save(RINGS) { now }
        try { tell(now) } catch (e: CancellationException) { throw e } catch (_: Exception) { /* told at the next return */ }
    }

    private suspend fun tell(now: Rings) {
        val answer = site.post("phone/devices", buildJsonObject { put("endpoint", now.address.endpoint); put("p256dh", now.address.p256dh); put("auth", now.address.auth); put("name", phone.name); if (now.before.isNotEmpty()) put("before", now.before) })
        val id = (answer.data as? JsonObject)?.get("id")?.jsonPrimitive?.intOrNull ?: return
        if (answer.ok) { lately = TimeSource.Monotonic.markNow(); files.save(RINGS) { now.copy(told = true, before = "") }; device(id); running(true) }
    }

    /** Running work as a notice that stays: the CRM hears whether this phone shows one. An older CRM does not know the question. */
    private suspend fun running(anew: Boolean = false) {
        val about = company.value.about; val on = bell.showsWork()
        if (about.device == 0 || (!anew || !on) && (about.work == null || about.work == on)) return
        if (site.post("app/work", buildJsonObject { put("on", on) }).ok) company.update { it.copy(about = it.about.copy(work = on)) }
    }

    private fun device(id: Int) = company.update { it.copy(about = it.about.copy(device = id)) }

    /** The person's table of notifications there; null = no answer. */
    suspend fun table(): Table? = answered { site.get("app/notices") }
    suspend fun choose(row: String, channel: String, on: Boolean): Table? = answered { site.post("app/notices", buildJsonObject { put("row", row); put("channel", channel); put("on", on) }) }
    /** The answer to "only here, or in both". */
    suspend fun ringIn(both: Boolean): Table? = answered { site.post("app/ring", buildJsonObject { put("where", if (both) "both" else "app") }) }?.also { company.update { c -> c.copy(about = c.about.copy(ask = false)) } }
    suspend fun tryNotice(): Boolean = try { site.post("phone/test", buildJsonObject { put("id", company.value.about.device) }).ok } catch (e: CancellationException) { throw e } catch (_: Exception) { false }
    private suspend fun answered(call: suspend () -> Answer): Table? = try { call().read<Table>() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }

    // ── files ──────────────────────────────────────────────────────────────

    /** Where what the person chose waits until it is sent. */
    val outbox: Path get() = Path(files.at, "out")
    private val loading = Mutex()

    /** Once a day: the pictures of the newest messages stay, copies made for other apps go. */
    private fun tidy() {
        files.inside("opened").clear()
        val faces = files.inside("faces"); if (faces.names().size > 500) faces.clear()
        val pictures = files.inside("pictures"); pictures.names().sortedByDescending { it.toIntOrNull() ?: 0 }.drop(300).forEach(pictures::drop)
    }

    /** The picture of a message as the phone has it, or once it does. null = there is none to be had now. */
    suspend fun picture(file: FileOf): Path? {
        val at = Path(Path(files.at, "pictures"), "${file.id}")
        if (SystemFileSystem.exists(at)) return at
        return loading.withLock { if (SystemFileSystem.exists(at) || had(file, at, PICTURE)) at else null }
    }

    private val oneFace = Mutex()
    /** Asked for and not to be had: not again before the app is opened anew. */
    private val faceless = MutableStateFlow(emptySet<String>())

    /** Somebody's photo, or the organization's own mark. null = it has none, or not now. */
    suspend fun face(url: String): Path? {
        if (!url.startsWith("${first.address}/")) return null
        val at = Path(Path(files.at, "faces"), named(url))
        if (SystemFileSystem.exists(at)) return at
        return oneFace.withLock { if (SystemFileSystem.exists(at)) at else if (url in faceless.value) null else if (withTimeoutOrNull(20_000) { had(file = url, at, FACE) } == true) at else { faceless.update { it + url }; null } }
    }

    /** The organization's mark, if the phone has it already. */
    internal val mark: Path? get() = company.value.logo.takeIf { it.isNotEmpty() }?.let { Path(Path(files.at, "faces"), named(it)) }?.takeIf { SystemFileSystem.exists(it) }

    /** Into the app the person has for such files; false = it could not be had, or nothing shows it. */
    suspend fun open(file: FileOf): Boolean {
        val name = file.name.map { if (it == '/' || it == '\\' || it < ' ') '_' else it }.joinToString("").trimStart('.').ifEmpty { "file" }
        val at = Path(Path(Path(files.at, "opened"), "${file.id}"), name)
        return (SystemFileSystem.exists(at) || had(file, at, FILE)) && phone.show(at, file.mime)
    }

    private suspend fun had(file: FileOf, at: Path, most: Long) = had(file.url, at, most)
    private suspend fun had(file: String, at: Path, most: Long) = try { site.download(file, at, most) } catch (e: CancellationException) { throw e } catch (_: Exception) { false }

    /** Nothing of it writes any more when this comes back. */
    internal suspend fun end() { chat.seen(false); aiChats.seen(false); scope.coroutineContext[Job]!!.cancelAndJoin(); site.client.close() }
    private companion object { const val RENEWED = "renewed.json"; const val RINGS = "rings.json"; const val PICTURE = 15_000_000L; const val FILE = 200_000_000L; const val FACE = 3_000_000L }
}

/** The name of a file for what lies at an address: another address, another file. */
internal fun named(url: String) = im.savy.app.account.sha256(url.encodeToByteArray()).take(16).joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

/** Where a sign-in stands. */
sealed interface Signing {
    data object None : Signing
    /** The person is in the browser, or came back without an answer. */
    data class Away(val name: String, val mark: String = "") : Signing
    data class Trading(val name: String, val mark: String = "") : Signing
    data object Declined : Signing
    /** [why] in the CRM's own words, '' = no answer. */
    data class Failed(val why: String) : Signing
}

/** The app behind its screens: the companies of the person, the one that is open, signing in and out. */
class Savy(private val phone: Phone, private val on: CoroutineDispatcher) {
    @Serializable private data class Kept(val companies: List<Company> = emptyList(), val open: String = "", val asPhone: Boolean = false, val notNow: Long = 0)
    /** What went out to the browser: with the name, so that the company has one before it was asked. */
    @Serializable private data class Away(val attempt: Attempt, val name: String, val logo: String = "")

    private val scope = CoroutineScope(SupervisorJob() + on)
    /** null = this phone cannot listen. */
    val speech: Speech? = phone.microphone?.let { Speech(on, it) { call?.state?.value?.holds == true || phoning?.state?.value?.on == true } }
    /** The person's call with an AI colleague; null = this phone cannot. */
    val call: Call? = phone.speaker?.let { to -> phone.microphone?.let { Call(on, it, to, phone.files, { speech?.stop() }, { phoning?.state?.value?.on == true }) } }
    /** Where the person talks with an AI colleague now. */
    private val talksIn get() = call?.state?.value?.takeIf { it.on }?.spot?.takeIf { it.talk > 0 }
    /** The person's call with other people; null = this phone cannot hold one. */
    val phoning: Phoning? = phone.media?.let { Phoning(on, it) { speech?.stop(); call?.hang() } }
    /** Who calls the person now, everywhere. */
    val callers = Callers(on, phoning, phone.ringer, ::of)
    private val one = Mutex()
    private val all = MutableStateFlow<List<Space>>(emptyList())
    val spaces: StateFlow<List<Space>> = all
    private val which = MutableStateFlow("")
    /** The address of the open company; '' = there is none yet. */
    val open: StateFlow<String> = which
    private val going = MutableStateFlow<Signing>(Signing.None)
    val signing: StateFlow<Signing> = going
    private val handed = MutableStateFlow("")
    /** An address a page of a CRM handed over, for the field; the person goes on. */
    val offered: StateFlow<String> = handed
    private val eyes = MutableStateFlow(false)
    /** Is the app before somebody's eyes? */
    val isSeen: StateFlow<Boolean> = eyes
    private val phoneLook = MutableStateFlow(false)
    private var silentSince = 0L
    /** Light and dark as the phone has it, instead of as the person has it in each CRM. */
    val asPhone: StateFlow<Boolean> = phoneLook

    init {
        val kept = phone.files.load<Kept>(FILE) ?: Kept()
        phoneLook.value = kept.asPhone; silentSince = kept.notNow
        which.value = kept.open.ifEmpty { kept.companies.firstOrNull()?.address.orEmpty() }
        all.value = kept.companies.map { start(it, phone.vault.get(it.address)) }
        // Not before all are there: the first to be watched would write a list without the others.
        all.value.forEach(::watch)
    }

    /** What the phone kept of a company belongs to one person: for another one it goes before anything of it is read or sent. */
    private fun start(company: Company, cookie: String?): Space {
        val files = phone.files.inside(company.host); val person = company.about.person.id
        if (files.load<Int>(OWNER) != person) { files.clear(); files.save(OWNER) { person } }
        return Space(company, files, cookie, on, phone).also(callers::watch)
    }

    private fun watch(space: Space) { space.scope.launch { space.now.collect { keep() } } }

    private fun keep() = phone.files.save(FILE) { Kept(all.value.map { it.now.value }, which.value, phoneLook.value, silentSince) }

    /** The app came before somebody's eyes, or left them. */
    fun seen(on: Boolean) {
        eyes.value = on
        // A phone in the pocket writes nothing down: the last words still come.
        if (!on) speech?.stop()
        callers.seen(on); all.value.forEach { it.chat.seen(on && it.site.session != null); it.aiChats.seen(on && it.site.session != null) }
        if (on) { all.value.forEach { space -> space.scope.launch { space.ask() } }; scope.launch { look() } }
        else if (all.value.any { it.chat.queue.goes || it.aiChats.goes }) phone.sendLater()
    }

    /** The person let the app ring, or took it back. */
    fun mayRing() = all.value.forEach { space -> space.scope.launch { space.ask() } }
    val rings get() = phone.bell.may()
    /** "Not now" holds for a month. */
    val asksToRing get() = Clock.System.now().epochSeconds / 86_400 - silentSince >= 30
    fun notNow() { silentSince = Clock.System.now().epochSeconds / 86_400; keep() }

    // ── notices ────────────────────────────────────────────────────────────

    /** Where a notice led; room 0 = the company's list. */
    data class Place(val company: String, val room: Int, val root: Int, val message: Int = 0, /** A talk with an AI colleague over it. */ val talk: Int = 0, /** An AI chat. */ val chat: Int = 0)
    private val led = MutableStateFlow<Place?>(null)
    val leads: StateFlow<Place?> = led
    fun arrivedAt(place: Place) { led.compareAndSet(place, null) }

    private fun of(company: String) = all.value.firstOrNull { it.now.value.address == company }

    /** A person's picture into the phone: the company's own is asked for as the person, any other as nobody. */
    suspend fun face(company: String, url: String, into: Path): Boolean = try { of(company)?.site?.download(url, into, 2_000_000) ?: false } catch (e: CancellationException) { throw e } catch (_: Exception) { false }

    /** The phone's answer to [Bell.ask]. */
    fun addressed(company: String, address: PushAddress) { of(company)?.let { it.scope.launch { it.addressed(address) } } }

    /** Is what a notice is about before the person's eyes, or the AI chat they talk in now, whatever the screen shows? Then nothing rings. */
    fun isBefore(company: String, notice: PushNotice): Boolean = notice.data.chat > 0 && talksIn.let { it?.company == company && it.talk == notice.data.chat } || eyes.value && which.value == company && (notice.data.room > 0 && of(company)?.chat?.top == notice.data.room to notice.data.thread || notice.data.chat > 0 && of(company)?.aiChats?.top == notice.data.chat)

    /** How a company looks in a notice: its name where there are more, and its main colour. null = it is not here any more. */
    fun lookOf(company: String): Pair<String, String>? = of(company)?.now?.value?.let { c -> (if (all.value.size > 1) c.name else "") to c.about.colours.let { if (it.mode == "dark") it.dark else it.light }["primary"].orEmpty() }

    /** An organization's mark, if the phone has it already. */
    fun markOf(company: String): Path? = of(company)?.mark

    /** A notice is on the screen, or was not needed there ([shown]): the CRM hears of it, and what it is about comes into the phone. */
    /** Is it of somebody who calls, or of one who does not any more? Then the ringer has it, and there is no notice. */
    fun rang(company: String, notice: PushNotice): Boolean = of(company)?.let { callers.pushed(it, notice) } ?: false

    suspend fun arrived(company: String, notice: PushNotice, shown: Boolean) {
        val space = of(company) ?: return phone.bell.forget(company)
        // Counted by the word alone: whoever is signed in says nothing here.
        if (shown && notice.data.token.isNotEmpty()) for (turn in 1..3) {
            try { if (space.site.open("phone/arrived", buildJsonObject { put("token", notice.data.token) }).status < 500) break } catch (e: CancellationException) { throw e } catch (_: Exception) { }
            kotlinx.coroutines.delay(1_000)
        }
        if (notice.data.room > 0) space.chat.bring(notice.data.room, notice.data.thread) else if (notice.data.chat > 0 && space.now.value.about.features.aiChat) space.aiChats.bring(notice.data.chat)
    }

    /** The notice of a call that runs was tapped. */
    fun toCall() { if (phoning?.state?.value?.on == true) phoning.show() else call?.state?.value?.spot?.takeIf { it.talk > 0 }?.let { open(it.company); led.value = if (it.room > 0) Place(it.company, it.room, it.root, talk = it.talk) else Place(it.company, 0, 0, chat = it.talk) } }

    /** The bundle of a company was tapped: its list. */
    fun toList(company: String) { if (of(company) != null) { open(company); led.value = Place(company, 0, 0) } }

    /** The person tapped a notice. */
    fun tapped(company: String, notice: PushNotice) {
        val space = of(company) ?: return
        if (notice.data.token.isNotEmpty()) space.scope.launch { try { space.site.open("phone/arrived", buildJsonObject { put("token", notice.data.token); put("opened", true) }) } catch (e: CancellationException) { throw e } catch (_: Exception) { } }
        open(company)
        // The place before may be another company's, with a room of the same number.
        val chat = if (notice.data.room == 0 && space.now.value.about.features.aiChat) notice.data.chat else 0
        led.value = Place(company, notice.data.room, notice.data.thread, chat = chat)
        if (notice.data.room == 0 && chat == 0 && notice.data.url.startsWith("$company/")) phone.browse(notice.data.url)
    }

    /** Written in a notice: it goes the way of every message, and what was answered was read. false = the CRM did not take it; it waits in the room for the person. */
    suspend fun answer(company: String, room: Int, root: Int, message: Int, text: String): Boolean {
        val space = of(company) ?: return false
        val key = space.chat.send(room, root, text) ?: return false
        val gone = withTimeoutOrNull(7_000) { space.chat.queue.waiting.first { list -> list.none { it.key == key && it.refused.isEmpty() } } } != null
        val left = space.chat.queue.waiting.value.firstOrNull { it.key == key }
        if (gone && left == null) { space.scope.launch { space.chat.marked(room, root, message) }; return true }
        if (left != null && left.refused.isEmpty() && !space.site.signedOut.value) { phone.sendLater(); return true }
        return false
    }

    /** Written in a notice to an AI colleague, in one of the person's AI chats. */
    suspend fun answerAi(company: String, chat: Int, text: String): Boolean = of(company)?.aiChats?.answer(chat, text) { phone.sendLater() } ?: false
    /** Read in its notice. */
    suspend fun sawAi(company: String, chat: Int): Boolean = of(company)?.aiChats?.saw(chat) ?: false
    /** *Stop* in the notice of running work. */
    suspend fun stopAi(company: String, chat: Int): Boolean = of(company)?.aiChats?.stopped(chat) ?: false

    suspend fun marked(company: String, room: Int, root: Int, message: Int): Boolean = of(company)?.chat?.marked(room, root, message) ?: false

    /** Sends what waits, everywhere. true = nothing is left that could go. */
    suspend fun flush(within: Long): Boolean {
        all.value.forEach { it.chat.queue.wake(); it.aiChats.wake() }
        return withTimeoutOrNull(within) { while (all.value.any { it.chat.queue.goes || it.aiChats.goes }) kotlinx.coroutines.delay(200); true } ?: false
    }

    // ── a newer version ────────────────────────────────────────────────────

    @Serializable private data class Looked(val day: Long = 0, val newest: Newest = Newest())
    private val newer = MutableStateFlow(phone.files.load<Looked>(LOOKED)?.newest?.takeIf { it.code > phone.build && phone.build > 0 }?.version.orEmpty())
    /** The version people can have and this phone has not; '' = this is it. */
    val news: StateFlow<String> = newer
    fun getNews() { phone.browse(APP_PAGE) }

    private suspend fun look() {
        val today = Clock.System.now().epochSeconds / 86_400
        if (phone.build == 0 || phone.files.load<Looked>(LOOKED)?.day == today) return
        val now = newest() ?: return
        phone.files.save(LOOKED) { Looked(today, now) }
        newer.value = if (now.code > phone.build) now.version else ""
    }

    /** The phone is online again. */
    fun online() { phoning?.online(); if (eyes.value) all.value.forEach { it.chat.queue.wake(); it.aiChats.wake(); it.scope.launch { it.chat.refresh() }; it.scope.launch { it.ask() } } }

    fun lookAsPhone(on: Boolean) { phoneLook.value = on; keep() }

    fun open(address: String) { if (of(address) != null) { which.value = address; keep() } }

    // ── a new company ──────────────────────────────────────────────────────

    /** What answers there, and its mark into the phone: the person sees whom they sign in to. */
    suspend fun look(address: String): Found {
        val site = Site(address)
        return try { lookAt(site).also { found -> if (found is Found.Crm && found.hello.logo.isNotEmpty()) mark(found.hello) } } finally { site.client.close() }
    }

    /** From the address the Savy itself names: the typed one may be another name of it. */
    private suspend fun mark(of: Hello) {
        val site = Site(of.address)
        try { withTimeoutOrNull(3_000) { site.download(of.logo, markAt(of.logo), 3_000_000) } } catch (e: CancellationException) { throw e } catch (_: Exception) { } finally { site.client.close() }
    }

    /** Where the mark of a Savy lies that nobody has signed in to yet. */
    private fun markAt(logo: String) = Path(Path(phone.files.at, "marks"), named(logo))

    /** Into the browser, to the CRM's own page. false = this CRM lets no app in, or the phone has no browser. */
    fun signIn(hello: Hello): Boolean {
        val attempt = attempt(hello.address)
        val page = pageOf(attempt, hello, phone.name) ?: return false
        phone.vault.put(AWAY, lenient.encodeToString(Away.serializer(), Away(attempt, hello.name, hello.logo)))
        going.value = Signing.Away(hello.name, markAt(hello.logo).toString())
        if (phone.browse(page)) return true
        calm(); return false
    }

    /** Nothing goes on any more: the person read what came of it, or gave up. */
    fun calm() { going.value = Signing.None; handed.value = "" }

    /** A link of ours was opened: the browser came back, or a page of a CRM hands its address over. */
    fun came(link: String) {
        addressFrom(link)?.let { handed.value = it; going.value = Signing.None; return }
        val away = phone.vault.get(AWAY)?.let { runCatching { lenient.decodeFromString(Away.serializer(), it) }.getOrNull() }
        when (val back = backFrom(link, away?.attempt)) {
            Back.Foreign -> return
            Back.Declined -> { phone.vault.put(AWAY, null); going.value = Signing.Declined }
            is Back.Code -> { phone.vault.put(AWAY, null); scope.launch { finish(back, away!!) } }
        }
    }

    private suspend fun finish(back: Back.Code, away: Away) = one.withLock {
        going.value = Signing.Trading(away.name, markAt(away.logo).toString())
        val site = Site(back.address)
        val got = try { traded(site, back.code, away.attempt) } finally { site.client.close() }
        if (got is SignedIn.No) { going.value = Signing.Failed(got.message); return@withLock }
        val (cookie, person) = got as SignedIn.Yes
        val old = all.value.firstOrNull { it.now.value.address == back.address }
        val fresh = Site(back.address).apply { session = SiteSession("$SESSION_COOKIE=$cookie") }
        val about = try { fresh.get("app/me").read<About>() } catch (e: CancellationException) { throw e } catch (_: Exception) { null } finally { fresh.client.close() }
        old?.let { call?.leave(it.talks); phoning?.leave(it); callers.gone(back.address); it.end() }
        // What stands on the screen was another person's, and so would be an answer to it.
        if (old != null && old.now.value.about.person.id != person.id) phone.bell.forget(back.address)
        phone.vault.put(back.address, cookie)
        val space = start(Company(back.address, away.name.ifEmpty { back.address.removePrefix("https://") }, about ?: (old?.now?.value?.about ?: About()).copy(person = person), away.logo), cookie)
        all.update { list -> if (old == null) list + space else list.map { if (it === old) space else it } }
        which.value = back.address; watch(space); keep(); calm()
        if (eyes.value) { space.chat.seen(true); space.aiChats.seen(true) }
        // It rings from now on where the phone already lets it, not first at the next return.
        space.scope.launch { space.ask() }
    }

    /** The code lives a minute; an answer that got lost is asked for again. */
    private suspend fun traded(site: Site, code: String, attempt: Attempt): SignedIn {
        repeat(4) {
            try { return trade(site, code, attempt) } catch (e: CancellationException) { throw e } catch (_: Exception) { kotlinx.coroutines.delay(2_000L * (it + 1)) }
        }
        return SignedIn.No("")
    }

    /** Signed out here and there; what the phone kept of the company goes. Without a network the CRM hears of it never: the person ends it in My profile. */
    fun signOut(address: String) {
        val space = all.value.firstOrNull { it.now.value.address == address } ?: return
        all.update { list -> list.filter { it !== space } }
        if (which.value == address) which.value = all.value.firstOrNull()?.now?.value?.address.orEmpty()
        call?.leave(space.talks); phoning?.leave(space); callers.gone(address); phone.vault.put(address, null); keep(); phone.bell.forget(address)
        val session = space.site.session
        scope.launch {
            one.withLock { space.end(); if (all.value.none { it.now.value.address == address }) phone.files.inside(space.now.value.host).clear() }
            val site = Site(address).also { it.session = session }
            try { site.post("session/logout") } catch (e: CancellationException) { throw e } catch (_: Exception) { } finally { site.client.close() }
        }
    }

    private companion object { const val FILE = "companies.json"; const val AWAY = "sign-in"; const val OWNER = "owner.json"; const val LOOKED = "newest.json" }
}
