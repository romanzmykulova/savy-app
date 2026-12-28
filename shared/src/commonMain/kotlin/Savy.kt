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
import im.savy.app.rooms.TeamChat
import im.savy.app.store.Folder
import im.savy.app.store.Vault
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlin.time.Clock

/** What only the phone itself can do. */
interface Phone {
    val vault: Vault
    val files: Folder
    /** Its name as its owner reads it, e.g. Pixel 8. */
    val name: String
    /** Opens a page in the phone's browser, over the app; false = there is none. */
    fun browse(url: String): Boolean
}

/** One company at work: its client, its session, its files, its rooms. Two never share any of them. */
class Space(first: Company, private val files: Folder, cookie: String?, on: CoroutineDispatcher) {
    val scope = CoroutineScope(SupervisorJob() + on)
    val site = Site(first.address).apply { if (cookie != null) session = SiteSession("$SESSION_COOKIE=$cookie") }
    val chat = TeamChat(site, files, scope)
    /** What was begun and not sent, by its place. */
    val drafts = HashMap<String, String>()
    internal val company = MutableStateFlow(first)
    val now: StateFlow<Company> = company

    /** Who I am there and what there is, and that the app is in use: the session lives on from that (the CRM moves it once a day). */
    internal suspend fun ask() {
        try {
            site.get("app/me").read<About>()?.let { about -> company.update { it.copy(about = about) } }
            val today = Clock.System.now().epochSeconds / 86_400
            if (files.load<Long>(RENEWED) != today && site.post("app/renew").ok) files.save(RENEWED) { today }
        } catch (e: CancellationException) { throw e } catch (_: Exception) { /* as it was; asked again at the next return */ }
    }

    /** Nothing of it writes any more when this comes back. */
    internal suspend fun end() { chat.seen(false); scope.coroutineContext[Job]!!.cancelAndJoin(); site.client.close() }
    private companion object { const val RENEWED = "renewed.json" }
}

/** Where a sign-in stands. */
sealed interface Signing {
    data object None : Signing
    /** The person is in the browser, or came back without an answer. */
    data class Away(val name: String) : Signing
    data class Trading(val name: String) : Signing
    data object Declined : Signing
    /** [why] in the CRM's own words, '' = no answer. */
    data class Failed(val why: String) : Signing
}

/** The app behind its screens: the companies of the person, the one that is open, signing in and out. */
class Savy(private val phone: Phone, private val on: CoroutineDispatcher) {
    @Serializable private data class Kept(val companies: List<Company> = emptyList(), val open: String = "", val asPhone: Boolean = false)
    /** What went out to the browser: with the name, so that the company has one before it was asked. */
    @Serializable private data class Away(val attempt: Attempt, val name: String)

    private val scope = CoroutineScope(SupervisorJob() + on)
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
    /** Light and dark as the phone has it, instead of as the person has it in each CRM. */
    val asPhone: StateFlow<Boolean> = phoneLook

    init {
        val kept = phone.files.load<Kept>(FILE) ?: Kept()
        phoneLook.value = kept.asPhone
        which.value = kept.open.ifEmpty { kept.companies.firstOrNull()?.address.orEmpty() }
        all.value = kept.companies.map { start(it, phone.vault.get(it.address)) }
        // Not before all are there: the first to be watched would write a list without the others.
        all.value.forEach(::watch)
    }

    /** What the phone kept of a company belongs to one person: for another one it goes before anything of it is read or sent. */
    private fun start(company: Company, cookie: String?): Space {
        val files = phone.files.inside(company.host); val person = company.about.person.id
        if (files.load<Int>(OWNER) != person) { files.clear(); files.save(OWNER) { person } }
        return Space(company, files, cookie, on)
    }

    private fun watch(space: Space) { space.scope.launch { space.now.collect { keep() } } }

    private fun keep() = phone.files.save(FILE) { Kept(all.value.map { it.now.value }, which.value, phoneLook.value) }

    /** The app came before somebody's eyes, or left them. */
    fun seen(on: Boolean) {
        eyes.value = on
        all.value.forEach { it.chat.seen(on && it.site.session != null) }
        if (on) all.value.forEach { space -> space.scope.launch { space.ask() } }
    }

    /** The phone is online again. */
    fun online() { if (eyes.value) all.value.forEach { it.chat.queue.wake(); it.scope.launch { it.chat.refresh() } } }

    fun lookAsPhone(on: Boolean) { phoneLook.value = on; keep() }

    fun open(address: String) { which.value = address; keep() }

    // ── a new company ──────────────────────────────────────────────────────

    suspend fun look(address: String): Found { val site = Site(address); return try { lookAt(site) } finally { site.client.close() } }

    /** Into the browser, to the CRM's own page. false = this CRM lets no app in, or the phone has no browser. */
    fun signIn(hello: Hello): Boolean {
        val attempt = attempt(hello.address)
        val page = pageOf(attempt, hello, phone.name) ?: return false
        phone.vault.put(AWAY, lenient.encodeToString(Away.serializer(), Away(attempt, hello.name)))
        going.value = Signing.Away(hello.name)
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
        going.value = Signing.Trading(away.name)
        val site = Site(back.address)
        val got = try { traded(site, back.code, away.attempt) } finally { site.client.close() }
        if (got is SignedIn.No) { going.value = Signing.Failed(got.message); return@withLock }
        val (cookie, person) = got as SignedIn.Yes
        val old = all.value.firstOrNull { it.now.value.address == back.address }
        val fresh = Site(back.address).apply { session = SiteSession("$SESSION_COOKIE=$cookie") }
        val about = try { fresh.get("app/me").read<About>() } catch (e: CancellationException) { throw e } catch (_: Exception) { null } finally { fresh.client.close() }
        old?.end()
        phone.vault.put(back.address, cookie)
        val space = start(Company(back.address, away.name.ifEmpty { back.address.removePrefix("https://") }, about ?: (old?.now?.value?.about ?: About()).copy(person = person)), cookie)
        all.update { list -> if (old == null) list + space else list.map { if (it === old) space else it } }
        which.value = back.address; watch(space); keep(); calm()
        if (eyes.value) { space.chat.seen(true); if (about == null) space.scope.launch { space.ask() } }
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
        phone.vault.put(address, null); keep()
        val session = space.site.session
        scope.launch {
            one.withLock { space.end(); if (all.value.none { it.now.value.address == address }) phone.files.inside(space.now.value.host).clear() }
            val site = Site(address).also { it.session = session }
            try { site.post("session/logout") } catch (e: CancellationException) { throw e } catch (_: Exception) { } finally { site.client.close() }
        }
    }

    private companion object { const val FILE = "companies.json"; const val AWAY = "sign-in"; const val OWNER = "owner.json" }
}
