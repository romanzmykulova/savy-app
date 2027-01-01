package im.savy.app.ui

import im.savy.app.voice.Spot
import im.savy.app.voice.How
import im.savy.app.voice.Calling
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import im.savy.app.Space
import im.savy.app.rooms.Attached
import im.savy.app.rooms.Doors
import im.savy.app.rooms.Message
import im.savy.app.rooms.TaskDraft
import im.savy.app.ui.LocalWords
import im.savy.app.words.Callable
import im.savy.app.words.bare
import im.savy.app.words.read
import im.savy.app.words.said
import im.savy.app.words.stored
import io.ktor.websocket.close
import kotlin.time.Clock
import kotlin.uuid.Uuid
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime

/** The pinned messages of a room; a press leads to one, also into its thread. */
@Composable
fun PinsScreen(space: Space, id: Int, back: () -> Unit, lead: (Int, Int, Int) -> Unit) {
    val words = LocalWords.current; val w = words.rooms; val say = LocalToasts.current; val list by space.chat.list.collectAsState(); val guests by space.chat.guests.collectAsState(); val room = list.rooms.firstOrNull { it.id == id } ?: guests[id]
    var pins by remember { mutableStateOf<List<Message>?>(null) }; var asked by remember { mutableStateOf(false) }
    // It follows the room while it is open.
    LaunchedEffect(room?.seq, room?.pins) { val got = space.chat.doors.pins(id); if (got != null) pins = got; asked = true }
    Page({ Bar(w.pins, room?.title.orEmpty(), back) }) {
        val all = pins
        if (all.isNullOrEmpty()) Middle(if (all != null) w.noPins else if (asked) words.noAnswerNow else words.loading)
        else LazyColumn(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)), contentPadding = PaddingValues(vertical = 8.dp)) {
            items(all, { it.id }) { m ->
                val name = list.people[m.author]?.name.orEmpty().ifEmpty { words.somebody }
                Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { lead(id, m.root, m.id) }.heightIn(min = 64.dp).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp).testTag("pin"), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Face(name, m.author, 38.dp, photo = list.people[m.author]?.avatar.orEmpty())
                    Column(Modifier.weight(1f)) { Text("$name  ${moment(m.at, words)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant); Text(gist(m), style = MaterialTheme.typography.bodyLarge, maxLines = 3, overflow = TextOverflow.Ellipsis) }
                    if (room?.can?.pin == true) Tap(Signs.off, w.unpin, tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 20.dp) { pins = all - m; space.chat.acts.pin(m, false, no = { pins = all }) { say.say(w.notPinned, w.undo) { space.chat.acts.pin(m, true) } } }
                }
            }
        }
    }
}

/** A room or a thread in a few points, each with the messages it rests on; written by one of the person's AI colleagues, kept nowhere. */
@Composable
fun SumScreen(space: Space, id: Int, root: Int, after: Int, back: () -> Unit, lead: (Int, Int, Int) -> Unit) {
    val words = LocalWords.current; val w = words.rooms; val say = LocalToasts.current; val scope = rememberCoroutineScope(); val list by space.chat.list.collectAsState(); val columns by space.chat.columns.collectAsState(); val column = columns[id to root]
    var got by remember { mutableStateOf<Doors.Sum?>(null) }; var turn by remember { mutableIntStateOf(0) }; var sure by remember { mutableStateOf(false) }
    val memory = column?.memory; val much = root == 0 || (column?.messages.orEmpty().count { it.id != root && !it.deleted } >= 20)
    LaunchedEffect(turn) { if (much) { got = null; got = space.chat.doors.summary(id, root, after) } }
    Page({ Bar(if (root > 0) w.sumThread else w.sumRoom, list.rooms.firstOrNull { it.id == id }?.title.orEmpty(), back) }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).padding(20.dp).testTag("summary"), Arrangement.spacedBy(14.dp)) {
            val one = got; val sum = one?.summary
            if (much) when {
                one == null -> Text(w.reading, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                sum == null -> { Text(one.why.ifEmpty { words.noAnswerNow }, style = MaterialTheme.typography.bodyLarge); TextButton({ turn++ }) { Text(words.again) } }
                else -> {
                    if (sum.points.isEmpty()) Text(w.unimportant, style = MaterialTheme.typography.bodyLarge)
                    for (p in sum.points) Dotted(p.text) { for (f in p.from) TextButton({ lead(id, if (f.root > 0) f.root else root, f.id) }) { Text("${list.people[f.author]?.name.orEmpty().ifEmpty { words.somebody }} ${moment(f.at, words)}") } }
                    Text(listOf(sum.by.name, if (sum.read.of > sum.read.count) w.part("${sum.read.count}", "${sum.read.of}") else "").filter { it.isNotEmpty() }.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (memory != null) {
                Text(w.remembers, Modifier.padding(top = 12.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                Text(w.memoryOf(memory.messages), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                for (p in memory.points) Dotted(p.text) { if (p.from > 0) TextButton({ lead(id, root, p.from) }) { Text(w.theMessage) } }
                if (list.rooms.any { it.id == id && it.inside && !it.archived }) OutlinedButton({ sure = true }) { Text(w.forget) }
            }
        }
    }
    if (sure) AlertDialog({ sure = false }, text = { Text(w.forgetAsk, style = MaterialTheme.typography.bodyLarge) }, confirmButton = { TextButton({ sure = false; scope.launch { if (space.chat.doors.forget(id, root)) { say.say(w.forgotten); if (!much) back() } } }) { Text(w.forget) } }, dismissButton = { TextButton({ sure = false }) { Text(words.cancel) } })
}

@Composable
private fun Dotted(said: String, from: @Composable () -> Unit) = Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    Box(Modifier.padding(top = 8.dp).size(6.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary)); Column { Text(said, style = MaterialTheme.typography.bodyLarge); FlowRow { from() } }
}

/** A task from a message: filled in by the CRM, and nothing is stored before the person says so. */
@Composable
fun TaskScreen(space: Space, room: Int, message: Int, back: () -> Unit) {
    val words = LocalWords.current; val w = words.rooms; val say = LocalToasts.current; val scope = rememberCoroutineScope(); val projects = foundProjects(space)
    var draft by remember { mutableStateOf<TaskDraft?>(null) }; var had by rememberSaveable { mutableStateOf(false) }; var title by rememberSaveable { mutableStateOf("") }; var body by rememberSaveable { mutableStateOf("") }; var project by rememberSaveable { mutableIntStateOf(0) }; var due by rememberSaveable { mutableStateOf("") }; var asks by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    LaunchedEffect(message) { val got = space.chat.doors.draft(message); if (got == null) { if (!had) back(); return@LaunchedEffect }; draft = got; if (!had) { title = got.title; body = got.content; project = got.project; had = true } }
    val density = LocalDensity.current; val low = WindowInsets.ime.getBottom(density).let { it > 0 && with(density) { (LocalWindowInfo.current.containerSize.height - it).toDp() } < 320.dp }
    Page({ Bar(w.makeTask, back = back) }, low) {
        if (!had) { Middle(words.loading); return@Page }
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).verticalScroll(rememberScrollState()).padding(20.dp), Arrangement.spacedBy(14.dp)) {
            OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth().testTag("task-title"), label = { Text(w.taskTitle) }, keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences))
            OutlinedTextField(body, { body = it }, Modifier.fillMaxWidth(), label = { Text(w.taskWords) }, minLines = 3, maxLines = 9, keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Held(Signs.folder, w.project, if (project == 0) w.noProject else projects.firstOrNull { it.id == project }?.title.orEmpty(), Modifier.weight(1f)) { asks = "project" }
                Held(Signs.waits, w.due, if (due.isEmpty()) w.noTime else LocalDate.parse(due).let { words.date(it.day, it.month.ordinal + 1, 0) }, Modifier.weight(1f)) { asks = "due" }
            }
            if (draft?.files?.isNotEmpty() == true) Text(w.filesToo, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button({ busy = true; scope.launch { if (space.chat.doors.task(message, room, title.trim(), body.trim(), project, due)) { say.say(w.created); back() } else busy = false } }, Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag("task-ok"), title.isNotBlank() && !busy) { Text(w.create) }
        }
    }
    if (asks == "project") Choose(space, w.project, projects = true, people = false, none = project > 0, close = { asks = "" }) { _, p -> project = p?.id ?: 0; asks = "" }
    if (asks == "due") DayPick(kotlin.time.Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date.plus(1, DateTimeUnit.DAY), { asks = "" }, w.ok) { due = it.toString(); asks = "" }
}

@Composable
private fun Held(sign: ImageVector, said: String, now: String, modifier: Modifier, press: () -> Unit) = Row(modifier.clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant).clickable(role = Role.Button, onClick = press).heightIn(min = 60.dp).padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
    Sign(sign, 20.dp, MaterialTheme.colorScheme.onSurfaceVariant); Column { Text(said, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant); Text(now, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis) }
}

/** A new room, or a direct message: whom it is for, and its first message makes it. */
@Composable
fun NewScreen(space: Space, person: Int, toCall: () -> Unit, back: () -> Unit, made: (Int) -> Unit) {
    val words = LocalWords.current; val w = words.rooms; val chat = space.chat; val list by chat.list.collectAsState(); val colours = MaterialTheme.colorScheme; val me = list.me.id
    var people by rememberSaveable { mutableStateOf(if (person > 0) listOf(person) else emptyList()) }; var project by rememberSaveable { mutableIntStateOf(0) }; var projectName by rememberSaveable { mutableStateOf("") }; var open by rememberSaveable { mutableStateOf(false) }; var name by rememberSaveable { mutableStateOf("") }; var q by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }; var why by remember { mutableStateOf("") }; var key by rememberSaveable { mutableStateOf("") }; var keyFor by rememberSaveable { mutableStateOf("") }
    val found = foundPeople(space, q); val projects = foundProjects(space); val any = people.isNotEmpty() || project > 0 || open
    fun nameOf(id: Int) = list.people[id]?.name.orEmpty().ifEmpty { words.somebody }
    // The same people without a name are the conversation they already have. Of a wide one the list knows a few faces only: the CRM finds that one.
    val twin = if (open || project > 0 || name.isNotBlank() || people.isEmpty()) null else list.rooms.firstOrNull { r -> r.direct && r.people == people.size + 1 && r.faces.filter { it != me }.let { f -> f.size == people.size && f.all { it in people } } }
    val same = name.trim().takeIf { it.isNotEmpty() }?.let { n -> list.rooms.firstOrNull { !it.direct && bare(it.name) == bare(n) } }
    val ai = people.filter { list.people[it]?.isAi == true }
    val says = when {
        why.isNotEmpty() -> why; open -> w.saysOpen; twin != null -> w.saysTwin; project > 0 -> if (people.isEmpty()) w.saysProject else w.saysProjectAnd
        people.size == 1 && name.isBlank() -> if (ai.isNotEmpty()) w.saysAlone(nameOf(people[0])) else w.saysOne(nameOf(people[0])); people.isNotEmpty() -> w.saysMany; else -> ""
    }
    // Only a page that is still there leads into the new room.
    var done by remember { mutableIntStateOf(0) }; LaunchedEffect(done) { if (done > 0) made(done) }
    fun send(text: String, files: List<Attached>) {
        if (twin != null) { chat.send(twin.id, 0, text, files); space.drafts.remove("new"); made(twin.id); return }
        // Another text is another message: under the old key the CRM would keep the old one.
        val what = text + files.joinToString { it.path }; if (key.isEmpty() || keyFor != what) { key = kotlin.uuid.Uuid.random().toString(); keyFor = what }
        busy = true; why = ""
        // It goes on when the page is left: the room is made once, and what was chosen for it is not lost.
        chat.scoped {
            val out = chat.doors.create(name.trim().ifEmpty { if (project > 0) projectName else if (open) people.joinToString(", ", transform = ::nameOf).ifEmpty { w.everybody } else "" }, open, project, people, text, files, key)
            busy = false; val room = out.room
            if (room == null) { why = out.why.ifEmpty { words.noAnswerNow }; space.attached.add("new", files) } else { space.drafts.remove("new"); done = room.id }
        }
    }
    // One AI colleague alone: one talks with them at once, nothing has to be written first.
    val call = LocalCall.current; val c = call?.state?.collectAsState()?.value ?: Calling(); val boot by space.talks.boot.collectAsState(); var whom by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { space.talks.look() }
    val alone = if (people.size == 1 && ai.size == 1 && !open && project == 0 && name.isBlank()) ai[0] else 0; val others = LocalPhoning.current?.state?.collectAsState()?.value?.on == true; val spot = Spot(space.now.value.address, 0, 0, with = alone)
    val dial = micAsk { may -> val how = How.Plain(alone, nameOf(alone)); if (call != null && alone > 0) { if (!may) call.refused(space.talks, spot, how) else call.begin(space.talks, spot, how) } }
    if (whom && alone > 0) Whom(space, 0, Callable(alone, nameOf(alone), "", list.people[alone]?.avatar.orEmpty(), true), 0, { whom = false }) { whom = false; dial() }
    Page({ Bar(w.newChat, back = back, end = {
        // People: the conversation is made, and it rings.
        if (people.size > ai.size && !open && project == 0 && name.isBlank() && !c.on) CallNew(space, twin?.title ?: people.joinToString(", ", transform = ::nameOf), { twin?.id ?: chat.doors.create("", false, 0, people, "", emptyList(), "").let { out -> if (out.room == null) why = out.why.ifEmpty { words.noAnswerNow }; out.room?.id ?: 0 } }) { done = it }
    }) }) {
        val offline by chat.offline.collectAsState(); if (offline) Line(words.offline, Signs.alone)
        Column(Modifier.weight(1f).fillMaxWidth()) {
            if (any) FlowRow(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp), Arrangement.spacedBy(8.dp)) {
                if (open) Chip(w.everybody) { open = false }; if (project > 0) Chip(projectName) { project = 0 }; people.forEach { id -> Chip(nameOf(id)) { people = people - id } }
            }
            SearchField(q, w.toWhom, Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) { q = it }
            if (any && q.isEmpty()) {
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("room-name"), placeholder = { Text(w.nameMaybe) }, singleLine = true, shape = RoundedCornerShape(16.dp), keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences))
                if (same != null) TextButton({ made(same.id) }, Modifier.padding(horizontal = 8.dp)) { Text(same.title) }
                Text(says, Modifier.padding(horizontal = 20.dp, vertical = 10.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium, color = if (why.isEmpty()) colours.onSurfaceVariant else colours.error)
            }
            val at = rememberLazyListState(); LaunchedEffect(q) { at.scrollToItem(0) }
            LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("choices"), at) {
                val shown = found?.filter { it !in people && it != me && matches(nameOf(it), q) }; val its = if (project > 0) emptyList() else projects.filter { matches("${it.title} ${it.number} ${it.client}", q) }.take(if (q.isBlank()) 50 else 20)
                val all = list.me.mayOpen && !open && project == 0 && matches(w.everybody, q)
                if (shown == null) item("wait") { Text(words.loading, Modifier.padding(20.dp), color = colours.onSurfaceVariant) }
                else if (shown.isEmpty() && its.isEmpty() && !all) item("nobody") { Text(w.nobody, Modifier.padding(20.dp), color = colours.onSurfaceVariant) }
                items(shown.orEmpty(), { it }) { id -> PersonRow(list.people[id], id, false, if (list.people[id]?.isAi == true) w.colleague else "") { people = people + id; q = ""; why = "" } }
                if (all) item("all") { Way(Signs.people, w.everybody, w.openRoom) { open = true; q = "" } }
                items(its, { "p${it.id}" }) { p -> Way(Signs.folder, p.title, p.client.ifEmpty { p.number }) { project = p.id; projectName = p.title; open = false; q = "" } }
            }
        }
        // The box goes while somebody looks for one more: nobody would see that the microphone is on.
        val speech = LocalSpeech.current; LaunchedEffect(any && q.isEmpty()) { if (!(any && q.isEmpty()) && speech?.state?.value?.let { it.runs && it.box?.place == "new" } == true) speech.stop() }
        if (any && q.isEmpty()) Composer(space, 0, 0, false, people.map { Callable(it, nameOf(it), "", list.people[it]?.avatar.orEmpty(), list.people[it]?.isAi == true) }, "new", busy, true,
            voice = if (call == null || boot == null || alone == 0 || others) null else Voice(true, if (c.on) words.talk.toCall else words.talk.talkWith(nameOf(alone))) { if (c.on) toCall() else if (boot?.first == true) whom = true else dial() },
            note = if (call != null && alone > 0 && c.spot == spot && c.view.isNotEmpty()) ({ CallNote(call, c, allow = dial) }) else null) { text, files, _ -> send(text, files) }
    }
}

@Composable
private fun Chip(said: String, drop: () -> Unit) = Row(Modifier.padding(bottom = 6.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer).clickable(role = Role.Button, onClickLabel = LocalWords.current.takeOff(said), onClick = drop).heightIn(min = 40.dp).padding(start = 14.dp, end = 10.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Text(said, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer); Sign(Signs.off, 16.dp, MaterialTheme.colorScheme.onPrimaryContainer) }
