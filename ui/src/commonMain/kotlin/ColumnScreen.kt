package im.savy.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import im.savy.app.Savy
import im.savy.app.Space
import im.savy.app.account.Company
import im.savy.app.rooms.Column as Messages
import im.savy.app.rooms.Attached
import im.savy.app.rooms.Message
import im.savy.app.rooms.Person
import im.savy.app.rooms.Unsent
import im.savy.app.words.local
import im.savy.app.words.read
import im.savy.app.words.sentence
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlin.time.Clock

/** What stands in the list, the newest first: the list grows upwards, so older ones move nothing on the screen. */
private sealed interface Shown {
    val key: String
    data class Said(val message: Message, val headed: Boolean) : Shown { override val key get() = "m${message.id}" }
    /** Its key goes over to the message the CRM makes of it, so that nothing jumps. */
    data class Waits(val message: Unsent) : Shown { override val key get() = "u${message.key}" }
    data class Day(val date: LocalDate) : Shown { override val key get() = "d$date" }
    data object Fresh : Shown { override val key get() = "new" }
}

private fun shown(messages: List<Message>, unsent: List<Unsent>, freshAfter: Int, me: Int): List<Shown> {
    val out = ArrayList<Shown>(); var day: LocalDate? = null; var before: Message? = null; var said = freshAfter <= 0
    // A deleted one is told of only while something stands under it, as on the web.
    for (m in messages.filter { !it.deleted || (it.replies?.count ?: 0) > 0 }) {
        val at = local(m.at); val today = at?.date
        val newDay = today != null && today != day
        if (newDay) { out += Shown.Day(today); day = today }
        val first = !said && m.id > freshAfter && m.author != me
        if (first) { out += Shown.Fresh; said = true }
        val close = before?.let { b -> b.author == m.author && b.kind == m.kind && b.byAi == m.byAi && at != null && local(b.at)?.let { (at.date == it.date) && at.time.toSecondOfDay() - it.time.toSecondOfDay() < 300 } == true } == true
        out += Shown.Said(m, newDay || first || !close); before = m
    }
    val there = messages.mapNotNullTo(HashSet()) { it.key.ifEmpty { null } }
    unsent.filter { it.key !in there }.forEach { out += Shown.Waits(it) }
    return out.asReversed()
}

/** A room ([root] 0) or a thread of it. */
@Composable
fun ColumnScreen(savy: Savy, space: Space, company: Company, room: Int, root: Int, back: () -> Unit, thread: (Int) -> Unit) {
    val words = LocalWords.current; val chat = space.chat; val scope = rememberCoroutineScope()
    val list by chat.list.collectAsState(); val columns by chat.columns.collectAsState(); val unsent by chat.queue.waiting.collectAsState(); val offline by chat.offline.collectAsState(); val seen by savy.isSeen.collectAsState()
    val about = list.rooms.firstOrNull { it.id == room }; val column = columns[room to root] ?: Messages(room, root)
    val me = company.about.person.id
    // Where the new ones begin stands still while the room is open.
    var freshAfter by rememberSaveable { mutableIntStateOf(-1) }
    if (freshAfter < 0 && column.fresh) freshAfter = column.readTo
    val shown = remember(column.messages, unsent, freshAfter, me) { shown(column.messages, unsent.filter { it.room == room && it.root == root }, freshAfter, me) }
    val at = rememberLazyListState(); val below by remember { derivedStateOf { at.firstVisibleItemIndex > 2 } }
    val newest = shown.firstOrNull()?.key
    // One's own message may be here before what others wrote just before it: only what the column has reached counts as seen.
    val lastId = column.messages.lastOrNull { it.seq <= column.seq }?.id ?: 0; val stuck by chat.queue.stuck.collectAsState()
    var placed by rememberSaveable { mutableStateOf(false) }

    // Does the person read the end? Only their own scrolling says so, never the messages that came meanwhile, however many.
    var follows by rememberSaveable { mutableStateOf(true) }
    val shownNow by rememberUpdatedState(shown)
    // The place of whoever reads further up, by its message: after the process ended the phone has the newest page alone, and a number in the list would mean another one.
    var place by rememberSaveable { mutableIntStateOf(0) }; var into by rememberSaveable { mutableIntStateOf(0) }
    var settled by remember { mutableStateOf(!placed || follows || place == 0) }
    LaunchedEffect(at) { snapshotFlow { at.isScrollInProgress to at.firstVisibleItemIndex }.collect { (moves, first) -> if (moves && placed) follows = first <= 1 } }
    // A finger on the list, ↓ or a message sent: from then on nothing leads back to the old place.
    LaunchedEffect(at) { at.interactionSource.interactions.collect { if (it is DragInteraction.Start) settled = true } }
    LaunchedEffect(at) {
        snapshotFlow {
            // Rows that are no message (a day, a line) have no name that lasts: the lowest message counts, and how far it stands from the edge.
            // Read here, as numbers: the list moves its rows in place and calls them the same ones.
            if (!placed || !settled || follows) null
            else at.layoutInfo.visibleItemsInfo.firstNotNullOfOrNull { row -> (row.key as? String)?.takeIf { it.startsWith("m") }?.drop(1)?.toIntOrNull()?.let { it to -row.offset } }
        }.collect { if (it != null) { place = it.first; into = it.second } }
    }
    LaunchedEffect(column.fresh, offline) {
        suspend fun stand() {
            withFrameNanos {}; withFrameNanos {}
            // Deleted meanwhile: the one before it.
            val line = shownNow.indexOfFirst { it is Shown.Said && it.message.id <= place }; if (settled || line < 0) return
            at.scrollToItem(line, if ((shownNow[line] as Shown.Said).message.id == place) into else 0)
        }
        fun loaded() = chat.columns.value[room to root]
        if (settled) return@LaunchedEffect
        // What the CRM says may still take the place of what the phone had: for now, not for good.
        if (!column.fresh) { if (loaded()?.messages.orEmpty().any { it.id == place }) stand(); return@LaunchedEffect }
        for (page in 1..20) {
            // A screen of older ones above it too, or the list ends before it and it stands elsewhere.
            val had = loaded() ?: return@LaunchedEffect; if (settled || !had.moreBefore || had.messages.count { it.id < place } >= 30) break
            chat.older(room, root)
            // No answer: once more when the network is back.
            if (loaded()?.messages?.size == had.messages.size) return@LaunchedEffect
        }
        stand(); settled = true
    }
    LaunchedEffect(column.fresh, freshAfter) {
        if (placed || !column.fresh) return@LaunchedEffect
        // The first new one may stand before what is loaded.
        for (page in 1..6) {
            val had = chat.columns.value[room to root] ?: break
            if (freshAfter <= 0 || !had.moreBefore || (had.messages.firstOrNull { it.id != root }?.id ?: 0) <= freshAfter) break
            chat.older(room, root)
        }
        withFrameNanos {}; withFrameNanos {}
        val line = shownNow.indexOf(Shown.Fresh)
        // Many new ones: begin where they begin, in the upper part of the screen.
        if (line > 6) { follows = false; at.scrollToItem(line, -at.layoutInfo.viewportSize.height * 2 / 3) }
        placed = true
    }
    // A new one comes into sight for whoever reads the end; whoever reads further up is left alone.
    LaunchedEffect(newest) { if (placed && follows) at.scrollToItem(0) }
    LaunchedEffect(lastId, below, seen, column.fresh, offline, placed, settled) { if (placed && settled && seen && column.fresh && !below && !offline && lastId > 0) chat.read(room, root, lastId) }
    val top by remember { derivedStateOf { (at.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= at.layoutInfo.totalItemsCount - 8 } }
    LaunchedEffect(top, column.moreBefore, column.messages.firstOrNull()?.id, column.fresh, offline) { if (top && column.moreBefore && column.fresh) chat.older(room, root) }

    // Held sideways with the keyboard up there is room for the talk and the box alone.
    val density = LocalDensity.current; val room4all = with(density) { (LocalWindowInfo.current.containerSize.height - WindowInsets.ime.getBottom(density)).toDp() }
    val tight = room4all < 320.dp && WindowInsets.ime.getBottom(density) > 0
    Column(Modifier.fillMaxSize()) {
        if (tight) Box(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)))
        else Bar(if (root > 0) words.thread else about?.title.orEmpty(), if (root > 0) about?.title.orEmpty() else about?.let { if (it.direct && it.people <= 2) "" else words.people(it.people) }.orEmpty(), back)
        SignedOut(savy, space, company)
        if (offline && !tight) Line(words.offline)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (shown.isEmpty()) Middle(if (column.fresh) words.noMessages else if (about == null && !offline && list.rooms.isNotEmpty()) words.closed else if (offline) "" else words.loading)
            else LazyColumn(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).testTag("messages"), at, PaddingValues(horizontal = 12.dp, vertical = 10.dp), reverseLayout = true) {
                items(shown, { it.key }, { it::class }) { one ->
                    when (one) {
                        is Shown.Said -> if (one.message.kind == "event") Event(sentence(one.message.html)) else Said(space, one.message, one.headed, one.message.author == me && !one.message.byAi, list.people, me, if (root == 0) ({ thread(if (one.message.root > 0) one.message.root else one.message.id) }) else null)
                        is Shown.Waits -> Waits(one.message, one.message.key in stuck, { chat.queue.again(one.message.key) }, { chat.queue.drop(one.message.key) })
                        is Shown.Day -> Event(dayOf(one.date, words))
                        Shown.Fresh -> Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.primary)
                            Text(words.fresh, Modifier.padding(horizontal = 10.dp), color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.labelLarge)
                            HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
            if (below) SmallFloatingActionButton({ follows = true; settled = true; scope.launch { at.scrollToItem(0) } }, Modifier.align(Alignment.BottomEnd).padding(16.dp).size(48.dp).semantics { contentDescription = words.newest }, containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer) { Text("↓", Modifier.clearAndSetSemantics {}, fontSize = 22.sp) }
        }
        if (about?.can?.write == false) Text(words.closed, Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(16.dp), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        else Composer(space, "$room/$root", tight) { text, files -> follows = true; settled = true; chat.send(room, root, text, files) }
    }
}

private fun dayOf(date: LocalDate, words: Words): String {
    val today = local(Clock.System.now().toString())!!.date
    return when (today.toEpochDays() - date.toEpochDays()) { 0L -> words.today; 1L -> words.yesterday; else -> words.date(date.day, date.month.ordinal + 1, date.year) }
}

@Composable
private fun Event(said: String) = Text(said, Modifier.fillMaxWidth().padding(vertical = 10.dp, horizontal = 24.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)

@Composable
private fun Said(space: Space, m: Message, headed: Boolean, mine: Boolean, people: Map<Int, Person>, me: Int, thread: (() -> Unit)?) {
    val words = LocalWords.current; val colours = MaterialTheme.colorScheme
    val name = people[m.author]?.name.orEmpty().ifEmpty { words.somebody }
    Row(Modifier.fillMaxWidth().padding(top = if (headed) 10.dp else 2.dp), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
        if (!mine) Box(Modifier.width(44.dp)) { if (headed) Face(name, m.author, 36.dp) }
        Column(Modifier.weight(1f, false).widthIn(max = 560.dp).padding(start = if (mine) 20.dp else 0.dp), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
            if (headed) Row(Modifier.padding(bottom = 3.dp, start = 2.dp, end = 2.dp), verticalAlignment = Alignment.Bottom) {
                if (!mine) Text(name + if (m.byAi) " 🤖" else "", Modifier.weight(1f, false).padding(end = 8.dp), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                local(m.at)?.let { Text(clock(it), style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant) }
            }
            if (m.deleted) Text(words.deleted, style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic, color = colours.onSurfaceVariant)
            else {
                val arrow: @Composable () -> Unit = {
                    if (thread != null && (m.replies?.count ?: 0) == 0 && m.root == 0) Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClick = thread).semantics { contentDescription = words.reply }.testTag("reply"), Alignment.Center) { Text("↩", Modifier.clearAndSetSemantics {}, fontSize = 18.sp, color = colours.onSurfaceVariant) }
                }
                if (m.md.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                    if (mine) arrow()
                    Surface(Modifier.weight(1f, false), shape = RoundedCornerShape(14.dp), color = if (mine) colours.primaryContainer else colours.surfaceVariant, contentColor = colours.onSurface) {
                    SelectionContainer { Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) { Read(remember(m.id, m.seq, m.md) { read(m.md) }, me) } }
                    }
                    if (!mine) arrow()
                }
                if (m.files.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                    if (mine && m.md.isEmpty()) arrow()
                    Column(Modifier.weight(1f, false), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) { m.files.forEach { Filed(space, it) } }
                    if (!mine && m.md.isEmpty()) arrow()
                }
                if (m.edited) Text(words.edited, Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant)
                for (job in m.jobs) Text("🤖 ${people[job.agent]?.name.orEmpty().ifEmpty { words.somebody }} ${words.job[job.state].orEmpty()}${if (job.title.isEmpty()) "" else ": ${job.title}"}", Modifier.padding(4.dp), style = MaterialTheme.typography.bodyMedium, color = colours.onSurfaceVariant)
            }
            val replies = m.replies?.count ?: 0
            if (thread != null && (replies > 0 || (m.root > 0 && !m.deleted))) {
                Text(if (replies > 0) "💬 ${words.replies(replies)}" else "💬 ${words.thread}", Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = thread).heightIn(min = 44.dp).padding(horizontal = 10.dp, vertical = 11.dp).testTag("thread"), style = MaterialTheme.typography.labelLarge, color = colours.onPrimaryContainer)
            }
        }
    }
}

@Composable
private fun Waits(m: Unsent, stuck: Boolean, again: () -> Unit, drop: () -> Unit) {
    val words = LocalWords.current; val colours = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(top = 10.dp, start = 44.dp), horizontalAlignment = Alignment.End) {
        if (m.text.isNotEmpty()) Surface(shape = RoundedCornerShape(14.dp), color = if (m.refused.isEmpty()) colours.primaryContainer else colours.errorContainer, contentColor = colours.onSurface) { Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) { Read(remember(m.text) { read(m.text) }, 0) } }
        for (file in m.files) Box(Modifier.padding(top = 4.dp)) { Chosen(file, null) }
        if (m.refused.isEmpty()) Text("🕓", Modifier.padding(horizontal = 4.dp).semantics { contentDescription = words.waiting }, style = MaterialTheme.typography.bodySmall)
        else Text(words.notSent(m.refused), Modifier.padding(4.dp), color = colours.error, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End)
        if (stuck || m.refused.isNotEmpty()) Row { TextButton(drop) { Text(words.drop) }; TextButton(again) { Text(words.again) } }
    }
}

/** The box to write in, docked above the keyboard. What was begun stays with its room. */
@Composable
private fun Composer(space: Space, place: String, tight: Boolean, send: (String, List<Attached>) -> Unit) {
    val words = LocalWords.current; val chosen by space.attached.waiting.collectAsState(); val files = chosen[place].orEmpty(); var unread by remember { mutableStateOf(false) }
    val ways = picker(space.outbox) { had, whole -> unread = !space.attached.add(place, had) || !whole }
    var text by rememberSaveable(place) { mutableStateOf(space.drafts[place].orEmpty()) }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))) {
        if (unread) Line(words.leftOut)
        if (files.isNotEmpty() && !tight) ChosenOnes(files) { space.attached.drop(place, it) }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = if (tight) 2.dp else 8.dp), verticalAlignment = Alignment.Bottom) {
            if (ways != null && !tight) Clip(ways)
            OutlinedTextField(text, { text = it; space.drafts[place] = it }, Modifier.weight(1f).testTag("write"), placeholder = { Text(words.write) }, maxLines = if (tight) 1 else 6, shape = RoundedCornerShape(22.dp), keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences))
            Button({ send(text, space.attached.take(place)); text = ""; space.drafts.remove(place) }, Modifier.padding(start = 8.dp).size(56.dp).semantics { contentDescription = words.send }.testTag("send"), enabled = text.isNotBlank() || files.isNotEmpty(), shape = CircleShape, contentPadding = PaddingValues(0.dp)) { Text("➤", Modifier.clearAndSetSemantics {}, fontSize = 20.sp) }
        }
        }
    }
}
