package im.savy.app.ui

import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.intl.Locale
import im.savy.app.Savy
import im.savy.app.account.Colours
import im.savy.app.net.newest
import im.savy.app.ui.LocalWords
import im.savy.app.ui.SavyTheme
import im.savy.app.ui.drawn

/**
 * The app. Where the person is stands in one line of text (`room/73`, `thread/73/745`, `companies`, `add`), one place a line, so that it
 * outlives a turned phone and an ended process.
 */
@Composable
fun SavyApp(savy: Savy, modifier: Modifier = Modifier) {
    val spaces by savy.spaces.collectAsState()
    val open by savy.open.collectAsState()
    val offered by savy.offered.collectAsState()
    val asPhone by savy.asPhone.collectAsState()
    val space = spaces.firstOrNull { it.now.value.address == open }
    val company = space?.now?.collectAsState()?.value
    var path by rememberSaveable { mutableStateOf("") }
    fun go(place: String) { path = if (path.isEmpty()) place else "$path\n$place" }
    val places = rememberSaveableStateHolder()
    // Led to a message: the page of its room or thread finds it and says so. Its number, 0 = none.
    var seek by rememberSaveable { mutableStateOf(0) }
    /** To a room, a thread of it (0 = none) and a message (0 = its newest). The room one is in already stays where it is; a minus = write to this person. */
    fun lead(room: Int, root: Int, message: Int) {
        if (room < 0) { val had = space?.chat?.list?.value?.rooms?.firstOrNull { it.direct && it.people == 2 && -room in it.faces }; if (had != null) lead(had.id, 0, 0) else go("new/${-room}"); return }
        val on = path.split('\n'); val at = on.indexOf("room/$room"); val to = (if (at >= 0) on.take(at + 1) else listOf("room/$room")) + if (root > 0) listOf("thread/$room/$root") else emptyList()
        path = to.joinToString("\n"); seek = message
    }
    val now = Place(open, path); val at = remember { SeekableTransitionState(now) }
    // Left: what was remembered of a page goes once it is off the screen, and only if the person is not on it or over it again. The lists stay as they were.
    val known = remember { mutableSetOf<Place>() }; val drawnNow = remember { mutableStateListOf<Place>() }
    fun back() { seek = 0; path = path.substringBeforeLast('\n', "") }
    LaunchedEffect(drawnNow.toList(), now) {
        known += drawnNow
        known.filter { it.path.isNotEmpty() && it !in drawnNow && !(it.company == now.company && "${now.path}\n".startsWith("${it.path}\n")) }.forEach { places.removeState("${it.company} ${it.path}"); known -= it }
    }
    fun columns(of: String) = of.split('\n').map { it.split('/') }.filter { it[0] in setOf("room", "thread", "sum", "talk", "bring") }.flatMap { listOf(it[1].toInt() to 0, it[1].toInt() to (if (it[0] == "talk" || it[0] == "bring") 0 else it.getOrNull(2)?.toInt() ?: 0)) }.toSet()
    // A room under its thread stays open, so that the way back leads to the same place in it; one that slides, in or out, keeps its words until it is gone.
    LaunchedEffect(space, path, drawnNow.toList()) { val here = columns(path); space?.chat?.show(drawnNow.filter { it.company == open }.flatMap { columns(it.path) }.toSet() - here + here) }
    // A notice was tapped: the room it speaks of, a thread over its room.
    val leads by savy.leads.collectAsState()
    LaunchedEffect(leads) { leads?.let { to -> path = if (to.chat > 0) "ais\nai/${to.chat}" else if (to.room == 0) "" else "room/${to.room}" + (if (to.root > 0) "\nthread/${to.room}/${to.root}" else "") + (if (to.talk > 0) "\ntalk/${to.room}/${to.talk}" else ""); seek = to.message; savy.arrivedAt(to) } }
    // A page of a CRM handed its address over, or a company was added: the places before are nobody's any more.
    LaunchedEffect(offered) { if (offered.isNotEmpty()) path = "add" }
    // Signed out of the last one: whoever signs in again begins at the rooms.
    LaunchedEffect(space == null) { if (space == null && offered.isEmpty()) path = "" }
    LaunchedEffect(open, space) { if (path == "add" || path.endsWith("\nadd")) { if (space != null && offered.isEmpty()) path = "" } }

    SavyTheme(company?.about?.colours ?: Colours(), asPhone) {
        val said = wordsOf(Locale.current.language)
        CompositionLocalProvider(LocalWords provides said) {
            val boxes = remember { Boxes() }; Written(savy, boxes)
            // The box somebody dictates into was left: the microphone stops, the last words still go there.
            LaunchedEffect(open, path) { val at = path.substringAfterLast('\n').split('/'); val here = when (at[0]) { "room" -> "${at[1]}/0"; "thread" -> "${at[1]}/${at[2]}"; "new" -> "new"; "talk" -> "talk/${at[2]}"; "ai" -> "ai/${at[1]}"; "ai-new" -> AI_NEW; else -> "" }; savy.speech?.let { s -> val b = s.state.value.box; if (b != null && (b.company != open || b.place != here)) { if (s.state.value.runs) s.stop() else s.calm() } } }
            val toasts = remember { Toasts() }; val which by rememberUpdatedState(open)
            // Whatever the CRM refused is said, wherever the person is by now.
            for (one in spaces) LaunchedEffect(one) { one.chat.acts.refused.collect { why -> toasts.say((if (one === spaces.firstOrNull { it.now.value.address == which }) "" else one.now.value.name + ": ") + why.ifEmpty { said.noAnswerNow }) } }
            for (one in spaces) LaunchedEffect(one, "ai") { one.aiChats.refused.collect { why -> toasts.say(why.ifEmpty { said.noAnswerNow }) } }
            // What can be undone belongs to its organization, and only while the app is before one's eyes: left, it is done.
            val seen by savy.isSeen.collectAsState(); LaunchedEffect(open, seen) { toasts.now = null }
            // An address of a message of this organization opens here, any other in the browser.
            val browser = LocalUriHandler.current; val led by rememberUpdatedState<(Int, Int, Int) -> Unit> { r, t, m -> lead(r, t, m) }
            val chats by rememberUpdatedState<(Int) -> Unit> { id -> if (path.substringAfterLast('\n') != "ai/$id") go("ai/$id") }
            val links = remember(browser, space) { object : UriHandler { override fun openUri(uri: String) {
                val page = space?.chat?.list?.value?.me?.page.orEmpty(); val asks = uri.substringAfter('?', "").substringBefore('#').split('&').associate { it.substringBefore('=') to (it.substringAfter('=', "").toIntOrNull() ?: 0) }
                if (page.isNotEmpty() && uri.substringBefore('?') == page.substringBefore('?') && (asks["room"] ?: 0) > 0) led(asks["room"]!!, asks["thread"] ?: 0, asks["message"] ?: 0) else if (space?.now?.value?.about?.features?.aiChat == true && uri.startsWith("${space.site.address}/") && (asks["thread_id"] ?: 0) > 0) chats(asks["thread_id"]!!) else browser.openUri(uri)
            } } }
            // The call that begins leads into its talk, once; one that goes on elsewhere has its bar.
            val call = savy.call; val c = call?.state?.collectAsState()?.value; val its = c?.spot?.takeIf { it.talk > 0 }; val inTalk = its != null && open == its.company && path.substringAfterLast('\n') == (if (its.room > 0) "talk/${its.room}/${its.talk}" else "ai/${its.talk}"); var led2 by rememberSaveable { mutableStateOf("") }; val led3 = "${its?.company} ${c?.call}"; var begun by rememberSaveable { mutableStateOf("") }; LaunchedEffect(c?.step) { if (c?.step == im.savy.app.voice.Step.CALLING) begun = path }
            LaunchedEffect(its?.talk, c?.on) { if (its != null && c.on && led2 != led3 && c.call > 0) { led2 = led3; if (open == its.company && path.substringAfterLast('\n').let { it == "room/${its.room}" || it == "thread/${its.room}/${its.root}" }) go("talk/${its.room}/${its.talk}") else if (open == its.company && its.room == 0 && !inTalk && path.substringAfterLast('\n').let { it.startsWith("ai/") || it.startsWith("room/") && path == begun }) go("ai/${its.talk}")
                // Begun before there was a conversation: its page takes the place of the one that asks for whom.
                else if (open == its.company && its.room == 0 && path.substringAfterLast('\n').startsWith("new/") && path == begun) path = (path.substringBeforeLast('\n', "") + "\nai/${its.talk}").trimStart('\n') } }
            val how = c?.let { saysOf(it).first }.orEmpty(); LaunchedEffect(c?.ended) { if (c != null && c.ended.isNotEmpty() && !inTalk) { toasts.say(how); call.calm() } }
            LaunchedEffect(call) { call?.told?.collect { toasts.say(when (it) { "over" -> said.talk.wasOver; "still" -> said.talk.micStill; else -> it }) } }
            Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Column {
                val bar = c != null && c.on && !inTalk && its != null; if (bar) CallBar(call, c) { savy.toCall() }
                CompositionLocalProvider(LocalToasts provides toasts, LocalSpeech provides savy.speech, LocalCall provides savy.call, LocalBoxes provides boxes, LocalUriHandler provides links) { Box(Modifier.weight(1f).then(if (bar) Modifier.consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)) else Modifier)) { CallAround(savy, { c, r -> if (c != open) savy.open(c); path = "room/$r" }) { Slides(at, now, ::back) { drawn ->
                    // The page that slides out is drawn as it was, not as what comes.
                    val there = spaces.firstOrNull { it.now.value.address == drawn.company }; val its = there?.now?.collectAsState()?.value
                    val place = drawn.path.substringAfterLast('\n').split('/')
                    DisposableEffect(drawn) { drawnNow += drawn; onDispose { drawnNow -= drawn } }
                    // Only the page one is on obeys: not the one that leaves, nor the one a finger looks under.
                    val on = drawn == now; val away = { if (on) back() }
                    // Names, not the objects: what is remembered under them outlives the process. The organization's too: nothing of one is ever drawn in the place of another.
                    CompositionLocalProvider(LocalSpace provides there) { places.SaveableStateProvider("${drawn.company} ${drawn.path}") {
                        when {
                            // Signed out while its page still leaves.
                            there == null && !on -> {}
                            there == null || its == null || place[0] == "add" -> AddCompanyScreen(savy, offered, back = if (space == null) null else away)
                            place[0] == "companies" -> CompaniesScreen(savy, spaces, open, away, chosen = { if (on) { savy.open(it); path = "" } }, notices = { if (on) { savy.open(it); go("notices") } }, add = { if (on) go("add") })
                            place[0] == "notices" -> NoticesScreen(savy, there, its, away)
                            place[0] == "room" || place[0] == "thread" -> ColumnScreen(savy, there, its, place[1].toInt(), place.getOrNull(2)?.toInt() ?: 0, on, if (on) seek else 0, { seek = 0 }, away, { root -> if (on) go("thread/${place[1]}/$root") }, { r, t, m -> if (on) lead(r, t, m) }) { if (on) go(it) }
                            place[0] == "talk" -> TalkScreen(savy, there, its, place[1].toInt(), place[2].toInt(), on, away, { if (on) go("bring/${place[1]}/${place[2]}") }) { m -> if (on) lead(place[1].toInt(), m, 0) }
                            place[0] == "bring" -> BringScreen(there, place[1].toInt(), place[2].toInt(), away) { root -> if (on) lead(place[1].toInt(), root, 0) }
                            place[0] == "ais" -> AiListScreen(savy, there, away, { if (on) go("ai/$it") }) { if (on) go("ai-new") }
                            place[0] == "ai" -> AiChatScreen(savy, there, place[1].toInt(), on, away, { if (on) go("ai-new") }) { if (on) go("ai/$it") }
                            place[0] == "ai-new" -> AiNewScreen(savy, there, away) { if (on) path = path.substringBeforeLast('\n') + "\nai/$it" }
                            place[0] == "about" -> AboutScreen(there, place[1].toInt(), away, { r, t, m -> if (on) lead(r, t, m) }) { if (on) path = "" }
                            place[0] == "pins" -> PinsScreen(there, place[1].toInt(), away) { r, t, m -> if (on) lead(r, t, m) }
                            place[0] == "sum" -> SumScreen(there, place[1].toInt(), place[2].toInt(), place[3].toInt(), away) { r, t, m -> if (on) lead(r, t, m) }
                            place[0] == "words" -> CallWordsScreen(there, place[1].toInt(), place[2].toInt(), place[3].toInt(), place[4].toInt(), away)
                            place[0] == "task" -> TaskScreen(there, place[1].toInt(), place[2].toInt(), away)
                            place[0] == "new" -> NewScreen(there, place[1].toInt(), { savy.toCall() }, away) { if (on) path = "room/$it" }
                            else -> RoomsScreen(savy, there, its, companies = { if (on) go("companies") }, room = { if (on) go("room/$it") }, lead = { r, t, m -> if (on) lead(r, t, m) }, thread = { r, t -> if (on) go("thread/$r/$t") }, write = { if (on) go("new/0") }, ais = { if (on) go("ais") }, page = { if (on) go(it) })
                        }
                    } }
                } } } }
                }; Box(Modifier.fillMaxSize(), Alignment.TopCenter) { Toasted(toasts) }
            }
        }
    }
}
