package im.savy.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import im.savy.app.Savy
import im.savy.app.Space
import im.savy.app.aichat.*
import im.savy.app.rooms.Person
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The way to the AI chats, under the rooms: how many work and how many wait for the person. */
@Composable
fun AiFootLine(savy: Savy, space: Space, open: () -> Unit) {
    val words = LocalWords.current; val a = words.aiChats; val colours = MaterialTheme.colorScheme; val foot by space.aiChats.foot.collectAsState(); val read by space.aiChats.seenTo.collectAsState(); val seen by savy.isSeen.collectAsState()
    LaunchedEffect(space, seen) { while (seen) { space.aiChats.look(); delay(if (space.aiChats.foot.value.chats.any { it.state == "works" }) 15_000 else 60_000) } }
    val works = foot.chats.count { it.state == "works" }; val waits = foot.chats.count { it.state == "asks" || it.state == "wrote" && read[it.id]?.let { to -> to < it.at } == true }
    val says = listOf(if (works > 0) a.works(works) else "", if (waits > 0) a.waits(waits) else "").filter { it.isNotEmpty() }.joinToString(" · ")
    HorizontalDivider(color = colours.outlineVariant)
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = open).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).heightIn(min = 54.dp).padding(horizontal = 20.dp, vertical = 6.dp).testTag("ai-chats"), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Sign(Signs.spark, 22.dp, colours.onPrimaryContainer); Text(a.chats, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        if (says.isNotEmpty()) Text(says, Modifier.weight(1f, false), style = MaterialTheme.typography.bodySmall, color = if (waits > 0) colours.onPrimaryContainer else colours.onSurfaceVariant, textAlign = TextAlign.End)
        if (waits > 0) Badge(true, 0)
    }
}

/** A chat and the chats under it, those at rest folded. */
private class Family(val chat: AiChat, val under: List<Pair<AiChat, Int>>)

private fun families(rows: List<AiChat>): List<Family> {
    val known = rows.associateBy { it.id }; val below = rows.filter { it.parent in known }.groupBy { it.parent }
    fun under(id: Int, deep: Int): List<Pair<AiChat, Int>> = if (deep > 6) emptyList() else below[id].orEmpty().sortedByDescending { it.at }.flatMap { listOf(it to deep) + under(it.id, deep + 1) }
    // A family stands where its newest chat puts it: one whose sub-chat works moves up.
    return rows.filter { it.parent !in known }.map { Family(it, under(it.id, 1)) }.sortedByDescending { f -> maxOf(f.chat.at, f.under.maxOfOrNull { it.first.at }.orEmpty()) }
}

/** The person's AI chats of all projects and of none, as the page in the browser lists them. */
@Composable
fun AiListScreen(savy: Savy, space: Space, back: () -> Unit, chat: (Int) -> Unit, new: () -> Unit) {
    val words = LocalWords.current; val a = words.aiChats; val ai = space.aiChats; val list by ai.list.collectAsState(); val known by ai.known.collectAsState(); val offline by ai.offline.collectAsState(); val seen by savy.isSeen.collectAsState(); val read by ai.seenTo.collectAsState(); val people = space.chat.list.collectAsState().value.people
    var q by rememberSaveable { mutableStateOf("") }; var filter by rememberSaveable { mutableStateOf("") }; var found by remember { mutableStateOf<AiList?>(null) }; var hits by remember { mutableStateOf<List<AiHit>>(emptyList()) }; var searching by remember { mutableStateOf(false) }
    val opened = remember { mutableStateMapOf<Int, Boolean>() }; val scope = rememberCoroutineScope(); var busy by remember { mutableStateOf(false) }; val at = rememberLazyListState()
    LaunchedEffect(seen) { while (seen) { ai.refresh(); delay(if (ai.list.value.chats.any { it.works }) 8_000 else 30_000) } }
    // What is typed asks the CRM: names first, then what was written.
    LaunchedEffect(q.trim(), filter) {
        hits = emptyList(); if (q.isBlank() && filter.isEmpty()) { found = null; searching = false; return@LaunchedEffect }
        searching = true; if (q.isNotBlank()) delay(300)
        found = ai.find(q, filter); if (q.isNotBlank()) hits = ai.hits(q).orEmpty(); searching = false
    }
    val asks = q.isNotBlank() || filter.isNotEmpty(); val rows = if (asks) found?.chats.orEmpty() else list.chats; val all = remember(rows) { families(rows) }; val next = if (asks) found?.meta?.next.orEmpty() else list.meta.next
    Page({ Bar(a.chats, back = back, end = { Tap(Signs.add, a.new, Modifier.testTag("ai-new")) { new() } }) }) {
        if (offline) Line(words.offline, Signs.alone)
        if (!known) { Middle(if (offline) "" else words.loading); return@Page }
        LazyColumn(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).testTag("ai-list"), at, PaddingValues(top = 6.dp, bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 12.dp)) {
            item("search") { SearchField(q, a.search, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) { q = it } }
            item("filters") { Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp)) { for ((id, said) in listOf("" to a.all, "mine" to a.mine, "shared" to a.shared, "private" to a.private)) Filter(said, 0, filter == id, "ai-" + id.ifEmpty { "all" }) { filter = if (filter == id) "" else id } } }
            for (f in all) {
                item("c${f.chat.id}") { ChatRow(space, f.chat, people, ai.isNew(f.chat, read)) { chat(f.chat.id) } }
                val (up, rest) = f.under.partition { (c, _) -> c.works || c.waitsForWord || ai.isNew(c, read) }; val open = opened[f.chat.id] == true || rest.size == 1 || asks
                items(if (open) f.under else up, { "c${it.first.id}" }) { (c, deep) -> SubRow(c, deep, ai.isNew(c, read)) { chat(c.id) } }
                if (!open && rest.isNotEmpty()) item("r${f.chat.id}") { Text(a.rest(rest.size), Modifier.fillMaxWidth().clickable(role = Role.Button) { opened[f.chat.id] = true }.heightIn(min = 48.dp).padding(start = 79.dp, top = 14.dp, end = 16.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            if (next.isNotEmpty()) item("more") { TextButton({ if (!busy) { busy = true; scope.launch { if (!asks) ai.more() else { val was = found; ai.find(q, filter, next)?.let { p -> if (found === was) found = AiList(was?.chats.orEmpty() + p.chats.filter { c -> was?.chats.orEmpty().none { it.id == c.id } }, p.meta) } }; busy = false } } }, Modifier.fillMaxWidth()) { Text(words.rooms.more) } }
            if (hits.isNotEmpty()) { item("h") { Heading(a.said) }; items(hits, { "m${it.message}" }) { h -> HitLine(h, words) { chat(h.chat) } } }
            if (rows.isEmpty() && hits.isEmpty()) item("none") { Text(if (searching) words.loading else if (offline) words.noAnswerNow else if (asks) a.nothing else a.none, Modifier.fillMaxWidth().padding(32.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center) }
        }
    }
}

@Composable
private fun HitLine(h: AiHit, words: Words, open: () -> Unit) = Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = open).heightIn(min = 60.dp).padding(horizontal = 20.dp, vertical = 8.dp).testTag("ai-hit")) {
    Text(h.snippet, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
    Text(listOf(h.title.ifEmpty { words.aiChats.chat(h.chat) }, short(utc(h.at), words)).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** Where a chat stands, in a word; '' = at rest. */
private fun stands(c: AiChat, a: AiWords) = if (c.works) a.working else if (c.waitsForWord) a.ends.getValue("waits_approval") else ""

@Composable
private fun ChatRow(space: Space, c: AiChat, people: Map<Int, Person>, new: Boolean, open: () -> Unit) {
    val words = LocalWords.current; val a = words.aiChats; val colours = MaterialTheme.colorScheme; val who = people[c.agent]; val stands = stands(c, a); val title = c.title.ifEmpty { a.chat(c.id) }
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = open).heightIn(min = 72.dp).padding(horizontal = 16.dp, vertical = 9.dp).testTag("ai-chat"), verticalAlignment = Alignment.CenterVertically) {
        Face(who?.name.orEmpty().ifEmpty { "AI" }, c.agent, 50.dp, photo = who?.avatar.orEmpty())
        Column(Modifier.weight(1f).padding(start = 13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f).padding(end = 10.dp), style = MaterialTheme.typography.titleMedium, fontWeight = if (new) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(short(utc(c.at), words), style = MaterialTheme.typography.bodySmall, color = if (new) colours.onPrimaryContainer else colours.onSurfaceVariant, maxLines = 1)
            }
            Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stands.ifEmpty { im.savy.app.words.plain(c.preview) }, style = MaterialTheme.typography.bodyMedium, color = if (stands.isNotEmpty()) colours.onPrimaryContainer else if (new) colours.onSurface else colours.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(listOf(if (c.alone) a.noProject else c.projectName, if (c.mine) "" else c.by).filter { it.isNotEmpty() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Badge(new, 0)
            }
        }
    }
}

/** A chat under another one: one line. */
@Composable
private fun SubRow(c: AiChat, deep: Int, new: Boolean, open: () -> Unit) {
    val words = LocalWords.current; val a = words.aiChats; val colours = MaterialTheme.colorScheme; val stands = stands(c, a)
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = open).heightIn(min = 48.dp).padding(start = (59 + 20 * minOf(deep, 3)).dp, end = 16.dp, top = 4.dp, bottom = 4.dp).testTag("ai-sub"), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Sign(Signs.reply, 15.dp, colours.onSurfaceVariant)
        Text(c.title.ifEmpty { a.subChat(c.id) }, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = if (new) FontWeight.SemiBold else null, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(stands.ifEmpty { short(utc(c.at), words) }, style = MaterialTheme.typography.bodySmall, color = if (stands.isNotEmpty()) colours.onPrimaryContainer else colours.onSurfaceVariant, maxLines = 1); Badge(new, 0)
    }
}

/** A new chat: with whom, in a project or in none; its first message makes it. */
@Composable
fun AiNewScreen(space: Space, back: () -> Unit, made: (Int) -> Unit) {
    val words = LocalWords.current; val a = words.aiChats; val colours = MaterialTheme.colorScheme; val people = space.chat.list.collectAsState().value.people; val me = space.now.collectAsState().value.about.person.id
    var project by rememberSaveable { mutableIntStateOf(0) }; var projectName by rememberSaveable { mutableStateOf("") }; var asks by remember { mutableStateOf(false) }; var with by rememberSaveable { mutableStateOf("") }; var name by rememberSaveable { mutableStateOf("") }
    var all by remember { mutableStateOf<List<Colleague>?>(null) }; var lost by remember { mutableStateOf(false) }; var turn by remember { mutableIntStateOf(0) }; var busy by remember { mutableStateOf(false) }; val offline by space.aiChats.offline.collectAsState()
    fun key(c: Colleague) = "${c.agent}/${c.slug}"
    LaunchedEffect(project, turn, offline) {
        all = null; lost = false; val got = space.aiChats.colleagues(project); all = got; lost = got == null
        // The one the CRM would take; whom the person chose stays where they work there too.
        if (got != null && got.none { key(it) == with }) with = (got.firstOrNull { it.chosen } ?: got.firstOrNull { it.first }.takeIf { got.count { c -> c.first } == 1 } ?: got.singleOrNull())?.let(::key).orEmpty()
    }
    var done by remember { mutableIntStateOf(0) }; LaunchedEffect(done) { if (done > 0) made(done) }
    val density = LocalDensity.current; val low = WindowInsets.ime.getBottom(density).let { it > 0 && with(density) { (LocalWindowInfo.current.containerSize.height - it).toDp() } < 320.dp }; val chosen = all?.firstOrNull { key(it) == with }
    Page({ Bar(a.new, chosen?.name.orEmpty(), back) }, low) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).testTag("ai-whom"), contentPadding = PaddingValues(top = 10.dp, bottom = 10.dp)) {
            item("project") { Way(Signs.folder, if (project == 0) a.noProject else projectName, if (project == 0) a.alone else words.rooms.project) { asks = true } }
            item("name") { OutlinedTextField(name, { name = it.take(120) }, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).testTag("ai-name"), label = { Text(a.name) }, singleLine = true, keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences)) }
            item("who") { Heading(a.withWhom) }
            val now = all
            if (now == null) item("wait") { if (lost) Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { Text(words.noAnswerNow, Modifier.padding(16.dp)); TextButton({ turn++ }) { Text(words.again) } } else Text(words.loading, Modifier.padding(24.dp), color = colours.onSurfaceVariant) }
            else if (now.isEmpty()) item("nobody") { Text(if (project > 0) a.nobodyHere else a.nobody, Modifier.padding(24.dp), color = colours.onSurfaceVariant) }
            items(now.orEmpty().distinctBy(::key), { key(it) }) { c ->
                Row(Modifier.fillMaxWidth().selectable(key(c) == with, role = Role.RadioButton) { with = key(c) }.heightIn(min = 60.dp).padding(horizontal = 20.dp, vertical = 6.dp).testTag("ai-colleague"), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
                    Face(c.name, c.agent, 42.dp, photo = people[c.agent]?.avatar.orEmpty())
                    Column(Modifier.weight(1f)) { Text(c.name, style = MaterialTheme.typography.bodyLarge); c.description.ifEmpty { if (project == 0) c.home?.title.orEmpty() else "" }.takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis) } }
                    RadioButton(key(c) == with, null)
                }
            }
        }
        if (chosen != null) Composer(space, 0, 0, low, emptyList(), AI_NEW, busy, keeps = true) { text, files, _ ->
            busy = true
            // It goes on when the page is left: a chat that was made is not left without its message.
            space.chat.scoped {
                val id = space.aiChats.begin(project, chosen, name)
                if (id == null) { space.attached.add(AI_NEW, files); busy = false } else { space.aiChats.send(id, text, files); space.drafts.remove(AI_NEW); done = id }
            }
        }
    }
    if (asks) Choose(space, words.rooms.project, projects = true, people = false, none = project > 0, close = { asks = false }) { _, p -> project = p?.id ?: 0; projectName = p?.title.orEmpty(); asks = false }
}

/** Where the words of a chat not made yet wait. */
const val AI_NEW = "ai-new"
