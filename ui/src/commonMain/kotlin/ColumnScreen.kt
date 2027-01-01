package im.savy.app.ui

import im.savy.app.words.Callable
import androidx.compose.foundation.layout.Column
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import im.savy.app.Savy
import im.savy.app.Space
import im.savy.app.account.Company
import im.savy.app.rooms.Column as Messages
import im.savy.app.rooms.Message
import im.savy.app.rooms.Unsent
import im.savy.app.rooms.Writer
import im.savy.app.ui.LocalWords
import im.savy.app.voice.Calling
import im.savy.app.voice.How
import im.savy.app.voice.Spot
import im.savy.app.words.forBox
import im.savy.app.words.local
import im.savy.app.words.read
import im.savy.app.words.sentence
import kotlin.time.Clock
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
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
    /** AI colleagues whose 👀 stands on a message here. */
    data class Answers(val names: String) : Shown { override val key get() = "answers" }
}

/** Whose access an AI colleague spoke with: another person's, nobody's or a routine's stands under a head of its own. */
private fun access(m: Message) = if (m.routine != null) -m.routine!!.id else if (m.unasked) -1_000_000_000 else m.whose

private fun shown(messages: List<Message>, unsent: List<Unsent>, freshAfter: Int, me: Int, answers: String): List<Shown> {
    val out = ArrayList<Shown>(); var day: LocalDate? = null; var before: Message? = null; var said = freshAfter <= 0
    // A deleted one is told of only while something stands under it, as on the web.
    for (m in messages.filter { !it.deleted || (it.replies?.count ?: 0) > 0 }) {
        val at = local(m.at); val today = at?.date
        val newDay = today != null && today != day
        if (newDay) { out += Shown.Day(today); day = today }
        val first = !said && m.id > freshAfter && m.author != me
        if (first) { out += Shown.Fresh; said = true }
        val close = before?.let { b -> b.author == m.author && b.kind == m.kind && b.byAi == m.byAi && access(b) == access(m) && (b.root > 0) == (m.root > 0) && m.about == null && at != null && local(b.at)?.let { (at.date == it.date) && at.time.toSecondOfDay() - it.time.toSecondOfDay() < 300 } == true } == true
        if (!(newDay || first || !close)) (out.lastOrNull() as? Shown.Said)?.let { out[out.lastIndex] = it.copy(ends = false) }
        out += Shown.Said(m, newDay || first || !close); before = m
    }
    val there = messages.mapNotNullTo(HashSet()) { it.key.ifEmpty { null } }
    unsent.filter { it.key !in there }.forEach { out += Shown.Waits(it) }
    if (answers.isNotEmpty()) out += Shown.Answers(answers)
    return out.asReversed()
}

/** A room ([root] 0) or a thread of it. [on] = the page the person is on: only there anything counts as read. */
@Composable
fun ColumnScreen(savy: Savy, space: Space, company: Company, room: Int, root: Int, on: Boolean, seek: Int, found: () -> Unit, back: () -> Unit, thread: (Int) -> Unit, go: (Int, Int, Int) -> Unit, page: (String) -> Unit) {
    val words = LocalWords.current; val chat = space.chat; val scope = rememberCoroutineScope()
    val list by chat.list.collectAsState(); val columns by chat.columns.collectAsState(); val unsent by chat.queue.waiting.collectAsState(); val offline by chat.offline.collectAsState(); val seen by savy.isSeen.collectAsState()
    val w = words.rooms; val say = LocalToasts.current; val guests by chat.guests.collectAsState(); val away by chat.acts.away.collectAsState(); val notes by chat.notes.collectAsState()
    val about = list.rooms.firstOrNull { it.id == room } ?: guests[room]; val column = columns[room to root] ?: Messages(room, root)
    val me = company.about.person.id
    // Where the new ones begin stands still while the room is open.
    var freshAfter by rememberSaveable { mutableIntStateOf(-1) }
    if (freshAfter < 0 && column.fresh) freshAfter = column.readTo
    // Their eyes on a message say that they answer; in the room only while its thread is closed, for the answer comes there.
    val answers = remember(column.messages, about?.colleagues, list.people) {
        val ai = about?.colleagues?.ids.orEmpty().mapNotNull { list.people[it]?.name }
        if (ai.isEmpty()) "" else column.messages.filter { !it.deleted && (root > 0 || it.root == 0) }.flatMap { m -> m.reactions.filter { it.emoji == "👀" }.flatMap { it.names } }.filter { it in ai }.distinct().joinToString(", ")
    }
    val shown = remember(column.messages, column.moreAfter, away, unsent, freshAfter, me, answers) { shown(if (away.isEmpty()) column.messages else column.messages.filter { it.id !in away }, unsent.filter { it.room == room && (it.root == root || root == 0 && it.also) }, freshAfter, me, if (column.moreAfter || answers.isEmpty()) "" else w.answering(answers)) }
    val at = rememberLazyListState()
    // The newest row is out of sight: nothing counts as read, and an arrow leads there. The arrow waits a moment, for a new message is on its way into sight.
    val below by remember { derivedStateOf { at.firstVisibleItemIndex > 0 } }; var arrow by remember { mutableStateOf(false) }
    LaunchedEffect(below, column.moreAfter) { if (below) delay(200); arrow = below || column.moreAfter }
    val newest = shown.firstOrNull()?.key
    // One's own message may be here before what others wrote just before it: only what the column has reached counts as seen.
    val lastId = column.messages.lastOrNull { it.seq <= column.seq }?.id ?: 0; val stuck by chat.queue.stuck.collectAsState()
    var placed by rememberSaveable { mutableStateOf(false) }

    // Does the person read the end? Only their own scrolling says so, never the messages that came meanwhile, however many.
    var follows by rememberSaveable { mutableStateOf(true) }
    val shownNow by rememberUpdatedState(shown); val window by rememberUpdatedState(column.moreAfter)
    // The place of whoever reads further up, by its message: after the process ended the phone has the newest page alone, and a number in the list would mean another one.
    var place by rememberSaveable { mutableIntStateOf(0) }; var into by rememberSaveable { mutableIntStateOf(0) }
    var settled by remember { mutableStateOf(!placed || follows || place == 0) }
    LaunchedEffect(at) { snapshotFlow { at.isScrollInProgress to at.firstVisibleItemIndex }.collect { (moves, first) -> if (moves && placed) follows = first <= 1 && !window } }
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
    LaunchedEffect(newest) { if (placed && follows && !column.moreAfter) at.scrollToItem(0) }
    LaunchedEffect(lastId, below, seen, on, column.fresh, offline, placed, settled) { if (on && placed && settled && seen && column.fresh && !column.moreAfter && !below && !offline && lastId > 0) chat.read(room, root, lastId) }
    val top by remember { derivedStateOf { (at.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= at.layoutInfo.totalItemsCount - 8 } }
    LaunchedEffect(top, column.moreBefore, column.messages.firstOrNull()?.id, column.fresh, offline) { if (top && column.moreBefore && column.fresh) chat.older(room, root) }

    val near by remember { derivedStateOf { at.firstVisibleItemIndex <= 4 } }
    LaunchedEffect(near, column.moreAfter, column.messages.lastOrNull()?.id, offline) { if (near && column.moreAfter && placed) chat.newer(room) }
    // Led here to one message: it comes into the upper part of the screen and is lit for a moment.
    var lit by remember { mutableIntStateOf(0) }; val find by rememberUpdatedState(found); val lead by rememberUpdatedState(go)
    LaunchedEffect(seek, on, placed, column.fresh, offline) {
        if (seek == 0 || !on || !placed || !column.fresh) return@LaunchedEffect
        settled = true; touched = true; follows = false
        val there = chat.reach(room, root, seek); withFrameNanos {}; withFrameNanos {}
        val line = shownNow.indexOfFirst { it is Shown.Said && it.message.id == seek }
        if (there > 0) { val to = seek; find(); lead(room, there, to); return@LaunchedEffect }
        if (there < 0 && chat.offline.value) return@LaunchedEffect
        if (there < 0 || line < 0) { find(); say.say(w.notHere); return@LaunchedEffect }
        at.scrollToItem(line, -at.layoutInfo.viewportSize.height / 2); lit = seek; follows = at.firstVisibleItemIndex == 0 && !chat.columns.value[room to root].let { it?.moreAfter == true }; find()
    }
    LaunchedEffect(lit) { if (lit > 0) { delay(1_800); lit = 0 } }
    LaunchedEffect(room, column.fresh) { chat.doors.callable(room) }

    // Held sideways with the keyboard up there is room for the talk and the box alone.
    val density = LocalDensity.current; val room4all = with(density) { (LocalWindowInfo.current.containerSize.height - WindowInsets.ime.getBottom(density)).toDp() }
    val tight = room4all < 320.dp && WindowInsets.ime.getBottom(density) > 0
    val where = "$room/$root"
    var asked by remember { mutableStateOf<Message?>(null) }; val open by rememberUpdatedState(thread); val said by rememberUpdatedState(column.messages); val jobs = remember { mutableStateMapOf<Int, Boolean>() }
    val mine by space.talks.inRooms.collectAsState(); val told = remember(space, list.people, me, about?.can, about?.inside, root, tight, mine[room]) { Talk(space, list.people, me, about, root, if (root == 0) ({ open(it) }) else null, { asked = it }, { r, t, m -> lead(r, t, m) }, jobs, tight, { m -> mine[room].orEmpty().filter { it.under == m && (root == 0 || !it.inRoom) } }, { page("talk/$room/$it") }, { page(it) }) { said } }
    asked?.let { m -> Asked(told, column.messages.firstOrNull { it.id == m.id } ?: m, list.me.page, edit = { one ->
        val (text, was) = forBox(one.md, chat.doors.calls.value[room].orEmpty()); space.edits.update { it + (where to Space.Editing(one, text, was)) }
    }, unread = { one ->
        val line = freshAfter; val was = chat.unreadFrom(room, root, one.id); freshAfter = chat.columns.value[room to root]?.readTo ?: (one.id - 1)
        say.say(w.unreadNow, w.undo) { chat.readAgain(room, root, was); freshAfter = line }
    }, task = { page("task/$room/${it.id}") }) { asked = null } }
    // A talk begins under the first message of a thread, or at the newest of the room.
    val call = LocalCall.current; val c = call?.state?.collectAsState()?.value ?: Calling(); val boot by space.talks.boot.collectAsState(); var whom by remember { mutableStateOf(false) }; var with by remember { mutableStateOf<How?>(null) }
    val from = if (root > 0) root else column.messages.lastOrNull { it.kind == "text" && it.root == 0 && !it.deleted }?.id ?: if (boot?.anywhere == true && column.fresh) column.messages.lastOrNull { it.kind == "event" && it.root == 0 }?.id ?: 0 else 0
    // The AI colleague one is alone with here.
    val alone = if (about?.direct == true && about.people == 2) about.faces.firstOrNull { it != me && list.people[it]?.isAi == true } ?: 0 else 0
    // Nothing at all stands here yet: a talk of its own, among the AI chats.
    val spot = if (alone > 0 && from == 0) Spot(company.address, 0, 0, with = alone) else Spot(company.address, room, root)
    val dial = micAsk { may -> if (call != null) { val how = with; if (!may) call.refused(space.talks, spot, how) else if (how != null) { with = null; call.begin(space.talks, spot, how) } else call.mend() } }
    LaunchedEffect(room, column.fresh, boot != null, seen) { if (column.fresh && boot != null && seen) space.talks.list(room) }
    fun about(id: Int, name: String): How = if (from == 0) How.Plain(id, name) else How.About(id, name, from)
    if (whom) Whom(space, room, list.people[alone]?.let { Callable(alone, it.name, "", it.avatar, true) }, column.messages.lastOrNull { it.byAi && !it.deleted }?.author ?: 0, { whom = false }) { whom = false; with = about(it.id, it.name); dial() }
    // A summary is offered where there is enough to sum up, and only when somebody can write it.
    val much = if (root > 0) column.messages.count { it.id != root && !it.deleted } >= 20 else freshAfter >= 0 && (freshAfter == 0 && column.moreBefore || column.messages.count { it.id > freshAfter && it.author != me && it.kind != "event" && !it.deleted } >= 20)
    var writer by remember { mutableStateOf<Writer?>(null) }; LaunchedEffect(much, column.fresh) { if (much && column.fresh) writer = chat.doors.writer() }

    val talk: @Composable ColumnScope.() -> Unit = {
        if (!tight) SignedOut(savy, space, company)
        if (offline && !tight) Line(words.offline, Signs.alone)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (shown.isEmpty()) Middle(if (column.fresh) words.noMessages else if (about == null && !offline && list.rooms.isNotEmpty()) words.closed else if (offline) "" else words.loading)
            else LazyColumn(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).testTag("messages"), at, PaddingValues(horizontal = 12.dp, vertical = 12.dp), reverseLayout = true) {
                items(shown, { it.key }, { it::class }) { one ->
                    when (one) {
                        is Shown.Said -> if (one.message.kind == "event") Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { Event(sentence(one.message.html)); TalksUnder(told, one.message.id) } else Said(told, one.message, one.headed, one.ends, lit == one.message.id, notes[one.message.id].orEmpty())
                        is Shown.Waits -> Waits(one.message, one.message.key in stuck, { chat.queue.again(one.message.key) }, { chat.queue.drop(one.message.key) })
                        is Shown.Day -> Day(dayOf(one.date, words))
                        Shown.Fresh -> Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.primary)
                            Text(words.fresh, Modifier.padding(horizontal = 10.dp), color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.labelLarge)
                            if (writer != null && much && root == 0) TextButton({ page("sum/$room/0/$freshAfter") }, Modifier.testTag("sum")) { Sign(Signs.spark, 18.dp); Text(w.sumRoom, Modifier.padding(start = 6.dp)) }
                            HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.primary)
                        }
                        is Shown.Answers -> Row(Modifier.fillMaxWidth().padding(start = 45.dp, top = 10.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }.testTag("answers"), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Dots(); Text(one.names, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
            if (arrow) SmallFloatingActionButton({ follows = true; settled = true; scope.launch { chat.toEnd(room); withFrameNanos {}; at.scrollToItem(0) } }, Modifier.align(Alignment.BottomEnd).padding(16.dp).size(48.dp).semantics { contentDescription = words.newest }, shape = CircleShape, containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer) { Sign(Signs.down) }
        }
        // A reply that was refused stands in its thread alone: here is the way there.
        if (root == 0) unsent.firstOrNull { it.room == room && it.root > 0 && !it.also && it.refused.isNotEmpty() }?.let { lost -> Box(Modifier.fillMaxWidth().clickable(role = Role.Button) { thread(lost.root) }) { Line(w.replyLost, Signs.reply) } }
        if (about != null && about.can.write && !about.inside) Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) { Text(w.notInside, Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium); TextButton({ scope.launch { chat.doors.join(room) } }, Modifier.testTag("join")) { Text(w.join) } }
        if (about?.can?.write == false) Text(if (about.archived && about.last != null || room in guests) w.isArchived else words.closed, Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(16.dp), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        else Composer(space, room, root, tight, voice = if (call == null || boot == null || about == null || about.direct && (alone == 0 || boot?.anywhere != true) || about.archived || from == 0 && (alone == 0 || !column.fresh) || LocalPhoning.current?.state?.collectAsState()?.value?.on == true) null else Voice(true, if (c.on) words.talk.toCall else words.talk.talk) {
            // Alone with one: nobody to choose. What a first talk says of itself is said all the same.
            if (c.on) savy.toCall() else if (alone > 0 && boot?.first != true) { with = about(alone, list.people[alone]?.name.orEmpty()); dial() } else whom = true },
            note = if (call != null && c.spot == spot && c.view.isNotEmpty()) ({ CallNote(call, c, allow = dial) }) else null) { text, files, also ->
            if (c.spot == spot && !c.on) call?.calm()
            follows = true; settled = true; chat.send(room, root, text, files, also)
            if (column.moreAfter) scope.launch { chat.toEnd(room); withFrameNanos {}; at.scrollToItem(0) }
        }
    }
    Page({
        Bar(if (root > 0) words.thread else about?.title.orEmpty(), if (root > 0) about?.title.orEmpty() else about?.let { if (it.direct && it.people <= 2) "" else words.people(it.people) }.orEmpty(), back,
            titlePress = if (root == 0 && about != null && column.fresh) ({ page("about/$room") }) else null, titleSaid = w.about(about?.title.orEmpty()),
            end = {
                if (root == 0) CallButton(space, about)
                if (root == 0 && (about?.pins ?: 0) > 0) Pinned(about!!.pins, w.nPins(about.pins)) { page("pins/$room") }
                // A room never read has no "New" line to offer it at.
                if (root == 0 && freshAfter == 0 && writer != null && much) Tap(Signs.spark, w.sumRoom, Modifier.testTag("sum")) { page("sum/$room/0/0") }
                if (root > 0 && (writer != null && much || column.memory != null)) Tap(Signs.spark, w.sumThread, Modifier.testTag("sum")) { page("sum/$room/$root/0") }
                if (root > 0 && column.fresh) Tap(if (column.muted) Signs.silent else Signs.bell, if (column.muted) w.unmuteThread else w.muteThread, Modifier.testTag("mute")) { val to = !column.muted; scope.launch { if (chat.doors.muteThread(room, root, to)) say.say(if (to) w.threadMuted else w.threadUnmuted) } }
            },
            start = { if (root == 0 && about != null) Box(Modifier.padding(end = 11.dp)) { RoomFace(about, list.people, 38.dp) } })
    }, tight, talk)
}

fun dayOf(date: LocalDate, words: Words): String {
    val today = local(Clock.System.now().toString())!!.date
    return when (today.toEpochDays() - date.toEpochDays()) { 0L -> words.today; 1L -> words.yesterday; else -> words.date(date.day, date.month.ordinal + 1, date.year) }
}


/** The sign of the pinned ones with their number, in the bar. */
@Composable
private fun Pinned(n: Int, said: String, press: () -> Unit) = Row(Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = press).heightIn(min = 48.dp).padding(horizontal = 10.dp).testTag("pins").clearAndSetSemantics { contentDescription = said; role = Role.Button; onClick { press(); true } }, Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { Sign(Signs.pin, 20.dp); Text("$n", style = MaterialTheme.typography.labelLarge) }

/** Somebody is at it. Drawn, not composed anew for each picture. */
@Composable
fun Dots() {
    val beat = rememberInfiniteTransition(); val at by beat.animateFloat(0f, 3f, infiniteRepeatable(tween(1_200, easing = LinearEasing))); val ink = MaterialTheme.colorScheme.primary
    Box(Modifier.size(26.dp, 10.dp).drawBehind { for (i in 0..2) drawCircle(ink, 3.dp.toPx(), Offset(4.dp.toPx() + i * 9.dp.toPx(), size.height / 2), alpha = if (at.toInt() == i) 1f else 0.35f) })
}
