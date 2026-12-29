package im.savy.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import im.savy.app.Savy
import im.savy.app.Space
import im.savy.app.account.Company
import im.savy.app.account.Found
import im.savy.app.rooms.Person
import im.savy.app.rooms.Room
import im.savy.app.words.local
import kotlinx.coroutines.launch

/** The rooms of the open company, the one with the newest message first. */
@Composable
fun RoomsScreen(savy: Savy, space: Space, company: Company, companies: () -> Unit, room: (Int) -> Unit) {
    val words = LocalWords.current
    val list by space.chat.list.collectAsState(); val known by space.chat.known.collectAsState(); val offline by space.chat.offline.collectAsState()
    val spaces by savy.spaces.collectAsState()
    // Back from the sign-in the keyboard of the address stood here.
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { keyboard?.hide() }
    val unsent by space.chat.queue.waiting.collectAsState()
    val rooms = remember(list, unsent) { list.rooms.filter { r -> !r.archived || unsent.any { it.room == r.id } }.sortedByDescending { it.lastAt.orEmpty() } }
    // Something in another company: said on the way there.
    val elsewhere = spaces.filter { it !== space }.map { it.chat.list.collectAsState().value }.any { l -> l.rooms.any { it.calls > 0 } }
    Page({
        val elsewhereSaid = if (elsewhere) ", ${words.unread}" else ""
        // The organization itself stands on top, as on its own page: a tap leads to the others.
        Row(Modifier.clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = companies).semantics { contentDescription = words.switchCompany(company.name) + elsewhereSaid }.testTag("companies")) {
            Bar(company.name, words.teamChat, large = true, start = {
                Box(Modifier.padding(end = 12.dp)) {
                    Mark(space, company, 44.dp)
                    if (elsewhere) Box(Modifier.align(Alignment.TopEnd).offset(4.dp, (-4).dp).size(14.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainer).padding(2.dp).clip(CircleShape).background(MaterialTheme.colorScheme.error))
                }
            }) { Box(Modifier.size(48.dp), Alignment.Center) { Sign(Signs.choose, tint = MaterialTheme.colorScheme.onSurfaceVariant) } }
        }
    }) {
        SignedOut(savy, space, company)
        if (offline) Line(words.offline, Signs.alone)
        val asks: @Composable () -> Unit = { Column { if (!offline) Asks(savy, space, company) } }
        val foot = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        when {
            known && !company.about.features.teamChat && company.about.person.id > 0 && rooms.isEmpty() -> { asks(); Middle(words.noTeamChat(company.name)) }
            !known -> { asks(); Middle(if (offline) "" else words.loading) }
            rooms.isEmpty() -> { asks(); Middle(words.noRooms) }
            else -> {
                val at = rememberLazyListState(); val first = rooms.first().id; val led = remember { intArrayOf(first) }
                // The list holds on to the row it showed first: a room that moves to the top would stand above the screen, unseen.
                SideEffect { if (led[0] != first) { led[0] = first; if (at.firstVisibleItemIndex == 0 && at.firstVisibleItemScrollOffset == 0) at.requestScrollToItem(0) } }
                LazyColumn(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).testTag("rooms"), at, PaddingValues(top = 8.dp, bottom = foot + 8.dp)) {
                    // It scrolls with the rooms: held sideways it would leave no place for them.
                    item("asks") { asks() }
                    items(rooms, { it.id }) { r -> RoomRow(r, list.people, company.about.person.id, Modifier.animateItem()) { room(r.id) } }
                }
            }
        }
    }
}

@Composable
private fun RoomRow(r: Room, people: Map<Int, Person>, me: Int, modifier: Modifier, open: () -> Unit) {
    val words = LocalWords.current; val colours = MaterialTheme.colorScheme; val new = r.unread && !r.muted || r.calls > 0
    Row(modifier.fillMaxWidth().clickable(onClick = open).heightIn(min = 72.dp).padding(start = 16.dp, end = 16.dp, top = 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        RoomFace(r, people, 50.dp)
        Column(Modifier.weight(1f).padding(start = 13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).padding(end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(r.title, Modifier.weight(1f, false), style = MaterialTheme.typography.titleMedium, fontWeight = if (new) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
