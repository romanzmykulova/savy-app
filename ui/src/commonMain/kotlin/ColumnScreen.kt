package im.savy.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import im.savy.app.Savy
import im.savy.app.Space
import im.savy.app.account.Company
import im.savy.app.rooms.Column as Messages
import im.savy.app.rooms.Message
import im.savy.app.rooms.Unsent
import im.savy.app.words.local
import im.savy.app.words.read
import im.savy.app.words.sentence
import kotlin.time.Clock
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate

/** What stands in the list, the newest first: the list grows upwards, so older ones move nothing on the screen. */
private sealed interface Shown {
    val key: String
    /** [headed] = the first of what one person said in a row, [ends] = the last. */
    data class Said(val message: Message, val headed: Boolean, val ends: Boolean = true) : Shown { override val key get() = "m${message.id}" }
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
        if (!(newDay || first || !close)) (out.lastOrNull() as? Shown.Said)?.let { out[out.lastIndex] = it.copy(ends = false) }
        out += Shown.Said(m, newDay || first || !close); before = m
    }
    val there = messages.mapNotNullTo(HashSet()) { it.key.ifEmpty { null } }
    unsent.filter { it.key !in there }.forEach { out += Shown.Waits(it) }
    return out.asReversed()
}

/** A room ([root] 0) or a thread of it. [on] = the page the person is on: only there anything counts as read. */
@Composable
fun ColumnScreen(savy: Savy, space: Space, company: Company, room: Int, root: Int, on: Boolean, back: () -> Unit, thread: (Int) -> Unit) {
    val words = LocalWords.current; val chat = space.chat; val scope = rememberCoroutineScope()
    val list by chat.list.collectAsState(); val columns by chat.columns.collectAsState(); val unsent by chat.queue.waiting.collectAsState(); val offline by chat.offline.collectAsState(); val seen by savy.isSeen.collectAsState()
    val about = list.rooms.firstOrNull { it.id == room }; val column = columns[room to root] ?: Messages(room, root)
    val me = company.about.person.id
    // Where the new ones begin stands still while the room is open.
    var freshAfter by rememberSaveable { mutableIntStateOf(-1) }
    if (freshAfter < 0 && column.fresh) freshAfter = column.readTo
    val shown = remember(column.messages, unsent, freshAfter, me) { shown(column.messages, unsent.filter { it.room == room && it.root == root }, freshAfter, me) }
    val at = rememberLazyListState()
    // The newest row is out of sight: nothing counts as read, and an arrow leads there. The arrow waits a moment, for a new message is on its way into sight.
    val below by remember { derivedStateOf { at.firstVisibleItemIndex > 0 } }; var arrow by remember { mutableStateOf(false) }
    LaunchedEffect(below) { if (below) delay(200); arrow = below }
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
    var touched by remember { mutableStateOf(false) }
    LaunchedEffect(at) { at.interactionSource.interactions.collect { if (it is DragInteraction.Start) { settled = true; touched = true } } }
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
        if (line > 6) {
            follows = false; val up = -at.layoutInfo.viewportSize.height * 2 / 3; at.scrollToItem(line, up)
            // Nearly the end already: then the end, as long as the first new one stays in sight there.
            if (at.firstVisibleItemIndex <= 1) { at.scrollToItem(0); withFrameNanos {}; if (at.layoutInfo.visibleItemsInfo.any { it.index == line }) follows = true else at.scrollToItem(line, up) }
        }
        // What came since the phone last knew stands under what it had: the newest one into sight.
        else if (!touched) at.scrollToItem(0)
        placed = true
    }
    // A new one comes into sight for whoever reads the end; whoever reads further up is left alone.
    LaunchedEffect(newest) { if (placed && follows) at.scrollToItem(0) }
    LaunchedEffect(lastId, below, seen, on, column.fresh, offline, placed, settled) { if (on && placed && settled && seen && column.fresh && !below && !offline && lastId > 0) chat.read(room, root, lastId) }
    val top by remember { derivedStateOf { (at.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= at.layoutInfo.totalItemsCount - 8 } }
    LaunchedEffect(top, column.moreBefore, column.messages.firstOrNull()?.id, column.fresh, offline) { if (top && column.moreBefore && column.fresh) chat.older(room, root) }

    var asked by remember { mutableStateOf<Message?>(null) }; val open by rememberUpdatedState(thread)
    val reacts = about?.can?.write == true && about.inside
    val told = remember(space, list.people, me, reacts, root) { Talk(space, list.people, me, reacts, if (root == 0) ({ open(it) }) else null) { asked = it } }
    asked?.let { m -> Asked(told, column.messages.firstOrNull { it.id == m.id } ?: m) { asked = null } }

    // Held sideways with the keyboard up there is room for the talk and the box alone.
    val density = LocalDensity.current; val room4all = with(density) { (LocalWindowInfo.current.containerSize.height - WindowInsets.ime.getBottom(density)).toDp() }
    val tight = room4all < 320.dp && WindowInsets.ime.getBottom(density) > 0
    val talk: @Composable ColumnScope.() -> Unit = {
        if (!tight) SignedOut(savy, space, company)
        if (offline && !tight) Line(words.offline, Signs.alone)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (shown.isEmpty()) Middle(if (column.fresh) words.noMessages else if (about == null && !offline && list.rooms.isNotEmpty()) words.closed else if (offline) "" else words.loading)
            else LazyColumn(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).testTag("messages"), at, PaddingValues(horizontal = 12.dp, vertical = 12.dp), reverseLayout = true) {
                items(shown, { it.key }, { it::class }) { one ->
                    when (one) {
                        is Shown.Said -> if (one.message.kind == "event") Event(sentence(one.message.html)) else Said(told, one.message, one.headed, one.ends)
                        is Shown.Waits -> Waits(one.message, one.message.key in stuck, { chat.queue.again(one.message.key) }, { chat.queue.drop(one.message.key) })
                        is Shown.Day -> Day(dayOf(one.date, words))
                        Shown.Fresh -> Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.primary)
                            Text(words.fresh, Modifier.padding(horizontal = 10.dp), color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.labelLarge)
                            HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
            if (arrow) SmallFloatingActionButton({ follows = true; settled = true; scope.launch { at.scrollToItem(0) } }, Modifier.align(Alignment.BottomEnd).padding(16.dp).size(48.dp).semantics { contentDescription = words.newest }, shape = CircleShape, containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer) { Sign(Signs.down) }
        }
        if (about?.can?.write == false) Text(words.closed, Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(16.dp), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        else Composer(space, "$room/$root", tight) { text, files -> follows = true; settled = true; chat.send(room, root, text, files) }
    }
    Page({
        Bar(if (root > 0) words.thread else about?.title.orEmpty(), if (root > 0) about?.title.orEmpty() else about?.let { if (it.direct && it.people <= 2) "" else words.people(it.people) }.orEmpty(), back,
            start = { if (root == 0 && about != null) Box(Modifier.padding(end = 11.dp)) { RoomFace(about, list.people, 38.dp) } })
    }, tight, talk)
}

private fun dayOf(date: LocalDate, words: Words): String {
    val today = local(Clock.System.now().toString())!!.date
    return when (today.toEpochDays() - date.toEpochDays()) { 0L -> words.today; 1L -> words.yesterday; else -> words.date(date.day, date.month.ordinal + 1, date.year) }
}

