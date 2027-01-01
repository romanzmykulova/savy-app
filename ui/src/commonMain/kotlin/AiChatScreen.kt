package im.savy.app.ui

import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import im.savy.app.Savy
import im.savy.app.Space
import im.savy.app.aichat.*
import im.savy.app.rooms.Person
import im.savy.app.rooms.Unsent
import im.savy.app.voice.Box as Where
import im.savy.app.voice.Calling
import im.savy.app.voice.How
import im.savy.app.voice.Spot
import im.savy.app.words.Block
import im.savy.app.words.local
import im.savy.app.words.read
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate

/** What stands in a chat, the newest first. An answer is many rows, a paragraph each: whoever reads further up stands still while its end grows. */
private sealed interface AiRow {
    val key: String
    data class Day(val date: LocalDate) : AiRow { override val key get() = "d$date" }
    data class Person(val m: AiMessage) : AiRow { override val key get() = "m${m.id}" }
    data class Head(val m: AiMessage, override val key: String) : AiRow
    data class Said(override val key: String, val block: Block, val first: Boolean) : AiRow
    data class Steps(override val key: String, val message: Int, val steps: List<Part.Step>) : AiRow
    data class Foot(val m: AiMessage) : AiRow { override val key get() = "f${m.id}" }
    data class Told(val m: AiMessage) : AiRow { override val key get() = "m${m.id}" }
    /** A chat below this one spoke, or the CRM said how it ended. */
    data class Below(val m: AiMessage) : AiRow { override val key get() = "m${m.id}" }
    data class Waits(val one: AiUnsent) : AiRow { override val key get() = "u${one.key}" }
}

/** What was read once is not read again: of a running answer only its end is new. */
private class Reader { private val had = LinkedHashMap<String, Pair<String, List<Block>>>(); fun blocks(key: String, md: String): List<Block> { had[key]?.let { if (it.first == md) return it.second }; return read(md).also { had[key] = md to it; while (had.size > 400) had.remove(had.keys.first()) } } }

private fun rowsOf(messages: List<AiMessage>, unsent: List<AiUnsent>, reader: Reader): List<AiRow> {
    val out = ArrayList<AiRow>(); var day: LocalDate? = null
    for (piece in pieces(messages)) {
        val m = piece.message; val date = local(utc(m.at))?.date; if (date != null && day.let { it == null || date > it }) { out += AiRow.Day(date); day = date }
        when {
            m.below > 0 -> out += AiRow.Below(m)
            m.byPerson -> out += AiRow.Person(m)
            !m.byAi -> if (m.said.isNotBlank() || m.page != null) out += AiRow.Told(m)
            else -> {
                if (piece.begins) out += AiRow.Head(m, "h${m.id}")
                val steps = ArrayList<Part.Step>(); var begun = 0
                fun close() { if (steps.isNotEmpty()) { out += AiRow.Steps("s${m.id}:$begun", m.id, steps.toList()); steps.clear() } }
                parts(m).forEachIndexed { n, part ->
                    if (n < piece.from || n >= piece.to) return@forEachIndexed
                    when (part) {
                        // A picture that was drawn is an answer, not a step.
                        is Part.Step -> { if (part.drawing && part.picture.isNotEmpty()) close(); if (steps.isEmpty()) begun = n; steps += part; if (part.drawing && part.picture.isNotEmpty()) close() }
                        is Part.Words -> { close(); reader.blocks("${m.id}:$n", part.md).forEachIndexed { b, block -> out += AiRow.Said("w${m.id}:$n:$b", block, b == 0) } }
                    }
                }
                close(); if (piece.ends && !m.streams) out += AiRow.Foot(m)
            }
        }
    }
    unsent.forEach { out += AiRow.Waits(it) }
    return out.asReversed()
}

private fun elapsed(ms: Long): String { val s = (ms / 1000).coerceAtLeast(0); return if (s < 3600) "${s / 60}:${(s % 60).toString().padStart(2, '0')}" else "${s / 3600}:${(s / 60 % 60).toString().padStart(2, '0')}:${(s % 60).toString().padStart(2, '0')}" }
private fun millis(utc: String) = runCatching { kotlin.time.Instant.parse(utc(utc)).toEpochMilliseconds() }.getOrDefault(0L)

/** One AI chat. [on] = the page the person is on. */
@Composable
fun AiChatScreen(savy: Savy, space: Space, id: Int, on: Boolean, back: () -> Unit, new: () -> Unit, open: (Int) -> Unit) {
    val words = LocalWords.current; val a = words.aiChats; val ai = space.aiChats; val scope = rememberCoroutineScope(); val say = LocalToasts.current; val boxes = LocalBoxes.current
    val all by ai.chats.collectAsState(); val unsent by ai.waiting.collectAsState(); val offline by ai.offline.collectAsState(); val seen by savy.isSeen.collectAsState(); val people = space.chat.list.collectAsState().value.people; val list by ai.list.collectAsState()
    val now = all[id] ?: AiOpen(list.chats.firstOrNull { it.id == id } ?: AiChat(id)); val chat = now.chat; val place = "ai/$id"
    LaunchedEffect(on, id) { if (on) ai.show(id) }; DisposableEffect(id) { onDispose { if (ai.top == id) ai.show(0) } }
    val who = people[chat.agent]?.name.orEmpty().ifEmpty { now.messages.lastOrNull { it.byAi }?.name.orEmpty() }
    // Made beside the screen: a long answer that grows holds no finger up.
    var rows by remember(id) { mutableStateOf<List<AiRow>?>(null) }; val reader = remember(id) { Reader() }; val messages by rememberUpdatedState(now.messages); val mine by rememberUpdatedState(unsent.filter { it.chat == id })
    LaunchedEffect(id) { snapshotFlow { messages to mine }.conflate().collect { (m, u) -> rows = withContext(Dispatchers.Default) { rowsOf(m, u, reader) } } }

    val at = rememberLazyListState(); var follows by rememberSaveable(id) { mutableStateOf(true) }; val below by remember { derivedStateOf { at.firstVisibleItemIndex > 0 || at.firstVisibleItemScrollOffset > 0 } }
    LaunchedEffect(at) { snapshotFlow { at.isScrollInProgress to (at.firstVisibleItemIndex == 0 && at.firstVisibleItemScrollOffset < 60) }.collect { (moves, end) -> if (moves) follows = end } }
    val newest = rows?.firstOrNull()?.key; LaunchedEffect(newest, now.works) { if (newest != null && follows) at.scrollToItem(0) }
    val top by remember { derivedStateOf { at.layoutInfo.totalItemsCount > 0 && (at.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= at.layoutInfo.totalItemsCount - 6 } }
    LaunchedEffect(top, now.more, now.fresh, now.messages.firstOrNull()?.id, offline) { if (top && now.more && now.fresh) ai.older(id) }
    LaunchedEffect(now.messages.lastOrNull(), now.answers, now.fresh, seen, on, follows) { if (on && seen && now.fresh && follows) ai.read(id) }

    val density = LocalDensity.current; val ime = WindowInsets.ime.getBottom(density); val tight = ime > 0 && with(density) { (LocalWindowInfo.current.containerSize.height - ime).toDp() } < 320.dp
    val call = LocalCall.current; val c = call?.state?.collectAsState()?.value ?: Calling(); val boot by space.talks.boot.collectAsState(); val here = c.spot?.let { it.company == space.now.value.address && it.room == 0 && it.talk == id } == true; val live = here && c.on
    val spot = Spot(space.now.value.address, 0, 0, id); val ways = !chat.ofCall && chat.form == 0 && now.messages.isNotEmpty(); val away = boot?.live?.takeIf { it.talk == id && !here }
    var which by remember { mutableStateOf(false) }; var way by rememberSaveable { mutableStateOf(true) }; var writes by rememberSaveable { mutableStateOf(false) }; LaunchedEffect(live) { if (!live) writes = false }
    // On in this chat; what did not begin is tried as it was asked for.
    val again = micAsk { may -> if (!may) call?.refused(space.talks, spot, if (here) null else How.On(who)) else if (here && c.view.isNotEmpty()) call?.mend() else call?.begin(space.talks, spot, How.On(who)) }
    val dial = micAsk { may -> if (may) call?.begin(space.talks, spot, How.Beside(who, way)) else call?.refused(space.talks, spot, How.Beside(who, way)) }
    val take = micAsk { may -> if (may && away != null) call?.begin(space.talks, spot, How.Take(who, away.call)) else call?.refused(space.talks, spot, How.On(who)) }
    LaunchedEffect(on, seen, away) { if (on && seen && call != null) { space.talks.look(); while (away != null) { delay(15_000); space.talks.look() } } }
    val opened = remember(id) { mutableStateMapOf<String, Boolean>() }; var sure by remember { mutableStateOf(false) }
    /** Words the AI never read go back where they were written. */
    fun takeBack(m: AiMessage) = ai.withdraw(id, m.id) { boxes.into[Where(space.now.value.address, place, 0)]?.invoke(m.md) ?: run { space.drafts[place] = listOf(space.drafts[place].orEmpty(), m.md).filter { it.isNotBlank() }.joinToString("\n") } }

    val fill = remember(now.messages, chat.model) { now.fill }; var told by remember { mutableStateOf(false) }; LaunchedEffect(fill == null) { if (fill == null) told = false }
    val works: @Composable () -> Unit = { Working(now, who.ifEmpty { "AI" }) { if (now.children.any { it.state == "working" }) sure = true else ai.stop(id) } }
    Page({ Bar(chat.title.ifEmpty { a.chat(id) }, listOf(who, if (chat.agent == 0) "" else if (chat.alone) a.noProject else chat.projectName).filter { it.isNotEmpty() }.joinToString(" · "), back, start = { if (chat.agent > 0) Box(Modifier.padding(end = 11.dp)) { Face(who.ifEmpty { "AI" }, chat.agent, 38.dp, photo = people[chat.agent]?.avatar.orEmpty()) } }, end = { fill?.let { FillRing(it) { told = true } } }) }, tight) {
        if (offline && !tight) Line(words.offline, Signs.alone)
        val drawn = rows
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (now.gone) Middle(a.gone)
            else if (drawn == null || drawn.isEmpty()) Middle(if (now.fresh && drawn != null) words.noMessages else if (offline) "" else words.loading)
            else LazyColumn(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).testTag("ai-messages"), at, PaddingValues(horizontal = 16.dp, vertical = 12.dp), reverseLayout = true) {
                // Under the last message, as in the browser: whoever reads further up has the screen for it.
                if (now.works) item("works") { works() }
                items(drawn, { it.key }, { it::class }) { row -> when (row) {
                    is AiRow.Day -> Day(dayOf(row.date, words))
                    is AiRow.Person -> PersonSaid(space, row.m, { ai.withdraw(id, row.m.id) }) { takeBack(row.m) }
                    is AiRow.Head -> Row(Modifier.padding(top = 16.dp, bottom = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                        val name = row.m.voice.ifEmpty { row.m.name.ifEmpty { who.ifEmpty { "AI" } } }; Face(name, row.m.author, 28.dp, photo = people[row.m.author]?.avatar.orEmpty())
                        Text(name, Modifier.weight(1f, false), style = MaterialTheme.typography.titleSmall); AiSign(); local(utc(row.m.at))?.let { Text(clock(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    is AiRow.Said -> SelectionContainer { Box(Modifier.fillMaxWidth().padding(top = if (row.first) 6.dp else 0.dp, bottom = 6.dp).testTag("ai-said")) { Read(remember(row.block) { listOf(row.block) }, space.now.value.about.person.id) } }
                    is AiRow.Steps -> Steps(space, id, row, opened)
                    is AiRow.Foot -> { AnswerFoot(space, row.m); if (row.m.cut > 0) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("✋ " + words.talk.cut, Modifier.padding(vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (live && !c.broken && c.cut == row.m.cut) TextButton({ call?.goOn(row.m.cut) }, Modifier.testTag("finish")) { Text(words.talk.finish) }
                    } }
                    is AiRow.Told -> Told(row.m)
                    is AiRow.Below -> {
                        val m = row.m; val to = m.below; val title = list.chats.firstOrNull { it.id == to }?.title.orEmpty().ifEmpty { now.children.firstOrNull { it.id == to }?.title.orEmpty() }.ifEmpty { m.belowTitle }.ifEmpty { a.subChat(to) }
                        Under(Signs.talk, title, a.ends[m.belowHow] ?: im.savy.app.words.plain(m.said).take(200), Modifier.testTag("ai-below")) { open(to) }
                    }
                    is AiRow.Waits -> { val one = row.one; Waits(Unsent(one.key, 0, 0, one.text, one.at, one.refused, one.files), offline || one.tried, { ai.again(one.key) }) { ai.drop(one.key) } }
                } }
            }
            if (below && !follows) SmallFloatingActionButton({ follows = true; scope.launch { at.scrollToItem(0) } }, Modifier.align(Alignment.BottomEnd).padding(16.dp).size(48.dp).semantics { contentDescription = words.newest }, shape = CircleShape, containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer) { Sign(Signs.down) }
        }
        if (now.gone) return@Page
        if (!tight) {
            if (now.children.isNotEmpty()) ChildLines(now.children, opened, open)
            if (now.works && !now.gone && rows.isNullOrEmpty()) works()
            now.notReady?.let { why -> Told(listOf(why.head, why.tail, why.hint), if (why.again) a.tryNow else "") { ai.tryNow(id) } }
            if (chat.waitsForWord && !now.works) Told(listOf(a.approval, a.approvalHow), if (chat.can.write) a.approve else "") { ai.approve(id) }
        }
        if (chat.agent > 0 && (!chat.can.write || chat.closedAt.isNotEmpty())) Text(a.readOnly, Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(16.dp), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        else {
            if (live && call != null) Column(if (writes) Modifier else Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))) { CallBox(call, c, tight, writes) { writes = !writes } }
            val note: (@Composable () -> Unit)? = if (call == null || live) null else if (away != null) ({ CallNote(call, c, take) {} }) else if (here) ({ CallNote(call, c, allow = again) }) else null
            val voice = if (call == null || boot == null || chat.agent == 0 || LocalPhoning.current?.state?.collectAsState()?.value?.on == true) null else Voice(!live, if (c.on) words.talk.toCall else words.talk.talkWith(who)) { if (c.on) savy.toCall() else if (ways || boot?.first == true) which = true else again() }
            if (!live || writes) Composer(space, 0, 0, tight, emptyList(), place, voice = voice, note = note) { text, files, _ -> if (here && !c.on) call?.calm(); follows = true; ai.send(id, text, files); scope.launch { withFrameNanos {}; at.scrollToItem(0) } }
        }
    }
    if (which) WhichWay(space, who, ways, chat.overheard, { which = false }) { direct -> which = false; if (ways) { way = direct; dial() } else again() }
    if (told && fill != null) FillTold(fill, { told = false }) { told = false; new() }
    if (sure) AlertDialog({ sure = false }, text = { Text(a.stopAsk, style = MaterialTheme.typography.bodyLarge) }, confirmButton = { TextButton({ sure = false; ai.stop(id) }) { Text(a.stop, color = MaterialTheme.colorScheme.error) } }, dismissButton = { TextButton({ sure = false }) { Text(words.cancel) } })
}

/** From here on a new chat is the better place, as in the browser; from [FULL] on it is late. */
private const val HIGH = 75
private const val FULL = 90
private fun tokens(n: Int) = when { n >= 1_000_000 -> (n / 100_000).let { if (it % 10 == 0) "${it / 10}M" else "${it / 10}.${it % 10}M" }; n >= 1_000 -> "${n / 1_000}k"; else -> "$n" }

/** How full the context is: a ring with its number. The number keeps its size in large letters, the ring is its frame; a tap says it in words. */
@Composable
private fun FillRing(fill: Fill, press: () -> Unit) {
    val colours = MaterialTheme.colorScheme; val said = LocalWords.current.aiChats.context(fill.percent); val part by animateFloatAsState(fill.percent / 100f)
    val ink = if (fill.percent >= FULL) ink(Dot.FAILED) else if (fill.percent >= HIGH) ink(Dot.WAITS) else colours.primary; val track = colours.onSurface.copy(alpha = 0.16f)
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = press).testTag("ai-fill").clearAndSetSemantics { contentDescription = said; role = Role.Button; onClick { press(); true } }, Alignment.Center) {
        Canvas(Modifier.size(34.dp)) { val w = 3.5.dp.toPx(); val at = Offset(w / 2, w / 2); val round = Size(size.width - w, size.height - w)
            drawArc(track, 0f, 360f, false, at, round, style = Stroke(w)); drawArc(ink, -90f, 360f * part, false, at, round, style = Stroke(w, cap = StrokeCap.Round)) }
        Text("${fill.percent}", style = MaterialTheme.typography.labelMedium.copy(fontSize = with(LocalDensity.current) { 11.dp.toSp() }, lineHeight = with(LocalDensity.current) { 13.dp.toSp() }), color = colours.onSurface, maxLines = 1)
    }
}

@Composable
private fun FillTold(fill: Fill, close: () -> Unit, new: () -> Unit) { val words = LocalWords.current; val a = words.aiChats; val high = fill.percent >= HIGH
    AlertDialog(close, title = { Text(a.context(fill.percent), style = MaterialTheme.typography.titleLarge) }, text = { Column(Modifier.testTag("ai-fill-told"), Arrangement.spacedBy(8.dp)) {
        if (fill.used > 0 && fill.limit > 0) Text(a.contextOf(tokens(fill.used), tokens(fill.limit)), style = MaterialTheme.typography.titleSmall); Text(if (high) a.contextFull else a.contextIs, style = MaterialTheme.typography.bodyLarge)
    } }, confirmButton = { if (high) TextButton(new, Modifier.testTag("ai-fill-new")) { Text(a.new) } else TextButton(close) { Text("OK") } }, dismissButton = if (high) ({ TextButton(close) { Text("OK") } }) else null)
}

@Composable
private fun PersonSaid(space: Space, m: AiMessage, withdraw: () -> Unit, back: () -> Unit) {
    val words = LocalWords.current; val a = words.aiChats; val colours = MaterialTheme.colorScheme; val me = space.now.collectAsState().value.about.person.id; val mine = m.author == me; val own = LocalMine.current ?: colours
    Column(Modifier.fillMaxWidth().padding(top = 12.dp, start = 40.dp), horizontalAlignment = Alignment.End) {
        Text(listOf(if (mine) "" else m.name, local(utc(m.at))?.let(::clock).orEmpty()).filter { it.isNotEmpty() }.joinToString(" · "), Modifier.padding(end = 4.dp, bottom = 4.dp), style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant)
        if (m.md.isNotBlank()) MaterialTheme(own, typography = MaterialTheme.typography) { CompositionLocalProvider(LocalContentColor provides own.onSurface) { SelectionContainer { Box(Modifier.background(own.surfaceVariant, RoundedCornerShape(19.dp, 6.dp, 19.dp, 19.dp)).padding(horizontal = 14.dp, vertical = 9.dp).testTag("ai-mine")) { Read(remember(m.md) { read(m.md) }, me) } } } }
        m.files.forEach { Filed(space, it) }
        val said = when (m.stands) { "steering" -> a.steering; "queued" -> a.queued; "waiting" -> a.waiting; "unsent" -> a.unsent; else -> "" }
        if (said.isNotEmpty()) Text(said, Modifier.padding(horizontal = 4.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = if (m.stands == "unsent") colours.error else colours.onSurfaceVariant, textAlign = TextAlign.End)
        if (mine && (m.stands == "queued" || m.stands == "waiting" || m.stands == "unsent")) Row { TextButton(withdraw) { Text(a.withdraw) }; if (m.md.isNotBlank()) TextButton(back) { Text(a.back) } }
    }
}

/** What the AI did between two texts: one line, opened its steps, a step opened what is behind it. */
@Composable
private fun Steps(space: Space, chat: Int, row: AiRow.Steps, opened: MutableMap<String, Boolean>) {
    val words = LocalWords.current; val a = words.aiChats; val colours = MaterialTheme.colorScheme; val steps = row.steps; val drawn = steps.singleOrNull()?.takeIf { it.drawing && it.picture.isNotEmpty() }
    if (drawn != null) { StepPicture(space, drawn.picture); return }
    val one = steps.singleOrNull(); val open = opened[row.key] == true; val runs = steps.lastOrNull { it.state == Part.State.RUNS }; val failed = steps.count { it.state == Part.State.FAILED }; val last = runs ?: steps.last()
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(14.dp)).background(colours.surfaceVariant.copy(alpha = 0.55f))) {
        if (one == null) Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { opened[row.key] = !open }.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 6.dp).semantics(mergeDescendants = true) { stateDescription = if (open) "" else words.rooms.details }.testTag("ai-steps"), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            if (runs != null) Dots() else Sign(if (failed > 0) Signs.asks else Signs.here, 18.dp, colours.onSurfaceVariant)
            Column(Modifier.weight(1f)) {
                Text(a.steps(steps.size) + if (failed > 0) " · $failed ${a.failed}" else "", style = MaterialTheme.typography.labelLarge, color = colours.onSurface)
                if (!open) Text(listOf(last.name, last.about).filter { it.isNotEmpty() }.joinToString("  "), style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.graphicsLayer { rotationZ = if (open) 180f else 0f }) { Sign(Signs.choose, 18.dp, colours.onSurfaceVariant) }
        }
        if (open || one != null) for (step in steps) StepLine(space, chat, row.message, step, opened)
    }
}

@Composable
private fun StepLine(space: Space, chat: Int, message: Int, step: Part.Step, opened: MutableMap<String, Boolean>) {
    val words = LocalWords.current; val a = words.aiChats; val colours = MaterialTheme.colorScheme; val key = "step ${step.id}"; val open = opened[key] == true; val state = when (step.state) { Part.State.RUNS -> a.runs; Part.State.FAILED -> a.failed; else -> a.done }
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { opened[key] = !open }.heightIn(min = 48.dp).padding(start = (12 + 14 * minOf(step.level, 3)).dp, end = 12.dp, top = 5.dp, bottom = 5.dp).semantics(mergeDescendants = true) { stateDescription = state }.testTag("ai-step"), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Text(step.sign, Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.bodyMedium)
        Column(Modifier.weight(1f)) { Text(step.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis); if (step.about.isNotEmpty()) Text(step.about, style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant, maxLines = if (open) 6 else 1, overflow = TextOverflow.Ellipsis) }
        when (step.state) { Part.State.RUNS -> Dots(); Part.State.FAILED -> Sign(Signs.off, 16.dp, colours.error); else -> Sign(Signs.here, 16.dp, colours.onSurfaceVariant) }
    }
    if (!open) return
    if (step.picture.isNotEmpty()) Box(Modifier.padding(horizontal = 12.dp)) { StepPicture(space, step.picture) }
    if (!step.open) { Text(a.shut, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant); return }
    var asks by remember(step.id, step.state) { mutableStateOf(step.state != Part.State.RUNS) }; val got by produceState<Behind?>(null, step.id, step.state) { if (asks) { value = space.aiChats.behind(chat, message, step.id); asks = false } }
    val it = got
    Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 10.dp), Arrangement.spacedBy(6.dp)) {
        if (it == null) Text(if (asks) words.loading else if (step.state == Part.State.RUNS) a.runs else a.noDetail, style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant)
        else {
            for ((head, said) in listOf(a.took to it.took, a.gave to it.gave)) if (said.isNotEmpty()) { Text(head, style = MaterialTheme.typography.labelMedium, color = colours.onSurfaceVariant); SelectionContainer { Read(remember(said) { listOf(Block.Code(said)) }, 0) } }
            if (it.cut) Text(a.cut, style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant)
        }
    }
}

/** A picture a tool made. Its address may name another name of the organization's site: it is asked for where the person is signed in. */
@Composable
private fun StepPicture(space: Space, url: String) {
    val words = LocalWords.current; val at = remember(url) { url.replace(Regex("^https?://[^/?#]+(?=/(?:crm-api|wp-json)/)"), space.site.address).let { if (it.startsWith("/")) space.site.address + it else it } }
    val picture by produceState<ImageBitmap?>(null, at) { value = space.face(at)?.let { f -> withContext(Dispatchers.Default) { drawn(f.toString(), 1000) } } }
    picture?.let { Image(it, words.aiChats.picture, Modifier.padding(vertical = 6.dp).widthIn(max = 420.dp).heightIn(max = 420.dp).clip(RoundedCornerShape(14.dp)).testTag("ai-picture"), contentScale = ContentScale.Fit) }
}

@Composable
private fun AnswerFoot(space: Space, m: AiMessage) = Column(Modifier.fillMaxWidth()) {
    val words = LocalWords.current; val board = LocalClipboardManager.current; val say = LocalToasts.current
    m.files.forEach { Filed(space, it) }
    val text = remember(m) { parts(m).filterIsInstance<Part.Words>().joinToString("\n\n") { it.md } }
    if (text.isNotBlank()) Tap(Signs.copy, words.copy, Modifier.offset((-12).dp).testTag("ai-copy"), MaterialTheme.colorScheme.onSurfaceVariant, 18.dp) { board.setText(AnnotatedString(text)); say.say(words.aiChats.copied) }
}

/** A word of the CRM's own between the messages, or a page the AI published. */
@Composable
private fun Told(m: AiMessage) {
    val uri = LocalUriHandler.current; val page = m.page
    if (page != null) { Under(Signs.link, page.first.ifEmpty { page.second }, "", Modifier.testTag("ai-page")) { uri.openUri(page.second) }; return }
    val call = m.more["system"] as? kotlinx.serialization.json.JsonObject; fun of(name: String) = (call?.get(name) as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
    // When a call began or ended: by the clock of this phone.
    val said = if (of("words").isNotEmpty() && of("at").isNotEmpty()) of("words").replace("%s", local(utc(of("at")))?.let(::clock).orEmpty()) else im.savy.app.words.plain(m.said)
    Event(said)
}

/** Something the person should know before they write, and what they can do about it. */
@Composable
private fun Told(said: List<String>, act: String, does: () -> Unit) = Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp).semantics { liveRegion = LiveRegionMode.Polite }.testTag("ai-told"), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f).padding(vertical = 4.dp)) { said.filter { it.isNotEmpty() }.forEachIndexed { n, one -> Text(one, style = if (n == 0) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium) } }
    if (act.isNotEmpty()) TextButton(does, Modifier.testTag("ai-act")) { Text(act) }
}

/** Somebody works: who, how long, on what of their list, and the way to stop it. */
@Composable
private fun Working(now: AiOpen, who: String, stop: () -> Unit) {
    val words = LocalWords.current; val a = words.aiChats; val colours = MaterialTheme.colorScheme; val plan = remember(now.messages) { planOf(now.messages) }; var open by rememberSaveable { mutableStateOf(false) }
    val since = now.messages.firstOrNull { it.streams }?.let { millis(it.at) }?.takeIf { it > 0 } ?: now.awaits.takeIf { it > 0 } ?: millis(now.chat.since); var tick by remember { mutableStateOf(0L) }
    LaunchedEffect(since) { while (true) { tick = kotlin.time.Clock.System.now().toEpochMilliseconds(); delay(1_000) } }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(16.dp)).background(colours.surfaceVariant).testTag("ai-works")) {
        if (open && plan != null) Column(Modifier.fillMaxWidth().heightIn(max = 220.dp).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 10.dp), Arrangement.spacedBy(6.dp)) {
            for ((said, state) in plan.steps) Row(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Box(Modifier.size(18.dp), Alignment.Center) { if (state == "completed") Sign(Signs.here, 16.dp, colours.onSurfaceVariant) else if (state == "in_progress") Sign(Signs.waits, 16.dp, colours.onPrimaryContainer) else Box(Modifier.size(6.dp).clip(CircleShape).background(colours.outline)) }; Text(said, style = MaterialTheme.typography.bodyMedium, fontWeight = if (state == "in_progress") FontWeight.SemiBold else null) }
        }
        Row(Modifier.fillMaxWidth().then(if (plan == null) Modifier else Modifier.clickable(role = Role.Button) { open = !open }).heightIn(min = 48.dp).padding(start = 16.dp, end = 6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Dots()
            Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                // The seconds are for the eyes: read aloud each of them would be noise.
                Text(if (now.behind) a.behind else a.since(who, if (since > 0 && tick > 0) elapsed(tick - since) else ""), Modifier.semantics { contentDescription = if (now.behind) a.behind else a.since(who, "") }, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (plan != null) Text(a.step(minOf(plan.done + 1, plan.all), plan.all) + if (plan.now.isEmpty()) "" else " · ${plan.now}", style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (now.chat.can.stop) TextButton(stop, Modifier.heightIn(min = 48.dp).testTag("ai-stop")) { Sign(Signs.stop, 18.dp, colours.error); Text(a.stop, Modifier.padding(start = 6.dp), color = colours.error) }
        }
    }
}

/** The chats below this one, folded to a line. */
@Composable
private fun ChildLines(all: List<Child>, opened: MutableMap<String, Boolean>, open: (Int) -> Unit) {
    val a = LocalWords.current.aiChats; val colours = MaterialTheme.colorScheme; val shown = opened["children"] == true; val works = all.count { it.state == "working" }
    Column(Modifier.fillMaxWidth().background(colours.surfaceContainer).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { opened["children"] = !shown }.heightIn(min = 48.dp).padding(horizontal = 16.dp).testTag("ai-children"), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Sign(Signs.talk, 18.dp, colours.onSurfaceVariant); Text(a.below(all.size) + if (works > 0) " · ${a.works(works)}" else "", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium); Box(Modifier.graphicsLayer { rotationZ = if (shown) 0f else 180f }) { Sign(Signs.choose, 18.dp, colours.onSurfaceVariant) } }
        if (shown) Column(Modifier.fillMaxWidth().heightIn(max = 240.dp).verticalScroll(rememberScrollState())) {
            for (c in all) Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { open(c.id) }.heightIn(min = 48.dp).padding(start = 44.dp, end = 16.dp, top = 4.dp, bottom = 4.dp).testTag("ai-child"), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(c.title.ifEmpty { a.subChat(c.id) }, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis); (a.ends[if (c.state == "ended") c.how else c.state])?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant) } } }
        }
    }
}
