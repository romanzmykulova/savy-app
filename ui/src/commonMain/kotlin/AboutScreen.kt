package im.savy.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import im.savy.app.Space
import im.savy.app.rooms.Inside
import im.savy.app.rooms.Person
import im.savy.app.rooms.ProjectRow
import im.savy.app.rooms.Routines
import im.savy.app.ui.LocalWords
import im.savy.app.words.bare
import im.savy.app.words.read
import im.savy.app.words.said
import im.savy.app.words.sentence
import io.ktor.websocket.close
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A line one can press, with what it says now; [press] null = it is only read. */
@Composable
private fun Fact(sign: ImageVector, said: String, now: String, modifier: Modifier = Modifier, tint: Color = MaterialTheme.colorScheme.onSurface, press: (() -> Unit)?) =
    Row(Modifier.fillMaxWidth().then(if (press != null) Modifier.clickable(role = Role.Button, onClick = press) else Modifier).then(modifier).heightIn(min = 56.dp).padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Sign(sign, tint = if (tint == MaterialTheme.colorScheme.onSurface) MaterialTheme.colorScheme.onSurfaceVariant else tint)
        Column(Modifier.weight(1f)) { Text(said, style = MaterialTheme.typography.bodyLarge, color = tint); if (now.isNotEmpty()) Text(now, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }

@Composable
fun Heading(said: String, below: String = "") = Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 6.dp)) {
    Text(said, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
    if (below.isNotEmpty()) Text(below, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Switched(said: String, below: String, on: Boolean, may: Boolean, modifier: Modifier = Modifier, turn: (Boolean) -> Unit) =
    Row(modifier.fillMaxWidth().toggleable(on, may, Role.Switch, onValueChange = turn).heightIn(min = 60.dp).padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(said, style = MaterialTheme.typography.bodyLarge); if (below.isNotEmpty()) Text(below, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Switch(on, null, enabled = may)
    }

/** One field in a window: a name, a topic. */
@Composable
private fun Ask(title: String, why: String, was: String, done: String, close: () -> Unit, chosen: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(was) }
    AlertDialog(close, title = { Text(title, style = MaterialTheme.typography.titleMedium) }, text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { if (why.isNotEmpty()) Text(why, style = MaterialTheme.typography.bodyMedium); OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().testTag("field"), keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences)) } },
        confirmButton = { TextButton({ close(); chosen(text.trim()) }, Modifier.testTag("field-ok")) { Text(done) } }, dismissButton = { TextButton(close) { Text(LocalWords.current.cancel) } })
}

/** Who is in a room and what it is: changed where it is read, as far as the CRM lets this person. */
@Composable
fun AboutScreen(space: Space, id: Int, back: () -> Unit, lead: (Int, Int, Int) -> Unit, home: () -> Unit) {
    val words = LocalWords.current; val w = words.rooms; val say = LocalToasts.current; val scope = rememberCoroutineScope(); val chat = space.chat; val doors = chat.doors; val uri = LocalUriHandler.current
    val list by chat.list.collectAsState(); val guests by chat.guests.collectAsState(); val room = list.rooms.firstOrNull { it.id == id } ?: guests[id]; val me = list.me.id
    var inside by remember { mutableStateOf<Inside?>(null) }; var routines by remember { mutableStateOf<Routines?>(null) }; var turn by remember { mutableIntStateOf(0) }; var asks by rememberSaveable { mutableStateOf("") }; var sure by remember { mutableStateOf<Pair<String, JsonObject>?>(null) }
    LaunchedEffect(turn, room?.seq, room?.people) { doors.inside(id)?.let { inside = it } }
    LaunchedEffect(turn) { if (room?.direct == false) doors.routines(id)?.let { routines = it } }
    if (room == null) { Page({ Bar("", back = back) }) { Middle(words.loading) }; return }
    val can = room.can; val may = can.change && !room.archived && !room.direct
    // The page may be gone by then: only one that is still there leads on.
    var over by remember { mutableIntStateOf(0) }; LaunchedEffect(over) { if (over > 0) { val to = over; over = 0; lead(to, 0, 0) } }
    fun change(body: JsonObject, said: String = "") = scope.launch { if (doors.change(id, body) { sure = it to body } != null) { say.say(said); turn++ } }
    fun add(people: List<Int>) = chat.scoped { doors.add(id, people)?.let { now -> if (now.id != id) { over = now.id; say.say(w.wider) } else turn++ } }
    Page({ Bar(room.title, words.people(room.people), back, start = { Box(Modifier.padding(end = 11.dp)) { RoomFace(room, list.people, 38.dp) } }) }) {
        LazyColumn(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).testTag("about"), contentPadding = PaddingValues(top = 8.dp, bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp)) {
            if (!room.direct) {
                item("name") { Fact(Signs.edit, w.name, room.name, press = if (may) ({ asks = "name" }) else null) }
                if (may || room.topic.isNotEmpty()) item("topic") { Fact(Signs.edit, w.topic, room.topic, press = if (may) ({ asks = "topic" }) else null) }
                if (may || room.project != null) item("project") { Fact(Signs.folder, w.project, room.project?.let { it.name.ifEmpty { w.project } } ?: w.noProject, press = if (may) ({ asks = "project" }) else null) }
                if (room.project == null && (room.open || list.me.mayOpen)) item("open") { Fact(Signs.people, w.visible, if (room.open) "${w.open}. ${w.openWhy}." else "${w.private}. ${w.privateWhy}.", press = if (may && (list.me.mayOpen || room.open)) ({ asks = "open" }) else null) }
            }
            if (room.inside && !room.archived) item("mute") { Switched(w.mute, if (room.direct) w.muteDirect else w.muteRoom, room.muted, true, Modifier.testTag("mute-room")) { to -> scope.launch { doors.mute(id, to) } } }
            room.colleagues?.listens?.let { on -> item("listens") { Switched(w.listens, room.colleagues?.silent?.text.orEmpty().ifEmpty { if (may) "" else w.onlyMakers }, on, may || room.direct && can.change) { to -> change(buildJsonObject { put("listens", to) }) } } }
            val members = inside?.members
            if (members == null) item("wait") { Text(words.loading, Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            else {
                if (can.add) item("add") { Fact(Signs.add, w.add, "", Modifier.testTag("add"), MaterialTheme.colorScheme.onPrimaryContainer) { asks = "add" } }
                for ((title, why, who) in if (room.project == null) listOf(Triple(w.people, "", members)) else listOf(Triple(w.ofProject, "", members.filter { it.onProject }), Triple(w.byHand, w.byHandWhy, members.filter { !it.onProject }))) if (who.isNotEmpty()) {
                    item("h$title") { Heading(title, why) }
                    items(who, { it.id }) { m ->
                        val name = list.people[m.id]?.name.orEmpty().ifEmpty { words.somebody }
                        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 20.dp, end = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                            Face(name, m.id, 38.dp, photo = list.people[m.id]?.avatar.orEmpty())
                            Row(Modifier.weight(1f), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Text(if (m.id == me) "$name ${w.you}" else name, Modifier.weight(1f, false), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis); if (m.isAi) AiSign() }
                            if (m.id != me && !m.isAi && !(room.direct && room.people <= 2)) Tap(Signs.talk, words.write + ": " + name, tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 20.dp) { lead(-m.id, 0, 0) }
                            if (m.canRemove && m.id != me) Tap(Signs.off, w.takeOut(name), tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 20.dp) { scope.launch { if (doors.remove(id, m.id)) { turn++; say.say(w.tookOut(name), w.undo) { add(listOf(m.id)) } } } }
                        }
                    }
                }
            }
            val all = routines
            if (all != null && all.routines.isNotEmpty()) {
                item("routines") { Heading(w.routines, w.routinesWhy) }
                items(all.routines, { "r${it.id}" }) { r ->
                    Switched("${list.people[r.agent]?.name.orEmpty().ifEmpty { words.somebody }}: ${r.what}", listOf(rhythm(r.weekdays, r.at, w), r.blocked?.text.orEmpty()).filter { it.isNotEmpty() }.joinToString(". "), r.on, all.may) { to ->
                        routines = all.copy(routines = all.routines.map { if (it.id == r.id) it.copy(on = to) else it }); scope.launch { if (!doors.switch(r.id, to)) routines = all }
                    }
                }
            }
            item("foot") {
                Column(Modifier.padding(top = 12.dp)) {
                    HorizontalDivider(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    if (room.direct && can.write && inside != null) Fact(Signs.edit, w.nameTitle, "") { asks = "new" }
                    if (can.leave) Fact(Signs.leave, w.leave, "", Modifier.testTag("leave"), MaterialTheme.colorScheme.error) { chat.acts.leave(id); say.say(w.left(room.title), w.undo) { chat.acts.stay(id) }; home() }
                    if (may) Fact(Signs.archive, w.toArchive, "", Modifier.testTag("archive")) { scope.launch { if (doors.archive(id, true)) { say.say(w.archived, w.undo) { chat.scoped { doors.archive(id, false) } }; home() } } }
                    if (can.change && room.archived) Fact(Signs.archive, w.restore, "", Modifier.testTag("restore")) { scope.launch { if (doors.archive(id, false)) turn++ } }
                }
            }
        }
    }
    when (asks) {
        "name" -> Ask(w.name, "", room.name, w.save, { asks = "" }) { if (it.isNotEmpty() && it != room.name) change(buildJsonObject { put("name", it) }) }
        "topic" -> Ask(w.topic, "", room.topic, w.save, { asks = "" }) { if (it != room.topic) change(buildJsonObject { put("topic", it) }) }
        "new" -> Ask(w.nameTitle, w.nameWhy, "", w.goOn, { asks = "" }) { name -> if (name.isNotEmpty()) scope.launch { val made = doors.create(name, false, 0, inside?.members.orEmpty().map { it.id }.filter { it != me }, "", emptyList(), ""); if (made.room != null) { lead(made.room!!.id, 0, 0); say.say(w.isRoom) } else say.say(made.why.ifEmpty { words.noAnswerNow }) } }
        "open" -> AlertDialog({ asks = "" }, title = { Text(w.visible, style = MaterialTheme.typography.titleMedium) }, text = { Column { for (open in listOf(false, true)) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).selectable(room.open == open, role = Role.RadioButton) { asks = ""; if (room.open != open) change(buildJsonObject { put("open", open) }, if (open) w.nowOpen else w.nowPrivate) }.heightIn(min = 56.dp).padding(8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { RadioButton(room.open == open, null); Column { Text(if (open) w.open else w.private, style = MaterialTheme.typography.bodyLarge); Text(if (open) w.openWhy else w.privateWhy, style = MaterialTheme.typography.bodyMedium) } } } }, confirmButton = { TextButton({ asks = "" }) { Text(words.cancel) } })
        "project" -> Choose(space, w.project, projects = true, people = false, none = room.project != null, close = { asks = "" }) { _, project -> asks = ""; change(buildJsonObject { put("project_id", project?.id ?: 0) }) }
        "add" -> Choose(space, w.add, projects = false, people = true, but = inside?.members.orEmpty().map { it.id }.toSet(), many = true, close = { asks = "" }) { people, _ -> asks = ""; if (people.isNotEmpty()) add(people) }
    }
    // The CRM's own sentence says how many people lose the room.
    sure?.let { (why, body) -> AlertDialog({ sure = null }, text = { Text(why, style = MaterialTheme.typography.bodyLarge) }, confirmButton = { TextButton({ sure = null; change(JsonObject(body + ("sure" to JsonPrimitive(true)))) }) { Text(w.goOn) } }, dismissButton = { TextButton({ sure = null }) { Text(words.cancel) } }) }
}

/** People, AI colleagues or a project to choose from; what is typed asks the CRM. [many] = several people at once. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Choose(space: Space, title: String, projects: Boolean, people: Boolean, but: Set<Int> = emptySet(), many: Boolean = false, none: Boolean = false, /** Before all others. */ first: List<Triple<ImageVector, String, () -> Unit>> = emptyList(), close: () -> Unit, chosen: (List<Int>, ProjectRow?) -> Unit) {
    val words = LocalWords.current; val w = words.rooms; val colours = MaterialTheme.colorScheme; val known by space.chat.list.collectAsState()
    var q by rememberSaveable { mutableStateOf("") }; var taken by rememberSaveable { mutableStateOf(emptyList<Int>()) }; val found = foundPeople(space, q, people)
    var rows by remember { mutableStateOf<List<ProjectRow>?>(null) }; var lost by remember { mutableStateOf(false) }; var turn by remember { mutableIntStateOf(0) }
    // A list holds on to the row it shows first, and what is found would stand above it, out of sight.
    val at = rememberLazyListState(); LaunchedEffect(q, rows == null) { at.scrollToItem(0) }
    LaunchedEffect(space, turn) { if (projects) { lost = false; rows = space.chat.doors.projects(); lost = rows == null } }
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = colours.background, contentColor = colours.onSurface) {
        // The sheet does not leave the keyboard by itself.
        Column(Modifier.fillMaxHeight().imePadding()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Text(title, Modifier.weight(1f).padding(start = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium); if (many) TextButton({ chosen(taken, null) }, Modifier.testTag("chosen-ok"), taken.isNotEmpty()) { Text(w.addThem + if (taken.isEmpty()) "" else " (${taken.size})") } }
            SearchField(q, if (projects) w.project else w.people, Modifier.padding(vertical = 8.dp)) { q = it }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("choices"), at) {
            if (q.isBlank()) for ((sign, said, does) in first) item(said) { Way(sign, said, does = does) }
            if (none) item("none") { Way(Signs.off, w.noProject) { chosen(emptyList(), null) } }
            if (people) {
                val shown = found?.filter { it !in but && it != known.me.id && matches(known.people[it]?.name.orEmpty(), q) }
                if (shown == null) item("wait") { Text(words.loading, Modifier.padding(24.dp)) } else if (shown.isEmpty()) item("nobody") { Text(w.nobody, Modifier.padding(24.dp), color = colours.onSurfaceVariant) }
                items(shown.orEmpty(), { it }) { id -> PersonRow(known.people[id], id, id in taken) { if (many) taken = if (id in taken) taken - id else taken + id else chosen(listOf(id), null) } }
            }
            val its = rows?.filter { matches("${it.title} ${it.number} ${it.client}", q) }
            if (projects && its == null) item("wait-projects") { if (lost) Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { Text(words.noAnswerNow, Modifier.padding(16.dp)); TextButton({ turn++ }) { Text(words.again) } } else Text(words.loading, Modifier.padding(24.dp), color = colours.onSurfaceVariant) }
            else if (projects && its!!.isEmpty()) item("no-projects") { Text(w.nothing, Modifier.padding(24.dp), color = colours.onSurfaceVariant) }
            if (projects) items(its.orEmpty(), { it.id }) { p -> Way(Signs.folder, p.title, p.client.ifEmpty { p.number }) { chosen(emptyList(), p) } }
            item("end") { Spacer(Modifier.height(WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp)) }
        }
        }
    }
}

fun matches(name: String, q: String) = q.isBlank() || bare(name).contains(bare(q.trim()))

/** Everybody I may write to, as much as one answer holds; what is typed asks for the rest. null = not known yet. */
@Composable
fun foundPeople(space: Space, q: String, on: Boolean = true): List<Int>? {
    var all by remember { mutableStateOf<List<Int>?>(null) }
    LaunchedEffect(q.trim()) { if (on) { if (q.isNotBlank()) delay(250); val got = space.chat.doors.find(q.trim()); all = ((all ?: emptyList()) + got?.found.orEmpty() + got?.colleagues.orEmpty()).distinct() } }
    return all
}
@Composable
fun foundProjects(space: Space, on: Boolean = true): List<ProjectRow> = produceState(emptyList<ProjectRow>(), space) { if (on) value = space.chat.doors.projects().orEmpty() }.value

@Composable
fun PersonRow(p: Person?, id: Int, on: Boolean, below: String = "", press: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = press).semantics { selected = on }.heightIn(min = 56.dp).padding(horizontal = 20.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    Face(p?.name.orEmpty(), id, 38.dp, photo = p?.avatar.orEmpty())
    Column(Modifier.weight(1f)) { Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { Text(p?.name.orEmpty(), Modifier.weight(1f, false), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis); if (p?.isAi == true) AiSign() }; if (below.isNotEmpty()) Text(below, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    if (on) Sign(Signs.here, tint = MaterialTheme.colorScheme.onPrimaryContainer)
}

@Composable
fun SearchField(q: String, hint: String, modifier: Modifier = Modifier, typed: (String) -> Unit) {
    val colours = MaterialTheme.colorScheme; val words = LocalWords.current
    Row(modifier.fillMaxWidth().clip(CircleShape).background(colours.surfaceVariant).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Sign(Signs.search, 20.dp, colours.onSurfaceVariant)
        BasicTextField(q, typed, Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 12.dp).testTag("search").then(if (q.isEmpty()) Modifier.semantics { contentDescription = hint } else Modifier), singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = colours.onSurface), cursorBrush = SolidColor(colours.primary), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search)) { field ->
            Box { if (q.isEmpty()) Text(hint, Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.bodyLarge, color = colours.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis); field() }
        }
        if (q.isNotEmpty()) Tap(Signs.off, words.rooms.clear, tint = colours.onSurfaceVariant, size = 20.dp) { typed("") } else Box(Modifier.size(12.dp, 48.dp))
    }
}
