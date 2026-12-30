package im.savy.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import im.savy.app.Savy
import im.savy.app.Space
import im.savy.app.account.Company
import im.savy.app.rooms.Attached
import im.savy.app.rooms.Unsent
import im.savy.app.voice.Calling
import im.savy.app.voice.How
import im.savy.app.voice.Spot
import im.savy.app.voice.TalkRows
import im.savy.app.voice.Todo
import im.savy.app.words.among
import im.savy.app.words.local
import im.savy.app.words.read
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
/** A private talk with an AI colleague, by voice or in writing: what was said, and the box, with the call in it while one runs. */
@Composable
fun TalkScreen(savy: Savy, space: Space, company: Company, room: Int, id: Int, on: Boolean, back: () -> Unit, bring: () -> Unit, thread: (Int) -> Unit) {
    val words = LocalWords.current; val w = words.talk; val scope = rememberCoroutineScope(); val say = LocalToasts.current; val colours = MaterialTheme.colorScheme; val talks = space.talks
    val list by space.chat.list.collectAsState(); val guests by space.chat.guests.collectAsState(); val mine by talks.inRooms.collectAsState(); val all by talks.rows.collectAsState(); val boot by talks.boot.collectAsState(); val seen by savy.isSeen.collectAsState(); val brings by talks.toBring.collectAsState()
    val about = list.rooms.firstOrNull { it.id == room } ?: guests[room]; val talk = mine[room]?.firstOrNull { it.id == id }; val said = all[id] ?: TalkRows()
    val call = LocalCall.current; val c = call?.state?.collectAsState()?.value ?: Calling(); val here = c.spot?.let { it.company == company.address && it.talk == id } == true
    val name = talk?.name?.ifEmpty { null } ?: c.name.takeIf { here }.orEmpty(); val live = here && c.on
    LaunchedEffect(room, id) { if (talk == null) talks.list(room) }
    val leave by rememberUpdatedState(back); LaunchedEffect(id, seen, on) { if (seen && on) talks.follow(id) { leave() } }
    val spot = Spot(company.address, room, talk?.takeIf { !it.inRoom }?.root ?: 0, id)
    // On in this chat; what did not begin is tried as it was asked for.
    val dial = micAsk { may -> if (call != null) { if (!may) call.refused(talks, spot, if (here) null else How.On(name)) else if (here && c.view.isNotEmpty()) call.mend() else call.begin(talks, spot, How.On(name)) } }
    val take = micAsk { may -> if (may && talk != null) call?.begin(talks, spot, How.Take(name, talk.call)) else call?.refused(talks, spot, How.On(name)) }
    var writes by rememberSaveable { mutableStateOf(false) }; LaunchedEffect(live) { if (!live) writes = false }
    val density = LocalDensity.current; val tight = WindowInsets.ime.getBottom(density).let { it > 0 && with(density) { (LocalWindowInfo.current.containerSize.height - it).toDp() } < 320.dp }
    val at = rememberLazyListState(); val rows = remember(said) { said.rows.asReversed() }; val newest = rows.firstOrNull()?.let { "${it.id}${it.key}${it.text.length}" }
    LaunchedEffect(newest, said.waits, live) { if (!at.isScrollInProgress && at.firstVisibleItemIndex <= 2) at.scrollToItem(0) }
    var asks by remember { mutableStateOf(false) }; var opening by remember { mutableStateOf(false) }; val spoke = said.rows.any { it.mine && it.key.isEmpty() }

    Page({
        Bar(if (name.isEmpty()) w.talk else w.talkWith(name), w.onlyYou, back, start = { if (talk != null) Box(Modifier.padding(end = 11.dp)) { Face(name, talk.agent, 38.dp, photo = list.people[talk.agent]?.avatar.orEmpty()) } })
    }, tight) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (rows.isEmpty()) Middle(if (said.ready) (if (live) "" else w.nothingYet) else words.loading)
            else LazyColumn(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).testTag("said"), at, PaddingValues(12.dp), reverseLayout = true) {
                if (said.waits && !live) item("waits") { Text(w.writes(name), Modifier.padding(start = 45.dp, top = 10.dp).semantics { liveRegion = LiveRegionMode.Polite }.testTag("writes"), style = MaterialTheme.typography.bodyMedium, color = colours.onSurfaceVariant) }
                items(rows, { it.key.ifEmpty { "${it.id}" } }) { r ->
                    val who = if (r.mine) "" else if (talk != null && r.author != talk.agent) list.people[r.author]?.name ?: name else name
                    Column(Modifier.fillMaxWidth()) {
                        if (r.missed) Day(w.unheard)
                        when {
                            r.line -> Event(r.text.replace("%s", local(r.at)?.let(::clock).orEmpty()))
                            r.note -> Text(r.text, Modifier.padding(vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(warning()).padding(horizontal = 14.dp, vertical = 10.dp), style = MaterialTheme.typography.bodyMedium)
                            r.key.isNotEmpty() -> Waits(Unsent(r.key, room, 0, r.text, r.at, r.refused.ifEmpty { if (r.stuck) words.noAnswerNow else "" }, r.files.map { Attached("", it.name, it.mime, it.size) }), r.stuck, { talks.again(id, r.key) }, { talks.drop(id, r.key) })
                            else -> Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = if (r.mine) Arrangement.End else Arrangement.Start) {
                                if (!r.mine) Box(Modifier.width(45.dp)) { Face(who, r.author, 36.dp, photo = list.people[r.author]?.avatar.orEmpty()) }
                                Column(Modifier.weight(1f, false).widthIn(max = 560.dp).padding(start = if (r.mine) 48.dp else 0.dp, end = if (r.mine) 0.dp else 24.dp), horizontalAlignment = if (r.mine) Alignment.End else Alignment.Start) {
                                    Row(Modifier.padding(bottom = 4.dp, start = 2.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                        if (!r.mine) { Text(who, Modifier.weight(1f, false), style = MaterialTheme.typography.titleSmall); AiSign(Modifier.padding(horizontal = 6.dp)) }
                                        local(r.at)?.let { Text(clock(it), style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant) }
                                    }
                                    if (r.text.isNotEmpty()) Bubble(r.mine, bubble(r.mine, true, true), Modifier) { SelectionContainer { Read(remember(r.text) { read(r.text) }, 0) } }
                                    r.files.forEach { Filed(space, it) }
                                    if (r.cut) Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("✋ " + w.cut, Modifier.padding(start = 4.dp, top = 4.dp, bottom = 4.dp), style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant)
                                        if (live && !c.broken && r.say > 0 && c.cut == r.say) TextButton({ call?.goOn(r.say) }, Modifier.testTag("finish")) { Text(w.finish) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        val low = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
        if (live && call != null) Column(if (writes) Modifier else low) { CallBox(call, c, tight, writes) { writes = !writes } }
        if (!live || writes) {
            if (!live && spoke && !tight && about?.archived != true) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp), Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ talk?.let { talks.summarize(it, words.noAnswerNow); bring() } }, Modifier.testTag("summary"), talk != null) { Sign(Signs.spark, 18.dp); Text(w.summary, Modifier.padding(start = 8.dp)) }
                if (brings[id] == null) OutlinedButton({ asks = true }, Modifier.testTag("open-talk"), talk != null && !opening) { Sign(Signs.people, 18.dp); Text(w.open, Modifier.padding(start = 8.dp)) }
            }
            val note: (@Composable () -> Unit)? = if (call == null || live) null else if (talk?.live == true && !here) ({ CallNote(call, c, take) {} }) else if (here) ({ CallNote(call, c, allow = dial) }) else null
            Composer(space, room, 0, tight, among = emptyList(), place = "talk/$id", hint = w.writeTo(name), voice = if (call == null || boot == null || LocalPhoning.current?.state?.collectAsState()?.value?.on == true) null else Voice(!live, w.talk) { dial() }, note = note) { text, files, _ -> if (here && !c.on) call?.calm(); talks.write(id, company.about.person.id, text, files) }
        }
    }
    if (asks && talk != null) AlertDialog({ asks = false }, text = { Text(w.openAsk(about?.title.orEmpty(), name), style = MaterialTheme.typography.bodyLarge) }, dismissButton = { TextButton({ asks = false }) { Text(words.cancel) } }, confirmButton = {
        TextButton({ asks = false; opening = true; scope.launch { val got = talks.open(room, talk); opening = false; val m = got.it; if (m != null) thread(m) else say.say(got.why.ifEmpty { words.noAnswerNow }) } }, Modifier.testTag("open-yes")) { Text(w.openYes) }
    })
}

/** The summary on its way to the room: the AI colleague proposes, the person changes it and posts it as a message of their own. Left, it waits. */
@Composable
fun BringScreen(space: Space, room: Int, id: Int, back: () -> Unit, posted: (Int) -> Unit) {
    val words = LocalWords.current; val w = words.talk; val scope = rememberCoroutineScope(); val say = LocalToasts.current; val colours = MaterialTheme.colorScheme; val talks = space.talks
    val all by talks.toBring.collectAsState(); val b = all[id]; val list by space.chat.list.collectAsState(); var sure by remember { mutableStateOf(false) }; val talk = talks.of(room, id)
    var gone by remember { mutableStateOf(false) }; LaunchedEffect(b == null) { if (b == null && !gone) back() }; if (b == null) return
    fun of(o: Todo) = listOf(o.name, if (o.due.isEmpty()) "" else runCatching { LocalDate.parse(o.due) }.getOrNull()?.let { words.date(it.day, it.month.ordinal + 1, 0) }.orEmpty()).filter { it.isNotEmpty() }.joinToString(", ")
    fun listed(l: List<Todo>) = w.toDo + "\n" + l.joinToString("\n") { o -> "- ${o.title}" + of(o).let { if (it.isEmpty()) "" else " ($it)" } }
    fun drop() { talks.dropBring(id) }
    val density = LocalDensity.current; val low = WindowInsets.ime.getBottom(density).let { it > 0 && with(density) { (LocalWindowInfo.current.containerSize.height - it).toDp() } < 320.dp }
    Page({ Bar(w.summary, list.rooms.firstOrNull { it.id == room }?.title.orEmpty(), back) }, low) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).verticalScroll(rememberScrollState()).padding(20.dp).testTag("bring"), Arrangement.spacedBy(14.dp)) {
            Text(if (b.busy) w.summarizing else w.summaryNote, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium, color = colours.onSurfaceVariant)
            if (b.busy) return@Column
            if (b.draft.lead.isNotEmpty()) {
                OutlinedTextField(b.text, { t -> talks.bring(id) { it.copy(text = t) } }, Modifier.fillMaxWidth().testTag("bring-text"), !b.sending, label = { Text(w.decided) }, minLines = 3, keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences))
                if (b.draft.todos.isNotEmpty()) Text(if (b.draft.project > 0) w.todoTasks else w.todoList, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
                b.draft.todos.forEachIndexed { i, o ->
                    val on = i !in b.off
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).toggleable(on, !b.sending, Role.Checkbox) { now -> talks.bring(id) { it.copy(off = if (now) it.off - i else it.off + i) } }.heightIn(min = 48.dp).testTag("todo"), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Checkbox(on, null, Modifier.padding(start = 4.dp)); Column(Modifier.padding(vertical = 6.dp)) { Text(o.title, style = MaterialTheme.typography.bodyLarge); of(o).takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant) } }
                    }
                }
                if (b.draft.open.isNotEmpty()) OutlinedTextField(b.open, { t -> talks.bring(id) { it.copy(open = t) } }, Modifier.fillMaxWidth(), !b.sending, label = { Text(w.openQuestion) }, keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences))
            }
            if (b.why.isNotEmpty()) Text(b.why, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = colours.error, style = MaterialTheme.typography.bodyMedium)
            if (b.draft.lead.isEmpty()) Button({ talk?.let { talks.summarize(it, words.noAnswerNow) } }, Modifier.fillMaxWidth().heightIn(min = 50.dp)) { Text(words.again) }
            else Button({
                talks.bring(id) { it.copy(sending = true, why = "") }; val d = b.draft; val todos = b.todos
                val text = listOf(d.lead + if (b.text.isBlank()) "" else "\n" + b.text.trim(), if (d.project == 0 && todos.isNotEmpty()) listed(todos) else "", if (b.open.isBlank()) "" else w.stillOpen + " " + b.open.trim()).filter { it.isNotEmpty() }.joinToString("\n\n")
                space.chat.scoped { val got = talks.post(d, text, if (d.project > 0) todos else emptyList(), b.key, ::listed); val lost = got.it
                    if (lost == null) talks.bring(id) { it.copy(sending = false, why = got.why.ifEmpty { words.noAnswerNow }) } else { gone = true; drop(); scope.launch { posted(d.root) }; say.say(if (lost > 0) w.tasksLost(lost) else if (d.root > 0) w.inThread else w.inRoom) } }
            }, Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag("bring-post"), b.ready) { Text(if (b.draft.root > 0) w.postThread else w.postRoom) }
            TextButton({ if (b.text != b.draft.text || b.open != b.draft.open || b.off.isNotEmpty()) sure = true else drop() }, Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp), !b.sending) { Text(w.throwAway) }
        }
    }
    if (sure) AlertDialog({ sure = false }, text = { Text(w.throwSure, style = MaterialTheme.typography.bodyLarge) }, confirmButton = { TextButton({ sure = false; drop() }) { Text(w.throwAway) } }, dismissButton = { TextButton({ sure = false }) { Text(words.cancel) } })
}
