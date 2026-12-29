package im.savy.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.SideEffect
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import im.savy.app.Savy
import im.savy.app.Space
import im.savy.app.account.Company
import im.savy.app.account.Found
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
    Column(Modifier.fillMaxSize()) {
        Bar(words.teamChat, company.name, start = {
            Box(Modifier.padding(end = 8.dp).size(48.dp).clickable(remember { MutableInteractionSource() }, ripple(bounded = false, radius = 24.dp), onClick = companies).semantics { contentDescription = words.switchCompany(company.name) }.testTag("companies"), Alignment.Center) {
                Face(company.name, 0, 40.dp, MaterialTheme.colorScheme.primary)
                if (elsewhere) Box(Modifier.align(Alignment.TopEnd).size(12.dp).clip(CircleShape).background(MaterialTheme.colorScheme.error))
            }
        })
        SignedOut(savy, space, company)
        if (offline) Line(words.offline) else Asks(savy, space, company)
        val foot = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        when {
            known && !company.about.features.teamChat && company.about.person.id > 0 && rooms.isEmpty() -> Middle(words.noTeamChat(company.name))
            !known -> Middle(if (offline) "" else words.loading)
            rooms.isEmpty() -> Middle(words.noRooms)
            else -> {
                val at = rememberLazyListState(); val first = rooms.first().id; val led = remember { intArrayOf(first) }
                // The list holds on to the row it showed first: a room that moves to the top would stand above the screen, unseen.
                SideEffect { if (led[0] != first) { led[0] = first; if (at.firstVisibleItemIndex == 0 && at.firstVisibleItemScrollOffset == 0) at.requestScrollToItem(0) } }
                LazyColumn(Modifier.fillMaxSize().testTag("rooms"), at, PaddingValues(bottom = foot)) {
                    items(rooms, { it.id }) { r ->
                        Row(Modifier.fillMaxWidth().clickable { room(r.id) }.heightIn(min = 68.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (r.direct) Face(r.title, r.faces.firstOrNull() ?: r.id, 44.dp) else Face(r.title.dropWhile { !it.isLetterOrDigit() }.ifEmpty { r.title }, r.id, 44.dp, colour(r.project?.color) ?: MaterialTheme.colorScheme.outline)
                            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                                Text(r.title, style = MaterialTheme.typography.titleMedium, fontWeight = if (r.unread) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val below = if (r.direct && r.people <= 2) "" else listOf(r.project?.name.orEmpty().takeIf { it != r.title }.orEmpty().ifEmpty { r.topic }, words.people(r.people)).filter { it.isNotEmpty() }.joinToString(" · ")
                                if (below.isNotEmpty()) Text(below, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                r.lastAt?.let { Text(short(it, words), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                Mark(r.unread && !r.muted, r.calls)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A dot: something new. A number: so many messages speak to me. */
@Composable
fun Mark(unread: Boolean, calls: Int) {
    val words = LocalWords.current; val colours = MaterialTheme.colorScheme
    if (calls > 0) Box(Modifier.padding(top = 4.dp).clip(CircleShape).background(colours.primary).heightIn(min = 22.dp).widthIn(min = 22.dp).padding(horizontal = 6.dp).semantics { contentDescription = words.callsYou(calls) }, Alignment.Center) {
        Text(if (calls > 99) "99+" else "$calls", color = colours.onPrimary, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    } else if (unread) Box(Modifier.padding(top = 8.dp, end = 5.dp).size(10.dp).clip(CircleShape).background(colours.primary).semantics { contentDescription = words.unread })
}

@Composable
fun Line(said: String) = Text(said, Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 16.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }.testTag("line"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
fun Middle(said: String) = Box(Modifier.fillMaxSize().padding(32.dp), Alignment.Center) { Text(said, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center) }

/** The CRM ended this phone's sign-in: the way back in, and nothing is lost meanwhile. */
@Composable
fun SignedOut(savy: Savy, space: Space, company: Company) {
    val out by space.site.signedOut.collectAsState(); val signing by savy.signing.collectAsState()
    if (!out) return
    val words = LocalWords.current; val scope = rememberCoroutineScope(); var wrong by remember { mutableStateOf("") }
    LaunchedEffect(signing) { if (signing !is im.savy.app.Signing.None) wrong = "" }
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer).padding(16.dp)) {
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
