package im.savy.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import im.savy.app.Savy
import im.savy.app.Signing
import im.savy.app.Space
import im.savy.app.account.Back
import im.savy.app.account.Company
import im.savy.app.account.Found
import im.savy.app.net.newest
import im.savy.app.rooms.Finds
import im.savy.app.rooms.Hit
import im.savy.app.rooms.Hits
import im.savy.app.rooms.MyThread
import im.savy.app.rooms.Person
import im.savy.app.rooms.Room
import im.savy.app.ui.LocalWords
import im.savy.app.words.bare
import im.savy.app.words.local
import kotlin.time.Clock
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDateTime

/** The rooms of the open company, the one with the newest message first. */
@Composable
fun RoomsScreen(savy: Savy, space: Space, company: Company, companies: () -> Unit, room: (Int) -> Unit, lead: (Int, Int, Int) -> Unit, thread: (Int, Int) -> Unit, write: () -> Unit, ais: () -> Unit = {}, page: (String) -> Unit = {}) {
    val words = LocalWords.current; val w = words.rooms
    val list by space.chat.list.collectAsState(); val known by space.chat.known.collectAsState(); val offline by space.chat.offline.collectAsState()
    val spaces by savy.spaces.collectAsState()
    // Back from the sign-in the keyboard of the address stood here.
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { keyboard?.hide() }
    val unsent by space.chat.queue.waiting.collectAsState()
    val away by space.chat.acts.awayRooms.collectAsState(); val edits by space.edits.collectAsState()
    var q by rememberSaveable { mutableStateOf("") }; var filter by rememberSaveable { mutableStateOf("") }; val threads by space.chat.doors.threads.collectAsState(); val seen by savy.isSeen.collectAsState()
    val rooms = remember(list, unsent, away) { list.rooms.filter { r -> (!r.archived || unsent.any { it.room == r.id }) && r.id !in away }.sortedByDescending { it.lastAt.orEmpty() } }
    val new = rooms.count { it.unread && !it.muted || it.calls > 0 }; val mine = rooms.count { it.calls > 0 }
    val shown = remember(rooms, q, filter) { rooms.filter { r -> if (q.isNotBlank()) matches(r.title, q) else when (filter) { "unread" -> r.unread && !r.muted || r.calls > 0; "calls" -> r.calls > 0; "direct" -> r.direct; else -> true } } }
    // My threads are asked for while they are looked at, and again when a room changed.
    var busy by remember { mutableStateOf(false) }; val moved = if (filter == "threads") rooms.maxOfOrNull { it.lastAt.orEmpty() }.orEmpty() + rooms.sumOf { it.seq } else ""
    LaunchedEffect(moved, seen, offline) { if (moved.isNotEmpty() && seen) { if (threads != null) delay(1_500); space.chat.doors.threads(false) } }
    // What a word finds beyond my own rooms.
    var finds by remember { mutableStateOf<Finds?>(null) }; var hits by remember { mutableStateOf<Hits?>(null) }; var searching by remember { mutableStateOf(false) }
    LaunchedEffect(q.trim(), offline) {
        val word = q.trim(); if (word.isEmpty()) { finds = null; hits = null; searching = false; return@LaunchedEffect }
        searching = true; delay(250)
        coroutineScope { launch { finds = space.chat.doors.find(word) }; launch { hits = if (word.length > 1) space.chat.doors.search(word) else null } }
        searching = false
    }
    var archive by remember { mutableStateOf<List<Room>?>(null) }; val scope = rememberCoroutineScope()
    // Something in another company: said on the way there.
    val elsewhere = spaces.filter { it !== space }.map { it.chat.list.collectAsState().value }.any { l -> l.rooms.any { it.calls > 0 } }
    Page({
        val elsewhereSaid = if (elsewhere) ", ${words.unread}" else ""
        // The organization itself stands on top, as on its own page: a tap leads to the others.
        Bar(company.name, words.teamChat, large = true, press = Modifier.clickable(role = Role.Button, onClick = companies).semantics { contentDescription = words.switchCompany(company.name) + elsewhereSaid }.testTag("companies"), start = {
            Box(Modifier.padding(end = 12.dp)) {
                Mark(space, company, 44.dp)
                if (elsewhere) Box(Modifier.align(Alignment.TopEnd).offset(4.dp, (-4).dp).size(14.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainer).padding(2.dp).clip(CircleShape).background(MaterialTheme.colorScheme.error))
            }
        }) { Box(Modifier.size(48.dp), Alignment.Center) { Sign(Signs.choose, tint = MaterialTheme.colorScheme.onSurfaceVariant) } }
    }) {
        SignedOut(savy, space, company)
        if (offline) Line(words.offline, Signs.alone)
        val asks: @Composable () -> Unit = { Column { if (!offline) Asks(savy, space, company) } }
        val aiChats = company.about.features.aiChat
        val foot = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        when {
            known && !company.about.features.teamChat && company.about.person.id > 0 && rooms.isEmpty() -> { asks(); Box(Modifier.weight(1f)) { Middle(words.noTeamChat(company.name)) } }
            !known -> { asks(); Box(Modifier.weight(1f)) { Middle(if (offline) "" else words.loading) } }
            else -> {
                val at = rememberLazyListState(); val first = rooms.firstOrNull()?.id ?: 0; val led = remember { intArrayOf(first) }
                // The list holds on to the row it showed first: a room that moves to the top would stand above the screen, unseen.
                SideEffect { if (led[0] != first) { led[0] = first; if (at.firstVisibleItemIndex == 0 && at.firstVisibleItemScrollOffset == 0) at.requestScrollToItem(0) } }
                LazyColumn(Modifier.weight(1f).fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).testTag("rooms"), at, PaddingValues(top = 8.dp, bottom = (if (aiChats) 0.dp else foot) + 8.dp)) {
                    // It scrolls with the rooms: held sideways it would leave no place for them.
                    item("asks") { asks() }
                    item("search") {
                        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            SearchField(q, w.search, Modifier.weight(1f)) { q = it }
                            Tap(Signs.add, w.newChat, Modifier.padding(start = 4.dp).testTag("new"), MaterialTheme.colorScheme.onPrimaryContainer, 26.dp, write)
                        }
                    }
                    if (q.isBlank()) item("filters") {
                        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
                            // A filter that is on goes off with a second press.
                            for ((id, said, n) in listOf(Triple("", w.all, 0), Triple("unread", w.unread, new), Triple("calls", w.forMe, mine), Triple("direct", w.direct, 0), Triple("threads", w.threads, 0))) Filter(said, n, filter == id, id.ifEmpty { "all" }) { filter = if (filter == id) "" else id }
                        }
                    }
                    if (q.isBlank() && filter == "threads") {
                        val all = threads
                        if (all == null) item("wait") { Said(if (offline) words.noAnswerNow else words.loading) } else if (all.threads.isEmpty()) item("none") { Said(w.noThreads) }
                        items(all?.threads.orEmpty(), { "t${it.root.id}" }) { t -> ThreadRow(t, list.people) { thread(t.room.id, t.root.id) } }
                        if (all?.more == true) item("more") { TextButton({ if (!busy) { busy = true; scope.launch { space.chat.doors.threads(true); busy = false } } }, Modifier.fillMaxWidth()) { Text(w.more) } }
                        return@LazyColumn
                    }
                    if (q.isNotBlank() && shown.isNotEmpty()) item("h1") { Heading(w.rooms) }
                    items(shown, { it.id }) { r -> RoomRow(r, list.people, company.about.person.id, Modifier.animateItem(), !space.drafts["${r.id}/0"].isNullOrBlank() || edits.keys.any { it.startsWith("${r.id}/") }) { room(r.id) } }
                    if (q.isNotBlank()) {
                        val open = finds?.open.orEmpty(); val talks = rooms.filter { it.direct && it.people == 2 }.flatMap { it.faces }.toSet()
                        val people = (finds?.found.orEmpty().filter { it !in talks }.take(20) + finds?.colleagues.orEmpty().filter { it !in talks }).filter { it != list.me.id }.distinct(); val found = hits?.hits.orEmpty()
                        if (open.isNotEmpty()) { item("h2") { Heading(w.openRooms) }; items(open, { "o${it.id}" }) { r -> RoomRow(r, list.people, company.about.person.id, Modifier) { room(r.id) } } }
                        if (people.isNotEmpty()) { item("h3") { Heading(w.people) }; items(people, { "p$it" }) { id -> PersonRow(list.people[id], id, false, if (list.people[id]?.isAi == true) w.colleague else "") { lead(-id, 0, 0) } } }
                        if (found.isNotEmpty()) { item("h4") { Heading(w.messages) }; items(found, { "m${it.message.id}" }) { h -> HitRow(h, q, list.people) { val c = h.message.call; val at = c?.found; if (at != null) page("words/${h.room.id}/${h.message.id}/${c.id}/${at.id}") else lead(h.room.id, h.root, h.message.id) } } }
                        if (hits?.more == true) item("more") { TextButton({ if (!busy) { busy = true; val word = q.trim(); scope.launch { val was = hits; space.chat.doors.search(word, 0, was?.hits?.lastOrNull()?.message?.id ?: 0)?.let { if (q.trim() == word) hits = it.copy(hits = was?.hits.orEmpty() + it.hits) }; busy = false } } }, Modifier.fillMaxWidth()) { Text(w.more) } }
                        if (shown.isEmpty() && open.isEmpty() && people.isEmpty() && found.isEmpty()) item("none") { Said(if (searching) words.loading else if (offline) words.noAnswerNow else w.nothing) }
                    } else {
                        if (shown.isEmpty()) item("none") { Said(when (filter) { "" -> words.noRooms; "direct" -> w.noDirect; else -> w.allRead }) }
                        if (filter.isEmpty()) {
                            item("archive") { Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { if (archive != null) archive = null else scope.launch { archive = space.chat.doors.archived() } }.heightIn(min = 52.dp).padding(horizontal = 28.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Sign(Signs.archive, 20.dp, MaterialTheme.colorScheme.onSurfaceVariant); Text(w.archive, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
                            val old = archive
                            if (old?.isEmpty() == true) item("no-archive") { Said(w.nothing) }
                            items(old.orEmpty().filter { o -> rooms.none { it.id == o.id } }, { "a${it.id}" }) { r -> RoomRow(r, list.people, company.about.person.id, Modifier) { room(r.id) } }
                        }
                    }
                }
            }
        }
        if (aiChats) AiFootLine(savy, space, ais)
    }
}

@Composable
private fun Said(said: String) = Text(said, Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 28.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)

@Composable
fun Filter(said: String, n: Int, on: Boolean, tag: String, press: () -> Unit) {
    val sight = remember { BringIntoViewRequester() }; LaunchedEffect(on) { if (on && tag != "all") sight.bringIntoView() }
    val colours = MaterialTheme.colorScheme; val ink = if (on) colours.onPrimaryContainer else colours.onSurfaceVariant
    Row(Modifier.bringIntoViewRequester(sight).clip(CircleShape).background(if (on) colours.primaryContainer else colours.surfaceVariant).then(if (on) Modifier.border(1.dp, colours.primary, CircleShape) else Modifier).selectable(on, role = Role.Tab, onClick = press).heightIn(min = 40.dp).padding(horizontal = 14.dp).testTag("filter-$tag"), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Text(said, style = MaterialTheme.typography.labelLarge, color = ink); if (n > 0) Text("$n", style = MaterialTheme.typography.labelMedium, color = ink) }
}

/** One of my threads: how it began, who wrote last, where and when. A muted one is pale. */
@Composable
private fun ThreadRow(t: MyThread, people: Map<Int, Person>, open: () -> Unit) {
    val words = LocalWords.current; val colours = MaterialTheme.colorScheme; val by = people[t.last.author]; val name = by?.name.orEmpty().ifEmpty { words.somebody }
    Row(Modifier.fillMaxWidth().clickable(onClick = open).alpha(if (t.muted) 0.65f else 1f).heightIn(min = 72.dp).padding(horizontal = 16.dp, vertical = 9.dp).testTag("my-thread"), verticalAlignment = Alignment.CenterVertically) {
        Face(name, t.last.author, 50.dp, photo = by?.avatar.orEmpty())
        Column(Modifier.weight(1f).padding(start = 13.dp)) {
            Row { Text(if (t.root.deleted) words.rooms.threadGone else gist(t.root), Modifier.weight(1f).padding(end = 10.dp), style = MaterialTheme.typography.titleMedium, fontWeight = if (t.unread) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(short(t.last.at, words), style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant, maxLines = 1) }
            Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(words.lastBy(name.substringBefore(' '), gist(t.last)), style = MaterialTheme.typography.bodyMedium, color = if (t.unread) colours.onSurface else colours.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(t.room.title, style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }; Badge(t.unread, 0) }
        }
    }
}

/** A message a word was found in; the words around it. */
@Composable
private fun HitRow(h: Hit, q: String, people: Map<Int, Person>, open: () -> Unit) {
    val words = LocalWords.current; val colours = MaterialTheme.colorScheme; val name = h.author.ifEmpty { words.somebody }
    val said = remember(h, q) {
        val text = h.plain.ifEmpty { h.message.files.joinToString(", ") { it.name } }; val word = bare(q.trim()).split(' ')[0]; val at = bare(text).indexOf(word); val cut = if (at > 40) "…" + text.drop(at - 30) else text
        buildAnnotatedString { append(cut); val on = bare(cut).indexOf(word); if (on >= 0 && word.isNotEmpty()) addStyle(SpanStyle(fontWeight = FontWeight.Bold), on, minOf(cut.length, on + word.length)) }
    }
    Row(Modifier.fillMaxWidth().clickable(onClick = open).heightIn(min = 64.dp).padding(horizontal = 20.dp, vertical = 8.dp).testTag("hit"), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Face(name, h.message.author, 38.dp, photo = people[h.message.author]?.avatar.orEmpty())
        Column(Modifier.weight(1f)) { Text(said, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis); Text(listOf(name, h.room.name.takeIf { it != name }.orEmpty(), short(h.message.at, words)).filter { it.isNotEmpty() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

@Composable
private fun RoomRow(r: Room, people: Map<Int, Person>, me: Int, modifier: Modifier, draft: Boolean = false, open: () -> Unit) {
    val words = LocalWords.current; val colours = MaterialTheme.colorScheme; val new = r.unread && !r.muted || r.calls > 0
    Row(modifier.fillMaxWidth().clickable(onClick = open).heightIn(min = 72.dp).padding(start = 16.dp, end = 16.dp, top = 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        RoomFace(r, people, 50.dp)
        Column(Modifier.weight(1f).padding(start = 13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).padding(end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(r.title, Modifier.weight(1f, false), style = MaterialTheme.typography.titleMedium, fontWeight = if (new) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (draft) Box(Modifier.padding(start = 6.dp).semantics { contentDescription = words.rooms.draft }) { Sign(Signs.edit, 15.dp, colours.onPrimaryContainer) }
                if (r.muted) Box(Modifier.padding(start = 6.dp).semantics { contentDescription = words.muted }) { Sign(Signs.silent, 15.dp, colours.onSurfaceVariant) }
                }
                r.lastAt?.let { Text(short(it, words), style = MaterialTheme.typography.bodySmall, color = if (new) colours.onPrimaryContainer else colours.onSurfaceVariant, maxLines = 1) }
            }
            Row(Modifier.padding(top = 2.dp).heightIn(min = 22.dp), verticalAlignment = Alignment.CenterVertically) {
                val last = r.last
                // An older CRM does not say what was written last: then where the room belongs.
                val below = if (last != null) (if (last.author == me && !last.byAi) words.lastBy(words.you, last.text) else if (r.direct && r.people <= 2) last.text else words.lastBy(last.by.substringBefore(' '), last.text))
                    else if (r.direct && r.people <= 2) "" else r.project?.name.orEmpty().takeIf { it != r.title }.orEmpty().ifEmpty { r.topic }.ifEmpty { words.people(r.people) }
                Text(below, Modifier.weight(1f).padding(end = 8.dp), style = MaterialTheme.typography.bodyMedium, color = if (new) colours.onSurface else colours.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Badge(r.unread && !r.muted, r.calls)
            }
        }
    }
}

/** Who one talks with is round; a room has corners and its project's colour, without one the quiet colour of the organization. */
@Composable
fun RoomFace(r: Room, people: Map<Int, Person>, size: Dp) {
    if (r.direct && r.people <= 2) Face(r.title, r.faces.firstOrNull() ?: r.id, size, photo = people[r.faces.firstOrNull()]?.avatar.orEmpty())
    else Face(r.title.dropWhile { !it.isLetterOrDigit() }.ifEmpty { r.title }, r.id, size, colour(r.project?.color) ?: if (r.direct) null else MaterialTheme.colorScheme.primaryContainer, square = !r.direct, ink = if (r.project?.color.isNullOrEmpty() && !r.direct) MaterialTheme.colorScheme.onPrimaryContainer else null)
}

/** A dot: something new. A number: so many messages speak to me. */
@Composable
fun Badge(unread: Boolean, calls: Int) {
    val words = LocalWords.current; val colours = MaterialTheme.colorScheme
    if (calls > 0) Box(Modifier.clip(CircleShape).background(colours.primary).heightIn(min = 22.dp).widthIn(min = 22.dp).padding(horizontal = 7.dp, vertical = 2.dp).semantics { contentDescription = words.callsYou(calls) }, Alignment.Center) {
        Text(if (calls > 99) "99+" else "$calls", color = colours.onPrimary, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    } else if (unread) Box(Modifier.padding(end = 5.dp).size(11.dp).clip(CircleShape).background(colours.primary).semantics { contentDescription = words.unread })
}

@Composable
fun Line(said: String, sign: ImageVector? = null) = Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).padding(horizontal = 16.dp, vertical = 9.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }.testTag("line"), verticalAlignment = Alignment.CenterVertically) {
    if (sign != null) Sign(sign, 18.dp, MaterialTheme.colorScheme.onSurfaceVariant, Modifier.padding(end = 10.dp))
    Text(said, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun Middle(said: String) = Box(Modifier.fillMaxSize().padding(32.dp), Alignment.Center) { Text(said, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center) }

/** The CRM ended this phone's sign-in: the way back in, and nothing is lost meanwhile. */
@Composable
fun SignedOut(savy: Savy, space: Space, company: Company) {
    val out by space.site.signedOut.collectAsState(); val signing by savy.signing.collectAsState()
    if (!out) return
    val words = LocalWords.current; val scope = rememberCoroutineScope(); var wrong by remember { mutableStateOf("") }
    LaunchedEffect(signing) { if (signing !is im.savy.app.Signing.None) wrong = "" }
    Column(Modifier.padding(12.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.errorContainer).padding(16.dp)) {
        Text(wrong.ifEmpty { if (signing is im.savy.app.Signing.Away) "" else said(signing, words) }.ifEmpty { words.signedOut(company.name) }, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyLarge)
        Button({ scope.launch { wrong = when (val found = savy.look(company.address)) { is Found.Crm -> if (found.hello.connect.isEmpty()) words.switchedOff(company.name) else if (savy.signIn(found.hello)) "" else words.noBrowser; else -> words.noAnswer(company.host) } } }, Modifier.padding(top = 10.dp).testTag("again")) { Text(words.signInAgain) }
    }
}

/** When, as short as a list has room for. */
fun short(at: String, words: Words): String {
    val then = local(at) ?: return ""; val now = local(kotlin.time.Clock.System.now().toString())!!
    val days = now.date.toEpochDays() - then.date.toEpochDays()
    return if (days == 0L) clock(then) else if (days == 1L) words.yesterday else words.date(then.date.day, then.date.month.ordinal + 1, if (then.date.year == now.date.year) 0 else then.date.year)
}

fun clock(at: kotlinx.datetime.LocalDateTime) = "${at.hour}:${at.minute.toString().padStart(2, '0')}"
