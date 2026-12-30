package im.savy.app.probe

import im.savy.app.Phone
import im.savy.app.Savy
import im.savy.app.account.Found
import im.savy.app.account.lookAt
import im.savy.app.account.siteAddress
import im.savy.app.net.Site
import im.savy.app.net.SiteSession
import im.savy.app.store.Folder
import im.savy.app.store.Vault
import im.savy.app.voice.FromVoice
import im.savy.app.voice.ToVoice
import im.savy.app.voice.VoiceLine
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.refTo
import kotlinx.cinterop.toKString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.files.Path
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fread
import platform.posix.getenv
import kotlin.system.exitProcess
import kotlin.time.TimeSource

/**
 * The app's own code against a real CRM, from a terminal: the network, the session and the voice line as the phone uses them.
 *
 *     probe hello <address>
 *     probe call <address> <speech.wav>     SAVY_USER, SAVY_PASSWORD; the sound is 16-bit mono at 16 kHz
 *     probe app <address> <folder>          the app itself without a screen: it prints the page to open in a browser, then takes one
 *                                           command a line: `came <link>` · `rooms` · `open <room>` · `say <room> <words>` · `seen` · `out` · `bye`
 *
 * It prints how much was said and when, never a word, a name or a ticket.
 */
fun main(args: Array<String>) = runBlocking {
    val address = args.getOrNull(1)?.let(::siteAddress)
    when {
        address == null -> fail("usage: probe hello <address> | probe call <address> <speech.wav>")
        args[0] == "hello" -> println(lookAt(Site(address)))
        args[0] == "call" && args.size == 3 -> call(Site(address), speech(args[2]))
        args[0] == "app" && args.size == 3 -> app(address, args[2])
        else -> fail("no such thing: ${args[0]}")
    }
}

/** The vault of a terminal is a file, for trials alone. */
private class Terminal(at: String) : Phone {
    override val files = Folder(Path(at, "files"))
    override val name = "Terminal"
    override fun browse(url: String): Boolean { println("PAGE $url"); return true }
    override val vault = object : Vault {
        val kept = Folder(Path(at, "vault"))
        override fun get(name: String) = kept.read(percentOf(name))
        override fun put(name: String, value: String?) = if (value == null) kept.drop(percentOf(name)) else kept.write(percentOf(name), value)
        private fun percentOf(name: String) = name.map { if (it.isLetterOrDigit()) it else '_' }.joinToString("")
    }
}

private suspend fun app(address: String, folder: String) {
    val savy = Savy(Terminal(folder), Dispatchers.Default)
    if (savy.spaces.value.isEmpty()) { val found = savy.look(address); if (found !is Found.Crm || !savy.signIn(found.hello)) fail("no way in: $found") }
    fun chat() = savy.spaces.value.firstOrNull()?.chat
    fun tell() {
        val chat = chat() ?: return println("COMPANIES 0 ${savy.signing.value::class.simpleName}")
        val list = chat.list.value
        println("ROOMS ${list.rooms.size} unread ${list.rooms.count { it.unread }} waiting ${chat.queue.waiting.value.size} offline ${chat.offline.value} signedOut ${savy.spaces.value[0].site.signedOut.value}")
        chat.columns.value.values.forEach { c -> println("COLUMN ${c.room}/${c.root} ${c.messages.size} fresh ${c.fresh} more ${c.moreBefore} last ${c.messages.lastOrNull()?.id} seq ${c.seq}") }
    }
    while (true) {
        val line = readlnOrNull() ?: break; val (what, rest) = line.split(' ', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
        when (what) {
            "came" -> { savy.came(rest); delay(4_000) }
            "seen" -> { savy.seen(true); delay(3_000) }
            "open" -> { chat()?.open(rest.toInt()); delay(2_500) }
            "older" -> chat()?.older(rest.toInt())
            "say" -> { chat()?.send(rest.substringBefore(' ').toInt(), 0, rest.substringAfter(' ')); delay(2_500) }
            "out" -> { savy.signOut(savy.open.value); delay(2_000) }
            "bye" -> return
        }
        tell()
    }
}

private suspend fun signIn(site: Site) {
    val login = site.post("session/login", buildJsonObject { put("identifier", env("SAVY_USER")); put("password", env("SAVY_PASSWORD")) })
    val cookie = login.cookies.map { it.substringBefore(';') }.firstOrNull { it.startsWith("__Host-crm_session=") }
    if (!login.ok || cookie == null) fail("sign-in: ${login.status} ${login.code}")
    site.session = SiteSession(cookie)
    val word = site.post("session/refresh")
    if (!word.ok) fail("session: ${word.status} ${word.code}")
    site.session = SiteSession(cookie, word.data!!.jsonObject.getValue("session").jsonPrimitive.content)
}

private suspend fun call(site: Site, pcm: ByteArray) {
    val began = TimeSource.Monotonic.markNow()
    fun say(what: String) = println("${began.elapsedNow().inWholeMilliseconds} ms  $what")
    signIn(site); say("signed in")
    try {
        val call = site.post("voice/calls")
        if (!call.ok) fail("no call: ${call.status} ${call.code}")
        val ticket = call.data!!.jsonObject
        val line = VoiceLine(site, ticket.getValue("url").jsonPrimitive.content, ToVoice.hello(ticket.getValue("ticket").jsonPrimitive.content))
        var soundOfAnswer = 0; var heard = false; var answered = false; var spokenAt = 0L
        val whole = withTimeoutOrNull(90_000) {
            val mouth = launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
                for (at in pcm.indices step VoiceLine.FRAME_BYTES) { line.sound(pcm.copyOfRange(at, minOf(at + VoiceLine.FRAME_BYTES, pcm.size))); delay(40) }
                spokenAt = began.elapsedNow().inWholeMilliseconds; say("the sentence is spoken")
                while (true) { line.sound(ByteArray(VoiceLine.FRAME_BYTES)); delay(40) }
            }
            val ours = line.run { said ->
                when (said) {
                    is FromVoice.Ready -> { say("ready, sound at ${said.rate}"); mouth.start() }
                    is FromVoice.State -> say("state ${said.s}")
                    is FromVoice.Heard -> { heard = true; say("heard ${said.text.split(' ').size} words, message ${said.messageId != null}") }
                    is FromVoice.Say -> say("says ${said.text.split(' ').size} words, ${said.kind}")
                    is FromVoice.Sound -> { if (heard && soundOfAnswer == 0) say("first sound after the sentence"); if (heard) soundOfAnswer += said.pcm.size }
                    is FromVoice.Said -> if (heard && soundOfAnswer > 0) { answered = true; say("answer said, $soundOfAnswer bytes of sound"); line.hangUp() }
                    is FromVoice.End -> say("end: ${said.why}")
                    else -> {}
                }
            }
            mouth.cancel(); say(if (ours) "hung up" else "the line went down"); ours
        }
        println(if (whole == true && answered) "PASS a sentence went out and an answer came back" else "FAIL heard=$heard answered=$answered")
    } finally { site.post("session/logout"); say("signed out") }
}

private fun fail(why: String): Nothing { println("FAIL $why"); exitProcess(1) }

@OptIn(ExperimentalForeignApi::class)
private fun env(name: String) = getenv(name)?.toKString() ?: fail("$name is not set")

/** The samples of a WAV file, behind its `data` mark. */
@OptIn(ExperimentalForeignApi::class)
private fun speech(path: String): ByteArray {
    val file = fopen(path, "rb") ?: fail("cannot read $path")
    val all = ByteArray(8 * 1024 * 1024); val size = fread(all.refTo(0), 1u, all.size.toULong(), file).toInt(); fclose(file)
    val at = (0 until size - 8).firstOrNull { all.decodeToString(it, it + 4) == "data" } ?: fail("no WAV")
    return all.copyOfRange(at + 8, size)
}
