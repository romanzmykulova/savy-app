package im.savy.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import im.savy.app.Savy
import im.savy.app.Space
import im.savy.app.account.Company
import im.savy.app.rooms.Attached
import im.savy.app.rooms.Column as Messages
import im.savy.app.rooms.Message
import im.savy.app.rooms.Person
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
                        is Shown.Said -> if (one.message.kind == "event") Event(sentence(one.message.html)) else Said(space, one.message, one.headed, one.ends, one.message.author == me && !one.message.byAi, list.people, me, if (root == 0) ({ thread(if (one.message.root > 0) one.message.root else one.message.id) }) else null)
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

@Composable
private fun Event(said: String) = Text(said, Modifier.fillMaxWidth().padding(vertical = 10.dp, horizontal = 24.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)

@Composable
private fun Day(said: String) = Box(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp), Alignment.Center) {
    Text(said, Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 14.dp, vertical = 5.dp).semantics { heading() }, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** What one person says in a row hangs together: the corners towards it are small. */
private fun bubble(mine: Boolean, headed: Boolean, ends: Boolean): Shape {
    val far = 19.dp; val near = 6.dp
    return if (mine) RoundedCornerShape(far, if (headed) far else near, if (ends) far else near, far) else RoundedCornerShape(if (headed) far else near, far, far, if (ends) far else near)
}

@Composable
private fun Said(space: Space, m: Message, headed: Boolean, ends: Boolean, mine: Boolean, people: Map<Int, Person>, me: Int, thread: (() -> Unit)?) {
    val words = LocalWords.current; val colours = MaterialTheme.colorScheme; val replies = m.replies?.count ?: 0
    val name = people[m.author]?.name.orEmpty().ifEmpty { words.somebody }; var asked by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(top = if (headed) 12.dp else 2.dp), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
        if (!mine) Box(Modifier.width(45.dp)) { if (headed) Face(name, m.author, 36.dp, photo = people[m.author]?.avatar.orEmpty()) }
        Column(Modifier.weight(1f, false).widthIn(max = 560.dp).padding(start = if (mine) 48.dp else 0.dp, end = if (mine) 0.dp else 24.dp), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
            if (headed) Row(Modifier.padding(bottom = 4.dp, start = 2.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!mine) Text(name, Modifier.weight(1f, false), style = MaterialTheme.typography.titleSmall)
                if (!mine && m.byAi) Text("AI", Modifier.padding(start = 6.dp).clip(RoundedCornerShape(5.dp)).background(colours.primaryContainer).padding(horizontal = 5.dp, vertical = 1.dp), style = MaterialTheme.typography.labelSmall, color = colours.onPrimaryContainer)
                local(m.at)?.let { Text(clock(it), Modifier.padding(start = if (mine) 0.dp else 8.dp), style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant) }
            }
            if (m.deleted) Text(words.deleted, Modifier.clip(bubble(mine, headed, ends)).border(1.dp, colours.outlineVariant, bubble(mine, headed, ends)).padding(horizontal = 14.dp, vertical = 9.dp), style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic, color = colours.onSurfaceVariant)
            else {
                // A tap leads into the thread, a long press asks what to do; in the thread itself both ask.
                val press = Modifier.pressed(words, thread, { asked = true }).testTag(if (thread != null && replies == 0) "reply" else "said")
                if (m.md.isNotEmpty()) Bubble(mine, bubble(mine, headed, ends), press) { Read(remember(m.id, m.seq, m.md) { read(m.md) }, me) }
                // Nothing but files or an address, which open by themselves: there is no text to press.
                val opens = m.md.isEmpty() || m.md.trim().let { it.startsWith("http") && it.none(Char::isWhitespace) }
                if (m.files.isNotEmpty() || opens) Column(horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
                    m.files.forEach { Filed(space, it) }
                    if (opens && thread != null && replies == 0 && m.root == 0) Row(Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = thread).heightIn(min = 48.dp).padding(horizontal = 8.dp).testTag("reply"), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Sign(Signs.reply, 18.dp, colours.onSurfaceVariant); Text(words.reply, style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant) }
                }
                if (m.edited) Text(words.edited, Modifier.padding(horizontal = 6.dp, vertical = 2.dp), style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant)
                for (job in m.jobs) Row(Modifier.padding(horizontal = 4.dp, vertical = 5.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    val who = people[job.agent]?.name.orEmpty().ifEmpty { words.somebody }
                    Face(who, job.agent, 22.dp, photo = people[job.agent]?.avatar.orEmpty())
                    Text("$who ${words.job[job.state].orEmpty()}${if (job.title.isEmpty()) "" else ": ${job.title}"}", style = MaterialTheme.typography.bodyMedium, color = colours.onSurfaceVariant)
                }
            }
            if (thread != null && (replies > 0 || (m.root > 0 && !m.deleted)))
                Row(Modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = thread).heightIn(min = 48.dp).padding(horizontal = 6.dp).testTag("thread"), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    val faces = m.replies?.faces.orEmpty().take(3)
                    if (faces.isEmpty()) Sign(Signs.reply, 18.dp, colours.onPrimaryContainer) else Row(horizontalArrangement = Arrangement.spacedBy((-7).dp)) { faces.forEach { id -> Box(Modifier.clip(CircleShape).background(colours.background).padding(1.5.dp)) { Face(people[id]?.name.orEmpty().ifEmpty { words.somebody }, id, 22.dp, photo = people[id]?.avatar.orEmpty()) } } }
                    Text(if (replies > 0) words.replies(replies) else words.thread, style = MaterialTheme.typography.labelLarge, color = colours.onPrimaryContainer)
                    m.replies?.lastAt?.let { Text(short(it, words), style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant) }
                }
        }
    }
    if (asked) Asked(m, me, thread) { asked = false }
}

/** A long press is seen before anything in the bubble hears of it: held, a link offers what every message does, and opens nothing. */
@Composable
private fun Modifier.pressed(words: Words, thread: (() -> Unit)?, ask: () -> Unit): Modifier {
    val feel = LocalHapticFeedback.current; val asks by rememberUpdatedState(ask); val touch = remember { MutableInteractionSource() }; val down by touch.collectIsPressedAsState()
    return drawWithContent { drawContent(); if (down) drawRoundRect(Color.Black, alpha = 0.06f, cornerRadius = CornerRadius(19.dp.toPx())) }
        .pointerInput(Unit) {
            awaitEachGesture {
                val at = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val ended = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    while (true) {
                        val now = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == at.id }
                        if (now == null || !now.pressed || (now.position - at.position).getDistance() > viewConfiguration.touchSlop) break
                    }
                } != null
                if (!ended) { feel.performHapticFeedback(HapticFeedbackType.LongPress); asks(); do { val rest = awaitPointerEvent(PointerEventPass.Initial).changes; rest.forEach { it.consume() } } while (rest.any { it.pressed }) }
            }
        }
        .clickable(touch, null, onClickLabel = if (thread == null) words.more else words.reply, onClick = thread ?: ask)
        .semantics { onLongClick(words.more) { asks(); true } }
}

/** One's own stands on the organization's colour, what others say on the quiet one. */
@Composable
private fun Bubble(mine: Boolean, shape: Shape, press: Modifier, said: @Composable () -> Unit) {
    val own = LocalMine.current.takeIf { mine } ?: MaterialTheme.colorScheme
    // Painted, not cut out: four different corners cut out of each bubble cost a talk that scrolls dearly.
    val body: @Composable () -> Unit = { CompositionLocalProvider(LocalContentColor provides own.onSurface) { Box(Modifier.background(own.surfaceVariant, shape).then(press).padding(horizontal = 14.dp, vertical = 9.dp)) { said() } } }
    if (mine) MaterialTheme(own, typography = MaterialTheme.typography, content = body) else body()
}

/** What can be done with a message; its words stand on top, to take a part of them. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Asked(m: Message, me: Int, thread: (() -> Unit)?, close: () -> Unit) {
    val words = LocalWords.current; val colours = MaterialTheme.colorScheme; val board = LocalClipboardManager.current
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = colours.background, contentColor = colours.onSurface) {
        // Sideways or with large letters it is all scrolled, or the last way would stand under the edge.
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
            SelectionContainer { Box(Modifier.padding(horizontal = 20.dp).fillMaxWidth().heightIn(max = 220.dp).clip(RoundedCornerShape(16.dp)).background(colours.surfaceVariant).verticalScroll(rememberScrollState()).padding(14.dp)) { Read(remember(m.md) { read(m.md) }, me) } }
            Spacer(Modifier.height(8.dp))
            if (thread != null) Way(Signs.reply, words.reply) { close(); thread() }
            Way(Signs.copy, words.copy) { board.setText(AnnotatedString(m.md)); close() }
        }
    }
}

@Composable
private fun Way(sign: ImageVector, said: String, does: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = does).heightIn(min = 54.dp).padding(horizontal = 24.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { Sign(sign, tint = MaterialTheme.colorScheme.onSurfaceVariant); Text(said, style = MaterialTheme.typography.bodyLarge) }

@Composable
private fun Waits(m: Unsent, stuck: Boolean, again: () -> Unit, drop: () -> Unit) {
    val words = LocalWords.current; val colours = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(top = 10.dp, start = 48.dp), horizontalAlignment = Alignment.End) {
        if (m.text.isNotEmpty() && m.refused.isEmpty()) Bubble(true, bubble(true, true, true), Modifier) { Read(remember(m.text) { read(m.text) }, 0) }
        else if (m.text.isNotEmpty()) Surface(shape = bubble(true, true, true), color = colours.errorContainer, contentColor = colours.onErrorContainer) { Box(Modifier.padding(horizontal = 14.dp, vertical = 9.dp)) { Read(remember(m.text) { read(m.text) }, 0) } }
        for (file in m.files) Box(Modifier.padding(top = 4.dp)) { Chosen(file, null) }
        if (m.refused.isEmpty()) Box(Modifier.padding(horizontal = 4.dp, vertical = 3.dp).semantics { contentDescription = words.waiting }) { Sign(Signs.waits, 15.dp, colours.onSurfaceVariant) }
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
    val colours = MaterialTheme.colorScheme; val full = text.isNotBlank() || files.isNotEmpty()
    Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))) {
        if (unread) Line(words.leftOut)
        // One field holds it all: what is added, what is written, and the way out.
        Column(Modifier.padding(horizontal = 10.dp, vertical = if (tight) 2.dp else 8.dp).fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(colours.surfaceVariant)) {
            if (files.isNotEmpty() && !tight) ChosenOnes(files) { space.attached.drop(place, it) }
            Row(Modifier.fillMaxWidth().padding(2.dp), verticalAlignment = Alignment.Bottom) {
                if (ways != null && !tight) Clip(ways) else Box(Modifier.width(14.dp))
                BasicTextField(text, { text = it; space.drafts[place] = it }, Modifier.weight(1f).padding(vertical = 13.dp).testTag("write").then(if (text.isEmpty()) Modifier.semantics { contentDescription = words.write } else Modifier), textStyle = MaterialTheme.typography.bodyLarge.copy(color = colours.onSurface), cursorBrush = SolidColor(colours.primary), maxLines = if (tight) 1 else 6, keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences)) { field ->
                    Box { if (text.isEmpty()) Text(words.write, Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.bodyLarge, color = colours.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis); field() }
                }
                val ground by animateColorAsState(if (full) colours.primary else colours.primary.copy(alpha = 0f))
                Box(Modifier.size(48.dp).clip(CircleShape).clickable(full, role = Role.Button) { send(text, space.attached.take(place)); text = ""; space.drafts.remove(place) }.semantics { contentDescription = words.send }.testTag("send").padding(4.dp).clip(CircleShape).background(ground), Alignment.Center) { Sign(Signs.send, 22.dp, if (full) colours.onPrimary else colours.onSurfaceVariant) }
            }
        }
    }
}
